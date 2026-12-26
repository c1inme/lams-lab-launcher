package com.lamslab.launcher;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.media.AudioAttributes;
import android.media.AudioFocusRequest;
import android.media.AudioManager;
import android.media.MediaMetadata;
import android.media.MediaPlayer;
import android.media.session.MediaSession;
import android.media.session.PlaybackState;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.PowerManager;
import android.os.SystemClock;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;

/**
 * Foreground service phát Radio trực tiếp (HLS qua MediaPlayer):
 * - Foreground type mediaPlayback, START_NOT_STICKY, KHÔNG tự phát khi khởi động.
 * - MediaSession riêng (tag "LamsRadio") hỗ trợ phím vô lăng & điều khiển media.
 * - AudioFocus: GAIN khi phát; LOSS dừng hẳn; LOSS_TRANSIENT dừng tạm & phát lại khi GAIN;
 *   CAN_DUCK tự hạ volume 0.25f rồi nâng lại 1.0f khi GAIN (vì lời nói cùng app).
 * - Watchdog 12 s cho prepare/buffering; thử lại theo RadioLogic (2/5/10/15 s, tối đa 3 phút).
 * - Dùng số thế hệ (playerGen) để bỏ qua mọi callback từ MediaPlayer cũ.
 */
public class RadioService extends Service {

    public enum State {
        IDLE,
        LOADING,
        PLAYING,
        LOST,
        STOPPED
    }

    public interface Listener {
        void onRadioState(State state, RadioLogic.Station station, int index);
    }

    private static final String PREFS_NAME = "launcher";
    private static final String PREF_STATION = "radio_station";
    private static final String ASSET_RADIO = "radio.json";
    private static final String NOTIF_CH = "radio_play";
    private static final int NOTIF_ID = 7502;
    private static final int FGS_TYPE_MEDIA_PLAYBACK = 2;
    private static final float VOL_FULL = 1.0f;
    private static final float VOL_DUCK = 0.25f;

    private static final String ACT_PLAY = "com.lamslab.launcher.radio.PLAY";
    private static final String ACT_NEXT = "com.lamslab.launcher.radio.NEXT";
    private static final String ACT_PREV = "com.lamslab.launcher.radio.PREV";
    private static final String ACT_STOP = "com.lamslab.launcher.radio.STOP";
    private static final String EXTRA_IDX = "idx";

    private static final Handler mainH = new Handler(Looper.getMainLooper());
    private static volatile RadioService instance;
    private static volatile State curState = State.IDLE;
    private static volatile List<RadioLogic.Station> cachedStations;
    private static volatile int curIndex = 0;
    private static volatile boolean prefsLoaded = false;
    private static Listener uiListener;
    private static final List<Listener> extraListeners = new ArrayList<Listener>();

    // ── API tĩnh cho UI ──

    public static List<RadioLogic.Station> stations(Context ctx) {
        ensureLoaded(ctx);
        return cachedStations;
    }

    public static State state() {
        return curState;
    }

    public static int stationIndex() {
        List<RadioLogic.Station> list = cachedStations;
        if (list == null || list.isEmpty()) return 0;
        return RadioLogic.clampIndex(curIndex, list.size());
    }

    public static RadioLogic.Station station() {
        List<RadioLogic.Station> list = cachedStations;
        if (list == null || list.isEmpty()) {
            list = RadioLogic.defaultStations();
            cachedStations = list;
        }
        return list.get(RadioLogic.clampIndex(curIndex, list.size()));
    }

    /** Đăng ký/gỡ listener trên luồng chính; truyền null để gỡ (tránh rò Activity). */
    public static void setListener(final Listener l) {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            uiListener = l;
        } else {
            mainH.post(new Runnable() {
                public void run() { uiListener = l; }
            });
        }
    }

    /** Đăng ký thêm listener (vd HomeActivity) mà không ghi đè listener của RadioFace. */
    public static void addListener(final Listener l) {
        if (l == null) return;
        if (Looper.myLooper() == Looper.getMainLooper()) {
            if (!extraListeners.contains(l)) extraListeners.add(l);
        } else {
            mainH.post(new Runnable() {
                public void run() { if (!extraListeners.contains(l)) extraListeners.add(l); }
            });
        }
    }

    /** Gỡ listener đã đăng ký qua addListener. */
    public static void removeListener(final Listener l) {
        if (l == null) return;
        if (Looper.myLooper() == Looper.getMainLooper()) {
            extraListeners.remove(l);
        } else {
            mainH.post(new Runnable() {
                public void run() { extraListeners.remove(l); }
            });
        }
    }

    public static void play(Context ctx, int idx) {
        if (ctx == null) return;
        Context app = ctx.getApplicationContext();
        ensureLoaded(app);
        int clamped = RadioLogic.clampIndex(idx, cachedStations.size());
        curIndex = clamped;
        saveStationIndex(app, clamped);
        Intent in = new Intent(app, RadioService.class);
        in.setAction(ACT_PLAY);
        in.putExtra(EXTRA_IDX, clamped);
        startSvc(app, in);
    }

    public static void toggle(Context ctx) {
        if (ctx == null) return;
        Context app = ctx.getApplicationContext();
        ensureLoaded(app);
        State s = curState;
        if (s == State.PLAYING || s == State.LOADING || s == State.LOST) {
            stop(app);
        } else {
            play(app, curIndex);
        }
    }

    public static void next(Context ctx) {
        if (ctx == null) return;
        Context app = ctx.getApplicationContext();
        ensureLoaded(app);
        int nxt = RadioLogic.nextIndex(curIndex, cachedStations.size());
        play(app, nxt);
    }

    public static void prev(Context ctx) {
        if (ctx == null) return;
        Context app = ctx.getApplicationContext();
        ensureLoaded(app);
        int prv = RadioLogic.prevIndex(curIndex, cachedStations.size());
        play(app, prv);
    }

    public static void stop(Context ctx) {
        if (ctx == null) return;
        final RadioService svc = instance;
        if (svc != null) {
            mainH.post(new Runnable() {
                public void run() { svc.doStop(false); }
            });
        } else {
            if (curState != State.IDLE) {
                setStateAndNotify(State.STOPPED);
            }
        }
    }

    private static void startSvc(Context app, Intent in) {
        try {
            if (Build.VERSION.SDK_INT >= 26) app.startForegroundService(in);
            else app.startService(in);
        } catch (Throwable ignored) { }
    }

    private static synchronized void ensureLoaded(Context ctx) {
        if (cachedStations == null && ctx != null) {
            List<RadioLogic.Station> parsed = null;
            InputStream is = null;
            try {
                is = ctx.getApplicationContext().getAssets().open(ASSET_RADIO);
                ByteArrayOutputStream bos = new ByteArrayOutputStream();
                byte[] buf = new byte[2048];
                int n;
                while ((n = is.read(buf)) > 0) bos.write(buf, 0, n);
                parsed = RadioLogic.parseStations(new String(bos.toByteArray(), "UTF-8"));
            } catch (Throwable ignored) {
            } finally {
                if (is != null) try { is.close(); } catch (Throwable ignored) { }
            }
            cachedStations = (parsed != null && !parsed.isEmpty()) ? parsed : RadioLogic.defaultStations();
        }
        if (cachedStations == null) {
            cachedStations = RadioLogic.defaultStations();
        }
        if (!prefsLoaded && ctx != null) {
            try {
                SharedPreferences sp = ctx.getApplicationContext().getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
                curIndex = RadioLogic.clampIndex(sp.getInt(PREF_STATION, 0), cachedStations.size());
            } catch (Throwable ignored) {
                curIndex = 0;
            }
            prefsLoaded = true;
        }
    }

    private static void saveStationIndex(Context ctx, int idx) {
        try {
            SharedPreferences sp = ctx.getApplicationContext().getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
            sp.edit().putInt(PREF_STATION, idx).apply();
        } catch (Throwable ignored) { }
    }

    private static void setStateAndNotify(final State newState) {
        curState = newState;
        final RadioLogic.Station st = station();
        final int idx = stationIndex();
        if (Looper.myLooper() == Looper.getMainLooper()) {
            notifyListenersOnMain(newState, st, idx);
        } else {
            mainH.post(new Runnable() {
                public void run() {
                    notifyListenersOnMain(newState, st, idx);
                }
            });
        }
    }

    private static void notifyListenersOnMain(State newState, RadioLogic.Station st, int idx) {
        Listener l = uiListener;
        if (l != null) l.onRadioState(newState, st, idx);
        if (!extraListeners.isEmpty()) {
            List<Listener> snap = new ArrayList<Listener>(extraListeners);
            for (int i = 0; i < snap.size(); i++) {
                snap.get(i).onRadioState(newState, st, idx);
            }
        }
    }

    // ── Instance fields ──

    private MediaSession session;
    private AudioManager audioManager;
    private AudioAttributes audioAttrs;
    private Object focusRequestObj; // AudioFocusRequest (API 26+)
    private boolean hasAudioFocus = false;
    private boolean ducked = false;
    private boolean resumeOnFocusGain = false;

    private MediaPlayer player;
    private int playerGen = 0;
    private final RadioLogic.RetryTracker retry = new RadioLogic.RetryTracker();

    private Runnable watchdogRun;
    private Runnable retryRun;
    private Runnable stableRun;

    private final AudioManager.OnAudioFocusChangeListener focusListener = new AudioManager.OnAudioFocusChangeListener() {
        @Override
        public void onAudioFocusChange(final int focusChange) {
            if (Looper.myLooper() == Looper.getMainLooper()) {
                handleFocusChange(focusChange);
            } else {
                mainH.post(new Runnable() {
                    public void run() { handleFocusChange(focusChange); }
                });
            }
        }
    };

    private final MediaSession.Callback sessionCallback = new MediaSession.Callback() {
        @Override
        public void onPlay() {
            doPlay(curIndex);
        }

        @Override
        public void onPause() {
            doStop(false);
        }

        @Override
        public void onStop() {
            doStop(false);
        }

        @Override
        public void onSkipToNext() {
            ensureLoaded(RadioService.this);
            int nxt = RadioLogic.nextIndex(curIndex, cachedStations.size());
            doPlay(nxt);
        }

        @Override
        public void onSkipToPrevious() {
            ensureLoaded(RadioService.this);
            int prv = RadioLogic.prevIndex(curIndex, cachedStations.size());
            doPlay(prv);
        }
    };

    @Override
    public void onCreate() {
        super.onCreate();
        instance = this;
        ensureLoaded(this);
        audioManager = (AudioManager) getSystemService(Context.AUDIO_SERVICE);
        audioAttrs = new AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                .build();
        initMediaSession();
        registerNetCallback();
    }

    // ── Có mạng lại → nối ngay luồng chính, không chờ hết nhịp thử lại ──
    private android.net.ConnectivityManager.NetworkCallback netCb;

    private void registerNetCallback() {
        try {
            android.net.ConnectivityManager cm = (android.net.ConnectivityManager) getSystemService(Context.CONNECTIVITY_SERVICE);
            netCb = new android.net.ConnectivityManager.NetworkCallback() {
                private android.net.Network validated;
                @Override
                public void onAvailable(android.net.Network n) {
                    mainH.removeCallbacks(netBackRun);
                    mainH.postDelayed(netBackRun, 1500L);   // chờ DNS/định tuyến sẵn sàng
                }
                @Override
                public void onCapabilitiesChanged(android.net.Network n, android.net.NetworkCapabilities c) {
                    // "có sóng" thường tới trước khi vào mạng được thật; VALIDATED = Android đã thử ra Internet
                    boolean ok = Build.VERSION.SDK_INT >= 23 && c.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_VALIDATED);
                    if (ok && !n.equals(validated)) {
                        validated = n;
                        mainH.removeCallbacks(netBackRun);
                        mainH.post(netBackRun);
                    }
                }
                @Override
                public void onLost(android.net.Network n) { if (n.equals(validated)) validated = null; }
            };
            cm.registerNetworkCallback(new android.net.NetworkRequest.Builder()
                    .addCapability(android.net.NetworkCapabilities.NET_CAPABILITY_INTERNET).build(), netCb);
        } catch (Throwable t) { netCb = null; }
    }

    private void unregisterNetCallback() {
        mainH.removeCallbacks(netBackRun);
        if (netCb == null) return;
        try { ((android.net.ConnectivityManager) getSystemService(Context.CONNECTIVITY_SERVICE)).unregisterNetworkCallback(netCb); } catch (Throwable ignored) { }
        netCb = null;
    }

    private final Runnable netBackRun = new Runnable() {
        public void run() {
            if (curState != State.LOST && !(curState == State.LOADING && retry.isRetrying())) return;
            android.util.Log.i("LamsRadio", "có mạng lại → nối ngay");
            retry.onPlayStart();
            connectStream(0);
        }
    };

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        ensureLoaded(this);
        if (intent == null || intent.getAction() == null) {
            // Không tự phát khi hệ thống khởi động lại service
            return START_NOT_STICKY;
        }
        String act = intent.getAction();
        if (ACT_PLAY.equals(act)) {
            int idx = intent.getIntExtra(EXTRA_IDX, curIndex);
            doPlay(idx);
        } else if (ACT_NEXT.equals(act)) {
            doPlay(RadioLogic.nextIndex(curIndex, cachedStations.size()));
        } else if (ACT_PREV.equals(act)) {
            doPlay(RadioLogic.prevIndex(curIndex, cachedStations.size()));
        } else if (ACT_STOP.equals(act)) {
            doStop(false);
        }
        return START_NOT_STICKY;
    }

    @Override
    public void onDestroy() {
        cancelTimers();
        releasePlayer();
        abandonAudioFocus();
        if (session != null) {
            try { session.setActive(false); } catch (Throwable ignored) { }
            try { session.release(); } catch (Throwable ignored) { }
            session = null;
        }
        if (instance == this) instance = null;
        if (curState != State.IDLE) {
            setStateAndNotify(State.STOPPED);
        }
        unregisterNetCallback();
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    // ── Core playback control (chạy trên main thread) ──

    private void initMediaSession() {
        try {
            session = new MediaSession(this, "LamsRadio");
            session.setFlags(MediaSession.FLAG_HANDLES_MEDIA_BUTTONS | MediaSession.FLAG_HANDLES_TRANSPORT_CONTROLS);
            session.setCallback(sessionCallback, mainH);
            updateMediaSession(State.IDLE, null);
        } catch (Throwable ignored) { }
    }

    private void doPlay(int idx) {
        ensureLoaded(this);
        int clamped = RadioLogic.clampIndex(idx, cachedStations.size());
        curIndex = clamped;
        saveStationIndex(this, clamped);
        resumeOnFocusGain = false;
        ducked = false;
        retry.onPlayStart();

        // Luôn gọi startForeground sớm khi nhận lệnh phát (bắt buộc với startForegroundService trên API 26+)
        startForegroundSafe(State.LOADING);

        if (!requestAudioFocus()) {
            doStop(false);
            return;
        }
        if (session != null) {
            try { session.setActive(true); } catch (Throwable ignored) { }
        }
        connectStream(0);
    }

    private void connectStream(int attempt) {
        cancelTimers();
        releasePlayer();
        final int gen = playerGen;
        RadioLogic.Station st = station();
        String url = st.urlForAttempt(attempt);

        setStateAndNotify(State.LOADING);
        updateMediaSession(State.LOADING, null);
        startForegroundSafe(State.LOADING);

        MediaPlayer mp = new MediaPlayer();
        player = mp;
        try {
            try {
                mp.setWakeMode(getApplicationContext(), PowerManager.PARTIAL_WAKE_LOCK);
            } catch (Throwable ignored) { }
            mp.setAudioAttributes(audioAttrs);
            mp.setOnPreparedListener(new MediaPlayer.OnPreparedListener() {
                @Override
                public void onPrepared(MediaPlayer p) {
                    if (gen != playerGen) return;
                    cancelWatchdog();
                    try {
                        applyVolumeTo(p);
                        p.start();
                        retry.onPlaying(SystemClock.elapsedRealtime());
                        scheduleStableReset(gen);
                        setStateAndNotify(State.PLAYING);
                        updateMediaSession(State.PLAYING, null);
                        startForegroundSafe(State.PLAYING);
                    } catch (Throwable t) {
                        handleDrop(gen);
                    }
                }
            });
            mp.setOnErrorListener(new MediaPlayer.OnErrorListener() {
                @Override
                public boolean onError(MediaPlayer p, int what, int extra) {
                    if (gen != playerGen) return true;
                    handleDrop(gen);
                    return true;
                }
            });
            mp.setOnCompletionListener(new MediaPlayer.OnCompletionListener() {
                @Override
                public void onCompletion(MediaPlayer p) {
                    if (gen != playerGen) return;
                    // Luồng radio trực tiếp kết thúc bất thường = rớt sóng
                    handleDrop(gen);
                }
            });
            mp.setOnInfoListener(new MediaPlayer.OnInfoListener() {
                @Override
                public boolean onInfo(MediaPlayer p, int what, int extra) {
                    if (gen != playerGen) return false;
                    if (what == MediaPlayer.MEDIA_INFO_BUFFERING_START) {
                        cancelStableReset();
                        setStateAndNotify(State.LOADING);
                        updateMediaSession(State.LOADING, null);
                        startForegroundSafe(State.LOADING);
                        scheduleWatchdog(gen, RadioLogic.WATCHDOG_TIMEOUT_MS);
                        return true;
                    } else if (what == MediaPlayer.MEDIA_INFO_BUFFERING_END) {
                        cancelWatchdog();
                        try {
                            if (p.isPlaying()) {
                                retry.onPlaying(SystemClock.elapsedRealtime());
                                scheduleStableReset(gen);
                                setStateAndNotify(State.PLAYING);
                                updateMediaSession(State.PLAYING, null);
                                startForegroundSafe(State.PLAYING);
                            }
                        } catch (Throwable ignored) { }
                        return true;
                    }
                    return false;
                }
            });
            mp.setDataSource(url);
            scheduleWatchdog(gen, RadioLogic.CONNECT_TIMEOUT_MS);
            mp.prepareAsync();
        } catch (Throwable t) {
            handleDrop(gen);
        }
    }

    private void handleDrop(int gen) {
        if (gen != playerGen) return;
        cancelTimers();
        releasePlayer();
        final int retryGen = playerGen;

        long delayMs = retry.onDrop(SystemClock.elapsedRealtime());
        if (delayMs < 0L) {
            // Quá 3 phút kể từ lúc rớt -> dừng hẳn chờ người dùng bấm phát
            abandonAudioFocus();
            stopForegroundSafe();
            setStateAndNotify(State.STOPPED);
            updateMediaSession(State.STOPPED, "Mất sóng quá 3 phút");
            return;
        }

        android.util.Log.i("LamsRadio", "rớt sóng, thử lại sau " + delayMs + " ms");
        setStateAndNotify(State.LOST);
        updateMediaSession(State.LOST, "Mất sóng · tự nối lại");
        startForegroundSafe(State.LOST);

        retryRun = new Runnable() {
            @Override
            public void run() {
                if (retryGen != playerGen) return;
                connectStream(retry.getAttemptCount());
            }
        };
        mainH.postDelayed(retryRun, delayMs);
    }

    /** Dừng phát: thả MediaPlayer, gỡ foreground, giữ MediaSession để bấm phát lại. */
    private void doStop(boolean keepFocus) {
        resumeOnFocusGain = false;
        ducked = false;
        retry.reset();
        cancelTimers();
        releasePlayer();
        if (!keepFocus) {
            abandonAudioFocus();
        }
        stopForegroundSafe();
        setStateAndNotify(State.STOPPED);
        updateMediaSession(State.STOPPED, null);
    }

    /** Dừng tạm do LOSS_TRANSIENT: thả MediaPlayer nhưng giữ cờ tự phát lại khi GAIN. */
    private void doPauseTransient() {
        boolean wasActive = (curState == State.PLAYING || curState == State.LOADING || curState == State.LOST);
        resumeOnFocusGain = wasActive;
        ducked = false;
        cancelTimers();
        releasePlayer();
        stopForegroundSafe();
        if (wasActive) {
            setStateAndNotify(State.STOPPED);
            updateMediaSession(State.STOPPED, null);
        }
    }

    private void releasePlayer() {
        playerGen++;
        final MediaPlayer old = player;
        player = null;
        if (old != null) {
            try { old.setOnPreparedListener(null); } catch (Throwable ignored) { }
            try { old.setOnErrorListener(null); } catch (Throwable ignored) { }
            try { old.setOnCompletionListener(null); } catch (Throwable ignored) { }
            try { old.setOnInfoListener(null); } catch (Throwable ignored) { }
            Thread t = new Thread(new Runnable() {
                @Override
                public void run() {
                    try { old.stop(); } catch (Throwable ignored) { }
                    try { old.reset(); } catch (Throwable ignored) { }
                    try { old.release(); } catch (Throwable ignored) { }
                }
            }, "radio-release");
            t.setDaemon(true);
            t.start();
        }
    }

    // ── Timers (watchdog 12s, stable reset 10s, retry) ──

    private void scheduleWatchdog(final int gen, long timeoutMs) {
        cancelWatchdog();
        watchdogRun = new Runnable() {
            @Override
            public void run() {
                if (gen != playerGen) return;
                handleDrop(gen);
            }
        };
        mainH.postDelayed(watchdogRun, timeoutMs);
    }

    private void cancelWatchdog() {
        if (watchdogRun != null) {
            mainH.removeCallbacks(watchdogRun);
            watchdogRun = null;
        }
    }

    private void scheduleStableReset(final int gen) {
        cancelStableReset();
        stableRun = new Runnable() {
            @Override
            public void run() {
                if (gen != playerGen) return;
                retry.checkStable(SystemClock.elapsedRealtime());
            }
        };
        mainH.postDelayed(stableRun, RadioLogic.STABLE_RESET_MS);
    }

    private void cancelStableReset() {
        if (stableRun != null) {
            mainH.removeCallbacks(stableRun);
            stableRun = null;
        }
    }

    private void cancelTimers() {
        cancelWatchdog();
        cancelStableReset();
        if (retryRun != null) {
            mainH.removeCallbacks(retryRun);
            retryRun = null;
        }
    }

    // ── Audio Focus ──

    private boolean requestAudioFocus() {
        if (audioManager == null) return true;
        // Luôn xin lại: sau LOSS_TRANSIENT (cuộc gọi…) cờ cũ còn true nhưng nguồn khác đang giữ quyền
        abandonAudioFocus();
        int res;
        if (Build.VERSION.SDK_INT >= 26) {
            AudioFocusRequest req = new AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
                    .setAudioAttributes(audioAttrs)
                    .setAcceptsDelayedFocusGain(false)
                    .setWillPauseWhenDucked(false)
                    .setOnAudioFocusChangeListener(focusListener, mainH)
                    .build();
            focusRequestObj = req;
            res = audioManager.requestAudioFocus(req);
        } else {
            res = audioManager.requestAudioFocus(focusListener, AudioManager.STREAM_MUSIC, AudioManager.AUDIOFOCUS_GAIN);
        }
        hasAudioFocus = (res == AudioManager.AUDIOFOCUS_REQUEST_GRANTED);
        return hasAudioFocus;
    }

    private void abandonAudioFocus() {
        if (audioManager == null || !hasAudioFocus) return;
        try {
            if (Build.VERSION.SDK_INT >= 26 && focusRequestObj instanceof AudioFocusRequest) {
                audioManager.abandonAudioFocusRequest((AudioFocusRequest) focusRequestObj);
            } else {
                audioManager.abandonAudioFocus(focusListener);
            }
        } catch (Throwable ignored) { }
        hasAudioFocus = false;
    }

    private void handleFocusChange(int focusChange) {
        if (focusChange == AudioManager.AUDIOFOCUS_LOSS) {
            hasAudioFocus = false;
            doStop(true);
        } else if (focusChange == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT) {
            doPauseTransient();
        } else if (focusChange == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK) {
            ducked = true;
            applyVolumeTo(player);
        } else if (focusChange == AudioManager.AUDIOFOCUS_GAIN) {
            hasAudioFocus = true;
            ducked = false;
            if (resumeOnFocusGain) {
                resumeOnFocusGain = false;
                doPlay(curIndex);
            } else {
                applyVolumeTo(player);
            }
        }
    }

    private void applyVolumeTo(MediaPlayer p) {
        if (p == null) return;
        float v = ducked ? VOL_DUCK : VOL_FULL;
        try { p.setVolume(v, v); } catch (Throwable ignored) { }
    }

    // ── MediaSession & Notification ──

    private void updateMediaSession(State st, String errMsg) {
        if (session == null) return;
        try {
            RadioLogic.Station cur = station();
            MediaMetadata meta = new MediaMetadata.Builder()
                    .putString(MediaMetadata.METADATA_KEY_TITLE, cur.name)
                    .putString(MediaMetadata.METADATA_KEY_ARTIST, cur.freq)
                    .putString(MediaMetadata.METADATA_KEY_ALBUM, "Lams Lab Radio")
                    .build();
            session.setMetadata(meta);

            int pbState;
            float speed = 0f;
            if (st == State.PLAYING) {
                pbState = PlaybackState.STATE_PLAYING;
                speed = 1f;
            } else if (st == State.LOADING) {
                pbState = PlaybackState.STATE_BUFFERING;
            } else if (st == State.LOST || (st == State.STOPPED && errMsg != null)) {
                pbState = PlaybackState.STATE_ERROR;
            } else {
                pbState = PlaybackState.STATE_PAUSED;
            }
            long actions = PlaybackState.ACTION_PLAY
                    | PlaybackState.ACTION_PAUSE
                    | PlaybackState.ACTION_PLAY_PAUSE
                    | PlaybackState.ACTION_STOP
                    | PlaybackState.ACTION_SKIP_TO_NEXT
                    | PlaybackState.ACTION_SKIP_TO_PREVIOUS;
            PlaybackState.Builder pb = new PlaybackState.Builder()
                    .setActions(actions)
                    .setState(pbState, PlaybackState.PLAYBACK_POSITION_UNKNOWN, speed);
            if (errMsg != null) {
                pb.setErrorMessage(errMsg);
            }
            session.setPlaybackState(pb.build());
        } catch (Throwable ignored) { }
    }

    private void startForegroundSafe(State st) {
        try {
            Notification.Builder b;
            if (Build.VERSION.SDK_INT >= 26) {
                NotificationManager nm = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
                if (nm != null) {
                    nm.createNotificationChannel(new NotificationChannel(NOTIF_CH, "Lams Lab Radio", NotificationManager.IMPORTANCE_LOW));
                }
                b = new Notification.Builder(this, NOTIF_CH);
            } else {
                b = new Notification.Builder(this);
            }
            RadioLogic.Station cur = station();
            String sub;
            if (st == State.PLAYING) sub = cur.freq + " · Trực tiếp";
            else if (st == State.LOADING) sub = cur.freq + " · Đang nối…";
            else if (st == State.LOST) sub = cur.freq + " · Mất sóng · tự nối lại";
            else sub = cur.freq;

            Intent launch = new Intent(this, HomeActivity.class);
            launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_REORDER_TO_FRONT);
            int piFlags = PendingIntent.FLAG_UPDATE_CURRENT | (Build.VERSION.SDK_INT >= 23 ? PendingIntent.FLAG_IMMUTABLE : 0);
            PendingIntent pi = PendingIntent.getActivity(this, NOTIF_ID, launch, piFlags);

            b.setContentTitle(cur.name)
                    .setContentText(sub)
                    .setSmallIcon(R.mipmap.ic_launcher)
                    .setContentIntent(pi)
                    .setOngoing(true);
            Notification n = b.build();
            if (Build.VERSION.SDK_INT >= 29) {
                startForeground(NOTIF_ID, n, FGS_TYPE_MEDIA_PLAYBACK);
            } else {
                startForeground(NOTIF_ID, n);
            }
        } catch (Throwable ignored) { }
    }

    private void stopForegroundSafe() {
        try {
            stopForeground(true);
        } catch (Throwable ignored) { }
    }
}

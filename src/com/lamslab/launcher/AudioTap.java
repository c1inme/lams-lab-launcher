package com.lamslab.launcher;

import android.content.Context;
import android.media.audiofx.Visualizer;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Process;
import android.os.SystemClock;

import org.json.JSONObject;

/**
 * 2.3.63: Bọc android.media.audiofx.Visualizer chạy hoàn toàn trên HandlerThread riêng.
 *
 * - Poll getFft() ~30 lần/giây (33 ms), không dùng callback vì trần ~20 Hz.
 * - captureSize 1024 (kẹp theo getCaptureSizeRange()), SCALING_MODE_NORMALIZED.
 * - Thử phiên 0 trước; phiên 0 lỗi hoặc toàn 0 > 3 s khi đang phát -> thử phiên nhạc gần nhất
 *   từ SoundFx -> rồi quay lại thử phiên 0, tối đa mỗi 10 s một lần.
 * - Mọi lời gọi Visualizer bọc try/catch, luôn release trên HandlerThread, không bao giờ gọi trên main thread.
 * - KHÔNG lưu, không ghi file, không gửi âm thanh đi đâu, không đụng bộ EQ của SoundFx.
 */
public final class AudioTap {
    public interface Listener {
        void onSpectrum(float[] bands28, float bassEnergy, float totalEnergy, float bassOnset, boolean hasSignal);
    }

    private static final long POLL_INTERVAL_MS = 33L;       // ~30 Hz
    private static final long RETRY_WAIT_MS = 250L;         // nhịp chờ khi chưa mở được Visualizer
    private static final long ZERO_FALLBACK_MS = 3000L;     // toàn 0 > 3 s -> đổi phiên
    private static final long SWITCH_COOLDOWN_MS = 10000L;  // luân phiên thử lại mỗi 10 s

    private final Context appCtx;
    private final AudioSpectrum spectrum = new AudioSpectrum();
    private final Object stateLock = new Object();

    private HandlerThread thread;
    private Handler bgHandler;
    private volatile Listener listener;
    private volatile boolean wantRun = false;
    private volatile boolean destroyed = false;

    // Trạng thái nội bộ – CHỈ đọc/ghi trên HandlerThread
    private Visualizer vis;
    private byte[] fftBuf;
    private int currentSession = -1;
    private int sampleRateHz = 44100;
    private boolean active = false;
    private boolean triedMusicOnce = false;
    private long zeroSinceMs = 0L;
    private long lastSwitchAtMs = 0L;
    private long lastOpenFailAtMs = 0L;

    // Bộ đếm chẩn đoán an toàn luồng (đọc từ HomeActivity sau ~8 s phát nhạc)
    private int diagTotalPolls = 0;
    private int diagNonZeroPolls = 0;
    private int diagSession = -1;
    private int diagRate = 0;
    private String diagReason = "idle";

    private final Runnable syncRun = new Runnable() {
        public void run() {
            syncOnBg();
        }
    };

    private final Runnable pollRun = new Runnable() {
        public void run() {
            pollOnBg();
        }
    };

    private final Runnable destroyRun = new Runnable() {
        public void run() {
            active = false;
            releaseVisOnBg();
            HandlerThread t = thread;
            thread = null;
            bgHandler = null;
            if (t != null) {
                try { t.quitSafely(); } catch (Throwable ignored) { }
            }
        }
    };

    public AudioTap(Context ctx) {
        this.appCtx = ctx.getApplicationContext();
    }

    public void setListener(Listener l) {
        this.listener = l;
    }

    /** Bắt đầu poll trên HandlerThread (gọi nhiều lần vẫn an toàn). */
    public synchronized void start() {
        if (destroyed) return;
        wantRun = true;
        ensureThreadLocked();
        Handler h = bgHandler;
        if (h != null) {
            h.removeCallbacks(syncRun);
            h.post(syncRun);
        }
    }

    /** Dừng poll và nhả Visualizer trên HandlerThread (gọi nhiều lần vẫn an toàn). */
    public synchronized void stop() {
        wantRun = false;
        Handler h = bgHandler;
        if (h != null) {
            h.removeCallbacks(pollRun);
            h.removeCallbacks(syncRun);
            h.post(syncRun);
        }
    }

    /** Huỷ hẳn HandlerThread khi Activity bị huỷ (nhả Visualizer trên luồng nền, không block main thread). */
    public synchronized void destroy() {
        wantRun = false;
        destroyed = true;
        listener = null;
        Handler h = bgHandler;
        if (h != null) {
            h.removeCallbacksAndMessages(null);
            h.post(destroyRun);
        }
    }

    /** Điền chẩn đoán {ok, session, rate, reason, nonzero_pct} (không kèm tên bài hay âm thanh). */
    public void fillDiag(JSONObject out) {
        if (out == null) return;
        int total, nonZero, sid, rate;
        String reason;
        synchronized (stateLock) {
            total = diagTotalPolls;
            nonZero = diagNonZeroPolls;
            sid = diagSession;
            rate = diagRate;
            reason = diagReason;
        }
        int pct = total > 0 ? Math.round((nonZero * 100f) / total) : 0;
        boolean ok = nonZero > 0;
        String finalReason = reason;
        if (ok) {
            finalReason = sid > 0 ? "ok_music_session" : "ok";
        } else if (total > 0 && ("ok".equals(reason) || "idle".equals(reason))) {
            finalReason = "all_zero";
        }
        try {
            out.put("ok", ok);
            out.put("session", sid);
            out.put("rate", rate);
            out.put("reason", finalReason);
            out.put("nonzero_pct", pct);
        } catch (Throwable ignored) { }
    }

    private void ensureThreadLocked() {
        if (thread != null && bgHandler != null) return;
        HandlerThread t = new HandlerThread("LamsAudioTap", Process.THREAD_PRIORITY_BACKGROUND);
        t.start();
        thread = t;
        bgHandler = new Handler(t.getLooper());
    }

    private void syncOnBg() {
        Handler h = bgHandler;
        if (!wantRun || destroyed) {
            if (h != null) h.removeCallbacks(pollRun);
            releaseVisOnBg();
            active = false;
            spectrum.reset();
            return;
        }
        if (active) return;

        active = true;
        triedMusicOnce = false;
        zeroSinceMs = 0L;
        lastSwitchAtMs = 0L;
        lastOpenFailAtMs = 0L;
        spectrum.reset();

        // Thử phiên 0 trước; nếu lỗi thì thử ngay phiên nhạc gần nhất từ SoundFx (nếu có)
        long now = SystemClock.uptimeMillis();
        if (!openVisOnBg(0, now)) {
            int msid = readMusicSessionId();
            if (msid > 0) {
                triedMusicOnce = true;
                openVisOnBg(msid, now);
            }
        }
        if (h != null) {
            h.removeCallbacks(pollRun);
            h.post(pollRun);
        }
    }

    private void pollOnBg() {
        Handler h = bgHandler;
        if (!wantRun || destroyed || !active || h == null) {
            releaseVisOnBg();
            active = false;
            return;
        }

        long now = SystemClock.uptimeMillis();

        // Nếu Visualizer chưa mở được -> thử luân phiên phiên 0 <-> phiên nhạc mỗi 10 s
        if (vis == null) {
            if (now - lastOpenFailAtMs >= SWITCH_COOLDOWN_MS) {
                int nextSid = pickAlternateSession(currentSession);
                openVisOnBg(nextSid, now);
            }
            h.postDelayed(pollRun, vis != null ? POLL_INTERVAL_MS : RETRY_WAIT_MS);
            return;
        }

        int rc;
        try {
            rc = vis.getFft(fftBuf);
        } catch (Throwable t) {
            updateDiagError("fft_ex:" + shortErr(t));
            releaseVisOnBg();
            handleOpenOrFftFailureOnBg(now);
            h.postDelayed(pollRun, vis != null ? POLL_INTERVAL_MS : RETRY_WAIT_MS);
            return;
        }

        if (rc != Visualizer.SUCCESS) {
            updateDiagError("fft_err:" + rc);
            releaseVisOnBg();
            handleOpenOrFftFailureOnBg(now);
            h.postDelayed(pollRun, vis != null ? POLL_INTERVAL_MS : RETRY_WAIT_MS);
            return;
        }

        boolean anyNonZero = false;
        byte[] buf = fftBuf;
        for (int i = 0; i < buf.length; i++) {
            if (buf[i] != 0) {
                anyNonZero = true;
                break;
            }
        }

        synchronized (stateLock) {
            diagTotalPolls++;
            if (anyNonZero) diagNonZeroPolls++;
            diagSession = currentSession;
            diagRate = sampleRateHz;
            if (anyNonZero) diagReason = "ok";
        }

        spectrum.process(buf, sampleRateHz, now);

        Listener l = listener;
        if (l != null) {
            l.onSpectrum(
                    spectrum.bandsView(),
                    spectrum.getBassEnergy(),
                    spectrum.getTotalEnergy(),
                    spectrum.getBassOnset(),
                    spectrum.hasSignal());
        }

        // Toàn 0 trên 3 s -> đổi sang phiên nhạc gần nhất từ SoundFx -> rồi quay lại phiên 0 mỗi 10 s
        if (anyNonZero) {
            zeroSinceMs = 0L;
        } else {
            if (zeroSinceMs == 0L) zeroSinceMs = now;
            if (now - zeroSinceMs >= ZERO_FALLBACK_MS) {
                boolean firstZeroSwitch = (currentSession == 0 && !triedMusicOnce);
                boolean cooldownOk = (now - lastSwitchAtMs >= SWITCH_COOLDOWN_MS);
                if (firstZeroSwitch || cooldownOk) {
                    int nextSid = pickAlternateSession(currentSession);
                    if (nextSid != currentSession) {
                        if (nextSid > 0) triedMusicOnce = true;
                        openVisOnBg(nextSid, now);
                        zeroSinceMs = 0L;
                    } else {
                        // Chưa có phiên nhạc riêng (msid == 0): đợi 10 s mới kiểm lại
                        lastSwitchAtMs = now;
                    }
                }
            }
        }

        h.postDelayed(pollRun, POLL_INTERVAL_MS);
    }

    private void handleOpenOrFftFailureOnBg(long now) {
        if (currentSession == 0 && !triedMusicOnce) {
            int msid = readMusicSessionId();
            if (msid > 0) {
                triedMusicOnce = true;
                if (openVisOnBg(msid, now)) return;
            }
        }
        lastOpenFailAtMs = now;
    }

    private int pickAlternateSession(int curSid) {
        int msid = readMusicSessionId();
        if (curSid == 0) {
            return msid > 0 ? msid : 0;
        }
        return 0;
    }

    private int readMusicSessionId() {
        try {
            return SoundFx.get(appCtx).lastMusicSessionId();
        } catch (Throwable ignored) {
            return 0;
        }
    }

    private boolean openVisOnBg(int sid, long now) {
        releaseVisOnBg();
        currentSession = sid;
        lastSwitchAtMs = now;
        Visualizer v = null;
        try {
            v = new Visualizer(sid);
            try { v.setEnabled(false); } catch (Throwable ignored) { }

            int targetSize = 1024;
            try {
                int[] range = Visualizer.getCaptureSizeRange();
                if (range != null && range.length >= 2) {
                    if (targetSize < range[0]) targetSize = range[0];
                    if (targetSize > range[1]) targetSize = range[1];
                }
            } catch (Throwable ignored) { }

            v.setCaptureSize(targetSize);
            try {
                v.setScalingMode(Visualizer.SCALING_MODE_NORMALIZED);
            } catch (Throwable ignored) { }

            int rc = v.setEnabled(true);
            if (rc != Visualizer.SUCCESS) {
                updateDiagError("enable_err:" + rc);
                safeRelease(v);
                lastOpenFailAtMs = now;
                return false;
            }

            int actualSize = targetSize;
            try {
                int s = v.getCaptureSize();
                if (s >= 128) actualSize = s;
            } catch (Throwable ignored) { }

            int srHz = 44100;
            try {
                srHz = AudioSpectrum.milliHzToHz(v.getSamplingRate());
            } catch (Throwable ignored) { }

            if (fftBuf == null || fftBuf.length != actualSize) {
                fftBuf = new byte[actualSize];
            }
            vis = v;
            sampleRateHz = srHz;
            zeroSinceMs = 0L;
            synchronized (stateLock) {
                diagSession = sid;
                diagRate = srHz;
                if (diagNonZeroPolls == 0) diagReason = "opened";
            }
            return true;
        } catch (Throwable t) {
            updateDiagError("open_ex:" + shortErr(t));
            safeRelease(v);
            lastOpenFailAtMs = now;
            return false;
        }
    }

    private void releaseVisOnBg() {
        Visualizer v = vis;
        vis = null;
        safeRelease(v);
    }

    private static void safeRelease(Visualizer v) {
        if (v == null) return;
        try { v.setEnabled(false); } catch (Throwable ignored) { }
        try { v.release(); } catch (Throwable ignored) { }
    }

    private void updateDiagError(String reason) {
        synchronized (stateLock) {
            diagSession = currentSession;
            diagRate = sampleRateHz;
            if (diagNonZeroPolls == 0) diagReason = reason;
        }
    }

    private static String shortErr(Throwable t) {
        if (t == null) return "err";
        String n = t.getClass().getSimpleName();
        return n != null && n.length() > 0 ? n : "err";
    }
}

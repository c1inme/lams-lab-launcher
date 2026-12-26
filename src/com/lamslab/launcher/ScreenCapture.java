package com.lamslab.launcher;

import android.Manifest;
import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.PixelFormat;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.hardware.display.DisplayManager;
import android.hardware.display.VirtualDisplay;
import android.media.AudioAttributes;
import android.media.AudioFormat;
import android.media.AudioManager;
import android.media.AudioPlaybackCaptureConfiguration;
import android.media.AudioRecord;
import android.media.Image;
import android.media.ImageReader;
import android.media.MediaCodec;
import android.media.MediaCodecInfo;
import android.media.MediaFormat;
import android.media.MediaMuxer;
import android.media.MediaRecorder;
import android.media.projection.MediaProjection;
import android.media.projection.MediaProjectionManager;
import android.net.ConnectivityManager;
import android.net.NetworkInfo;
import android.os.Build;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.provider.Settings;
import android.util.DisplayMetrics;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.Surface;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.io.FileOutputStream;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.TimeUnit;

/**
 * 2.1.79: Quay màn hình + chụp hình trên box (phần Box trong design-capture.md).
 * - Nút nổi góc trên-trái (54px, bán trong suốt, kéo được, nhớ vị trí), đè lên app khác (TYPE_APPLICATION_OVERLAY);
 *   thiếu quyền SYSTEM_ALERT_WINDOW thì thử cấp qua su appops, vẫn thiếu → rơi về gắn trong launcher.
 * - Menu 2 lựa chọn: Chụp · Quay; đang quay: nút đỏ nhấp nháy + mm:ss, chạm = dừng.
 * - Thứ tự quay: (1) MediaProjection + MediaCodec/AudioPlaybackCapture (+ micro tuỳ chọn) → MediaMuxer;
 *   (2) MediaProjection + MediaRecorder (H.264 720p 30fps 4 Mbps); (3) dự phòng root su -c screenrecord.
 * - Chụp: MediaProjection + ImageReader 1 khung PNG; dự phòng su -c screencap -p.
 * - Không quay khi đang có cuộc gọi; giọng ngắn "Bắt đầu quay" / "Đã lưu".
 * - Tải lên nền theo chunk 5 MB (resume) qua CaptureUpload.Queue.
 */
final class ScreenCapture {
    static final int REQ_MEDIA_PROJ = 53;
    static final int REQ_RECORD_AUDIO = 54;

    static final String PREF_ENABLED = "cap_enabled";
    static final String PREF_MAX_MIN = "cap_max_min";
    static final String PREF_MIC = "cap_mic";
    static final String PREF_AUTO_UPLOAD = "cap_auto_upload";
    static final String PREF_DEL_AFTER = "capture_del_after";
    static final String PREF_BTN_X = "cap_btn_x";
    static final String PREF_BTN_Y = "cap_btn_y";
    static final int[] MAX_MIN_OPTS = {1, 3, 5, 10};

    private static final int ACTION_NONE = 0;
    private static final int ACTION_SHOT = 1;
    private static final int ACTION_VIDEO = 2;

    interface Host {
        Activity activity();
        FrameLayout fallbackRoot();
        boolean isActivityResumed();
        void speak(String text);
        void onFilesChanged();
    }

    private static final long AUTO_UPLOAD_MIN_INTERVAL_MS = 60_000L;

    private final Host host;
    private final Context appCtx;
    private final SharedPreferences prefs;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final File stateDir;
    private final CaptureUpload.Queue uploadQueue;
    private final Set<String> uploadedOk = Collections.synchronizedSet(new HashSet<String>());
    private long lastAutoUploadMs = -1L;

    // Overlay & UI
    private WindowManager wm;
    private View floatBtn;
    private WindowManager.LayoutParams floatLp;
    private boolean floatInWm;
    private ImageView floatIcon;
    private View recDot;
    private TextView recTimerTv;
    private View menuView;
    private boolean menuInWm;
    private View savedCard;
    private boolean savedCardInWm;
    private final Runnable hideSavedCardRun = new Runnable() { public void run() { dismissSavedCard(); } };

    // Trạng thái quay / chụp
    private int pendingAction = ACTION_NONE;
    private boolean busyShot = false;
    private volatile boolean recording = false;
    private volatile boolean stopping = false;
    private boolean triedOverlaySu = false;
    private long recStartMs = 0;
    private int recWidth = 1280, recHeight = 720;
    private volatile File activeFile;
    private String activeNote = "";
    private ActiveRecorder activeRecorder;
    private MediaProjection activeProjection;
    private boolean blinkOn = true;

    private final Runnable recTick = new Runnable() {
        public void run() {
            if (!recording) return;
            blinkOn = !blinkOn;
            if (recDot != null) recDot.setAlpha(blinkOn ? 1f : 0.2f);
            int sec = (int) Math.max(0, (SystemClock.elapsedRealtime() - recStartMs) / 1000L);
            if (recTimerTv != null) recTimerTv.setText(String.format(Locale.US, "%02d:%02d", sec / 60, sec % 60));
            if (isInCall(appCtx)) {
                toast("Có cuộc gọi đến, đã dừng quay");
                stopRecording();
                return;
            }
            int maxSec = maxMinutes() * 60;
            if (sec >= maxSec) {
                stopRecording();
                return;
            }
            main.postDelayed(this, 500);
        }
    };

    ScreenCapture(Host host, SharedPreferences prefs) {
        this.host = host;
        this.appCtx = host.activity().getApplicationContext();
        this.prefs = prefs;
        this.wm = (WindowManager) appCtx.getSystemService(Context.WINDOW_SERVICE);
        this.stateDir = new File(appCtx.getFilesDir(), "capture-state");
        this.uploadQueue = new CaptureUpload.Queue(CloudClient.captureTransport());
    }

    // ───────────── cài đặt & truy vấn trạng thái ─────────────

    boolean isEnabled() { return prefs.getBoolean(PREF_ENABLED, false); }
    boolean isMicEnabled() { return prefs.getBoolean(PREF_MIC, false); }
    boolean isAutoUpload() { return prefs.getBoolean(PREF_AUTO_UPLOAD, false); }
    boolean isDeleteAfterUpload() { return prefs.getBoolean(PREF_DEL_AFTER, true); }
    boolean isRecording() { return recording; }

    int maxMinutes() {
        int m = prefs.getInt(PREF_MAX_MIN, 5);
        for (int v : MAX_MIN_OPTS) if (v == m) return m;
        return 5;
    }

    int maxMinutesIndex() {
        int m = maxMinutes();
        for (int i = 0; i < MAX_MIN_OPTS.length; i++) if (MAX_MIN_OPTS[i] == m) return i;
        return 2;
    }

    void setEnabled(boolean on) {
        prefs.edit().putBoolean(PREF_ENABLED, on).apply();
        if (on) {
            if (!canDrawOverlays() && !triedOverlaySu) {
                triedOverlaySu = true;
                new Thread(new Runnable() {
                    public void run() {
                        runSu("appops set " + appCtx.getPackageName() + " SYSTEM_ALERT_WINDOW allow", 2000);
                        main.post(new Runnable() { public void run() { syncOverlay(); } });
                    }
                }).start();
            }
            syncOverlay();
        } else {
            if (recording) stopRecording();
            dismissMenu();
            dismissSavedCard();
            removeFloatingButton();
        }
    }

    void setMaxMinutesIndex(int idx) {
        int i = Math.max(0, Math.min(MAX_MIN_OPTS.length - 1, idx));
        prefs.edit().putInt(PREF_MAX_MIN, MAX_MIN_OPTS[i]).apply();
    }

    void setMicEnabled(boolean on) {
        prefs.edit().putBoolean(PREF_MIC, on).apply();
        if (on) ensureRecordAudioPerm(true);
    }

    void setAutoUpload(boolean on) {
        prefs.edit().putBoolean(PREF_AUTO_UPLOAD, on).apply();
        if (on) maybeAutoUploadPending();
    }

    void setDeleteAfterUpload(boolean on) {
        prefs.edit().putBoolean(PREF_DEL_AFTER, on).apply();
    }

    static boolean isInCall(Context ctx) {
        try {
            AudioManager am = (AudioManager) ctx.getSystemService(Context.AUDIO_SERVICE);
            if (am != null) {
                int m = am.getMode();
                if (m == AudioManager.MODE_IN_CALL || m == AudioManager.MODE_IN_COMMUNICATION || m == AudioManager.MODE_RINGTONE) {
                    return true;
                }
            }
        } catch (Throwable ignored) { }
        return false;
    }

    private boolean canDrawOverlays() {
        try {
            return Build.VERSION.SDK_INT < 23 || Settings.canDrawOverlays(appCtx);
        } catch (Throwable t) {
            return false;
        }
    }

    private boolean hasRecordAudio() {
        try {
            return Build.VERSION.SDK_INT < 23 || appCtx.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED;
        } catch (Throwable t) {
            return false;
        }
    }

    private void ensureRecordAudioPerm(boolean askDialog) {
        if (hasRecordAudio()) return;
        new Thread(new Runnable() {
            public void run() {
                runSu("pm grant " + appCtx.getPackageName() + " android.permission.RECORD_AUDIO", 2000);
            }
        }).start();
        if (askDialog && Build.VERSION.SDK_INT >= 23) {
            try {
                Activity a = host.activity();
                if (a != null && !a.isFinishing()) {
                    a.requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, REQ_RECORD_AUDIO);
                }
            } catch (Throwable ignored) { }
        }
    }

    // ───────────── thư mục lưu & danh sách tệp ─────────────

    File primaryDir() {
        try {
            return new File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MOVIES), "LamsCapture");
        } catch (Throwable t) {
            return new File("/sdcard/Movies/LamsCapture");
        }
    }

    File fallbackDir() {
        try {
            File ext = appCtx.getExternalFilesDir(Environment.DIRECTORY_MOVIES);
            if (ext != null) return new File(ext, "LamsCapture");
        } catch (Throwable ignored) { }
        return new File(appCtx.getFilesDir(), "LamsCapture");
    }

    private File ensureCaptureDir() {
        File p = primaryDir();
        try {
            if (!p.exists()) p.mkdirs();
            if (p.isDirectory() && p.canWrite()) return p;
        } catch (Throwable ignored) { }
        try {
            runSu("mkdir -p '" + p.getAbsolutePath() + "' && chmod 777 '" + p.getAbsolutePath() + "'", 2000);
            if (p.isDirectory() && p.canWrite()) return p;
        } catch (Throwable ignored) { }
        File fb = fallbackDir();
        try { if (!fb.exists()) fb.mkdirs(); } catch (Throwable ignored) { }
        return fb;
    }

    List<File> listCaptureFiles() {
        List<File> out = new ArrayList<File>();
        Set<String> seen = new HashSet<String>();
        File[] dirs = new File[]{primaryDir(), fallbackDir()};
        for (File d : dirs) {
            if (d == null || !d.isDirectory()) continue;
            File[] fs = null;
            try { fs = d.listFiles(); } catch (Throwable ignored) { }
            if (fs == null) continue;
            for (File f : fs) {
                if (f == null || !f.isFile() || f.length() <= 0) continue;
                if (!CaptureUpload.isCaptureFile(f.getName())) continue;
                String key;
                try { key = f.getCanonicalPath(); } catch (Throwable t) { key = f.getAbsolutePath(); }
                if (seen.add(key)) out.add(f);
            }
        }
        Collections.sort(out, new Comparator<File>() {
            public int compare(File a, File b) {
                int c = Long.compare(b.lastModified(), a.lastModified());
                return c != 0 ? c : b.getName().compareTo(a.getName());
            }
        });
        return out;
    }

    private CaptureUpload.FileStateStore stateStore(File f) {
        return new CaptureUpload.FileStateStore(f != null ? f.getParentFile() : null, stateDir);
    }

    private static String uploadOkKey(File f) {
        return f.getName() + "|" + f.length() + "|" + f.lastModified();
    }

    CaptureUpload.State loadState(File f) {
        if (f == null) return null;
        return stateStore(f).load(f.getName());
    }

    private void saveCaptureMeta(File f, int durationS, int w, int h, String note) {
        if (f == null) return;
        CaptureUpload.FileStateStore st = stateStore(f);
        CaptureUpload.State s = st.load(f.getName());
        if (s == null) s = new CaptureUpload.State();
        s.fileBytes = f.length();
        s.fileMtime = f.lastModified();
        s.durationS = durationS;
        s.width = w;
        s.height = h;
        s.note = note == null ? "" : note;
        st.save(f.getName(), s);
    }

    private boolean isActiveRecordingFile(File f) {
        if (f == null) return false;
        File af = activeFile;
        return (recording || stopping) && af != null && af.getAbsolutePath().equals(f.getAbsolutePath());
    }

    boolean deleteCapture(File f) {
        if (f == null) return false;
        String okKey = uploadOkKey(f);
        boolean ok = false;
        try { ok = f.delete(); } catch (Throwable ignored) { }
        if (!ok && f.exists()) {
            runSu("rm -f '" + f.getAbsolutePath() + "'", 2000);
            ok = !f.exists();
        }
        if (ok || !f.exists()) {
            uploadedOk.remove(okKey);
            try {
                stateStore(f).remove(f.getName());
            } catch (Throwable ignored) { }
        }
        notifyFilesChanged();
        return ok;
    }

    boolean isUploading(String fileName) { return uploadQueue.isActive(fileName); }
    int uploadProgressPct(String fileName) { return uploadQueue.progressPct(fileName); }

    void uploadFile(final File f, final boolean userInitiated) {
        if (f == null || !f.isFile()) {
            if (userInitiated) toast("Không tìm thấy tệp");
            return;
        }
        if (!CloudClient.connected()) {
            if (userInitiated) toast("Chưa cấu hình máy chủ tải lên — tệp đã lưu cục bộ trên máy");
            return;
        }
        final String okKey = uploadOkKey(f);
        if (uploadedOk.contains(okKey)) {
            if (userInitiated) toast("Đã tải lên");
            return;
        }
        CaptureUpload.State st = loadState(f);
        CaptureUpload.Meta meta = new CaptureUpload.Meta(
                CaptureUpload.kindForName(f.getName()),
                CaptureUpload.mimeForName(f.getName()),
                st != null ? st.durationS : 0,
                st != null ? st.width : 0,
                st != null ? st.height : 0,
                st != null ? st.note : ""
        );
        boolean added = uploadQueue.enqueue(f, meta, stateStore(f), new CaptureUpload.QueueCallback() {
            public void onStateChanged(final String fileName, final CaptureUpload.UploadResult finished) {
                boolean deletedAfter = false;
                if (finished != null && finished.ok) {
                    uploadedOk.add(okKey);
                    if (isDeleteAfterUpload() && !isActiveRecordingFile(f)) {
                        deletedAfter = deleteCapture(f);
                    }
                }
                final boolean didDel = deletedAfter;
                main.post(new Runnable() {
                    public void run() {
                        if (finished != null && userInitiated) {
                            if (finished.ok) {
                                toast(didDel ? "Đã tải lên và xoá trên máy" : "Đã tải lên");
                            } else {
                                toast("Tải lên lỗi: " + finished.error);
                            }
                        }
                        if (!didDel) notifyFilesChanged();
                    }
                });
            }
        });
        if (added && userInitiated) toast("Đang tải lên ở nền…");
    }

    void maybeAutoUploadPending() {
        if (!isAutoUpload() || !CloudClient.connected() || !hasNetwork()) return;
        long now = SystemClock.elapsedRealtime();
        if (lastAutoUploadMs >= 0L && now - lastAutoUploadMs < AUTO_UPLOAD_MIN_INTERVAL_MS) return;
        lastAutoUploadMs = now;
        List<File> files = listCaptureFiles();
        for (File f : files) {
            if (uploadedOk.contains(uploadOkKey(f))) continue;
            CaptureUpload.State s = loadState(f);
            if (s != null && s.done) continue;
            uploadFile(f, false);
        }
    }

    private boolean hasNetwork() {
        try {
            ConnectivityManager cm = (ConnectivityManager) appCtx.getSystemService(Context.CONNECTIVITY_SERVICE);
            NetworkInfo ni = cm == null ? null : cm.getActiveNetworkInfo();
            return ni != null && ni.isConnected();
        } catch (Throwable t) {
            return true;
        }
    }

    // ───────────── nút nổi (overlay đè app khác, rơi về trong launcher) ─────────────

    void syncOverlay() {
        if (!isEnabled() && !recording) {
            removeFloatingButton();
            return;
        }
        boolean wantWm = canDrawOverlays() && wm != null;
        if (floatBtn != null && floatInWm == wantWm) {
            updateFloatingButtonVisual();
            return;
        }
        removeFloatingButton();
        attachFloatingButton(wantWm);
        if (camHide) setFloatVisible(true);
    }

    /** Gọi sau khi HomeActivity.build() dựng lại root (chỉ tác dụng khi đang chạy chế độ rơi về trong launcher). */
    void reattachFallbackIfNeeded() {
        if (!isEnabled() && !recording) return;
        if (floatBtn != null && !floatInWm) {
            FrameLayout root = host.fallbackRoot();
            if (root != null && floatBtn.getParent() != root) {
                try {
                    if (floatBtn.getParent() instanceof ViewGroup) ((ViewGroup) floatBtn.getParent()).removeView(floatBtn);
                    int x = clampX(prefs.getInt(PREF_BTN_X, 24));
                    int y = clampY(prefs.getInt(PREF_BTN_Y, 24));
                    FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, 54, Gravity.TOP | Gravity.START);
                    lp.leftMargin = x;
                    lp.topMargin = y;
                    root.addView(floatBtn, lp);
                } catch (Throwable ignored) { }
            }
        } else if (floatBtn == null) {
            syncOverlay();
        }
    }

    private void attachFloatingButton(boolean tryWm) {
        LinearLayout pill = new LinearLayout(appCtx);
        pill.setOrientation(LinearLayout.HORIZONTAL);
        pill.setGravity(Gravity.CENTER);
        pill.setMinimumWidth(54);
        pill.setMinimumHeight(54);
        pill.setElevation(10f);

        floatIcon = new ImageView(appCtx);
        floatIcon.setImageResource(R.drawable.ic_camera);
        floatIcon.setColorFilter(0xFFFFFFFF);
        floatIcon.setScaleType(ImageView.ScaleType.FIT_CENTER);
        pill.addView(floatIcon, new LinearLayout.LayoutParams(26, 26));

        recDot = new View(appCtx);
        GradientDrawable dotBg = new GradientDrawable();
        dotBg.setShape(GradientDrawable.OVAL);
        dotBg.setColor(0xFFEF4444);
        recDot.setBackground(dotBg);
        recDot.setVisibility(View.GONE);
        LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(14, 14);
        dlp.rightMargin = 8;
        pill.addView(recDot, dlp);

        recTimerTv = new TextView(appCtx);
        recTimerTv.setText("00:00");
        recTimerTv.setTextColor(0xFFFFFFFF);
        recTimerTv.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, 20);
        recTimerTv.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
        recTimerTv.setVisibility(View.GONE);
        pill.addView(recTimerTv);

        floatBtn = pill;
        updateFloatingButtonVisual();

        final int initX = clampX(prefs.getInt(PREF_BTN_X, 24));
        final int initY = clampY(prefs.getInt(PREF_BTN_Y, 24));

        boolean addedWm = false;
        if (tryWm && wm != null) {
            try {
                int type = Build.VERSION.SDK_INT >= 26
                        ? WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                        : WindowManager.LayoutParams.TYPE_PHONE;
                floatLp = new WindowManager.LayoutParams(
                        WindowManager.LayoutParams.WRAP_CONTENT,
                        54,
                        type,
                        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                                | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                                | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                        PixelFormat.TRANSLUCENT);
                floatLp.gravity = Gravity.TOP | Gravity.START;
                floatLp.x = initX;
                floatLp.y = initY;
                wm.addView(floatBtn, floatLp);
                addedWm = true;
            } catch (Throwable ignored) {
                addedWm = false;
                floatLp = null;
            }
        }
        floatInWm = addedWm;

        if (!addedWm) {
            try {
                FrameLayout root = host.fallbackRoot();
                if (root != null) {
                    FrameLayout.LayoutParams flp = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, 54, Gravity.TOP | Gravity.START);
                    flp.leftMargin = initX;
                    flp.topMargin = initY;
                    root.addView(floatBtn, flp);
                }
            } catch (Throwable ignored) { }
        }

        floatBtn.setOnTouchListener(new View.OnTouchListener() {
            private float downRawX, downRawY;
            private int startX, startY;
            private boolean dragged;

            public boolean onTouch(View v, MotionEvent ev) {
                int act = ev.getActionMasked();
                if (act == MotionEvent.ACTION_DOWN) {
                    downRawX = ev.getRawX();
                    downRawY = ev.getRawY();
                    startX = currentBtnX();
                    startY = currentBtnY();
                    dragged = false;
                    return true;
                } else if (act == MotionEvent.ACTION_MOVE) {
                    int dx = Math.round(ev.getRawX() - downRawX);
                    int dy = Math.round(ev.getRawY() - downRawY);
                    if (!dragged && (Math.abs(dx) > 12 || Math.abs(dy) > 12)) {
                        dragged = true;
                        dismissMenu();
                    }
                    if (dragged) moveFloatingButton(clampX(startX + dx), clampY(startY + dy));
                    return true;
                } else if (act == MotionEvent.ACTION_UP || act == MotionEvent.ACTION_CANCEL) {
                    if (dragged) {
                        prefs.edit().putInt(PREF_BTN_X, currentBtnX()).putInt(PREF_BTN_Y, currentBtnY()).apply();
                    } else if (act == MotionEvent.ACTION_UP) {
                        onFloatingButtonTap();
                    }
                    return true;
                }
                return false;
            }
        });
    }

    private void updateFloatingButtonVisual() {
        if (floatBtn == null) return;
        GradientDrawable bg = new GradientDrawable();
        if (recording) {
            bg.setColor(0xD82A0E12);
            bg.setCornerRadius(27f);
            bg.setStroke(2, 0xEEEF4444);
            floatBtn.setBackground(bg);
            floatBtn.setPadding(14, 0, 16, 0);
            floatBtn.setAlpha(0.95f);
            if (floatIcon != null) floatIcon.setVisibility(View.GONE);
            if (recDot != null) recDot.setVisibility(View.VISIBLE);
            if (recTimerTv != null) recTimerTv.setVisibility(View.VISIBLE);
        } else {
            bg.setColor(0xA8141A24);
            bg.setCornerRadius(27f);
            bg.setStroke(2, 0x66FFFFFF);
            floatBtn.setBackground(bg);
            floatBtn.setPadding(0, 0, 0, 0);
            floatBtn.setAlpha(0.84f);
            if (floatIcon != null) floatIcon.setVisibility(View.VISIBLE);
            if (recDot != null) recDot.setVisibility(View.GONE);
            if (recTimerTv != null) recTimerTv.setVisibility(View.GONE);
        }
    }

    private int currentBtnX() {
        if (floatInWm && floatLp != null) return floatLp.x;
        if (floatBtn != null && floatBtn.getLayoutParams() instanceof FrameLayout.LayoutParams) {
            return ((FrameLayout.LayoutParams) floatBtn.getLayoutParams()).leftMargin;
        }
        return prefs.getInt(PREF_BTN_X, 24);
    }

    private int currentBtnY() {
        if (floatInWm && floatLp != null) return floatLp.y;
        if (floatBtn != null && floatBtn.getLayoutParams() instanceof FrameLayout.LayoutParams) {
            return ((FrameLayout.LayoutParams) floatBtn.getLayoutParams()).topMargin;
        }
        return prefs.getInt(PREF_BTN_Y, 24);
    }

    private void moveFloatingButton(int x, int y) {
        if (floatBtn == null) return;
        try {
            if (floatInWm && floatLp != null && wm != null) {
                floatLp.x = x;
                floatLp.y = y;
                wm.updateViewLayout(floatBtn, floatLp);
            } else if (floatBtn.getLayoutParams() instanceof FrameLayout.LayoutParams) {
                FrameLayout.LayoutParams flp = (FrameLayout.LayoutParams) floatBtn.getLayoutParams();
                flp.leftMargin = x;
                flp.topMargin = y;
                floatBtn.setLayoutParams(flp);
            }
        } catch (Throwable ignored) { }
    }

    private void removeFloatingButton() {
        if (floatBtn == null) return;
        try {
            if (floatInWm && wm != null) wm.removeView(floatBtn);
            else if (floatBtn.getParent() instanceof ViewGroup) ((ViewGroup) floatBtn.getParent()).removeView(floatBtn);
        } catch (Throwable ignored) { }
        floatBtn = null;
        floatLp = null;
        floatInWm = false;
        floatIcon = null;
        recDot = null;
        recTimerTv = null;
    }

    private void onFloatingButtonTap() {
        if (recording) {
            stopRecording();
            return;
        }
        if (busyShot) return;
        if (menuView != null) {
            dismissMenu();
            return;
        }
        showMenu();
    }

    private void showMenu() {
        dismissMenu();
        dismissSavedCard();

        LinearLayout bar = new LinearLayout(appCtx);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setPadding(8, 6, 8, 6);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(0xEB151B26);
        bg.setCornerRadius(28f);
        bg.setStroke(2, 0x44FFFFFF);
        bar.setBackground(bg);
        bar.setElevation(12f);

        TextView shotBtn = pillButton("📷 Chụp", 0xFF223044, 0xFFFFFFFF);
        shotBtn.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                dismissMenu();
                takeScreenshot();
            }
        });
        bar.addView(shotBtn, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, 48));

        TextView recBtn = pillButton("⏺ Quay", 0xFFB91C1C, 0xFFFFFFFF);
        LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, 48);
        rlp.leftMargin = 8;
        recBtn.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                dismissMenu();
                startRecording();
            }
        });
        bar.addView(recBtn, rlp);

        menuView = bar;
        int sw = screenWidth();
        int bx = currentBtnX();
        int by = currentBtnY();
        int mx = bx + 64;
        if (mx + 250 > sw) mx = Math.max(12, bx - 250);
        int my = Math.max(12, by);

        boolean addedWm = false;
        if (floatInWm && wm != null) {
            try {
                int type = Build.VERSION.SDK_INT >= 26
                        ? WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                        : WindowManager.LayoutParams.TYPE_PHONE;
                WindowManager.LayoutParams mlp = new WindowManager.LayoutParams(
                        WindowManager.LayoutParams.WRAP_CONTENT,
                        WindowManager.LayoutParams.WRAP_CONTENT,
                        type,
                        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                                | WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH
                                | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                        PixelFormat.TRANSLUCENT);
                mlp.gravity = Gravity.TOP | Gravity.START;
                mlp.x = mx;
                mlp.y = my;
                bar.setOnTouchListener(new View.OnTouchListener() {
                    public boolean onTouch(View v, MotionEvent ev) {
                        if (ev.getActionMasked() == MotionEvent.ACTION_OUTSIDE) {
                            dismissMenu();
                            return true;
                        }
                        return false;
                    }
                });
                wm.addView(menuView, mlp);
                addedWm = true;
            } catch (Throwable ignored) {
                addedWm = false;
            }
        }
        menuInWm = addedWm;
        if (!addedWm) {
            try {
                FrameLayout root = host.fallbackRoot();
                if (root != null) {
                    FrameLayout.LayoutParams flp = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP | Gravity.START);
                    flp.leftMargin = mx;
                    flp.topMargin = my;
                    root.addView(menuView, flp);
                }
            } catch (Throwable ignored) { }
        }
    }

    private void dismissMenu() {
        if (menuView == null) return;
        try {
            if (menuInWm && wm != null) wm.removeView(menuView);
            else if (menuView.getParent() instanceof ViewGroup) ((ViewGroup) menuView.getParent()).removeView(menuView);
        } catch (Throwable ignored) { }
        menuView = null;
        menuInWm = false;
    }

    private void showSavedCard(final File file, String detail) {
        dismissSavedCard();
        LinearLayout card = new LinearLayout(appCtx);
        card.setOrientation(LinearLayout.HORIZONTAL);
        card.setGravity(Gravity.CENTER_VERTICAL);
        card.setPadding(12, 12, 20, 12);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(0xF0151B26);
        bg.setCornerRadius(26f);
        bg.setStroke(2, 0x5522C55E);
        card.setBackground(bg);
        card.setElevation(14f);

        LinearLayout info = new LinearLayout(appCtx);
        info.setOrientation(LinearLayout.VERTICAL);
        TextView t1 = new TextView(appCtx);
        t1.setText("Đã lưu");
        t1.setTextColor(0xFFFFFFFF);
        t1.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, 22);
        t1.setTypeface(Typeface.DEFAULT_BOLD);
        info.addView(t1);
        if (detail != null && detail.length() > 0) {
            TextView t2 = new TextView(appCtx);
            t2.setText(detail);
            t2.setTextColor(0xFFB7C2D4);
            t2.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, 14);
            info.addView(t2);
        }

        // Nút to ở góc dưới trái (phía tài xế) – Gửi lên / Không gửi (vẫn giữ tệp trong máy)
        TextView upBtn = pillButton("⬆  Gửi lên", 0xFF1D4ED8, 0xFFFFFFFF);
        bigBtn(upBtn);
        upBtn.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                dismissSavedCard();
                uploadFile(file, true);
            }
        });
        card.addView(upBtn, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, 76));

        TextView noBtn = pillButton("Không gửi", 0xFF334155, 0xFFFFFFFF);
        bigBtn(noBtn);
        LinearLayout.LayoutParams nlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, 76);
        nlp.leftMargin = 12;
        noBtn.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { dismissSavedCard(); }
        });
        card.addView(noBtn, nlp);

        TextView delBtn = pillButton("🗑", 0xFF3F1D24, 0xFFFCA5A5);
        bigBtn(delBtn);
        LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(76, 76);
        dlp.leftMargin = 12;
        delBtn.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                dismissSavedCard();
                deleteCapture(file);
                toast("Đã xoá tệp");
            }
        });
        card.addView(delBtn, dlp);
        // Nút sát góc tài xế, chữ "Đã lưu…" nằm phía xa (bên phải nút)
        LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(420, ViewGroup.LayoutParams.WRAP_CONTENT);
        ilp.leftMargin = 18;
        card.addView(info, ilp);

        savedCard = card;
        boolean addedWm = false;
        if (canDrawOverlays() && wm != null) {
            try {
                int type = Build.VERSION.SDK_INT >= 26
                        ? WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                        : WindowManager.LayoutParams.TYPE_PHONE;
                WindowManager.LayoutParams lp = new WindowManager.LayoutParams(
                        WindowManager.LayoutParams.WRAP_CONTENT,
                        WindowManager.LayoutParams.WRAP_CONTENT,
                        type,
                        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                        PixelFormat.TRANSLUCENT);
                lp.gravity = Gravity.BOTTOM | Gravity.LEFT;
                lp.x = 8;   // sát góc dưới trái (phía tài xế)
                lp.y = 8;
                wm.addView(savedCard, lp);
                addedWm = true;
            } catch (Throwable ignored) {
                addedWm = false;
            }
        }
        savedCardInWm = addedWm;
        if (!addedWm) {
            try {
                FrameLayout root = host.fallbackRoot();
                if (root != null) {
                    FrameLayout.LayoutParams flp = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM | Gravity.LEFT);
                    flp.leftMargin = 8;
                    flp.bottomMargin = 8;
                    root.addView(savedCard, flp);
                }
            } catch (Throwable ignored) { }
        }
        main.removeCallbacks(hideSavedCardRun);
        main.postDelayed(hideSavedCardRun, 30000);   // 2.3.31: 30 s cho tài xế kịp bấm
    }

    private static void bigBtn(TextView b) {
        b.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, 26);
        b.setPadding(28, 0, 28, 0);
        b.setMinWidth(76);
    }

    private void dismissSavedCard() {
        main.removeCallbacks(hideSavedCardRun);
        if (savedCard == null) return;
        try {
            if (savedCardInWm && wm != null) wm.removeView(savedCard);
            else if (savedCard.getParent() instanceof ViewGroup) ((ViewGroup) savedCard.getParent()).removeView(savedCard);
        } catch (Throwable ignored) { }
        savedCard = null;
        savedCardInWm = false;
    }

    private TextView pillButton(String label, int bgColor, int fgColor) {
        TextView tv = new TextView(appCtx);
        tv.setText(label);
        tv.setTextColor(fgColor);
        tv.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, 16);
        tv.setTypeface(Typeface.DEFAULT_BOLD);
        tv.setGravity(Gravity.CENTER);
        tv.setPadding(16, 0, 16, 0);
        GradientDrawable g = new GradientDrawable();
        g.setColor(bgColor);
        g.setCornerRadius(22f);
        tv.setBackground(g);
        return tv;
    }

    // ───────────── chụp ảnh màn hình ─────────────

    void takeScreenshot() {
        if (busyShot || recording) return;
        busyShot = true;
        dismissMenu();
        dismissSavedCard();
        setFloatVisible(false);

        main.postDelayed(new Runnable() {
            public void run() {
                if (!host.isActivityResumed()) {
                    // Đang đứng trên app khác: dùng dự phòng root screencap ngay để không giật về Launcher
                    screenshotByRoot(true);
                    return;
                }
                requestMediaProjection(ACTION_SHOT);
            }
        }, 180);
    }

    private void screenshotWithProjection(final MediaProjection proj) {
        new Thread(new Runnable() {
            public void run() {
                ImageReader reader = null;
                VirtualDisplay vd = null;
                boolean ok = false;
                File outFile = null;
                int capW = 0, capH = 0;
                try {
                    DisplayMetrics dm = displayMetrics();
                    capW = Math.max(2, dm.widthPixels);
                    capH = Math.max(2, dm.heightPixels);
                    int dpi = Math.max(120, dm.densityDpi);

                    try {
                        proj.registerCallback(new MediaProjection.Callback() {
                            @Override public void onStop() { }
                        }, main);
                    } catch (Throwable ignored) { }

                    reader = ImageReader.newInstance(capW, capH, PixelFormat.RGBA_8888, 2);
                    vd = proj.createVirtualDisplay("LamsShot", capW, capH, dpi,
                            DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR, reader.getSurface(), null, null);

                    Image img = null;
                    long deadline = SystemClock.elapsedRealtime() + 2500L;
                    while (SystemClock.elapsedRealtime() < deadline) {
                        img = reader.acquireLatestImage();
                        if (img != null) break;
                        try { Thread.sleep(40); } catch (InterruptedException ignored) { break; }
                    }
                    if (img != null) {
                        try {
                            Image.Plane plane = img.getPlanes()[0];
                            ByteBuffer buf = plane.getBuffer();
                            int pixelStride = plane.getPixelStride();
                            int rowStride = plane.getRowStride();
                            int rowPadding = rowStride - pixelStride * capW;
                            int bmpW = capW + (pixelStride > 0 ? rowPadding / pixelStride : 0);
                            Bitmap raw = Bitmap.createBitmap(bmpW, capH, Bitmap.Config.ARGB_8888);
                            raw.copyPixelsFromBuffer(buf);
                            Bitmap cropped = bmpW == capW ? raw : Bitmap.createBitmap(raw, 0, 0, capW, capH);
                            if (cropped != raw) raw.recycle();

                            File dir = ensureCaptureDir();
                            outFile = new File(dir, CaptureUpload.formatFileName(CaptureUpload.KIND_IMAGE, System.currentTimeMillis()));
                            FileOutputStream fos = new FileOutputStream(outFile);
                            cropped.compress(Bitmap.CompressFormat.PNG, 100, fos);
                            fos.flush();
                            fos.close();
                            cropped.recycle();
                            ok = outFile.isFile() && outFile.length() > 0;
                        } finally {
                            img.close();
                        }
                    }
                } catch (Throwable ignored) {
                    ok = false;
                } finally {
                    try { if (vd != null) vd.release(); } catch (Throwable ignored) { }
                    try { if (reader != null) reader.close(); } catch (Throwable ignored) { }
                    try { proj.stop(); } catch (Throwable ignored) { }
                    CaptureService.stop(appCtx);
                }

                if (ok && outFile != null) {
                    final File saved = outFile;
                    final int fw = capW, fh = capH;
                    saveCaptureMeta(saved, 0, fw, fh, "");
                    main.post(new Runnable() {
                        public void run() {
                            busyShot = false;
                            setFloatVisible(true);
                            onCaptureSaved(saved, "Ảnh · " + CaptureUpload.formatBytes(saved.length()));
                        }
                    });
                } else {
                    screenshotByRoot(false);
                }
            }
        }, "lams-shot").start();
    }

    private void screenshotByRoot(final boolean direct) {
        new Thread(new Runnable() {
            public void run() {
                File outFile = null;
                boolean ok = false;
                try {
                    File dir = ensureCaptureDir();
                    outFile = new File(dir, CaptureUpload.formatFileName(CaptureUpload.KIND_IMAGE, System.currentTimeMillis()));
                    int rc = runSu("screencap -p '" + outFile.getAbsolutePath() + "'", 5000);
                    ok = rc == 0 && outFile.isFile() && outFile.length() > 0;
                    if (!ok && outFile.exists()) outFile.delete();
                } catch (Throwable ignored) {
                    ok = false;
                }
                final boolean fOk = ok;
                final File fOut = outFile;
                if (fOk && fOut != null) {
                    DisplayMetrics dm = displayMetrics();
                    saveCaptureMeta(fOut, 0, dm.widthPixels, dm.heightPixels, direct ? "Chụp root" : "Chụp dự phòng root");
                }
                main.post(new Runnable() {
                    public void run() {
                        busyShot = false;
                        setFloatVisible(true);
                        if (fOk && fOut != null) {
                            onCaptureSaved(fOut, "Ảnh · " + CaptureUpload.formatBytes(fOut.length()));
                        } else {
                            toast("Không chụp được màn hình (thiếu quyền MediaProjection/root)");
                        }
                    }
                });
            }
        }, "lams-shot-su").start();
    }

    // ───────────── quay video màn hình ─────────────

    void startRecording() {
        if (recording || stopping || busyShot) return;
        if (isInCall(appCtx)) {
            toast("Đang có cuộc gọi, không quay màn hình");
            return;
        }
        dismissMenu();
        dismissSavedCard();

        main.postDelayed(new Runnable() {
            public void run() {
                if (recording || stopping) return;
                if (!host.isActivityResumed()) {
                    startRootVideoRecording();
                    return;
                }
                requestMediaProjection(ACTION_VIDEO);
            }
        }, 120);
    }

    private void requestMediaProjection(final int action) {
        pendingAction = action;
        new Thread(new Runnable() {
            public void run() {
                // priv-app được cấp PROJECT_MEDIA qua appops để không hỏi lại mỗi lần
                runSu("appops set " + appCtx.getPackageName() + " PROJECT_MEDIA allow", 1500);
                if (action == ACTION_VIDEO && !hasRecordAudio()) {
                    runSu("pm grant " + appCtx.getPackageName() + " android.permission.RECORD_AUDIO", 1500);
                }
                main.post(new Runnable() {
                    public void run() {
                        try {
                            Activity a = host.activity();
                            MediaProjectionManager mpm = (MediaProjectionManager) appCtx.getSystemService(Context.MEDIA_PROJECTION_SERVICE);
                            if (a == null || a.isFinishing() || mpm == null) throw new IllegalStateException("no mpm");
                            a.startActivityForResult(mpm.createScreenCaptureIntent(), REQ_MEDIA_PROJ);
                        } catch (Throwable t) {
                            int act = pendingAction;
                            pendingAction = ACTION_NONE;
                            if (act == ACTION_SHOT) screenshotByRoot(false);
                            else if (act == ACTION_VIDEO) startRootVideoRecording();
                        }
                    }
                });
            }
        }, "lams-appops").start();
    }

    /** Gọi từ HomeActivity.onActivityResult khi requestCode == REQ_MEDIA_PROJ. */
    void onActivityResult(int resultCode, final Intent data) {
        final int action = pendingAction;
        pendingAction = ACTION_NONE;
        if (action == ACTION_NONE) return;

        if (resultCode != Activity.RESULT_OK || data == null) {
            if (action == ACTION_SHOT) screenshotByRoot(false);
            else if (action == ACTION_VIDEO) startRootVideoRecording();
            return;
        }

        final String notifText = action == ACTION_SHOT ? "Đang chụp màn hình" : "Đang quay màn hình";
        final boolean wantMicFgs = action == ACTION_VIDEO && isMicEnabled() && hasRecordAudio();
        CaptureService.startAndReady(appCtx, notifText, wantMicFgs, new Runnable() {
            public void run() {
                MediaProjection proj = null;
                try {
                    MediaProjectionManager mpm = (MediaProjectionManager) appCtx.getSystemService(Context.MEDIA_PROJECTION_SERVICE);
                    if (mpm != null) proj = mpm.getMediaProjection(Activity.RESULT_OK, data);
                } catch (Throwable ignored) {
                    proj = null;
                }
                if (proj == null) {
                    CaptureService.stop(appCtx);
                    if (action == ACTION_SHOT) screenshotByRoot(false);
                    else if (action == ACTION_VIDEO) startRootVideoRecording();
                    return;
                }
                if (action == ACTION_SHOT) screenshotWithProjection(proj);
                else startProjectionVideoRecording(proj);
            }
        });
    }

    private void startProjectionVideoRecording(final MediaProjection proj) {
        DisplayMetrics dm = displayMetrics();
        int[] sz = calcVideoSize(dm.widthPixels, dm.heightPixels);
        final int vw = sz[0], vh = sz[1], dpi = Math.max(120, dm.densityDpi);
        File dir = ensureCaptureDir();
        final File outFile = new File(dir, CaptureUpload.formatFileName(CaptureUpload.KIND_VIDEO, System.currentTimeMillis()));

        try {
            proj.registerCallback(new MediaProjection.Callback() {
                @Override
                public void onStop() {
                    if (recording && activeProjection == proj) {
                        main.post(new Runnable() { public void run() { stopRecording(); } });
                    }
                }
            }, main);
        } catch (Throwable ignored) { }

        ActiveRecorder started = null;
        VirtualDisplay reuseVd = null;
        String note = "";

        // Ưu tiên 1+2 (Android 10+ & có RECORD_AUDIO): MediaCodec H.264 720p + AudioPlaybackCapture (+ micro tuỳ chọn) → MediaMuxer
        if (Build.VERSION.SDK_INT >= 29 && hasRecordAudio()) {
            MuxRecorder mr = new MuxRecorder(proj, outFile, vw, vh, dpi, isMicEnabled());
            try {
                mr.start();
                started = mr;
            } catch (Throwable ignored) {
                // Giữ lại VirtualDisplay (nếu đã tạo) để tầng MediaRecorder dùng lại qua setSurface (Android 14 cấm createVirtualDisplay lần 2)
                reuseVd = mr.detachVirtualDisplay();
                mr.releaseOnError(false);
                try { outFile.delete(); } catch (Throwable ignore2) { }
            }
        }

        // Ưu tiên 1 (dự phòng hoặc Android < 10 / thiếu RECORD_AUDIO): MediaProjection + MediaRecorder (H.264 720p 30fps 4 Mbps)
        if (started == null) {
            boolean withMic = isMicEnabled() && hasRecordAudio();
            MediaRecorderImpl mr = new MediaRecorderImpl(proj, outFile, vw, vh, dpi, withMic, reuseVd);
            reuseVd = null;   // MediaRecorderImpl nhận quyền sở hữu và tự giải phóng nếu start() lỗi
            try {
                mr.start();
                started = mr;
                if (!withMic) note = "Video không tiếng";
            } catch (Throwable ignored) {
                mr.releaseOnError();
                try { outFile.delete(); } catch (Throwable ignore2) { }
            }
        }

        if (reuseVd != null) {
            try { reuseVd.release(); } catch (Throwable ignored) { }
            reuseVd = null;
        }

        if (started != null) {
            activeProjection = proj;
            activeRecorder = started;
            activeFile = outFile;
            activeNote = note;
            recWidth = vw;
            recHeight = vh;
            beginRecordingUi();
            return;
        }

        // Rơi về dự phòng root screenrecord
        try { proj.stop(); } catch (Throwable ignored) { }
        CaptureService.stop(appCtx);
        startRootVideoRecording();
    }

    private void startRootVideoRecording() {
        final DisplayMetrics dm = displayMetrics();
        int[] sz = calcVideoSize(dm.widthPixels, dm.heightPixels);
        final int vw = sz[0], vh = sz[1];
        final int limitSec = maxMinutes() * 60;

        new Thread(new Runnable() {
            public void run() {
                try {
                    File dir = ensureCaptureDir();
                    final File outFile = new File(dir, CaptureUpload.formatFileName(CaptureUpload.KIND_VIDEO, System.currentTimeMillis()));
                    final RootRecorder rr = new RootRecorder(outFile, vw, vh, limitSec);
                    rr.start();
                    main.post(new Runnable() {
                        public void run() {
                            if (recording || stopping) {
                                new Thread(new Runnable() { public void run() { rr.stopAndNote(); } }).start();
                                return;
                            }
                            activeProjection = null;
                            activeRecorder = rr;
                            activeFile = outFile;
                            activeNote = "Quay dự phòng root (không tiếng)";
                            recWidth = vw;
                            recHeight = vh;
                            beginRecordingUi();
                        }
                    });
                } catch (Throwable t) {
                    toast("Không quay được màn hình (thiếu quyền MediaProjection/root)");
                }
            }
        }, "lams-rec-root").start();
    }

    private void beginRecordingUi() {
        recording = true;
        stopping = false;
        recStartMs = SystemClock.elapsedRealtime();
        blinkOn = true;
        syncOverlay();
        updateFloatingButtonVisual();
        if (recTimerTv != null) recTimerTv.setText("00:00");
        main.removeCallbacks(recTick);
        main.postDelayed(recTick, 500);
        host.speak("Bắt đầu quay");
    }

    void stopRecording() {
        if (!recording || stopping) return;
        stopping = true;
        recording = false;
        main.removeCallbacks(recTick);
        updateFloatingButtonVisual();

        final ActiveRecorder rec = activeRecorder;
        final MediaProjection proj = activeProjection;
        final File outFile = activeFile;
        final int durS = (int) Math.max(1, (SystemClock.elapsedRealtime() - recStartMs) / 1000L);
        final int vw = recWidth, vh = recHeight;
        final String baseNote = activeNote;

        activeRecorder = null;
        activeProjection = null;
        activeFile = null;
        activeNote = "";

        new Thread(new Runnable() {
            public void run() {
                String recNote = baseNote;
                if (rec != null) {
                    try {
                        String n = rec.stopAndNote();
                        if (n != null && n.length() > 0) recNote = n;
                    } catch (Throwable ignored) { }
                }
                if (proj != null) try { proj.stop(); } catch (Throwable ignored) { }
                CaptureService.stop(appCtx);

                final boolean ok = outFile != null && outFile.isFile() && outFile.length() > 0;
                final String finalNote = recNote == null ? "" : recNote;
                if (ok) {
                    saveCaptureMeta(outFile, durS, vw, vh, finalNote);
                } else if (outFile != null && outFile.exists()) {
                    try { outFile.delete(); } catch (Throwable ignored) { }
                }
                main.post(new Runnable() {
                    public void run() {
                        stopping = false;
                        if (!isEnabled()) removeFloatingButton();
                        else updateFloatingButtonVisual();
                        if (ok) {
                            String detail = String.format(Locale.US, "Video %02d:%02d · %s",
                                    durS / 60, durS % 60, CaptureUpload.formatBytes(outFile.length()));
                            if (finalNote.length() > 0) detail += " · " + finalNote;
                            onCaptureSaved(outFile, detail);
                        } else {
                            toast("Không lưu được video quay màn hình");
                        }
                    }
                });
            }
        }, "lams-rec-stop").start();
    }

    private void onCaptureSaved(File file, String detail) {
        host.speak("Đã lưu");
        showSavedCard(file, detail);
        notifyFilesChanged();
        if (isAutoUpload() && CloudClient.connected() && hasNetwork()) {
            uploadFile(file, false);
        }
    }

    void release() {
        main.removeCallbacks(recTick);
        main.removeCallbacks(hideSavedCardRun);
        if (recording) stopRecording();
        dismissMenu();
        dismissSavedCard();
        removeFloatingButton();
        uploadQueue.shutdown();
    }

    // ───────────── 3 tầng bộ quay (ActiveRecorder) ─────────────

    private interface ActiveRecorder {
        void start() throws Exception;
        String stopAndNote();
    }

    /** Tầng 1+2 (Android 10+): MediaCodec H.264 720p + AudioPlaybackCapture (+ micro tuỳ chọn) → MediaMuxer. */
    private static final class MuxRecorder implements ActiveRecorder {
        private static final int SAMPLE_RATE = 44100;
        private static final int AUDIO_BITRATE = 128000;
        private static final int VIDEO_BITRATE = 4000000;
        private static final int VIDEO_FPS = 30;

        private final MediaProjection proj;
        private final File outFile;
        private final int w, h, dpi;
        private final boolean wantMic;

        private MediaCodec vCodec, aCodec;
        private MediaMuxer muxer;
        private VirtualDisplay vd;
        private Surface vSurface;
        private AudioRecord playRec, micRec;

        private final Object muxLock = new Object();
        private int vTrack = -1, aTrack = -1;
        private boolean muxStarted = false;
        private boolean audioActive = false;
        private boolean audioHadSignal = false;
        private String audioFailNote = "";
        private volatile boolean running = false;
        private Thread vThread, aFeedThread, aDrainThread;

        MuxRecorder(MediaProjection proj, File outFile, int w, int h, int dpi, boolean wantMic) {
            this.proj = proj;
            this.outFile = outFile;
            this.w = w;
            this.h = h;
            this.dpi = dpi;
            this.wantMic = wantMic;
        }

        @Override
        public void start() throws Exception {
            try {
                MediaFormat vf = MediaFormat.createVideoFormat("video/avc", w, h);
                vf.setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface);
                vf.setInteger(MediaFormat.KEY_BIT_RATE, VIDEO_BITRATE);
                vf.setInteger(MediaFormat.KEY_FRAME_RATE, VIDEO_FPS);
                vf.setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 2);

                vCodec = MediaCodec.createEncoderByType("video/avc");
                vCodec.configure(vf, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE);
                vSurface = vCodec.createInputSurface();
                vCodec.start();

                muxer = new MediaMuxer(outFile.getAbsolutePath(), MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4);
                vd = proj.createVirtualDisplay("LamsRecMux", w, h, dpi,
                        DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR, vSurface, null, null);

                setupAudio();

                running = true;
                vThread = new Thread(new Runnable() { public void run() { drainVideo(); } }, "lams-mux-v");
                vThread.start();
                if (audioActive) {
                    aFeedThread = new Thread(new Runnable() { public void run() { feedAudio(); } }, "lams-mux-af");
                    aDrainThread = new Thread(new Runnable() { public void run() { drainAudio(); } }, "lams-mux-ad");
                    aFeedThread.start();
                    aDrainThread.start();
                }
            } catch (Throwable t) {
                releaseOnError(false);
                throw t instanceof Exception ? (Exception) t : new RuntimeException(t);
            }
        }

        /** Tách quyền sở hữu VirtualDisplay (gỡ surface cũ) để tầng dự phòng MediaRecorder dùng lại trên Android 14. */
        VirtualDisplay detachVirtualDisplay() {
            VirtualDisplay out = vd;
            vd = null;
            if (out != null) {
                try { out.setSurface(null); } catch (Throwable ignored) { }
            }
            return out;
        }

        /** Giải phóng toàn bộ tài nguyên đã khởi tạo khi start() thất bại trước khi rơi về tầng dự phòng. */
        void releaseOnError(boolean releaseVd) {
            running = false;
            if (releaseVd) {
                try { if (vd != null) vd.release(); } catch (Throwable ignored) { }
                vd = null;
            } else if (vd != null) {
                try { vd.setSurface(null); } catch (Throwable ignored) { }
            }
            try { if (vSurface != null) vSurface.release(); } catch (Throwable ignored) { }
            vSurface = null;
            if (vCodec != null) {
                try { vCodec.stop(); } catch (Throwable ignored) { }
                try { vCodec.release(); } catch (Throwable ignored) { }
                vCodec = null;
            }
            releaseAudio();
            synchronized (muxLock) {
                try { if (muxer != null && muxStarted) muxer.stop(); } catch (Throwable ignored) { }
                try { if (muxer != null) muxer.release(); } catch (Throwable ignored) { }
                muxer = null;
                muxStarted = false;
            }
        }

        private void setupAudio() {
            if (Build.VERSION.SDK_INT < 29) return;
            try {
                int minBuf = AudioRecord.getMinBufferSize(SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT);
                int bufSize = Math.max(minBuf * 2, 8192);
                AudioPlaybackCaptureConfiguration cfg = new AudioPlaybackCaptureConfiguration.Builder(proj)
                        .addMatchingUsage(AudioAttributes.USAGE_MEDIA)
                        .addMatchingUsage(AudioAttributes.USAGE_GAME)
                        .addMatchingUsage(AudioAttributes.USAGE_UNKNOWN)
                        .build();
                AudioFormat afmt = new AudioFormat.Builder()
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setSampleRate(SAMPLE_RATE)
                        .setChannelMask(AudioFormat.CHANNEL_IN_MONO)
                        .build();
                playRec = new AudioRecord.Builder()
                        .setAudioFormat(afmt)
                        .setBufferSizeInBytes(bufSize)
                        .setAudioPlaybackCaptureConfig(cfg)
                        .build();
                if (playRec.getState() != AudioRecord.STATE_INITIALIZED) {
                    throw new IllegalStateException("AudioRecord init failed");
                }
                if (wantMic) {
                    try {
                        micRec = new AudioRecord(MediaRecorder.AudioSource.MIC, SAMPLE_RATE,
                                AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, bufSize);
                        if (micRec.getState() != AudioRecord.STATE_INITIALIZED) {
                            micRec.release();
                            micRec = null;
                        }
                    } catch (Throwable ignored) {
                        micRec = null;
                    }
                }
                MediaFormat af = MediaFormat.createAudioFormat("audio/mp4a-latm", SAMPLE_RATE, 1);
                af.setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC);
                af.setInteger(MediaFormat.KEY_BIT_RATE, AUDIO_BITRATE);
                af.setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 16384);
                aCodec = MediaCodec.createEncoderByType("audio/mp4a-latm");
                aCodec.configure(af, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE);
                aCodec.start();
                playRec.startRecording();
                if (micRec != null) try { micRec.startRecording(); } catch (Throwable ignored) { micRec = null; }
                audioActive = true;
            } catch (Throwable t) {
                audioActive = false;
                audioFailNote = "Không thu được âm thanh";
                releaseAudio();
            }
        }

        private void maybeStartMuxerLocked() {
            if (muxStarted) return;
            if (vTrack >= 0 && (!audioActive || aTrack >= 0)) {
                muxer.start();
                muxStarted = true;
                muxLock.notifyAll();
            }
        }

        private void drainVideo() {
            MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
            long lastPts = -1;
            long startAt = SystemClock.elapsedRealtime();
            while (true) {
                try {
                    int idx = vCodec.dequeueOutputBuffer(info, 25000);
                    if (idx == MediaCodec.INFO_TRY_AGAIN_LATER) {
                        if (!running) break;
                        // Nếu audio không sẵn sàng sau 1.5s thì vẫn bắt đầu mux video để tránh mất khung
                        synchronized (muxLock) {
                            if (!muxStarted && vTrack >= 0 && SystemClock.elapsedRealtime() - startAt > 1500) {
                                audioActive = false;
                                maybeStartMuxerLocked();
                            }
                        }
                    } else if (idx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                        synchronized (muxLock) {
                            if (vTrack < 0) {
                                vTrack = muxer.addTrack(vCodec.getOutputFormat());
                                maybeStartMuxerLocked();
                            }
                        }
                    } else if (idx >= 0) {
                        ByteBuffer outBuf = vCodec.getOutputBuffer(idx);
                        if ((info.flags & MediaCodec.BUFFER_FLAG_CODEC_CONFIG) != 0) info.size = 0;
                        if (outBuf != null && info.size > 0) {
                            synchronized (muxLock) {
                                if (!muxStarted && vTrack >= 0 && SystemClock.elapsedRealtime() - startAt > 1500) {
                                    audioActive = false;
                                    maybeStartMuxerLocked();
                                }
                                if (muxStarted && vTrack >= 0) {
                                    if (info.presentationTimeUs <= lastPts) info.presentationTimeUs = lastPts + 1;
                                    lastPts = info.presentationTimeUs;
                                    outBuf.position(info.offset);
                                    outBuf.limit(info.offset + info.size);
                                    muxer.writeSampleData(vTrack, outBuf, info);
                                }
                            }
                        }
                        vCodec.releaseOutputBuffer(idx, false);
                        if ((info.flags & MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) break;
                    }
                } catch (Throwable t) {
                    break;
                }
            }
        }

        private void feedAudio() {
            byte[] playBuf = new byte[2048];
            byte[] micBuf = micRec != null ? new byte[2048] : null;
            long totalSamples = 0;
            while (running) {
                try {
                    int n = playRec.read(playBuf, 0, playBuf.length);
                    if (n <= 0) continue;
                    if (!audioHadSignal) {
                        for (int i = 0; i + 1 < n; i += 2) {
                            int s = (playBuf[i] & 0xFF) | (playBuf[i + 1] << 8);
                            if (s != 0) { audioHadSignal = true; break; }
                        }
                    }
                    if (micRec != null && micBuf != null) {
                        int mn = micRec.read(micBuf, 0, n);
                        if (mn > 0) {
                            int lim = Math.min(n, mn) & ~1;
                            for (int i = 0; i < lim; i += 2) {
                                short p = (short) ((playBuf[i] & 0xFF) | (playBuf[i + 1] << 8));
                                short m = (short) ((micBuf[i] & 0xFF) | (micBuf[i + 1] << 8));
                                int sum = p + m;
                                if (sum > 32767) sum = 32767;
                                else if (sum < -32768) sum = -32768;
                                if (sum != 0) audioHadSignal = true;
                                playBuf[i] = (byte) (sum & 0xFF);
                                playBuf[i + 1] = (byte) ((sum >> 8) & 0xFF);
                            }
                        }
                    }
                    int inIdx = aCodec.dequeueInputBuffer(20000);
                    if (inIdx >= 0) {
                        ByteBuffer inBuf = aCodec.getInputBuffer(inIdx);
                        if (inBuf != null) {
                            inBuf.clear();
                            int put = Math.min(n, inBuf.remaining());
                            inBuf.put(playBuf, 0, put);
                            long ptsUs = (totalSamples * 1000000L) / SAMPLE_RATE;
                            totalSamples += (put / 2);
                            aCodec.queueInputBuffer(inIdx, 0, put, ptsUs, 0);
                        }
                    }
                } catch (Throwable t) {
                    break;
                }
            }
            try {
                int inIdx = aCodec.dequeueInputBuffer(20000);
                if (inIdx >= 0) {
                    long ptsUs = (totalSamples * 1000000L) / SAMPLE_RATE;
                    aCodec.queueInputBuffer(inIdx, 0, 0, ptsUs, MediaCodec.BUFFER_FLAG_END_OF_STREAM);
                }
            } catch (Throwable ignored) { }
        }

        private void drainAudio() {
            MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
            long lastPts = -1;
            while (true) {
                try {
                    int idx = aCodec.dequeueOutputBuffer(info, 25000);
                    if (idx == MediaCodec.INFO_TRY_AGAIN_LATER) {
                        if (!running) break;
                    } else if (idx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                        synchronized (muxLock) {
                            if (aTrack < 0 && !muxStarted) {
                                aTrack = muxer.addTrack(aCodec.getOutputFormat());
                                maybeStartMuxerLocked();
                            }
                        }
                    } else if (idx >= 0) {
                        ByteBuffer outBuf = aCodec.getOutputBuffer(idx);
                        if ((info.flags & MediaCodec.BUFFER_FLAG_CODEC_CONFIG) != 0) info.size = 0;
                        if (outBuf != null && info.size > 0) {
                            synchronized (muxLock) {
                                if (muxStarted && aTrack >= 0) {
                                    if (info.presentationTimeUs <= lastPts) info.presentationTimeUs = lastPts + 1;
                                    lastPts = info.presentationTimeUs;
                                    outBuf.position(info.offset);
                                    outBuf.limit(info.offset + info.size);
                                    muxer.writeSampleData(aTrack, outBuf, info);
                                }
                            }
                        }
                        aCodec.releaseOutputBuffer(idx, false);
                        if ((info.flags & MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) break;
                    }
                } catch (Throwable t) {
                    break;
                }
            }
        }

        private void releaseAudio() {
            if (playRec != null) {
                try { playRec.stop(); } catch (Throwable ignored) { }
                try { playRec.release(); } catch (Throwable ignored) { }
                playRec = null;
            }
            if (micRec != null) {
                try { micRec.stop(); } catch (Throwable ignored) { }
                try { micRec.release(); } catch (Throwable ignored) { }
                micRec = null;
            }
            if (aCodec != null) {
                try { aCodec.stop(); } catch (Throwable ignored) { }
                try { aCodec.release(); } catch (Throwable ignored) { }
                aCodec = null;
            }
        }

        @Override
        public String stopAndNote() {
            running = false;
            try { if (vCodec != null) vCodec.signalEndOfInputStream(); } catch (Throwable ignored) { }
            try { if (aFeedThread != null) aFeedThread.join(1500); } catch (Throwable ignored) { }
            try { if (aDrainThread != null) aDrainThread.join(1500); } catch (Throwable ignored) { }
            try { if (vThread != null) vThread.join(2500); } catch (Throwable ignored) { }
            try { if (vd != null) vd.release(); } catch (Throwable ignored) { }
            try { if (vSurface != null) vSurface.release(); } catch (Throwable ignored) { }
            try { if (vCodec != null) { vCodec.stop(); vCodec.release(); } } catch (Throwable ignored) { }
            releaseAudio();
            synchronized (muxLock) {
                try { if (muxer != null && muxStarted) muxer.stop(); } catch (Throwable ignored) { }
                try { if (muxer != null) muxer.release(); } catch (Throwable ignored) { }
                muxer = null;
            }
            if (audioFailNote.length() > 0) return audioFailNote;
            if (!audioActive) return "Video không tiếng";
            if (!audioHadSignal) return "Không tiếng (app chặn thu âm hoặc im lặng)";
            return "";
        }
    }

    /** Tầng 1 (dự phòng): MediaProjection + MediaRecorder (H.264 720p, 30fps, 4 Mbps). */
    private static final class MediaRecorderImpl implements ActiveRecorder {
        private final MediaProjection proj;
        private final File outFile;
        private final int w, h, dpi;
        private final boolean withMic;
        private MediaRecorder mr;
        private VirtualDisplay vd;
        private VirtualDisplay reuseVd;

        MediaRecorderImpl(MediaProjection proj, File outFile, int w, int h, int dpi, boolean withMic, VirtualDisplay reuseVd) {
            this.proj = proj;
            this.outFile = outFile;
            this.w = w;
            this.h = h;
            this.dpi = dpi;
            this.withMic = withMic;
            this.reuseVd = reuseVd;
        }

        @Override
        public void start() throws Exception {
            try {
                mr = new MediaRecorder();
                if (withMic) mr.setAudioSource(MediaRecorder.AudioSource.MIC);
                mr.setVideoSource(MediaRecorder.VideoSource.SURFACE);
                mr.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4);
                mr.setOutputFile(outFile.getAbsolutePath());
                mr.setVideoSize(w, h);
                mr.setVideoEncoder(MediaRecorder.VideoEncoder.H264);
                if (withMic) {
                    mr.setAudioEncoder(MediaRecorder.AudioEncoder.AAC);
                    mr.setAudioEncodingBitRate(128000);
                    mr.setAudioSamplingRate(44100);
                }
                mr.setVideoEncodingBitRate(4000000);
                mr.setVideoFrameRate(30);
                mr.prepare();
                if (reuseVd != null) {
                    vd = reuseVd;
                    reuseVd = null;
                    vd.setSurface(mr.getSurface());
                } else {
                    vd = proj.createVirtualDisplay("LamsRecMR", w, h, dpi,
                            DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR, mr.getSurface(), null, null);
                }
                mr.start();
            } catch (Throwable t) {
                releaseOnError();
                throw t instanceof Exception ? (Exception) t : new RuntimeException(t);
            }
        }

        void releaseOnError() {
            if (mr != null) {
                try { mr.reset(); } catch (Throwable ignored) { }
                try { mr.release(); } catch (Throwable ignored) { }
                mr = null;
            }
            if (vd != null) {
                try { vd.release(); } catch (Throwable ignored) { }
                vd = null;
            }
            if (reuseVd != null) {
                try { reuseVd.release(); } catch (Throwable ignored) { }
                reuseVd = null;
            }
        }

        @Override
        public String stopAndNote() {
            try { if (mr != null) mr.stop(); } catch (Throwable ignored) { }
            releaseOnError();
            return withMic ? "Âm thanh micro" : "Video không tiếng";
        }
    }

    /** Tầng 3 (dự phòng root): su -c screenrecord --size WxH --bit-rate 4000000 --time-limit N file.mp4 */
    private static final class RootRecorder implements ActiveRecorder {
        private final File outFile;
        private final int w, h, limitSec;
        private Process proc;

        RootRecorder(File outFile, int w, int h, int limitSec) {
            this.outFile = outFile;
            this.w = w;
            this.h = h;
            this.limitSec = Math.max(10, Math.min(600, limitSec));
        }

        @Override
        public void start() throws Exception {
            String cmd = "screenrecord --size " + w + "x" + h + " --bit-rate 4000000 --time-limit " + limitSec
                    + " '" + outFile.getAbsolutePath() + "'";
            proc = new ProcessBuilder("su", "-c", cmd).redirectErrorStream(true).start();
            // Đợi ngắn kiểm xem screenrecord có thoát lỗi ngay (không có root) không
            try { Thread.sleep(250); } catch (InterruptedException ignored) { }
            try {
                int code = proc.exitValue();
                RootWatch.suFailed();
                throw new IllegalStateException("screenrecord exited " + code);
            } catch (IllegalThreadStateException alive) {
                // Đang chạy bình thường
            }
        }

        @Override
        public String stopAndNote() {
            // Gửi SIGINT để screenrecord đóng moov atom sạch trước khi thoát
            runSu("pkill -2 screenrecord || killall -2 screenrecord", 1500);
            if (proc != null) {
                try {
                    if (Build.VERSION.SDK_INT >= 26) proc.waitFor(2500, TimeUnit.MILLISECONDS);
                    else {
                        long end = SystemClock.elapsedRealtime() + 2500;
                        while (SystemClock.elapsedRealtime() < end) {
                            try { proc.exitValue(); break; } catch (IllegalThreadStateException e) { Thread.sleep(80); }
                        }
                    }
                } catch (Throwable ignored) { }
                try { proc.destroy(); } catch (Throwable ignored) { }
                proc = null;
            }
            return "Quay dự phòng root (không tiếng)";
        }
    }

    // ───────────── tiện ích nội bộ ─────────────

    static int runSu(String cmd, long timeoutMs) {
        Process p = null;
        try {
            p = new ProcessBuilder("su", "-c", cmd).redirectErrorStream(true).start();
            if (Build.VERSION.SDK_INT >= 26) {
                if (!p.waitFor(timeoutMs, TimeUnit.MILLISECONDS)) { p.destroy(); RootWatch.suFailed(); return -1; }
                return p.exitValue();
            } else {
                long end = SystemClock.elapsedRealtime() + timeoutMs;
                while (SystemClock.elapsedRealtime() < end) {
                    try { return p.exitValue(); } catch (IllegalThreadStateException e) { Thread.sleep(40); }
                }
                p.destroy();
                RootWatch.suFailed();
                return -1;
            }
        } catch (Throwable t) {
            if (p != null) try { p.destroy(); } catch (Throwable ignored) { }
            RootWatch.suFailed();
            return -1;
        }
    }

    private DisplayMetrics displayMetrics() {
        DisplayMetrics dm = new DisplayMetrics();
        try {
            if (wm != null) wm.getDefaultDisplay().getRealMetrics(dm);
        } catch (Throwable t) {
            dm = appCtx.getResources().getDisplayMetrics();
        }
        if (dm.widthPixels <= 0) dm.widthPixels = 1280;
        if (dm.heightPixels <= 0) dm.heightPixels = 720;
        if (dm.densityDpi <= 0) dm.densityDpi = 160;
        return dm;
    }

    private int screenWidth() { return displayMetrics().widthPixels; }
    private int screenHeight() { return displayMetrics().heightPixels; }

    private int clampX(int x) { return Math.max(0, Math.min(Math.max(0, screenWidth() - 60), x)); }
    private int clampY(int y) { return Math.max(0, Math.min(Math.max(0, screenHeight() - 60), y)); }

    /** Chuẩn hoá kích thước quay về 720p (bội số của 16 cho H.264). */
    static int[] calcVideoSize(int dispW, int dispH) {
        if (dispW <= 0 || dispH <= 0) return new int[]{1280, 720};
        boolean landscape = dispW >= dispH;
        int w, h;
        if (landscape) {
            h = 720;
            w = Math.round(dispW * (720f / dispH));
        } else {
            w = 720;
            h = Math.round(dispH * (720f / dispW));
        }
        w = Math.max(320, Math.min(1920, (w / 16) * 16));
        h = Math.max(320, Math.min(1920, (h / 16) * 16));
        return new int[]{w, h};
    }

    private void setFloatVisible(boolean visible) {
        if (floatBtn != null) floatBtn.setVisibility(visible && (!camHide || recording) ? View.VISIBLE : View.INVISIBLE);
    }

    /** 2.3.58: màn Camera có nút Chụp ảnh riêng – ẩn bong bóng quay/chụp để khỏi đè nút Lưu chứng cứ (vẫn hiện khi đang quay). */
    private boolean camHide;
    void hideForCamera(boolean hide) { camHide = hide; setFloatVisible(true); }

    private void notifyFilesChanged() {
        main.post(new Runnable() {
            public void run() {
                try { host.onFilesChanged(); } catch (Throwable ignored) { }
            }
        });
    }

    private void toast(final String msg) {
        main.post(new Runnable() {
            public void run() {
                try { Toast.makeText(appCtx, msg, Toast.LENGTH_SHORT).show(); } catch (Throwable ignored) { }
            }
        });
    }
}

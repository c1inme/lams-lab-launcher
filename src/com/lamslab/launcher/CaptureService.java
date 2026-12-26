package com.lamslab.launcher;

import android.Manifest;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ServiceInfo;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;

/**
 * 2.1.79: Foreground service kiểu mediaProjection (và thêm microphone trên Android 11+ khi bật ghi mic).
 * Bắt buộc chạy trước khi gọi MediaProjectionManager.getMediaProjection trên Android 10–14.
 * Tự gọi callback onReady ngay sau startForeground.
 */
public class CaptureService extends Service {
    private static final String CH = "cap_service";
    private static final int NOTIF_ID = 7502;
    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    private static volatile boolean running = false;
    private static volatile boolean runningWithMic = false;
    private static Runnable pendingReady;
    private static Runnable fallbackTimer;

    public static boolean isRunning() { return running; }

    public static void startAndReady(Context c, String text, final Runnable onReady) {
        startAndReady(c, text, false, onReady);
    }

    /** Khởi động service và chạy onReady trên main thread ngay sau khi startForeground hoàn tất. */
    public static void startAndReady(Context c, String text, boolean withMic, final Runnable onReady) {
        try {
            cancelTimers();
            if (running && runningWithMic == withMic) {
                if (onReady != null) MAIN.post(onReady);
                return;
            }
            pendingReady = onReady;
            fallbackTimer = new Runnable() {
                public void run() {
                    Runnable r = takePending();
                    if (r != null) r.run();
                }
            };
            MAIN.postDelayed(fallbackTimer, 1500);
            Intent i = new Intent(c, CaptureService.class);
            if (text != null) i.putExtra("text", text);
            i.putExtra("mic", withMic);
            if (Build.VERSION.SDK_INT >= 26) c.startForegroundService(i);
            else c.startService(i);
        } catch (Throwable t) {
            Runnable r = takePending();
            if (r != null) MAIN.post(r);
        }
    }

    public static void stop(Context c) {
        cancelTimers();
        pendingReady = null;
        running = false;
        runningWithMic = false;
        try { c.stopService(new Intent(c, CaptureService.class)); } catch (Throwable ignored) { }
    }

    private static synchronized Runnable takePending() {
        Runnable r = pendingReady;
        pendingReady = null;
        if (fallbackTimer != null) {
            MAIN.removeCallbacks(fallbackTimer);
            fallbackTimer = null;
        }
        return r;
    }

    private static synchronized void cancelTimers() {
        if (fallbackTimer != null) {
            MAIN.removeCallbacks(fallbackTimer);
            fallbackTimer = null;
        }
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        try {
            String text = intent != null ? intent.getStringExtra("text") : null;
            boolean withMic = intent != null && intent.getBooleanExtra("mic", false);
            if (text == null || text.length() == 0) text = "Đang quay / chụp màn hình";
            Notification.Builder b;
            if (Build.VERSION.SDK_INT >= 26) {
                NotificationManager nm = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
                if (nm != null) {
                    NotificationChannel ch = new NotificationChannel(CH, "Quay màn hình", NotificationManager.IMPORTANCE_LOW);
                    ch.setSound(null, null);
                    nm.createNotificationChannel(ch);
                }
                b = new Notification.Builder(this, CH);
            } else {
                b = new Notification.Builder(this);
            }
            b.setContentTitle("Đang quay màn hình")
                    .setContentText(text)
                    .setSmallIcon(R.mipmap.ic_launcher)
                    .setOngoing(true);
            Notification n = b.build();
            if (Build.VERSION.SDK_INT >= 29) {
                int fgsType = ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION;
                boolean micGranted = Build.VERSION.SDK_INT >= 30 && withMic
                        && checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED;
                if (micGranted) {
                    fgsType |= ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE;
                }
                try {
                    startForeground(NOTIF_ID, n, fgsType);
                    runningWithMic = micGranted;
                } catch (SecurityException se) {
                    if (fgsType != ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION) {
                        startForeground(NOTIF_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION);
                        runningWithMic = false;
                    } else {
                        throw se;
                    }
                }
            } else {
                startForeground(NOTIF_ID, n);
                runningWithMic = false;
            }
            running = true;
        } catch (Throwable t) {
            running = false;
            runningWithMic = false;
            try { stopSelf(); } catch (Throwable ignored) { }
        }
        final Runnable r = takePending();
        if (r != null) MAIN.post(r);
        return START_NOT_STICKY;
    }

    @Override
    public void onDestroy() {
        running = false;
        runningWithMic = false;
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) { return null; }
}

package com.lamslab.launcher;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;

/** 2.1.75b: foreground service nhẹ, im lặng – chỉ để Android không giết tiến trình khi launcher ở nền (OBD vẫn ghi/cảnh báo). Không giữ logic OBD. */
public class ObdKeepService extends Service {
    private static final String CH = "obd_keep";
    private final Handler beatH = new Handler(Looper.getMainLooper());
    private final Runnable beatRun = new Runnable() { public void run() {
        PowerBeat.beat(ObdKeepService.this);   // 2.3.15: nhịp tim nguồn 10 s, sống cả khi màn tắt
        beatH.postDelayed(this, 10000);
    } };

    public static void start(Context c) {
        try {
            Intent i = new Intent(c, ObdKeepService.class);
            if (Build.VERSION.SDK_INT >= 26) c.startForegroundService(i); else c.startService(i);
        } catch (Throwable ignored) { }
    }

    public static void stop(Context c) {
        try { c.stopService(new Intent(c, ObdKeepService.class)); } catch (Throwable ignored) { }
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        try {
            Notification.Builder b;
            if (Build.VERSION.SDK_INT >= 26) {
                NotificationManager nm = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
                nm.createNotificationChannel(new NotificationChannel(CH, "Đọc dữ liệu xe OBD", NotificationManager.IMPORTANCE_MIN));
                b = new Notification.Builder(this, CH);
            } else b = new Notification.Builder(this);
            b.setContentTitle("Đang đọc dữ liệu xe").setSmallIcon(R.mipmap.ic_launcher).setOngoing(true);
            Notification n = b.build();
            if (Build.VERSION.SDK_INT >= 29) startForeground(7501, n, 16 /* FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE */);
            else startForeground(7501, n);
        } catch (Throwable t) { stopSelf(); }
        beatH.removeCallbacks(beatRun);
        beatH.post(beatRun);
        return START_NOT_STICKY;
    }

    @Override
    public void onDestroy() {
        beatH.removeCallbacks(beatRun);
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) { return null; }
}

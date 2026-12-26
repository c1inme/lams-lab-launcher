package com.lamslab.launcher;

import android.app.Notification;
import android.app.PendingIntent;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.service.notification.NotificationListenerService;
import android.service.notification.StatusBarNotification;

/**
 * Được cấp quyền "Truy cập thông báo" để:
 *  - đọc bài nhạc đang phát (MediaSessionManager cần dịch vụ này),
 *  - đọc thông báo dẫn đường của ứng dụng bản đồ (Google Maps, Waze…) để hiện hướng rẽ trên màn chính.
 */
public class MediaListener extends NotificationListenerService {

    /** Thông tin dẫn đường đang hiện (null nếu không dẫn đường). Chỉ đọc/ghi trên luồng chính. */
    static NavInfo current;
    /** Màn chính đăng ký để được báo khi thông tin dẫn đường thay đổi. */
    static Runnable onChange;

    static final class NavInfo {
        String key, pkg, title, text, sub;
        Bitmap icon;
        PendingIntent open;
    }

    private static final String[] NAV_APPS = {
            "com.google.android.apps.maps", "com.waze", "com.navitel", "com.here.app.maps"};

    private final Handler main = new Handler(Looper.getMainLooper());

    private static boolean isNavApp(String pkg) {
        for (String p : NAV_APPS) if (p.equals(pkg)) return true;
        return false;
    }

    @Override
    public void onListenerConnected() {
        try {
            StatusBarNotification[] all = getActiveNotifications();
            if (all != null) for (StatusBarNotification s : all) onNotificationPosted(s);
        } catch (Exception ignored) { }
    }

    @Override
    public void onNotificationPosted(StatusBarNotification sbn) {
        if (sbn == null || !isNavApp(sbn.getPackageName()) || !sbn.isOngoing()) return;
        Notification n = sbn.getNotification();
        Bundle ex = n.extras;
        final NavInfo info = new NavInfo();
        info.key = sbn.getKey();
        info.pkg = sbn.getPackageName();
        info.title = str(ex.getCharSequence(Notification.EXTRA_TITLE));
        info.text = str(ex.getCharSequence(Notification.EXTRA_TEXT));
        info.sub = str(ex.getCharSequence(Notification.EXTRA_SUB_TEXT));
        info.open = n.contentIntent;
        info.icon = largeIcon(n, ex);
        if (info.title.length() == 0 && info.text.length() == 0) return;
        main.post(new Runnable() {
            public void run() {
                current = info;
                if (onChange != null) onChange.run();
            }
        });
    }

    @Override
    public void onNotificationRemoved(final StatusBarNotification sbn) {
        if (sbn == null) return;
        main.post(new Runnable() {
            public void run() {
                if (current != null && current.key.equals(sbn.getKey())) {
                    current = null;
                    if (onChange != null) onChange.run();
                }
            }
        });
    }

    private Bitmap largeIcon(Notification n, Bundle ex) {
        try {
            if (Build.VERSION.SDK_INT >= 23 && n.getLargeIcon() != null) {
                Drawable d = n.getLargeIcon().loadDrawable(this);
                if (d instanceof BitmapDrawable) return ((BitmapDrawable) d).getBitmap();
                if (d != null) {
                    int w = Math.max(1, d.getIntrinsicWidth()), h = Math.max(1, d.getIntrinsicHeight());
                    Bitmap b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
                    Canvas c = new Canvas(b);
                    d.setBounds(0, 0, w, h);
                    d.draw(c);
                    return b;
                }
            }
            Object o = ex.get(Notification.EXTRA_LARGE_ICON);
            if (o instanceof Bitmap) return (Bitmap) o;
        } catch (Exception ignored) { }
        return null;
    }

    private static String str(CharSequence cs) { return cs == null ? "" : cs.toString().trim(); }
}

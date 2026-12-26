package com.lamslab.launcher;

import android.accessibilityservice.AccessibilityService;
import android.content.Context;
import android.provider.Settings;
import android.view.KeyEvent;
import android.view.accessibility.AccessibilityEvent;

/**
 * Dịch vụ Trợ năng CHỈ lọc phím vô lăng toàn cục khi launcher không có tiêu điểm.
 * Không đọc nội dung cửa sổ ứng dụng khác (canRetrieveWindowContent=false).
 */
public class KeyService extends AccessibilityService {

    interface KeyHook {
        boolean onGlobalKey(KeyEvent ev);
    }

    static volatile KeyHook hook;

    @Override
    protected boolean onKeyEvent(KeyEvent event) {
        KeyHook h = hook;
        if (h != null && event != null) {
            try {
                return h.onGlobalKey(event);
            } catch (Throwable ignored) { }
        }
        return false;
    }

    @Override
    public void onAccessibilityEvent(AccessibilityEvent event) {
        // Chỉ lọc phím cứng vô lăng, không đọc sự kiện cửa sổ.
    }

    @Override
    public void onInterrupt() { }

    static boolean enabled(Context c) {
        if (c == null) return false;
        try {
            String cur = Settings.Secure.getString(c.getContentResolver(), Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
            if (cur == null) return false;
            String pkg = c.getPackageName();
            String full = pkg + "/" + KeyService.class.getName();
            String shortName = pkg + "/." + KeyService.class.getSimpleName();
            for (String item : cur.split(":")) {
                if (full.equals(item) || shortName.equals(item)) return true;
            }
        } catch (Throwable ignored) { }
        return false;
    }

    /** Tự bật nếu có quyền WRITE_SECURE_SETTINGS (priv-app / ADB); không có quyền thì trả false. */
    static boolean tryEnable(Context c) {
        if (c == null) return false;
        if (enabled(c)) return true;
        try {
            String cur = Settings.Secure.getString(c.getContentResolver(), Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
            String full = c.getPackageName() + "/" + KeyService.class.getName();
            String next = (cur == null || cur.trim().length() == 0) ? full : (cur + ":" + full);
            Settings.Secure.putString(c.getContentResolver(), Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES, next);
            Settings.Secure.putInt(c.getContentResolver(), Settings.Secure.ACCESSIBILITY_ENABLED, 1);
            return enabled(c);
        } catch (Throwable ignored) {
            return false;
        }
    }
}

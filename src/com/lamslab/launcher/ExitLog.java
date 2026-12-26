package com.lamslab.launcher;

import android.app.ActivityManager;
import android.app.ApplicationExitInfo;
import android.content.Context;
import android.content.SharedPreferences;
import android.os.Build;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.InputStream;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.util.List;

/**
 * Ghi lý do tiến trình launcher bị tắt (ApplicationExitInfo) để chẩn đoán.
 * - Lỗi Java chưa bắt: lưu stack (≤4 KB) vào prefs trước khi tiến trình chết.
 * - Android 11+: đọc ApplicationExitInfo (crash, ANR, native, hệ thống kill, FGS…) mới hơn lần đọc trước.
 * HomeActivity ghi lại sự kiện "app_exit". Chỉ đọc, không đổi hành vi.
 */
final class ExitLog {
    private static final String P_STACK = "exit_stack", P_STACK_AT = "exit_stack_at", P_SEEN = "exit_seen_ts";
    private static volatile boolean installed;

    private ExitLog() { }

    static void install(final SharedPreferences prefs) {
        if (installed || prefs == null) return;
        installed = true;
        final Thread.UncaughtExceptionHandler prev = Thread.getDefaultUncaughtExceptionHandler();
        Thread.setDefaultUncaughtExceptionHandler(new Thread.UncaughtExceptionHandler() {
            public void uncaughtException(Thread t, Throwable e) {
                try {
                    StringWriter sw = new StringWriter();
                    e.printStackTrace(new PrintWriter(sw));
                    String s = "thread=" + (t != null ? t.getName() : "?") + "\n" + sw;
                    if (s.length() > 4000) s = s.substring(0, 4000);
                    prefs.edit().putString(P_STACK, s).putLong(P_STACK_AT, System.currentTimeMillis()).commit();
                } catch (Throwable ignored) { }
                if (prev != null) prev.uncaughtException(t, e);
            }
        });
    }

    /** Các lần thoát mới (kèm stack Java nếu có), rồi đánh dấu đã đọc. Mảng rỗng nếu không có gì mới. */
    static JSONArray collect(Context c, SharedPreferences prefs) {
        JSONArray out = new JSONArray();
        if (c == null || prefs == null) return out;
        long seen = prefs.getLong(P_SEEN, 0), maxTs = seen;
        String stack = prefs.getString(P_STACK, null);
        long stackAt = prefs.getLong(P_STACK_AT, 0);
        try {
            if (Build.VERSION.SDK_INT >= 30) {
                ActivityManager am = (ActivityManager) c.getSystemService(Context.ACTIVITY_SERVICE);
                List<ApplicationExitInfo> list = am == null ? null : am.getHistoricalProcessExitReasons(c.getPackageName(), 0, 8);
                if (list != null) for (ApplicationExitInfo x : list) {
                    if (x.getTimestamp() <= seen) continue;
                    maxTs = Math.max(maxTs, x.getTimestamp());
                    JSONObject o = new JSONObject();
                    o.put("ts", x.getTimestamp()).put("reason", reasonName(x.getReason())).put("status", x.getStatus())
                            .put("importance", x.getImportance()).put("desc", x.getDescription() == null ? "" : x.getDescription())
                            .put("process", x.getProcessName()).put("pss_kb", x.getPss()).put("rss_kb", x.getRss());
                    int r = x.getReason();
                    if (r == ApplicationExitInfo.REASON_ANR || r == ApplicationExitInfo.REASON_CRASH_NATIVE) {
                        try (InputStream in = x.getTraceInputStream()) {
                            if (in != null) {
                                byte[] b = new byte[4000];
                                int n = 0, k;
                                while (n < b.length && (k = in.read(b, n, b.length - n)) > 0) n += k;
                                o.put("trace", new String(b, 0, n, "UTF-8"));
                            }
                        } catch (Throwable ignored) { }
                    }
                    if (stack != null && Math.abs(stackAt - x.getTimestamp()) < 15000) { o.put("stack", stack); stack = null; }
                    out.put(o);
                }
            }
            if (stack != null && stackAt > seen) {   // Android < 11 hoặc không khớp mốc giờ: gửi stack riêng
                out.put(new JSONObject().put("ts", stackAt).put("reason", "java_crash").put("stack", stack));
                maxTs = Math.max(maxTs, stackAt);
            }
        } catch (Throwable ignored) { }
        prefs.edit().putLong(P_SEEN, Math.max(maxTs, System.currentTimeMillis() - 1000)).remove(P_STACK).remove(P_STACK_AT).apply();
        return out;
    }

    static String reasonName(int r) {
        switch (r) {
            case 1: return "exit_self";
            case 2: return "signaled";
            case 3: return "low_memory";
            case 4: return "crash";
            case 5: return "crash_native";
            case 6: return "anr";
            case 7: return "init_failure";
            case 8: return "permission_change";
            case 9: return "excessive_resource";
            case 10: return "user_requested";
            case 11: return "user_stopped";
            case 12: return "dependency_died";
            case 13: return "other";
            case 14: return "freezer";
            case 15: return "package_state_change";
            case 16: return "package_updated";
            default: return "unknown_" + r;
        }
    }
}

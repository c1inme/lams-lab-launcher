package com.lamslab.launcher;

import java.io.File;
import java.io.InputStream;

/**
 * 2.3.25: theo dõi mất root (Magisk 31.1, init_boot slot _b). Java thuần (không import android.*) để test trên Mac.
 * - classify(): từ dữ liệu thô → OK / DAEMON_DOWN (có tệp su nhưng su lỗi/treo) / NOT_PATCHED (không có su ở đâu).
 * - decide(): chính sách tự khởi động lại (chỉ DAEMON_DOWN, xe đứng yên, ≤1 lần/6 giờ, ≤2 lần/ngày, chống vòng lặp, huỷ → chặn 6 giờ).
 * - probe(): chạy su có timeout 5 s (KHÔNG gọi trên luồng UI). Trạng thái lưu bền do HomeActivity (SharedPreferences) giữ.
 */
public final class RootWatch {
    public static final String OK = "OK", DAEMON_DOWN = "DAEMON_DOWN", NOT_PATCHED = "NOT_PATCHED", NO_MAGISK_APP = "NO_MAGISK_APP";
    public static final String A_NONE = "none", A_COUNTDOWN = "countdown", A_REBOOTED = "rebooted", A_CANCELLED = "cancelled", A_LOOP_STOP = "loop_stop";

    public static final long SU_TIMEOUT_MS = 5000;
    public static final long MIN_STILL_S = 60, MIN_UPTIME_S = 180;
    public static final long GAP_MS = 6L * 3600_000L;
    public static final int MAX_PER_DAY = 2;
    public static final double STILL_GPS_KMH = 3.0;

    /** Dữ liệu thô thu được. */
    public static final class Raw {
        public boolean suUid0;        // su -c id trả uid=0
        public boolean suTimedOut;    // su treo quá 5 s
        public String suOut = "";     // đầu ra / lỗi của su
        public boolean suFile;        // thấy tệp su (/system/bin/su, /sbin/su…) hoặc `which su`
        public boolean magiskApp = true;
        public String slot = "", bootReason = "";
        public long uptimeS;
    }

    public static final class Result {
        public String state;          // OK | DAEMON_DOWN | NOT_PATCHED
        public boolean magiskApp;     // false = chưa cài app Magisk (NO_MAGISK_APP)
        public boolean denied;        // su từ chối cấp quyền (không phải mất tiến trình)
        public String slot, bootReason, suErr;
        public long uptimeS;
        public boolean lost() { return !OK.equals(state); }
    }

    public static Result classify(Raw r) {
        Result o = new Result();
        o.magiskApp = r.magiskApp;
        o.slot = r.slot == null ? "" : r.slot.trim();
        o.bootReason = r.bootReason == null ? "" : r.bootReason.trim();
        o.uptimeS = r.uptimeS;
        String out = r.suOut == null ? "" : r.suOut.trim().replace('\n', ' ').replace('\r', ' ');
        if (r.suUid0 || out.contains("uid=0")) { o.state = OK; o.suErr = ""; return o; }
        o.state = r.suFile ? DAEMON_DOWN : NOT_PATCHED;
        if (r.suTimedOut) out = "timeout 5s" + (out.length() > 0 ? " · " + out : "");
        else if (out.length() == 0) out = "no uid=0";
        o.suErr = out.length() > 200 ? out.substring(0, 200) : out;
        String lo = out.toLowerCase();
        o.denied = lo.contains("denied") || lo.contains("not allowed") || lo.contains("permission");
        return o;
    }

    /** Xe đứng yên: có OBD → tốc độ ≤ 0; không có OBD → GPS < 3 km/h (GPS mất tín hiệu = 0). NaN cả hai = KHÔNG rõ → coi là đang chạy (an toàn: hầm/OBD rớt). */
    public static boolean isStill(double obdKmh, double gpsKmh) {
        if (!Double.isNaN(obdKmh)) return obdKmh <= 0.0;
        return !Double.isNaN(gpsKmh) && gpsKmh < STILL_GPS_KMH;
    }

    /** Trạng thái bền + bối cảnh cho chính sách. */
    public static final class In {
        public String state = OK;
        public boolean denied;
        public long nowMs, uptimeS;
        public long stillS;                 // giây đã đứng yên liên tục
        public boolean driveOrNav;          // đang ở Chế độ Lái / đang phát dẫn đường
        public long lastRebootMs;           // lần RootWatch khởi động lại gần nhất (0 = chưa)
        public int dayCount;                // số lần khởi động lại RootWatch trong ngày hiện tại (đã quy về ngày của nowMs)
        public long cancelUntilMs;          // huỷ → không hỏi lại tới mốc này
        public boolean loopBlocked;         // lần trước RootWatch khởi động lại mà vẫn mất → dừng
        public long downSinceMs;            // mốc lần đầu thấy DAEMON_DOWN liên tiếp (0 = chưa); phải kéo dài ≥ MIN_DOWN_MS mới đếm ngược
    }

    /** Trả A_COUNTDOWN (được phép bắt đầu đếm ngược) hoặc A_NONE. */
    public static final long MIN_DOWN_MS = 8L * 60 * 1000;

    public static String decide(In s) {
        if (!DAEMON_DOWN.equals(s.state)) return A_NONE;     // NOT_PATCHED khởi động lại vô ích; OK không cần
        if (s.denied) return A_NONE;                          // chưa cấp quyền ≠ mất tiến trình
        if (s.loopBlocked) return A_NONE;
        if (s.driveOrNav) return A_NONE;
        if (s.stillS < MIN_STILL_S) return A_NONE;
        if (s.uptimeS < MIN_UPTIME_S) return A_NONE;
        if (s.nowMs < s.cancelUntilMs) return A_NONE;
        if (s.lastRebootMs > 0 && (s.nowMs < s.lastRebootMs || s.nowMs - s.lastRebootMs < GAP_MS)) return A_NONE;
        if (s.dayCount >= MAX_PER_DAY) return A_NONE;
        if (s.downSinceMs <= 0 || s.nowMs < s.downSinceMs || s.nowMs - s.downSinceMs < MIN_DOWN_MS) return A_NONE;   // 2 lần kiểm cách nhau ≥8 phút (tránh nhầm khi Magisk đang hỏi quyền)
        return A_COUNTDOWN;
    }

    /** Lần kiểm đầu sau khi RootWatch khởi động lại: true = đã lấy lại root; false = vẫn mất → chặn tự khởi động lại. */
    public static boolean recovered(Result r) { return r != null && OK.equals(r.state); }

    public static String label(String state) {
        if (OK.equals(state)) return "Bình thường";
        if (DAEMON_DOWN.equals(state)) return "Mất (tiến trình Magisk)";
        if (NOT_PATCHED.equals(state)) return "Mất (chưa vá – slot _a?)";
        return "Chưa kiểm";
    }

    // ───────────── chạy su thật (luồng nền) ─────────────

    private static final String[] SU_FILES = {"/system/bin/su", "/sbin/su", "/system/xbin/su", "/debug_ramdisk/su", "/debug_ramdisk/magisk", "/debug_ramdisk/.magisk", "/product/bin/su", "/vendor/bin/su"};

    /** Chạy lệnh, timeout, huỷ tiến trình nếu treo. Trả {exitCode(−1 = treo/lỗi), output}. Không gọi trên luồng UI. */
    public static Object[] run(final String[] cmd, final long timeoutMs) {
        Process p = null;
        final StringBuilder sb = new StringBuilder();
        try {
            p = new ProcessBuilder(cmd).redirectErrorStream(true).start();
            final InputStream in = p.getInputStream();
            Thread rd = new Thread(new Runnable() { public void run() {
                try { byte[] b = new byte[256]; int n; while ((n = in.read(b)) > 0 && sb.length() < 600) sb.append(new String(b, 0, n, "UTF-8")); } catch (Throwable ignore) { }
            } });
            rd.setDaemon(true); rd.start();
            long end = System.currentTimeMillis() + timeoutMs;
            while (System.currentTimeMillis() < end) {
                try { int code = p.exitValue(); rd.join(300); return new Object[]{code, sb.toString()}; }
                catch (IllegalThreadStateException e) { Thread.sleep(50); }
            }
            return new Object[]{-1, "TIMEOUT" + (sb.length() > 0 ? " " + sb : "")};
        } catch (Throwable e) {
            String m = String.valueOf(e.getMessage());
            return new Object[]{-2, m.length() > 120 ? m.substring(0, 120) : m};
        } finally { if (p != null) try { p.destroy(); } catch (Throwable ignore) { } }
    }

    static String prop(String k) {
        Object[] r = run(new String[]{"getprop", k}, 2000);
        return ((Integer) r[0]) == 0 ? ((String) r[1]).trim() : "";
    }

    /** Thu dữ liệu thô: su -c id (5 s), tìm tệp su, getprop. uptimeS do bên gọi (elapsedRealtime) truyền vào. */
    public static Raw probe(boolean magiskApp, long uptimeS) {
        Raw r = new Raw();
        r.magiskApp = magiskApp; r.uptimeS = uptimeS;
        Object[] s = run(new String[]{"su", "-c", "id"}, SU_TIMEOUT_MS);
        int code = (Integer) s[0];
        r.suOut = (String) s[1];
        r.suTimedOut = code == -1;
        r.suUid0 = code == 0 && r.suOut.contains("uid=0");
        for (String f : SU_FILES) if (new File(f).exists()) { r.suFile = true; break; }
        if (!r.suFile && code != -2) r.suFile = true;      // su khởi chạy được (không "No such file") = có su
        if (!r.suFile) { Object[] w = run(new String[]{"sh", "-c", "which su"}, 2000); r.suFile = ((Integer) w[0]) == 0 && ((String) w[1]).trim().startsWith("/"); }
        r.slot = prop("ro.boot.slot_suffix");
        String br = prop("sys.boot.reason");
        String b2 = prop("ro.boot.bootreason");
        r.bootReason = br.length() > 0 ? (b2.length() > 0 && !b2.equals(br) ? br + "/" + b2 : br) : b2;
        return r;
    }

    /** Tính năng dùng su (ScreenCapture/TaskViewHost/TaskView) thất bại → gọi để HomeActivity kiểm root ngay. */
    public static volatile Runnable onSuFail;
    public static void suFailed() { Runnable r = onSuFail; if (r != null) try { r.run(); } catch (Throwable ignore) { } }

    private RootWatch() { }
}

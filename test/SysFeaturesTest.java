import java.util.Set;
import com.lamslab.launcher.SysFeatures;

public class SysFeaturesTest {
    static int fails = 0, n = 0;
    static void ok(boolean c, String m) { n++; if (!c) { fails++; System.out.println("FAIL: " + m); } }

    public static void main(String[] a) throws Exception {
        // HiddenApps
        Set<String> d = SysFeatures.HiddenApps.parse(null);
        ok(d.size() == 4 && d.contains("com.sd.ball") && d.contains("com.android.launcher3"), "defaults");
        ok(SysFeatures.HiddenApps.parse("").isEmpty(), "empty csv = không ẩn gì");
        Set<String> p = SysFeatures.HiddenApps.parse(" a.b , ,c.d,a.b");
        ok(p.size() == 2 && p.contains("a.b") && p.contains("c.d"), "parse trim/dup");
        ok(SysFeatures.HiddenApps.serialize(p).equals("a.b,c.d"), "serialize");
        ok(SysFeatures.HiddenApps.parse(SysFeatures.HiddenApps.serialize(d)).equals(d), "roundtrip");
        Set<String> q = SysFeatures.HiddenApps.setHidden(p, "x.y", true);
        ok(q.contains("x.y") && !p.contains("x.y"), "setHidden add, bất biến");
        ok(!SysFeatures.HiddenApps.setHidden(q, "x.y", false).contains("x.y"), "setHidden remove");
        ok(SysFeatures.HiddenApps.isHidden(p, "a.b") && !SysFeatures.HiddenApps.isHidden(p, "z") && !SysFeatures.HiddenApps.isHidden(p, null), "isHidden");

        // KidLock
        Set<String> lk = SysFeatures.KidLock.parsePkgs(null);
        ok(lk.size() == 1 && lk.contains("com.vng.playtogether"), "kid default pkgs");
        String g = "com.vng.playtogether";
        ok(SysFeatures.KidLock.shouldBlock(true, true, 30, g, lk), "chạy + game → chặn");
        ok(SysFeatures.KidLock.shouldBlock(true, true, 5, g, lk), "đúng 5 km/h → chặn");
        ok(!SysFeatures.KidLock.shouldBlock(true, true, 4.9, g, lk), "4.9 không chặn");
        ok(!SysFeatures.KidLock.shouldBlock(false, true, 60, g, lk), "tắt công tắc");
        ok(!SysFeatures.KidLock.shouldBlock(true, false, 60, g, lk), "thiếu quyền usage");
        ok(!SysFeatures.KidLock.shouldBlock(true, true, 60, "com.google.maps", lk), "app khác");
        ok(!SysFeatures.KidLock.shouldBlock(true, true, 60, null, lk), "không biết app trước mặt");
        ok(!SysFeatures.KidLock.shouldBlock(true, true, Double.NaN, g, lk), "NaN không chặn");
        ok(SysFeatures.KidLock.effectiveSpeed(Double.NaN, 40) == 40 && SysFeatures.KidLock.effectiveSpeed(10, 40) == 40 && SysFeatures.KidLock.effectiveSpeed(Double.NaN, Double.NaN) == 0, "effectiveSpeed");
        ok(!SysFeatures.KidLock.shouldRelease(0, 100000), "đang chạy không đóng");
        ok(!SysFeatures.KidLock.shouldRelease(1000, 10999), "9.9s chưa đóng");
        ok(SysFeatures.KidLock.shouldRelease(1000, 11000), "10s đóng");

        // AutoUpdate (luật mới 25/12: cài luôn kể cả khi xe đang chạy; hoãn khi số R / cuộc gọi / đang đọc lời nói)
        ok(SysFeatures.AutoUpdate.canInstallNow(true, true, true, true, false, false, false), "đủ điều kiện → cài ngay (kể cả đang chạy)");
        ok(!SysFeatures.AutoUpdate.canInstallNow(false, true, true, true, false, false, false), "thiếu quyền hệ thống");
        ok(!SysFeatures.AutoUpdate.canInstallNow(true, false, true, true, false, false, false), "công tắc tắt");
        ok(!SysFeatures.AutoUpdate.canInstallNow(true, true, false, true, false, false, false), "không có bản mới");
        ok(!SysFeatures.AutoUpdate.canInstallNow(true, true, true, false, false, false, false), "chưa tải/kiểm xong APK");
        ok(!SysFeatures.AutoUpdate.canInstallNow(true, true, true, true, true, false, false), "đang số R → hoãn");
        ok(!SysFeatures.AutoUpdate.canInstallNow(true, true, true, true, false, true, false), "đang có cuộc gọi → hoãn");
        ok(!SysFeatures.AutoUpdate.canInstallNow(true, true, true, true, false, false, true), "đang đọc lời nói → hoãn");
        ok(SysFeatures.AutoUpdate.retryDelayMs(1) == 5000L && SysFeatures.AutoUpdate.retryDelayMs(5) == 60000L
                && SysFeatures.AutoUpdate.retryDelayMs(6) == 300000L && SysFeatures.AutoUpdate.retryDelayMs(21) == -1L, "retryDelayMs");

        System.out.println(fails == 0 ? "SysFeaturesTest: ALL PASS (" + n + ")" : "SysFeaturesTest: " + fails + " FAIL");
        if (fails > 0) System.exit(1);
    }
}

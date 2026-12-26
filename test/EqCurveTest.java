import com.lamslab.launcher.EqCurve;

public class EqCurveTest {
    static int fail = 0;
    static void ok(String name, boolean c) { System.out.println((c ? "PASS " : "FAIL ") + name); if (!c) fail++; }

    public static void main(String[] a) {
        int[] five = {60000, 230000, 910000, 3600000, 14000000};
        short[] flat = EqCurve.levelsFor(EqCurve.presetDb("flat"), five, -1500, 1500);
        boolean allZero = true; for (short s : flat) if (s != 0) allZero = false;
        ok("flat -> toàn 0", allZero);
        short[] rock = EqCurve.levelsFor(EqCurve.presetDb("rock"), five, -1500, 1500);
        ok("rock 60Hz ~ 400-500 mB (" + rock[0] + ")", rock[0] >= 400 && rock[0] <= 500);
        ok("rock 14kHz cao (" + rock[4] + ")", rock[4] >= 400);
        short[] edm = EqCurve.levelsFor(EqCurve.presetDb("edm"), five, -300, 300);
        ok("kẹp biên max 300 (" + edm[0] + ")", edm[0] == 300);
        short[] clampMin = EqCurve.levelsFor(EqCurve.presetDb("voice"), new int[]{31000}, -200, 1500);
        ok("kẹp biên min -200 (" + clampMin[0] + ")", clampMin[0] == -200);
        ok("dưới 31Hz giữ biên", Math.abs(EqCurve.dbAt(EqCurve.presetDb("rock"), 20) - 5) < 1e-9);
        ok("trên 16k giữ biên", Math.abs(EqCurve.dbAt(EqCurve.presetDb("rock"), 20000) - 5) < 1e-9);
        ok("đúng điểm tham chiếu 1k", Math.abs(EqCurve.dbAt(EqCurve.presetDb("voice"), 1000) - 4) < 1e-9);
        ok("giữa 500 và 1k nằm trong khoảng", EqCurve.dbAt(EqCurve.presetDb("voice"), 707) > 3 && EqCurve.dbAt(EqCurve.presetDb("voice"), 707) < 4);
        ok("khoá lạ -> phẳng", EqCurve.presetDb("xyz")[0] == 0 && EqCurve.indexOf("xyz") == -1);
        float[] c = EqCurve.parseCsv(EqCurve.toCsv(EqCurve.presetDb("pop")));
        ok("CSV round-trip", c != null && c.length == 10 && c[3] == 4f && c[0] == -1f);
        ok("CSV sai -> null", EqCurve.parseCsv("1,2,3") == null && EqCurve.parseCsv("a,b,c,d,e,f,g,h,i,j") == null && EqCurve.parseCsv("") == null);
        ok("preset đủ 9", EqCurve.KEYS.length == EqCurve.NAMES.length && EqCurve.KEYS.length == 9);
        if (fail > 0) { System.out.println(fail + " FAIL"); System.exit(1); }
        System.out.println("EqCurveTest OK");
    }
}

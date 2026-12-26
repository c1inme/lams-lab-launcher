import java.util.Locale;
import com.lamslab.launcher.CarDecode;

public class CarDecodeTest {
    static int pass, fail;

    static void ok(String name, boolean cond) {
        if (cond) pass++;
        else {
            fail++;
            System.out.println("FAIL " + name);
        }
    }

    static void eq(String name, int got, int exp) {
        if (got == exp) pass++;
        else {
            fail++;
            System.out.println("FAIL " + name + ": got=" + got + " exp=" + exp);
        }
    }

    static void eq(String name, String got, String exp) {
        if ((got == null && exp == null) || (got != null && got.equals(exp))) pass++;
        else {
            fail++;
            System.out.println("FAIL " + name + ": got=" + got + " exp=" + exp);
        }
    }

    static void near(String name, double got, double exp, double eps) {
        if (!Double.isNaN(got) && Math.abs(got - exp) <= eps) pass++;
        else {
            fail++;
            System.out.println("FAIL " + name + ": got=" + got + " exp=" + exp);
        }
    }

    /** Tạo payload 7E1 2201A0 gồm tiêu đề 6201A0 + 24 byte (b0..b23), điền b13 (ATF), b20 (cần số), b21 (số). */
    private static String p7e1(int b13, int b20, int b21) {
        StringBuilder sb = new StringBuilder("6201A0");
        for (int i = 0; i < 24; i++) {
            int v = i == 13 ? b13 : (i == 20 ? b20 : (i == 21 ? b21 : 0));
            sb.append(String.format(Locale.US, "%02X", v & 0xFF));
        }
        return sb.toString();
    }

    public static void main(String[] args) {
        // 1. ATF (7E1 2201A0 b13 - 40) – mẫu thật 17/12: 0x6C -> 68 °C, 0x76 -> 78 °C
        eq("atf 17/12 0x6C -> 68", CarDecode.atfC(p7e1(0x6C, 8, 4)), 68);
        eq("atf 17/12 0x76 -> 78", CarDecode.atfC(p7e1(0x76, 8, 4)), 78);
        eq("atf lowercase", CarDecode.atfC(p7e1(0x6C, 8, 4).toLowerCase(Locale.US)), 68);
        eq("atf min -40", CarDecode.atfC(p7e1(0x00, 9, 0)), -40);
        eq("atf max 160", CarDecode.atfC(p7e1(0xC8, 8, 4)), 160);
        eq("atf >160 chan", CarDecode.atfC(p7e1(0xC9, 8, 4)), Integer.MIN_VALUE);
        eq("atf 0xFF chan", CarDecode.atfC(p7e1(0xFF, 8, 4)), Integer.MIN_VALUE);
        eq("atf sai tieu de", CarDecode.atfC("6201A1" + p7e1(0x6C, 8, 4).substring(6)), Integer.MIN_VALUE);
        eq("atf thieu do dai", CarDecode.atfC("6201A000112233"), Integer.MIN_VALUE);
        eq("atf null", CarDecode.atfC(null), Integer.MIN_VALUE);
        eq("atf non-hex", CarDecode.atfC("6201A0" + "00000000000000000000000000ZZ"), Integer.MIN_VALUE);

        // 2. tcuGear (7E1 2201A0 b21: 0..6)
        eq("gear 0 dung", CarDecode.tcuGear(p7e1(0x6C, 9, 0)), 0);
        eq("gear 1", CarDecode.tcuGear(p7e1(0x6C, 8, 1)), 1);
        eq("gear 4", CarDecode.tcuGear(p7e1(0x6C, 8, 4)), 4);
        eq("gear 6", CarDecode.tcuGear(p7e1(0x6C, 8, 6)), 6);
        eq("gear 7 ngoai dai", CarDecode.tcuGear(p7e1(0x6C, 8, 7)), -1);
        eq("gear 0xFF ngoai dai", CarDecode.tcuGear(p7e1(0x6C, 8, 0xFF)), -1);
        eq("gear thieu", CarDecode.tcuGear("6201A0001122"), -1);
        eq("gear sai tieu de", CarDecode.tcuGear("620101" + p7e1(0x6C, 8, 4).substring(6)), -1);

        // 3. selector (7E1 2201A0 b20: 9 -> P/N, 8 -> D, khac -> "")
        eq("sel 9 N", CarDecode.selector(p7e1(0x6C, 9, 0)), "N");
        eq("sel 8 D", CarDecode.selector(p7e1(0x6C, 8, 4)), "D");
        eq("sel 10 R", CarDecode.selector(p7e1(0x6C, 10, 0)), "R");
        eq("sel 0 bo qua", CarDecode.selector(p7e1(0x6C, 0, 0)), "");
        eq("sel 11 P", CarDecode.selector(p7e1(0x6C, 11, 0)), "P");
        eq("sel 7 R", CarDecode.selector(p7e1(0x6C, 7, 0)), "R");
        eq("sel 6 N", CarDecode.selector(p7e1(0x6C, 6, 0)), "N");
        eq("sel thieu", CarDecode.selector("6201A000"), "");
        eq("sel null", CarDecode.selector(null), "");

        // 4. steerDeg (7D4 220101 b2..b3 int16 * 0.1) – mẫu thật 17/12
        near("steer 17/12 FF09 -> -24.7", CarDecode.steerDeg("6201017A79FF0900470000"), -24.7, 1e-6);
        near("steer 17/12 FA20 -> -150.4", CarDecode.steerDeg("6201017A79FA2003CF0000"), -150.4, 1e-6);
        near("steer duong +15.5", CarDecode.steerDeg("6201010000009B"), 15.5, 1e-6);
        near("steer 0", CarDecode.steerDeg("62010100000000"), 0.0, 1e-6);
        ok("steer sai tieu de", Double.isNaN(CarDecode.steerDeg("6201027A79FF09")));
        ok("steer thieu", Double.isNaN(CarDecode.steerDeg("6201017A79FF")));
        ok("steer null", Double.isNaN(CarDecode.steerDeg(null)));
        ok("steer non-hex", Double.isNaN(CarDecode.steerDeg("6201017A79ZZ09")));

        // 5. gearFromRatio – mẫu thật 17/12 khớp b21
        eq("ratio (1953,13)=1", CarDecode.gearFromRatio(1953, 13), 1);
        eq("ratio (1829,41)=4", CarDecode.gearFromRatio(1829, 41), 4);
        eq("ratio (2038,39)=4", CarDecode.gearFromRatio(2038, 39), 4);
        eq("ratio g2", CarDecode.gearFromRatio(2000, 21.3), 2);
        eq("ratio g3", CarDecode.gearFromRatio(2000, 32.8), 3);
        eq("ratio g5", CarDecode.gearFromRatio(2000, 58.8), 5);
        eq("ratio g6", CarDecode.gearFromRatio(2000, 76.9), 6);
        eq("ratio kmh 5 -> -1", CarDecode.gearFromRatio(1500, 5), -1);
        eq("ratio rpm 500 -> -1", CarDecode.gearFromRatio(500, 30), -1);
        eq("ratio lech >25% cao -> -1", CarDecode.gearFromRatio(3000, 10), -1);
        eq("ratio lech >25% thap -> -1", CarDecode.gearFromRatio(1000, 60), -1);
        eq("ratio NaN -> -1", CarDecode.gearFromRatio(Double.NaN, 40), -1);

        // 6. dteK – mẫu thật 17/12 taplo 509 / tính 447 ≈ 1.139 + kẹp 0.6..1.6
        near("dteK(509,447) ~ 1.139", CarDecode.dteK(509, 447), 1.1387, 0.001);
        near("dteK kep duoi 0.6", CarDecode.dteK(100, 500), 0.6, 1e-6);
        near("dteK kep tren 1.6", CarDecode.dteK(900, 400), 1.6, 1e-6);
        ok("dteK 0 -> NaN", Double.isNaN(CarDecode.dteK(0, 447)));
        ok("dteK am -> NaN", Double.isNaN(CarDecode.dteK(509, -10)));
        ok("dteK NaN -> NaN", Double.isNaN(CarDecode.dteK(Double.NaN, 447)));

        System.out.println("CarDecodeTest: " + pass + " passed, " + fail + " failed");
        if (fail > 0) System.exit(1);
    }
}

import com.lamslab.launcher.BarGauge;

/** Test logic thuần của BarGauge kiểu đua (số vạch sáng + mức ngưỡng). Cần android.jar trên classpath (chỉ để nạp lớp). */
public class BarGaugeRacingTest {
    static int fails = 0;
    static void eq(String n, int a, int b) { if (a != b) { fails++; System.out.println("FAIL " + n + ": " + a + " != " + b); } }

    public static void main(String[] x) {
        eq("lit nan", BarGauge.litSegments(Double.NaN, 14), 0);
        eq("lit 0", BarGauge.litSegments(0, 14), 0);
        eq("lit tiny", BarGauge.litSegments(0.01, 14), 1);
        eq("lit half", BarGauge.litSegments(0.5, 14), 7);
        eq("lit full", BarGauge.litSegments(1.0, 14), 14);
        eq("lit over", BarGauge.litSegments(1.7, 14), 14);
        double N = Double.NaN;
        eq("lvl ok", BarGauge.levelFor(80, 100, 105, false), 0);
        eq("lvl warn", BarGauge.levelFor(100, 100, 105, false), 1);
        eq("lvl crit", BarGauge.levelFor(106, 100, 105, false), 2);
        eq("lvl nan", BarGauge.levelFor(N, 100, 105, false), 0);
        eq("lvl nothr", BarGauge.levelFor(500, N, N, false), 0);
        eq("inv ok", BarGauge.levelFor(13.9, 12.2, 11.8, true), 0);
        eq("inv warn", BarGauge.levelFor(12.0, 12.2, 11.8, true), 1);
        eq("inv crit", BarGauge.levelFor(11.5, 12.2, 11.8, true), 2);
        if (fails > 0) { System.out.println(fails + " FAILED"); System.exit(1); }
        System.out.println("BarGaugeRacingTest OK");
    }
}

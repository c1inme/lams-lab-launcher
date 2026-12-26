import com.lamslab.launcher.TripFit;

public class TripFitTest {
    static int fails = 0;
    static void eq(String n, int a, int b) { if (a != b) { fails++; System.out.println("FAIL " + n + ": " + a + " != " + b); } }
    public static void main(String[] a) {
        eq("vừa ngay mức 0", TripFit.pick(new float[]{300, 250, 200, 150}, 320), 0);
        eq("mức 1", TripFit.pick(new float[]{300, 250, 200, 150}, 260), 1);
        eq("mức 3", TripFit.pick(new float[]{300, 250, 200, 150}, 160), 3);
        eq("không vừa → cuối", TripFit.pick(new float[]{300, 250, 200, 150}, 100), 3);
        eq("rỗng", TripFit.pick(new float[0], 100), 0);
        System.out.println(fails == 0 ? "TripFitTest OK" : "TripFitTest FAIL " + fails);
        if (fails > 0) System.exit(1);
    }
}

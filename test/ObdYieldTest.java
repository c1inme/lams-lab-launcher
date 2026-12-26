import com.lamslab.launcher.ObdYield;

public class ObdYieldTest {
    static int fail = 0;
    static void eq(Object a, Object b, String m) { if (!String.valueOf(a).equals(String.valueOf(b))) { fail++; System.out.println("FAIL " + m + ": got " + a + " want " + b); } }
    public static void main(String[] x) {
        eq(ObdYield.minGapMs("770"), 5000, "770");
        eq(ObdYield.minGapMs("7E1"), 10000, "7E1");
        eq(ObdYield.minGapMs("7A0"), 5000, "7A0");
        eq(ObdYield.minGapMs("7C6"), 120000, "7C6");
        eq(ObdYield.minGapMs("7D4"), 1000, "7D4 1s");
        eq(ObdYield.minGapMs("7B3"), 10000, "7B3 10s");
        eq(ObdYield.minGapMs("7B4"), 0, "other off");
        eq(ObdYield.minGapMs(null), 0, "null off");
        eq(ObdYield.STD_GAP_MS, 300, "std gap");
        ObdYield y = new ObdYield();
        eq(y.allow("770", 1000), true, "first allow");
        y.mark("770", 1000);
        eq(y.allow("770", 5999), false, "within gap");
        eq(y.allow("770", 6000), true, "after gap");
        y.mark("7D4", 1000); eq(y.allow("7D4", 1999), false, "7D4 gap"); eq(y.allow("7D4", 2000), true, "7D4 after 1s");
        eq(y.allow("7A0", 1000), true, "other header independent");
        y.reset();
        eq(y.allow("770", 1001), true, "reset");
        eq(ObdYield.shouldRelease(true, 0, true, 999999), false, "ign on");
        eq(ObdYield.shouldRelease(false, 0, true, 1000), true, "done");
        eq(ObdYield.shouldRelease(false, 0, false, 179999), false, "not yet");
        eq(ObdYield.shouldRelease(false, 0, false, 180000), true, "3 min");
        eq(ObdYield.wake(12.9), false, "12.9");
        eq(ObdYield.wake(13.0), true, "13.0");
        eq(ObdYield.wake(14.2), true, "14.2");
        System.out.println(fail == 0 ? "ObdYieldTest OK" : "ObdYieldTest FAIL " + fail);
        if (fail > 0) System.exit(1);
    }
}

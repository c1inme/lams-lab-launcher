import com.lamslab.launcher.RootWatch;

public class RootWatchTest {
    static int fail = 0;
    static void eq(String n, Object a, Object b) { if (!String.valueOf(a).equals(String.valueOf(b))) { System.out.println("FAIL " + n + ": " + a + " != " + b); fail++; } }

    static RootWatch.In ok() {
        RootWatch.In s = new RootWatch.In();
        s.state = RootWatch.DAEMON_DOWN; s.nowMs = 100_000_000_000L; s.uptimeS = 600; s.stillS = 90; s.downSinceMs = s.nowMs - 9L * 60 * 1000;
        return s;
    }

    public static void main(String[] a) {
        // phân loại
        RootWatch.Raw r = new RootWatch.Raw(); r.suUid0 = true; r.suOut = "uid=0(root)"; r.slot = "_b"; r.suFile = true;
        eq("ok", RootWatch.classify(r).state, "OK");
        r = new RootWatch.Raw(); r.suFile = true; r.suTimedOut = true; r.slot = "_b"; r.bootReason = "reboot"; r.uptimeS = 400;
        RootWatch.Result c = RootWatch.classify(r);
        eq("down-state", c.state, "DAEMON_DOWN"); eq("down-err", c.suErr, "timeout 5s"); eq("slot", c.slot, "_b"); eq("up", c.uptimeS, 400); eq("lost", c.lost(), true);
        r = new RootWatch.Raw(); r.suFile = false; r.suOut = "su: not found";
        c = RootWatch.classify(r);
        eq("np", c.state, "NOT_PATCHED"); eq("np-denied", c.denied, false);
        r = new RootWatch.Raw(); r.suFile = true; r.suOut = "su: Permission denied"; r.magiskApp = false;
        c = RootWatch.classify(r);
        eq("denied", c.denied, true); eq("noapp", c.magiskApp, false);
        StringBuilder big = new StringBuilder(); for (int i = 0; i < 500; i++) big.append('x');
        r = new RootWatch.Raw(); r.suFile = true; r.suOut = big.toString();
        eq("err200", RootWatch.classify(r).suErr.length(), 200);
        eq("label", RootWatch.label("NOT_PATCHED"), "Mất (chưa vá – slot _a?)");

        // đứng yên
        eq("still-obd0", RootWatch.isStill(0, 50), true);
        eq("still-obd30", RootWatch.isStill(30, 0), false);
        eq("still-gps2", RootWatch.isStill(Double.NaN, 2), true);
        eq("still-gps5", RootWatch.isStill(Double.NaN, 5), false);
        eq("still-unknown", RootWatch.isStill(Double.NaN, Double.NaN), false);

        // chính sách
        RootWatch.In s = ok();
        eq("base", RootWatch.decide(s), "countdown");
        s = ok(); s.stillS = 30; eq("moving", RootWatch.decide(s), "none");
        s = ok(); s.downSinceMs = 0; eq("down-first", RootWatch.decide(s), "none");
        s = ok(); s.downSinceMs = s.nowMs - 5L * 60 * 1000; eq("down-5min", RootWatch.decide(s), "none");
        s = ok(); s.downSinceMs = s.nowMs + 1000; eq("down-future", RootWatch.decide(s), "none");
        s = ok(); s.driveOrNav = true; eq("drive", RootWatch.decide(s), "none");
        s = ok(); s.uptimeS = 120; eq("uptime2m", RootWatch.decide(s), "none");
        s = ok(); s.state = RootWatch.NOT_PATCHED; eq("notpatched", RootWatch.decide(s), "none");
        s = ok(); s.state = RootWatch.OK; eq("ok", RootWatch.decide(s), "none");
        s = ok(); s.denied = true; eq("denied", RootWatch.decide(s), "none");
        s = ok(); s.lastRebootMs = s.nowMs - 3600_000L; eq("gap1h", RootWatch.decide(s), "none");
        s = ok(); s.lastRebootMs = s.nowMs - 7 * 3600_000L; eq("gap7h", RootWatch.decide(s), "countdown");
        s = ok(); s.lastRebootMs = s.nowMs - 7 * 3600_000L; s.dayCount = 2; eq("2perday", RootWatch.decide(s), "none");
        s = ok(); s.lastRebootMs = s.nowMs - 7 * 3600_000L; s.dayCount = 1; eq("1perday", RootWatch.decide(s), "countdown");
        s = ok(); s.loopBlocked = true; eq("loop", RootWatch.decide(s), "none");
        s = ok(); s.cancelUntilMs = s.nowMs + 3600_000L; eq("cancel-block", RootWatch.decide(s), "none");
        s = ok(); s.cancelUntilMs = s.nowMs - 1; eq("cancel-expired", RootWatch.decide(s), "countdown");
        s = ok(); s.lastRebootMs = s.nowMs + 1000; eq("clock-back", RootWatch.decide(s), "none");

        // sau khởi động lại
        c = new RootWatch.Result(); c.state = "OK"; eq("rec-ok", RootWatch.recovered(c), true);
        c.state = "DAEMON_DOWN"; eq("rec-down", RootWatch.recovered(c), false);

        System.out.println(fail == 0 ? "RootWatchTest OK" : "RootWatchTest FAIL " + fail);
        if (fail > 0) System.exit(1);
    }
}

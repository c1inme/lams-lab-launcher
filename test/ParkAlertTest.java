import com.lamslab.launcher.BodyState;
import com.lamslab.launcher.ParkAlert;
import com.lamslab.launcher.ObdParse;
import java.util.List;

public class ParkAlertTest {
    static int fail = 0;
    static void eq(Object a, Object b, String m) { if (!String.valueOf(a).equals(String.valueOf(b))) { fail++; System.out.println("FAIL " + m + ": got " + a + " want " + b); } }

    static BodyState b(boolean ign, boolean fl, boolean fr, boolean rr, boolean trunk, boolean rl, boolean sun, boolean hood) {
        return new BodyState(true, fl, fr, rr, trunk, rl ? 0x01 : 0, true, false, false, false, false, false, sun, null, hood, false, false, null, ign);
    }
    static BodyState x(boolean ign, boolean fl, boolean trunk, boolean hz, boolean tl, boolean tr, int mirror, boolean wiper) {
        return new BodyState(true, fl, false, false, trunk, 0, true, tl, tr, false, false, false, false, null, false, hz, hz, null, ign,
                null, null, null, mirror, new BodyState.Aux(-1, wiper, false, true));
    }
    static BodyState on() { return b(true, false, false, false, false, false, false, false); }

    public static void main(String[] x) {
        // ign bit từ BC03 b5 & 0x60
        eq(ObdParse.parseBody("62BC03" + "00000000" + "00" + "20", null).ign, true, "ign 0x20");
        eq(ObdParse.parseBody("62BC03" + "00000000" + "00" + "40", null).ign, true, "ign 0x40");
        eq(ObdParse.parseBody("62BC03" + "00000000" + "00" + "02", null).ign, false, "ign off");
        eq(ObdParse.parseBody("62BC03" + "00000000" + "00" + "62", null).ign, true, "ign + belt");
        // issuesOf: bỏ cửa lái
        eq(ParkAlert.issuesOf(b(false, true, false, false, false, false, false, false)), "[]", "driver door excluded");
        eq(ParkAlert.issuesOf(b(false, true, true, true, true, true, true, true)), "[sunroof, hood, door_fr, door_rr, door_rl]", "all issues (no trunk)");
        eq(ParkAlert.issuesOf(b(false, false, false, false, true, false, false, false)), "[]", "trunk only -> none");
        eq(ParkAlert.issuesOf(BodyState.invalid()), "[]", "invalid");

        BodyState none = b(false, false, false, false, false, false, false, false);
        BodyState sun = b(false, false, false, false, false, false, true, false);
        BodyState sunFl = b(false, true, false, false, false, false, true, false);
        BodyState sunHood = b(false, false, false, false, false, false, true, true);
        BodyState frFl = b(false, true, true, false, false, false, false, false);
        BodyState fr = b(false, false, true, false, false, false, false, false);
        // Tắt máy KHÔNG báo ngay; chỉ báo 30 s sau khi tài xế mở rồi đóng cửa lái
        ParkAlert p = new ParkAlert();
        eq(p.onBody(on(), 0), null, "on");
        eq(p.onBody(fr, 1000), null, "off: no immediate send (passenger still getting out)");
        eq(p.offAt(), 1000, "offAt");
        eq(p.issuesNow(fr, 1500), "[]", "overlay empty before check");
        eq(p.onBody(frFl, 5000), null, "driver door open");
        eq(p.onBody(fr, 8000), null, "driver door closed -> wait");
        eq(p.driverLeft(), true, "driverLeft");
        eq(p.onBody(fr, 37000), null, "29 s after -> wait");
        eq(p.onBody(none, 20000), null, "passenger closed before check");
        // cửa phụ đã đóng trong 30 s → không báo gì
        ParkAlert q = new ParkAlert();
        q.onBody(on(), 0); q.onBody(fr, 1000); q.onBody(frFl, 3000); q.onBody(fr, 5000);
        eq(q.onBody(none, 20000), null, "closed within 30 s");
        eq(q.onBody(none, 40000), null, "nothing at check");
        eq(q.sends(), 0, "no sends");
        // còn mở lúc kiểm → báo 1 lần, rồi báo "đã đóng hết"
        ParkAlert r = new ParkAlert();
        r.onBody(on(), 0); r.onBody(sun, 1000); r.onBody(sunFl, 3000); r.onBody(sun, 5000);
        eq(r.onBody(sun, 34000), null, "29 s -> wait");
        eq(r.onBody(sun, 35000), "[sunroof]", "30 s after driver left -> send");
        eq(r.onBody(sun, 38000), null, "no repeat");
        eq(r.onBody(sunHood, 50000), "[sunroof, hood]", "changed after gap -> send");
        eq(r.onBody(none, 60000), "[]", "closed after warning");
        eq(r.sends(), 2, "sends 2");
        // nổ máy lại → đặt lại
        eq(r.onBody(on(), 70000), null, "ign on resets");
        eq(r.onBody(sun, 71000), null, "second cycle: no immediate");
        // không thấy cửa lái (tài xế ngồi lại trong xe) → không báo
        ParkAlert s2 = new ParkAlert();
        s2.onBody(on(), 0);
        eq(s2.onBody(sun, 1000), null, "no door");
        eq(s2.onBody(sun, 200000), null, "driver never left -> no alert");
        // kiểm phụ (hazard, xi nhan, cốp, gương, gạt mưa) cũng 30 s sau khi xuống xe
        // x(ign, doorFL, trunk, hazRaw, turnL, turnR, mirror, wiper)
        ParkAlert h = new ParkAlert();
        h.onBody(on(), 0);
        h.onBody(x(false, false, false, true, false, false, 0, false), 1000);
        h.onBody(x(false, true, false, true, false, false, 0, false), 2000);
        eq(h.onBody(x(false, false, true, true, false, false, 0, false), 4000), null, "trunk + hazard right after leaving -> wait");
        eq(h.onBody(x(false, false, true, true, false, false, 1, true), 34000), "[hazard_on, trunk, mirror_open, wiper_on]", "30 s check: hazard, trunk, mirror, wiper");
        ParkAlert t = new ParkAlert();
        t.onBody(on(), 0); t.onBody(x(false, true, false, false, false, false, 0, false), 1000);
        t.onBody(x(false, false, false, false, true, false, 0, false), 2000);
        eq(t.onBody(x(false, false, false, false, true, false, 0, false), 32500), "[turn_signal_on]", "turn signal at check");
        // OBD rớt lúc tắt khoá: forceOff, sau đó thấy cửa lái → vẫn chờ 30 s
        ParkAlert f = new ParkAlert();
        eq(f.forceOff(1000), true, "forceOff");
        eq(f.onBody(sunFl, 2000), null, "forceOff door open");
        eq(f.onBody(sun, 3000), null, "forceOff door closed");
        eq(f.onBody(sun, 33000), "[sunroof]", "forceOff 30 s -> send");
        // 2.3.35: checkDone
        eq(f.checkDone(), true, "checkDone after due read");
        ParkAlert cd = new ParkAlert();
        eq(cd.checkDone(), false, "checkDone fresh");
        cd.forceOff(1000);
        cd.onBody(sunFl, 2000); cd.onBody(sun, 3000);
        eq(cd.checkDone(), false, "checkDone before due");
        cd.onBody(sun, 33000);
        eq(cd.checkDone(), true, "checkDone after due");
        cd.onBody(on(), 34000);
        eq(cd.checkDone(), false, "checkDone reset on ign");
        eq(ParkAlert.CHECK_AFTER_MS, 30000, "check 30 s");
        System.out.println(fail == 0 ? "ParkAlertTest OK" : "ParkAlertTest FAIL " + fail);
        if (fail > 0) System.exit(1);
    }
}

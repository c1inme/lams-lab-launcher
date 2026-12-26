import com.lamslab.launcher.PowerLog;

public class PowerLogTest {
    static int fail = 0;
    static void eq(Object a, Object b, String m) { if (!String.valueOf(a).equals(String.valueOf(b))) { fail++; System.out.println("FAIL " + m + ": got " + a + " want " + b); } }

    public static void main(String[] x) {
        // chưa từng ghi → không có gì
        PowerLog l = new PowerLog();
        eq(l.atStart(1000000, 5000) == null, true, "fresh install");

        // reboot: elapsed hiện tại < elapsed đã lưu; tắt máy lúc 14:00:00, nhịp tim cuối +240 s, khởi động lại sau 300 s
        l = new PowerLog();
        long t0 = 1_000_000_000_000L;
        l.onIgn(true, t0 - 600000);
        l.onIgn(false, t0);
        l.beat(t0 + 240000, 3_600_000, false);
        PowerLog.Ev e = l.atStart(t0 + 540000, 20000);
        eq(e.kind, "reboot", "reboot kind");
        eq(e.lastBeat, t0 + 240000, "last beat");
        eq(e.offAt, t0, "off_at");
        eq(e.aliveAfterOffS, 240, "alive_after_off_s");
        eq(e.bootAt, t0 + 520000, "boot_at");
        eq(e.gapS, 280, "gap_s");
        eq(l.lossAt, t0 + 240000, "lossAt");
        eq(l.lossAfterOffS, 240, "lossAfterOffS");
        eq(l.offAt, 0, "offAt cleared after reboot");
        eq(l.onIgn(true, t0 + 600000) == null, true, "ign on after reboot -> no continuous");
        eq(l.describe().startsWith("Lần mất điện gần nhất:"), true, "describe loss");
        eq(l.describe().contains("sau tắt máy 4 phút 0 giây"), true, "describe after off");

        // reboot khi ign đang bật (mất điện lúc chạy): không có off_at
        l = new PowerLog();
        l.onIgn(true, t0);
        l.beat(t0 + 5000, 900000, true);
        e = l.atStart(t0 + 60000, 10000);
        eq(e.kind, "reboot", "reboot while ign on");
        eq(e.offAt, 0, "no off_at");
        eq(e.aliveAfterOffS, -1, "alive unknown");

        // liên tục: app chạy lại nhưng box không khởi động lại (elapsed tăng) → không event
        l = new PowerLog();
        l.onIgn(false, t0);
        l.beat(t0 + 100000, 500000, true);
        eq(l.atStart(t0 + 130000, 530000) == null, true, "same boot -> no reboot");
        eq(l.offAt, t0, "offAt kept");
        // ign bật lại: event continuous
        e = l.onIgn(true, t0 + 300000);
        eq(e.kind, "continuous", "continuous kind");
        eq(e.offS, 300, "off_s");
        eq(e.offAt, t0, "cont off_at");
        eq(e.onAt, t0 + 300000, "on_at");
        eq(l.describe(), "Không mất điện (tắt máy 5 phút 0 giây)", "describe continuous");
        eq(l.onIgn(true, t0 + 301000) == null, true, "ign on again -> none");
        // tắt rồi bật khi ign lặp lại không đặt lại offAt
        l.onIgn(false, t0 + 400000); l.onIgn(false, t0 + 410000);
        eq(l.offAt, t0 + 400000, "offAt not moved while off");

        eq(PowerLog.dur(75), "1 phút 15 giây", "dur");
        eq(PowerLog.dur(9), "9 giây", "dur s");

        System.out.println(fail == 0 ? "PowerLogTest OK" : "PowerLogTest FAIL " + fail);
        if (fail > 0) System.exit(1);
    }
}

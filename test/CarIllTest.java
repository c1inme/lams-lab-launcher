import com.lamslab.launcher.CarIll;
import com.lamslab.launcher.HeadlightCoach;

public class CarIllTest {
    static int fail = 0;

    static void eq(String name, Object got, Object want) {
        if (got == null ? want != null : !got.equals(want)) {
            fail++;
            System.out.println("FAIL " + name + ": got=" + got + " want=" + want);
        } else {
            System.out.println("PASS " + name);
        }
    }

    static void ok(String name, boolean cond) {
        if (!cond) {
            fail++;
            System.out.println("FAIL " + name);
        } else {
            System.out.println("PASS " + name);
        }
    }

    public static void main(String[] args) {
        // 1. Chỉ có 1 mức sáng -> null
        {
            CarIll ill = new CarIll();
            ill.sample(0, 200, null);
            eq("1 mức t=0 -> null", ill.lightsOn(), null);
            ill.sample(15_000, 200, null);
            eq("1 mức t=15s -> null", ill.lightsOn(), null);
            eq("1 mức t=60s -> null", ill.lightsOn(60_000), null);
            ok("1 mức chưa có pair", !ill.hasPair());
        }

        // 2. Hai mức gần nhau (< 25%) hoặc giữ < 10 s -> chưa học, trả null
        {
            CarIll ill = new CarIll();
            ill.sample(0, 200, null);
            ill.sample(15_000, 170, null);   // 200 ổn 15 s, nhảy sang 170 (chỉ lệch 15% < 25%)
            ill.sample(30_000, 170, null);
            ok("lệch 15% chưa học pair", !ill.hasPair());
            eq("lệch 15% -> null", ill.lightsOn(), null);

            CarIll ill2 = new CarIll();
            ill2.sample(0, 200, null);
            ill2.sample(15_000, 60, null);   // 200 ổn 15 s
            ill2.sample(20_000, 200, null);  // 60 chỉ giữ 5 s < 10 s
            ok("giữ 5 s < 10 s chưa học pair", !ill2.hasPair());
            eq("giữ 5 s -> null", ill2.lightsOn(), null);
        }

        // 3. 200 ổn 15 s rồi 60 ổn 15 s -> biết lo=60, hi=200; ở 60 -> true; về 200 (>= 5 s) -> false
        {
            CarIll ill = new CarIll();
            ill.sample(0, 200, null);
            ill.sample(15_000, 200, null);
            eq("sau 200 15s -> null", ill.lightsOn(), null);
            ill.sample(15_000, 60, null);
            eq("mới sang 60 -> null", ill.lightsOn(), null);
            ill.sample(30_000, 60, null);
            ok("học xong pair", ill.hasPair());
            eq("learned lo", ill.lo(), 60);
            eq("learned hi", ill.hi(), 200);
            ok("consumeDirty true lần đầu", ill.consumeDirty());
            ok("consumeDirty false lần hai", !ill.consumeDirty());
            eq("ở 60 -> true", ill.lightsOn(), Boolean.TRUE);

            // Về 200: dưới 5 s chưa đổi, đủ 5 s -> false
            ill.sample(31_000, 200, null);
            eq("về 200 t+0s -> vẫn true", ill.lightsOn(), Boolean.TRUE);
            ill.sample(35_000, 200, null);
            eq("về 200 t+4s -> vẫn true", ill.lightsOn(), Boolean.TRUE);
            ill.sample(36_000, 200, null);
            eq("về 200 t+5s -> false", ill.lightsOn(), Boolean.FALSE);
        }

        // 4. Kiểu ContentObserver (chỉ bắn khi đổi + gọi lightsOn(now) sau 15 s)
        {
            CarIll ill = new CarIll();
            ill.sample(0, 200, null);
            ill.sample(15_000, 60, null);    // 200 đã giữ 15 s -> chốt mức 1
            eq("observer mới sang 60 -> null", ill.lightsOn(20_000), null);
            eq("observer giữ 60 15s -> true", ill.lightsOn(30_000), Boolean.TRUE);
            eq("observer lo=60", ill.lo(), 60);
            eq("observer hi=200", ill.hi(), 200);
            ill.sample(35_000, 200, null);
            eq("observer về 200 sau 4s -> vẫn true", ill.lightsOn(39_000), Boolean.TRUE);
            eq("observer về 200 sau 5s -> false", ill.lightsOn(40_000), Boolean.FALSE);
        }

        // 5. Nháy < 5 s không đổi (cả hai chiều)
        {
            CarIll ill = new CarIll(60, 200);
            ill.sample(0, 60, null);
            eq("nạp prefs ở 60 -> true", ill.lightsOn(), Boolean.TRUE);

            ill.sample(10_000, 200, null);
            eq("nháy lên 200 t+3s -> vẫn true", ill.lightsOn(13_000), Boolean.TRUE);
            ill.sample(14_000, 60, null);    // quay lại 60 sau 4 s
            eq("quay về 60 -> vẫn true", ill.lightsOn(20_000), Boolean.TRUE);

            // Chuyển thật sang 200
            ill.sample(25_000, 200, null);
            eq("sang 200 đủ 5s -> false", ill.lightsOn(30_000), Boolean.FALSE);

            // Nháy xuống 60 trong 3 s rồi về 200 -> vẫn false
            ill.sample(40_000, 60, null);
            eq("nháy xuống 60 t+3s -> vẫn false", ill.lightsOn(43_000), Boolean.FALSE);
            ill.sample(44_500, 200, null);
            eq("quay lại 200 -> vẫn false", ill.lightsOn(50_000), Boolean.FALSE);
        }

        // 6. uiNight TRUE ưu tiên (kể cả khi chưa học độ sáng hoặc đang ở mức sáng 200)
        {
            CarIll unlearned = new CarIll();
            unlearned.sample(0, 200, null);
            eq("chưa học + uiNight null -> null", unlearned.lightsOn(), null);
            unlearned.sample(1_000, 200, Boolean.TRUE);
            eq("chưa học + uiNight TRUE -> true", unlearned.lightsOn(), Boolean.TRUE);

            CarIll learned = new CarIll(60, 200);
            learned.sample(0, 200, null);
            eq("đã học ở 200 -> false", learned.lightsOn(), Boolean.FALSE);
            learned.sample(1_000, 200, Boolean.TRUE);
            eq("ở 200 nhưng uiNight TRUE -> true", learned.lightsOn(), Boolean.TRUE);
            learned.sample(2_000, 60, Boolean.FALSE);
            eq("ở 60 nhưng uiNight FALSE -> false", learned.lightsOn(), Boolean.FALSE);
            learned.sample(3_000, 200, null);
            eq("uiNight quay về null -> theo độ sáng (false)", learned.lightsOn(), Boolean.FALSE);
        }

        // 7. Nối nguồn CarIll (low=lightsOn, high=null) vào HeadlightCoach: dark_no_light & tunnel_ahead_off chạy, high_underground im
        {
            HeadlightCoach c = new HeadlightCoach();
            eq("CarIll off -> tunnel_ahead_off fire", c.tick(1_000, Boolean.FALSE, null, false, false, 200, 40.0), "tunnel_ahead_off");
            eq("CarIll off -> dark_no_light t=0", c.tick(10_000, Boolean.FALSE, null, true, true, -1, 30.0), null);
            eq("CarIll off -> dark_no_light t=5s fire", c.tick(15_000, Boolean.FALSE, null, true, true, -1, 30.0), "dark_no_light");
            eq("CarIll on -> high_underground vẫn im vì high=null", c.tick(25_000, Boolean.TRUE, null, true, true, 50, 30.0), null);
        }

        if (fail > 0) {
            System.out.println("CarIllTest FAILED: " + fail);
            System.exit(1);
        }
        System.out.println("CarIllTest OK");
    }
}

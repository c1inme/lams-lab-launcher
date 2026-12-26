import com.lamslab.launcher.BodyState;
import com.lamslab.launcher.HeadlightCoach;
import com.lamslab.launcher.SignalWizard;

import java.util.Arrays;
import java.util.HashSet;
import java.util.List;

public class HeadlightCoachTest {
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
        // 1. low==null && high==null luôn im lặng
        {
            HeadlightCoach c = new HeadlightCoach();
            for (long t = 0; t <= 15000; t += 1000) {
                eq("null/null im @" + t, c.tick(t, null, null, true, true, 100, 40.0), null);
            }
        }

        // 2. Hầm + pha: 2 s -> null, 3 s -> high_underground, cooldown 120 s
        {
            HeadlightCoach c = new HeadlightCoach();
            eq("high_underground t=0", c.tick(0, true, true, true, true, -1, 30.0), null);
            eq("high_underground t=2s -> null", c.tick(2000, true, true, true, true, -1, 30.0), null);
            eq("high_underground t=3s -> fire", c.tick(3000, true, true, true, true, -1, 30.0), "high_underground");
            eq("high_underground cooldown 60s -> null", c.tick(63000, true, true, true, true, -1, 30.0), null);
            eq("high_underground cooldown 119s -> null", c.tick(122000, true, true, true, true, -1, 30.0), null);
            eq("high_underground cooldown 120s -> fire", c.tick(123000, true, true, true, true, -1, 30.0), "high_underground");
        }

        // 3. tunnelAheadM trong 0..150 + pha 3 s -> high_underground; nhả pha reset hold
        {
            HeadlightCoach c = new HeadlightCoach();
            eq("near tunnel high t=0", c.tick(1000, true, true, false, false, 120, 45.0), null);
            eq("near tunnel high t=2s", c.tick(3000, true, true, false, false, 100, 45.0), null);
            // nhả pha -> reset hold
            eq("near tunnel off high", c.tick(3500, true, false, false, false, 90, 45.0), null);
            eq("near tunnel re-high t=0", c.tick(4000, true, true, false, false, 80, 45.0), null);
            eq("near tunnel re-high t=2s -> null", c.tick(6000, true, true, false, false, 60, 45.0), null);
            eq("near tunnel re-high t=3s -> fire", c.tick(7000, true, true, false, false, 50, 45.0), "high_underground");
        }

        // 4. Hầm tối + cos tắt (low FALSE) 5 s -> dark_no_light; cooldown 300 s
        {
            HeadlightCoach c = new HeadlightCoach();
            eq("dark_no_light t=0", c.tick(1000, false, false, true, true, -1, 25.0), null);
            eq("dark_no_light t=4s -> null", c.tick(5000, false, false, true, true, -1, 25.0), null);
            eq("dark_no_light t=5s -> fire", c.tick(6000, false, false, true, true, -1, 25.0), "dark_no_light");
            eq("dark_no_light cooldown 299s -> null", c.tick(305000, false, false, true, true, -1, 25.0), null);
            eq("dark_no_light cooldown 300s -> fire", c.tick(306000, false, false, true, true, -1, 25.0), "dark_no_light");
        }

        // 4b. Hầm tối + low FALSE + high null vẫn fire dark_no_light; low TRUE thì im
        {
            HeadlightCoach c = new HeadlightCoach();
            eq("dark high null t=0", c.tick(0, false, null, true, true, -1, 20.0), null);
            eq("dark high null t=5s -> fire", c.tick(5000, false, null, true, true, -1, 20.0), "dark_no_light");

            HeadlightCoach c2 = new HeadlightCoach();
            eq("dark low true t=0", c2.tick(0, true, false, true, true, -1, 20.0), null);
            eq("dark low true t=6s -> null", c2.tick(6000, true, false, true, true, -1, 20.0), null);
        }

        // 5. Hầm sắp tới 200 m + đèn tắt -> tunnel_ahead_off; cooldown 600 s; ngoài 50..400 -> null
        {
            HeadlightCoach c = new HeadlightCoach();
            eq("tunnel 450m -> null", c.tick(1000, false, false, false, false, 450, 50.0), null);
            eq("tunnel 40m -> null", c.tick(2000, false, false, false, false, 40, 50.0), null);
            eq("tunnel 200m + off -> fire", c.tick(3000, false, false, false, false, 200, 50.0), "tunnel_ahead_off");
            eq("tunnel cooldown 599s -> null", c.tick(602000, false, false, false, false, 200, 50.0), null);
            eq("tunnel cooldown 600s -> fire", c.tick(603000, false, false, false, false, 200, 50.0), "tunnel_ahead_off");
        }

        // 6. kmh == 0 (và <= 3 / NaN) -> luôn im
        {
            HeadlightCoach c = new HeadlightCoach();
            eq("kmh=0 high t=0", c.tick(0, true, true, true, true, 100, 0.0), null);
            eq("kmh=0 high t=5s", c.tick(5000, true, true, true, true, 100, 0.0), null);
            eq("kmh=0 dark t=6s", c.tick(6000, false, false, true, true, -1, 0.0), null);
            eq("kmh=0 tunnel 200m", c.tick(7000, false, false, false, false, 200, 0.0), null);
            eq("kmh=3 tunnel 200m", c.tick(8000, false, false, false, false, 200, 3.0), null);
            eq("kmh=NaN tunnel 200m", c.tick(9000, false, false, false, false, 200, Double.NaN), null);
        }

        // 7. Câu nói giọng Vợ Ngồi Cạnh
        {
            eq("speech high", HeadlightCoach.speech("high_underground", "bác tài"),
                    "Dưới hầm rồi bác tài, chuyển cos kẻo loá xe trước nha.");
            eq("speech dark", HeadlightCoach.speech("dark_no_light", "bác tài"),
                    "Hầm tối đó bác tài, bật đèn cos lên nha.");
            eq("speech tunnel", HeadlightCoach.speech("tunnel_ahead_off", ""),
                    "Sắp vào hầm rồi, bật đèn cos nha bác tài.");
            eq("speech null", HeadlightCoach.speech("other", "anh"), null);
        }

        // 8. BodyState decodeHeadlights + withHeadlights
        {
            Boolean[] hl = BodyState.decodeHeadlights("FFEE20634A600400", null, null, null);
            ok("decodeHeadlights trả mảng 3 null", hl != null && hl.length == 3 && hl[0] == null && hl[1] == null && hl[2] == null);
            BodyState b0 = BodyState.invalid();
            ok("BodyState mặc định head* = null", b0.headLow == null && b0.headHigh == null && b0.headPark == null);
            BodyState b1 = b0.withHeadlights(Boolean.TRUE, Boolean.FALSE, Boolean.TRUE);
            eq("withHeadlights low", b1.headLow, Boolean.TRUE);
            eq("withHeadlights high", b1.headHigh, Boolean.FALSE);
            eq("withHeadlights park", b1.headPark, Boolean.TRUE);
            eq("withHazard giữ headLow", b1.withHazard(true).headLow, Boolean.TRUE);
            eq("withExtra giữ headPark", b1.withExtra(true, true).headPark, Boolean.TRUE);
        }

        // 9. SignalWizard 4 bước đèn thay "lights"
        {
            List<String[]> ch = SignalWizard.choosable();
            int idxPark = -1, idxLow = -1, idxHigh = -1, idxFlash = -1;
            boolean hasOldLights = false;
            for (int i = 0; i < ch.size(); i++) {
                String id = ch.get(i)[0];
                if ("lights".equals(id)) hasOldLights = true;
                if ("lights_park".equals(id)) idxPark = i;
                if ("lights_low".equals(id)) idxLow = i;
                if ("lights_high".equals(id)) idxHigh = i;
                if ("lights_flash".equals(id)) idxFlash = i;
            }
            ok("STEPS_FAST bỏ lights cũ", !hasOldLights);
            ok("STEPS_FAST 4 bước đèn liền kề", idxPark >= 0 && idxLow == idxPark + 1 && idxHigh == idxPark + 2 && idxFlash == idxPark + 3);
            ok("4 bước đèn đã chốt (2.3.28)", SignalWizard.KNOWN.contains("lights_park") && SignalWizard.KNOWN.contains("lights_low") && SignalWizard.KNOWN.contains("lights_high") && SignalWizard.KNOWN.contains("lights_flash"));
            String[][] picked = SignalWizard.pick(new HashSet<String>(Arrays.asList("lights_park", "lights_low", "lights_high", "lights_flash")));
            eq("pick 4 bước đèn + idle đầu/cuối", picked.length, 6);
        }

        if (fail > 0) {
            System.out.println("HeadlightCoachTest FAILED: " + fail);
            System.exit(1);
        }
        System.out.println("HeadlightCoachTest OK");
    }
}

import com.lamslab.launcher.AvatarPick;

import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.Map;
import java.util.Random;

/** 2.3.64 (T10): Unit test cho AvatarPick – nhóm theo người trên xe, chuỗi dự phòng, ổn định chuyến, chống nhấp nháy. */
public class AvatarPickTest {
    static int pass = 0, fail = 0;

    static void ok(boolean cond, String msg) {
        if (cond) pass++;
        else { fail++; System.out.println("FAIL: " + msg); }
    }

    static void eqChain(String[] got, String[] exp, String label) {
        ok(Arrays.equals(got, exp), label + " expected=" + Arrays.toString(exp) + " got=" + Arrays.toString(got));
    }

    static Map<String, Integer> mapOf(Object... kv) {
        Map<String, Integer> m = new HashMap<String, Integer>();
        for (int i = 0; i < kv.length; i += 2) {
            m.put((String) kv[i], (Integer) kv[i + 1]);
        }
        return m;
    }

    public static void main(String[] args) {
        // ===== 1. Đủ 8 dòng bảng nhóm + chuỗi dự phòng =====

        // 1a. Có bé + cả bác tài và vợ → family → photo hiện tại
        ok(AvatarPick.GROUP_FAMILY.equals(AvatarPick.group(AvatarPick.DRIVER_MAIN, true, 2, false)),
                "bác tài + vợ + 2 bé → family");
        ok(AvatarPick.GROUP_FAMILY.equals(AvatarPick.group(AvatarPick.DRIVER_MAIN, true, 1, false)),
                "bác tài + vợ + 1 bé → family");
        eqChain(AvatarPick.fallbackChain(AvatarPick.DRIVER_MAIN, true, 2, false, 0),
                new String[]{AvatarPick.GROUP_FAMILY}, "chain family");

        // 1b. Bác tài + bé (không vợ) → dadkids → family
        ok(AvatarPick.GROUP_DADKIDS.equals(AvatarPick.group(AvatarPick.DRIVER_MAIN, false, 2, false)),
                "bác tài + 2 bé (không vợ) → dadkids");
        ok(AvatarPick.GROUP_DADKIDS.equals(AvatarPick.group(AvatarPick.DRIVER_MAIN, false, 1, false)),
                "bác tài + 1 bé (không vợ) → dadkids");
        eqChain(AvatarPick.fallbackChain(AvatarPick.DRIVER_MAIN, false, 2, false, 0),
                new String[]{AvatarPick.GROUP_DADKIDS, AvatarPick.GROUP_FAMILY}, "chain dadkids");

        // 1c. Vợ lái/vợ + bé (không bác tài) → momkids → family
        ok(AvatarPick.GROUP_MOMKIDS.equals(AvatarPick.group(AvatarPick.DRIVER_WIFE, true, 2, false)),
                "vợ + 2 bé → momkids");
        ok(AvatarPick.GROUP_MOMKIDS.equals(AvatarPick.group(AvatarPick.DRIVER_WIFE, false, 1, false)),
                "vợ lái + 1 bé → momkids");
        eqChain(AvatarPick.fallbackChain(AvatarPick.DRIVER_WIFE, true, 1, false, 0),
                new String[]{AvatarPick.GROUP_MOMKIDS, AvatarPick.GROUP_FAMILY}, "chain momkids");

        // 1d. Bác tài + vợ, không bé → couple → family
        ok(AvatarPick.GROUP_COUPLE.equals(AvatarPick.group(AvatarPick.DRIVER_MAIN, true, 0, false)),
                "bác tài + vợ không bé → couple");
        eqChain(AvatarPick.fallbackChain(AvatarPick.DRIVER_MAIN, true, 0, false, 0),
                new String[]{AvatarPick.GROUP_COUPLE, AvatarPick.GROUP_FAMILY}, "chain couple");

        // 1e. Một mình bác tài → xen kẽ driver và couple theo chuyến → couple → family
        ok(AvatarPick.GROUP_DRIVER.equals(AvatarPick.group(AvatarPick.DRIVER_MAIN, false, 0, false, 0)),
                "một mình bác tài chuyến chẵn 0 → driver");
        eqChain(AvatarPick.fallbackChain(AvatarPick.DRIVER_MAIN, false, 0, false, 0),
                new String[]{AvatarPick.GROUP_DRIVER, AvatarPick.GROUP_COUPLE, AvatarPick.GROUP_FAMILY}, "chain driver even");
        ok(AvatarPick.GROUP_COUPLE.equals(AvatarPick.group(AvatarPick.DRIVER_MAIN, false, 0, false, 1)),
                "một mình bác tài chuyến lẻ 1 → couple");
        eqChain(AvatarPick.fallbackChain(AvatarPick.DRIVER_MAIN, false, 0, false, 1),
                new String[]{AvatarPick.GROUP_COUPLE, AvatarPick.GROUP_FAMILY}, "chain driver odd");
        ok(AvatarPick.GROUP_DRIVER.equals(AvatarPick.group(AvatarPick.DRIVER_MAIN, false, 0, false, 2)),
                "một mình bác tài chuyến chẵn 2 → driver");

        // 1f. Một mình vợ → mom → couple → family
        ok(AvatarPick.GROUP_MOM.equals(AvatarPick.group(AvatarPick.DRIVER_WIFE, true, 0, false)),
                "một mình vợ → mom");
        eqChain(AvatarPick.fallbackChain(AvatarPick.DRIVER_WIFE, false, 0, false, 0),
                new String[]{AvatarPick.GROUP_MOM, AvatarPick.GROUP_COUPLE, AvatarPick.GROUP_FAMILY}, "chain mom");

        // 1g. Có khách hoặc người lái lạ → photo hiện tại (null / chuỗi rỗng, không lộ ảnh riêng)
        ok(AvatarPick.group(AvatarPick.DRIVER_MAIN, true, 2, true) == null,
                "có khách → null (photo hiện tại)");
        eqChain(AvatarPick.fallbackChain(AvatarPick.DRIVER_MAIN, false, 0, true, 0),
                new String[0], "chain guest empty");
        ok(AvatarPick.group(AvatarPick.DRIVER_STRANGER, false, 0, false) == null,
                "người lái lạ → null (photo hiện tại)");
        eqChain(AvatarPick.fallbackChain(AvatarPick.DRIVER_STRANGER, true, 2, false, 0),
                new String[0], "chain stranger empty");

        // 1h. Chưa đoán được → family
        ok(AvatarPick.GROUP_FAMILY.equals(AvatarPick.group(AvatarPick.DRIVER_UNKNOWN, false, 0, false)),
                "chưa đoán được (unknown) → family");
        ok(AvatarPick.GROUP_FAMILY.equals(AvatarPick.group(null, false, 0, false)),
                "chưa đoán được (null) → family");
        eqChain(AvatarPick.fallbackChain(AvatarPick.DRIVER_UNKNOWN, false, 0, false, 0),
                new String[]{AvatarPick.GROUP_FAMILY}, "chain unknown");

        // ===== 2. Dự phòng khi thiếu nhóm hoặc không có ảnh nào =====
        AvatarPick p = new AvatarPick(0);
        Random det = new Random(42);

        // Thiếu dadkids → rơi về family
        AvatarPick.Pick r1 = p.resolve(AvatarPick.DRIVER_MAIN, false, 2, false,
                mapOf(AvatarPick.GROUP_FAMILY, 3), det);
        ok(AvatarPick.GROUP_FAMILY.equals(r1.group) && r1.index >= 0 && r1.index < 3,
                "thiếu dadkids → rơi family, got " + r1.group + ":" + r1.index);

        // Thiếu mom → rơi couple
        AvatarPick.Pick r2 = p.resolve(AvatarPick.DRIVER_WIFE, false, 0, false,
                mapOf(AvatarPick.GROUP_COUPLE, 2, AvatarPick.GROUP_FAMILY, 2), det);
        ok(AvatarPick.GROUP_COUPLE.equals(r2.group) && r2.index >= 0 && r2.index < 2,
                "thiếu mom → rơi couple");

        // Thiếu cả mom lẫn couple → rơi family
        AvatarPick.Pick r3 = p.resolve(AvatarPick.DRIVER_WIFE, false, 0, false,
                mapOf(AvatarPick.GROUP_FAMILY, 4), det);
        ok(AvatarPick.GROUP_FAMILY.equals(r3.group), "thiếu mom+couple → rơi family");

        // Thiếu driver (chuyến chẵn) → rơi couple → thiếu couple → rơi family
        AvatarPick.Pick r4 = p.resolve(AvatarPick.DRIVER_MAIN, false, 0, false,
                mapOf(AvatarPick.GROUP_COUPLE, 2), det);
        ok(AvatarPick.GROUP_COUPLE.equals(r4.group), "thiếu driver → rơi couple");

        // Không có ảnh nào hết → rơi về photo hiện tại (group == null, index == -1)
        AvatarPick.Pick r5 = p.resolve(AvatarPick.DRIVER_MAIN, true, 2, false,
                Collections.<String, Integer>emptyMap(), det);
        ok(r5.group == null && r5.index == -1, "không có ảnh nào → null/-1");

        // Có khách dù có đủ tất cả nhóm ảnh → vẫn null/-1 (không lộ ảnh riêng)
        Map<String, Integer> full = mapOf(
                AvatarPick.GROUP_FAMILY, 6, AvatarPick.GROUP_DADKIDS, 6, AvatarPick.GROUP_MOMKIDS, 6,
                AvatarPick.GROUP_COUPLE, 6, AvatarPick.GROUP_DRIVER, 6, AvatarPick.GROUP_MOM, 6);
        AvatarPick.Pick rGuest = p.resolve(AvatarPick.DRIVER_MAIN, true, 2, true, full, det);
        ok(rGuest.group == null && rGuest.index == -1, "có khách dù đủ ảnh → vẫn photo hiện tại");
        AvatarPick.Pick rStr = p.resolve(AvatarPick.DRIVER_STRANGER, false, 0, false, full, det);
        ok(rStr.group == null && rStr.index == -1, "người lái lạ dù đủ ảnh → vẫn photo hiện tại");

        // ===== 3. Ổn định suốt 1 chuyến, chuyến sau không lặp tấm liền trước =====
        AvatarPick trip = new AvatarPick(0);
        Random rnd = new Random(12345);
        int first = trip.pickIndex(AvatarPick.GROUP_FAMILY, 5, rnd);
        for (int i = 0; i < 10; i++) {
            ok(trip.pickIndex(AvatarPick.GROUP_FAMILY, 5, rnd) == first,
                    "cùng chuyến phải giữ nguyên tấm #" + i);
        }
        int prev = first;
        for (int t = 0; t < 30; t++) {
            trip.newTrip();
            int cur = trip.pickIndex(AvatarPick.GROUP_FAMILY, 5, rnd);
            ok(cur != prev, "chuyến " + t + " không được lặp tấm liền trước (" + prev + ")");
            ok(trip.pickIndex(AvatarPick.GROUP_FAMILY, 5, rnd) == cur,
                    "chuyến " + t + " gọi lại vẫn giữ nguyên tấm " + cur);
            prev = cur;
        }
        // Nhóm chỉ 1 ảnh → luôn 0, không crash
        trip.newTrip();
        ok(trip.pickIndex(AvatarPick.GROUP_MOM, 1, rnd) == 0, "nhóm 1 ảnh → 0");
        trip.newTrip();
        ok(trip.pickIndex(AvatarPick.GROUP_MOM, 1, rnd) == 0, "nhóm 1 ảnh chuyến sau → 0");

        // Xen kẽ driver ↔ couple qua các chuyến khi bác tài đi 1 mình
        AvatarPick solo = new AvatarPick(0);
        AvatarPick.Pick s0 = solo.resolve(AvatarPick.DRIVER_MAIN, false, 0, false, full, rnd);
        solo.newTrip();
        AvatarPick.Pick s1 = solo.resolve(AvatarPick.DRIVER_MAIN, false, 0, false, full, rnd);
        solo.newTrip();
        AvatarPick.Pick s2 = solo.resolve(AvatarPick.DRIVER_MAIN, false, 0, false, full, rnd);
        ok(AvatarPick.GROUP_DRIVER.equals(s0.group) && AvatarPick.GROUP_COUPLE.equals(s1.group) && AvatarPick.GROUP_DRIVER.equals(s2.group),
                "bác tài 1 mình xen kẽ driver → couple → driver, got " + s0.group + "," + s1.group + "," + s2.group);

        // ===== 4. Chống nhấp nháy: chỉ đổi khi nhóm khác, ≥ 20 s trừ xác nhận tay =====
        AvatarPick gate = new AvatarPick(0);
        ok(gate.shouldSwitch(AvatarPick.GROUP_FAMILY, 1000L, false), "lần đầu luôn cho đổi");
        gate.markSwitched(AvatarPick.GROUP_FAMILY, 1000L);
        ok(!gate.shouldSwitch(AvatarPick.GROUP_FAMILY, 50000L, false), "cùng nhóm không đổi");
        ok(!gate.shouldSwitch(AvatarPick.GROUP_FAMILY, 50000L, true), "cùng nhóm kể cả tay cũng không nhấp nháy");
        ok(!gate.shouldSwitch(AvatarPick.GROUP_DADKIDS, 1000L + 19_999L, false), "khác nhóm < 20 s bị chặn");
        ok(gate.remainingCooldownMs(AvatarPick.GROUP_DADKIDS, 1000L + 5_000L) == 15_000L, "cooldown còn đúng 15 s");
        ok(gate.shouldSwitch(AvatarPick.GROUP_DADKIDS, 1000L + 2_000L, true), "xác nhận tay vượt rào 20 s");
        ok(gate.shouldSwitch(AvatarPick.GROUP_DADKIDS, 1000L + 20_000L, false), "đủ 20 s cho đổi tự động");
        gate.markSwitched(AvatarPick.GROUP_DADKIDS, 21_000L);
        ok(gate.shouldSwitch(null, 41_000L, false), "đổi sang photo hiện tại (null) sau 20 s");
        gate.markSwitched(null, 41_000L);
        ok(!gate.shouldSwitch(null, 99_000L, false), "đang ở null thì null tiếp không đổi");

        // ===== 5. Mặc định công tắc & tên tài nguyên =====
        ok(AvatarPick.defaultEnabled(false), "chưa từng tự chọn ảnh → mặc định BẬT");
        ok(AvatarPick.defaultEnabled(true), "đã có ảnh riêng → vẫn mặc định BẬT");
        ok(AvatarPick.choiceCount("family", 4) == 5 && AvatarPick.choiceCount("driver", 5) == 5, "cả nhà có thêm suất ảnh hiện tại");
        ok("av_family_1".equals(AvatarPick.resourceName(AvatarPick.GROUP_FAMILY, 1)), "tên tài nguyên av_family_1");
        ok("av_dadkids_6".equals(AvatarPick.resourceName(AvatarPick.GROUP_DADKIDS, 6)), "tên tài nguyên av_dadkids_6");

        System.out.println("AvatarPickTest: " + pass + " pass, " + fail + " fail");
        if (fail > 0) System.exit(1);
    }
}

import java.util.HashSet;
import java.util.List;
import java.util.Set;
import com.lamslab.launcher.BlePresence;

public class BlePresenceTest {
    static int fails = 0, n = 0;
    static void ok(boolean c, String m) { n++; if (!c) { fails++; System.out.println("FAIL: " + m); } }
    static final long R = 30000L;   // 1 lần quét / 30 s

    /** Chạy rounds lần quét; mac(i) trả MAC (null = không thấy), rssi(i) trả mức sóng. */
    interface Dev { String mac(int i); int rssi(int i); }

    static void run(BlePresence p, int rounds, int mfr, int kind, Dev d) {
        for (int i = 0; i < rounds; i++) {
            long t = (i + 1) * R;
            String m = d.mac(i);
            if (m != null) p.observe(t, m, mfr, kind, d.rssi(i), true);
        }
    }

    static void scanAll(BlePresence p, int rounds, Dev... devs) {
        for (int i = 0; i < rounds; i++) {
            long t = (i + 1) * R;
            for (Dev d : devs) { String m = d.mac(i); if (m != null) p.observe(t, m, null, 0x004C, 1, d.rssi(i), true, false); }
            p.scanDone(t, true);
        }
    }

    static Dev fixed(final String mac, final int rssi) { return new Dev() { public String mac(int i) { return mac; } public int rssi(int i) { return rssi + (i % 3) - 1; } }; }

    public static void main(String[] a) {
        // 1. Xe bên đường thoáng qua (vài lần quét) → không tính
        BlePresence p = new BlePresence();
        scanAll(p, 40, new Dev() { public String mac(int i) { return i >= 5 && i < 8 ? "car1" : null; } public int rssi(int i) { return -60; } });
        ok(p.result().inCar == 0 && p.result().strangers == 0, "xe thoáng qua không tính");

        // 2. iPhone xoay MAC mỗi ~15 phút (30 lần quét) trong 45 phút: 1 cụm, trong xe
        p = new BlePresence();
        scanAll(p, 90, new Dev() {
            public String mac(int i) { return "ip" + (i / 30); }   // xoay ở vòng 30, 60 (MAC cũ vừa biến mất, mới xuất hiện ngay)
            public int rssi(int i) { return -60 + (i % 5) - 2; }
        });
        BlePresence.Result r = p.result();
        ok(r.inCar == 1 && r.strangers == 1, "iPhone xoay MAC giữ 1 cụm, inCar=1 strangers=1 (" + r.inCar + "/" + r.strangers + ")");
        ok(p.snapshot().size() == 1, "snapshot 1 cụm");
        ok(!p.snapshot().get(0).canMark, "Apple/MAC xoay không cho đánh dấu nhà");

        // 3. Sóng yếu −90 → không tính
        p = new BlePresence();
        scanAll(p, 60, fixed("weak", -90));
        ok(p.result().inCar == 0, "sóng yếu −90 không tính");

        // 4. Chưa đủ 10 phút → chưa tính; đủ thì tính
        p = new BlePresence();
        scanAll(p, 15, fixed("tv", -55));
        ok(p.result().inCar == 0, "7 phút chưa tính");
        p = new BlePresence();
        scanAll(p, 25, fixed("tv", -55));
        ok(p.result().inCar == 1, "12 phút tính");

        // 5. Máy gia đình bị loại khỏi strangers (nhưng vẫn là inCar)
        p = new BlePresence();
        Set<String> fam = new HashSet<String>(); fam.add("S-LAM");
        p.setFamily(fam);
        for (int i = 0; i < 40; i++) {
            long t = (i + 1) * R;
            p.observe(t, "m1", "S-LAM", 0x0075, 3, -50, true, false);
            p.observe(t, "m2", "S-XX", 0x0006, 4, -60, true, false);
            p.scanDone(t, true);
        }
        r = p.result();
        ok(r.inCar == 2 && r.strangers == 1, "máy nhà không phải người lạ (" + r.inCar + "/" + r.strangers + ")");
        List<BlePresence.Dev> sn = p.snapshot();
        ok(sn.size() == 2 && sn.get(0).family && sn.get(0).canMark, "snapshot đánh dấu family, canMark");

        // 6. Thiết bị ignore (cục OBD) không vào inCar
        p = new BlePresence();
        for (int i = 0; i < 40; i++) { long t = (i + 1) * R; p.observe(t, "obd", "S-OBD", 0x0000, 9, -40, true, true); p.scanDone(t, true); }
        ok(p.result().inCar == 0, "cục OBD bị bỏ");
        p = new BlePresence(); p.ignoreStable("S-OBD");
        for (int i = 0; i < 40; i++) { long t = (i + 1) * R; p.observe(t, "obd", "S-OBD", 0x0000, 9, -40, true, false); p.scanDone(t, true); }
        ok(p.result().inCar == 0, "ignoreStable");

        // 7. Phủ < 70% → không tính
        p = new BlePresence();
        scanAll(p, 60, new Dev() { public String mac(int i) { return i % 3 == 0 ? "sparse" : null; } public int rssi(int i) { return -55; } });
        ok(p.result().inCar == 0, "độ phủ 33% không tính");

        // 8. Khác manufacturer/kiểu hoặc rssi lệch >8 dB, hoặc trễ >90 s → KHÔNG nối cụm
        p = new BlePresence();
        p.observe(30000, "a1", null, 0x004C, 1, -60, true, false); p.scanDone(30000, true);
        p.observe(60000, "a2", null, 0x0075, 1, -60, true, false); p.scanDone(60000, true);   // khác mfr
        p.observe(90000, "a3", null, 0x004C, 2, -60, true, false); p.scanDone(90000, true);   // khác kiểu
        p.observe(120000, "a4", null, 0x004C, 1, -75, true, false); p.scanDone(120000, true);  // lệch 15 dB
        p.observe(300000, "a5", null, 0x004C, 1, -60, true, false); p.scanDone(300000, true);  // trễ > 90 s so với a1
        ok(p.snapshot().size() == 5, "không nối nhầm (" + p.snapshot().size() + ")");

        // 9. Hai thiết bị cùng loại cùng lúc → 2 cụm, không dồn
        p = new BlePresence();
        scanAll(p, 30, fixed("x1", -60), fixed("x2", -62));
        ok(p.result().inCar == 2 && p.result().strangers == 2, "hai máy cùng loại là 2 cụm");

        // 10. Xe đứng yên thì không ghi nhận
        p = new BlePresence();
        for (int i = 0; i < 60; i++) { long t = (i + 1) * R; p.observe(t, "st", 1, 1, -50, false); p.scanDone(t, false); }
        ok(p.result().inCar == 0 && p.snapshot().isEmpty(), "xe đứng yên không tính");

        // 11. Biến mất lâu thì không còn "trong xe"
        p = new BlePresence();
        scanAll(p, 30, fixed("gone", -55));
        ok(p.result().inCar == 1, "đang có mặt");
        for (int i = 30; i < 36; i++) p.scanDone((i + 1) * R, true);
        ok(p.result().inCar == 0, "vừa xuống xe không còn tính");

        // 12. Băm
        String h1 = BlePresence.hash("salt1", "AA:BB:CC:DD:EE:FF"), h2 = BlePresence.hash("salt2", "AA:BB:CC:DD:EE:FF");
        ok(h1.length() == 16 && !h1.equals(h2), "salt đổi băm đổi");
        ok(h1.equals(BlePresence.hash("salt1", "aa:bb:cc:dd:ee:ff")), "băm không phân biệt hoa thường");
        ok(!BlePresence.stableHash("AA:BB:CC:DD:EE:FF").contains("AA"), "stableHash là hex");

        // 13. 2.1.78: thiết bị xe đã xác nhận (băm cố định) bị loại khỏi inCar/strangers
        p = new BlePresence();
        Set<String> cs = new HashSet<String>(); cs.add("S-CAM");
        p.setCar(cs, null);
        for (int i = 0; i < 40; i++) {
            long t = (i + 1) * R;
            p.observe(t, "c1", "S-CAM", 0x0075, 3, -50, true, false, "70mai Dash Cam");
            p.observe(t, "m2", "S-XX", 0x0006, 4, -60, true, false, null);
            p.scanDone(t, true);
        }
        r = p.result();
        ok(r.inCar == 1 && r.strangers == 1, "thiết bị xe xác nhận bị loại (" + r.inCar + "/" + r.strangers + ")");
        ok(p.snapshot().get(0).car || p.snapshot().get(1).car, "snapshot đánh dấu car");

        // 14. Khớp theo tên quảng bá khi MAC đổi (băm cố định khác hẳn)
        p = new BlePresence();
        Set<String> nm = new HashSet<String>(); nm.add("Carlinkit Lite");
        p.setCar(new HashSet<String>(), nm);
        for (int i = 0; i < 40; i++) {
            long t = (i + 1) * R;
            p.observe(t, "r" + (i / 10), "S-NEW" + (i / 10), 0x0000, 7, -55, true, false, "carlinkit lite");
            p.scanDone(t, true);
        }
        ok(p.result().inCar == 0 && p.result().strangers == 0, "khớp tên khi MAC đổi");
        ok(BlePresence.usableName("Carlinkit Lite") && !BlePresence.usableName("Bob's iPhone") && !BlePresence.usableName("Galaxy S23") && !BlePresence.usableName("") && !BlePresence.usableName(null), "tên cá nhân/rỗng không dùng để khớp");
        p = new BlePresence();
        Set<String> nm2 = new HashSet<String>(); nm2.add("iPhone của Bob");   // tên điện thoại không được nạp
        p.setCar(new HashSet<String>(), nm2);
        for (int i = 0; i < 40; i++) { long t = (i + 1) * R; p.observe(t, "ph", "S-PH", 0x004C, 1, -55, true, false, "iPhone của Bob"); p.scanDone(t, true); }
        ok(p.result().strangers == 1, "tên kiểu điện thoại không loại người lạ");

        // 15. bác tài đã nhận máy → cần ≥ 2 người lạ mới là khách
        ok(BlePresence.guestNeeded(true) == 2 && BlePresence.guestNeeded(false) == 1, "lam trừ 1");

        System.out.println(fails == 0 ? "BlePresenceTest: ALL PASS (" + n + ")" : "BlePresenceTest: " + fails + " FAIL");
        if (fails > 0) System.exit(1);
    }
}

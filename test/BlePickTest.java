import java.util.ArrayList;
import java.util.List;
import com.lamslab.launcher.BlePick;

public class BlePickTest {
    static int fails = 0, n = 0;
    static void ok(boolean c, String m) { n++; if (!c) { fails++; System.out.println("FAIL: " + m); } }
    static final int N = BlePick.P_NOTIFY, W = BlePick.P_WRITE, WN = BlePick.P_WRITE_NR, R = BlePick.P_READ;
    static final String BASE = "-0000-1000-8000-00805f9b34fb";

    public static void main(String[] a) {
        // norm
        ok(BlePick.norm("0000FFF0" + BASE.toUpperCase()).equals("fff0"), "norm 128->16");
        ok(BlePick.norm("0000fff0").equals("fff0"), "norm 32 bit");
        ok(BlePick.norm("E7810A71-73AE-499D-8C15-FAA9AEF0C3F2").equals("e7810a71-73ae-499d-8c15-faa9aef0c3f2"), "norm vendor");

        // FFF0: notify FFF1, write FFF2
        List<BlePick.Ch> l = new ArrayList<BlePick.Ch>();
        l.add(new BlePick.Ch("00001800" + BASE, "00002a00" + BASE, R));
        l.add(new BlePick.Ch("0000fff0" + BASE, "0000fff1" + BASE, N));
        l.add(new BlePick.Ch("0000fff0" + BASE, "0000fff2" + BASE, WN));
        BlePick.Pair p = BlePick.pick(l);
        ok(p != null && p.known && p.notify.ch.equals("fff1") && p.write.ch.equals("fff2"), "FFF0 known");
        ok(p.writeNoResponse(), "FFF2 write no response");

        // FFE0/FFE1 chung
        l.clear();
        l.add(new BlePick.Ch("ffe0", "ffe1", N | W | WN));
        p = BlePick.pick(l);
        ok(p != null && p.known && p.notify == p.write && p.notify.ch.equals("ffe1"), "FFE1 một đặc tính");
        ok(!p.writeNoResponse(), "có WRITE thường → chờ onCharacteristicWrite");

        // vendor UUID
        l.clear();
        l.add(new BlePick.Ch("E7810A71-73AE-499D-8C15-FAA9AEF0C3F2", "BEF8D6C9-9C21-4C9E-B632-BD58C1009F9F", N | W));
        p = BlePick.pick(l);
        ok(p != null && p.known, "E7810A71 (Vgate iCar) known");

        // 18F0
        l.clear();
        l.add(new BlePick.Ch("18f0", "2af0", N));
        l.add(new BlePick.Ch("18f0", "2af1", W));
        p = BlePick.pick(l);
        ok(p != null && p.known && p.write.ch.equals("2af1"), "18F0 known");

        // Bảng đã biết ưu tiên hơn dịch vụ lạ đứng trước
        l.clear();
        l.add(new BlePick.Ch("aaaa", "bbbb", N));
        l.add(new BlePick.Ch("aaaa", "cccc", W));
        l.add(new BlePick.Ch("ffe0", "ffe1", N | W));
        p = BlePick.pick(l);
        ok(p != null && p.known && p.notify.service.equals("ffe0"), "known thắng quét tổng quát");

        // Quét tổng quát: dịch vụ lạ, hai đặc tính riêng
        l.clear();
        l.add(new BlePick.Ch("1800", "2a00", R | W));
        l.add(new BlePick.Ch("180a", "2a29", R));
        l.add(new BlePick.Ch("1234", "0001", N));
        l.add(new BlePick.Ch("1234", "0002", WN));
        p = BlePick.pick(l);
        ok(p != null && !p.known && p.notify.ch.equals("0001") && p.write.ch.equals("0002"), "quét tổng quát tách đọc/ghi");

        // Quét tổng quát: một đặc tính làm cả hai
        l.clear();
        l.add(new BlePick.Ch("5678", "0009", N | W));
        p = BlePick.pick(l);
        ok(p != null && !p.known && p.notify == p.write, "một đặc tính cả hai");

        // Dịch vụ chuẩn bị bỏ: chỉ còn 1800 (có WRITE) → không có gì dùng được
        l.clear();
        l.add(new BlePick.Ch("1800", "2a00", R | W | N));
        l.add(new BlePick.Ch("180f", "2a19", R | N));
        ok(BlePick.pick(l) == null, "chỉ dịch vụ chuẩn → null");
        ok(BlePick.pick(new ArrayList<BlePick.Ch>()) == null, "rỗng → null");
        ok(BlePick.pick(null) == null, "null → null");

        // Chỉ có notify, không có write → null
        l.clear();
        l.add(new BlePick.Ch("9999", "0001", N));
        ok(BlePick.pick(l) == null, "thiếu đặc tính ghi → null");
        // INDICATE cũng tính là đọc
        l.add(new BlePick.Ch("9999", "0002", W));
        l.set(0, new BlePick.Ch("9999", "0001", BlePick.P_INDICATE));
        ok(BlePick.pick(l) != null, "INDICATE tính là đọc");

        // split theo MTU
        byte[] d = new byte[50];
        for (int i = 0; i < d.length; i++) d[i] = (byte) i;
        List<byte[]> s = BlePick.split(d, 23);
        ok(s.size() == 3 && s.get(0).length == 20 && s.get(1).length == 20 && s.get(2).length == 10, "MTU 23 → 20/20/10");
        s = BlePick.split(d, 185);
        ok(s.size() == 1 && s.get(0).length == 50, "MTU 185 → 1 gói");
        s = BlePick.split(d, 33);
        ok(s.size() == 2 && s.get(0).length == 30 && s.get(1).length == 20, "MTU 33 → 30/20");
        s = BlePick.split(d, 5);
        ok(s.get(0).length == 20, "MTU bé → tối thiểu 20");
        boolean same = true; int k = 0;
        for (byte[] c : BlePick.split(d, 23)) for (byte b : c) { if (b != d[k++]) same = false; }
        ok(same && k == 50, "nối lại đủ byte, đúng thứ tự");
        ok(BlePick.split(new byte[0], 23).isEmpty() && BlePick.split(null, 23).isEmpty(), "rỗng");

        // tên cục
        ok(BlePick.nameLooksObd("IOS-Vlink") && BlePick.nameLooksObd("Vgate iCar Pro") && BlePick.nameLooksObd("OBDII") && BlePick.nameLooksObd("ELM327"), "tên OBD");
        ok(!BlePick.nameLooksObd("JBL Flip") && !BlePick.nameLooksObd(null), "tên không phải OBD");
        ok(BlePick.scanRank(null) == -1 && BlePick.scanRank("  ") == -1, "không tên bị bỏ");
        ok(BlePick.scanRank("OBDII") > BlePick.scanRank("Tai nghe"), "OBD xếp trước");

        // chọn kênh
        ok(BlePick.useBle(2, null) && !BlePick.useBle(1, null) && !BlePick.useBle(3, null), "LE thuần → BLE");
        ok(BlePick.useBle(1, "ble") && !BlePick.useBle(1, "rfcomm"), "prefs ble");
        ok(!BlePick.fallbackToBle(3, 1) && BlePick.fallbackToBle(3, 2) && !BlePick.fallbackToBle(1, 5), "DUAL sau 2 lần lỗi → BLE");

        System.out.println(fails == 0 ? "BlePickTest: ALL PASS (" + n + ")" : "BlePickTest: " + fails + " FAIL");
        if (fails > 0) System.exit(1);
    }
}

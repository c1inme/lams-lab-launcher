package com.lamslab.launcher;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Logic thuần (không android.*) cho kết nối cục OBD qua BLE (2.1.26): chọn cặp đặc tính đọc/ghi,
 * cắt gói ghi theo MTU, nhận diện tên cục khi quét. CHỈ ĐỌC xe – file này không tạo lệnh OBD nào.
 */
public final class BlePick {
    private BlePick() {}

    public static final int P_READ = 0x02, P_WRITE_NR = 0x04, P_WRITE = 0x08, P_NOTIFY = 0x10, P_INDICATE = 0x20;

    /** Một đặc tính GATT: UUID dịch vụ, UUID đặc tính, props (bitmask BluetoothGattCharacteristic.PROPERTY_*). */
    public static final class Ch {
        public final String service, ch;
        public final int props;
        public Ch(String service, String ch, int props) {
            this.service = norm(service); this.ch = norm(ch); this.props = props;
        }
        boolean canNotify() { return (props & (P_NOTIFY | P_INDICATE)) != 0; }
        boolean canWrite() { return (props & (P_WRITE | P_WRITE_NR)) != 0; }
    }

    /** Kết quả chọn. */
    public static final class Pair {
        public final Ch notify, write;
        /** true nếu khớp bảng đã biết; false = chọn theo quét tổng quát. */
        public final boolean known;
        Pair(Ch n, Ch w, boolean known) { this.notify = n; this.write = w; this.known = known; }
        /** Ghi không cần phản hồi (nghỉ 10 ms giữa các gói). */
        public boolean writeNoResponse() { return (write.props & P_WRITE) == 0 && (write.props & P_WRITE_NR) != 0; }
    }

    /** Bảng đã biết: {dịch vụ, đặc tính đọc (notify), đặc tính ghi}. */
    public static final String[][] KNOWN = {
            {"fff0", "fff1", "fff2"},
            {"ffe0", "ffe1", "ffe1"},
            {"e7810a71-73ae-499d-8c15-faa9aef0c3f2", "bef8d6c9-9c21-4c9e-b632-bd58c1009f9f", "bef8d6c9-9c21-4c9e-b632-bd58c1009f9f"},
            {"18f0", "2af0", "2af1"},
    };
    /** Dịch vụ chuẩn Bluetooth bỏ qua khi quét tổng quát. */
    public static final String[] STANDARD = {"1800", "1801", "180a", "180f"};

    /** Rút UUID về dạng ngắn 4 hex nếu là UUID gốc Bluetooth; chữ thường. */
    public static String norm(String u) {
        if (u == null) return "";
        String s = u.trim().toLowerCase(Locale.ROOT);
        if (s.length() == 36 && s.startsWith("0000") && s.endsWith("-0000-1000-8000-00805f9b34fb")) return s.substring(4, 8);
        if (s.length() == 8 && s.startsWith("0000")) return s.substring(4);
        return s;
    }

    public static boolean isStandardService(String svc) {
        String n = norm(svc);
        for (String s : STANDARD) if (s.equals(n)) return true;
        return false;
    }

    private static Ch find(List<Ch> all, String svc, String ch) {
        for (Ch c : all) if (c.service.equals(svc) && c.ch.equals(ch)) return c;
        return null;
    }

    /** Chọn cặp đặc tính; null nếu không có đặc tính nào dùng được. */
    public static Pair pick(List<Ch> all) {
        if (all == null || all.isEmpty()) return null;
        for (String[] k : KNOWN) {
            Ch n = find(all, k[0], k[1]), w = find(all, k[0], k[2]);
            if (n != null && w != null && n.canNotify() && w.canWrite()) return new Pair(n, w, true);
        }
        Ch n = null, w = null;
        for (Ch c : all) {
            if (isStandardService(c.service)) continue;
            // ưu tiên đặc tính vừa notify vừa write (một đặc tính làm cả hai, kiểu FFE1)
            if (c.canNotify() && c.canWrite()) { if (n == null || w == null) { if (n == null) n = c; if (w == null) w = c; } continue; }
            if (n == null && c.canNotify()) n = c;
            if (w == null && c.canWrite()) w = c;
        }
        if (n == null || w == null) return null;
        return new Pair(n, w, false);
    }

    /** Cắt dữ liệu thành các gói ≤ mtu-3 byte (ATT overhead 3). mtu &lt; 23 coi như 23. */
    public static List<byte[]> split(byte[] data, int mtu) {
        List<byte[]> out = new ArrayList<byte[]>();
        if (data == null || data.length == 0) return out;
        int size = Math.max(20, mtu - 3);
        for (int i = 0; i < data.length; i += size) {
            int n = Math.min(size, data.length - i);
            byte[] b = new byte[n];
            System.arraycopy(data, i, b, 0, n);
            out.add(b);
        }
        return out;
    }

    /** Tên thiết bị BLE trông như cục OBD. */
    public static boolean nameLooksObd(String name) {
        if (name == null) return false;
        String n = name.toUpperCase(Locale.ROOT).replace("-", "").replace(" ", "");
        String[] keys = {"OBD", "VGATE", "VLINK", "ICAR", "ELM", "IOS"};
        for (String k : keys) if (n.contains(k)) return true;
        return false;
    }

    /** Lọc kết quả quét: giữ thiết bị có tên (trống thì bỏ); cục giống OBD xếp trước. Đầu vào/ra: tên. */
    public static int scanRank(String name) {
        if (name == null || name.trim().length() == 0) return -1;
        return nameLooksObd(name) ? 2 : 1;
    }

    /** Có nên thử BLE: thiết bị LE thuần, hoặc prefs đã nhớ "ble". type: 1 classic, 2 LE, 3 dual. */
    public static boolean useBle(int deviceType, String prefTransport) {
        if ("ble".equals(prefTransport)) return true;
        return deviceType == 2;
    }

    /** RFCOMM đã hỏng liên tiếp rfFails lần và thiết bị DUAL → thử BLE. */
    public static boolean fallbackToBle(int deviceType, int rfFails) {
        return deviceType == 3 && rfFails >= 2;
    }
}

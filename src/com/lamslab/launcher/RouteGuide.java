package com.lamslab.launcher;

import java.io.ByteArrayOutputStream;
import java.nio.charset.Charset;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Chỉ dẫn rẽ lên màn/taplo xe qua CarPlay Route Guidance.
 *
 * Nửa phía launcher, Java thuần (test được trên Mac):
 *  1. parse(): đọc thông báo dẫn đường Google Maps (tiêu đề = khoảng cách, nội dung = câu chỉ dẫn, dòng phụ = ETA/quãng còn lại)
 *     → Step {maneuver, mét tới chỗ rẽ, tên đường sau khi rẽ, mét còn lại, phút còn lại}.
 *  2. encRouteUpdate()/encManeuverUpdate(): đóng gói theo khuôn tin iAP2 (0x40 0x40, độ dài, mã tin, tham số len-id-data).
 *
 * CHƯA nối: chỗ gửi vào tiến trình CarPlay của box (sd_carplay / com.suding.speedplay) – phải dò trước
 * Mã tin/ID tham số lấy theo mô tả công khai iAP2 RouteGuidance
 * (0x5200 Start, 0x5201 RouteGuidanceUpdate, 0x5202 ManeuverUpdate, 0x5203 Stop) – đối chiếu khi dò.
 * Không ghi CAN/OBD.
 */
public final class RouteGuide {
    private RouteGuide() { }

    // Kiểu rẽ (giá trị theo enum ManeuverType iAP2)
    public static final int M_NONE = 0, M_LEFT = 1, M_RIGHT = 2, M_STRAIGHT = 3, M_UTURN = 4, M_FOLLOW = 5,
            M_ROUND_IN = 6, M_ROUND_OUT = 7, M_OFF_RAMP = 8, M_ON_RAMP = 9, M_ARRIVE = 12,
            M_KEEP_LEFT = 13, M_KEEP_RIGHT = 14, M_SLIGHT_LEFT = 20, M_SLIGHT_RIGHT = 21;

    public static final int MSG_START = 0x5200, MSG_ROUTE = 0x5201, MSG_MANEUVER = 0x5202, MSG_STOP = 0x5203;

    public static final class Step {
        public int maneuver = M_NONE;
        public int distToTurnM = -1;      // mét tới chỗ rẽ
        public String road = "";          // tên đường sau khi rẽ
        public String text = "";          // câu chỉ dẫn gốc
        public int remainM = -1;          // quãng còn lại
        public int remainMin = -1;        // phút còn lại
        public boolean valid() { return maneuver != M_NONE || distToTurnM >= 0; }
        @Override public String toString() {
            return "Step{m=" + maneuver + ", d=" + distToTurnM + ", road=" + road + ", remain=" + remainM + "m/" + remainMin + "'}";
        }
    }

    private static final Pattern DIST = Pattern.compile("(\\d+(?:[.,]\\d+)?)\\s*(km|m|mi|ft)\\b", Pattern.CASE_INSENSITIVE);
    private static final Pattern MIN = Pattern.compile("(?:(\\d+)\\s*(?:giờ|gio|h|hr|hours?))?\\s*(\\d+)\\s*(?:phút|phut|min)", Pattern.CASE_INSENSITIVE);
    private static final Pattern ROAD = Pattern.compile("(?:vào|vao|lên|len|onto|on|toward|towards|về phía|ve phia|hướng|huong)\\s+(.+)$", Pattern.CASE_INSENSITIVE);

    /** Đọc thông báo dẫn đường. title/text/sub có thể rỗng. */
    public static Step parse(String title, String text, String sub) {
        Step s = new Step();
        title = n(title); text = n(text); sub = n(sub);
        // Google Maps: tiêu đề "300 m" / "1,2 km", nội dung "Rẽ trái vào Lê Lợi"; có bản đảo ngược
        String instr = text, distSrc = title;
        if (DIST.matcher(text).lookingAt() && !DIST.matcher(title).lookingAt()) { instr = title; distSrc = text; }
        s.text = instr;
        s.distToTurnM = meters(distSrc);
        s.maneuver = maneuver(instr);
        Matcher r = ROAD.matcher(instr);
        if (r.find()) s.road = r.group(1).trim();
        // dòng phụ: "15 phút · 6,2 km · 17:56"
        Matcher m = MIN.matcher(sub);
        if (m.find()) s.remainMin = (m.group(1) != null ? Integer.parseInt(m.group(1)) * 60 : 0) + Integer.parseInt(m.group(2));
        s.remainM = meters(sub);
        return s;
    }

    static String n(String v) { return v == null ? "" : v.trim(); }

    /** Khoảng cách đầu tiên trong chuỗi → mét (-1 nếu không có). */
    public static int meters(String v) {
        Matcher m = DIST.matcher(n(v));
        if (!m.find()) return -1;
        double x = Double.parseDouble(m.group(1).replace(',', '.'));
        String u = m.group(2).toLowerCase(Locale.ROOT);
        if (u.equals("km")) x *= 1000;
        else if (u.equals("mi")) x *= 1609.344;
        else if (u.equals("ft")) x *= 0.3048;
        return (int) Math.round(x);
    }

    /** Câu chỉ dẫn (Việt/Anh) → kiểu rẽ. */
    public static int maneuver(String instr) {
        String s = n(instr).toLowerCase(Locale.ROOT);
        if (s.length() == 0) return M_NONE;
        if (has(s, "quay đầu", "quay dau", "u-turn", "make a u")) return M_UTURN;
        if (has(s, "vòng xuyến", "vong xuyen", "bùng binh", "bung binh", "roundabout")) {
            return has(s, "ra khỏi", "ra khoi", "exit", "lối ra", "loi ra") && !has(s, "vào vòng", "vao vong", "enter") ? M_ROUND_OUT : M_ROUND_IN;
        }
        if (has(s, "đã đến", "da den", "đến nơi", "den noi", "arrive", "destination", "điểm đến", "diem den")) return M_ARRIVE;
        if (has(s, "nhập làn", "nhap lan", "lên đường cao tốc", "len duong cao toc", "on-ramp", "take the ramp onto", "merge")) return M_ON_RAMP;
        if (has(s, "lối ra", "loi ra", "đi ra", "exit", "off-ramp")) return M_OFF_RAMP;
        if (has(s, "chếch trái", "chech trai", "slight left", "hơi rẽ trái")) return M_SLIGHT_LEFT;
        if (has(s, "chếch phải", "chech phai", "slight right", "hơi rẽ phải")) return M_SLIGHT_RIGHT;
        if (has(s, "đi bên trái", "di ben trai", "giữ bên trái", "giu ben trai", "keep left", "giữ làn trái")) return M_KEEP_LEFT;
        if (has(s, "đi bên phải", "di ben phai", "giữ bên phải", "giu ben phai", "keep right", "giữ làn phải")) return M_KEEP_RIGHT;
        if (has(s, "rẽ trái", "re trai", "queo trái", "quẹo trái", "turn left", "left")) return M_LEFT;
        if (has(s, "rẽ phải", "re phai", "queo phải", "quẹo phải", "turn right", "right")) return M_RIGHT;
        if (has(s, "đi thẳng", "di thang", "tiếp tục", "tiep tuc", "continue", "straight", "head")) return M_STRAIGHT;
        return M_FOLLOW;
    }

    private static boolean has(String s, String... ks) {
        for (String k : ks) if (s.contains(k)) return true;
        return false;
    }

    // ───────────────────────── đóng gói iAP2 ─────────────────────────

    private static final Charset UTF8 = Charset.forName("UTF-8");

    /** Một tham số iAP2: [len 2B (gồm 4B đầu)][id 2B][data]. */
    static void param(ByteArrayOutputStream o, int id, byte[] data) {
        int len = 4 + data.length;
        o.write((len >> 8) & 0xff); o.write(len & 0xff);
        o.write((id >> 8) & 0xff); o.write(id & 0xff);
        o.write(data, 0, data.length);
    }

    static byte[] u8(int v) { return new byte[]{(byte) v}; }
    static byte[] u16(int v) { return new byte[]{(byte) (v >> 8), (byte) v}; }
    static byte[] u32(long v) { return new byte[]{(byte) (v >> 24), (byte) (v >> 16), (byte) (v >> 8), (byte) v}; }
    static byte[] str(String s) {   // UTF-8 kết thúc bằng 0, cắt 120 byte
        byte[] b = n(s).getBytes(UTF8);
        int k = Math.min(b.length, 120);
        byte[] r = new byte[k + 1];
        System.arraycopy(b, 0, r, 0, k);
        return r;
    }

    /** Khung tin: 0x40 0x40, độ dài cả khung (2B), mã tin (2B), tham số. */
    static byte[] message(int id, ByteArrayOutputStream params) {
        byte[] p = params.toByteArray();
        int len = 6 + p.length;
        byte[] r = new byte[len];
        r[0] = 0x40; r[1] = 0x40;
        r[2] = (byte) (len >> 8); r[3] = (byte) len;
        r[4] = (byte) (id >> 8); r[5] = (byte) id;
        System.arraycopy(p, 0, r, 6, p.length);
        return r;
    }

    /** RouteGuidanceUpdate: trạng thái đang dẫn (1), tên đường, quãng/thời gian còn lại, khoảng tới chỗ rẽ, số bước = 1. */
    public static byte[] encRouteUpdate(int componentId, Step s) {
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        param(o, 0, u16(componentId));
        param(o, 1, u8(s.maneuver == M_ARRIVE ? 2 : 1));      // RouteGuidanceState: 1 đang dẫn, 2 đã đến
        param(o, 2, u8(s.distToTurnM >= 0 && s.distToTurnM < 50 ? 2 : 1)); // ManeuverState: 1 tiếp tục, 2 sắp rẽ
        param(o, 3, str(s.road));
        if (s.remainMin >= 0) param(o, 6, u32(s.remainMin * 60L));
        if (s.remainM >= 0) param(o, 7, u32(s.remainM));
        if (s.distToTurnM >= 0) param(o, 10, u32(s.distToTurnM));
        param(o, 13, u16(1));
        return message(MSG_ROUTE, o);
    }

    /** ManeuverUpdate cho bước kế tiếp (index 0). */
    public static byte[] encManeuverUpdate(int componentId, Step s) {
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        param(o, 0, u16(componentId));
        param(o, 1, u16(0));
        param(o, 2, str(s.text));
        param(o, 3, u8(s.maneuver));
        param(o, 4, str(s.road));
        if (s.distToTurnM >= 0) param(o, 5, u32(s.distToTurnM));
        return message(MSG_MANEUVER, o);
    }

    public static String hex(byte[] b) {
        StringBuilder sb = new StringBuilder(b.length * 2);
        for (byte x : b) sb.append(String.format(Locale.ROOT, "%02X", x & 0xff));
        return sb.toString();
    }
}

package com.lamslab.launcher;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Phân tích phản hồi ELM327 (OBD2). Java thuần, không phụ thuộc Android, không ném lỗi. */
public final class ObdParse {
    private ObdParse() {}

    private static final String[] BAD = {"NODATA", "UNABLETOCONNECT", "ERROR", "STOPPED", "?", "CANERROR", "BUSBUSY", "BUFFERFULL"};
    private static final Pattern V_PAT = Pattern.compile("(\\d{1,2}(?:\\.\\d+)?)\\s*V", Pattern.CASE_INSENSITIVE);
    private static final Pattern FRAME_PREFIX = Pattern.compile("^[0-9A-F]:");

    /** Chuỗi hex liền (HOA, không khoảng trắng/'>'/SEARCHING/BUS INIT) hoặc null nếu rỗng/lỗi. */
    public static String clean(String raw) {
        if (raw == null) return null;
        String s = raw.toUpperCase(Locale.ROOT);
        s = s.replace("SEARCHING...", "").replace("SEARCHING", "");
        s = s.replaceAll("BUS\\s*INIT\\s*:?\\s*(\\.\\.\\.)?\\s*OK", "");
        String compact = s.replaceAll("[\\s>]", "");
        if (compact.isEmpty()) return null;
        for (String b : BAD) if (compact.contains(b)) return null;
        return compact;
    }

    private static int hex(String s, int at, int len) {
        if (s == null || at < 0 || at + len > s.length()) return -1;
        try {
            return Integer.parseInt(s.substring(at, at + len), 16);
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    /** Vị trí byte dữ liệu đầu tiên sau "41 <pid>" hoặc -1. */
    private static int dataAt(String raw, String pid) {
        String s = clean(raw);
        if (s == null) return -1;
        int i = s.indexOf("41" + pid);
        return i < 0 ? -1 : i + 4;
    }

    public static int speedKmh(String raw) {
        String s = clean(raw);
        int p = dataAt(raw, "0D");
        return p < 0 ? -1 : hex(s, p, 2);
    }

    public static int rpm(String raw) {
        String s = clean(raw);
        int p = dataAt(raw, "0C");
        if (p < 0) return -1;
        int a = hex(s, p, 2), b = hex(s, p + 2, 2);
        if (a < 0 || b < 0) return -1;
        return (256 * a + b) / 4;
    }

    /** Nhiệt độ nước làm mát °C (A-40); dưới 0 thì cắt về 0; lỗi = -1. */
    public static int coolantC(String raw) {
        String s = clean(raw);
        int p = dataAt(raw, "05");
        if (p < 0) return -1;
        int a = hex(s, p, 2);
        if (a < 0) return -1;
        return Math.max(0, a - 40);
    }

    /** Điện áp: "12.6V" (ATRV) hoặc PID 0142; lỗi = -1. */
    public static double voltage(String raw) {
        if (raw == null) return -1;
        String up = raw.toUpperCase(Locale.ROOT);
        if (up.contains("NO DATA") || up.contains("UNABLE") || up.contains("ERROR")) return -1;
        Matcher m = V_PAT.matcher(up);
        if (m.find()) {
            try {
                return Double.parseDouble(m.group(1));
            } catch (NumberFormatException e) {
                return -1;
            }
        }
        String s = clean(raw);
        int p = dataAt(raw, "42");
        if (p < 0) return -1;
        int a = hex(s, p, 2), b = hex(s, p + 2, 2);
        if (a < 0 || b < 0) return -1;
        return (256 * a + b) / 1000.0;
    }

    public static boolean milOn(String raw) {
        String s = clean(raw);
        int p = dataAt(raw, "01");
        int a = p < 0 ? -1 : hex(s, p, 2);
        return a >= 0 && (a & 0x80) != 0;
    }

    public static int dtcCount(String raw) {
        String s = clean(raw);
        int p = dataAt(raw, "01");
        int a = p < 0 ? -1 : hex(s, p, 2);
        return a < 0 ? -1 : (a & 0x7F);
    }

    /** Mode 03. Trả null nếu dữ liệu xấu/không có phản hồi; danh sách rỗng nếu xe không có lỗi. */
    public static List<String> dtcs(String raw) {
        if (raw == null) return null;
        String up = raw.toUpperCase(Locale.ROOT).replace("SEARCHING...", "");
        up = up.replaceAll("BUS\\s*INIT\\s*:?\\s*(\\.\\.\\.)?\\s*OK", "");
        for (String b : BAD) if (up.replaceAll("\\s", "").contains(b)) return null;
        String[] lines = up.split("[\\r\\n]+");
        List<String> out = new ArrayList<String>();
        boolean any = false;

        boolean multi = false;
        for (String ln : lines) if (FRAME_PREFIX.matcher(ln.trim().replace(" ", "")).find()) { multi = true; break; }

        if (multi) {
            // dòng đầu: độ dài hex (vd 00A) ; các dòng "n: ..." nối lại
            StringBuilder body = new StringBuilder();
            int total = -1;
            for (String ln : lines) {
                String t = ln.replaceAll("[\\s>]", "");
                if (t.isEmpty()) continue;
                if (FRAME_PREFIX.matcher(t).find()) body.append(t.substring(2));
                else if (total < 0 && t.matches("[0-9A-F]{3}")) total = hex(t, 0, 3);
            }
            String b = body.toString();
            if (total >= 0 && total * 2 <= b.length()) b = b.substring(0, total * 2);
            if (!b.startsWith("43")) return null;
            if (!decode(b, out)) return null;
            return out;
        }
        for (String ln : lines) {
            String t = ln.replaceAll("[\\s>]", "");
            if (t.isEmpty()) continue;
            if (!t.startsWith("43")) continue;
            if (!decode(t, out)) return null;
            any = true;
        }
        return any ? out : null;
    }

    /** s bắt đầu bằng "43"; thêm mã vào out. Trả false nếu hex hỏng. */
    private static boolean decode(String s, List<String> out) {
        String data = s.substring(2);
        if (data.length() % 2 != 0 || !data.matches("[0-9A-F]*")) return false;
        int nBytes = data.length() / 2;
        int start = 0;
        if (nBytes % 2 == 1) start = 1; // lẻ: byte đầu là số đếm (CAN)
        for (int i = start * 2; i + 4 <= data.length(); i += 4) {
            int v = hex(data, i, 4);
            if (v <= 0) continue; // 0000 là đệm
            String code = codeOf(v);
            if (!out.contains(code)) out.add(code);
        }
        return true;
    }

    private static String codeOf(int v) {
        char[] sys = {'P', 'C', 'B', 'U'};
        int hi = (v >> 14) & 3;
        int d2 = (v >> 12) & 3;
        return "" + sys[hi] + d2 + String.format(Locale.ROOT, "%03X", v & 0xFFF);
    }

    /** P0455 (rò hơi xăng lớn) / P0457 (nắp xăng lỏng/mở) – Seltos không có cảm biến cửa nắp xăng, chỉ lộ qua mã EVAP. */
    public static boolean fuelCapCode(String code) {
        return code != null && (code.trim().equalsIgnoreCase("P0455") || code.trim().equalsIgnoreCase("P0457"));
    }

    public static String describe(String code) {
        if (code == null || code.length() < 5) return "Mã lỗi không rõ";
        String c = code.toUpperCase(Locale.ROOT);
        switch (c) {
            case "P0300": return "Động cơ bỏ máy ngẫu nhiên";
            case "P0301": return "Xi-lanh 1 bỏ máy";
            case "P0302": return "Xi-lanh 2 bỏ máy";
            case "P0303": return "Xi-lanh 3 bỏ máy";
            case "P0304": return "Xi-lanh 4 bỏ máy";
            case "P0171": return "Hỗn hợp nhiên liệu quá nghèo (dãy 1)";
            case "P0172": return "Hỗn hợp nhiên liệu quá giàu (dãy 1)";
            case "P0420": return "Hiệu suất bộ xúc tác thấp (dãy 1)";
            case "P0128": return "Nhiệt độ nước làm mát thấp hơn mức thường (van hằng nhiệt)";
            case "P0113": return "Cảm biến nhiệt độ khí nạp: tín hiệu cao";
            case "P0118": return "Cảm biến nhiệt độ nước làm mát: tín hiệu cao";
            case "P0130": case "P0131": case "P0132": case "P0133": case "P0134": case "P0135":
            case "P0136": case "P0137": case "P0138": case "P0139": case "P0140": case "P0141":
                return "Lỗi cảm biến oxy";
            case "P0440": case "P0441": case "P0442": case "P0443": case "P0446": case "P0456":
                return "Lỗi hệ thống hơi xăng (EVAP)";
            case "P0455": return "Hơi xăng rò lớn – thường do nắp bình xăng lỏng/mở";
            case "P0457": return "Nắp bình xăng lỏng hoặc chưa đóng";
            case "P0505": return "Lỗi hệ thống điều khiển chạy không tải";
            case "P0562": return "Điện áp hệ thống thấp";
            case "P0563": return "Điện áp hệ thống cao";
            case "P0700": return "Lỗi hệ thống điều khiển hộp số";
            case "U0100": return "Mất liên lạc với ECU động cơ";
            default:
        }
        if (c.charAt(1) == '0') return "Mã lỗi chung – tra theo hãng";
        if (c.charAt(1) == '1') return "Mã riêng của hãng";
        return "Mã lỗi không rõ";
    }

    private static String norm(String n) {
        return n == null ? "" : n.toUpperCase(Locale.ROOT).replaceAll("[-\\s]", "");
    }

    /** Tên Bluetooth trông như cục OBD (không phân biệt hoa thường, bỏ '-' và khoảng trắng). */
    public static boolean isObdName(String name) {
        String n = norm(name);
        String[] keys = {"VLINK", "OBD", "ELM", "VGATE", "ICAR", "KONNWEI"};
        for (String k : keys) if (n.contains(k)) return true;
        return false;
    }

    /** "IOS-Vlink" là BLE, SPP không nối được. */
    public static boolean isBleOnly(String name) {
        String n = norm(name);
        return n.contains("IOS") && n.contains("VLINK");
    }

    // ---------------- v2: bảng PID ----------------

    /** Mô tả 1 PID mode 01. warn/crit = NaN nếu không có ngưỡng. */
    public static final class PidInfo {
        public final int pid;
        public final String name, unit;
        public final int decimals;
        public final double warn, crit;
        /** true: giá trị THẤP mới nguy hiểm (xăng, điện áp). */
        public final boolean inverted;
        /** true: so ngưỡng theo |giá trị| (fuel trim). */
        public final boolean abs;
        /** Số byte dữ liệu công thức cần. */
        public final int bytes;

        PidInfo(int pid, String name, String unit, int decimals, double warn, double crit,
                boolean inverted, boolean abs, int bytes) {
            this.pid = pid; this.name = name; this.unit = unit; this.decimals = decimals;
            this.warn = warn; this.crit = crit; this.inverted = inverted; this.abs = abs; this.bytes = bytes;
        }

        /** 0 ok / 1 vàng / 2 đỏ. NaN -> 0. */
        public static int level(PidInfo p, double v) {
            if (p == null || Double.isNaN(v)) return 0;
            if (p.abs) v = Math.abs(v);
            if (p.inverted) {
                if (!Double.isNaN(p.crit) && v < p.crit) return 2;
                if (!Double.isNaN(p.warn) && v < p.warn) return 1;
            } else {
                if (!Double.isNaN(p.crit) && v >= p.crit) return 2;
                if (!Double.isNaN(p.warn) && v >= p.warn) return 1;
            }
            return 0;
        }
    }

    public static int level(PidInfo p, double v) { return PidInfo.level(p, v); }

    /** Nút ⓘ – {là gì, vượt/thấp thì ảnh hưởng gì, nên kiểm tra gì}. null nếu chưa có. */
    public static String[] explain(int pid) {
        switch (pid) {
            case 0x05: return new String[]{
                "Nhiệt độ nước làm mát động cơ – cho biết máy nóng tới đâu. Máy chạy khoẻ và tiết kiệm nhất ở 85–98 °C.",
                "Cao (≥100 °C): máy dễ quá nhiệt, hở gioăng quy-lát, cong mặt máy – sửa rất tốn. Thấp lâu (<70 °C khi đã chạy xa): hao xăng, máy mòn nhanh.",
                "Nếu cao: dừng xe nơi an toàn, để máy nổ không tải cho quạt chạy; KHÔNG mở nắp két nước khi nóng. Sau đó xem mức nước mát trong bình phụ, quạt két nước có quay không, có rò nước dưới gầm. Thấp mãi: van hằng nhiệt kẹt mở – đưa gara."};
            case 0x42: return new String[]{
                "Điện áp ắc quy / hệ thống điện. Máy đang chạy thì máy phát sạc lên 13,8–14,4 V; tắt máy ắc quy khoẻ còn 12,4–12,7 V.",
                "Thấp khi máy chạy: máy phát không sạc → ắc quy cạn dần, sáng mai có thể không đề nổ. Cao (>14,8 V): sạc quá áp, ắc quy phồng, hỏng đồ điện.",
                "Thấp: kiểm tra dây curoa máy phát, cọc bình có lỏng/rỉ, ắc quy đã dùng >3 năm chưa (gara đo miễn phí). Cao: bộ chỉnh điện máy phát – đưa gara."};
            case 0x0C: return new String[]{
                "Vòng tua máy – số vòng quay trục khuỷu mỗi phút. Nổ không tải thường 650–850 v/p.",
                "Không tải lên xuống thất thường hoặc rung: máy bỏ máy, bugi/kim phun bẩn. Tua cao kéo dài: hao xăng, nóng máy.",
                "Không tải không đều: vệ sinh bướm ga, kiểm tra bugi. Kèm đèn lỗi động cơ → đọc lỗi động cơ."};
            case 0x04: return new String[]{
                "Tải động cơ – máy đang phải làm việc bao nhiêu % sức. Chạy đều 20–50 %, leo dốc/đạp sâu sẽ cao – bình thường.",
                "Đứng yên mà tải cao (>40 %): máy đang gánh thêm (máy lạnh, đèn, quạt) hoặc có trở lực (lọc gió nghẹt) → hao xăng.",
                "Đứng yên tải cao: tắt máy lạnh thử, xem lọc gió động cơ đã thay chưa (thường 20.000 km)."};
            case 0x11: return new String[]{
                "Độ mở bướm ga – cửa điều khiển lượng gió vào máy, đi theo chân ga.",
                "Chỉ để xem. Nhả ga mà vẫn mở lớn bất thường thì cảm biến/bướm ga bẩn.",
                "Không tải không đều hoặc chân ga \"trễ\": vệ sinh bướm ga (gara làm nhanh, rẻ)."};
            case 0x49: case 0x4A: return new String[]{
                "Vị trí bàn đạp ga – anh đang đạp ga sâu bao nhiêu (0 % nhả, 100 % đạp hết). Xe có 2 cảm biến để đối chiếu nhau.",
                "Chỉ để xem. Đạp sâu thường xuyên → hao xăng.",
                "Hai cảm biến lệch nhau nhiều → xe tự báo lỗi động cơ; đọc lỗi động cơ."};
            case 0x0B: return new String[]{
                "Áp suất cổ hút – độ \"hút\" của máy. Nổ không tải máy kín hơi thì thấp (25–45 kPa); đạp sâu lên gần áp suất ngoài trời (~100 kPa).",
                "Không tải mà cao: có chỗ hở cổ hút/ống chân không → không tải rung, hao xăng, đèn lỗi.",
                "Nghe tiếng xì ở khoang máy, kiểm tra ống cao su cổ hút, ống trợ lực phanh; gara xịt khói tìm chỗ hở."};
            case 0x0F: return new String[]{
                "Nhiệt độ khí nạp – gió vào máy nóng hay mát. Thường cao hơn ngoài trời 5–15 °C.",
                "Khí nạp nóng (>50 °C, kẹt xe/nắng): gió loãng → máy yếu đi, hao xăng, dễ kích nổ.",
                "Bình thường khi kẹt xe. Luôn cao dù xe chạy: xem quạt két nước, khe hút gió có bị che."};
            case 0x0E: return new String[]{
                "Góc đánh lửa sớm – bugi đánh lửa trước điểm chết trên bao nhiêu độ. Máy tự chỉnh để chạy khoẻ nhất.",
                "Bị lùi về âm khi đang chạy: máy nghe tiếng kích nổ (lóc cóc) và tự giảm góc để bảo vệ → máy yếu, hao xăng.",
                "Đổ xăng đúng loại (RON 95 nếu sách hướng dẫn yêu cầu), vệ sinh muội than, kiểm tra bugi."};
            case 0x06: return new String[]{
                "Hiệu chỉnh nhiên liệu ngắn hạn – máy đang tự thêm (+) hoặc bớt (−) xăng ngay lúc này để cháy đủ. Dao động quanh 0 là bình thường.",
                "Lệch lớn kéo dài (> ±10 %): hỗn hợp xăng–gió không chuẩn → hao xăng, máy yếu, hại bộ xúc tác.",
                "Xem số dài hạn bên dưới – nó cho biết lỗi có kéo dài không."};
            case 0x07: return new String[]{
                "Hiệu chỉnh nhiên liệu dài hạn – mức máy đã \"học\" để bù xăng lâu dài. Phản ánh sức khoẻ kim phun, lọc gió, cảm biến.",
                "Dương lớn (> +10 %): máy thiếu xăng/thừa gió – hở cổ hút, lọc xăng nghẹt, bơm xăng yếu. Âm lớn (< −10 %): dư xăng – kim phun rỉ, cảm biến oxy sai → hao xăng, khói đen.",
                "Dương: kiểm tra hở cổ hút, lọc gió, lọc xăng. Âm: vệ sinh kim phun, kiểm tra cảm biến oxy. Lệch > 20 % → đưa gara sớm."};
            default: return null;
        }
    }

    /** Lời giải thích dễ hiểu – {chuẩn, trạng thái, mức 0 ổn / 1 lưu ý / 2 nguy hiểm / -1 chỉ thông tin}.
     *  rpm, kmh: để biết đang nổ không tải (rpm>0, kmh<3) hay đang chạy; NaN nếu không rõ. null nếu PID chưa có lời giải. */
    public static Object[] norm(int pid, double v, double rpm, double kmh) {
        if (Double.isNaN(v)) return null;
        boolean running = !Double.isNaN(rpm) && rpm > 300;
        boolean idle = running && (Double.isNaN(kmh) || kmh < 3) && rpm < 1100;
        switch (pid) {
            case 0x05:
                if (v < 70) return new Object[]{"Chuẩn 85–98 °C", "Máy còn nguội – chạy êm, chưa nên ép ga", 1};
                if (v < 85) return new Object[]{"Chuẩn 85–98 °C", "Đang ấm lên", 0};
                if (v <= 98) return new Object[]{"Chuẩn 85–98 °C", "Bình thường", 0};
                if (v < 105) return new Object[]{"Chuẩn 85–98 °C", "Cao hơn chuẩn – để ý", 1};
                return new Object[]{"Chuẩn 85–98 °C", "Quá nóng – nên dừng xe", 2};
            case 0x04:
                if (idle) return new Object[]{"Nổ không tải 15–35 %", v <= 40 ? "Bình thường" : "Cao khi đứng yên – đang bật máy lạnh/đèn?", v <= 40 ? 0 : 1};
                if (v >= 85) return new Object[]{"Chạy đều 20–50 %", "Máy đang gánh nặng (leo dốc/đạp sâu)", -1};
                return new Object[]{"Chạy đều 20–50 %", v <= 55 ? "Nhẹ nhàng" : "Đang tải vừa", -1};
            case 0x11:
                if (idle) return new Object[]{"Không đạp ga ≈ 10–20 %", "Theo chân ga", -1};
                return new Object[]{"Theo chân ga", v < 30 ? "Ga nhẹ" : v < 60 ? "Ga vừa" : "Ga sâu", -1};
            case 0x49: case 0x4A:
                return new Object[]{"0 % = nhả ga · 100 % = đạp hết", v < 5 ? "Đang nhả ga" : v < 40 ? "Đạp nhẹ" : v < 75 ? "Đạp vừa" : "Đạp sâu", -1};
            case 0x0B:
                if (idle) {
                    if (v <= 45) return new Object[]{"Nổ không tải 25–45 kPa", "Bình thường – máy kín hơi", 0};
                    if (v <= 55) return new Object[]{"Nổ không tải 25–45 kPa", "Hơi cao – để ý", 1};
                    return new Object[]{"Nổ không tải 25–45 kPa", "Cao – có thể hở cổ hút, nên kiểm tra", 2};
                }
                return new Object[]{"Đạp sâu ≈ 100 kPa", v >= 85 ? "Đang đạp sâu" : "Bình thường", -1};
            case 0x0F:
                if (v <= 50) return new Object[]{"Chuẩn ≤ 50 °C", "Bình thường", 0};
                if (v <= 65) return new Object[]{"Chuẩn ≤ 50 °C", "Khí nạp nóng (kẹt xe/nắng) – máy yếu đi chút", 1};
                return new Object[]{"Chuẩn ≤ 50 °C", "Rất nóng – xe hao xăng, yếu hơn", 2};
            case 0x0E:
                if (idle) return new Object[]{"Nổ không tải 5–20 °", v >= 0 && v <= 25 ? "Bình thường" : "Lệch chuẩn – để ý", v >= 0 && v <= 25 ? 0 : 1};
                if (v < 0) return new Object[]{"Chạy 10–40 °", "Máy lùi góc lửa – có thể kích nổ/xăng kém", 1};
                return new Object[]{"Chạy 10–40 °", "Bình thường", 0};
            case 0x06: {
                double a = Math.abs(v);
                if (a <= 10) return new Object[]{"Chuẩn trong ±10 %", "Bình thường", 0};
                return new Object[]{"Chuẩn trong ±10 %", v > 0 ? "Đang bù thêm xăng (thiếu xăng/hở gió)" : "Đang bớt xăng (dư xăng)", a > 20 ? 2 : 1};
            }
            case 0x07: {
                double a = Math.abs(v);
                if (a <= 5) return new Object[]{"Tốt trong ±5 % · chấp nhận ±10 %", "Tốt – kim phun, lọc gió ổn", 0};
                if (a <= 10) return new Object[]{"Tốt trong ±5 % · chấp nhận ±10 %", v > 0 ? "Hơi thiếu xăng – chấp nhận được" : "Hơi dư xăng – chấp nhận được", 0};
                return new Object[]{"Tốt trong ±5 % · chấp nhận ±10 %", v > 0 ? "Thiếu xăng lâu dài – kiểm tra lọc gió, rò khí, kim phun" : "Dư xăng lâu dài – kiểm tra kim phun, cảm biến oxy", a > 20 ? 2 : 1};
            }
            case 0x42:
                if (running) {
                    if (v < 13.2) return new Object[]{"Máy chạy 13,8–14,4 V", "Thấp – máy phát sạc yếu", v < 12.5 ? 2 : 1};
                    if (v < 13.8) return new Object[]{"Máy chạy 13,8–14,4 V", "Hơi thấp – vẫn đang sạc", 0};
                    if (v <= 14.8) return new Object[]{"Máy chạy 13,8–14,4 V", "Đang sạc tốt", 0};
                    return new Object[]{"Máy chạy 13,8–14,4 V", "Cao – sạc quá áp, nên kiểm tra", 2};
                }
                if (v >= 12.4) return new Object[]{"Tắt máy 12,4–12,7 V", "Ắc quy đầy", 0};
                if (v >= 12.0) return new Object[]{"Tắt máy 12,4–12,7 V", "Ắc quy hơi yếu", 1};
                return new Object[]{"Tắt máy 12,4–12,7 V", "Ắc quy yếu – sắp hết", 2};
            default: return null;
        }
    }

    private static final double N = Double.NaN;

    private static PidInfo pi(int pid, String name, String unit, int dec, double warn, double crit, boolean inv, boolean abs, int bytes) {
        return new PidInfo(pid, name, unit, dec, warn, crit, inv, abs, bytes);
    }

    public static final PidInfo[] TABLE = {
        pi(0x04, "Tải động cơ", "%", 0, 70, 90, false, false, 1),
        pi(0x05, "Nước làm mát", "°C", 0, 100, 105, false, false, 1),
        pi(0x06, "Fuel trim ngắn B1", "%", 1, 10, 20, false, true, 1),
        pi(0x07, "Fuel trim dài B1", "%", 1, 10, 20, false, true, 1),
        pi(0x0A, "Áp suất xăng", "kPa", 0, N, N, false, false, 1),
        pi(0x0B, "Áp suất cổ hút", "kPa", 0, N, N, false, false, 1),
        pi(0x0C, "Vòng tua", "v/p", 0, N, N, false, false, 2),
        pi(0x0D, "Tốc độ", "km/h", 0, N, N, false, false, 1),
        pi(0x0E, "Góc đánh lửa", "°", 1, N, N, false, false, 1),
        pi(0x0F, "Khí nạp", "°C", 0, 50, 65, false, false, 1),
        pi(0x10, "Lưu lượng gió MAF", "g/s", 2, N, N, false, false, 2),
        pi(0x11, "Bướm ga", "%", 0, N, N, false, false, 1),
        pi(0x14, "Cảm biến oxy 1", "V", 2, N, N, false, false, 1),
        pi(0x15, "Cảm biến oxy 2", "V", 2, N, N, false, false, 1),
        pi(0x16, "Cảm biến oxy 3", "V", 2, N, N, false, false, 1),
        pi(0x17, "Cảm biến oxy 4", "V", 2, N, N, false, false, 1),
        pi(0x18, "Cảm biến oxy 5", "V", 2, N, N, false, false, 1),
        pi(0x19, "Cảm biến oxy 6", "V", 2, N, N, false, false, 1),
        pi(0x1A, "Cảm biến oxy 7", "V", 2, N, N, false, false, 1),
        pi(0x1B, "Cảm biến oxy 8", "V", 2, N, N, false, false, 1),
        pi(0x1F, "Thời gian máy chạy", "s", 0, N, N, false, false, 2),
        pi(0x21, "Km khi đèn lỗi sáng", "km", 0, N, 1, false, false, 2),
        pi(0x2F, "Mức xăng", "%", 0, 25, 15, true, false, 1),
        pi(0x31, "Km từ lúc xoá lỗi", "km", 0, N, N, false, false, 2),
        pi(0x33, "Áp suất khí quyển", "kPa", 0, N, N, false, false, 1),
        pi(0x3C, "Nhiệt độ bộ xúc tác", "°C", 0, 800, 900, false, false, 2),
        pi(0x42, "Điện áp hệ thống", "V", 1, 12.2, 11.8, true, false, 2),
        pi(0x43, "Tải tuyệt đối", "%", 0, N, N, false, false, 2),
        pi(0x44, "Lambda đặt", "λ", 2, N, N, false, false, 2),
        pi(0x46, "Nhiệt độ ngoài trời", "°C", 0, N, N, false, false, 1),
        pi(0x49, "Chân ga", "%", 0, N, N, false, false, 1),
        pi(0x4A, "Chân ga (cảm biến 2)", "%", 0, N, N, false, false, 1),
        pi(0x5C, "Nhiệt độ dầu", "°C", 0, 115, 125, false, false, 1),
        pi(0x5E, "Tiêu hao nhiên liệu", "L/h", 1, N, N, false, false, 2),
        pi(0xA6, "Odometer", "km", 0, N, N, false, false, 4),
    };

    /**
     * DANH SÁCH TRẮNG CỨNG lệnh gửi xuống cục OBD (AN TOÀN: app chỉ ĐỌC xe).
     * Cho phép: lệnh AT* (cấu hình ELM327), 10 01 (default session), 3E 00 / 3E 80 (TesterPresent),
     * 19 xx (ReadDTCInformation mọi sub), 22, 21, 01, 09, 03.
     * TỪ CHỐI mọi thứ khác – kể cả 04 (đường riêng ở ObdLink), 10≠01, 3E≠00/80,
     * 11/14/27/28/2E/2F/30/31/34/35/36/37/3B/85.
     * Khoảng trắng bị bỏ khi kiểm; không phân biệt hoa/thường.
     */
    public static boolean isAllowedCommand(String cmd) {
        if (cmd == null) return false;
        String c = cmd.replace(" ", "").toUpperCase(Locale.ROOT);
        if (c.length() < 2 || c.length() > 24) return false;
        for (int i = 0; i < c.length(); i++) {
            char ch = c.charAt(i);
            if (ch < 0x20 || ch > 0x7E) return false;       // không ký tự điều khiển (chặn chèn \r thêm lệnh)
        }
        if (c.startsWith("AT")) return true;
        for (int i = 0; i < c.length(); i++) {
            if (Character.digit(c.charAt(i), 16) < 0) return false;
        }
        String mode = c.substring(0, 2);
        if (mode.equals("10")) return c.equals("1001");
        if (mode.equals("3E")) return c.equals("3E00") || c.equals("3E80");
        if (mode.equals("19")) return c.length() >= 4 && (c.length() % 2 == 0);
        // 21 = KWP ReadDataByLocalIdentifier (chỉ đọc, 2.1.55 cho hộp số 7E1 2101/2102)
        return mode.equals("01") || mode.equals("03") || mode.equals("09") || mode.equals("22") || mode.equals("21");
    }

    /** Chuẩn hoá phản hồi ISO-TP nhiều khung: bỏ khoảng trắng/xuống dòng, bỏ tiền tố "0:" "1:"…, chữ HOA. Độ dài (vd 00F) giữ lại ở đầu. */
    public static String normalizeResp(String resp) {
        if (resp == null) return "";
        StringBuilder sb = new StringBuilder();
        for (String tok : resp.toUpperCase(Locale.ROOT).split("[\\s\\r\\n]+")) {
            if (tok.length() >= 2 && tok.charAt(1) == ':' && Character.digit(tok.charAt(0), 16) >= 0) tok = tok.substring(2);
            sb.append(tok);
        }
        return sb.toString();
    }

    /** Phản hồi Mode 22 dương tính cho DID (4 hex)? = chứa "62"+DID (7F… = âm). */
    public static boolean isPositive22(String resp, String did) {
        if (resp == null || did == null || did.length() != 4) return false;
        return normalizeResp(resp).contains("62" + did.toUpperCase(Locale.ROOT));
    }

    /**
     * Odo thật từ cụm đồng hồ (ATSH 7C6 + 22B002): sau "62B002" là payload, km = byte chỉ số 6..8 (big-endian).
     * Trả km hoặc -1 (phản hồi âm / NO DATA / ngắn / ngoài 1..2.000.000).
     */
    public static long parseClusterOdo(String resp) {
        double km = CarProfile.get().num("odo_km", resp);   // hồ sơ: cluster byte 6 len 3, 1..2.000.000
        return Double.isNaN(km) ? -1 : (long) km;
    }

    /**
     * Mức xăng thật (lít) từ cụm đồng hồ (ATSH 7C6 + 22B002): sau "62B002" là payload,
     * byte chỉ số 4 (bix 32, len 8) = raw / 2.0 L; 0xFF và >55 L (bình 50 L, kể cả 0xAA = 85 L) ⇒ NaN.
     * Loại khung hỏng chứa đệm AA ở vị trí odo (byte 6..8 = 0xAAAAAA) hoặc fuel==0 kèm byte odo toàn AA.
     */
    public static double parseClusterFuelL(String resp) {
        return CarProfile.get().num("fuel_l", resp);   // hồ sơ: byte 4 × 0.5, max 55, invalid 0xFF, đệm AA ở byte 6..8
    }

    /**
     * 2.1.95: Mức xăng thật (%) từ cụm đồng hồ (ATSH 7C6 + 22B002): quy đổi từ lít / 50 * 100 (bình 50 L).
     * Giữ chữ ký cũ; trả NaN nếu phản hồi âm / NO DATA / ngắn / sai hex / 0xFF / >100%.
     */
    public static double parseClusterFuel(String resp) {
        CarProfile cp = CarProfile.get();
        if (!cp.present("odo_km", resp)) return Double.NaN;   // giữ điều kiện cũ: payload dài tới hết byte odo cuối
        double liters = parseClusterFuelL(resp);
        if (Double.isNaN(liters)) return Double.NaN;
        double pct = liters / cp.car("tank_l", 50.0) * 100.0;
        return pct <= 100.0 ? pct : Double.NaN;
    }

    /** Payload (hex) sau "62"+did, hoặc null. */
    /** Nhiệt dầu máy Kia (7E0 22E001): d34 × 0.75 − 48 °C, d0 = byte ngay sau 62 E0 01. NaN nếu thiếu/ngoài khoảng. */
    public static double parseOilTempE001(String resp) {
        return CarProfile.get().num("oil_temp", resp);   // hồ sơ: engine_e001 (strip_nonhex) byte 34 × 0.75 − 48, −40..160
    }

    /** 2.3.13: 22E001 → {ắc quy V (d4×17.37/255), ắc quy sau bật khoá V (d5), SOC % (d6×100/255), khí nạp °C (d33×0.75−48)}; null nếu thiếu. */
    public static double[] parseE001(String resp) {
        CarProfile cp = CarProfile.get();
        if (!cp.present("intake_temp", resp)) return null;   // cần đủ tới byte 33 (34 byte) như cũ
        return new double[]{ cp.num("batt_v", resp), cp.num("batt_ign_v", resp), cp.num("batt_soc", resp), cp.num("intake_temp", resp) };
    }

    private static String payload62(String resp, String did) {
        String n = normalizeResp(resp);
        int i = n.indexOf("62" + did);
        return i < 0 ? null : n.substring(i + 6);
    }

    /** 2.1.39: lệnh đọc hộp điều hoà FATC (ATSH 7B3 → trả 7BB) – CHỈ ĐỌC, ghi thô để giải mã sau. */
    public static final String[] HVAC_CMDS = CarProfile.get().list("hvac_cmds");

    /** 2.1.41/2.1.99: ghi thô CHỈ ĐỌC các hộp riêng hãng để giải mã sau – {header, lệnh…}. Đọc xoay vòng, mỗi ~5 s một hộp; 7E0 xuất hiện 3 lần để dày hơn.
     *  2.3.23: nội dung nằm trong hồ sơ xe (assets/cars/*.json, mục raw_plan) – đọc một lần khi lớp được nạp. */
    public static final String[][] RAW_PLAN = CarProfile.get().plan("raw_plan");

    /** 2.1.99: các hộp trong RAW_PLAN chỉ đọc khi biết chắc xe đứng yên (0D = 0). Hồ sơ: raw_stopped_only. */
    public static final String[] RAW_STOPPED_ONLY = CarProfile.get().list("raw_stopped_only");

    public static boolean rawStoppedOnly(String hdr) {
        return CarProfile.get().stoppedOnlyHdr(hdr);
    }

    /** Payload 62xxxx đã chuẩn hoá (bỏ header/khung), tối đa 240 ký tự hex; null nếu không phải trả lời dương tính. */
    public static String hvacPayload(String resp, String cmd) {
        if (cmd != null && cmd.length() == 4 && cmd.startsWith("21")) {   // 2.1.55: KWP 21xx → trả 61xx
            String n = normalizeResp(resp);
            int i = n.indexOf("61" + cmd.substring(2));
            if (i < 0 || n.length() < i + 6) return null;
            String r = n.substring(i).replaceAll("[^0-9A-Fa-f]", "").toUpperCase();
            return r.length() > 240 ? r.substring(0, 240) : r;
        }
        if (cmd == null || cmd.length() != 6 || !cmd.startsWith("22")) return null;
        String did = cmd.substring(2);
        String pl = payload62(resp, did);
        if (pl == null || pl.length() < 2) return null;
        String r = ("62" + did + pl).replaceAll("[^0-9A-Fa-f]", "").toUpperCase();
        return r.length() > 240 ? r.substring(0, 240) : r;
    }

    private static int byteAt(String pl, int idx) {
        if (pl == null || pl.length() < idx * 2 + 2) return -1;
        try { return Integer.parseInt(pl.substring(idx * 2, idx * 2 + 2), 16); } catch (NumberFormatException e) { return -1; }
    }

    /**
     * Thân xe Kia Seltos: BC03 (b4 cửa/cốp, b5 dây an toàn) + BC06 (b4 phanh, b5 xi nhan). Byte tính từ 0 ngay sau DID.
     * BC03 thiếu/âm → valid=false. BC06 thiếu → vẫn valid (xi nhan/phanh = false).
     */
    public static BodyState parseBody(String bc03Resp, String bc06Resp) { return parseBody(bc03Resp, bc06Resp, null); }

    /** + BC05 (2.1.25): b4 &amp; 0xF0 == 0xF0 → hazardRaw (0x50 trái / 0xA0 phải = xi nhan, không tính). */
    public static BodyState parseBody(String bc03Resp, String bc06Resp, String bc05Resp) {
        CarProfile cp = CarProfile.get();
        Integer d = cp.raw("doors_raw", bc03Resp);
        Boolean belt = cp.bool("belt_driver", bc03Resp);
        if (d == null || belt == null) return BodyState.invalid();
        String p3 = payload62(bc03Resp, cp.did("body"));
        String p5 = payload62(bc05Resp, cp.did("body_bc05"));
        boolean hzRaw = Boolean.TRUE.equals(cp.bool("hazard", bc05Resp));
        // 2.1.34 (giải mã lượt #226, 16-body-signals-decoded.md): ghế phụ có người BC05 b5 0x80, dây phụ BC03 b5 0x04, capo BC03 b5 0x01
        boolean passOcc = Boolean.TRUE.equals(cp.bool("pass_occupied", bc05Resp));
        return new BodyState(true, T(cp.bool("door_fl", bc03Resp)), T(cp.bool("door_fr", bc03Resp)), T(cp.bool("door_rr", bc03Resp)), T(cp.bool("trunk", bc03Resp)),
                d, belt, T(cp.bool("turn_left", bc06Resp)), T(cp.bool("turn_right", bc06Resp)), T(cp.bool("brake", bc06Resp)), passOcc,
                T(cp.bool("belt_pass", bc03Resp)), false, p3,
                T(cp.bool("hood", bc03Resp)), hzRaw, hzRaw, p5, T(cp.bool("ignition", bc03Resp)));
    }

    private static boolean T(Boolean b) { return Boolean.TRUE.equals(b); }

    /** 2.3.19: khoá cửa 770 22BC04 b4 (sau DID): 0x0C = chốt cửa lái/phụ đang MỞ (idle 0x0D), khoá → 0x01. Thiếu/âm → null. */
    public static Boolean parseLocked(String bc04Resp) {
        return CarProfile.get().bool("locked", bc04Resp);
    }

    /** Cửa sổ trời mở: 7A0 22B008 b6 &amp; 0x20 (2.1.34). Thiếu/âm → null (không biết). */
    public static Boolean parseSunroof(String b008Resp) {
        return CarProfile.get().bool("sunroof", b008Resp);
    }

    /**
     * 2.3.18 (wizard 19/12, Kia Seltos): đèn từ 7A0 22B00D, byte[7] tính từ byte 0x62 (= byteAt 4 sau DID): 0x02 demi, 0x01 cos, 0x10 pha.
     * Dự phòng khi B00D thiếu: 770 22BC09 byte[10] (= byteAt 7): 0xC0 = đèn bật, &amp;0x03 == 0x03 = pha (không phân biệt demi/cos → coi là demi).
     * Trả {cos, pha, demi} (Boolean, không null) hoặc null nếu cả hai đều không đọc được.
     */
    public static Boolean[] parseLights(String b00dResp, String bc09Resp) {
        CarProfile cp = CarProfile.get();
        Boolean low = cp.bool("head_low", b00dResp);
        if (low != null) return new Boolean[]{low, cp.bool("head_high", b00dResp), cp.bool("head_park", b00dResp)};
        Boolean on = cp.bool("lights_fb_on", bc09Resp);
        if (on == null) return null;
        return new Boolean[]{Boolean.FALSE, on && Boolean.TRUE.equals(cp.bool("lights_fb_high", bc09Resp)), on};
    }

    /** 7A0 22B00C byte[7]: hoạt động motor gương (0x40 đang gập, 0x80 đang mở, 0 nghỉ). -1 = không đọc được. */
    public static int parseMirrorMotion(String b00cResp) {
        return CarProfile.get().rawLegacy("mirror_motion", b00cResp);
    }

    /** 7A0 22B003 byte[9]: cảm biến sáng ngoài trời (ban ngày ~0x47–0x51; che kín tụt 0x0B–0x2B). -1 = không đọc được. */
    public static int parseLux(String b003Resp) {
        return CarProfile.get().rawLegacy("lux", b003Resp);
    }

    /** 7A0 22B007 byte[7] bit 0x04: gạt mưa trước đang chạy. null = không đọc được. */
    public static Boolean parseWiper(String b007Resp) {
        return CarProfile.get().bool("wiper_front", b007Resp);
    }

    /** 7A0 22B004 byte[10] bit 0x10: đang bấm phun nước rửa kính. null = không đọc được. */
    public static Boolean parseWasher(String b004Resp) {
        return CarProfile.get().bool("washer", b004Resp);
    }

    // ---------------- kế hoạch dò CHỈ ĐỌC (Mode 22 + nghe thụ động) ----------------

    /** {header, lệnh đọc…}. Chỉ lệnh 22xxxx. */
    public static final String[][] PROBE_PLAN = CarProfile.get().plan("probe_plan");
    /** "Dò cả chuyến" – hỏi CHỈ ĐỌC 5 lần/chuyến, thêm hộp số KWP, lốp, cụm đồng hồ, airbag/SRS, cửa tài. Hồ sơ: journey_plan. */
    public static final String[][] JOURNEY_PLAN = CarProfile.get().plan("journey_plan");
    public static final String[] LISTEN_PRE = {"ATH1", "ATCAF0"};
    public static final String LISTEN_CMD = "ATMA";                 // chỉ NGHE bus
    public static final String[] LISTEN_POST = {"ATH0", "ATCAF1", "ATSH 7DF", "ATAR"};
    public static final int LISTEN_MS = 2000, LISTEN_MAX_CHARS = 64 * 1024;

    /** Toàn bộ lệnh text mà lượt dò có thể gửi (để test: chỉ AT* và 22*). */
    public static List<String> probeCommands() {
        List<String> l = new ArrayList<String>();
        for (String[] g : PROBE_PLAN) {
            l.add("ATSH " + g[0]);
            for (int i = 1; i < g.length; i++) l.add(g[i]);
        }
        for (String c : LISTEN_PRE) l.add(c);
        l.add(LISTEN_CMD);
        for (String c : LISTEN_POST) l.add(c);
        return l;
    }

    /** Kết quả nghe ATMA: số khung theo CAN ID, tối đa 3 khung mẫu/ID, các dòng lạ (vd BUFFER FULL) giữ nguyên văn. */
    public static final class Listen {
        public final java.util.LinkedHashMap<String, Integer> counts = new java.util.LinkedHashMap<String, Integer>();
        public final java.util.LinkedHashMap<String, List<String>> samples = new java.util.LinkedHashMap<String, List<String>>();
        public final List<String> notes = new ArrayList<String>();
        /** Các khung KHÁC NHAU (nguyên dòng) theo ID, tối đa 40/ID – để thấy giá trị đổi. */
        public final java.util.LinkedHashMap<String, List<String>> distinct = new java.util.LinkedHashMap<String, List<String>>();
        public int frames() { int n = 0; for (int c : counts.values()) n += c; return n; }
    }

    private static boolean isHexTok(String t) {
        if (t.length() == 0) return false;
        for (int i = 0; i < t.length(); i++) if (Character.digit(t.charAt(i), 16) < 0) return false;
        return true;
    }

    /** Phân tích đầu ra ATMA (ATH1): mỗi dòng "ID [DLC] byte byte …". ID 3 ký tự (11-bit) hoặc 8 (29-bit). */
    public static Listen parseListen(String raw) {
        Listen r = new Listen();
        if (raw == null) return r;
        for (String line : raw.split("[\\r\\n]+")) {
            String ln = line.trim();
            if (ln.length() == 0 || ln.equals(">")) continue;
            String[] tk = ln.split("\\s+");
            boolean frame = (tk[0].length() == 3 || tk[0].length() == 8) && isHexTok(tk[0]) && tk.length >= 2;
            for (int i = 1; frame && i < tk.length; i++) if (!isHexTok(tk[i])) frame = false;
            if (frame) {
                String id = tk[0].toUpperCase(Locale.ROOT);
                Integer n = r.counts.get(id);
                r.counts.put(id, n == null ? 1 : n + 1);
                List<String> sm = r.samples.get(id);
                if (sm == null) { sm = new ArrayList<String>(); r.samples.put(id, sm); }
                if (sm.size() < 3) sm.add(ln);
                List<String> ds = r.distinct.get(id);
                if (ds == null) { ds = new ArrayList<String>(); r.distinct.put(id, ds); }
                if (ds.size() < 40 && !ds.contains(ln)) ds.add(ln);
            } else if (!ln.equalsIgnoreCase(LISTEN_CMD) && !ln.equalsIgnoreCase("OK") && r.notes.size() < 5 && !r.notes.contains(ln)) {
                r.notes.add(ln);
            }
        }
        return r;
    }

    /** PidInfo theo pid hoặc null. */
    public static PidInfo info(int pid) {
        for (PidInfo p : TABLE) if (p.pid == pid) return p;
        return null;
    }

    /** Giải mã giá trị PID từ phản hồi thô ("41 0C 1A F8"). NaN nếu lỗi / PID ngoài bảng. */
    public static double decode(int pid, String raw) {
        PidInfo p = info(pid);
        if (p == null) return Double.NaN;
        String s = clean(raw);
        if (s == null) return Double.NaN;
        int i = s.indexOf(String.format(Locale.ROOT, "41%02X", pid));
        if (i < 0) return Double.NaN;
        int at = i + 4;
        int[] b = new int[4];
        for (int k = 0; k < p.bytes; k++) {
            b[k] = hex(s, at + 2 * k, 2);
            if (b[k] < 0) return Double.NaN;
        }
        int ab = 256 * b[0] + b[1];
        switch (pid) {
            case 0x04: case 0x11: case 0x2F: case 0x49: case 0x4A: return b[0] * 100.0 / 255.0;
            case 0x05: case 0x0F: case 0x46: case 0x5C: return b[0] - 40;
            case 0x06: case 0x07: return (b[0] - 128) * 100.0 / 128.0;
            case 0x0A: return 3.0 * b[0];
            case 0x0B: case 0x33: return b[0];
            case 0x0C: return ab / 4.0;
            case 0x0D: return b[0];
            case 0x0E: return b[0] / 2.0 - 64;
            case 0x10: return ab / 100.0;
            case 0x1F: case 0x21: case 0x31: return ab;
            case 0x3C: return ab / 10.0 - 40;
            case 0x42: return ab / 1000.0;
            case 0x43: return ab * 100.0 / 255.0;
            case 0x44: return 2.0 * ab / 65536.0;
            case 0x5E: return ab / 20.0;
            case 0xA6: return (((long) b[0] << 24) | (b[1] << 16) | (b[2] << 8) | b[3]) / 10.0;
            default:
                if (pid >= 0x14 && pid <= 0x1B) return b[0] / 200.0;
                return Double.NaN;
        }
    }

    /** Bitmap hỗ trợ: raw = phản hồi của 01 <basePid> (0x00,0x20,…). Rỗng nếu lỗi. Có cả bit "PID tiếp theo" (base+0x20). */
    public static Set<Integer> parseSupported(int basePid, String raw) {
        // Xe có nhiều hộp (động cơ + hộp số…) cùng trả lời 0100, mỗi hộp một dòng. Trước 2.1.18 chỉ đọc dòng đầu →
        // 13/12 hộp số trả lời trước, mất 0B/0F (không ước lượng được xăng). Giờ gộp mọi dòng hợp lệ.
        Set<Integer> out = new TreeSet<Integer>();
        if (raw == null) return out;
        String tag = String.format(Locale.ROOT, "41%02X", basePid);
        for (String line : raw.split("[\\r\\n>]+")) {
            String c = clean(line);
            if (c == null) continue;
            int at = c.indexOf(tag);
            if (at >= 0) out.addAll(parseOne(basePid, c, at));
        }
        if (!out.isEmpty()) return out;
        String s = clean(raw);   // phòng adapter không xuống dòng
        if (s == null) return out;
        int i = s.indexOf(tag);
        if (i < 0) return out;
        return parseOne(basePid, s, i);
    }

    /**
     * Đọc trả lời 01xx khi BẬT header (ATH1): mỗi dòng là một hộp điều khiển (ECU).
     * Trả về header → PID hỗ trợ, giữ thứ tự trả lời. CAN 11-bit "7E8 06 41 00 …" → "7E8";
     * CAN 29-bit "18DAF110 06 41 00 …" → "18DAF110"; giao thức khác giữ nguyên phần đầu dòng.
     */
    public static java.util.Map<String, Set<Integer>> parseEcus(int basePid, String raw) {
        java.util.Map<String, Set<Integer>> out = new java.util.LinkedHashMap<String, Set<Integer>>();
        if (raw == null) return out;
        String tag = String.format(Locale.ROOT, "41%02X", basePid);
        for (String line : raw.split("[\\r\\n>]+")) {
            String c = clean(line);
            if (c == null) continue;
            int at = c.indexOf(tag);
            if (at <= 0) continue;
            String pre = c.substring(0, at);
            String h = pre.length() == 5 ? pre.substring(0, 3) : pre.length() == 10 ? pre.substring(0, 8) : pre;
            Set<Integer> p = parseOne(basePid, c, at);
            if (p.isEmpty()) continue;
            Set<Integer> cur = out.get(h);
            if (cur == null) out.put(h, p); else cur.addAll(p);
        }
        return out;
    }

    /** Hộp động cơ: hộp có vòng tua (0C), nhiều PID nhất; không có thì hộp nhiều PID nhất; rỗng → null. */
    public static String pickEngine(java.util.Map<String, Set<Integer>> ecus) {
        String best = null; int bestScore = -1;
        for (java.util.Map.Entry<String, Set<Integer>> e : ecus.entrySet()) {
            int sc = (e.getValue().contains(0x0C) ? 1000 : 0) + e.getValue().size();
            if (sc > bestScore) { bestScore = sc; best = e.getKey(); }
        }
        return best;
    }

    /** Header để hỏi RIÊNG một hộp từ header trả lời: 7E8→7E0, 18DAF110→18DA10F1; không biết → null. */
    public static String requestHeader(String resp) {
        if (resp == null) return null;
        if (resp.length() == 3) {
            try { int v = Integer.parseInt(resp, 16); if (v >= 0x7E8 && v <= 0x7EF) return String.format(Locale.ROOT, "%03X", v - 8); }
            catch (NumberFormatException ignore) { }
            return null;
        }
        if (resp.length() == 8 && resp.startsWith("18DAF1")) return "18DA" + resp.substring(6) + "F1";
        return null;
    }

    private static Set<Integer> parseOne(int basePid, String s, int i) {
        Set<Integer> out = new TreeSet<Integer>();
        for (int k = 0; k < 4; k++) {
            int by = hex(s, i + 4 + 2 * k, 2);
            if (by < 0) return new TreeSet<Integer>();
            for (int bit = 0; bit < 8; bit++) {
                if ((by & (0x80 >> bit)) != 0) out.add(basePid + 8 * k + bit + 1);
            }
        }
        return out;
    }

    /** Tiện: bitmap của 0100. */
    public static Set<Integer> supported(String raw0100) { return parseSupported(0, raw0100); }
}

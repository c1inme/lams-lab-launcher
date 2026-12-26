package com.lamslab.launcher;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;

/**
 * "Thử tín hiệu xe" v2 – Pha 0 dò mã DID (Mode 22) trên BCM/smart key/cụm đồng hồ + 14 bước × 6 s, CHỈ ĐỌC.
 * Java thuần: định nghĩa bước, danh sách lệnh, kết quả. Trong mỗi bước đọc lặp các DID dương tính và ghi các phản hồi KHÁC NHAU.
 */
public final class SignalWizard {
    private SignalWizard() {}

    public static final int STEP_MS = 6000;
    public static final int MAX_FRAMES_PER_ID = 40;
    public static final long MAX_EVENT_BYTES = 1024 * 1024;

    /** {id, nhãn ngắn, hướng dẫn} */
    public static final String[][] STEPS = {
            {"idle", "Ngồi yên", "Ngồi yên, không chạm gì"},
            {"steer_lr", "Đánh lái hết trái → hết phải", "Đánh lái hết trái rồi hết phải, chậm rãi"},
            {"turn_l", "Bật xi nhan trái", "Bật xi nhan TRÁI và để nhấp nháy"},
            {"turn_r", "Bật xi nhan phải", "Bật xi nhan PHẢI và để nhấp nháy"},
            {"door_fl", "Cửa lái", "Mở rồi đóng cửa LÁI"},
            {"door_fr", "Cửa phụ", "Mở rồi đóng cửa PHỤ"},
            {"door_rl", "Cửa sau trái", "Mở rồi đóng cửa SAU TRÁI"},
            {"door_rr", "Cửa sau phải", "Mở rồi đóng cửa SAU PHẢI"},
            {"trunk", "Cốp", "Mở cốp (rồi đóng lại)"},
            {"lights", "Đèn pha", "Bật rồi tắt đèn pha"},
            {"belt", "Dây an toàn", "Cài rồi tháo dây an toàn ghế LÁI"},
            {"lock", "Khoá cửa", "Bấm KHOÁ rồi MỞ khoá bằng công tắc trong xe"},
            {"brake", "Đạp phanh", "Đạp phanh rồi nhả phanh"},
            {"idle_end", "Ngồi yên", "Ngồi yên, không chạm gì"},
    };

    // ---- Chế độ NHANH (v4, 2.1.23): không pha dò, đọc xoay vòng 6 DID ứng viên, mỗi bước chạy tới khi bấm "Xong" (trần 120 s) ----
    public static final int STEP_MAX_MS_FAST = 120000, FAST_TIMEOUT_MS = 500, MAX_READS_FAST = 300, SPEED_CHECK_MS = 5000, DEMO_DONE_MS = 1500;

    /** Tín hiệu đã xác nhận trong hồ sơ xe – mặc định không dò lại; người dùng tick nếu muốn dò lại. */
    public static final java.util.Set<String> KNOWN = new java.util.HashSet<String>(java.util.Arrays.asList(
            "turn_l", "turn_r", "hazard", "door_fl", "door_fr", "door_rr", "trunk", "belt", "lock", "brake",
            "sunroof", "pass_seat", "pass_belt", "hood",
            // Đã chốt trong hồ sơ xe (assets/cars/kia-seltos-2021.json) → không tick sẵn nữa
            "door_rl", "door_lock", "lights", "lights_park", "lights_low", "lights_high", "lights_flash", "fuel", "steer", "steer_lr",
            "handbrake", "gear_r", "gear_n", "gear_d", "wiper", "washer", "mirror_fold", "lux_cover", "lux_free"));

    /** 2.3.43: trạng thái lấy từ "signal_status" của hồ sơ xe; bước hồ sơ không khai → theo KNOWN dự phòng. */
    public static boolean isKnown(String step) {
        String st = "";
        try { st = CarProfile.get().stepStatus(step); } catch (Throwable ignored) { }
        if ("ok".equals(st)) return true;
        if ("todo".equals(st)) return false;
        return KNOWN.contains(step);
    }

    /** Bước người dùng chọn cho lượt dò nhanh; null = tất cả. */
    public static volatile String[][] fastSel;

    public static String[][] fastSteps() { String[][] s = fastSel; return s != null ? s : STEPS_FAST; }

    /** Các bước có thể chọn (bỏ bước nền idle/idle_end và lux_free – đi kèm lux_cover). */
    public static java.util.List<String[]> choosable() {
        java.util.List<String[]> r = new java.util.ArrayList<String[]>();
        for (String[] st : STEPS_FAST) if (!st[0].equals("idle") && !st[0].equals("idle_end") && !st[0].equals("lux_free")) r.add(st);
        return r;
    }

    /** Lọc STEPS_FAST theo khoá đã chọn; luôn giữ idle đầu + idle_end cuối; lux_free đi theo lux_cover. */
    public static String[][] pick(java.util.Set<String> keys) {
        java.util.List<String[]> r = new java.util.ArrayList<String[]>();
        for (String[] st : STEPS_FAST) {
            String k = st[0];
            if (k.equals("idle") || k.equals("idle_end") || keys.contains(k) || (k.equals("lux_free") && keys.contains("lux_cover"))) r.add(st);
        }
        return r.toArray(new String[0][]);
    }

    public static final String[][] STEPS_FAST = {
            {"idle", "Ngồi yên", "Ngồi yên 5 giây rồi bấm Xong"},
            {"turn_l", "Bật xi nhan trái", "Bật xi nhan TRÁI, chờ 5 giây, tắt – rồi bấm Xong"},
            {"turn_r", "Bật xi nhan phải", "Bật xi nhan PHẢI, chờ 5 giây, tắt – rồi bấm Xong"},
            {"hazard", "Đèn khẩn cấp", "Bật đèn khẩn cấp, chờ 5 giây, tắt – rồi bấm Xong"},
            {"door_fl", "Cửa lái", "Mở cửa LÁI, giữ mở 3 giây, đóng lại – rồi bấm Xong"},
            {"door_fr", "Cửa phụ", "Mở cửa PHỤ, giữ mở 3 giây, đóng lại – rồi bấm Xong"},
            {"door_rl", "Cửa sau trái", "Mở cửa SAU TRÁI từ BÊN NGOÀI (khoá trẻ em vẫn bật được), giữ mở 3 giây, đóng lại – rồi bấm Xong"},
            {"door_rr", "Cửa sau phải", "Mở cửa SAU PHẢI từ BÊN NGOÀI (khoá trẻ em vẫn bật được), giữ mở 3 giây, đóng lại – rồi bấm Xong"},
            {"trunk", "Cốp", "Mở cốp, giữ mở 3 giây, đóng lại – rồi bấm Xong"},
            // 2.1.88: tách bước đèn thành 4 nấc để giải mã từng bit (demi / cos / pha / nháy pha)
            {"lights_park", "Đèn demi (đèn định vị)", "Xoay núm sang nấc đèn định vị, giữ 5 giây, tắt – rồi bấm Xong"},
            {"lights_low", "Đèn cos (chiếu gần)", "Bật nấc đèn cos, giữ 5 giây, tắt – rồi bấm Xong"},
            {"lights_high", "Đèn pha (chiếu xa)", "Bật cos rồi gạt cần lên PHA, giữ 5 giây, về cos, tắt – rồi bấm Xong"},
            {"lights_flash", "Nháy pha", "Kéo cần nháy pha 3 lần cách nhau 1 giây – rồi bấm Xong"},
            {"belt", "Dây an toàn", "Cài dây an toàn ghế lái, giữ 3 giây, tháo – rồi bấm Xong"},
            {"lock", "Khoá cửa", "Bấm KHOÁ, chờ 3 giây, bấm MỞ khoá – rồi bấm Xong"},
            {"brake", "Đạp phanh", "Đạp phanh, giữ 3 giây, nhả – rồi bấm Xong"},
            {"sunroof", "Cửa sổ trời", "Mở cửa sổ trời, chờ 3 giây, đóng lại – rồi bấm Xong"},
            {"pass_seat", "Người ghế phụ", "Một người lớn ngồi ghế PHỤ, CHƯA cài dây, ngồi yên 5 giây – rồi bấm Xong"},
            {"pass_belt", "Dây ghế phụ", "Người ghế phụ CÀI dây, chờ 5 giây, tháo ra – rồi bấm Xong"},
            {"hood", "Nắp capo", "Mở nắp capo, hạ xuống ĐÓNG HỜ (chưa sập chốt) chờ 3 giây, rồi đóng chặt – bấm Xong"},
            // Dò bit khoá cửa khi đã tắt máy, xuống xe (dùng cho cảnh báo "Xe chưa khoá")
            {"door_lock", "Khoá/mở cửa", "Xuống xe đóng cửa, bấm KHOÁ trên chìa, chờ 3 giây, bấm MỞ – rồi bấm Xong"},
            {"fuel", "Nắp bình xăng", "Mở nắp bình xăng (cửa nhỏ bên hông xe), giữ mở 5 giây, đóng lại – rồi bấm Xong"},
            {"steer", "Đánh lái", "Xe nổ máy, đứng yên: đánh lái HẾT TRÁI giữ 3 giây, HẾT PHẢI giữ 3 giây, về thẳng – rồi bấm Xong"},
            {"handbrake", "Phanh tay", "Để nguyên số P, đạp phanh chân: NHẢ phanh tay giữ 5 giây, KÉO phanh tay giữ 5 giây, nhả 5 giây, kéo lại – rồi bấm Xong"},
            // Dò cần số P-R-N-D (đạp phanh, xe đứng yên)
            // Kiểm lại số P theo glossary (0 = P)
            {"gear_p", "Số P", "Đạp phanh, xe đứng yên, cần số ở P, giữ 5 giây – rồi bấm Xong"},
            {"gear_r", "Số R", "Đạp phanh giữ chặt, xe đứng yên: gạt cần số sang R, giữ 5 giây – rồi bấm Xong"},
            {"gear_n", "Số N", "Vẫn đạp phanh: gạt sang N, giữ 5 giây – rồi bấm Xong"},
            {"gear_d", "Số D", "Vẫn đạp phanh: gạt sang D, giữ 5 giây, rồi về P – bấm Xong"},
            // 2.1.93: thêm 7 bước dò thân xe (gạt mưa, rửa kính, gương, sưởi kính sau, sương mù, kính lái)
            // Lốp + cảm biến đỗ theo OBDb (7A0 C00B / B009)
            {"tires", "Áp suất lốp", "Xe nổ máy đứng yên, chờ 10 giây để đọc áp suất 4 lốp (vừa chạy xong thì đọc được ngay) – rồi bấm Xong"},
            {"park_sens", "Cảm biến đỗ sau", "Đạp phanh giữ chặt, về số R; một người đứng cách đuôi xe ~50 cm rồi bước ra xa; về P – rồi bấm Xong"},
            {"wiper", "Gạt mưa", "Bật gạt mưa nấc chậm 5 giây, nấc nhanh 5 giây, tắt – rồi bấm Xong"},
            {"washer", "Phun nước rửa kính", "Kéo cần phun nước rửa kính 2 lần – rồi bấm Xong"},
            {"rear_wiper", "Gạt mưa kính sau", "Bật gạt kính sau 5 giây, tắt – rồi bấm Xong (xe không có thì bấm Xong luôn)"},
            {"mirror_fold", "Gập gương", "Bấm nút GẬP gương, chờ 3 giây, bấm MỞ gương – rồi bấm Xong"},
            {"rear_defog", "Sưởi kính sau", "Bật nút sưởi kính sau 5 giây, tắt – rồi bấm Xong"},
            {"fog", "Đèn sương mù", "Bật đèn cos rồi bật đèn sương mù 5 giây, tắt cả hai – rồi bấm Xong (xe không có thì bấm Xong luôn)"},
            {"window_fl", "Kính cửa lái", "Hạ kính cửa LÁI xuống một nửa, chờ 3 giây, nâng lên – rồi bấm Xong"},
            {"lux_cover", "Che cảm biến ánh sáng", "Lấy tay che chấm cảm biến đèn trên taplo (sát kính lái), giữ 5 giây – rồi bấm Xong"},
            {"lux_free", "Bỏ tay ra", "Bỏ tay ra khỏi chấm cảm biến, chờ 5 giây – rồi bấm Xong"},
            {"idle_end", "Ngồi yên", "Đã đóng hết cửa, cốp, tắt đèn – ngồi yên 5 giây rồi bấm Xong"},
    };

    /** Chế độ nhanh: {header, DID…} (DID 4 hex, gửi "22"+DID). 2.3.24 (T04): lấy từ "wizard_fast" của hồ sơ xe. Đọc xoay vòng, đổi ATSH khi chuyển nhóm. */
    public static String[][] fast() {
        String[][] p = CarProfile.get().plan("wizard_fast");
        for (String[] g : p) for (int i = 1; i < g.length; i++) if (g[i].startsWith("22")) g[i] = g[i].substring(2);
        return p;
    }

    public static int fastDidCount() {
        int n = 0;
        for (String[] g : fast()) n += g.length - 1;
        return n;
    }

    /** Lệnh text chế độ nhanh có thể gửi (để test whitelist). */
    public static List<String> fastCommands() {
        List<String> l = new ArrayList<String>();
        l.add("ATSH 7DF");
        l.add("010D");
        for (String[] g : fast()) {
            l.add("ATSH " + g[0]);
            for (int i = 1; i < g.length; i++) l.add("22" + g[i]);
        }
        for (String c : ObdParse.LISTEN_POST) l.add(c);
        return l;
    }

    /** Mode 22 hỏi ở đầu và cuối mỗi bước: {header, lệnh…}. 2.3.24 (T04): "wizard_m22" của hồ sơ xe. */
    public static String[][] m22() { return CarProfile.get().plan("wizard_m22"); }

    /** Pha 0 dò mã: {header, DID (4 hex)…}. Gửi "22"+DID. 2.3.24 (T04): "wizard_scan" của hồ sơ xe (ứng viên theo kinh nghiệm cộng đồng Hyundai/Kia). */
    public static String[][] scan() { return CarProfile.get().wizardScan(); }
    public static final int SCAN_TIMEOUT_MS = 600, READ_TIMEOUT_MS = 600, SCAN_MAX_CMDS = 160, SCAN_DEAD_AFTER = 3;

    public static int scanTotal() {
        int n = 0;
        for (String[] g : scan()) n += g.length - 1;
        return n;
    }

    /** Tất cả lệnh text lượt thử có thể gửi (để test whitelist): AT*, 22*, và 010D (đọc tốc độ – dừng nếu xe lăn bánh). */
    public static List<String> commands() {
        List<String> l = new ArrayList<String>();
        l.add("010D");
        for (String[] g : m22()) {
            l.add("ATSH " + g[0]);
            for (int i = 1; i < g.length; i++) l.add(g[i]);
        }
        for (String[] g : scan()) {
            l.add("ATSH " + g[0]);
            for (int i = 1; i < g.length; i++) l.add("22" + g[i]);
        }
        for (String c : ObdParse.LISTEN_POST) l.add(c);
        return l;
    }

    /**
     * 2.3.23: sinh MỘT mục "signals" cho hồ sơ xe (assets/cars/*.json) từ kết quả dò – người dùng dán vào hồ sơ, KHÔNG tự động ghi.
     * Ví dụ: profileEntry("door_fl", "770", "22BC03", 4, 0x20) →
     * "door_fl": {"req": "<đặt tên yêu cầu>", "byte": 4, "mask": "0x20", "type": "bool"}  (kèm gợi ý hdr/cmd để khai trong "requests").
     * id chỉ giữ [a-z0-9_]; hdr/cmd chỉ để ghi chú (hồ sơ vẫn phải khai request riêng và qua kiểm hợp lệ khi nạp).
     */
    public static String profileEntry(String id, String hdr, String cmd, int byteIdx, int mask) {
        String sid = id == null ? "sig" : id.toLowerCase(java.util.Locale.ROOT).replaceAll("[^a-z0-9_]", "_");
        String reqId = (hdr == null ? "" : hdr.toLowerCase(java.util.Locale.ROOT)) + "_" + (cmd == null ? "" : cmd.toLowerCase(java.util.Locale.ROOT));
        StringBuilder b = new StringBuilder();
        b.append("\"").append(sid).append("\": {\"req\": \"").append(reqId.replaceAll("[^a-z0-9_]", "_")).append("\", \"byte\": ").append(byteIdx);
        if (mask > 0) b.append(", \"mask\": \"0x").append(String.format("%02X", mask)).append("\", \"type\": \"bool\"");
        else b.append(", \"type\": \"raw\"");
        b.append("}");
        return b.toString();
    }

    /** 2.3.24: chuẩn hoá phản hồi (bỏ tiêu đề độ dài, "n:" của đa khung) → chuỗi hex liền; không phải hex → "". */
    static String flatHex(String resp) {
        if (resp == null) return "";
        StringBuilder b = new StringBuilder();
        String[] tk = resp.trim().split("\\s+");
        for (int i = 0; i < tk.length; i++) {
            String t = tk[i];
            int c = t.indexOf(':');
            if (c >= 0) t = t.substring(c + 1);
            else if (tk.length > 1 && i == 0 && t.length() == 3) continue;
            b.append(t);
        }
        String h = b.toString().toUpperCase(java.util.Locale.ROOT);
        return h.matches("[0-9A-F]*") && h.length() % 2 == 0 ? h : "";
    }

    /**
     * 2.3.24: ứng viên tín hiệu từ kết quả dò – mỗi (bước, hdr:did) có phản hồi đổi giữa chừng → byte đầu tiên khác (sau DID) + mask XOR.
     * Mỗi phần tử {nhãn hiển thị, mục hồ sơ}. Tối đa max dòng.
     */
    public static List<String[]> candidates(List<Step> steps, int max) {
        List<String[]> out = new ArrayList<String[]>();
        if (steps == null) return out;
        for (Step st : steps) {
            if (st == null || st.skipped) continue;
            for (java.util.Map.Entry<String, List<String[]>> e : st.reads.entrySet()) {
                if (out.size() >= max) return out;
                List<String[]> rs = e.getValue();
                String key = e.getKey();
                int c = key.indexOf(':');
                if (rs == null || rs.size() < 2 || c < 0) continue;
                String hdr = key.substring(0, c), did = key.substring(c + 1);
                String a = flatHex(rs.get(0)[1]), z = flatHex(rs.get(rs.size() - 1)[1]);
                int at = a.indexOf("62" + did.toUpperCase(java.util.Locale.ROOT));
                if (at < 0 || z.length() != a.length()) continue;
                int from = at + 2 + did.length();
                for (int p = from; p + 1 < a.length(); p += 2) {
                    int x = Integer.parseInt(a.substring(p, p + 2), 16) ^ Integer.parseInt(z.substring(p, p + 2), 16);
                    if (x == 0) continue;
                    int bi = (p - from) / 2;
                    String cmd = "22" + did;
                    out.add(new String[]{st.id + " · " + hdr + " " + cmd + " byte " + bi + " mask 0x" + String.format("%02X", x), profileEntry(st.id, hdr, cmd, bi, x)});
                    break;
                }
            }
        }
        return out;
    }

    public static final int MAX_READS = 40;

    /** 1 lệnh quét Pha 0. */
    public static final class ScanRow {
        public final String hdr, did, resp;
        public final boolean pos;
        public ScanRow(String hdr, String did, String resp, boolean pos) { this.hdr = hdr; this.did = did; this.resp = resp; this.pos = pos; }
    }

    /** Kết quả 1 bước. */
    public static final class Step {
        public final String id;
        public long t0, t1;
        /** {phase "start"|"end", hdr, cmd, resp} */
        public final List<String[]> m22 = new ArrayList<String[]>();
        public ObdParse.Listen listen = new ObdParse.Listen();
        /** key "hdr:did" → danh sách {ms tương đối so với t0, phản hồi}; tối đa MAX_READS bản khác nhau. */
        public final LinkedHashMap<String, List<String[]>> reads = new LinkedHashMap<String, List<String[]>>();
        public boolean skipped, timeout;
        public Step(String id) { this.id = id; }
    }
}

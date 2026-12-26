package com.lamslab.launcher;

import java.nio.charset.Charset;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * 2.1.91: Kế hoạch & giải mã chế độ "Quét mã sâu" (DID scan, CHỈ ĐỌC).
 * Java thuần (không phụ thuộc android.*) để test trực tiếp trên Mac bằng javac/java.
 * Mọi lệnh sinh ra chỉ thuộc AT*, Mode 22 (UDS ReadDataByIdentifier) và Mode 21 (KWP ReadDataByLocalIdentifier).
 */
public final class DidScan {
    private DidScan() { }

    /** Lệnh dò sự có mặt của hộp ở Pha 1 (hỏi VIN trước, không trả lời mới hỏi mã phụ tùng). */
    public static final String[] PROBE_CMDS = {"22F190", "22F187"};
    /** Cấu hình ELM327 trước khi quét (timeout ≈ 100 ms + adaptive timing). */
    public static final String[] PRE_CMDS = {"ATST 19", "ATAT1"};
    /** Khôi phục timeout ELM327 sau khi quét. */
    public static final String RESTORE_ST = "ATST FF";

    /** Chu kỳ kiểm lại tốc độ (010D) và nghỉ ngắn trong vòng quét. */
    public static final int SPEED_CHECK_EVERY = 50;
    public static final int PAUSE_EVERY = 200;
    public static final long PAUSE_MS = 300L;

    /**
     * A6: danh sách trắng cố định 4 hộp KHÔNG liên quan an toàn lái xe được phép quét chậm khi xe chạy:
     * 7A0 (BCM), 770 (IBU/chìa khoá), 7B3 (điều hoà), 7C6 (cụm đồng hồ).
     * Tuyệt đối KHÔNG gồm 7D0–7D7 (ABS/ESC/MDPS/SRS), 7E0–7E7 (động cơ/hộp số), 7B0–7B2/7B4–7B7, 7F*.
     */
    /**
     * 2.3.24 (T04): danh sách lấy từ hồ sơ xe ("safe_while_driving"). RÀO AN TOÀN Ở CODE: loại mọi header 7D* / 7E* / 7F* và 7B* (trừ 7B3)
     * dù hồ sơ có khai (CarProfile.parse cũng từ chối cả hồ sơ).
     */
    public static String[] safeWhileDriving() {
        String[] a = CarProfile.get().list("safe_while_driving");
        List<String> out = new ArrayList<String>(a.length);
        for (String h : a) if (!CarProfile.unsafeWhileDriving(h.toUpperCase(Locale.ROOT))) out.add(h.toUpperCase(Locale.ROOT));
        return out.toArray(new String[0]);
    }

    /** Khoảng DID quét sâu theo hồ sơ xe ("didscan_ranges"). */
    private static int[][] didRanges() { return CarProfile.get().ranges("didscan_ranges"); }

    /** "7A0, 770, 7B3, 7C6" (cho chữ giao diện). */
    public static String driveHeadersText() {
        StringBuilder b = new StringBuilder();
        for (String h : safeWhileDriving()) { if (b.length() > 0) b.append(", "); b.append(h); }
        return b.toString();
    }
    /** A6: tối đa 4 lệnh 22xxxx mỗi vòng lặp chính khi xe chạy. */
    public static final int DRIVE_BATCH = 4;
    /** A6: khoảng nghỉ tối thiểu giữa 2 lượt batch (≥800 ms cho ≤4 lệnh ⇒ ≤ ~5 lệnh/giây). */
    public static final long DRIVE_MIN_INTERVAL_MS = 800L;
    /** A6: nhãn mode gửi kèm trong sự kiện did_scan khi quét chậm lúc chạy. */
    public static final String MODE_DRIVE = "drive";
    /** 2.1.96 (A1): ngưỡng phát chunk từng đoạn khi quét chậm: ≥50 DID hoặc ≥120 s (có ≥1 lệnh mới). */
    public static final int DRIVE_CHUNK_DIDS = 50;
    public static final long DRIVE_CHUNK_MS = 120000L;
    /** 2.1.96 (A2): khoảng gom tối thiểu giữa hai lần flushSoon() trên ObdRecorder (10 s). */
    public static final long FLUSH_SOON_MS = 10000L;

    /** Giới hạn dung lượng 1 sự kiện did_scan gửi server và số bản ghi dương tính giữ lại khi vượt. */
    public static final int MAX_BYTES = 120000;
    public static final int MAX_POS = 400;

    private static final String[] HEADER_GROUPS = {"7E", "7A", "7B", "7C", "7D", "77", "7F"};
    private static final Charset UTF8 = Charset.forName("UTF-8");

    /** Pha 1: 56 header ứng viên (7E0..7E7, 7A0..7A7, 7B0..7B7, 7C0..7C7, 7D0..7D7, 770..777, 7F0..7F7; không có 7DF). */
    public static List<String> candidateHeaders() {
        List<String> out = new ArrayList<String>(HEADER_GROUPS.length * 8);
        for (String g : HEADER_GROUPS) {
            for (int i = 0; i <= 7; i++) {
                String h = g + i;
                if (!"7DF".equals(h)) out.add(h);
            }
        }
        return out;
    }

    /**
     * Pha 2: danh sách lệnh đọc DID cho 1 hộp theo thứ tự ưu tiên:
     * 0100–01FF, B000–B0FF, C000–C0FF, BC00–BC1F, F100–F1FF;
     * riêng 7E0/7E1 thêm KWP 2100–21FF.
     */
    public static List<String> didsFor(String hdr) {
        String h = hdr == null ? "" : hdr.trim().toUpperCase(Locale.ROOT);
        boolean kwp = false;
        for (String k : CarProfile.get().list("didscan_kwp_hdrs")) if (k.equals(h)) kwp = true;
        List<String> out = new ArrayList<String>(kwp ? 1312 : 1056);
        for (int[] r : didRanges()) {
            for (int d = r[0]; d <= r[1]; d++) {
                out.add(String.format(Locale.ROOT, "22%04X", d));
            }
        }
        if (kwp) {
            for (int d = 0x00; d <= 0xFF; d++) {
                out.add(String.format(Locale.ROOT, "21%02X", d));
            }
        }
        return out;
    }

    /** Toàn bộ lệnh trong kế hoạch quét (để test khẳng định chỉ 22/21/AT và đều qua ObdParse.isAllowedCommand). */
    public static List<String> allPlanCommands() {
        List<String> out = new ArrayList<String>();
        for (String c : PRE_CMDS) out.add(c);
        for (String h : candidateHeaders()) {
            out.add("ATSH " + h);
            for (String p : PROBE_CMDS) out.add(p);
            out.addAll(didsFor(h));
        }
        out.add(RESTORE_ST);
        for (String c : ObdParse.LISTEN_POST) out.add(c);
        return out;
    }

    /** A6: chỉ số hộp trong danh sách trắng SAFE_WHILE_DRIVING, hoặc -1 nếu không nằm trong danh sách. */
    public static int driveEcuIndex(String hdr) {
        if (hdr == null) return -1;
        String h = hdr.trim().toUpperCase(Locale.ROOT);
        for (int i = 0; i < safeWhileDriving().length; i++) {
            if (safeWhileDriving()[i].equals(h)) return i;
        }
        return -1;
    }

    /** A6: hộp có nằm trong danh sách trắng cố định được phép quét chậm khi xe chạy hay không. */
    public static boolean isSafeWhileDriving(String hdr) {
        return driveEcuIndex(hdr) >= 0;
    }

    /** A6: 4 hộp cố định cho chế độ quét chậm khi xe chạy (không làm pha 1). */
    public static List<String> driveHeaders() {
        List<String> out = new ArrayList<String>(safeWhileDriving().length);
        for (String h : safeWhileDriving()) out.add(h);
        return out;
    }

    /** A6: danh sách lệnh 22xxxx cho 1 hộp trong SAFE_WHILE_DRIVING; trả rỗng nếu hộp không an toàn. */
    public static List<String> driveDidsFor(String hdr) {
        if (!isSafeWhileDriving(hdr)) return new ArrayList<String>(0);
        List<String> out = new ArrayList<String>(1056);
        for (int[] r : didRanges()) {
            for (int d = r[0]; d <= r[1]; d++) {
                out.add(String.format(Locale.ROOT, "22%04X", d));
            }
        }
        return out;
    }

    /** A6: kiểm tra lệnh DID hợp lệ cho chế độ chạy – CHỈ lệnh 22xxxx (6 ký tự hex bắt đầu bằng 22). */
    public static boolean isDriveCommand(String cmd) {
        if (cmd == null) return false;
        String c = cmd.trim().toUpperCase(Locale.ROOT);
        return c.length() == 6 && c.startsWith("22") && isHexRange(c, 2, 6);
    }

    /** A6: toàn bộ lệnh kế hoạch quét chậm khi chạy (ATST/ATSH 4 hộp trắng + 22xxxx + khôi phục). */
    public static List<String> drivePlanCommands() {
        List<String> out = new ArrayList<String>();
        out.add(PRE_CMDS[0]);
        for (String h : safeWhileDriving()) {
            out.add("ATSH " + h);
            out.addAll(driveDidsFor(h));
        }
        out.add(RESTORE_ST);
        return out;
    }

    /** A6: con trỏ tiến độ quét chậm (hộp trong SAFE_WHILE_DRIVING + chỉ số DID + tổng mã dương tính đã tìm). */
    public static final class Cursor {
        public final int ecuIdx;
        public final int didIdx;
        public final int found;

        public Cursor(int ecuIdx, int didIdx, int found) {
            this.ecuIdx = Math.max(0, Math.min(ecuIdx, safeWhileDriving().length));
            this.didIdx = this.ecuIdx >= safeWhileDriving().length ? 0 : Math.max(0, didIdx);
            this.found = Math.max(0, found);
        }

        public boolean done() { return ecuIdx >= safeWhileDriving().length; }

        public String hdr() {
            return done() ? null : safeWhileDriving()[ecuIdx];
        }

        public String serialize() {
            if (done()) return "DONE:" + found;
            return safeWhileDriving()[ecuIdx] + ":" + didIdx + ":" + found;
        }
    }

    /** A6: khôi phục con trỏ từ chuỗi prefs didscan_cursor ("7A0:128:5" hoặc "DONE:18"); lỗi/lệch → về đầu. */
    public static Cursor parseCursor(String raw) {
        if (raw == null) return new Cursor(0, 0, 0);
        String s = raw.trim().toUpperCase(Locale.ROOT);
        if (s.isEmpty()) return new Cursor(0, 0, 0);
        String[] parts = s.split(":");
        if ("DONE".equals(parts[0])) {
            int f = parts.length >= 2 ? parseNonNegInt(parts[1]) : 0;
            return new Cursor(safeWhileDriving().length, 0, f);
        }
        int ecu = driveEcuIndex(parts[0]);
        if (ecu < 0) return new Cursor(0, 0, 0);
        int did = parts.length >= 2 ? parseNonNegInt(parts[1]) : 0;
        int f = parts.length >= 3 ? parseNonNegInt(parts[2]) : 0;
        return nextCursor(new Cursor(ecu, 0, f), did, 0);
    }

    private static int parseNonNegInt(String s) {
        if (s == null || s.isEmpty()) return 0;
        try {
            int v = Integer.parseInt(s.trim());
            return Math.max(0, v);
        } catch (Throwable ignore) {
            return 0;
        }
    }

    /** A6: hàm thuần tiến con trỏ thêm step lệnh (tự sang hộp tiếp theo hoặc DONE khi hết 4 hộp). */
    public static Cursor nextCursor(Cursor cur, int step) {
        return nextCursor(cur, step, 0);
    }

    /** A6: hàm thuần tiến con trỏ thêm step lệnh và cộng addedFound mã dương tính. */
    public static Cursor nextCursor(Cursor cur, int step, int addedFound) {
        Cursor base = cur == null ? new Cursor(0, 0, 0) : cur;
        int f = base.found + Math.max(0, addedFound);
        if (base.done()) return new Cursor(safeWhileDriving().length, 0, f);
        int ecu = base.ecuIdx;
        int did = base.didIdx + Math.max(0, step);
        while (ecu < safeWhileDriving().length) {
            int total = driveDidsFor(safeWhileDriving()[ecu]).size();
            if (did < total) return new Cursor(ecu, did, f);
            did -= total;
            ecu++;
        }
        return new Cursor(safeWhileDriving().length, 0, f);
    }

    /**
     * A6: chỉ số DID bắt đầu khi chuyển sang quét sâu lúc đỗ để không quét lại phần hộp không an toàn đã quét.
     * Hộp ngoài SAFE_WHILE_DRIVING luôn bắt đầu từ 0.
     */
    public static int startDidFor(Cursor cur, String hdr) {
        if (cur == null) return 0;
        int k = driveEcuIndex(hdr);
        if (k < 0) return 0;
        if (cur.ecuIdx > k) return driveDidsFor(safeWhileDriving()[k]).size();
        if (cur.ecuIdx == k) return Math.min(cur.didIdx, driveDidsFor(safeWhileDriving()[k]).size());
        return 0;
    }

    /** A6: cập nhật con trỏ khi quét sâu lúc đỗ đi qua hộp đang nằm ở đầu con trỏ. */
    public static Cursor advanceParkedCursor(Cursor cur, String hdr, int nextDidIdx, int addedFound) {
        if (cur == null || cur.done() || hdr == null) return cur;
        if (hdr.trim().toUpperCase(Locale.ROOT).equals(cur.hdr()) && nextDidIdx > cur.didIdx) {
            return nextCursor(cur, nextDidIdx - cur.didIdx, addedFound);
        }
        return cur;
    }

    /**
     * Hộp "có mặt" = có bất kỳ phản hồi CAN nào (kể cả 7F 22 xx âm),
     * không phải NO DATA / timeout / rỗng / "?" / CAN ERROR / thông báo trạng thái ELM327.
     */
    public static boolean present(String resp) {
        if (resp == null || resp.isEmpty()) return false;
        String up = resp.toUpperCase(Locale.ROOT);
        for (String rawLine : up.split("[\\r\\n>]+")) {
            String line = rawLine.replace("SEARCHING...", "").trim();
            if (line.isEmpty()) continue;
            if (line.equals("OK") || line.equals("?") || line.equals("STOPPED")) continue;
            if (line.contains("NO DATA") || line.contains("ERROR") || line.contains("UNABLE")
                    || line.contains("BUFFER") || line.contains("TIMEOUT") || line.contains("RESET")
                    || line.contains("ALERT") || line.contains("BUSY") || line.contains("ELM327")) continue;
            StringBuilder hex = new StringBuilder();
            boolean valid = true;
            for (String tok : line.split("\\s+")) {
                if (tok.isEmpty()) continue;
                if (tok.length() >= 2 && tok.charAt(1) == ':' && isHexChar(tok.charAt(0))) {
                    tok = tok.substring(2);
                }
                if (tok.isEmpty()) continue;
                for (int i = 0; i < tok.length(); i++) {
                    if (!isHexChar(tok.charAt(i))) { valid = false; break; }
                }
                if (!valid) break;
                hex.append(tok);
            }
            if (valid && hex.length() >= 4) return true;
        }
        return false;
    }

    /**
     * Phản hồi dương tính cho lệnh đọc:
     * 22xxxx → chứa "62"+xxxx; 21xx → chứa "61"+xx (dùng ObdParse.normalizeResp).
     */
    public static boolean positive(String cmd, String resp) {
        if (cmd == null || resp == null) return false;
        String c = cmd.replace(" ", "").toUpperCase(Locale.ROOT);
        String n = ObdParse.normalizeResp(resp);
        if (n.isEmpty()) return false;
        if (c.startsWith("22") && c.length() == 6) {
            return n.contains("62" + c.substring(2));
        }
        if (c.startsWith("21") && c.length() == 4) {
            return n.contains("61" + c.substring(2));
        }
        return false;
    }

    /** Trích mã lỗi NRC (2 ký tự hex, vd "31") từ phản hồi âm 7F 22 xx / 7F 21 xx / 7F xx yy; null nếu không có. */
    public static String nrc(String resp) {
        if (resp == null || resp.isEmpty()) return null;
        String n = ObdParse.normalizeResp(resp);
        if (n.length() < 6) return null;
        int i22 = findLastNrc(n, "7F22");
        int i21 = findLastNrc(n, "7F21");
        int idx = Math.max(i22, i21);
        if (idx >= 0) return n.substring(idx + 4, idx + 6);
        if (n.startsWith("7F") && isHexRange(n, 2, 6)) return n.substring(4, 6);
        return null;
    }

    private static int findLastNrc(String n, String prefix) {
        int from = n.length() - 6;
        while (from >= 0) {
            int idx = n.lastIndexOf(prefix, from);
            if (idx < 0) return -1;
            if (idx + 6 <= n.length() && isHexRange(n, idx + 4, idx + 6)) return idx;
            from = idx - 1;
        }
        return -1;
    }

    private static boolean isHexChar(char ch) {
        return (ch >= '0' && ch <= '9') || (ch >= 'A' && ch <= 'F');
    }

    private static boolean isHexRange(String s, int start, int end) {
        if (start < 0 || end > s.length() || start >= end) return false;
        for (int i = start; i < end; i++) {
            if (!isHexChar(s.charAt(i))) return false;
        }
        return true;
    }

    /** JSON dữ liệu cho sự kiện "did_scan_ecus": {"present":[...],"absent":n}. */
    public static String ecusJson(List<String> present, int absent) {
        StringBuilder sb = new StringBuilder(128);
        sb.append("{\"present\":[");
        if (present != null) {
            for (int i = 0; i < present.size(); i++) {
                if (i > 0) sb.append(',');
                sb.append('"').append(esc(present.get(i))).append('"');
            }
        }
        sb.append("],\"absent\":").append(Math.max(0, absent)).append('}');
        return sb.toString();
    }

    /**
     * JSON dữ liệu cho sự kiện "did_scan": {"hdr":...,"n":...,"pos":[[cmd,resp],...],"neg":{nrc:count},"ms":...}.
     * Nếu vượt 120 KB và pos > 400 mục → tự cắt giữ 400 mục đầu.
     */
    public static String chunkJson(String hdr, int n, List<String[]> pos, Map<String, Integer> neg, long ms) {
        return chunkJson(hdr, n, pos, neg, ms, null);
    }

    /** A6: như chunkJson trên, thêm trường "mode" (vd "drive") khi mode != null. */
    public static String chunkJson(String hdr, int n, List<String[]> pos, Map<String, Integer> neg, long ms, String mode) {
        return chunkJson(hdr, n, pos, neg, ms, mode, -1, -1);
    }

    /**
     * 2.1.96 (A1): như chunkJson trên, thêm "from"/"to" = chỉ số DID đầu/cuối của đoạn trong danh sách của hộp
     * theo quy ước nửa mở [from, to) (to = from + n, khớp với Cursor.didIdx) khi from >= 0 && to >= from.
     */
    public static String chunkJson(String hdr, int n, List<String[]> pos, Map<String, Integer> neg, long ms, String mode, int from, int to) {
        int limit = pos == null ? 0 : pos.size();
        String s = buildChunk(hdr, n, pos, limit, neg, ms, mode, from, to);
        if (s.getBytes(UTF8).length > MAX_BYTES && limit > MAX_POS) {
            s = buildChunk(hdr, n, pos, MAX_POS, neg, ms, mode, from, to);
        }
        return s;
    }

    private static String buildChunk(String hdr, int n, List<String[]> pos, int posLimit, Map<String, Integer> neg, long ms, String mode, int from, int to) {
        StringBuilder sb = new StringBuilder(512);
        sb.append("{\"hdr\":\"").append(esc(hdr)).append("\",\"n\":").append(Math.max(0, n)).append(",\"pos\":[");
        if (pos != null) {
            int m = Math.min(posLimit, pos.size());
            for (int i = 0; i < m; i++) {
                String[] pair = pos.get(i);
                if (pair == null || pair.length < 2) continue;
                if (i > 0) sb.append(',');
                sb.append("[\"").append(esc(pair[0])).append("\",\"").append(esc(pair[1])).append("\"]");
            }
        }
        sb.append("],\"neg\":{");
        if (neg != null) {
            int i = 0;
            for (Map.Entry<String, Integer> en : neg.entrySet()) {
                if (i++ > 0) sb.append(',');
                sb.append('"').append(esc(en.getKey())).append("\":").append(en.getValue());
            }
        }
        sb.append("},\"ms\":").append(Math.max(0L, ms));
        if (mode != null && !mode.isEmpty()) {
            sb.append(",\"mode\":\"").append(esc(mode)).append('"');
        }
        if (from >= 0 && to >= from) {
            sb.append(",\"from\":").append(from).append(",\"to\":").append(to);
        }
        sb.append('}');
        return sb.toString();
    }

    /**
     * 2.1.96 (A1): bộ đệm gom đoạn quét chậm MODE_DRIVE (Java thuần để dùng chung giữa ObdLink và DidScanTest).
     * Tự phát chunk khi đã hỏi ≥ DRIVE_CHUNK_DIDS (50) lệnh HOẶC đã ≥ DRIVE_CHUNK_MS (120 s) từ đầu đoạn (có ≥1 lệnh),
     * rồi xoá sạch bộ đệm để bắt đầu đoạn mới không chồng lặp.
     */
    public static final class DriveChunkBuf {
        private String hdr;
        private int fromIdx;
        private int done;
        private List<String[]> pos;
        private java.util.LinkedHashMap<String, Integer> neg;
        private long startedAt;

        public String flushIfMismatch(String nextHdr, int nextDidIdx, long nowMs) {
            if (hdr != null && (!hdr.equals(nextHdr) || fromIdx + done != nextDidIdx)) {
                return flush(nowMs);
            }
            return null;
        }

        public String record(String hdr, int didIdx, String cmd, String cleanResp, boolean positive, String nrcCode, long nowMs) {
            if (this.hdr == null) {
                this.hdr = hdr;
                this.fromIdx = Math.max(0, didIdx);
                this.done = 0;
                this.pos = new ArrayList<String[]>();
                this.neg = new java.util.LinkedHashMap<String, Integer>();
                this.startedAt = nowMs;
            }
            if (hdr.equals(this.hdr)) {
                this.done++;
                if (positive) {
                    this.pos.add(new String[]{cmd, cleanResp});
                } else if (nrcCode != null) {
                    Integer prev = this.neg.get(nrcCode);
                    this.neg.put(nrcCode, prev == null ? 1 : prev + 1);
                }
            }
            if (shouldFlush(nowMs)) {
                return flush(nowMs);
            }
            return null;
        }

        public boolean shouldFlush(long nowMs) {
            return done >= DRIVE_CHUNK_DIDS || (done > 0 && nowMs - startedAt >= DRIVE_CHUNK_MS);
        }

        public boolean hasPending() {
            return hdr != null && done > 0;
        }

        public String flush(long nowMs) {
            if (hdr == null || done <= 0) {
                clear();
                return null;
            }
            String json = chunkJson(hdr, done, pos, neg, Math.max(0L, nowMs - startedAt),
                    MODE_DRIVE, fromIdx, fromIdx + done);
            clear();
            return json;
        }

        private void clear() {
            hdr = null;
            fromIdx = 0;
            done = 0;
            pos = null;
            neg = null;
            startedAt = 0L;
        }
    }

    /**
     * 2.1.96 (A2): bộ giới hạn nhịp cho ObdRecorder.flushSoon() – tối đa 1 lần / windowMs (10 s).
     * Java thuần để test trực tiếp trên Mac.
     * - request(nowMs) trả 0L → flush ngay; > 0L → hẹn 1 lần sau delay ms; -1L → đã có hẹn, bỏ qua.
     */
    public static final class FlushThrottle {
        private final long windowMs;
        private boolean hasFlushed;
        private long lastFlushAt;
        private boolean scheduled;

        public FlushThrottle() {
            this(FLUSH_SOON_MS);
        }

        public FlushThrottle(long windowMs) {
            this.windowMs = Math.max(1L, windowMs);
        }

        public long request(long nowMs) {
            if (!hasFlushed || nowMs - lastFlushAt >= windowMs) {
                hasFlushed = true;
                lastFlushAt = nowMs;
                scheduled = false;
                return 0L;
            }
            if (scheduled) return -1L;
            scheduled = true;
            return Math.max(1L, windowMs - (nowMs - lastFlushAt));
        }

        public boolean onScheduledFire(long nowMs) {
            if (!scheduled) return false;
            scheduled = false;
            hasFlushed = true;
            lastFlushAt = nowMs;
            return true;
        }

        public void cancelScheduled() {
            scheduled = false;
        }

        public boolean isScheduled() {
            return scheduled;
        }
    }

    private static String esc(String s) {
        if (s == null) return "";
        StringBuilder sb = new StringBuilder(s.length() + 8);
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '\\') sb.append("\\\\");
            else if (c == '"') sb.append("\\\"");
            else if (c == '\r') sb.append("\\r");
            else if (c == '\n') sb.append("\\n");
            else if (c == '\t') sb.append("\\t");
            else if (c < 0x20) sb.append(String.format(Locale.ROOT, "\\u%04x", (int) c));
            else sb.append(c);
        }
        return sb.toString();
    }
}

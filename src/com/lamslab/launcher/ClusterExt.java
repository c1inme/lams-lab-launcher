package com.lamslab.launcher;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * 2.2.4: Kế hoạch & giải mã phiên mở rộng 7C6 (cụm đồng hồ Seltos) để tìm số tiêu hao trung bình taplo.
 * Java thuần (không phụ thuộc android.*) để test trực tiếp trên Mac bằng javac/java.
 *
 * Chỉ chấp nhận đúng tập lệnh hằng số:
 *   ATSH 7C6, ATCRA 7CE, 1003, 22B000..22B1FF, 3E80 (giữ phiên mỗi ≤2 s), 1001.
 * Whitelist chung {@link ObdParse#isAllowedCommand(String)} KHÔNG đổi ("1003" vẫn bị chặn ở đó).
 */
public final class ClusterExt {
    private ClusterExt() { }

    /**
     * 2.3.24 (T04): header cụm đồng hồ lấy từ hồ sơ xe (requests.cluster.hdr; Seltos 7C6); RAX = header + 8 (quy tắc CAN 11-bit: 7C6 → 7CE).
     * RÀO AN TOÀN: header thuộc hộp an toàn lái xe (7D*, 7E*, 7F*, 7B* trừ 7B3) thì KHÔNG bao giờ được mở phiên mở rộng ("" = tắt).
     */
    public static String header() {
        String h = CarProfile.get().hdr("cluster");
        // 2.3.24: chỉ hộp 7C0–7C7 (nhóm cụm đồng hồ) mới được mở phiên mở rộng 1003
        return h.length() == 3 && h.startsWith("7C") && h.charAt(2) >= '0' && h.charAt(2) <= '7' && !CarProfile.unsafeWhileDriving(h) ? h : "";
    }
    public static String rax() {
        String h = header();
        if (h.length() != 3) return "";
        return Integer.toHexString(Integer.parseInt(h, 16) + 8).toUpperCase(Locale.ROOT);
    }
    public static String cmdAtsh() { return "ATSH " + header(); }
    public static String cmdAtcra() { return "ATCRA " + rax(); }
    public static final String CMD_EXT_SESSION = "1003";
    public static final String CMD_TESTER_PRESENT = "3E80";
    public static final String CMD_DEFAULT_SESSION = "1001";

    /** Giữ phiên mở rộng bằng 3E80 mỗi ≤ 2 s (1.8 s để bù độ trễ gửi/nhận). */
    public static final long TESTER_PRESENT_MS = 1800L;
    /** Chu kỳ kiểm lại tốc độ (010D) giữa chừng; nếu > 0 km/h thì dừng ngay. */
    public static final int SPEED_CHECK_EVERY = 32;

    /** Các mã NRC buộc dừng quét phiên mở rộng ngay lập tức. */
    public static final String[] STOP_NRCS = {"7F", "11", "12", "33"};

    /** Quãng đường tối thiểu kể từ mốc reset để tính TB L/100km ổn định. */
    public static final double MIN_RESET_DIST_KM = 0.5;
    public static final double MIN_RESET_LITERS = 0.01;

    /** Khoảng DID của phiên mở rộng theo hồ sơ xe ("cluster_ext_dids", Seltos 0xB000..0xB1FF); tối đa 512 DID (parse đã kiểm). */
    private static int[] didRange() {
        int[][] r = CarProfile.get().ranges("cluster_ext_dids");
        return r.length == 1 ? r[0] : new int[]{1, 0};
    }

    /** Danh sách lệnh đọc DID của phiên mở rộng (Seltos: 512 lệnh 22B000..22B1FF). */
    public static List<String> didCommands() {
        int[] r = didRange();
        List<String> dids = new ArrayList<String>(Math.max(0, r[1] - r[0] + 1));
        if (header().length() != 3) return dids;
        for (int d = r[0]; d <= r[1]; d++) dids.add(String.format(Locale.ROOT, "22%04X", d));
        return dids;
    }

    /** Toàn bộ kế hoạch lệnh [ATSH hdr, ATCRA rax, 1003, 3E80, 22…, 1001]. */
    public static List<String> planCommands() {
        List<String> dids = didCommands();
        List<String> plan = new ArrayList<String>(dids.size() + 5);
        plan.add(cmdAtsh());
        plan.add(cmdAtcra());
        plan.add(CMD_EXT_SESSION);
        plan.add(CMD_TESTER_PRESENT);
        plan.addAll(dids);
        plan.add(CMD_DEFAULT_SESSION);
        return plan;
    }

    /**
     * Chỉ chấp nhận ĐÚNG các lệnh trong kế hoạch phiên mở rộng 7C6:
     * ATSH 7C6, ATCRA 7CE, 1003, 3E80, 1001, và 22B000..22B1FF.
     * Chặn mọi ký tự điều khiển (\r, \n...) và mọi lệnh/header khác.
     */
    public static boolean isClusterExtCommand(String cmd) {
        if (cmd == null) return false;
        for (int i = 0; i < cmd.length(); i++) {
            char ch = cmd.charAt(i);
            if (ch < 0x20 || ch > 0x7E) return false;
        }
        String c = cmd.replace(" ", "").toUpperCase(Locale.ROOT);
        String hdr = header();
        if (hdr.length() == 3 && (("ATSH" + hdr).equals(c)
                || ("ATCRA" + rax()).equals(c)))  {
            return true;
        }
        if (hdr.length() == 3 && ("1003".equals(c)
                || "3E80".equals(c)
                || "1001".equals(c))) {
            return true;
        }
        if (hdr.length() == 3 && c.length() == 6 && c.startsWith("22")) {
            for (int i = 2; i < 6; i++) if (Character.digit(c.charAt(i), 16) < 0) return false;
            int did = Integer.parseInt(c.substring(2), 16);
            int[] r = didRange();
            return did >= r[0] && did <= r[1];
        }
        return false;
    }

    /** Phản hồi dương của lệnh 1003 (chứa khung bắt đầu bằng 5003, không phải 7F10). */
    public static boolean isPositiveExtSession(String resp) {
        if (resp == null) return false;
        String n = cleanHexResp(resp);
        if (n.isEmpty() || n.contains("7F10")) return false;
        if (n.startsWith("5003")) return true;
        // Trường hợp ATH1 (7CE + byte độ dài + 5003) hoặc tiền tố độ dài 0065003
        return n.matches("7CE[0-9A-F]{2}5003.*") || n.matches("0[0-9A-F]{2}5003.*");
    }

    /** Tách mã NRC 2 ký tự hex từ phản hồi âm 7F <svc> <nrc>, hoặc null nếu không phải 7F. */
    public static String extractNrc(String resp) {
        if (resp == null) return null;
        String n = cleanHexResp(resp);
        int i = n.indexOf("7F");
        while (i >= 0 && i + 6 <= n.length()) {
            if (isHex(n, i + 2, 4)) {
                return n.substring(i + 4, i + 6);
            }
            i = n.indexOf("7F", i + 2);
        }
        return null;
    }

    /** NRC thuộc nhóm dừng ngay: 7F / 11 / 12 / 33. */
    public static boolean isStopNrc(String nrc) {
        if (nrc == null) return false;
        String u = nrc.trim().toUpperCase(Locale.ROOT);
        for (int i = 0; i < STOP_NRCS.length; i++) {
            if (STOP_NRCS[i].equals(u)) return true;
        }
        return false;
    }

    /**
     * Tách chuỗi hex payload SAU "62"+DID cho lệnh đọc Mode 22 (vd "22B005" hoặc "B005").
     * Trả null nếu phản hồi âm / NO DATA / không chứa "62"+DID.
     */
    public static String extractDidPayloadHex(String didOrCmd, String resp) {
        if (didOrCmd == null || resp == null) return null;
        String d = didOrCmd.replace(" ", "").toUpperCase(Locale.ROOT);
        if (d.length() == 6 && d.startsWith("22")) d = d.substring(2);
        if (d.length() != 4 || !isHex(d, 0, 4)) return null;
        String n = cleanHexResp(resp);
        if (n.isEmpty()) return null;
        String marker = "62" + d;
        int idx = n.indexOf(marker);
        if (idx < 0) return null;
        String tail = n.substring(idx + 6);
        int end = 0;
        while (end < tail.length() && Character.digit(tail.charAt(end), 16) >= 0) {
            end++;
        }
        end = (end / 2) * 2;
        return tail.substring(0, end);
    }

    private static String cleanHexResp(String resp) {
        String s = resp.replace(">", " ");
        return ObdParse.normalizeResp(s);
    }

    private static boolean isHex(String s, int off, int len) {
        if (off + len > s.length()) return false;
        for (int i = 0; i < len; i++) {
            if (Character.digit(s.charAt(off + i), 16) < 0) return false;
        }
        return true;
    }

    /** Một ứng viên khớp số tiêu hao trung bình hoặc km còn lại trong payload 7C6. */
    public static final class Match {
        public final String did;
        public final int bix;
        public final int len;
        public final String formula;
        public final String target;
        public final int raw;
        public final double value;
        public final double diff;

        public Match(String did, int bix, int len, String formula, String target, int raw, double value, double diff) {
            this.did = did;
            this.bix = bix;
            this.len = len;
            this.formula = formula;
            this.target = target;
            this.raw = raw;
            this.value = value;
            this.diff = diff;
        }

        @Override public String toString() {
            return String.format(Locale.ROOT, "%s bix=%d len=%d %s raw=%d(0x%X) val=%.2f",
                    did, bix, len, formula, raw, raw, value);
        }
    }

    /**
     * Dò các ứng viên (did, bix, len, công thức ×10 / ×100 / km/L / DTE) khớp ±1 đơn vị cuối.
     * - avgL100 (vd 9.8): khớp ±0.1 L/100km (đơn vị cuối 0.1) với:
     *     avg_x10 (raw/10, 8/16-bit), avg_x100 (raw/100, 16-bit BE/LE),
     *     kml_x10 (raw/10 km/L, 8/16-bit), kml_x100 (raw/100 km/L, 16-bit BE/LE).
     * - dteKm (tuỳ chọn, NaN hoặc <=0 thì bỏ qua): khớp ±1 km với:
     *     dte_x1 (raw km, 8/16-bit BE/LE), dte_x10 (raw/10 km, 16-bit BE/LE).
     */
    public static List<Match> findMatches(Map<String, String> didPayloads, double avgL100, double dteKm) {
        List<Match> out = new ArrayList<Match>();
        if (didPayloads == null || didPayloads.isEmpty()) return out;

        boolean hasAvg = !Double.isNaN(avgL100) && !Double.isInfinite(avgL100) && avgL100 > 0.5 && avgL100 < 99.9;
        double targetKml = hasAvg ? (100.0 / avgL100) : Double.NaN;
        boolean hasDte = !Double.isNaN(dteKm) && !Double.isInfinite(dteKm) && dteKm > 0.0 && dteKm < 5000.0;
        if (!hasAvg && !hasDte) return out;

        for (Map.Entry<String, String> en : didPayloads.entrySet()) {
            String rawKey = en.getKey();
            String hex = en.getValue();
            if (rawKey == null || hex == null) continue;
            String did = rawKey.replace(" ", "").toUpperCase(Locale.ROOT);
            if (did.length() == 6 && did.startsWith("22")) did = did.substring(2);
            byte[] bytes = hexToBytes(hex);
            if (bytes.length == 0) continue;

            // 8-bit unsigned (len = 8)
            for (int i = 0; i < bytes.length; i++) {
                int u8 = bytes[i] & 0xFF;
                if (u8 == 0 || u8 == 0xFF) continue;
                int bix = i * 8;
                if (hasAvg) {
                    checkAvg(out, did, bix, 8, "avg_x10", u8, u8 / 10.0, avgL100, 0.1);
                    checkKml(out, did, bix, 8, "kml_x10", u8, u8 / 10.0, targetKml, 0.1);
                }
                if (hasDte && dteKm <= 255.0) {
                    checkDte(out, did, bix, 8, "dte_x1", u8, u8, dteKm, 1.0);
                }
            }

            // 16-bit unsigned BE & LE (len = 16)
            for (int i = 0; i + 1 < bytes.length; i++) {
                int b0 = bytes[i] & 0xFF;
                int b1 = bytes[i + 1] & 0xFF;
                int be = (b0 << 8) | b1;
                int le = (b1 << 8) | b0;
                int bix = i * 8;

                if (be != 0 && be != 0xFFFF) {
                    if (hasAvg) {
                        checkAvg(out, did, bix, 16, "avg_x10", be, be / 10.0, avgL100, 0.1);
                        checkAvg(out, did, bix, 16, "avg_x100", be, be / 100.0, avgL100, 0.1);
                        checkKml(out, did, bix, 16, "kml_x10", be, be / 10.0, targetKml, 0.1);
                        checkKml(out, did, bix, 16, "kml_x100", be, be / 100.0, targetKml, 0.1);
                    }
                    if (hasDte) {
                        checkDte(out, did, bix, 16, "dte_x1", be, be, dteKm, 1.0);
                        checkDte(out, did, bix, 16, "dte_x10", be, be / 10.0, dteKm, 1.0);
                    }
                }
                if (le != be && le != 0 && le != 0xFFFF) {
                    if (hasAvg) {
                        checkAvg(out, did, bix, 16, "avg_x10_le", le, le / 10.0, avgL100, 0.1);
                        checkAvg(out, did, bix, 16, "avg_x100_le", le, le / 100.0, avgL100, 0.1);
                        checkKml(out, did, bix, 16, "kml_x10_le", le, le / 10.0, targetKml, 0.1);
                        checkKml(out, did, bix, 16, "kml_x100_le", le, le / 100.0, targetKml, 0.1);
                    }
                    if (hasDte) {
                        checkDte(out, did, bix, 16, "dte_x1_le", le, le, dteKm, 1.0);
                        checkDte(out, did, bix, 16, "dte_x10_le", le, le / 10.0, dteKm, 1.0);
                    }
                }
            }
        }

        Collections.sort(out, new Comparator<Match>() {
            @Override public int compare(Match a, Match b) {
                int c = Double.compare(a.diff, b.diff);
                if (c != 0) return c;
                c = a.did.compareTo(b.did);
                if (c != 0) return c;
                c = Integer.compare(a.bix, b.bix);
                if (c != 0) return c;
                return Integer.compare(a.len, b.len);
            }
        });
        return out;
    }

    private static void checkAvg(List<Match> out, String did, int bix, int len, String formula,
                                 int raw, double val, double target, double tol) {
        double d = Math.abs(val - target);
        if (d <= tol + 1e-9) {
            out.add(new Match(did, bix, len, formula, "avg", raw, val, d));
        }
    }

    private static void checkKml(List<Match> out, String did, int bix, int len, String formula,
                                 int raw, double valKml, double targetKml, double tol) {
        double d = Math.abs(valKml - targetKml);
        if (d <= tol + 1e-9) {
            out.add(new Match(did, bix, len, formula, "avg", raw, valKml, d));
        }
    }

    private static void checkDte(List<Match> out, String did, int bix, int len, String formula,
                                 int raw, double valKm, double targetKm, double tol) {
        double d = Math.abs(valKm - targetKm);
        if (d <= tol + 1e-9) {
            out.add(new Match(did, bix, len, formula, "dte", raw, valKm, d));
        }
    }

    private static byte[] hexToBytes(String hex) {
        String s = hex.replace(" ", "").trim().toUpperCase(Locale.ROOT);
        int n = s.length() / 2;
        if (n == 0) return new byte[0];
        byte[] b = new byte[n];
        int valid = 0;
        for (int i = 0; i < n; i++) {
            int hi = Character.digit(s.charAt(i * 2), 16);
            int lo = Character.digit(s.charAt(i * 2 + 1), 16);
            if (hi < 0 || lo < 0) break;
            b[valid++] = (byte) ((hi << 4) | lo);
        }
        if (valid == n) return b;
        byte[] cut = new byte[valid];
        System.arraycopy(b, 0, cut, 0, valid);
        return cut;
    }

    /** Tính L/100km kể từ mốc reset taplo; trả NaN nếu chưa đi đủ quãng đường hoặc chưa có nhiên liệu. */
    public static double calcResetAvgL100(double distKm, double litersUsed) {
        if (Double.isNaN(distKm) || Double.isInfinite(distKm)
                || Double.isNaN(litersUsed) || Double.isInfinite(litersUsed)) {
            return Double.NaN;
        }
        if (distKm < MIN_RESET_DIST_KM || litersUsed < MIN_RESET_LITERS) return Double.NaN;
        double v = litersUsed / distKm * 100.0;
        return (v > 0.5 && v < 99.9) ? v : Double.NaN;
    }

    /**
     * Đóng gói sự kiện ObdRecorder dạng {"type":"clu_ext","data":{avg_l100, dte, pos, neg, matches, status}}.
     * Không phụ thuộc org.json để giữ ClusterExt Java thuần.
     */
    public static String toEventJson(double avgL100, double dteKm,
                                     Map<String, String> pos,
                                     Map<String, Integer> neg,
                                     List<Match> matches,
                                     String status) {
        StringBuilder sb = new StringBuilder(512);
        sb.append("{\"type\":\"clu_ext\",\"data\":{");
        if (!Double.isNaN(avgL100) && !Double.isInfinite(avgL100)) {
            sb.append("\"avg_l100\":").append(String.format(Locale.ROOT, "%.2f", avgL100));
        } else {
            sb.append("\"avg_l100\":null");
        }
        if (!Double.isNaN(dteKm) && !Double.isInfinite(dteKm) && dteKm > 0) {
            sb.append(",\"dte\":").append(String.format(Locale.ROOT, "%.1f", dteKm));
        } else {
            sb.append(",\"dte\":null");
        }
        if (status != null && !status.isEmpty()) {
            sb.append(",\"status\":\"").append(escJson(status)).append('"');
        }
        sb.append(",\"pos\":{");
        if (pos != null) {
            boolean first = true;
            for (Map.Entry<String, String> en : pos.entrySet()) {
                if (en.getKey() == null || en.getValue() == null) continue;
                if (!first) sb.append(',');
                first = false;
                sb.append('"').append(escJson(en.getKey())).append("\":\"").append(escJson(en.getValue())).append('"');
            }
        }
        sb.append("},\"neg\":{");
        if (neg != null) {
            boolean first = true;
            for (Map.Entry<String, Integer> en : neg.entrySet()) {
                if (en.getKey() == null || en.getValue() == null) continue;
                if (!first) sb.append(',');
                first = false;
                sb.append('"').append(escJson(en.getKey())).append("\":").append(en.getValue().intValue());
            }
        }
        sb.append("},\"matches\":[");
        if (matches != null) {
            int cap = Math.min(matches.size(), 100);
            for (int i = 0; i < cap; i++) {
                Match m = matches.get(i);
                if (i > 0) sb.append(',');
                sb.append("{\"did\":\"").append(escJson(m.did))
                        .append("\",\"bix\":").append(m.bix)
                        .append(",\"len\":").append(m.len)
                        .append(",\"formula\":\"").append(escJson(m.formula))
                        .append("\",\"target\":\"").append(escJson(m.target))
                        .append("\",\"raw\":").append(m.raw)
                        .append(",\"val\":").append(String.format(Locale.ROOT, "%.2f", m.value))
                        .append('}');
            }
        }
        sb.append("]}}");
        return sb.toString();
    }

    private static String escJson(String s) {
        if (s == null) return "";
        StringBuilder sb = new StringBuilder(s.length());
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '\\' || c == '"') { sb.append('\\').append(c); }
            else if (c == '\n') { sb.append("\\n"); }
            else if (c == '\r') { sb.append("\\r"); }
            else if (c == '\t') { sb.append("\\t"); }
            else if (c >= 0x20) { sb.append(c); }
        }
        return sb.toString();
    }
}

package com.lamslab.launcher;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * 2.1.98 (T01): Tự tìm ứng viên "km còn lại" (DTE) từ các khung OBD thô (chỉ đọc) đã có sẵn
 * qua HvacListener (7C6 22B001/B002/B003, 7B3, 7E1, 7A0…) để hỏi xác nhận ngay trên xe.
 * Java thuần, không phụ thuộc Android SDK – test được trực tiếp trên máy.
 */
public final class DteFinder {

    public static final String BE16 = "BE16";
    public static final String LE16 = "LE16";
    public static final String U8 = "U8";

    public static final int MIN_VAL = 20;
    public static final int MAX_VAL_16 = 999;
    public static final int MAX_VAL_8 = 255;

    public static final long MIN_ODO_KM = 3L;
    public static final double MIN_DROP_PER_KM = 0.3;
    public static final double MAX_DROP_PER_KM = 3.0;
    public static final int MAX_MINOR_INCREASE = 3;
    public static final int REFUEL_JUMP = 50;

    public static final long NO_ODO_MIN_MS = 5L * 60L * 1000L;
    public static final int NO_ODO_MIN_DROP = 2;

    public static final long ASK_COOLDOWN_MS = 3L * 60L * 1000L;
    public static final int MAX_ASKS_PER_SESSION = 6;
    private static final int MAX_TRACKS = 4096;

    /** Một ứng viên DTE để hỏi người dùng. */
    public static final class Candidate {
        public final String hdr;
        public final String cmd;
        public final int offset;
        public final String type;
        private final int val;
        public final double score;

        Candidate(String hdr, String cmd, int offset, String type, int val, double score) {
            this.hdr = hdr;
            this.cmd = cmd;
            this.offset = offset;
            this.type = type;
            this.val = val;
            this.score = score;
        }

        public String key() {
            return hdr + ":" + cmd + ":" + offset + ":" + type;
        }

        public int value() {
            return val;
        }
    }

    private static final class Track {
        final String hdr;
        final String cmd;
        final int offset;
        final String type;
        final String key;

        int firstV = -1;
        int curV = -1;
        int minV = -1;
        long firstTime;
        long lastTime;

        long odoAnchorKm = -1L;
        int odoAnchorV = -1;
        long curOdo = -1L;

        int decCount;
        int upCount;
        boolean disqualified;
        long lastAskedAt = Long.MIN_VALUE;

        Track(String hdr, String cmd, int offset, String type, String key) {
            this.hdr = hdr;
            this.cmd = cmd;
            this.offset = offset;
            this.type = type;
            this.key = key;
        }

        void resetAnchor(int v, long odoKm, long now) {
            firstV = v;
            curV = v;
            minV = v;
            firstTime = now;
            lastTime = now;
            if (odoKm >= 0L) {
                odoAnchorKm = odoKm;
                odoAnchorV = v;
                curOdo = odoKm;
            } else {
                odoAnchorKm = -1L;
                odoAnchorV = -1;
                curOdo = -1L;
            }
            decCount = 0;
            upCount = 0;
        }

        void clearActive() {
            firstV = -1;
            curV = -1;
            minV = -1;
            odoAnchorKm = -1L;
            odoAnchorV = -1;
            curOdo = -1L;
            decCount = 0;
            upCount = 0;
        }
    }

    private final Map<String, Track> tracks = new HashMap<String, Track>();
    private final Set<String> rejected = new LinkedHashSet<String>();
    private String confirmedKey;
    private boolean hasAsked;
    private long lastAskAt;
    private int askedCount;

    public DteFinder() {
        this(null);
    }

    public DteFinder(String rejectedPipe) {
        if (rejectedPipe != null && rejectedPipe.length() > 0) {
            String[] parts = rejectedPipe.split("\\|");
            for (String p : parts) {
                String s = p.trim();
                if (s.length() > 0) rejected.add(s);
            }
        }
    }

    /** Nạp thêm một khung OBD thô (như ObdParse.hvacPayload trả về). */
    public void feed(String hdr, String cmd, String payloadHex, long odoKm, long now) {
        if (confirmedKey != null) return;
        String h = normId(hdr);
        String c = normId(cmd);
        if (h == null || c == null || payloadHex == null) return;
        String hex = stripHex(payloadHex);
        byte[] bytes = decodeHex(hex);
        if (bytes == null || bytes.length == 0) return;

        int startByte = dataStartByte(c, hex);
        boolean[] blocked = knownBlockedBytes(h, c, hex, bytes.length);

        for (int off = startByte; off < bytes.length; off++) {
            int b0 = bytes[off] & 0xFF;
            if (!isBlocked(blocked, off, 1)) {
                observe(h, c, off, U8, b0, MAX_VAL_8, odoKm, now);
            }
            if (off + 1 < bytes.length && !isBlocked(blocked, off, 2)) {
                int b1 = bytes[off + 1] & 0xFF;
                int be = (b0 << 8) | b1;
                int le = (b1 << 8) | b0;
                observe(h, c, off, BE16, be, MAX_VAL_16, odoKm, now);
                observe(h, c, off, LE16, le, MAX_VAL_16, odoKm, now);
            }
        }
    }

    private void observe(String hdr, String cmd, int off, String type, int v, int maxV, long odoKm, long now) {
        String key = hdr + ":" + cmd + ":" + off + ":" + type;
        if (rejected.contains(key)) return;

        Track t = tracks.get(key);
        boolean inRange = v >= MIN_VAL && v <= maxV;
        if (!inRange) {
            if (t != null) t.clearActive();
            return;
        }
        if (t == null) {
            if (tracks.size() >= MAX_TRACKS) return;
            t = new Track(hdr, cmd, off, type, key);
            t.resetAnchor(v, odoKm, now);
            tracks.put(key, t);
            return;
        }
        if (t.disqualified) {
            t.curV = v;
            t.lastTime = now;
            if (odoKm >= 0L) t.curOdo = odoKm;
            return;
        }
        if (t.firstV < 0) {
            t.resetAnchor(v, odoKm, now);
            return;
        }

        int diff = v - t.curV;
        if (diff >= REFUEL_JUMP) {
            // Tăng lớn >= 50 = đổ xăng → đặt lại mốc, không loại
            t.resetAnchor(v, odoKm, now);
            return;
        }
        if (diff > MAX_MINOR_INCREASE || (v - t.minV) > MAX_MINOR_INCREASE) {
            t.disqualified = true;
            t.curV = v;
            t.lastTime = now;
            if (odoKm >= 0L) t.curOdo = odoKm;
            return;
        }
        if (diff < 0) {
            t.decCount++;
            if (v < t.minV) t.minV = v;
        } else if (diff > 0) {
            t.upCount++;
        }

        t.curV = v;
        t.lastTime = now;
        if (odoKm >= 0L) {
            if (t.odoAnchorKm < 0L) {
                t.odoAnchorKm = odoKm;
                t.odoAnchorV = v;
            }
            t.curOdo = odoKm;
        }
    }

    /** Trả ứng viên đáng hỏi có điểm cao nhất, tuân thủ giới hạn 1 câu / 3 phút và 6 câu / phiên. */
    public Candidate next(long now) {
        if (confirmedKey != null) return null;
        if (askedCount >= MAX_ASKS_PER_SESSION) return null;
        if (hasAsked && now - lastAskAt < ASK_COOLDOWN_MS) return null;

        Track best = null;
        double bestScore = Double.NEGATIVE_INFINITY;

        for (Track t : tracks.values()) {
            if (t.disqualified || t.firstV < 0 || t.curV < MIN_VAL) continue;
            if (rejected.contains(t.key)) continue;
            if (t.decCount < 1) continue;

            double score = scoreTrack(t, now);
            if (Double.isNaN(score)) continue;

            if (best == null || isBetter(t, score, best, bestScore)) {
                best = t;
                bestScore = score;
            }
        }

        if (best == null) return null;
        hasAsked = true;
        lastAskAt = now;
        askedCount++;
        best.lastAskedAt = now;
        return new Candidate(best.hdr, best.cmd, best.offset, best.type, best.curV, bestScore);
    }

    private static boolean isBetter(Track a, double sa, Track b, double sb) {
        // Ưu tiên ứng viên chưa từng bị bỏ qua (40 s timeout) trước ứng viên đã từng hỏi mà không bấm
        boolean aNew = a.lastAskedAt == Long.MIN_VALUE;
        boolean bNew = b.lastAskedAt == Long.MIN_VALUE;
        if (aNew != bNew) return aNew;
        if (!aNew && a.lastAskedAt != b.lastAskedAt) return a.lastAskedAt < b.lastAskedAt;
        if (Math.abs(sa - sb) > 1e-9) return sa > sb;
        return a.key.compareTo(b.key) < 0;
    }

    private static double scoreTrack(Track t, long now) {
        double typeBonus = BE16.equals(t.type) ? 0.04 : (LE16.equals(t.type) ? 0.02 : 0.0);
        double hiByteBonus = (!U8.equals(t.type) && (t.firstV > 255 || t.curV > 255)) ? 0.08 : 0.0;
        double upPenalty = t.upCount * 0.15;

        if (t.odoAnchorKm >= 0L && t.curOdo >= t.odoAnchorKm) {
            long km = t.curOdo - t.odoAnchorKm;
            if (km < MIN_ODO_KM) return Double.NaN;
            int drop = t.odoAnchorV - t.curV;
            double minDrop = MIN_DROP_PER_KM * km;
            double maxDrop = MAX_DROP_PER_KM * km;
            if (drop < minDrop - 1e-9 || drop > maxDrop + 1e-9) return Double.NaN;

            double ratio = (double) drop / (double) km;
            double ratioScore = 1.0 / (1.0 + Math.abs(ratio - 1.0) * 3.0);
            double evidence = Math.min(km, 30L) * 0.005 + Math.min(t.decCount, 20) * 0.005;
            return ratioScore + evidence + typeBonus + hiByteBonus - upPenalty;
        } else {
            long elapsed = Math.max(now, t.lastTime) - t.firstTime;
            if (elapsed < NO_ODO_MIN_MS) return Double.NaN;
            int drop = t.firstV - t.curV;
            if (drop < NO_ODO_MIN_DROP) return Double.NaN;

            double mins = elapsed / 60000.0;
            double dropPerMin = drop / Math.max(1.0, mins);
            double rateScore = 1.0 / (1.0 + Math.abs(dropPerMin - 0.8));
            double evidence = Math.min(t.decCount, 20) * 0.01;
            return rateScore + evidence + typeBonus + hiByteBonus - upPenalty;
        }
    }

    /** Ghi nhận câu trả lời của người dùng. */
    public void answer(String key, boolean yes) {
        if (key == null) return;
        String k = key.trim();
        if (k.length() == 0) return;
        if (yes) {
            confirmedKey = k;
        } else {
            rejected.add(k);
        }
    }

    public boolean isRejected(String key) {
        return key != null && rejected.contains(key.trim());
    }

    /** Chuỗi lưu vào prefs "dte_no" dạng key1|key2|... */
    public String exportRejected() {
        StringBuilder sb = new StringBuilder();
        for (String k : rejected) {
            if (sb.length() > 0) sb.append('|');
            sb.append(k);
        }
        return sb.toString();
    }

    public int askedCount() {
        return askedCount;
    }

    public String confirmedKey() {
        return confirmedKey;
    }

    /** Kiểm tra hdr + cmd có trùng với khoá "hdr:cmd:off:type" không. */
    public static boolean matchesHeaderCmd(String key, String hdr, String cmd) {
        if (key == null || hdr == null || cmd == null) return false;
        String[] p = key.trim().split(":");
        if (p.length != 4) return false;
        return p[0].equalsIgnoreCase(hdr.trim()) && p[1].equalsIgnoreCase(cmd.trim());
    }

    /**
     * Đọc giá trị nguyên không dấu của khoá "hdr:cmd:off:type" từ payloadHex.
     * Trả -1 nếu không khớp hdr/cmd, sai định dạng, hoặc thiếu byte.
     */
    public static int valueOf(String key, String hdr, String cmd, String payloadHex) {
        if (key == null || hdr == null || cmd == null || payloadHex == null) return -1;
        String[] p = key.trim().split(":");
        if (p.length != 4) return -1;
        if (!p[0].equalsIgnoreCase(hdr.trim()) || !p[1].equalsIgnoreCase(cmd.trim())) return -1;
        int off;
        try {
            off = Integer.parseInt(p[2]);
        } catch (NumberFormatException e) {
            return -1;
        }
        if (off < 0) return -1;
        String type = p[3].toUpperCase(Locale.US);
        byte[] bytes = decodeHex(stripHex(payloadHex));
        if (bytes == null) return -1;

        if (U8.equals(type)) {
            if (off >= bytes.length) return -1;
            return bytes[off] & 0xFF;
        }
        if (BE16.equals(type)) {
            if (off + 1 >= bytes.length) return -1;
            return ((bytes[off] & 0xFF) << 8) | (bytes[off + 1] & 0xFF);
        }
        if (LE16.equals(type)) {
            if (off + 1 >= bytes.length) return -1;
            return ((bytes[off + 1] & 0xFF) << 8) | (bytes[off] & 0xFF);
        }
        return -1;
    }

    private static String normId(String s) {
        if (s == null) return null;
        String t = s.trim().toUpperCase(Locale.US);
        return t.length() > 0 ? t : null;
    }

    private static String stripHex(String s) {
        StringBuilder sb = new StringBuilder(s.length());
        for (int i = 0; i < s.length(); i++) {
            char ch = s.charAt(i);
            if (!Character.isWhitespace(ch)) sb.append(Character.toUpperCase(ch));
        }
        return sb.toString();
    }

    private static byte[] decodeHex(String hex) {
        if (hex == null || hex.length() < 2 || (hex.length() & 1) != 0) return null;
        int n = hex.length() / 2;
        byte[] out = new byte[n];
        for (int i = 0; i < n; i++) {
            int hi = Character.digit(hex.charAt(i * 2), 16);
            int lo = Character.digit(hex.charAt(i * 2 + 1), 16);
            if (hi < 0 || lo < 0) return null;
            out[i] = (byte) ((hi << 4) | lo);
        }
        return out;
    }

    /** Nếu payloadHex mang đầu phản hồi dương tính (như ObdParse.hvacPayload: 62xxxx hoặc 61xx), bỏ qua phần header đó. */
    private static int dataStartByte(String cmd, String hex) {
        if (cmd.length() == 6 && cmd.startsWith("22") && hex.startsWith("62" + cmd.substring(2))) {
            return 3;
        }
        if (cmd.length() == 4 && cmd.startsWith("21") && hex.startsWith("61" + cmd.substring(2))) {
            return 2;
        }
        return 0;
    }

    /**
     * Loại trừ các byte đã biết là xăng và odo trong lệnh cụm đồng hồ (Seltos: 7C6 22B002 → byte 7 và 9..11 tính từ "62"+DID).
     * 2.3.24 (T04): header/lệnh/vị trí byte lấy từ hồ sơ xe (requests.cluster, signals.fuel_l, signals.odo_km; chỉ số hồ sơ tính sau DID nên +3).
     */
    private static boolean[] knownBlockedBytes(String hdr, String cmd, String hex, int byteLen) {
        CarProfile cp = CarProfile.get();
        String ch = cp.hdr("cluster"), cc = cp.cmd("cluster");
        if (ch.length() == 0 || !ch.equals(hdr) || !cc.equals(cmd) || !hex.startsWith("62" + cp.did("cluster"))) return null;
        boolean hasFuel = !Double.isNaN(ObdParse.parseClusterFuel(hex));
        boolean hasOdo = ObdParse.parseClusterOdo(hex) > 0L;
        if (!hasFuel && !hasOdo) return null;
        boolean[] blk = new boolean[byteLen];
        int fuelAt = cp.byteIdx("fuel_l") + 3, odoAt = cp.byteIdx("odo_km") + 3, odoLen = Math.max(1, cp.len("odo_km"));
        if (hasFuel && fuelAt >= 3 && fuelAt < byteLen) blk[fuelAt] = true;
        if (hasOdo && odoAt >= 3) {
            for (int i = odoAt; i < odoAt + odoLen && i < byteLen; i++) blk[i] = true;
        }
        return blk;
    }

    private static boolean isBlocked(boolean[] blk, int off, int width) {
        if (blk == null) return false;
        for (int i = off; i < off + width && i < blk.length; i++) {
            if (blk[i]) return true;
        }
        return false;
    }
}

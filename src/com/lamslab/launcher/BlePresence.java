package com.lamslab.launcher;

import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 2.1.78: đoán "có ai ngồi trong xe" từ các thiết bị BLE quanh xe. Java thuần (không android.*), test được.
 * Quan sát = (thời điểm, MAC băm, manufacturerId, kiểu payload, rssi, xe đang chạy?). Gom thành CỤM:
 * MAC xoay vòng (iPhone ~15 phút) được nối về cùng cụm nếu cùng manufacturer + kiểu, MAC mới xuất hiện ≤ 90 s sau khi MAC cũ biến mất,
 * rssi chênh ≤ 8 dB. Cụm "trong xe" = trung vị rssi ≥ −75, có mặt ≥ 10 phút trong lúc xe chạy, phủ ≥ 70% số lần quét.
 * Chỉ giữ trong RAM của chuyến; không lưu MAC thật.
 */
public final class BlePresence {
    public static final int MIN_RSSI = -75;
    public static final long MIN_MS = 10 * 60000L;
    public static final double MIN_COVER = 0.70;
    public static final long ROTATE_MS = 90000L;
    public static final int ROTATE_DB = 8;
    public static final double MOVING_KMH = 20;
    public static final int APPLE = 0x004C;
    private static final int RING = 60;
    private static final int STALE_ROUNDS = 20;   // cụm không thấy 20 lần quét (~10 phút) thì bỏ

    public static final class Result { public int inCar, strangers; }

    /** Một dòng cho trang chẩn đoán / "Thiết bị của nhà". */
    public static final class Dev {
        public String id4, stable, name = "";
        public int mfr, kind, rssi, minutes;
        public boolean inCar, family, ignored, canMark;
        public boolean car, canCar;   // car = đã xác nhận "của xe"; canCar = có MAC cố định hoặc tên dùng được
    }

    private static final class Cluster {
        int mfr, kind;
        final Set<String> macs = new HashSet<String>();
        final Set<String> stables = new HashSet<String>();
        String lastMac = "";
        long lastSeen;
        int lastRssi;
        int lastRound = -1;          // chỉ số lần quét (kể cả đang chạy dở) mà cụm xuất hiện gần nhất
        int roundMax = -127;         // rssi mạnh nhất trong lần quét đang chạy dở
        int firstMovRound, lastMovRound, seenRounds;
        long firstMovAt = -1, lastMovAt = -1;
        final int[] ring = new int[RING];
        int n;
        boolean ignored;
        String name = "";
    }

    private final List<Cluster> clusters = new ArrayList<Cluster>();
    private final Map<String, Cluster> byMac = new HashMap<String, Cluster>();
    private final Set<String> family = new HashSet<String>();    // băm cố định của thiết bị "của nhà"
    private final Set<String> ignoredStable = new HashSet<String>();
    private final Set<String> carStable = new HashSet<String>();   // thiết bị bác tài xác nhận "của xe" (băm cố định)
    private final Set<String> carNames = new HashSet<String>();    // tên quảng bá (chữ thường) của thiết bị xe có MAC xoay
    private int round;           // lần quét đang chạy dở
    private int movingRounds;    // số lần quét xong trong lúc xe chạy

    /** Danh sách băm cố định (stableHash) của thiết bị nhà: máy gia đình đã ghép, đồng hồ/tai nghe bác tài đánh dấu. */
    public void setFamily(Set<String> stableHashes) { family.clear(); if (stableHashes != null) family.addAll(stableHashes); }
    /** 2.1.78: thiết bị "của xe" đã xác nhận (băm cố định + tên quảng bá): loại hẳn khỏi đếm người lạ. */
    public void setCar(Set<String> stableHashes, Set<String> names) {
        carStable.clear(); carNames.clear();
        if (stableHashes != null) carStable.addAll(stableHashes);
        if (names != null) for (String n : names) if (usableName(n)) carNames.add(n.trim().toLowerCase(java.util.Locale.ROOT));
    }

    /** Tên quảng bá dùng để khớp thiết bị xe khi MAC đổi: không rỗng và không giống tên điện thoại/đồng hồ cá nhân. */
    public static boolean usableName(String n) {
        if (n == null) return false;
        String t = n.trim().toLowerCase(java.util.Locale.ROOT);
        if (t.length() < 3) return false;
        if (t.contains("'s") || t.contains("\u2019s")) return false;
        String[] personal = {"iphone", "ipad", "galaxy", "phone", "pixel", "redmi", "xiaomi", "oppo", "vivo", "realme", "watch", "buds", "airpods", "macbook", "mi band", "band", "oneplus", "nokia", "huawei", "honor", "sm-", "laptop"};
        for (String w : personal) if (t.contains(w)) return false;
        return true;
    }

    /** Số người lạ tối thiểu để coi là có khách: chủ xe đã nhận máy qua BT ghép mà iPhone MAC xoay vẫn bị tính 1 → trừ 1. */
    public static int guestNeeded(boolean lamOnBoard) { return lamOnBoard ? 2 : 1; }

    /** Thiết bị gắn liền xe (cục OBD BLE…): loại khỏi kết quả hoàn toàn. */
    public void ignoreStable(String stable) { if (stable != null && stable.length() > 0) ignoredStable.add(stable); }

    public void clear() { clusters.clear(); byMac.clear(); round = 0; movingRounds = 0; }

    public void observe(long t, String mac, int mfr, int kind, int rssi, boolean moving) { observe(t, mac, null, mfr, kind, rssi, moving, false); }

    /** mac: băm có salt theo chuyến; stable: băm không salt (có thể null); ignore: thiết bị chắc chắn gắn với xe. */
    public void observe(long t, String mac, String stable, int mfr, int kind, int rssi, boolean moving, boolean ignore) { observe(t, mac, stable, mfr, kind, rssi, moving, ignore, null); }

    public void observe(long t, String mac, String stable, int mfr, int kind, int rssi, boolean moving, boolean ignore, String name) {
        if (!moving || mac == null) return;   // chỉ tính lúc xe chạy
        Cluster c = byMac.get(mac);
        if (c == null) {
            Cluster best = null; int bestDiff = 1000;
            for (Cluster k : clusters) {   // MAC mới: thử nối với cụm vừa biến mất (xoay MAC)
                if (k.mfr != mfr || k.kind != kind || k.lastRound >= round) continue;
                if (t - k.lastSeen > ROTATE_MS || t < k.lastSeen) continue;
                int diff = Math.abs(rssi - k.lastRssi);
                if (diff > ROTATE_DB || diff >= bestDiff) continue;
                best = k; bestDiff = diff;
            }
            if (best == null) { best = new Cluster(); best.mfr = mfr; best.kind = kind; clusters.add(best); }
            c = best;
            c.macs.add(mac);
            byMac.put(mac, c);
        }
        if (stable != null) c.stables.add(stable);
        if (ignore) c.ignored = true;
        if (name != null && name.trim().length() > 0) c.name = name.trim();
        c.lastMac = mac; c.lastSeen = t; c.lastRssi = rssi; c.lastRound = round;
        if (rssi > c.roundMax) c.roundMax = rssi;
    }

    /** Hết một lần quét 5 s. moving = xe có chạy ≥ 20 km/h trong lần quét này. */
    public void scanDone(long t, boolean moving) {
        if (!moving) { for (Cluster c : clusters) c.roundMax = -127; return; }
        movingRounds++;
        for (Cluster c : clusters) {
            if (c.lastRound != round) continue;
            c.seenRounds++;
            if (c.firstMovAt < 0) { c.firstMovAt = t; c.firstMovRound = movingRounds; }
            c.lastMovAt = t; c.lastMovRound = movingRounds;
            c.ring[c.n % RING] = c.roundMax; c.n++;
            c.roundMax = -127;
        }
        round++;
        Iterator<Cluster> it = clusters.iterator();
        while (it.hasNext()) {   // dọn cụm lâu không thấy
            Cluster c = it.next();
            if (c.lastMovRound > 0 && movingRounds - c.lastMovRound > STALE_ROUNDS || c.lastMovRound == 0 && c.lastRound < round - STALE_ROUNDS) {
                for (String m : c.macs) byMac.remove(m);
                it.remove();
            }
        }
    }

    private static int median(Cluster c) {
        int cnt = Math.min(c.n, RING);
        if (cnt == 0) return -127;
        int[] a = new int[cnt];
        for (int i = 0; i < cnt; i++) a[i] = c.ring[i];
        java.util.Arrays.sort(a);
        return a[cnt / 2];
    }

    private boolean isFamily(Cluster c) { for (String s : c.stables) if (family.contains(s)) return true; return false; }
    private boolean isCar(Cluster c) {
        for (String s : c.stables) if (carStable.contains(s)) return true;
        return c.name.length() > 0 && carNames.contains(c.name.toLowerCase(java.util.Locale.ROOT));
    }
    private boolean isIgnored(Cluster c) { if (c.ignored || isCar(c)) return true; for (String s : c.stables) if (ignoredStable.contains(s)) return true; return false; }

    private boolean qualifies(Cluster c) {
        if (c.firstMovAt < 0) return false;
        if (c.lastMovAt - c.firstMovAt < MIN_MS) return false;
        if (movingRounds - c.lastMovRound > 2) return false;   // vừa biến mất
        int span = movingRounds - c.firstMovRound + 1;
        if (span <= 0 || (double) c.seenRounds / span < MIN_COVER) return false;
        return median(c) >= MIN_RSSI;
    }

    public Result result() {
        Result r = new Result();
        for (Cluster c : clusters) {
            if (isIgnored(c) || !qualifies(c)) continue;
            r.inCar++;
            if (!isFamily(c)) r.strangers++;
        }
        return r;
    }

    /** Thiết bị đang thấy (≤ 10 phút gần đây), mạnh nhất trước. */
    public List<Dev> snapshot() {
        List<Dev> out = new ArrayList<Dev>();
        for (Cluster c : clusters) {
            if (c.lastRound < round - 20 && c.lastMovRound > 0 && movingRounds - c.lastMovRound > 20) continue;
            Dev d = new Dev();
            d.id4 = c.lastMac.length() >= 4 ? c.lastMac.substring(c.lastMac.length() - 4) : c.lastMac;
            d.stable = c.stables.size() == 1 ? c.stables.iterator().next() : "";
            d.mfr = c.mfr; d.kind = c.kind; d.rssi = c.n > 0 ? median(c) : c.lastRssi;
            d.minutes = c.firstMovAt < 0 ? 0 : (int) ((c.lastMovAt - c.firstMovAt) / 60000L);
            d.inCar = !isIgnored(c) && qualifies(c);
            d.family = isFamily(c); d.ignored = isIgnored(c); d.name = c.name; d.car = isCar(c);
            d.canCar = d.stable.length() > 0 && c.macs.size() == 1 || usableName(c.name);
            d.canMark = c.macs.size() == 1 && c.mfr != APPLE && d.stable.length() > 0;   // chỉ MAC không xoay
            out.add(d);
        }
        Collections.sort(out, new Comparator<Dev>() { public int compare(Dev a, Dev b) { return b.rssi - a.rssi; } });
        return out;
    }

    // ---- băm ----
    public static String hash(String salt, String mac) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] h = md.digest(((salt == null ? "" : salt) + "|" + (mac == null ? "" : mac.toUpperCase(java.util.Locale.ROOT))).getBytes("UTF-8"));
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < 8; i++) sb.append(String.format("%02x", h[i] & 0xFF));
            return sb.toString();
        } catch (Exception e) { return ""; }
    }

    /** Băm cố định (không salt chuyến) – chỉ dùng cho thiết bị nhà có MAC công khai cố định. */
    public static String stableHash(String mac) { return hash("lams-home", mac); }
}

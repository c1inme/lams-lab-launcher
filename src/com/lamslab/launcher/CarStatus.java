package com.lamslab.launcher;

import android.content.SharedPreferences;
import android.location.Location;

import java.util.Calendar;
import java.util.Locale;

/**
 * Tình trạng xe: số km ước tính bằng GPS, nhắc thay dầu theo km, hạn đăng kiểm và bảo hiểm.
 * Không đọc được đồng hồ công-tơ-mét của xe (cần OBD), nên số km = số người dùng nhập + quãng đường GPS đếm được.
 */
public final class CarStatus {
    private final SharedPreferences p;
    private double lastLat = Double.NaN, lastLon = Double.NaN;
    private long lastTime;
    private long unsavedMeters;
    private long lastSave;

    static final int OIL_WARN_KM = 300;    // báo trước khi còn 300 km
    static final int DATE_WARN_DAYS = 15;  // báo trước 15 ngày

    private final OdoAnchor anchor = new OdoAnchor();

    CarStatus(SharedPreferences prefs) {
        p = prefs;
        if (p.contains("obd31_base")) {
            anchor.anchored = true;
            anchor.base = p.getLong("obd31_base", 0);
            anchor.odoAt = p.getLong("odo_at_obd31", 0);
            anchor.lastSeen = p.getLong("obd31_last", -1);
        }
        if (p.contains("last_lat")) {
            lastLat = Double.longBitsToDouble(p.getLong("last_lat", 0));
            lastLon = Double.longBitsToDouble(p.getLong("last_lon", 0));
            lastTime = p.getLong("last_fix_t", 0);
        }
    }

    // ── số km

    /** Gọi với mỗi điểm GPS mới. Bỏ nhiễu khi đứng yên, bù quãng đường khi mất tín hiệu / app chạy nền. */
    void onLocation(Location l) {
        if (l.hasAccuracy() && l.getAccuracy() > 60) return;
        long t = l.getTime() > 0 ? l.getTime() : System.currentTimeMillis();
        if (!Double.isNaN(lastLat)) {
            float[] d = new float[1];
            Location.distanceBetween(lastLat, lastLon, l.getLatitude(), l.getLongitude(), d);
            long dt = Math.max(1, (t - lastTime) / 1000);
            float meters = d[0];
            if (meters / dt > 70f && dt < 600) return;            // nhảy điểm bất thường (>250 km/h)
            boolean moving = l.hasSpeed() && l.getSpeed() > 0.8f;
            if (dt <= 60) {
                if (meters >= 12 || (moving && meters >= 3)) add((long) meters);
                else return;                                     // đứng yên: giữ điểm cũ để không cộng nhiễu
            } else if (meters > 200) {
                add((long) (meters * 1.2f));                     // mất dấu một lúc: đường thẳng × 1,2 ≈ đường thật
            }
        }
        lastLat = l.getLatitude();
        lastLon = l.getLongitude();
        lastTime = t;
        if (System.currentTimeMillis() - lastSave > 30000) save();
    }

    private void add(long m) { unsavedMeters += m; }

    void save() {
        lastSave = System.currentTimeMillis();
        SharedPreferences.Editor e = p.edit();
        if (unsavedMeters > 0) {
            e.putLong("gps_m", p.getLong("gps_m", 0) + unsavedMeters);
            unsavedMeters = 0;
        }
        if (!Double.isNaN(lastLat)) {
            e.putLong("last_lat", Double.doubleToLongBits(lastLat));
            e.putLong("last_lon", Double.doubleToLongBits(lastLon));
            e.putLong("last_fix_t", lastTime);
        }
        e.apply();
    }

    boolean hasOdo() { return p.contains("odo_base"); }

    /** Số km ước tính hiện tại. */
    long odo() {
        return p.getLong("odo_base", 0) + (p.getLong("gps_m", 0) + unsavedMeters) / 1000;
    }

    /** PID 31 mới từ OBD: đồng bộ số km (chính xác hơn GPS, chạy cả trong hầm). */
    void onObd31(double v) {
        long was = anchor.lastSeen;
        long r = anchor.onPid31(v, hasOdo(), odo());
        SharedPreferences.Editor e = p.edit();
        if (anchor.lastSeen != was) e.putLong("obd31_last", anchor.lastSeen);
        if (anchor.anchored) { e.putLong("obd31_base", anchor.base).putLong("odo_at_obd31", anchor.odoAt); }
        if (r >= 0) {
            unsavedMeters = 0;
            e.putLong("odo_base", r).putLong("gps_m", 0).putString("odo_src", "obd").putLong("odo_obd_t", System.currentTimeMillis());
        }
        e.apply();
    }

    /**
     * Odo thật từ cụm đồng hồ (2.1.21). Trả true nếu nhận (qua kiểm hợp lý), false nếu từ chối (giữ nguồn cũ).
     */
    boolean onClusterOdo(long km) {
        long last = p.getLong("odo_cluster_km", -1);
        if (!ClusterOdo.accept(km, anchor.lastSeen, last)) {
            // nhảy >500 km (vd xe chạy lúc box tắt): nhận nếu 2 lần đọc liên tiếp khớp nhau (±5 km) và không giảm
            long pend = p.getLong("odo_cluster_pending", -1);
            boolean confirm = last >= 0 && km > last && ClusterOdo.accept(km, anchor.lastSeen, -1) && pend > 0 && Math.abs(km - pend) <= 5;
            if (!confirm) { p.edit().putLong("odo_cluster_pending", km).apply(); return false; }
        }
        p.edit().remove("odo_cluster_pending").apply();
        unsavedMeters = 0;
        anchor.reanchor(km);
        SharedPreferences.Editor e = p.edit();
        e.putLong("odo_base", km).putLong("gps_m", 0).putString("odo_src", "cluster")
                .putLong("odo_obd_t", System.currentTimeMillis()).putLong("odo_cluster_km", km);
        if (anchor.anchored) e.putLong("obd31_base", anchor.base).putLong("odo_at_obd31", anchor.odoAt);
        e.apply();
        return true;
    }

    boolean hasObd31() { return anchor.lastSeen >= 0; }

    /** Nút "Lấy số km từ OBD": đặt odo = PID 31 (km từ lúc xoá lỗi, có thể = km thật). */
    void odoFromObd31() { if (anchor.lastSeen >= 0) { setOdo(anchor.lastSeen); p.edit().putString("odo_src", "obd").putLong("odo_obd_t", System.currentTimeMillis()).apply(); } }

    /** "cluster" (đọc cụm đồng hồ ≤10 phút) | "obd" (vừa đồng bộ ≤10 phút) | "gps" | "manual" | "none". */
    String odoSrc() {
        if (!hasOdo()) return "none";
        if ("cluster".equals(p.getString("odo_src", "")) && System.currentTimeMillis() - p.getLong("odo_obd_t", 0) < 600000) return "cluster";
        if ("obd".equals(p.getString("odo_src", "")) && System.currentTimeMillis() - p.getLong("odo_obd_t", 0) < 600000) return "obd";
        return p.getLong("gps_m", 0) + unsavedMeters >= 1000 ? "gps" : "manual";
    }

    long odoSyncTime() { return p.getLong("odo_obd_t", 0); }

    /** Km đã đi hôm nay (reset 0h); -1 nếu chưa có số km. */
    long todayKm() {
        if (!hasOdo()) return -1;
        String key = new java.text.SimpleDateFormat("yyyyMMdd", Locale.US).format(new java.util.Date());
        if (!key.equals(p.getString("day_key", ""))) p.edit().putString("day_key", key).putLong("day_odo", odo()).apply();
        return Math.max(0, odo() - p.getLong("day_odo", odo()));
    }

    String carName() { return p.getString("car_name", "Xe của tôi"); }
    void setCarName(String n) { p.edit().putString("car_name", n).apply(); }

    // ── bảo dưỡng định kỳ (mốc theo chu kỳ, mặc định 10.000 km)

    int svcInterval() { return Math.max(1000, p.getInt("svc_interval", 10000)); }
    void setSvcInterval(int km) { p.edit().putInt("svc_interval", km).apply(); }
    /** Mốc đã làm gần nhất (bội của chu kỳ) hoặc -1. */
    long svcLast() { return p.getLong("svc_last", -1); }
    void serviceDoneNow() {
        long iv = svcInterval();
        p.edit().putLong("svc_last", Math.max(iv, Math.round(odo() / (double) iv) * iv)).apply();
    }
    long svcNext() {
        long iv = svcInterval();
        return svcLast() >= 0 ? svcLast() + iv : (odo() / iv + 1) * iv;
    }
    long svcRemaining() { return svcNext() - odo(); }

    /** Hạng mục theo cấp mốc: bội 4 → 40k, bội 2 → 20k, còn lại 10k. */
    static String svcItems(long next, int interval) {
        long n = Math.max(1, next / Math.max(1, interval));
        String s = "Dầu + lọc dầu, kiểm tra tổng quát, đảo lốp";
        if (n % 2 == 0) s += "; lọc gió động cơ, lọc gió điều hoà";
        if (n % 4 == 0) s += "; nước làm mát, dầu phanh, bugi";
        return s;
    }

    /** Nhập lại số km trên đồng hồ xe. */
    void setOdo(long km) {
        unsavedMeters = 0;
        anchor.reanchor(km);
        SharedPreferences.Editor e0 = p.edit().putString("odo_src", "manual");
        if (anchor.anchored) e0.putLong("obd31_base", anchor.base).putLong("odo_at_obd31", anchor.odoAt);
        e0.apply();
        p.edit().putLong("odo_base", km).putLong("gps_m", 0).apply();
        if (!p.contains("oil_last")) p.edit().putLong("oil_last", km).apply();
    }

    // ── thay dầu

    int oilInterval() { return p.getInt("oil_interval", 5000); }
    void setOilInterval(int km) { p.edit().putInt("oil_interval", km).apply(); }
    long oilLast() { return p.getLong("oil_last", odo()); }
    void oilChangedNow() { p.edit().putLong("oil_last", odo()).apply(); }
    void setOilLast(long km) { p.edit().putLong("oil_last", km).apply(); }
    long oilRemaining() { return oilLast() + oilInterval() - odo(); }

    // ── lọc gió / đảo lốp (2.1.26): mốc lần làm trước; lần đầu thấy odo thì lấy odo hiện tại làm mốc
    void ensureMaintInit() {
        if (!hasOdo()) return;
        SharedPreferences.Editor e = null;
        if (!p.contains("air_last")) { e = p.edit(); e.putLong("air_last", odo()); }
        if (!p.contains("tire_last")) { if (e == null) e = p.edit(); e.putLong("tire_last", odo()); }
        if (e != null) e.apply();
    }
    long airNext() { return p.contains("air_last") ? p.getLong("air_last", 0) + CarInsights.AIR_KM : -1; }
    long tireNext() { return p.contains("tire_last") ? p.getLong("tire_last", 0) + CarInsights.TIRE_KM : -1; }
    void airDoneNow() { p.edit().putLong("air_last", odo()).apply(); }
    void tireDoneNow() { p.edit().putLong("tire_last", odo()).apply(); }
    /** Hạng mục tới hạn theo odo hiện tại (thay dầu, bảo dưỡng định kỳ, lọc gió, đảo lốp). */
    java.util.List<String> maintDue() {
        return CarInsights.maintDue(odo(), p.contains("oil_last") ? oilLast() + oilInterval() : -1, svcNext(), airNext(), tireNext());
    }

    // ── hạn giấy tờ (lưu dạng yyyymmdd)

    int date(String key) { return p.getInt(key, 0); }
    void setDate(String key, int y, int m, int d) { p.edit().putInt(key, y * 10000 + (m + 1) * 100 + d).apply(); }

    static int daysUntil(int ymd) {
        if (ymd == 0) return Integer.MAX_VALUE;
        Calendar now = Calendar.getInstance();
        Calendar c = Calendar.getInstance();
        c.set(ymd / 10000, (ymd / 100) % 100 - 1, ymd % 100, now.get(Calendar.HOUR_OF_DAY), now.get(Calendar.MINUTE));
        return (int) Math.round((c.getTimeInMillis() - now.getTimeInMillis()) / 86400000.0);
    }

    static String fmtDate(int ymd) {
        if (ymd == 0) return "Chưa đặt";
        return String.format(Locale.US, "%02d/%02d/%d", ymd % 100, (ymd / 100) % 100, ymd / 10000);
    }

    static String fmtKm(long km) {
        String s = String.valueOf(Math.abs(km));
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < s.length(); i++) {
            if (i > 0 && (s.length() - i) % 3 == 0) b.append('.');
            b.append(s.charAt(i));
        }
        return (km < 0 ? "-" : "") + b;
    }

    /** Lời nhắc quan trọng nhất (null nếu chưa có gì đến hạn). */
    String dueMessage() {
        if (hasOdo()) {
            long sr = svcRemaining();
            if (sr <= 0) return "Quá hạn bảo dưỡng định kỳ " + fmtKm(-sr) + " km";
            long r = oilRemaining();
            if (r <= 0) return "Quá hạn thay dầu " + fmtKm(-r) + " km";
            if (r <= OIL_WARN_KM) return "Sắp thay dầu · còn " + fmtKm(r) + " km";
        }
        String[] keys = {"dangkiem", "baohiem"};
        String[] names = {"đăng kiểm", "bảo hiểm"};
        for (int i = 0; i < 2; i++) {
            int d = daysUntil(date(keys[i]));
            if (d == Integer.MAX_VALUE) continue;
            if (d < 0) return "Quá hạn " + names[i] + " " + (-d) + " ngày";
            if (d <= DATE_WARN_DAYS) return "Sắp hết hạn " + names[i] + " · còn " + d + " ngày";
        }
        return null;
    }

    /** 2.1.87 (T01): câu nhắc 1 mục gần hạn nhất (hoặc đã quá hạn) trong cửa sổ cảnh báo để nối vào tóm tắt cuối chuyến; null nếu chưa tới cửa sổ. */
    String upcomingLine() {
        String best = null;
        double bestRatio = Double.POSITIVE_INFINITY;
        if (hasOdo()) {
            long cur = odo();
            long[] rems = {
                oilRemaining(),
                svcRemaining(),
                airNext() > 0 ? airNext() - cur : Long.MAX_VALUE,
                tireNext() > 0 ? tireNext() - cur : Long.MAX_VALUE
            };
            String[] names = {"thay dầu", "bảo dưỡng định kỳ", "thay lọc gió", "đảo lốp"};
            for (int i = 0; i < rems.length; i++) {
                long r = rems[i];
                if (r == Long.MAX_VALUE || r > OIL_WARN_KM) continue;
                double ratio = r / (double) OIL_WARN_KM;
                if (ratio < bestRatio) {
                    bestRatio = ratio;
                    if (r < 0) best = "Đã quá hạn " + names[i] + " " + (-r) + " cây số.";
                    else if (r == 0) best = "Đã tới hạn " + names[i] + ".";
                    else best = "Còn " + r + " cây số nữa tới hạn " + names[i] + ".";
                }
            }
        }
        String[] keys = {"dangkiem", "baohiem"};
        String[] names = {"đăng kiểm", "bảo hiểm"};
        for (int i = 0; i < 2; i++) {
            int d = daysUntil(date(keys[i]));
            if (d == Integer.MAX_VALUE || d > DATE_WARN_DAYS) continue;
            double ratio = d / (double) DATE_WARN_DAYS;
            if (ratio < bestRatio) {
                bestRatio = ratio;
                if (d < 0) best = "Đã quá hạn " + names[i] + " " + (-d) + " ngày.";
                else if (d == 0) best = "Hôm nay hết hạn " + names[i] + ".";
                else best = "Còn " + d + " ngày hết hạn " + names[i] + ".";
            }
        }
        return best;
    }
}

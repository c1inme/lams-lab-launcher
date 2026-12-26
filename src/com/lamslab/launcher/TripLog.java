package com.lamslab.launcher;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * 2.1.79: Nhật ký hành trình OBD cục bộ (Java thuần, không phụ thuộc android.*).
 * Bắt đầu chuyến khi nổ máy hoặc tốc độ > 0; kết thúc khi tắt máy (ciOnStop).
 * Tích phân quãng đường từ tốc độ OBD; bỏ chuyến < 0,3 km; giữ tối đa 30 chuyến gần nhất dạng JSON.
 */
public final class TripLog {
    public static final int MAX_TRIPS = 30;
    public static final double MIN_KM = 0.3;
    public static final long MAX_GAP_MS = 5000;
    public static final double MOVING_KMH = 1.0;
    public static final double ENGINE_ON_RPM = 300.0;

    public static final class Trip {
        public long startMs;
        public long endMs;
        public double km;
        public double avgKmh;
        public double maxKmh;
        public double avgL100 = Double.NaN;
        public int moveSec;
        public int idleSec;
        public int score = -1;      // 2.1.80 (T02): -1 = chưa chấm (< 1 km hoặc dữ liệu cũ)
        public int harshAcc = 0;
        public int harshBrk = 0;
        public int overSec = 0;
        public int rpmHiSec = 0;
        public String driver = "";

        public int totalSec() {
            int sum = moveSec + idleSec;
            if (sum > 0) return sum;
            return endMs > startMs ? (int) Math.round((endMs - startMs) / 1000.0) : 0;
        }
    }

    private final List<Trip> trips = new ArrayList<Trip>();

    private boolean active = false;
    private long startMs = -1;
    private long prevMs = -1;
    private double km = 0;
    private double maxKmh = 0;
    private double liters = 0;
    private boolean hasFuel = false;
    private long moveMs = 0;
    private long idleMs = 0;

    public boolean isActive() { return active; }
    public double currentKm() { return active ? km : 0; }
    public int size() { return trips.size(); }

    /** Danh sách chuyến đã lưu (mới nhất trước). */
    public List<Trip> list() { return new ArrayList<Trip>(trips); }

    /** Gọi khi nhận sự kiện nổ máy (ciOnStart). Nếu chuyến đã bắt đầu (do tốc độ > 0 trước đó) thì giữ nguyên. */
    public void onStart(long nowMs) {
        if (!active) begin(nowMs);
    }

    private void begin(long nowMs) {
        active = true;
        startMs = nowMs;
        prevMs = nowMs;
        km = 0;
        maxKmh = 0;
        liters = 0;
        hasFuel = false;
        moveMs = 0;
        idleMs = 0;
    }

    /**
     * Nạp mẫu OBD theo từng nhịp dữ liệu.
     * @param nowMs thời gian thực (epoch ms)
     * @param kmh tốc độ OBD (PID 0x0D), NaN nếu không có
     * @param rpm vòng tua (PID 0x0C), NaN nếu không có
     * @param lph tiêu hao tức thời L/h (ObdData.fuelLph), NaN nếu không có
     */
    public void onTick(long nowMs, double kmh, double rpm, double lph) {
        boolean moving = !Double.isNaN(kmh) && kmh > 0;
        boolean engineOn = !Double.isNaN(rpm) && rpm >= ENGINE_ON_RPM;
        if (!active) {
            if (!moving && !engineOn) return;
            begin(nowMs);
            if (moving && kmh > maxKmh) maxKmh = kmh;
            return;
        }
        if (!Double.isNaN(kmh) && kmh > maxKmh) maxKmh = kmh;
        if (prevMs >= 0 && nowMs > prevMs) {
            long dt = nowMs - prevMs;
            if (dt <= MAX_GAP_MS) {
                if (!Double.isNaN(kmh) && kmh >= 0) {
                    km += kmh * dt / 3600000.0;
                    if (kmh >= MOVING_KMH) moveMs += dt;
                    else idleMs += dt;
                } else {
                    idleMs += dt;
                }
                if (!Double.isNaN(lph) && lph >= 0 && lph < 200) {
                    liters += lph * dt / 3600000.0;
                    hasFuel = true;
                }
            }
        }
        prevMs = nowMs;
    }

    /**
     * Gọi khi tắt máy (ciOnStop). Trả về Trip đã lưu, hoặc null nếu không có chuyến đang chạy / chuyến < 0,3 km.
     */
    public Trip onStop(long nowMs) {
        if (!active) return null;
        active = false;
        if (km < MIN_KM) return null;
        Trip t = new Trip();
        t.startMs = startMs;
        t.endMs = Math.max(nowMs, startMs);
        t.km = km;
        long totMs = moveMs + idleMs;
        t.avgKmh = totMs > 0 ? (km * 3600000.0 / totMs) : 0.0;
        t.maxKmh = maxKmh;
        t.avgL100 = (hasFuel && liters > 0) ? (liters * 100.0 / km) : Double.NaN;
        t.moveSec = (int) Math.round(moveMs / 1000.0);
        t.idleSec = (int) Math.round(idleMs / 1000.0);
        trips.add(0, t);
        while (trips.size() > MAX_TRIPS) trips.remove(trips.size() - 1);
        return t;
    }

    /** Xuất danh sách chuyến dạng mảng JSON gọn để lưu vào prefs "trip_log". */
    public String toJson() {
        StringBuilder sb = new StringBuilder();
        sb.append('[');
        for (int i = 0; i < trips.size(); i++) {
            if (i > 0) sb.append(',');
            Trip t = trips.get(i);
            sb.append("{\"startMs\":").append(t.startMs)
              .append(",\"endMs\":").append(t.endMs)
              .append(",\"km\":").append(fmtNum(t.km, 3))
              .append(",\"avgKmh\":").append(fmtNum(t.avgKmh, 1))
              .append(",\"maxKmh\":").append(fmtNum(t.maxKmh, 1))
              .append(",\"avgL100\":").append(Double.isNaN(t.avgL100) || Double.isInfinite(t.avgL100) ? "null" : fmtNum(t.avgL100, 2))
              .append(",\"moveSec\":").append(t.moveSec)
              .append(",\"idleSec\":").append(t.idleSec)
              .append(",\"score\":").append(t.score)
              .append(",\"harshAcc\":").append(t.harshAcc)
              .append(",\"harshBrk\":").append(t.harshBrk)
              .append(",\"overSec\":").append(t.overSec)
              .append(",\"rpmHiSec\":").append(t.rpmHiSec)
              .append(",\"driver\":\"").append(escJson(t.driver)).append('"')
              .append('}');
        }
        sb.append(']');
        return sb.toString();
    }

    private static String fmtNum(double v, int dec) {
        if (Double.isNaN(v) || Double.isInfinite(v)) return "0";
        return String.format(Locale.US, "%." + dec + "f", v);
    }

    /** Nạp từ JSON trong prefs "trip_log"; dữ liệu rỗng/lỗi trả về TripLog rỗng (không ném ngoại lệ). */
    public static TripLog fromJson(String json) {
        TripLog log = new TripLog();
        if (json == null) return log;
        String s = json.trim();
        if (s.length() < 2 || s.charAt(0) != '[') return log;
        int pos = 1, n = s.length();
        while (pos < n && log.trips.size() < MAX_TRIPS) {
            int o = s.indexOf('{', pos);
            if (o < 0) break;
            int c = findObjEnd(s, o + 1);
            if (c < 0) break;
            Trip t = parseObj(s.substring(o + 1, c));
            if (t != null && t.km >= MIN_KM && t.startMs > 0) log.trips.add(t);
            pos = c + 1;
        }
        return log;
    }

    private static int findObjEnd(String s, int from) {
        boolean inStr = false;
        boolean esc = false;
        for (int i = from; i < s.length(); i++) {
            char ch = s.charAt(i);
            if (esc) { esc = false; continue; }
            if (inStr) {
                if (ch == '\\') esc = true;
                else if (ch == '"') inStr = false;
            } else {
                if (ch == '"') inStr = true;
                else if (ch == '}') return i;
            }
        }
        return -1;
    }

    private static Trip parseObj(String body) {
        Trip t = new Trip();
        boolean hasKm = false;
        List<String> parts = splitFields(body);
        for (String p : parts) {
            int col = findColon(p);
            if (col <= 0) continue;
            String k = unquote(p.substring(0, col).trim());
            String v = p.substring(col + 1).trim();
            try {
                if ("startMs".equals(k)) t.startMs = Long.parseLong(v);
                else if ("endMs".equals(k)) t.endMs = Long.parseLong(v);
                else if ("km".equals(k)) { t.km = Double.parseDouble(v); hasKm = true; }
                else if ("avgKmh".equals(k)) t.avgKmh = Double.parseDouble(v);
                else if ("maxKmh".equals(k)) t.maxKmh = Double.parseDouble(v);
                else if ("avgL100".equals(k)) t.avgL100 = "null".equals(v) ? Double.NaN : Double.parseDouble(v);
                else if ("moveSec".equals(k)) t.moveSec = Integer.parseInt(v);
                else if ("idleSec".equals(k)) t.idleSec = Integer.parseInt(v);
                else if ("score".equals(k)) t.score = Integer.parseInt(v);
                else if ("harshAcc".equals(k)) t.harshAcc = Integer.parseInt(v);
                else if ("harshBrk".equals(k)) t.harshBrk = Integer.parseInt(v);
                else if ("overSec".equals(k)) t.overSec = Integer.parseInt(v);
                else if ("rpmHiSec".equals(k)) t.rpmHiSec = Integer.parseInt(v);
                else if ("driver".equals(k)) t.driver = "null".equals(v) ? "" : unescapeJson(unquote(v));
            } catch (NumberFormatException ignored) { }
        }
        return hasKm ? t : null;
    }

    private static List<String> splitFields(String body) {
        List<String> out = new ArrayList<String>();
        boolean inStr = false, esc = false;
        int start = 0;
        for (int i = 0; i < body.length(); i++) {
            char ch = body.charAt(i);
            if (esc) { esc = false; continue; }
            if (inStr) {
                if (ch == '\\') esc = true;
                else if (ch == '"') inStr = false;
            } else {
                if (ch == '"') inStr = true;
                else if (ch == ',') {
                    out.add(body.substring(start, i));
                    start = i + 1;
                }
            }
        }
        if (start <= body.length()) out.add(body.substring(start));
        return out;
    }

    private static int findColon(String p) {
        boolean inStr = false, esc = false;
        for (int i = 0; i < p.length(); i++) {
            char ch = p.charAt(i);
            if (esc) { esc = false; continue; }
            if (inStr) {
                if (ch == '\\') esc = true;
                else if (ch == '"') inStr = false;
            } else {
                if (ch == '"') inStr = true;
                else if (ch == ':') return i;
            }
        }
        return -1;
    }

    public static String escJson(String s) {
        if (s == null || s.length() == 0) return "";
        StringBuilder sb = new StringBuilder(s.length());
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '\\') sb.append("\\\\");
            else if (c == '"') sb.append("\\\"");
            else if (c == '\n' || c == '\r' || c == '\t') sb.append(' ');
            else if (c >= 32) sb.append(c);
        }
        return sb.toString();
    }

    private static String unescapeJson(String s) {
        if (s == null || s.indexOf('\\') < 0) return s == null ? "" : s;
        StringBuilder sb = new StringBuilder(s.length());
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '\\' && i + 1 < s.length()) {
                char nx = s.charAt(++i);
                if (nx == '"' || nx == '\\' || nx == '/') sb.append(nx);
                else if (nx == 'n') sb.append('\n');
                else if (nx == 'r') sb.append('\r');
                else if (nx == 't') sb.append('\t');
                else sb.append(nx);
            } else {
                sb.append(c);
            }
        }
        return sb.toString();
    }

    private static String unquote(String s) {
        if (s.length() >= 2 && s.charAt(0) == '"' && s.charAt(s.length() - 1) == '"') {
            return s.substring(1, s.length() - 1);
        }
        return s;
    }

    /** Định dạng thời lượng tiếng Việt gọn (ví dụ "45 giây", "12 phút", "1g 25p"). */
    public static String fmtDuration(int sec) {
        if (sec <= 0) return "0 giây";
        if (sec < 60) return sec + " giây";
        int m = sec / 60;
        if (m < 60) return m + " phút";
        int h = m / 60;
        int rm = m % 60;
        return rm > 0 ? (h + "g " + rm + "p") : (h + " giờ");
    }
}

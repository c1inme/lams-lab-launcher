package com.lamslab.launcher;

import java.util.ArrayList;
import java.util.Calendar;
import java.util.GregorianCalendar;
import java.util.List;
import java.util.TimeZone;

/**
 * 2.1.26 – tính năng từ dữ liệu xe (Java thuần, không android.*, có test). CHỈ ĐỌC xe: lớp này không tạo lệnh OBD nào.
 * Gồm: phát hiện nổ/tắt máy, ắc quy, nhắc ghế sau, cửa còn hở, đỗ nổ máy lâu, máy nguội, bảo dưỡng theo odo,
 * giờ mặt trời mọc/lặn + lớp cảm biến ánh sáng, điểm lái xe hàng tuần.
 */
public final class CarInsights {
    private CarInsights() {}

    // ---- Ngưỡng (theo design 05) ----
    public static final double RPM_ON = 400, STOP_VOLT = 13.0, STOP_HOLD_MS = 2000;
    public static final double CRANK_LOW_V = 9.6, RUN_LOW_V = 13.0, REST_LOW_V = 12.2;
    public static final long RUN_LOW_MS = 60000, STOP_SAMPLE_MS = 5000, CRANK_WIN_MS = 3000;
    public static final long IDLE_MS = 5 * 60000L;
    public static final double COLD_C = 60, COLD_RPM = 3000, COLD_LOAD = 70;
    public static final long COLD_HOLD_MS = 3000;
    public static final double BRAKE_KMH_S = 12, ACCEL_KMH_S = 10;
    public static final int HIST_MAX = 30, WEEKS_MAX = 8;
    public static final int AIR_KM = 15000, TIRE_KM = 10000;

    public static final String MSG_REAR = "Nhớ kiểm tra ghế sau nhé";
    public static final String MSG_BATT = "Ắc quy yếu, nên kiểm tra";
    public static final String MSG_COLD = "Máy còn nguội, đi nhẹ chân nhé";

    // ================= sự kiện trả về =================
    public static final class Event {
        /** "start" | "stop" | "say" | "batt" | "score" */
        public final String type;
        public final String text;
        public final double v;
        public Event(String type, String text, double v) { this.type = type; this.text = text; this.v = v; }
        @Override public String toString() { return type + ":" + text + ":" + v; }
    }

    /** Cờ thân xe lúc tắt máy / trong chuyến (Java thuần; Home dựng từ BodyState). */
    public static final class Body {
        public boolean driver, pass, rearRight, rearLeftMaybe, trunk, sunroof, hood;
        public boolean handbrake;   // 2.3.14: phanh tay đang kéo (BC03) – dùng nhận tắt máy nhanh
        public boolean rearOpen() { return rearRight || rearLeftMaybe; }
    }

    // ================= ắc quy: lịch sử =================
    public static final class Rec {
        public final long t; public final String kind; public final double v;
        public Rec(long t, String kind, double v) { this.t = t; this.kind = kind; this.v = v; }
    }

    public static final class History {
        public final List<Rec> recs = new ArrayList<Rec>();
        public void add(long t, String kind, double v) {
            recs.add(new Rec(t, kind, v));
            while (recs.size() > HIST_MAX) recs.remove(0);
        }
        /** n lần đề liền nhau gần nhất đều < ngưỡng. */
        public boolean lastCranksLow(int n, double thr) {
            int c = 0;
            for (int i = recs.size() - 1; i >= 0 && c < n; i--) {
                Rec r = recs.get(i);
                if (!"crank".equals(r.kind)) continue;
                if (!(r.v < thr)) return false;
                c++;
            }
            return c >= n;
        }
        /** n lần đề liền nhau gần nhất giảm dần (mỗi lần thấp hơn lần trước) và tổng sụt ≥ minDrop V. */
        public boolean cranksFalling(int n, double minDrop) {
            double[] v = new double[n];
            int c = 0;
            for (int i = recs.size() - 1; i >= 0 && c < n; i--) {
                Rec r = recs.get(i);
                if ("crank".equals(r.kind)) v[n - 1 - c++] = r.v;
            }
            if (c < n) return false;
            for (int i = 1; i < n; i++) if (!(v[i] < v[i - 1])) return false;
            return v[0] - v[n - 1] >= minDrop;
        }
        public Rec last(String kind) {
            for (int i = recs.size() - 1; i >= 0; i--) if (recs.get(i).kind.equals(kind)) return recs.get(i);
            return null;
        }
        /** "t,kind,v;t,kind,v" */
        public String serialize() {
            StringBuilder sb = new StringBuilder();
            for (Rec r : recs) {
                if (sb.length() > 0) sb.append(';');
                sb.append(r.t).append(',').append(r.kind).append(',').append(String.format(java.util.Locale.US, "%.2f", r.v));
            }
            return sb.toString();
        }
        public static History parse(String s) {
            History h = new History();
            if (s == null || s.length() == 0) return h;
            for (String p : s.split(";")) {
                String[] f = p.split(",");
                if (f.length != 3) continue;
                try { h.add(Long.parseLong(f[0]), f[1], Double.parseDouble(f[2])); } catch (NumberFormatException ignore) { }
            }
            return h;
        }
    }

    // ================= điểm lái xe theo tuần =================
    public static final class Week {
        public final int monday;   // yyyymmdd của thứ Hai
        public int brakes, accels, idles;
        public double overSec;
        public Week(int monday) { this.monday = monday; }
        public int score() {
            double s = 100 - 3.0 * brakes - 2.0 * accels - 2.0 * idles - Math.floor(overSec / 10.0);
            return (int) Math.max(0, Math.min(100, Math.round(s)));
        }
        public String summary() {
            return "Tuần này " + score() + " điểm · " + brakes + " lần phanh gấp";
        }
    }

    public static final class Weeks {
        public final List<Week> list = new ArrayList<Week>();
        public Week current(long t) {
            int m = mondayOf(t);
            for (Week w : list) if (w.monday == m) return w;
            Week w = new Week(m);
            list.add(w);
            java.util.Collections.sort(list, new java.util.Comparator<Week>() {
                public int compare(Week a, Week b) { return a.monday - b.monday; }
            });
            while (list.size() > WEEKS_MAX) list.remove(0);
            return w;
        }
        /** "monday:brakes:accels:idles:overSec;…" */
        public String serialize() {
            StringBuilder sb = new StringBuilder();
            for (Week w : list) {
                if (sb.length() > 0) sb.append(';');
                sb.append(w.monday).append(':').append(w.brakes).append(':').append(w.accels).append(':').append(w.idles).append(':').append((long) w.overSec);
            }
            return sb.toString();
        }
        public static Weeks parse(String s) {
            Weeks ws = new Weeks();
            if (s == null || s.length() == 0) return ws;
            for (String p : s.split(";")) {
                String[] f = p.split(":");
                if (f.length != 5) continue;
                try {
                    Week w = new Week(Integer.parseInt(f[0]));
                    w.brakes = Integer.parseInt(f[1]); w.accels = Integer.parseInt(f[2]); w.idles = Integer.parseInt(f[3]);
                    w.overSec = Double.parseDouble(f[4]);
                    ws.list.add(w);
                } catch (NumberFormatException ignore) { }
            }
            while (ws.list.size() > WEEKS_MAX) ws.list.remove(0);
            return ws;
        }
    }

    /** yyyymmdd của thứ Hai (giờ máy) của tuần chứa thời điểm t. */
    public static int mondayOf(long t) {
        Calendar c = Calendar.getInstance();
        c.setTimeInMillis(t);
        int dow = c.get(Calendar.DAY_OF_WEEK);   // CN=1
        int back = dow == Calendar.SUNDAY ? 6 : dow - Calendar.MONDAY;
        c.add(Calendar.DAY_OF_MONTH, -back);
        return c.get(Calendar.YEAR) * 10000 + (c.get(Calendar.MONTH) + 1) * 100 + c.get(Calendar.DAY_OF_MONTH);
    }

    // ================= bảo dưỡng theo odo =================
    /** Danh sách hạng mục đã tới hạn (odo ≥ mốc). Mốc ≤ 0 = chưa đặt, bỏ qua. */
    public static List<String> maintDue(long odo, long oilNext, long svcNext, long airNext, long tireNext) {
        List<String> l = new ArrayList<String>();
        if (odo <= 0) return l;
        if (oilNext > 0 && odo >= oilNext) l.add("thay dầu");
        if (svcNext > 0 && odo >= svcNext) l.add("bảo dưỡng định kỳ");
        if (airNext > 0 && odo >= airNext) l.add("thay lọc gió");
        if (tireNext > 0 && odo >= tireNext) l.add("đảo lốp");
        return l;
    }

    public static String maintSpeech(List<String> due) {
        if (due == null || due.isEmpty()) return null;
        StringBuilder sb = new StringBuilder("Đã tới hạn ");
        for (int i = 0; i < due.size(); i++) { if (i > 0) sb.append(i == due.size() - 1 ? " và " : ", "); sb.append(due.get(i)); }
        return sb.toString();
    }

    /** Nói tối đa 1 lần mỗi ngày (ymd khác ngày đã nói gần nhất). */
    public static boolean oncePerDay(int lastSpokenYmd, int todayYmd) { return todayYmd != lastSpokenYmd; }

    // ================= vị trí đỗ =================
    public static boolean parkValid(double lat, double lng) {
        return !Double.isNaN(lat) && !Double.isNaN(lng) && Math.abs(lat) <= 90 && Math.abs(lng) <= 180 && !(lat == 0 && lng == 0);
    }

    // ================= mặt trời mọc/lặn (NOAA) =================
    public static final double HCM_LAT = 10.77, HCM_LON = 106.70;
    public static final double ZEN_OFFICIAL = 90.833, ZEN_CIVIL = 96.0;

    /** {phút mọc, phút lặn} theo giờ địa phương (tz giờ so với UTC); NaN nếu không mọc/lặn (cực). */
    public static double[] sunTimes(int year, int month, int day, double lat, double lon, double tzH, double zenithDeg) {
        GregorianCalendar g = new GregorianCalendar(TimeZone.getTimeZone("UTC"));
        g.clear();
        g.set(year, month - 1, day, 0, 0, 0);
        double jd0 = g.getTimeInMillis() / 86400000.0 + 2440587.5;   // JD lúc 00:00 UT
        double jd = jd0 + 0.5 - tzH / 24.0;                          // trưa địa phương
        double t = (jd - 2451545.0) / 36525.0;
        double l0 = mod(280.46646 + t * (36000.76983 + t * 0.0003032), 360);
        double m = 357.52911 + t * (35999.05029 - 0.0001537 * t);
        double e = 0.016708634 - t * (0.000042037 + 0.0000001267 * t);
        double mr = Math.toRadians(m);
        double c = Math.sin(mr) * (1.914602 - t * (0.004817 + 0.000014 * t)) + Math.sin(2 * mr) * (0.019993 - 0.000101 * t) + Math.sin(3 * mr) * 0.000289;
        double trueLong = l0 + c;
        double om = 125.04 - 1934.136 * t;
        double appLong = trueLong - 0.00569 - 0.00478 * Math.sin(Math.toRadians(om));
        double obl0 = 23 + (26 + (21.448 - t * (46.815 + t * (0.00059 - t * 0.001813))) / 60) / 60;
        double obl = obl0 + 0.00256 * Math.cos(Math.toRadians(om));
        double decl = Math.asin(Math.sin(Math.toRadians(obl)) * Math.sin(Math.toRadians(appLong)));
        double y = Math.tan(Math.toRadians(obl) / 2);
        y *= y;
        double l0r = Math.toRadians(l0);
        double eq = 4 * Math.toDegrees(y * Math.sin(2 * l0r) - 2 * e * Math.sin(mr) + 4 * e * y * Math.sin(mr) * Math.cos(2 * l0r)
                - 0.5 * y * y * Math.sin(4 * l0r) - 1.25 * e * e * Math.sin(2 * mr));
        double latr = Math.toRadians(lat);
        double cosH = Math.cos(Math.toRadians(zenithDeg)) / (Math.cos(latr) * Math.cos(decl)) - Math.tan(latr) * Math.tan(decl);
        if (cosH > 1 || cosH < -1) return new double[]{Double.NaN, Double.NaN};
        double ha = Math.toDegrees(Math.acos(cosH));
        double noon = 720 - 4 * lon - eq + tzH * 60;
        return new double[]{noon - 4 * ha, noon + 4 * ha};
    }

    private static double mod(double a, double b) { double r = a % b; return r < 0 ? r + b : r; }

    /** Ban ngày theo mặt trời (mốc hoàng hôn dân sự: từ rạng đông dân sự tới chạng vạng dân sự). Cực/lỗi → 6h–18h. */
    public static boolean isDayBySun(long nowMs, double lat, double lon, double tzH) {
        long local = nowMs + Math.round(tzH * 3600000.0);
        GregorianCalendar g = new GregorianCalendar(TimeZone.getTimeZone("UTC"));
        g.setTimeInMillis(local);
        int min = g.get(Calendar.HOUR_OF_DAY) * 60 + g.get(Calendar.MINUTE);
        double[] s = sunTimes(g.get(Calendar.YEAR), g.get(Calendar.MONTH) + 1, g.get(Calendar.DAY_OF_MONTH), lat, lon, tzH, ZEN_CIVIL);
        if (Double.isNaN(s[0])) return min >= 360 && min < 1080;
        return min >= s[0] && min < s[1];
    }

    // ================= lớp cảm biến ánh sáng có trễ =================
    /** Tối thật ban ngày → đêm sau 10 s; sáng lại → ngày sau 20 s. Ban đêm theo mặt trời thì luôn đêm. */
    public static final class LuxGate {
        public static final double DARK_LUX = 15, BRIGHT_LUX = 50;
        public static final long TO_NIGHT_MS = 10000, TO_DAY_MS = 20000;
        private boolean override = false;
        private long darkSince = -1, brightSince = -1;
        /** @return true = ngày. lux NaN = không có cảm biến. */
        public boolean update(long t, boolean sunDay, double lux) {
            if (Double.isNaN(lux) || !sunDay) { override = false; darkSince = -1; brightSince = -1; return sunDay; }
            boolean dark = lux < DARK_LUX, bright = lux >= BRIGHT_LUX;
            if (!override) {
                if (dark) { if (darkSince < 0) darkSince = t; if (t - darkSince >= TO_NIGHT_MS) { override = true; brightSince = -1; } }
                else darkSince = -1;
            } else {
                if (bright) { if (brightSince < 0) brightSince = t; if (t - brightSince >= TO_DAY_MS) { override = false; darkSince = -1; } }
                else brightSince = -1;
            }
            return !override;
        }
    }

    // ================= phiên: gom mọi luật theo từng nhịp dữ liệu =================
    public static final class Session {
        public boolean enRear = true, enOpen = true, enBatt = true, enIdle = true, enCold = true, enScore = true;
        public final History hist;
        public final Weeks weeks;

        private boolean known = false, running = false;
        private long stopCandSince = -1;
        private long tripStart = 0;
        // đệm điện áp 3 s trước
        private final ArrayList<double[]> vbuf = new ArrayList<double[]>();
        private boolean crankOpen = false;
        private long crankUntil = 0;
        private double crankMin = Double.NaN;
        // chạy
        private double runSum = 0; private int runN = 0;
        private long lowSince = -1; private boolean lowSaid = false;
        // dừng
        private long stoppedAt = -1; private boolean stopSampled = false;
        // chuyến
        private boolean rearSeen = false, coldSaid = false;
        private long coldSince = -1;
        // đỗ nổ máy
        private long idleSince = -1; private boolean idleSaid = false; private double idleMl = 0; private long idleLastT = 0;
        // điểm lái
        private long prevT = 0; private double prevKmh = Double.NaN; private long lastBrake = -100000, lastAccel = -100000;

        public Session(History h, Weeks w) { this.hist = h == null ? new History() : h; this.weeks = w == null ? new Weeks() : w; }

        public boolean isRunning() { return running; }

        /** 2.3.14: mất kết nối OBD lúc đang chạy mà xe đứng yên (thường là tắt khoá) → coi như tắt máy ngay. */
        public List<Event> linkLost(long t, double lastKmh, Body body) {
            List<Event> ev = new ArrayList<Event>();
            if (running && (Double.isNaN(lastKmh) || lastKmh < 3.0)) {
                running = false; stopCandSince = -1; stoppedAt = t; stopSampled = false;
                onStop(t, body, ev);
            }
            return ev;
        }
        public double idleMl() { return idleMl; }
        public boolean rearSeen() { return rearSeen; }

        /** Ngoài tick: nhắc bắt đầu chuyến mới (reset cờ). */
        private void tripReset(long t) {
            rearSeen = false; coldSaid = false; coldSince = -1;
            idleSince = -1; idleSaid = false; idleMl = 0;
            runSum = 0; runN = 0; lowSince = -1; lowSaid = false;
            prevKmh = Double.NaN; tripStart = t; stoppedAt = -1; stopSampled = false;
        }

        /**
         * @param volt ATRV (NaN nếu chưa có); coolant 0105; load 0104; fuelLph l/giờ (NaN nếu không biết);
         * @param over đang vượt tốc độ (cờ cảnh báo đỏ); body có thể null
         */
        public List<Event> onTick(long t, double rpm, double kmh, double volt, double coolant, double load, double fuelLph, boolean over, Body body) {
            List<Event> ev = new ArrayList<Event>();
            // đệm điện áp
            if (!Double.isNaN(volt)) {
                vbuf.add(new double[]{t, volt});
                while (!vbuf.isEmpty() && t - vbuf.get(0)[0] > CRANK_WIN_MS) vbuf.remove(0);
            }
            boolean rpmOn = !Double.isNaN(rpm) && rpm > RPM_ON;
            boolean rpmZero = Double.isNaN(rpm) || rpm <= 0;
            boolean spdZero = Double.isNaN(kmh) || kmh <= 0.5;
            boolean voltLow = Double.isNaN(volt) || volt < STOP_VOLT;
            // ---- nổ / tắt máy ----
            if (rpmOn) {
                stopCandSince = -1;
                if (!running) {
                    boolean fresh = known;   // lần đầu thấy máy đang nổ (kết nối giữa chuyến) → không có dữ liệu đề
                    running = true; known = true;
                    tripReset(t);
                    ev.add(new Event("start", "", 0));
                    if (fresh) {
                        double mn = Double.NaN;
                        for (double[] s : vbuf) if (Double.isNaN(mn) || s[1] < mn) mn = s[1];
                        crankMin = mn; crankOpen = true; crankUntil = t + CRANK_WIN_MS;
                    }
                }
            } else if (running && rpmZero && spdZero) {
                // Tắt máy nhận nhanh: ắc quy vừa tắt máy có thể còn >13 V cả phút nên không chờ voltLow quá lâu.
                // Máy 0/không trả lời + đứng yên: có điện áp thấp hoặc phanh tay kéo → 2 s; không thì 6 s (tránh nhầm lúc OBD chập chờn).
                boolean hb = body != null && body.handbrake;
                long hold = (voltLow || hb) ? (long) STOP_HOLD_MS : 6000L;
                if (stopCandSince < 0) stopCandSince = t;
                if (t - stopCandSince >= hold) {
                    running = false; stopCandSince = -1; stoppedAt = t; stopSampled = false;
                    onStop(t, body, ev);
                }
            } else if (!running && !known && (rpmZero || Double.isNaN(rpm)) ) {
                known = true;   // biết chắc xe đang tắt → lần nổ tới có dữ liệu đề
            } else if (!(rpmZero && spdZero && voltLow)) {
                stopCandSince = -1;
            }
            // ---- đáy điện áp khi đề ----
            if (crankOpen) {
                if (!Double.isNaN(volt) && (Double.isNaN(crankMin) || volt < crankMin)) crankMin = volt;
                if (t >= crankUntil) {
                    crankOpen = false;
                    if (!Double.isNaN(crankMin)) {
                        hist.add(t, "crank", crankMin);
                        ev.add(new Event("batt", "crank", crankMin));
                        if (enBatt && hist.lastCranksLow(3, CRANK_LOW_V)) ev.add(new Event("say", MSG_BATT, crankMin));
                    }
                }
            }
            if (running) {
                tickRunning(t, rpm, kmh, volt, coolant, load, fuelLph, over, body, ev);
            } else if (stoppedAt >= 0 && !stopSampled && t - stoppedAt >= STOP_SAMPLE_MS && !Double.isNaN(volt)) {
                stopSampled = true;
                hist.add(t, "stop", volt);
                ev.add(new Event("batt", "stop", volt));
                if (enBatt && volt < REST_LOW_V) ev.add(new Event("say", MSG_BATT, volt));
            }
            return ev;
        }

        private void tickRunning(long t, double rpm, double kmh, double volt, double coolant, double load, double fuelLph, boolean over, Body body, List<Event> ev) {
            // điện áp chạy
            if (!Double.isNaN(volt) && !crankOpen) {
                runSum += volt; runN++;
                if (volt < RUN_LOW_V) {
                    if (lowSince < 0) lowSince = t;
                    if (!lowSaid && t - lowSince >= RUN_LOW_MS) { lowSaid = true; if (enBatt) ev.add(new Event("say", MSG_BATT, volt)); }
                } else lowSince = -1;
            }
            // ghế sau
            if (body != null && body.rearOpen()) rearSeen = true;
            // máy nguội
            boolean cold = !Double.isNaN(coolant) && coolant < CarProfile.get().th("cold_c", COLD_C) && ((!Double.isNaN(rpm) && rpm > CarProfile.get().th("cold_rpm", COLD_RPM)) || (!Double.isNaN(load) && load > CarProfile.get().th("cold_load", COLD_LOAD)));
            if (cold) {
                if (coldSince < 0) coldSince = t;
                if (!coldSaid && t - coldSince >= COLD_HOLD_MS) { coldSaid = true; if (enCold) ev.add(new Event("say", MSG_COLD, coolant)); }
            } else coldSince = -1;
            // đỗ nổ máy
            boolean still = !Double.isNaN(kmh) && kmh < 1;
            if (still) {
                if (idleSince < 0) { idleSince = t; idleLastT = t; idleMl = 0; idleSaid = false; }
                else {
                    double dt = Math.min(3000, t - idleLastT) / 1000.0;
                    if (!Double.isNaN(fuelLph) && fuelLph > 0) idleMl += fuelLph * dt / 3600.0 * 1000.0;
                    idleLastT = t;
                }
                if (!idleSaid && t - idleSince >= IDLE_MS) {
                    idleSaid = true;
                    if (enScore) { weeks.current(t).idles++; ev.add(new Event("score", "idle", 0)); }
                    if (enIdle) ev.add(new Event("say", idleSpeech(idleMl), idleMl));
                }
            } else { idleSince = -1; idleSaid = false; }
            // điểm lái
            if (!Double.isNaN(kmh)) {
                if (enScore && !Double.isNaN(prevKmh) && prevT > 0) {
                    double dt = (t - prevT) / 1000.0;
                    if (dt >= 0.2 && dt <= 3.0) {
                        double a = (kmh - prevKmh) / dt;
                        Week w = weeks.current(t);
                        if (a <= -BRAKE_KMH_S && t - lastBrake > 3000) { lastBrake = t; w.brakes++; ev.add(new Event("score", "brake", a)); }
                        if (a >= ACCEL_KMH_S && t - lastAccel > 3000) { lastAccel = t; w.accels++; ev.add(new Event("score", "accel", a)); }
                        if (over) w.overSec += dt;
                    }
                }
                prevKmh = kmh; prevT = t;
            }
        }

        private void onStop(long t, Body body, List<Event> ev) {
            if (runN > 0) {
                double avg = runSum / runN;
                hist.add(t, "run", avg);
                ev.add(new Event("batt", "run", avg));
            }
            ev.add(new Event("stop", "", 0));
            if (enRear && rearSeen) ev.add(new Event("say", MSG_REAR, 0));
            if (enOpen && body != null) {
                String s = leftoverSpeech(body);
                if (s != null) ev.add(new Event("say", s, 0));
            }
            ev.add(new Event("score", "trip_end", 0));
        }
    }

    public static String idleSpeech(double ml) {
        if (Double.isNaN(ml) || ml <= 0) return "Xe đã nổ máy đứng yên 5 phút";
        return "Xe đã nổ máy đứng yên 5 phút, hao khoảng " + Math.round(ml / 10.0) * 10 + " ml xăng";
    }

    /** Câu nói cho cửa/cốp/capo/cửa sổ trời còn mở lúc tắt máy; null nếu không có. */
    public static String leftoverSpeech(Body b) {
        if (b == null) return null;
        List<String> l = new ArrayList<String>();
        if (b.sunroof) l.add("Cửa sổ trời còn mở");
        if (b.trunk) l.add("Cốp còn mở");
        if (b.hood) l.add("Nắp capo còn mở");
        if (b.driver) l.add("Cửa lái còn mở");
        if (b.pass) l.add("Cửa phụ còn mở");
        if (b.rearOpen()) l.add("Cửa sau còn mở");
        if (l.isEmpty()) return null;
        StringBuilder sb = new StringBuilder();
        for (String s : l) { if (sb.length() > 0) sb.append(". "); sb.append(s); }
        return sb.toString();
    }
}

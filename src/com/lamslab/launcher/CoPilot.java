package com.lamslab.launcher;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;

/**
 * Trợ lý nhắc khéo kiểu người nhà ngồi cạnh, KHÔNG gọi AI khi lái.
 * Luật cục bộ + kịch bản trong assets/copilot.json (HomeActivity parse bằng org.json rồi đưa vào đây; test Java thuần).
 * Câu không tự xưng "vợ"/"anh"/"em" (người lạ lái vẫn ổn): chỉ dùng "mình" và {who}.
 * Câu học thêm (copilot_learned.json) gộp qua {@link #merge}, KHÔNG bao giờ ghi đè/xoá câu gốc.
 */
public final class CoPilot {
    public static final int FEW = 0, MID = 1, MANY = 2;
    public static final long GAP_MS = 25000, QUIET_AFTER_ALERT_MS = 10000, HOUR_MS = 3600000L;
    public static final int MAX_PER_HOUR = 12, LEARNED_CAP = 6, MAX_WORDS = 25;

    /** Ảnh chụp tín hiệu mỗi giây. */
    public static final class Ctx {
        public long nowMs;
        public boolean on = true;
        public int level = MID;
        public double speed = Double.NaN;      // km/h, NaN = chưa có GPS
        public int limit;                      // giới hạn biết chắc (0 = chưa biết)
        public int[] upType = new int[0], upDist = new int[0], upLim = new int[0];   // biển sắp tới (RoadAlerts.*)
        public boolean noPass, resIn;          // biển phụ đang hiệu lực
        public boolean hasObd, turnL, turnR, hazard;
        public double heading = -1;
        public int driveMin, hour;
        public boolean navigating;
        public double coolant = Double.NaN, fuelPct = Double.NaN, battV = Double.NaN, pedal = Double.NaN;
        public String weather = "";            // "", rain, heavy, storm, fog
        public boolean riderUnknown, ttsBusy;
        public long lastAlertMs;               // lần gần nhất launcher vừa nói cảnh báo quá tốc độ / BodyAlerts
        public String who = "bác tài";
        // 2.1.77 "hiểu người, hiểu xe"
        public String crew = "alone";          // nhóm người trên xe (đoán): alone (một mình) | kid (có bé) | guest (có khách) | family (có người nhà khác)
        public boolean kid;                    // có bé trên xe (crew == kid hoặc rider "Trẻ em" đang trên xe)
        public String kidName = "";            // cách gọi bé đã khai (vd "bé Na"); rỗng → "bé"
        public boolean sunroof;                // cửa sổ trời đang mở (chỉ đúng khi có dữ liệu thân xe)
        public double tempOut = Double.NaN, rpm = Double.NaN, rangeKm = Double.NaN;
        public boolean battTrend;              // điện áp lúc nổ máy thấp dần qua 3 chuyến gần nhất
        public String habit = "";              // "" | usual | early (chỉ đặt vài phút đầu chuyến)
        // 2.2.1 (T01): tín hiệu hộp số / tải động cơ
        public double atf = Double.NaN;        // nhiệt độ dầu hộp số (°C), NaN = chưa có/cũ
        public int gear = -1;                  // số D hiện tại (1..6), -1 = chưa biết / P / N
        public int lowGearRevSec;              // số giây liên tục số 1–2, 25..60 km/h, tua >= 2800
        public int heavyLoadSec;               // số giây liên tục số 1–3, load >= 70%, km/h >= 15
        public double atfRise = Double.NaN;    // mức tăng dầu hộp số trong cửa sổ ~5 phút (°C)
        public double load = Double.NaN;       // tải động cơ PID 04 (%)
        // 2.2.5 (T06): tín hiệu OBDb mới + đoán ghế sau (KHÔNG dây an toàn ghế sau)
        public boolean parked;                 // xe đang đỗ (<= 1 km/h hoặc tắt khoá)
        public double tireMinBar = Double.NaN; // áp suất lốp thấp nhất (bar)
        public double tireDiffBar = Double.NaN;// chênh lệch áp suất max-min giữa các bánh (bar)
        public double tireMaxC = Double.NaN;   // nhiệt độ lốp cao nhất (°C)
        public double battSoc = Double.NaN;    // mức sạc ắc quy (%)
        public double oilTemp = Double.NaN;    // nhiệt độ dầu máy (°C)
        public int misfireCyl;                 // xi lanh bỏ máy (1..4), 0 = không
        public double knockAbs = Double.NaN;   // trị tuyệt đối góc trễ kích nổ lớn nhất (°)
        public double tccSlip = Double.NaN;    // trượt biến mô (v/ph)
        public double brakeP = Double.NaN;     // áp suất phanh (%)
        public double steerAbs = Double.NaN;   // trị tuyệt đối góc lái (°)
        public double cornerScore = Double.NaN;// |góc lái| × tốc độ (deg·km/h)
        public boolean handbrake;              // phanh tay đang kéo
        public boolean steerFresh;             // 2.2.6: góc lái steerAbs vừa đọc (≤1.5 s)
        public boolean doorOpen;               // cửa/capo/cốp đang mở (KHÔNG dây ghế sau)
        public boolean gearR;                  // đang cài số lùi R
        public boolean rearSonarClose;         // cảm biến đỗ sau rất gần
        public boolean headHigh;               // đèn pha đang bật
        public int mirrorFoldedSec, darkOffSec, wiperSec, wiperNoBeamSec, highSlowSec, washerCount;   // 2.3.18: DriveSignals
        public boolean forgotBag;              // quên cặp ở ghế sau khi cửa phụ đóng và xe chạy >3 km/h
        public boolean rearItemsOff;           // tắt khoá mà vẫn còn đồ ở ghế sau
        public boolean schoolStop1;            // điểm dừng 1 chuyến đi học sáng (bé lớn xuống, còn bé nhỏ)
        public boolean schoolStopFinal;        // điểm dừng cuối chuyến đi học sáng (ghế phụ trống >2 phút)
        public boolean weekday;                // ngày thường (Thứ 2 – Thứ 6)
    }

    public static final class Line {
        public final String id, text;
        Line(String id, String text) { this.id = id; this.text = text; }
    }

    public static final class Scenario {
        public final String id; public final int prio, cooldownSec;
        public final Map<String, Object> when; public final String[] say;
        public Scenario(String id, int prio, int cooldownSec, Map<String, Object> when, String[] say) {
            this.id = id; this.prio = prio; this.cooldownSec = cooldownSec;
            this.when = when == null ? new HashMap<String, Object>() : when; this.say = say == null ? new String[0] : say;
        }
    }

    public static final Set<String> KNOWN_KEYS = new HashSet<String>(Arrays.asList(
            "upcoming", "sticky", "distMin", "distMax", "upLimMin", "upLimMax", "overNextMin", "speedMin", "speedMax",
            "overLimitBy", "overLimitMax", "limitMin", "trend", "slopeMin", "slopeMax", "turn", "turnOnSecMin",
            "headingChangedMax", "turnDistMin", "turnedNoSignal", "hazard", "driveMinMin", "hourIn", "night", "navigating", "hasObd",
            "coolantMin", "coolantMax", "fuelPctMax", "fuelPctMin", "battVMax", "brakeHard", "harshMin", "harshNow", "afterEvent",
            "riderUnknown", "weather", "crew", "cabinMin", "sunroof", "tempOutMin", "tempOutMax", "rpmMin",
            "rangeKmMax", "battTrend", "habit", "kid", "jamMin",
            "atfMin", "atfMax", "gearMin", "gearMax", "lowGearRevSecMin", "heavyLoadSecMin", "atfRiseMin", "pedalMin",
            "parked", "tireMinBarMax", "tireDiffBarMin", "tireMaxCMin", "battSocMax", "oilTempMin",
            "misfireCylMin", "knockAbsMin", "tccSlipMin", "brakePMin", "cornerScoreMin", "steerNoSignal",
            "handbrake", "doorOpen", "gearR", "rearSonarClose", "headHigh",
            "mirrorFoldedSecMin", "darkOffSecMin", "wiperSecMin", "wiperNoBeamSecMin", "highSlowSecMin", "washerMin",
            "forgotBag", "rearItemsOff", "schoolStop1", "schoolStopFinal", "weekday"));
    public static final Set<String> VARS = new HashSet<String>(Arrays.asList("who", "dist", "limit", "speed", "min", "atf", "gear"));
    /** Biến mở rộng chỉ dùng trong câu gốc (kèm điều kiện tương ứng). */
    public static final Set<String> VARS_ORIG = new HashSet<String>(Arrays.asList("who", "dist", "limit", "speed", "min",
            "next", "over", "overnext", "fuel", "temp", "volt", "kid", "atf", "gear", "cyl", "tire", "oil", "soc"));

    private static final Map<String, Integer> TYPES = new HashMap<String, Integer>();
    static {
        TYPES.put("SPEED", RoadAlerts.SPEED); TYPES.put("CAM_SPEED", RoadAlerts.CAM_SPEED); TYPES.put("CAM_PENALTY", RoadAlerts.CAM_PENALTY);
        TYPES.put("CAM_AI", RoadAlerts.CAM_AI); TYPES.put("CAM_TRAFFIC", RoadAlerts.CAM_TRAFFIC); TYPES.put("NO_PASS", RoadAlerts.NO_PASS);
        TYPES.put("END_NO_PASS", RoadAlerts.END_NO_PASS); TYPES.put("RES_IN", RoadAlerts.RES_IN); TYPES.put("RES_OUT", RoadAlerts.RES_OUT);
        TYPES.put("RAILWAY", RoadAlerts.RAILWAY); TYPES.put("TUNNEL", RoadAlerts.TUNNEL); TYPES.put("TOLL", RoadAlerts.TOLL);
        TYPES.put("SLOW", RoadAlerts.SLOW); TYPES.put("LIGHT", RoadAlerts.LIGHT); TYPES.put("REST_AREA", RoadAlerts.REST_AREA);
        TYPES.put("CHECKPOINT", RoadAlerts.CHECKPOINT);
    }

    private final List<Scenario> sc = new ArrayList<Scenario>();
    private final Random rnd;
    private final Map<String, List<String>> learned = new HashMap<String, List<String>>();

    // ---- trạng thái ----
    private final ArrayList<double[]> hist = new ArrayList<double[]>();       // {ms, speed}
    private final ArrayList<double[]> hdgHist = new ArrayList<double[]>();    // {ms, heading}
    private long turnLSince, turnRSince, turnAnySince, lastTurnMs, noSigAt, steerNoSigAt;
    private long bigSteerFirstAt;   // 2.2.6
    // Một "lần đánh lái" tính từ lúc vô lăng qua 30° tới khi trả về dưới 15°; xi nhan bật trong
    // 15 s trước lúc bắt đầu đánh lái (hoặc bất kỳ lúc nào trong lúc cua) = đã xi nhan cho cả lần cua đó.
    private long steerRiseAt; private boolean steerFired;
    /** Quãng đường (m) đã đi từ lúc bật xi nhan / từ lần dừng gần nhất khi xi nhan còn bật. */
    private double turnDistM; private long turnDistPrevMs;
    public static final long SIGNAL_LEAD_MS = 15000L;
    private double hdgL = -1, hdgR = -1, hdgAny = -1;
    private boolean prevNoPass, prevResIn;
    private long endNoPassAt, endResAt, cameraPassAt, lastHarshAt, lastHarshAccelAt, pedalHarshSince;
    private int pedalHarshHits;
    private int prevCamDist = -1;
    private long prevCamAt;
    private final ArrayList<Long> harsh = new ArrayList<Long>();
    private long lastSayMs, slowSince;
    private final Map<String, Long> said = new HashMap<String, Long>();
    private final Map<String, String> lastText = new HashMap<String, String>();
    private final ArrayList<Long> sayTimes = new ArrayList<Long>();
    private String need;
    // derived (mỗi tick)
    private double slope; private boolean brakeHardNow; private double[] spike;

    public CoPilot(List<Scenario> scenarios, Random rnd) {
        if (scenarios != null) sc.addAll(scenarios);
        this.rnd = rnd == null ? new Random() : rnd;
        Collections.sort(sc, new java.util.Comparator<Scenario>() {   // sort ổn định: prio thấp trước, giữ thứ tự file
            public int compare(Scenario a, Scenario b) { return a.prio - b.prio; }
        });
    }

    public List<Scenario> scenarios() { return sc; }

    // ================= câu học thêm =================
    public synchronized void setLearned(Map<String, List<String>> m) {
        learned.clear();
        if (m != null) for (Map.Entry<String, List<String>> e : m.entrySet()) learned.put(e.getKey(), new ArrayList<String>(e.getValue()));
    }

    public synchronized boolean hasLearned(String key) { List<String> l = learned.get(key); return l != null && !l.isEmpty(); }

    public synchronized Map<String, List<String>> learnedCopy() {
        Map<String, List<String>> r = new HashMap<String, List<String>>();
        for (Map.Entry<String, List<String>> e : learned.entrySet()) r.put(e.getKey(), new ArrayList<String>(e.getValue()));
        return r;
    }

    /** Biến được phép cho từng kịch bản = các biến đã dùng trong câu gốc của kịch bản đó (chỉ trong VARS). */
    public Map<String, Set<String>> allowedVars() {
        Map<String, Set<String>> r = new HashMap<String, Set<String>>();
        for (Scenario s : sc) {
            Set<String> v = new HashSet<String>();
            for (String t : s.say) for (String x : varsOf(t)) if (VARS.contains(x)) v.add(x);
            v.add("who");
            r.put(s.id, v);
        }
        return r;
    }

    public Map<String, String[]> origSay() {
        Map<String, String[]> r = new HashMap<String, String[]>();
        for (Scenario s : sc) r.put(s.id, s.say);
        return r;
    }

    static List<String> varsOf(String t) {
        List<String> r = new ArrayList<String>();
        int i = 0;
        while ((i = t.indexOf('{', i)) >= 0) {
            int j = t.indexOf('}', i);
            if (j < 0) { r.add("?"); break; }
            r.add(t.substring(i + 1, j)); i = j + 1;
        }
        return r;
    }

    /** Kiểm 1 câu AI sinh: ≤25 chữ, không emoji, chỉ biến cho phép, không tự xưng vợ. Trả câu đã chuẩn hoá hoặc null. */
    public static String checkLine(String raw, Set<String> allowed) {
        if (raw == null) return null;
        String t = raw.trim().replaceAll("\\s+", " ");
        if (t.length() < 8) return null;
        String words = t.replaceAll("\\{[a-z]+\\}", "x");
        if (words.split(" ").length > MAX_WORDS) return null;
        for (int i = 0; i < t.length(); i++) {
            char c = t.charAt(i);
            if (c >= 0x2190 || Character.isSurrogate(c) || c == '️') return null;   // emoji, ký hiệu
        }
        int open = t.length() - t.replace("{", "").length(), close = t.length() - t.replace("}", "").length();
        if (open != close || open != varsOf(t).size()) return null;   // ngoặc lệch
        for (String v : varsOf(t)) if (!allowed.contains(v)) return null;
        String lo = t.toLowerCase(java.util.Locale.ROOT);
        if (java.util.regex.Pattern.compile("(?i)^(anh|em)\\b").matcher(t).find()) return null;   // tự xưng anh/em
        if (lo.contains("vợ") || lo.contains("ông xã") || lo.contains("chồng")) return null;
        return t;
    }

    /**
     * Gộp câu mới vào kho học: bỏ câu không hợp lệ/trùng (cả câu gốc), id không có trong allowed bị bỏ,
     * mỗi id tối đa 6 câu học (bỏ câu cũ nhất). Câu gốc không bị đụng. Trả số câu thêm được.
     */
    public static int merge(Map<String, List<String>> learned, Map<String, Set<String>> allowed,
                            Map<String, String[]> orig, Map<String, List<String>> incoming) {
        int added = 0;
        if (incoming == null) return 0;
        for (Map.Entry<String, List<String>> e : incoming.entrySet()) {
            Set<String> al = allowed.get(e.getKey());
            if (al == null || e.getValue() == null) continue;
            List<String> cur = learned.get(e.getKey());
            if (cur == null) { cur = new ArrayList<String>(); learned.put(e.getKey(), cur); }
            String[] o = orig.get(e.getKey());
            for (String raw : e.getValue()) {
                String t = checkLine(raw, al);
                if (t == null) continue;
                boolean dup = cur.contains(t);
                if (o != null) for (String x : o) if (x.equals(t)) dup = true;
                if (dup) continue;
                cur.add(t); added++;
                while (cur.size() > LEARNED_CAP) cur.remove(0);
            }
            if (cur.isEmpty()) learned.remove(e.getKey());
        }
        return added;
    }

    // ================= tick =================
    /** Kịch bản vừa khớp nhưng chưa có câu dùng được (bộ rỗng) → id cần hỏi AI; đọc một lần. */
    public synchronized String takeNeed() { String n = need; need = null; return n; }

    /** Các loại biển báo đã có kịch bản. */
    public Set<Integer> coveredTypes() {
        Set<Integer> r = new HashSet<Integer>();
        for (Scenario s : sc) { Object u = s.when.get("upcoming"); if (u instanceof String && TYPES.containsKey(u)) r.add(TYPES.get(u)); }
        return r;
    }

    public boolean canSpeak(Ctx c) {
        return canSpeakGeneral(c, false, false);
    }

    private boolean canSpeakGeneral(Ctx c, boolean allowLowSpeed, boolean ignoreGap) {
        if (!c.on || c.ttsBusy) return false;
        if (!allowLowSpeed && (Double.isNaN(c.speed) || c.speed < 5)) return false;
        if (!ignoreGap) {
            if (lastSayMs != 0 && c.nowMs - lastSayMs < GAP_MS) return false;
            if (c.lastAlertMs > 0 && c.nowMs - c.lastAlertMs < QUIET_AFTER_ALERT_MS) return false;
            if (c.level != MANY) {
                while (!sayTimes.isEmpty() && c.nowMs - sayTimes.get(0) > HOUR_MS) sayTimes.remove(0);
                if (sayTimes.size() >= MAX_PER_HOUR) return false;
            }
        }
        return true;
    }

    private static boolean isLowSpeedScenario(Scenario s) {
        return Boolean.TRUE.equals(s.when.get("parked"))
                || Boolean.TRUE.equals(s.when.get("gearR"))
                || Boolean.TRUE.equals(s.when.get("forgotBag"))
                || Boolean.TRUE.equals(s.when.get("rearItemsOff"))
                || Boolean.TRUE.equals(s.when.get("schoolStop1"))
                || Boolean.TRUE.equals(s.when.get("schoolStopFinal"));
    }

    private static boolean isSafetyUrgent(Scenario s) {
        return Boolean.TRUE.equals(s.when.get("forgotBag"))
                || Boolean.TRUE.equals(s.when.get("rearItemsOff"));
    }

    private static final String[] OTHERS = {"người ngồi", "ngồi cạnh", "bên cạnh", "mọi người", "khách", "cả xe", "cả nhà", "ghế phụ", "ghế sau", "{kid}", "{wife}"};

    /** 2.3.2: câu có nhắc tới người khác trên xe (dùng để lọc khi đi một mình). */
    public static boolean mentionsOthers(String t) {
        if (t == null) return false;
        String s = t.toLowerCase(java.util.Locale.ROOT);
        for (String k : OTHERS) if (s.contains(k)) return true;
        return false;
    }

    private void noteSaid(String id, long now) {
        lastSayMs = now; said.put(id, now); sayTimes.add(now);
    }

    public synchronized Line tick(Ctx c) {
        observe(c);
        if (!c.on || c.ttsBusy) return null;
        for (Scenario s : sc) {
            if (!canSpeakGeneral(c, isLowSpeedScenario(s), isSafetyUrgent(s))) continue;
            if (c.level == FEW && s.prio > 2) continue;
            if (c.kid && s.prio >= 4) continue;   // có bé trên xe: bớt nói
            if (s.when.containsKey("riderUnknown") && !c.riderUnknown) continue;   // kịch bản người lạ chỉ khi người lạ; kịch bản chung vẫn chạy
            Long last = said.get(s.id);
            if (last != null && c.nowMs - last < s.cooldownSec * 1000L) continue;
            int[] hit = new int[]{-1, 0};
            if (!matches(s, c, hit)) continue;
            List<String> pool = new ArrayList<String>(Arrays.asList(s.say));
            List<String> l = learned.get(s.id);
            if (l != null) pool.addAll(l);
            if (pool.isEmpty()) { need = s.id; continue; }
            // Đi một mình thì không nói câu nhắc tới người khác trên xe ("người ngồi cạnh", "mọi người", "khách"…)
            if ("alone".equals(c.crew) && !isSafetyUrgent(s)) {
                for (int i = pool.size() - 1; i >= 0; i--) if (mentionsOthers(pool.get(i))) pool.remove(i);
                if (pool.isEmpty()) continue;
            }
            String t = pool.get(rnd.nextInt(pool.size()));
            String prev = lastText.get(s.id);
            if (pool.size() > 1 && t.equals(prev)) t = pool.get((pool.indexOf(t) + 1 + rnd.nextInt(pool.size() - 1)) % pool.size());
            lastText.put(s.id, t);
            noteSaid(s.id, c.nowMs);
            return new Line(s.id, fill(t, c, hit));
        }
        return null;
    }

    /** Nói câu đã học cho khoá không có kịch bản (biển lạ): tôn trọng luật chung + cooldown. */
    public synchronized Line pickLearned(String key, Ctx c, int dist, int cooldownSec) {
        List<String> l = learned.get(key);
        if (l == null || l.isEmpty() || !canSpeak(c)) return null;
        Long last = said.get(key);
        if (last != null && c.nowMs - last < cooldownSec * 1000L) return null;
        String t = l.get(rnd.nextInt(l.size()));
        noteSaid(key, c.nowMs);
        return new Line(key, fill(t, c, new int[]{dist, 0}));
    }

    // ---------- quan sát ----------
    private void observe(Ctx c) {
        long now = c.nowMs;
        double sp = c.speed;
        brakeHardNow = false; slope = 0;
        boolean accept = !Double.isNaN(sp);
        if (accept && !hist.isEmpty()) {   // lọc nhiễu GPS: mẫu lệch >15 km/h so với mẫu trước chỉ nhận khi mẫu kế tiếp xác nhận
            double last = hist.get(hist.size() - 1)[1];
            if (Math.abs(sp - last) > 15 && now - hist.get(hist.size() - 1)[0] <= 2500) {
                if (spike != null && Math.abs(sp - spike[1]) <= 15) { hist.add(spike); spike = null; }
                else { spike = new double[]{now, sp}; accept = false; }
            } else spike = null;
        }
        if (accept) {
            if (!hist.isEmpty()) {
                double[] p = hist.get(hist.size() - 1);
                if (now - p[0] <= 2500 && p[1] - sp >= 12) brakeHardNow = true;
            }
            hist.add(new double[]{now, sp});
            while (hist.size() > 1 && now - hist.get(0)[0] > 5500) hist.remove(0);
            if (hist.size() >= 4) slope = regress();
            boolean harshAccel = false;
            if (!Double.isNaN(c.pedal)) {
                if (c.pedal >= 60.0 && slope >= 1.5) {
                    if (pedalHarshHits == 0) pedalHarshSince = now;
                    pedalHarshHits++;
                    if (pedalHarshHits >= 2 && now - pedalHarshSince >= 1000L) harshAccel = true;
                } else {
                    pedalHarshHits = 0;
                    pedalHarshSince = 0;
                }
            } else {
                pedalHarshHits = 0;
                pedalHarshSince = 0;
                harshAccel = slope >= 3.5;
            }
            if ((brakeHardNow || harshAccel) && (lastHarshAt == 0 || now - lastHarshAt > 10000)) {
                lastHarshAt = now;
                harsh.add(now);
                if (harshAccel) lastHarshAccelAt = now;
            }
        } else {
            pedalHarshHits = 0;
            pedalHarshSince = 0;
            if (Double.isNaN(sp)) { hist.clear(); spike = null; }
        }
        while (!harsh.isEmpty() && now - harsh.get(0) > 600000L) harsh.remove(0);
        // kẹt xe: chậm < 10 km/h liên tục (chỉ reset khi ≥ 15 km/h hoặc mất GPS)
        if (Double.isNaN(sp) || sp >= 15) slowSince = 0; else if (sp < 10 && slowSince == 0) slowSince = now;
        // xi nhan
        if (c.hasObd && c.turnL) { if (turnLSince == 0) { turnLSince = now; hdgL = c.heading; } } else turnLSince = 0;
        if (c.hasObd && c.turnR) { if (turnRSince == 0) { turnRSince = now; hdgR = c.heading; } } else turnRSince = 0;
        if (c.hasObd && (c.turnL || c.turnR)) { if (turnAnySince == 0) { turnAnySince = now; hdgAny = c.heading; turnDistM = 0; turnDistPrevMs = now; } lastTurnMs = now; } else { turnAnySince = 0; turnDistM = 0; }
        // Dừng đèn đỏ bật xi nhan chờ rẽ là đúng → xe dừng (<5 km/h) thì đếm lại từ đầu (giờ, hướng, quãng đường)
        if (turnAnySince != 0) {
            if (!Double.isNaN(sp) && sp < 5.0) {
                if (turnLSince != 0) { turnLSince = now; hdgL = c.heading; }
                if (turnRSince != 0) { turnRSince = now; hdgR = c.heading; }
                turnAnySince = now; hdgAny = c.heading; turnDistM = 0;
            } else if (!Double.isNaN(sp) && turnDistPrevMs > 0 && now > turnDistPrevMs) {
                turnDistM += sp / 3.6 * Math.min(5000L, now - turnDistPrevMs) / 1000.0;
            }
            turnDistPrevMs = now;
        }
        // rẽ không xi nhan (GPS heading) & đánh lái >60° ở >15 km/h không xi nhan (OBDb góc lái)
        if (c.heading >= 0 && !Double.isNaN(sp)) {
            hdgHist.add(new double[]{now, c.heading});
            while (hdgHist.size() > 1 && now - hdgHist.get(0)[0] > 6000) hdgHist.remove(0);
            // 2.3.36: cửa sổ hướng 6 s + xi nhan bật trước khi vào cua tới 15 s vẫn tính (xi nhan tự tắt khi trả lái)
            if (c.hasObd && sp > 15 && hdgHist.size() >= 4 && (lastTurnMs == 0 || now - lastTurnMs > 6000L + SIGNAL_LEAD_MS)
                    && angleDiff(hdgHist.get(0)[1], c.heading) > 60) { noSigAt = now; hdgHist.clear(); }
        }
        // Tránh báo trễ sau khi đã cua xong do góc lái cập nhật trễ và đèn xi nhan nhấp nháy + đọc thân xe 2 s/lần
        // nên có lần rơi vào nhịp tắt, (3) xi nhan tự tắt khi trả lái. → cần góc lái vừa đọc, đánh lái >60° ở 2 lần đọc
        // liên tiếp trong 3 s, và không thấy xi nhan trong 10 s gần nhất.
        boolean bigSteer = c.hasObd && !Double.isNaN(sp) && sp > 15.0 && c.steerFresh
                && !Double.isNaN(c.steerAbs) && c.steerAbs > 60.0 && !c.turnL && !c.turnR;
        if (c.steerFresh && !Double.isNaN(c.steerAbs)) {   // 2.3.36: theo dõi một lần đánh lái
            if (c.steerAbs > 30.0) { if (steerRiseAt == 0) steerRiseAt = now; }
            else if (c.steerAbs < 15.0) { steerRiseAt = 0; steerFired = false; }
        }
        if (bigSteer) {
            if (bigSteerFirstAt == 0 || now - bigSteerFirstAt > 3000L) bigSteerFirstAt = now;
            else if (now - bigSteerFirstAt >= 700L && !steerFired) {
                long start = steerRiseAt > 0 ? steerRiseAt : bigSteerFirstAt;
                boolean signaled = lastTurnMs > 0 && lastTurnMs >= start - SIGNAL_LEAD_MS;   // xi nhan trước/trong lúc cua
                if (!signaled) { steerNoSigAt = now; }
                steerFired = true;   // mỗi lần đánh lái chỉ xét một lần
            }
        } else if (!Double.isNaN(c.steerAbs) && c.steerAbs < 30.0) {
            bigSteerFirstAt = 0;
        }
        // sự kiện vừa qua
        if (prevNoPass && !c.noPass) endNoPassAt = now;
        if (prevResIn && !c.resIn) endResAt = now;
        prevNoPass = c.noPass; prevResIn = c.resIn;
        int cam = -1;
        for (int i = 0; i < c.upType.length; i++) {
            int t = c.upType[i];
            if (t >= RoadAlerts.CAM_SPEED && t <= RoadAlerts.CAM_TRAFFIC && (cam < 0 || c.upDist[i] < cam)) cam = c.upDist[i];
        }
        if (cam < 0 && prevCamDist >= 0 && prevCamDist < 250 && now - prevCamAt < 3000) cameraPassAt = now;
        prevCamDist = cam; prevCamAt = now;
    }

    private double regress() {
        int n = hist.size();
        double t0 = hist.get(0)[0], sx = 0, sy = 0, sxx = 0, sxy = 0;
        for (double[] p : hist) { double x = (p[0] - t0) / 1000.0; sx += x; sy += p[1]; sxx += x * x; sxy += x * p[1]; }
        double d = n * sxx - sx * sx;
        return d == 0 ? 0 : (n * sxy - sx * sy) / d;
    }

    static double angleDiff(double a, double b) { double d = Math.abs(a - b) % 360; return d > 180 ? 360 - d : d; }

    // ---------- luật ----------
    private static double num(Object o) { return o instanceof Number ? ((Number) o).doubleValue() : Double.NaN; }

    private boolean matches(Scenario s, Ctx c, int[] hit) {
        Map<String, Object> w = s.when;
        double sp = c.speed;
        // biển sắp tới trước (distMin/distMax… đều tính theo biển này)
        Object up = w.get("upcoming");
        if (up != null) {
            Integer ty = TYPES.get(String.valueOf(up));
            if (ty == null) return false;
            int best = -1;
            for (int i = 0; i < c.upType.length; i++) if (c.upType[i] == ty && (best < 0 || c.upDist[i] < c.upDist[best])) best = i;
            if (best < 0) return false;
            hit[0] = c.upDist[best]; hit[1] = c.upLim[best];
        } else if (w.containsKey("distMin") || w.containsKey("distMax") || w.containsKey("upLimMin") || w.containsKey("upLimMax") || w.containsKey("overNextMin")) return false;
        for (Map.Entry<String, Object> e : w.entrySet()) {
            String k = e.getKey(); Object v = e.getValue(); double n = num(v);
            if (k.equals("upcoming") || k.equals("riderUnknown")) continue;
            if (k.equals("sticky")) { if ("NO_PASS".equals(v) ? !c.noPass : "RES_IN".equals(v) ? !c.resIn : true) return false; }
            else if (k.equals("distMin")) { if (hit[0] < n) return false; }
            else if (k.equals("distMax")) { if (hit[0] > n) return false; }
            else if (k.equals("upLimMin")) { if (hit[1] <= 0 || hit[1] < n) return false; }
            else if (k.equals("upLimMax")) { if (hit[1] <= 0 || hit[1] > n) return false; }
            else if (k.equals("overNextMin")) { if (hit[1] <= 0 || sp - hit[1] < n) return false; }
            else if (k.equals("speedMin")) { if (Double.isNaN(sp) || sp < n) return false; }
            else if (k.equals("speedMax")) { if (Double.isNaN(sp) || sp > n) return false; }
            else if (k.equals("overLimitBy")) { if (c.limit <= 0 || sp - c.limit < n) return false; }
            else if (k.equals("overLimitMax")) { if (c.limit <= 0 || sp - c.limit > n) return false; }
            else if (k.equals("limitMin")) { if (c.limit < n) return false; }
            else if (k.equals("trend")) {
                boolean dec = slope <= -1.5, acc = slope >= 1.0;
                if ("decel".equals(v) ? !dec : "accel".equals(v) ? !acc : "notDecel".equals(v) ? dec : "steady".equals(v) ? (dec || acc) : true) return false;
            }
            else if (k.equals("slopeMin")) { if (slope < n) return false; }
            else if (k.equals("slopeMax")) { if (slope > n) return false; }
            else if (k.equals("turn")) {
                long since = "L".equals(v) ? turnLSince : "R".equals(v) ? turnRSince : turnAnySince;
                if (since == 0) return false;
            }
            else if (k.equals("turnOnSecMin")) {
                Object tv = w.get("turn");
                long since = "L".equals(tv) ? turnLSince : "R".equals(tv) ? turnRSince : turnAnySince;
                if (since == 0 || c.nowMs - since < n * 1000) return false;
            }
            else if (k.equals("headingChangedMax")) {
                Object tv = w.get("turn");
                double h0 = "L".equals(tv) ? hdgL : "R".equals(tv) ? hdgR : hdgAny;
                if (h0 < 0 || c.heading < 0 || angleDiff(h0, c.heading) > n) return false;
            }
            else if (k.equals("turnDistMin")) { if (turnAnySince == 0 || turnDistM < n) return false; }   // 2.3.36
            else if (k.equals("turnedNoSignal")) { if (noSigAt == 0 || c.nowMs - noSigAt > 3000) return false; }
            else if (k.equals("hazard")) { if (!c.hasObd || !c.hazard || c.turnL || c.turnR) return false; }
            else if (k.equals("driveMinMin")) { if (c.driveMin < n) return false; }
            else if (k.equals("hourIn")) {
                if (!(v instanceof List) || ((List<?>) v).size() < 2) return false;
                double a = num(((List<?>) v).get(0)), b = num(((List<?>) v).get(1));
                boolean in = a <= b ? c.hour >= a && c.hour < b : c.hour >= a || c.hour < b;
                if (!in) return false;
            }
            else if (k.equals("night")) { if ((c.hour >= 22 || c.hour < 5) != Boolean.TRUE.equals(v)) return false; }
            else if (k.equals("navigating")) { if (c.navigating != Boolean.TRUE.equals(v)) return false; }
            else if (k.equals("hasObd")) { if (c.hasObd != Boolean.TRUE.equals(v)) return false; }
            else if (k.equals("coolantMin")) { if (Double.isNaN(c.coolant) || c.coolant < n) return false; }
            else if (k.equals("coolantMax")) { if (Double.isNaN(c.coolant) || c.coolant > n) return false; }
            else if (k.equals("fuelPctMax")) { if (Double.isNaN(c.fuelPct) || c.fuelPct > n) return false; }
            else if (k.equals("fuelPctMin")) { if (Double.isNaN(c.fuelPct) || c.fuelPct < n) return false; }
            else if (k.equals("battVMax")) { if (Double.isNaN(c.battV) || c.battV > n) return false; }
            else if (k.equals("brakeHard")) { if (!brakeHardNow) return false; }
            else if (k.equals("harshMin")) { if (harsh.size() < n) return false; }
            else if (k.equals("harshNow")) {
                boolean hn = lastHarshAccelAt > 0 && c.nowMs >= lastHarshAccelAt && c.nowMs - lastHarshAccelAt <= 3000;
                if (hn != Boolean.TRUE.equals(v)) return false;
            }
            else if (k.equals("afterEvent")) {
                long t = "END_NO_PASS".equals(v) ? endNoPassAt : "END_RES".equals(v) ? endResAt : "CAMERA".equals(v) ? cameraPassAt : 0;
                if (t == 0 || c.nowMs - t > 45000) return false;
            }
            else if (k.equals("weather")) { if (!String.valueOf(v).equals(c.weather)) return false; }
            else if (k.equals("crew")) { if (!String.valueOf(v).equals(c.crew)) return false; }
            else if (k.equals("cabinMin")) { if (c.driveMin < cabinLimitMin(c.crew) * n) return false; }
            else if (k.equals("sunroof")) { if (c.sunroof != Boolean.TRUE.equals(v)) return false; }
            else if (k.equals("tempOutMin")) { if (Double.isNaN(c.tempOut) || c.tempOut < n) return false; }
            else if (k.equals("tempOutMax")) { if (Double.isNaN(c.tempOut) || c.tempOut > n) return false; }
            else if (k.equals("rpmMin")) { if (Double.isNaN(c.rpm) || c.rpm < n) return false; }
            else if (k.equals("rangeKmMax")) { if (Double.isNaN(c.rangeKm) || c.rangeKm > n) return false; }
            else if (k.equals("battTrend")) { if (c.battTrend != Boolean.TRUE.equals(v)) return false; }
            else if (k.equals("habit")) { if (!String.valueOf(v).equals(c.habit)) return false; }
            else if (k.equals("kid")) { if (c.kid != Boolean.TRUE.equals(v)) return false; }
            else if (k.equals("jamMin")) { if (slowSince == 0 || c.nowMs - slowSince < n * 60000L) return false; }
            else if (k.equals("atfMin")) { if (Double.isNaN(c.atf) || c.atf < n) return false; }
            else if (k.equals("atfMax")) { if (Double.isNaN(c.atf) || c.atf > n) return false; }
            else if (k.equals("gearMin")) { if (c.gear < 0 || c.gear < n) return false; }
            else if (k.equals("gearMax")) { if (c.gear < 0 || c.gear > n) return false; }
            else if (k.equals("lowGearRevSecMin")) { if (c.lowGearRevSec < n) return false; }
            else if (k.equals("heavyLoadSecMin")) { if (c.heavyLoadSec < n) return false; }
            else if (k.equals("atfRiseMin")) { if (Double.isNaN(c.atfRise) || c.atfRise < n) return false; }
            else if (k.equals("pedalMin")) { if (Double.isNaN(c.pedal) || c.pedal < n) return false; }
            else if (k.equals("parked")) {
                boolean pk = c.parked || (!Double.isNaN(sp) && sp <= 1.0);
                if (pk != Boolean.TRUE.equals(v)) return false;
            }
            else if (k.equals("tireMinBarMax")) { if (Double.isNaN(c.tireMinBar) || c.tireMinBar > n) return false; }
            else if (k.equals("tireDiffBarMin")) { if (Double.isNaN(c.tireDiffBar) || c.tireDiffBar < n) return false; }
            else if (k.equals("tireMaxCMin")) { if (Double.isNaN(c.tireMaxC) || c.tireMaxC < n) return false; }
            else if (k.equals("battSocMax")) { if (Double.isNaN(c.battSoc) || c.battSoc > n) return false; }
            else if (k.equals("oilTempMin")) { if (Double.isNaN(c.oilTemp) || c.oilTemp < n) return false; }
            else if (k.equals("misfireCylMin")) { if (c.misfireCyl < n) return false; }
            else if (k.equals("knockAbsMin")) { if (Double.isNaN(c.knockAbs) || c.knockAbs < n) return false; }
            else if (k.equals("tccSlipMin")) { if (Double.isNaN(c.tccSlip) || c.tccSlip < n) return false; }
            else if (k.equals("brakePMin")) { if (Double.isNaN(c.brakeP) || c.brakeP < n) return false; }
            else if (k.equals("cornerScoreMin")) { if (Double.isNaN(c.cornerScore) || c.cornerScore < n) return false; }
            else if (k.equals("steerNoSignal")) {
                boolean sn = steerNoSigAt > 0 && c.nowMs >= steerNoSigAt && c.nowMs - steerNoSigAt <= 3000L;
                if (sn != Boolean.TRUE.equals(v)) return false;
            }
            else if (k.equals("handbrake")) { if (c.handbrake != Boolean.TRUE.equals(v)) return false; }
            else if (k.equals("doorOpen")) { if (c.doorOpen != Boolean.TRUE.equals(v)) return false; }
            else if (k.equals("gearR")) { if (c.gearR != Boolean.TRUE.equals(v)) return false; }
            else if (k.equals("rearSonarClose")) { if (c.rearSonarClose != Boolean.TRUE.equals(v)) return false; }
            else if (k.equals("headHigh")) { if (c.headHigh != Boolean.TRUE.equals(v)) return false; }
            else if (k.equals("mirrorFoldedSecMin")) { if (c.mirrorFoldedSec < n) return false; }
            else if (k.equals("darkOffSecMin")) { if (c.darkOffSec < n) return false; }
            else if (k.equals("wiperSecMin")) { if (c.wiperSec < n || c.wiperSec <= 0) return false; }
            else if (k.equals("wiperNoBeamSecMin")) { if (c.wiperNoBeamSec < n || c.wiperNoBeamSec <= 0) return false; }
            else if (k.equals("highSlowSecMin")) { if (c.highSlowSec < n || c.highSlowSec <= 0) return false; }
            else if (k.equals("washerMin")) { if (c.washerCount < n) return false; }
            else if (k.equals("forgotBag")) { if (c.forgotBag != Boolean.TRUE.equals(v)) return false; }
            else if (k.equals("rearItemsOff")) { if (c.rearItemsOff != Boolean.TRUE.equals(v)) return false; }
            else if (k.equals("schoolStop1")) { if (c.schoolStop1 != Boolean.TRUE.equals(v)) return false; }
            else if (k.equals("schoolStopFinal")) { if (c.schoolStopFinal != Boolean.TRUE.equals(v)) return false; }
            else if (k.equals("weekday")) { if (c.weekday != Boolean.TRUE.equals(v)) return false; }
            else return false;   // khoá lạ: không bao giờ khớp
        }
        return true;
    }

    /** Cabin bí (ước lượng, chưa có cảm biến CO2): phút lái liên tục tối thiểu theo nhóm – một mình 90, có bé/khách 60, cả nhà 40. */
    public static int cabinLimitMin(String crew) { return "family".equals(crew) ? 40 : "kid".equals(crew) || "guest".equals(crew) ? 60 : 90; }

    /** 2.1.87 (T01): nghỉ ≥ 15 phút mới tính là hết chuỗi lái liên tục (dừng đèn đỏ / đổ xăng nhanh vẫn nối tiếp). */
    public static final long REST_RESET_MS = 15L * 60000L;

    /** 2.1.87 (T01): mốc bắt đầu lái liên tục mới khi xe lăn bánh trở lại (dùng elapsedRealtime). */
    public static long nextDriveStart(long start, long restFrom, long now) {
        if (start <= 0 || now < start) return now;
        if (restFrom > 0 && now >= restFrom && now - restFrom >= REST_RESET_MS) return now;
        return start;
    }

    // ---------- điền biến ----------
    public static String fmtDist(int m) {
        if (m < 1000) { int r = Math.max(50, (int) (Math.round(m / 50.0) * 50)); return r >= 1000 ? "1 cây số" : r + " mét"; }
        double km = Math.round(m / 500.0) / 2.0;
        return (km == Math.floor(km) ? String.valueOf((int) km) : String.valueOf(km).replace('.', ',')) + " cây số";
    }

    private static String fill(String t, Ctx c, int[] hit) {
        int sp = (int) Math.round(Double.isNaN(c.speed) ? 0 : c.speed);
        String s = t.replace("{who}", c.who == null || c.who.length() == 0 ? "bác tài" : c.who)
                .replace("{kid}", c.kidName == null || c.kidName.length() == 0 ? "bé" : c.kidName)
                .replace("{dist}", fmtDist(Math.max(hit[0], 0)))
                .replace("{limit}", String.valueOf(c.limit))
                .replace("{speed}", String.valueOf(sp))
                .replace("{min}", String.valueOf(c.driveMin))
                .replace("{next}", String.valueOf(hit[1]))
                .replace("{over}", String.valueOf(Math.max(1, sp - c.limit)))
                .replace("{overnext}", String.valueOf(Math.max(1, sp - hit[1])))
                .replace("{fuel}", String.valueOf((int) Math.round(Double.isNaN(c.fuelPct) ? 0 : c.fuelPct)))
                .replace("{temp}", String.valueOf((int) Math.round(Double.isNaN(c.coolant) ? 0 : c.coolant)))
                .replace("{volt}", String.format(java.util.Locale.US, "%.1f", Double.isNaN(c.battV) ? 0 : c.battV).replace('.', ','))
                .replace("{atf}", String.valueOf((int) Math.round(Double.isNaN(c.atf) ? 0 : c.atf)))
                .replace("{gear}", c.gear > 0 ? String.valueOf(c.gear) : "")
                .replace("{cyl}", c.misfireCyl > 0 ? String.valueOf(c.misfireCyl) : "")
                .replace("{tire}", String.format(java.util.Locale.US, "%.1f", Double.isNaN(c.tireMinBar) ? 0 : c.tireMinBar).replace('.', ','))
                .replace("{oil}", String.valueOf((int) Math.round(Double.isNaN(c.oilTemp) ? 0 : c.oilTemp)))
                .replace("{soc}", String.valueOf((int) Math.round(Double.isNaN(c.battSoc) ? 0 : c.battSoc)));
        return s.length() == 0 ? s : s.substring(0, 1).toUpperCase() + s.substring(1);
    }
}

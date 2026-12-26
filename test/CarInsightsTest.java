import java.util.ArrayList;
import java.util.List;
import com.lamslab.launcher.CarInsights;
import com.lamslab.launcher.CarInsights.Body;
import com.lamslab.launcher.CarInsights.Event;
import com.lamslab.launcher.CarInsights.Session;

public class CarInsightsTest {
    static int fails = 0, n = 0;
    static void ok(boolean c, String m) { n++; if (!c) { fails++; System.out.println("FAIL: " + m); } }
    static final double NaN = Double.NaN;

    static long T = 1_000_000_000L;
    static List<Event> all = new ArrayList<Event>();
    static void tick(Session s, double rpm, double kmh, double volt, double cool, double load, double lph, boolean over, Body b) {
        all.addAll(s.onTick(T, rpm, kmh, volt, cool, load, lph, over, b));
        T += 500;
    }
    static void run(Session s, int ms, double rpm, double kmh, double volt, double cool, double load, double lph, Body b) {
        for (int i = 0; i < ms / 500; i++) tick(s, rpm, kmh, volt, cool, load, lph, false, b);
    }
    static int count(String type, String text) {
        int c = 0;
        for (Event e : all) if (e.type.equals(type) && (text == null || e.text.equals(text))) c++;
        return c;
    }
    static boolean near(double a, double b, double tolMin) { return Math.abs(a - b) <= tolMin; }
    static String hm(double m) { return (int) (m / 60) + ":" + (int) (m % 60); }

    static void sunCheck(String name, int y, int m, int d, double lat, double lon, double tz, int riseMin, int setMin) {
        double[] s = CarInsights.sunTimes(y, m, d, lat, lon, tz, CarInsights.ZEN_OFFICIAL);
        ok(near(s[0], riseMin, 5) && near(s[1], setMin, 5), name + " mọc/lặn " + hm(s[0]) + " / " + hm(s[1]) + " (cần " + hm(riseMin) + " / " + hm(setMin) + ")");
    }

    public static void main(String[] a) {
        // ---- mặt trời (bảng tham chiếu, ±5 phút) ----
        sunCheck("HCM 21/6", 2026, 6, 21, 10.77, 106.70, 7, 5 * 60 + 31, 18 * 60 + 20);
        sunCheck("HCM 21/12", 2026, 12, 21, 10.77, 106.70, 7, 6 * 60 + 7, 17 * 60 + 39);
        sunCheck("HN 21/6", 2026, 6, 21, 21.03, 105.85, 7, 5 * 60 + 13, 18 * 60 + 42);
        double[] civ = CarInsights.sunTimes(2026, 6, 21, 10.77, 106.70, 7, CarInsights.ZEN_CIVIL);
        double[] off = CarInsights.sunTimes(2026, 6, 21, 10.77, 106.70, 7, CarInsights.ZEN_OFFICIAL);
        ok(civ[0] < off[0] - 15 && civ[1] > off[1] + 15, "hoàng hôn dân sự rộng hơn mọc/lặn");
        // isDayBySun: 21/12 HCM; UTC = local - 7h
        long base = java.time.LocalDateTime.of(2026, 12, 21, 0, 0).toEpochSecond(java.time.ZoneOffset.ofHours(7)) * 1000L;
        ok(!CarInsights.isDayBySun(base + 5 * 3600000L, CarInsights.HCM_LAT, CarInsights.HCM_LON, 7), "05:00 còn tối");
        ok(CarInsights.isDayBySun(base + 12 * 3600000L, CarInsights.HCM_LAT, CarInsights.HCM_LON, 7), "12:00 sáng");
        ok(CarInsights.isDayBySun(base + 17 * 3600000L + 50 * 60000L, CarInsights.HCM_LAT, CarInsights.HCM_LON, 7), "17:50 còn chạng vạng (dân sự)");
        ok(!CarInsights.isDayBySun(base + 19 * 3600000L, CarInsights.HCM_LAT, CarInsights.HCM_LON, 7), "19:00 tối");
        ok(CarInsights.sunTimes(2026, 6, 21, 89, 0, 0, CarInsights.ZEN_OFFICIAL)[0] != CarInsights.sunTimes(2026, 6, 21, 89, 0, 0, CarInsights.ZEN_OFFICIAL)[0], "cực: NaN");

        // ---- lớp lux có trễ ----
        CarInsights.LuxGate g = new CarInsights.LuxGate();
        ok(g.update(0, true, NaN), "không cảm biến → theo mặt trời");
        ok(g.update(1000, true, 5), "tối 0 s vẫn ngày");
        ok(g.update(10999, true, 5), "tối 9,99 s vẫn ngày");
        ok(!g.update(11000, true, 5), "tối 10 s → đêm");
        ok(!g.update(12000, true, 80), "sáng lại 0 s vẫn đêm");
        ok(!g.update(31999, true, 80), "sáng 19,99 s vẫn đêm");
        ok(g.update(32000, true, 80), "sáng 20 s → ngày");
        g.update(40000, true, 5); g.update(45000, true, 100); g.update(46000, true, 5);
        ok(g.update(52000, true, 5), "nhấp nháy: bộ đếm tối được reset khi sáng xen vào");
        ok(!g.update(0, false, 500), "đêm theo mặt trời luôn đêm");

        // ---- bảo dưỡng ----
        ok(CarInsights.maintDue(10000, 15000, 20000, 25000, 20000).isEmpty(), "chưa tới hạn");
        List<String> due = CarInsights.maintDue(26000, 15000, 20000, 25000, 20000);
        ok(due.size() == 4, "4 hạng mục tới hạn");
        ok(CarInsights.maintDue(15000, 15000, 0, 0, 0).size() == 1, "đúng mốc tính là tới hạn; mốc 0 bỏ qua");
        ok(CarInsights.maintDue(0, 1, 1, 1, 1).isEmpty(), "chưa có odo");
        ok("Đã tới hạn thay dầu".equals(CarInsights.maintSpeech(CarInsights.maintDue(15000, 15000, 0, 0, 0))), "câu thay dầu");
        ok(CarInsights.maintSpeech(due).contains("lọc gió") && CarInsights.maintSpeech(due).contains(" và "), "câu nhiều mục");
        ok(CarInsights.maintSpeech(new ArrayList<String>()) == null, "không có → null");
        ok(CarInsights.oncePerDay(20261212, 20261213) && !CarInsights.oncePerDay(20261213, 20261213), "1 lần/ngày");
        ok(CarInsights.AIR_KM == 15000 && CarInsights.TIRE_KM == 10000, "chu kỳ mặc định");

        // ---- vị trí đỗ ----
        ok(CarInsights.parkValid(10.77, 106.7) && !CarInsights.parkValid(NaN, 1) && !CarInsights.parkValid(0, 0) && !CarInsights.parkValid(95, 0), "parkValid");

        // ---- phiên: tắt máy → nhắc ghế sau, hở cửa, ắc quy ----
        CarInsights.History h = new CarInsights.History();
        CarInsights.Weeks wk = new CarInsights.Weeks();
        Session s = new Session(h, wk);
        Body none = new Body();
        run(s, 3000, 0, 0, 12.4, 80, 0, 0, none);                     // xe tắt, biết chắc
        ok(!s.isRunning(), "chưa nổ");
        run(s, 1000, 0, 0, 10.5, NaN, NaN, NaN, none);
        tick(s, 150, 0, 9.4, NaN, NaN, NaN, false, none);             // đề: đáy 9,4 V
        tick(s, 900, 0, 13.9, 30, 20, 0.8, false, none);              // vòng tua > 400 → nổ
        ok(s.isRunning() && count("start", null) == 1, "phát hiện nổ máy");
        run(s, 3500, 900, 0, 14.0, 30, 20, 0.8, none);
        ok(count("batt", "crank") == 1, "ghi mẫu đề");
        ok(near(h.last("crank").v, 9.4, 0.001), "đáy khi đề = 9,4");
        // máy nguội: tua > 3000 với nước 30 độ trong 3 s
        run(s, 2500, 3500, 40, 14.0, 30, 50, 5, none);
        ok(count("say", CarInsights.MSG_COLD) == 0, "2,5 s chưa nói");
        run(s, 1000, 3500, 40, 14.0, 30, 50, 5, none);
        ok(count("say", CarInsights.MSG_COLD) == 1, "máy nguội nói 1 lần");
        run(s, 3000, 3500, 40, 14.0, 30, 50, 5, none);
        ok(count("say", CarInsights.MSG_COLD) == 1, "không nói lại trong chuyến");
        // mở cửa sau phải giữa chuyến
        Body rr = new Body(); rr.rearRight = true;
        run(s, 1000, 900, 0, 14.0, 85, 20, 0.8, rr);
        // tắt máy, cốp còn mở
        Body tr = new Body(); tr.trunk = true;
        run(s, 1500, 0, 0, 12.6, 85, 0, 0, tr);
        ok(s.isRunning(), "chưa đủ 2 s chưa tắt");
        run(s, 1000, 0, 0, 12.6, 85, 0, 0, tr);
        ok(!s.isRunning() && count("stop", null) == 1, "phát hiện tắt máy");
        ok(count("say", CarInsights.MSG_REAR) == 1, "nhắc ghế sau");
        ok(count("say", "Cốp còn mở") == 1, "cốp còn mở");
        ok(count("batt", "run") == 1 && h.last("run") != null && h.last("run").v > 12, "mẫu điện áp chạy");
        run(s, 5500, 0, 0, 12.1, 85, 0, 0, tr);
        ok(count("batt", "stop") == 1 && count("say", CarInsights.MSG_BATT) == 1, "ắc quy tắt máy < 12,2 V → cảnh báo");

        // tắt máy khi tua 0 nhưng điện áp còn sạc ≥ 13 V → chưa phải tắt (xe vừa chết máy tạm / ATRV sạc)
        Session s2 = new Session(new CarInsights.History(), new CarInsights.Weeks());
        all.clear();
        run(s2, 2000, 0, 0, 12.4, NaN, NaN, NaN, none);
        run(s2, 1000, 900, 0, 14.0, 30, 20, 0.8, none);
        run(s2, 5000, 0, 0, 13.8, 30, 0, 0, none);
        ok(s2.isRunning() && count("stop", null) == 0, "volt ≥ 13 → chưa tính tắt máy");
        // NO DATA cho 010C (NaN) cũng tính là tắt
        run(s2, 2500, NaN, 0, 12.5, NaN, NaN, NaN, none);
        ok(!s2.isRunning(), "010C NO DATA + 0 km/h + volt thấp → tắt");
        // không nhắc ghế sau nếu không mở cửa sau
        ok(count("say", CarInsights.MSG_REAR) == 0, "không mở cửa sau → không nhắc");

        // công tắc tắt
        Session s3 = new Session(new CarInsights.History(), new CarInsights.Weeks());
        s3.enRear = false; s3.enOpen = false; s3.enBatt = false;
        all.clear();
        run(s3, 2000, 0, 0, 12.4, NaN, NaN, NaN, none);
        run(s3, 1000, 900, 0, 14.0, 30, 20, 0.8, rr);
        run(s3, 3000, 0, 0, 12.0, 30, 0, 0, tr);
        run(s3, 6000, 0, 0, 12.0, 30, 0, 0, tr);
        ok(count("say", null) == 0, "tắt công tắc → không nói gì");
        ok(count("stop", null) == 1, "vẫn phát hiện tắt máy (cho sự kiện đỗ)");

        // kết nối giữa chuyến: không có mẫu đề
        Session s4 = new Session(new CarInsights.History(), new CarInsights.Weeks());
        all.clear();
        run(s4, 4000, 2000, 50, 14.0, 80, 30, 5, none);
        ok(count("start", null) == 1 && count("batt", "crank") == 0, "vào giữa chuyến: không ghi mẫu đề");

        // ắc quy: đề thấp 3 lần liên tiếp
        CarInsights.History hh = new CarInsights.History();
        hh.add(1, "crank", 9.0); hh.add(2, "run", 14.0); hh.add(3, "crank", 9.2);
        ok(!hh.lastCranksLow(3, 9.6), "mới 2 lần");
        hh.add(4, "crank", 9.3);
        ok(hh.lastCranksLow(3, 9.6), "3 lần liên tiếp thấp");
        hh.add(5, "crank", 10.5);
        ok(!hh.lastCranksLow(3, 9.6), "lần mới cao thì thôi");
        CarInsights.History fh = new CarInsights.History();
        fh.add(1, "crank", 11.0); fh.add(2, "crank", 10.8); fh.add(3, "run", 14.0);
        ok(!fh.cranksFalling(3, 0.15), "mới 2 lần đề");
        fh.add(4, "crank", 10.6);
        ok(fh.cranksFalling(3, 0.15), "3 lần đề thấp dần");
        fh.add(5, "crank", 10.7);
        ok(!fh.cranksFalling(3, 0.15), "lần mới nhích lên thì thôi");
        for (int i = 0; i < 40; i++) hh.add(10 + i, "run", 14);
        ok(hh.recs.size() == CarInsights.HIST_MAX, "giữ 30 lần");
        CarInsights.History hp = CarInsights.History.parse(hh.serialize());
        ok(hp.recs.size() == 30 && hp.last("run").v == 14.0, "serialize/parse lịch sử");
        ok(CarInsights.History.parse("rác;1,x").recs.isEmpty() && CarInsights.History.parse(null).recs.isEmpty(), "parse rác");
        // đề thấp cảnh báo trong phiên
        CarInsights.History h3 = new CarInsights.History();
        h3.add(1, "crank", 9.0); h3.add(2, "crank", 9.1);
        Session s5 = new Session(h3, new CarInsights.Weeks());
        all.clear();
        run(s5, 3000, 0, 0, 12.0, NaN, NaN, NaN, none);
        tick(s5, 100, 0, 9.0, NaN, NaN, NaN, false, none);
        tick(s5, 900, 0, 13.5, 30, 10, 0.8, false, none);
        run(s5, 3500, 900, 0, 13.8, 30, 10, 0.8, none);
        ok(count("say", CarInsights.MSG_BATT) == 1, "3 lần đề < 9,6 V → cảnh báo");
        // sạc yếu khi chạy 60 s
        Session s6 = new Session(new CarInsights.History(), new CarInsights.Weeks());
        all.clear();
        run(s6, 2000, 0, 0, 12.4, NaN, NaN, NaN, none);
        run(s6, 5000, 900, 0, 14.0, 30, 10, 0.8, none);
        run(s6, 59000, 1500, 30, 12.8, 80, 20, 1, none);
        ok(count("say", CarInsights.MSG_BATT) == 0, "59 s chưa cảnh báo");
        run(s6, 2000, 1500, 30, 12.8, 80, 20, 1, none);
        ok(count("say", CarInsights.MSG_BATT) == 1, "chạy < 13 V liên tục 60 s → cảnh báo");

        // ---- đỗ nổ máy lâu ----
        Session s7 = new Session(new CarInsights.History(), new CarInsights.Weeks());
        all.clear();
        run(s7, 2000, 0, 0, 12.4, NaN, NaN, NaN, none);
        run(s7, 299000, 800, 0, 14.0, 80, 10, 0.6, none);
        ok(count("say", null) == 0, "chưa đủ 5 phút");
        run(s7, 2000, 800, 0, 14.0, 80, 10, 0.6, none);
        ok(count("say", null) == 1, "đỗ nổ máy 5 phút → nói 1 lần");
        String sp = null; for (Event e : all) if (e.type.equals("say")) sp = e.text;
        ok(sp.contains("5 phút") && sp.contains("ml"), "câu có số ml: " + sp);
        ok(s7.idleMl() > 40 && s7.idleMl() < 70, "0,6 l/h × 5 phút ≈ 50 ml, ra " + s7.idleMl());
        run(s7, 60000, 800, 0, 14.0, 80, 10, 0.6, none);
        ok(count("say", null) == 1, "không nói lại");
        ok(wk.current(T).idles == 0 && s7.weeks.current(T).idles == 1, "đỗ lâu tính 1 lần vào điểm tuần");
        ok(CarInsights.idleSpeech(NaN).equals("Xe đã nổ máy đứng yên 5 phút"), "không biết lượng xăng thì bỏ số");
        ok(CarInsights.idleSpeech(52).contains("50 ml"), "làm tròn 10 ml");
        ok(!CarInsights.idleSpeech(52).contains("đồng"), "không quy ra tiền");

        // ---- điểm lái ----
        Session s8 = new Session(new CarInsights.History(), new CarInsights.Weeks());
        all.clear();
        run(s8, 2000, 0, 0, 12.4, NaN, NaN, NaN, none);
        run(s8, 2000, 900, 60, 14.0, 80, 10, 0.6, none);
        double[] sp8 = {60, 60, 60, 40, 38, 38};   // 500 ms/tick: 60→40 trong 0,5 s = -40 km/h/s
        for (double v : sp8) tick(s8, 2000, v, 14, 80, 20, 1, false, none);
        ok(s8.weeks.current(T).brakes == 1, "phanh gấp 1 lần, ra " + s8.weeks.current(T).brakes);
        double[] sp9 = {38, 38, 50, 52, 52};       // +24 km/h/s
        for (double v : sp9) tick(s8, 2000, v, 14, 80, 20, 1, false, none);
        ok(s8.weeks.current(T).accels == 1, "tăng tốc gấp 1 lần");
        for (int i = 0; i < 20; i++) tick(s8, 2000, 60, 14, 80, 20, 1, true, none);   // ~10 s quá tốc
        ok(s8.weeks.current(T).overSec >= 9, "đếm giây quá tốc độ");
        // phanh êm không tính
        Session s9 = new Session(new CarInsights.History(), new CarInsights.Weeks());
        run(s9, 2000, 0, 0, 12.4, NaN, NaN, NaN, none);
        run(s9, 2000, 900, 60, 14.0, 80, 10, 0.6, none);
        double v = 60;
        for (int i = 0; i < 12; i++) { tick(s9, 2000, v, 14, 80, 20, 1, false, none); v -= 3; }   // -6 km/h/s
        ok(s9.weeks.current(T).brakes == 0 && s9.weeks.current(T).accels == 0, "giảm tốc êm không tính");
        CarInsights.Week w = new CarInsights.Week(20261207);
        ok(w.score() == 100, "điểm gốc 100");
        w.brakes = 3;
        ok(w.score() == 91, "3 phanh gấp → 91");
        w.accels = 2; w.idles = 1; w.overSec = 35;
        ok(w.score() == 100 - 9 - 4 - 2 - 3, "trừ dần: " + w.score());
        w.brakes = 100;
        ok(w.score() == 0, "không âm");
        w.brakes = 3;
        ok(w.summary().startsWith("Tuần này ") && w.summary().contains("3 lần phanh gấp"), "tóm tắt: " + w.summary());
        // tuần: thứ Hai–CN
        long sun = java.time.LocalDateTime.of(2026, 12, 13, 12, 0).atZone(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli();
        long mon = java.time.LocalDateTime.of(2026, 12, 7, 0, 5).atZone(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli();
        long nextMon = java.time.LocalDateTime.of(2026, 12, 14, 0, 5).atZone(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli();
        ok(CarInsights.mondayOf(sun) == 20261207 && CarInsights.mondayOf(mon) == 20261207, "CN 13/12 và T2 7/12 cùng tuần");
        ok(CarInsights.mondayOf(nextMon) == 20261214, "T2 14/12 sang tuần mới");
        CarInsights.Weeks ws = new CarInsights.Weeks();
        for (int i = 0; i < 12; i++) ws.current(mon + i * 7L * 86400000L).brakes = i;
        ok(ws.list.size() == CarInsights.WEEKS_MAX, "giữ 8 tuần");
        CarInsights.Weeks wp = CarInsights.Weeks.parse(ws.serialize());
        ok(wp.list.size() == 8 && wp.list.get(7).brakes == 11 && wp.list.get(0).brakes == 4, "serialize/parse tuần");
        ok(CarInsights.Weeks.parse("x;1:2").list.isEmpty(), "parse rác");

        // ---- cửa còn hở ----
        Body b = new Body();
        ok(CarInsights.leftoverSpeech(b) == null, "đóng hết → không nói");
        b.sunroof = true; b.trunk = true;
        ok(CarInsights.leftoverSpeech(b).equals("Cửa sổ trời còn mở. Cốp còn mở"), "cửa sổ trời + cốp");
        Body rl = new Body(); rl.rearLeftMaybe = true;
        ok(rl.rearOpen() && CarInsights.leftoverSpeech(rl).equals("Cửa sau còn mở"), "cửa sau (bit lạ)");

        System.out.println(fails == 0 ? "CarInsightsTest: ALL PASS (" + n + ")" : "CarInsightsTest: " + fails + " FAIL");
        if (fails > 0) System.exit(1);
    }
}

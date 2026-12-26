import com.lamslab.launcher.TripLog;
import java.util.List;

/** 2.1.79: Test TripLog (Java thuần): tích phân km, bỏ chuyến <0.3 km, giữ tối đa 30 chuyến, JSON roundtrip. */
public class TripLogTest {
    static int fails = 0;

    static void eq(Object a, Object b, String m) {
        if (a == null ? b != null : !a.equals(b)) {
            fails++;
            System.out.println("FAIL " + m + ": " + a + " != " + b);
        }
    }

    static void near(double a, double b, double eps, String m) {
        if (Double.isNaN(a) || Math.abs(a - b) > eps) {
            fails++;
            System.out.println("FAIL " + m + ": " + a + " != " + b + " (±" + eps + ")");
        }
    }

    public static void main(String[] args) {
        // 1. Tích phân km + thời gian chạy/đứng + tốc độ TB/max + tiêu hao L/100
        TripLog log = new TripLog();
        long t0 = 1734250000000L;
        // chưa nổ máy, tốc độ 0 -> không bắt đầu chuyến
        log.onTick(t0, 0, 0, Double.NaN);
        eq(log.isActive(), false, "không bắt đầu khi tắt máy & speed=0");

        // nổ máy + chạy 36 km/h trong 100 giây = 1.0 km, rồi đứng yên 20 giây (tổng 120s)
        // lph = 3.6 L/h trong 100s = 0.1 L; 0.0 trong 20s -> tổng 0.1 L / 1.0 km = 10.0 L/100km
        log.onStart(t0);
        eq(log.isActive(), true, "bắt đầu khi nổ máy");
        long t = t0;
        for (int i = 1; i <= 100; i++) {
            t += 1000;
            double spd = i == 50 ? 72.0 : 36.0;
            log.onTick(t, spd, 2000, 3.6);
        }
        // gap quá lớn (>5s) phải bị bỏ qua, không làm vọt km
        t += 20000;
        log.onTick(t, 36.0, 2000, 3.6);
        // đứng yên 20 giây
        for (int i = 1; i <= 20; i++) {
            t += 1000;
            log.onTick(t, 0.0, 800, 0.0);
        }
        TripLog.Trip tr = log.onStop(t);
        eq(tr != null, true, "lưu chuyến >= 0.3 km");
        eq(log.isActive(), false, "tắt máy -> inactive");
        // 99s * 36/3600 + 1s * 72/3600 = 0.99 + 0.02 = 1.01 km
        near(tr.km, 1.01, 0.005, "tích phân km");
        near(tr.maxKmh, 72.0, 0.01, "tốc độ tối đa");
        // 1.01 km trong 120s -> avgKmh = 1.01 / (120/3600) = 30.3 km/h
        near(tr.avgKmh, 30.3, 0.1, "tốc độ trung bình");
        // 100s * 3.6/3600 = 0.10 L -> 0.10 * 100 / 1.01 = 9.90 L/100km
        near(tr.avgL100, 9.90, 0.05, "tiêu hao L/100");
        eq(tr.moveSec, 100, "thời gian chạy");
        eq(tr.idleSec, 20, "thời gian đứng");
        eq(tr.startMs, t0, "giờ bắt đầu");
        eq(tr.endMs, t, "giờ kết thúc");
        eq(log.size(), 1, "số chuyến = 1");

        // 2. Chuyến < 0.3 km bị bỏ
        long t1 = t + 60000;
        log.onTick(t1, 18.0, Double.NaN, Double.NaN);   // bắt đầu nhờ tốc độ > 0 dù rpm NaN
        eq(log.isActive(), true, "bắt đầu khi tốc độ > 0");
        for (int i = 1; i <= 40; i++) {
            t1 += 1000;
            log.onTick(t1, 18.0, Double.NaN, Double.NaN);   // 40s * 18/3600 = 0.20 km < 0.3 km
        }
        TripLog.Trip shortTr = log.onStop(t1);
        eq(shortTr, null, "bỏ chuyến < 0.3 km");
        eq(log.size(), 1, "số chuyến vẫn = 1");

        // 3. Chuyến không có dữ liệu xăng -> avgL100 là NaN, JSON roundtrip giữ NaN
        long t2 = t1 + 60000;
        log.onStart(t2);
        for (int i = 1; i <= 36; i++) {
            t2 += 1000;
            log.onTick(t2, 50.0, 1800, Double.NaN);   // 36s * 50/3600 = 0.50 km
        }
        TripLog.Trip noFuel = log.onStop(t2);
        eq(noFuel != null, true, "lưu chuyến không có fuelLph");
        eq(Double.isNaN(noFuel.avgL100), true, "avgL100 là NaN khi thiếu fuel");
        eq(log.size(), 2, "số chuyến = 2");

        String json = log.toJson();
        TripLog parsed = TripLog.fromJson(json);
        eq(parsed.size(), 2, "JSON roundtrip giữ số chuyến");
        List<TripLog.Trip> list = parsed.list();
        eq(Double.isNaN(list.get(0).avgL100), true, "JSON roundtrip giữ avgL100=NaN");
        near(list.get(0).km, 0.50, 0.005, "JSON roundtrip km chuyến mới nhất");
        near(list.get(1).km, 1.01, 0.005, "JSON roundtrip km chuyến trước");
        near(list.get(1).avgL100, 9.90, 0.05, "JSON roundtrip avgL100");
        eq(list.get(1).moveSec, 100, "JSON roundtrip moveSec");
        eq(list.get(1).idleSec, 20, "JSON roundtrip idleSec");

        // 4. Giữ tối đa 30 chuyến gần nhất
        TripLog cap = new TripLog();
        long base = 1734300000000L;
        for (int k = 1; k <= 35; k++) {
            long s = base + k * 600000L;
            cap.onStart(s);
            for (int i = 1; i <= 40; i++) {
                cap.onTick(s + i * 1000L, 36.0 + k, 2000, 5.0);   // >= 0.4 km
            }
            TripLog.Trip saved = cap.onStop(s + 40000L);
            eq(saved != null, true, "chuyến #" + k + " được lưu");
        }
        eq(cap.size(), 30, "giữ tối đa 30 chuyến");
        // Chuyến mới nhất là #35 (maxKmh = 71), cũ nhất còn lại là #6 (maxKmh = 42)
        near(cap.list().get(0).maxKmh, 71.0, 0.01, "chuyến mới nhất là #35");
        near(cap.list().get(29).maxKmh, 42.0, 0.01, "chuyến cũ nhất giữ lại là #6");

        // JSON lỗi / rỗng không crash
        eq(TripLog.fromJson(null).size(), 0, "fromJson null");
        eq(TripLog.fromJson("").size(), 0, "fromJson empty");
        eq(TripLog.fromJson("not json").size(), 0, "fromJson garbage");

        // Định dạng thời lượng
        eq(TripLog.fmtDuration(45), "45 giây", "fmtDuration giây");
        eq(TripLog.fmtDuration(720), "12 phút", "fmtDuration phút");
        eq(TripLog.fmtDuration(5100), "1g 25p", "fmtDuration giờ+phút");

        System.out.println(fails == 0 ? "TripLogTest OK" : "TripLogTest FAIL " + fails);
        if (fails > 0) System.exit(1);
    }
}

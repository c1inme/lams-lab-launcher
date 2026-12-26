import com.lamslab.launcher.DriveScore;
import com.lamslab.launcher.TripLog;
import java.util.ArrayList;
import java.util.List;

/**
 * 2.1.80 (T02): Test DriveScore + tương thích JSON TripLog mới/cũ (Java thuần).
 */
public class DriveScoreTest {
    static int fails = 0;

    static void eq(Object a, Object b, String m) {
        if (a == null ? b != null : !a.equals(b)) {
            fails++;
            System.out.println("FAIL " + m + ": " + a + " != " + b);
        }
    }

    static void check(boolean cond, String m) {
        if (!cond) {
            fails++;
            System.out.println("FAIL " + m);
        }
    }

    public static void main(String[] args) {
        // 1. Phanh 50 -> 20 km/h trong 2 s = 1 phanh gấp (giãn 5 s không đếm trùng)
        DriveScore ds = new DriveScore();
        long t = 1_700_000_000_000L;
        ds.onTick(t, 50, 1800, 20, 60, 85);
        t += 1000; ds.onTick(t, 35, 1400, 10, 60, 85);
        t += 1000; ds.onTick(t, 20, 1100, 5, 60, 85);   // dv=-30 km/h / 2s = -4.17 m/s^2 <= -3.0 -> +1 phanh gấp
        t += 1000; ds.onTick(t, 8, 900, 5, 60, 85);     // dv=-27 km/h / 2s nhưng mới cách 1 s < 5 s -> không đếm thêm
        eq(ds.harshBrk(), 1, "phanh 50->20 trong 2s = 1 phanh gấp");
        eq(ds.harshAcc(), 0, "phanh không sinh tăng tốc gắt");

        // 2. Tăng đều = 0 sự kiện, đứng chờ kẹt xe = 0 phạt, chạy >= 1 km -> 100 điểm
        DriveScore smooth = new DriveScore();
        t = 1_700_000_100_000L;
        for (int i = 0; i <= 30; i++) {   // tăng đều 0 -> 60 km/h trong 30 s (a = 0.56 m/s^2)
            smooth.onTick(t + i * 1000L, i * 2.0, 1800, 25, 60, 90);
        }
        t += 30_000L;
        // Chạy đều 60 km/h trong 75 s -> ~1.25 km
        for (int i = 1; i <= 75; i++) {
            smooth.onTick(t + i * 1000L, 60.0, 2000, 25, 60, 90);
        }
        t += 75_000L;
        // Giảm tốc êm 60 -> 0 km/h trong 15 s (a = -1.11 m/s^2) trước khi dừng đèn đỏ/kẹt xe
        for (int i = 1; i <= 15; i++) {
            smooth.onTick(t + i * 1000L, 60.0 - i * 4.0, 1400, 12, 60, 90);
        }
        t += 15_000L;
        // Đứng chờ kẹt xe 180 s (0 km/h, 750 RPM) -> không trừ điểm
        for (int i = 1; i <= 180; i++) {
            smooth.onTick(t + i * 1000L, 0.0, 750, 12, 60, 90);
        }
        eq(smooth.harshAcc(), 0, "tăng đều = 0 tăng tốc gắt");
        eq(smooth.harshBrk(), 0, "tăng đều = 0 phanh gấp");
        eq(smooth.overSec(), 0, "chạy đúng biển = 0s vượt tốc");
        eq(smooth.rpmHiSec(), 0, "tua ổn = 0s vòng tua cao");
        check(smooth.km() >= 1.0, "quãng đường >= 1 km");
        eq(smooth.score(), 100, "lái êm + kẹt xe vẫn 100 điểm");

        // 3. Tăng tốc gắt (20 -> 45 km/h trong 2 s: a = 3.47 m/s^2 >= 2.5)
        DriveScore acc = new DriveScore();
        t = 1_700_000_200_000L;
        acc.onTick(t, 20, 1800, 30, -1, 90);
        acc.onTick(t + 1000, 33, 2800, 60, -1, 90);
        acc.onTick(t + 2000, 45, 3200, 65, -1, 90);
        eq(acc.harshAcc(), 1, "tăng 20->45 trong 2s = 1 tăng tốc gắt");

        // 4. Vượt giới hạn tốc độ 6 s = có overSec; vượt 3 s = 0; không có limit (<=0) = 0
        DriveScore ov = new DriveScore();
        t = 1_700_000_300_000L;
        // Không có biển (-1), chạy 90 km/h trong 10 s -> không tính vượt tốc
        for (int i = 0; i <= 10; i++) ov.onTick(t + i * 1000L, 90.0, 2200, 30, -1, 90);
        eq(ov.overSec(), 0, "không có limit -> overSec=0");
        t += 11_000L;
        // Có biển 50, vượt 60 (>55) chỉ 3 s rồi giảm -> không tính
        for (int i = 0; i < 3; i++) ov.onTick(t + i * 1000L, 60.0, 2000, 25, 50, 90);
        t += 3000L;
        ov.onTick(t, 50.0, 1800, 20, 50, 90);
        eq(ov.overSec(), 0, "vượt limit < 5 s -> overSec=0");
        // Có biển 50, vượt 60 (>55) liên tục 6 s (7 mẫu cách nhau 1 s) -> overSec == 6
        for (int i = 1; i <= 7; i++) ov.onTick(t + i * 1000L, 60.0, 2000, 25, 50, 90);
        check(ov.overSec() >= 5, "vượt limit 6 s phải có overSec >= 5 (got " + ov.overSec() + ")");
        eq(ov.overSec(), 6, "vượt limit 6 s -> overSec=6");

        // 5. Vòng tua cao (nóng > 3500; nguội < 60°C > 2500) + đạp ga máy nguội (thr >= 50%)
        DriveScore rpm = new DriveScore();
        t = 1_700_000_400_000L;
        rpm.onTick(t, 40, 2000, 20, -1, 45);
        for (int i = 1; i <= 10; i++) {
            // nước 45°C (<60), rpm 2800 (>2500), thr 60% (>=50)
            rpm.onTick(t + i * 1000L, 40, 2800, 60, -1, 45);
        }
        eq(rpm.rpmHiSec(), 10, "máy nguội rpm 2800 trong 10 s -> rpmHiSec=10");
        eq(rpm.coldRev(), 1, "đạp ga máy nguội giãn 10 s -> coldRev=1");

        // 6. Chuyến < 1 km = không chấm (score == -1)
        DriveScore shortTrip = new DriveScore();
        t = 1_700_000_500_000L;
        for (int i = 0; i <= 50; i++) {
            shortTrip.onTick(t + i * 1000L, 36.0, 1800, 20, 50, 90);   // 50s * 36/3600 = 0.5 km < 1 km
        }
        check(shortTrip.km() < 1.0, "chuyến ngắn < 1 km");
        eq(shortTrip.score(), -1, "chuyến < 1 km trả -1 (không chấm)");

        // 7. Chuẩn hoá theo 10 km + kẹp điểm 0..100
        DriveScore norm10 = new DriveScore();
        t = 1_700_000_600_000L;
        // 1 phanh gấp rồi chạy đều tới đúng 10 km (72 km/h trong 500 s = 10 km)
        norm10.onTick(t, 50, 2000, 20, -1, 90);
        norm10.onTick(t + 1000, 35, 1500, 10, -1, 90);
        norm10.onTick(t + 2000, 20, 1200, 5, -1, 90);
        eq(norm10.harshBrk(), 1, "1 phanh gấp trên chuyến chuẩn hoá 10 km");
        eq(norm10.scoreForKm(10.0), 94, "1 phanh gấp / 10 km = 94 điểm");
        eq(norm10.scoreForKm(5.0), 88, "1 phanh gấp / 5 km = 88 điểm");

        // Kẹp 0..100: rất nhiều phanh gấp trên quãng đường 1.2 km -> kẹp về 0
        DriveScore clamp = new DriveScore();
        t = 1_700_000_700_000L;
        for (int rep = 0; rep < 6; rep++) {
            long base = t + rep * 10_000L;
            clamp.onTick(base, 50, 2000, 20, -1, 90);
            clamp.onTick(base + 1000, 35, 1500, 10, -1, 90);
            clamp.onTick(base + 2000, 20, 1100, 5, -1, 90);
            clamp.onTick(base + 5000, 30, 1600, 20, -1, 90);
            clamp.onTick(base + 8000, 40, 1800, 20, -1, 90);
        }
        check(clamp.harshBrk() >= 5, "nhiều phanh gấp");
        int scClamp = clamp.scoreForKm(1.2);
        eq(scClamp, 0, "điểm phạt lớn kẹp về 0");

        // 8. Xếp hạng & câu tới nơi
        eq(DriveScore.rank(95), "Êm như ru", "rank >= 90");
        eq(DriveScore.rank(85), "Tốt", "rank 80..89");
        eq(DriveScore.rank(75), "Khá", "rank 70..79");
        eq(DriveScore.rank(65), "Cần êm hơn", "rank < 70");
        eq(DriveScore.rank(-1), "", "rank -1");

        String sp1 = DriveScore.arriveSpeech(88, 83, 1, 0, 0);
        check(sp1.contains("88") && sp1.contains("hơn hôm qua 5 điểm") && sp1.contains("phanh gấp 1 lần"),
                "arriveSpeech hơn hôm qua + phanh gấp: " + sp1);
        String sp2 = DriveScore.arriveSpeech(80, 86, 0, 0, 0);
        check(sp2.contains("thấp hơn hôm qua 6 điểm"), "arriveSpeech thấp hơn hôm qua: " + sp2);
        eq(DriveScore.arriveSpeech(-1, 85, 0, 0, 0), "", "arriveSpeech rỗng khi không chấm");

        // 8b. 2.1.87: tripSummarySpeech gọn – chỉ điểm; phanh gấp chỉ nhắc khi >= 3 lần
        String ts1 = DriveScore.tripSummarySpeech(86, 82, 1);
        check(ts1.contains("điểm lái 86") && ts1.contains("hơn hôm qua 4 điểm") && !ts1.contains("hanh gấp")
                && !ts1.contains("cây số") && !ts1.contains("lít"), "tripSummarySpeech brk 1 không nhắc phanh: " + ts1);
        String ts2 = DriveScore.tripSummarySpeech(70, -1, 4);
        check(ts2.contains("Phanh gấp 4 lần") && ts2.contains("điểm lái 70"), "tripSummarySpeech brk 4 nhắc phanh: " + ts2);
        check(!DriveScore.tripSummarySpeech(90, 90, 2).contains("hanh gấp"), "tripSummarySpeech brk 2 không nhắc");
        eq(DriveScore.tripSummarySpeech(-1, 85, 5), "", "tripSummarySpeech score -1 rỗng");

        // 9. TripLog tương thích JSON cũ + lưu trường mới + DriveScore.summarize
        String oldJson = "[{\"startMs\":1734250000000,\"endMs\":1734250600000,\"km\":2.500,\"avgKmh\":30.0,\"maxKmh\":50.0,\"avgL100\":8.50,\"moveSec\":300,\"idleSec\":60}]";
        TripLog oldLog = TripLog.fromJson(oldJson);
        eq(oldLog.size(), 1, "đọc JSON cũ giữ nguyên 1 chuyến");
        eq(oldLog.list().get(0).score, -1, "JSON cũ -> score=-1");
        eq(oldLog.list().get(0).driver, "", "JSON cũ -> driver rỗng");

        TripLog newLog = new TripLog();
        long nowMs = 1_765_872_000_000L;   // 16/12/2025 ~15:00
        long yestMs = nowMs - 24 * 3600_000L;
        newLog.onStart(yestMs - 600_000L);
        for (int i = 1; i <= 100; i++) newLog.onTick(yestMs - 600_000L + i * 1000L, 54.0, 2000, 5.0);
        TripLog.Trip ty = newLog.onStop(yestMs);
        ty.score = 82; ty.harshBrk = 2; ty.harshAcc = 1; ty.overSec = 15; ty.rpmHiSec = 10; ty.driver = "Bác tài";

        newLog.onStart(nowMs - 600_000L);
        for (int i = 1; i <= 100; i++) newLog.onTick(nowMs - 600_000L + i * 1000L, 54.0, 2000, 5.0);
        TripLog.Trip tt = newLog.onStop(nowMs);
        tt.score = 90; tt.harshBrk = 1; tt.harshAcc = 0; tt.overSec = 0; tt.rpmHiSec = 5; tt.driver = "Bác \"tài\", chủ xe";

        TripLog rt = TripLog.fromJson(newLog.toJson());
        eq(rt.size(), 2, "JSON mới roundtrip giữ 2 chuyến");
        TripLog.Trip r0 = rt.list().get(0);
        eq(r0.score, 90, "roundtrip score");
        eq(r0.harshBrk, 1, "roundtrip harshBrk");
        eq(r0.rpmHiSec, 5, "roundtrip rpmHiSec");
        eq(r0.driver, "Bác \"tài\", chủ xe", "roundtrip driver có dấu ngoặc & phẩy");

        DriveScore.Summary sum = DriveScore.summarize(rt.list(), nowMs);
        eq(sum.todayAvg, 90, "summary todayAvg");
        eq(sum.yesterdayAvg, 82, "summary yesterdayAvg");
        eq(sum.avg7d, 86, "summary avg7d");
        check(!sum.topIssues.isEmpty() && sum.topIssues.get(0).contains("Phanh gấp 3 lần"),
                "summary lỗi hay gặp #1 là phanh gấp 3 lần: " + sum.topIssues);

        // 10. 2.2.1 (T01): onGear / lowGearPct + tripSummarySpeech mở rộng
        DriveScore gs = new DriveScore();
        eq(gs.lowGearPct(), 0, "chưa có mẫu -> lowGearPct=0");
        long gt = 1_700_001_000_000L;
        gs.onGear(gt, 1, 15.0);
        // 60 s ở số 1–2 (kmh > 3)
        for (int i = 1; i <= 60; i++) gs.onGear(gt + i * 1000L, (i % 2 == 0) ? 2 : 1, 18.0);
        gt += 60_000L;
        // 50 s đứng yên (kmh = 0 <= 3) dù đang D1 -> KHÔNG tính
        for (int i = 1; i <= 50; i++) gs.onGear(gt + i * 1000L, 1, 0.0);
        gt += 50_000L;
        // 40 s ở số 4 (kmh = 50) -> tính vào moving, không tính low
        for (int i = 1; i <= 40; i++) gs.onGear(gt + i * 1000L, 4, 50.0);
        gt += 40_000L;
        eq(gs.lowGearPct(), 60, "60s số 1-2 / 100s chạy (bỏ 50s đứng yên) -> 60%");
        // gap > MAX_GAP_MS bị bỏ qua, gear = -1 lúc chạy 40 km/h vẫn tính moving (20 s -> 60/120 = 50%)
        gt += 10_000L;
        gs.onGear(gt, -1, 40.0);
        for (int i = 1; i <= 20; i++) gs.onGear(gt + i * 1000L, -1, 40.0);
        eq(gs.lowGearPct(), 50, "thêm 20s gear=-1 đang chạy -> 60/120 = 50%");
        gs.reset();
        eq(gs.lowGearPct(), 0, "reset -> lowGearPct=0");

        String tsJam = DriveScore.tripSummarySpeech(86, 82, 0, 4.5, 68);
        check(tsJam.contains("Chuyến này 68% thời gian ở số 1, 2 vì kẹt xe nên hao xăng hơn thường."),
                "tripSummarySpeech km>=3 & lowGearPct>=60 nối câu kẹt xe: " + tsJam);
        check(!DriveScore.tripSummarySpeech(86, 82, 0, 2.9, 80).contains("số 1, 2"),
                "tripSummarySpeech km<3 không nối câu số 1, 2");
        check(!DriveScore.tripSummarySpeech(86, 82, 0, 5.0, 59).contains("số 1, 2"),
                "tripSummarySpeech lowGearPct<60 không nối câu số 1, 2");
        eq(DriveScore.tripSummarySpeech(-1, 82, 0, 5.0, 80), "", "tripSummarySpeech score -1 vẫn rỗng");

        System.out.println(fails == 0 ? "DriveScoreTest OK" : "DriveScoreTest FAIL " + fails);
        if (fails > 0) System.exit(1);
    }
}

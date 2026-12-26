import com.lamslab.launcher.DriveScore;
import com.lamslab.launcher.SysFeatures;

public class SilentUpdateTest {
    static int fails = 0, n = 0;

    static void ok(boolean c, String m) {
        n++;
        if (!c) {
            fails++;
            System.out.println("FAIL: " + m);
        }
    }

    static boolean eqD(double a, double b) {
        if (Double.isNaN(a) && Double.isNaN(b)) return true;
        return Math.abs(a - b) < 1e-3;
    }

    public static void main(String[] a) throws Exception {
        // 1. retryDelayMs: 5, 10, 20, 40, 60 s rồi 5 phút; quá 20 lần → -1
        ok(SysFeatures.AutoUpdate.retryDelayMs(0) == 5000L, "lanHut=0 → 5s");
        ok(SysFeatures.AutoUpdate.retryDelayMs(1) == 5000L, "lanHut=1 → 5s");
        ok(SysFeatures.AutoUpdate.retryDelayMs(2) == 10000L, "lanHut=2 → 10s");
        ok(SysFeatures.AutoUpdate.retryDelayMs(3) == 20000L, "lanHut=3 → 20s");
        ok(SysFeatures.AutoUpdate.retryDelayMs(4) == 40000L, "lanHut=4 → 40s");
        ok(SysFeatures.AutoUpdate.retryDelayMs(5) == 60000L, "lanHut=5 → 60s");
        ok(SysFeatures.AutoUpdate.retryDelayMs(6) == 300000L, "lanHut=6 → 5p");
        ok(SysFeatures.AutoUpdate.retryDelayMs(15) == 300000L, "lanHut=15 → 5p");
        ok(SysFeatures.AutoUpdate.retryDelayMs(20) == 300000L, "lanHut=20 → 5p");
        ok(SysFeatures.AutoUpdate.retryDelayMs(21) == -1L, "lanHut=21 → -1");
        ok(SysFeatures.AutoUpdate.retryDelayMs(99) == -1L, "lanHut=99 → -1");

        // 2. canInstallNow & deferReason
        ok(SysFeatures.AutoUpdate.canInstallNow(true, true, true, true, false, false, false), "cài luôn khi đủ điều kiện");
        ok(SysFeatures.AutoUpdate.deferReason(false, false, false) == null, "không hoãn → null");
        ok(!SysFeatures.AutoUpdate.canInstallNow(false, true, true, true, false, false, false), "thiếu quyền hệ thống");
        ok(!SysFeatures.AutoUpdate.canInstallNow(true, false, true, true, false, false, false), "công tắc tự cập nhật tắt");
        ok(!SysFeatures.AutoUpdate.canInstallNow(true, true, false, true, false, false, false), "không có bản mới");
        ok(!SysFeatures.AutoUpdate.canInstallNow(true, true, true, false, false, false, false), "APK chưa tải/kiểm xong");
        ok(!SysFeatures.AutoUpdate.canInstallNow(true, true, true, true, true, false, false), "số R → hoãn");
        ok("số R".equals(SysFeatures.AutoUpdate.deferReason(true, false, false)), "lý do số R");
        ok(!SysFeatures.AutoUpdate.canInstallNow(true, true, true, true, false, true, false), "cuộc gọi → hoãn");
        ok("cuộc gọi".equals(SysFeatures.AutoUpdate.deferReason(false, true, false)), "lý do cuộc gọi");
        ok(!SysFeatures.AutoUpdate.canInstallNow(true, true, true, true, false, false, true), "đang đọc lời nói → hoãn");
        ok("đang đọc lời nói".equals(SysFeatures.AutoUpdate.deferReason(false, false, true)), "lý do đang đọc lời nói");
        ok("số R".equals(SysFeatures.AutoUpdate.deferReason(true, true, true)), "ưu tiên lý do số R");

        // 3. Banner sau cập nhật (installingVc vs myVc)
        ok(!SysFeatures.AutoUpdate.shouldShowUpdatedBanner(0, 192), "không có pref → không báo");
        ok(!SysFeatures.AutoUpdate.shouldShowUpdatedBanner(193, 192), "vc nhỏ hơn → không báo");
        ok(SysFeatures.AutoUpdate.shouldShowUpdatedBanner(192, 192), "vc bằng → báo");
        ok(SysFeatures.AutoUpdate.shouldShowUpdatedBanner(192, 195), "vc lớn hơn → báo");

        // 4. Kiểm cache APK
        ok(SysFeatures.AutoUpdate.isApkCacheValid(192, 192, 192, true), "APK cache hợp lệ");
        ok(!SysFeatures.AutoUpdate.isApkCacheValid(192, 192, 192, false), "file không tồn tại");
        ok(!SysFeatures.AutoUpdate.isApkCacheValid(191, 192, 192, true), "bản mới hơn → tải lại");
        ok(!SysFeatures.AutoUpdate.isApkCacheValid(192, 192, 191, true), "archive vc sai → xoá tải lại");
        ok(!SysFeatures.AutoUpdate.isApkCacheValid(192, 192, -1, true), "archive lỗi → xoá tải lại");
        ok(!SysFeatures.AutoUpdate.isApkCacheValid(0, 0, 0, true), "targetVc=0 → không hợp lệ");

        // 5. Radio auto-resume (cửa sổ 2 phút)
        long t0 = 1766640000000L;
        ok(SysFeatures.AutoUpdate.shouldResumeRadio(true, t0, t0 + 10000L), "Radio đang phát, sau 10s → phát tiếp");
        ok(SysFeatures.AutoUpdate.shouldResumeRadio(true, t0, t0 + 119999L), "Radio biên 119.999s → phát tiếp");
        ok(!SysFeatures.AutoUpdate.shouldResumeRadio(true, t0, t0 + 120000L), "Radio đúng 2 phút → hết hạn");
        ok(!SysFeatures.AutoUpdate.shouldResumeRadio(false, t0, t0 + 5000L), "Radio trước đó không phát → không phát");
        ok(!SysFeatures.AutoUpdate.shouldResumeRadio(true, 0L, t0), "thiếu mốc giờ → không phát");
        ok(!SysFeatures.AutoUpdate.shouldResumeRadio(true, t0 + 1000L, t0), "giờ lùi → không phát");

        // 6. Cài giữa chuyến (cửa sổ 3 phút)
        ok(SysFeatures.AutoUpdate.isMidTripUpdateRestart(192, 192, t0, t0 + 15000L), "mở lại sau 15s → nối chuyến");
        ok(SysFeatures.AutoUpdate.isMidTripUpdateRestart(192, 193, t0, t0 + 179999L), "mở lại biên 2p59.999s → nối chuyến");
        ok(!SysFeatures.AutoUpdate.isMidTripUpdateRestart(192, 192, t0, t0 + 180000L), "quá 3 phút → hết hạn nối chuyến");
        ok(!SysFeatures.AutoUpdate.isMidTripUpdateRestart(192, 191, t0, t0 + 10000L), "chưa lên đúng vc → không nối");
        ok(!SysFeatures.AutoUpdate.isMidTripUpdateRestart(0, 192, t0, t0 + 10000L), "không có installingVc → không nối");

        // 7. Chào & bật nhạc lần đầu sau tự cập nhật
        ok(!SysFeatures.AutoUpdate.shouldBootGreet(true, true, true), "đã chào trước cập nhật → không chào lại");
        ok(SysFeatures.AutoUpdate.shouldBootGreet(true, false, false), "chưa chào trước cập nhật → vẫn chào 1 lần");
        ok(SysFeatures.AutoUpdate.shouldBootGreet(false, false, true), "khởi động thường fresh → chào");
        ok(!SysFeatures.AutoUpdate.shouldBootGreet(false, false, false), "khởi động thường không fresh → không chào");

        ok(!SysFeatures.AutoUpdate.shouldBootMusic(true, true, true, false), "đã bật nhạc trước cập nhật → không bật lại");
        ok(SysFeatures.AutoUpdate.shouldBootMusic(true, false, false, false), "chưa bật nhạc trước cập nhật → vẫn bật 1 lần");
        ok(!SysFeatures.AutoUpdate.shouldBootMusic(true, false, true, true), "đang khôi phục Radio → không bật app nhạc đè lên");
        ok(SysFeatures.AutoUpdate.shouldBootMusic(false, false, true, false), "khởi động thường → bật nhạc");

        // 8. Điểm lái gộp khớp công thức DriveScore
        ok(SysFeatures.AutoUpdate.combinedDriveScore(0.9, 0, 0, 0, 0, 0) == -1, "chuyến < 1km → -1");
        DriveScore ds = new DriveScore();
        int expected5km = ds.scoreForKm(5.0);
        ok(SysFeatures.AutoUpdate.combinedDriveScore(5.0, 0, 0, 0, 0, 0) == expected5km && expected5km == 100, "không lỗi → 100đ");
        // 10 km, 1 phanh gấp (-6), 1 ga gắt (-4), 20s vượt tốc (-2), 10s vòng tua cao (-1), 1 máy nguội (-3) = -16 → 84đ
        ok(SysFeatures.AutoUpdate.combinedDriveScore(10.0, 1, 1, 1, 20, 10) == 84, "điểm lái gộp đúng công thức (84đ)");
        ok(SysFeatures.AutoUpdate.combinedDriveScore(2.0, 10, 10, 5, 100, 100) == 0, "kẹp sàn 0đ");

        // 9. TripSnapshot JSON round-trip (cài giữa chuyến)
        SysFeatures.AutoUpdate.TripSnapshot s = new SysFeatures.AutoUpdate.TripSnapshot();
        s.savedAtMs = t0;
        s.tripActive = true;
        s.tripStartMs = t0 - 1800000L;
        s.tripKm = 14.375;
        s.tripMaxKmh = 78.5;
        s.tripLiters = 1.425;
        s.tripHasFuel = true;
        s.tripMoveMs = 1200000L;
        s.tripIdleMs = 300000L;
        s.gpsTripKm = 14.12;
        s.dsHasData = true;
        s.dsKm = 14.3;
        s.dsHarshAcc = 1;
        s.dsHarshBrk = 2;
        s.dsColdRev = 1;
        s.dsOverSec = 15;
        s.dsRpmHiSec = 8;
        s.driveStartEpochMs = t0 - 2400000L;
        s.fuelL = 31.5;
        s.fuelBurnL = 0.85;
        s.crewManual = "family";
        s.crewNow = "kid";
        s.crewChipShown = true;
        s.kidConfirmed = true;
        s.kidVeto = false;
        s.bleCrewLatch = 2;
        s.rearDoors = 1;
        s.sessKnownGreet = true;
        s.sessRidersCsv = "AA:BB:CC:DD:EE:FF,00:11:22:33:44:55";
        s.avatarPartyCount = 4;
        s.avatarPartyMembersCsv = "Bác tài|Vợ|Bé lớn|Bé nhỏ";
        s.arriveGreeted = false;
        s.stopGreeted = false;
        s.partyPromptShownTrip = true;
        s.partyLoggedTrip = true;
        s.partyGreetedKidsTrip = true;
        s.tripIgnOnEpochMs = t0 - 1800000L;

        String json = s.toJson();
        SysFeatures.AutoUpdate.TripSnapshot p = SysFeatures.AutoUpdate.TripSnapshot.fromJson(json);
        ok(p != null, "parse TripSnapshot không null");
        if (p != null) {
            ok(p.savedAtMs == s.savedAtMs && p.tripActive, "savedAtMs & tripActive");
            ok(p.tripStartMs == s.tripStartMs && eqD(p.tripKm, s.tripKm) && eqD(p.tripMaxKmh, s.tripMaxKmh), "tripStart/km/maxKmh");
            ok(eqD(p.tripLiters, s.tripLiters) && p.tripHasFuel && p.tripMoveMs == s.tripMoveMs && p.tripIdleMs == s.tripIdleMs, "tripLiters/move/idle");
            ok(eqD(p.gpsTripKm, s.gpsTripKm), "gpsTripKm");
            ok(p.dsHasData && eqD(p.dsKm, s.dsKm) && p.dsHarshAcc == 1 && p.dsHarshBrk == 2 && p.dsColdRev == 1 && p.dsOverSec == 15 && p.dsRpmHiSec == 8, "driveScore carry");
            ok(p.driveStartEpochMs == s.driveStartEpochMs, "driveStartEpochMs");
            ok(eqD(p.fuelL, 31.5) && eqD(p.fuelBurnL, 0.85), "fuelL & fuelBurnL");
            ok("family".equals(p.crewManual) && "kid".equals(p.crewNow) && p.crewChipShown && p.kidConfirmed && !p.kidVeto, "party/crew flags");
            ok(p.bleCrewLatch == 2 && p.rearDoors == 1 && p.sessKnownGreet && s.sessRidersCsv.equals(p.sessRidersCsv), "ble/riders");
            ok(p.avatarPartyCount == 4 && s.avatarPartyMembersCsv.equals(p.avatarPartyMembersCsv), "avatarParty escaped quote");
            ok(p.partyPromptShownTrip && p.partyLoggedTrip && p.partyGreetedKidsTrip && p.tripIgnOnEpochMs == s.tripIgnOnEpochMs, "party trip flags");
        }

        // TripSnapshot với giá trị null / NaN / JSON hỏng
        SysFeatures.AutoUpdate.TripSnapshot s2 = new SysFeatures.AutoUpdate.TripSnapshot();
        s2.savedAtMs = t0;
        s2.tripActive = true;
        s2.crewManual = null;
        s2.avatarPartyMembersCsv = null;
        s2.fuelL = Double.NaN;
        SysFeatures.AutoUpdate.TripSnapshot p2 = SysFeatures.AutoUpdate.TripSnapshot.fromJson(s2.toJson());
        ok(p2 != null && p2.crewManual == null && p2.avatarPartyMembersCsv == null && Double.isNaN(p2.fuelL), "null/NaN roundtrip");
        ok(SysFeatures.AutoUpdate.TripSnapshot.fromJson(null) == null, "null json → null");
        ok(SysFeatures.AutoUpdate.TripSnapshot.fromJson("") == null, "empty json → null");
        ok(SysFeatures.AutoUpdate.TripSnapshot.fromJson("not-json") == null, "bad json → null");

        System.out.println(fails == 0 ? "SilentUpdateTest: ALL PASS (" + n + ")" : "SilentUpdateTest: " + fails + " FAIL");
        if (fails > 0) System.exit(1);
    }
}

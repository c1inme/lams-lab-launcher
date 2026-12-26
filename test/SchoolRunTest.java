import com.lamslab.launcher.SchoolRun;

import java.util.List;

/** 2.2.5 (T06 lượt 2): Unit test mô phỏng đúng chuỗi sự kiện đưa con đi học + quên cặp + tắt khoá còn đồ. */
public class SchoolRunTest {
    static int pass = 0, fail = 0;

    static void ok(boolean c, String m) {
        if (c) pass++;
        else { fail++; System.out.println("FAIL: " + m); }
    }

    public static void main(String[] args) {
        final int T710 = 7 * 60 + 10;   // 07:10 sáng ngày thường
        final int T1645 = 16 * 60 + 45; // 16:45 chiều ngày thường
        final int T1030 = 10 * 60 + 30; // 10:30 ngoài khung giờ đưa đón

        // 1. Chuỗi thực tế lấy cặp ĐÚNG (trường 1 bé lớn lấy cặp, trường 2 bác tài lấy cặp trước rồi mở cửa phụ, đỗ >2 phút)
        {
            SchoolRun sr = new SchoolRun();
            long t = 1000L;
            sr.update(false, false, false, false, 0, true, t, true, T710);
            // 2 bé quăng 2 cặp vào ghế sau (cửa sau trái & cửa sau phải)
            t += 1000; sr.update(true, false, false, false, 0, true, t, true, T710);
            t += 2000; sr.update(false, false, false, false, 0, true, t, true, T710);
            t += 1000; sr.update(false, true, false, false, 0, true, t, true, T710);
            t += 2000; sr.update(false, false, false, false, 0, true, t, true, T710);
            ok(sr.rearItems() == 2, "2 cặp ở ghế sau: " + sr.rearItems());
            ok("có đồ (2)".equals(sr.rearItemsStatusVi()), "status ghế sau: " + sr.rearItemsStatusVi());
            // 2 bé lên ghế phụ (cửa phụ mở→đóng + cảm biến ghế phụ)
            t += 1000; sr.update(false, false, true, false, 0, true, t, true, T710);
            t += 2000; sr.update(false, false, false, true, 0, true, t, true, T710);
            ok(sr.hasFrontPassenger() && "có người".equals(sr.frontPassStatusVi()), "ghế phụ có người");
            // Bắt đầu chạy
            t += 5000; sr.update(false, false, false, true, 25, true, t, true, T710);
            ok(sr.isSchoolMorning() && sr.isSchoolTrip(), "nhận diện chuyến đưa con đi học sáng");

            // Tới trường 1: dừng 0 km/h, cửa phụ mở (bé lớn xuống) => tạm dừng media
            t += 300_000; sr.update(false, false, false, true, 0, true, t, true, T710);
            t += 1000;
            List<String> evOpen1 = sr.update(false, false, true, true, 0, true, t, true, T710);
            ok(evOpen1.contains(SchoolRun.EVENT_PAUSE_MEDIA), "trường 1 mở cửa phụ => pauseMedia");
            // Bé lớn lấy cặp ở ghế sau (cửa sau phải mở→đóng)
            t += 2000; sr.update(false, true, true, true, 0, true, t, true, T710);
            t += 2000; sr.update(false, false, true, true, 0, true, t, true, T710);
            ok(sr.rearItems() == 1, "còn 1 cặp sau trường 1: " + sr.rearItems());
            // Đóng cửa phụ, bé nhỏ vẫn ngồi ghế phụ, xe chạy tiếp
            t += 1000; sr.update(false, false, false, true, 0, true, t, true, T710);
            t += 3000;
            List<String> evGo1 = sr.update(false, false, false, true, 12, true, t, true, T710);
            ok(!evGo1.contains(SchoolRun.EVENT_FORGOT_BAG), "đã lấy cặp => không báo quên cặp");
            ok(evGo1.contains(SchoolRun.EVENT_STOP1_DROP), "trường 1 phát lời chúc bé lớn: " + evGo1);

            // Tới trường 2: dừng 0 km/h, bác tài mở cửa sau trái lấy cặp TRƯỚC, rồi mở cửa phụ cho bé nhỏ xuống
            t += 300_000; sr.update(false, false, false, true, 0, true, t, true, T710);
            t += 2000; sr.update(true, false, false, true, 0, true, t, true, T710);
            t += 2000; sr.update(false, false, false, true, 0, true, t, true, T710);
            ok(sr.rearItems() == 0, "đã lấy hết cặp ở trường 2: " + sr.rearItems());
            t += 2000;
            List<String> evOpen2 = sr.update(false, false, true, true, 0, true, t, true, T710);
            ok(evOpen2.contains(SchoolRun.EVENT_PAUSE_MEDIA), "trường 2 mở cửa phụ => pauseMedia");
            // Bé nhỏ xuống (passOccupied=false), đóng cửa phụ, bác tài dắt bé vào trường (> 2 phút)
            t += 3000; sr.update(false, false, false, false, 0, true, t, true, T710);
            t += 110_000;
            List<String> evWait = sr.update(false, false, false, false, 0, true, t, true, T710);
            ok(!evWait.contains(SchoolRun.EVENT_STOP_FINAL), "chưa đủ 2 phút chưa báo điểm dừng cuối");
            t += 15_000;
            List<String> evFinal = sr.update(false, false, false, false, 0, true, t, true, T710);
            ok(evFinal.contains(SchoolRun.EVENT_STOP_FINAL), "đỗ >2 phút ghế phụ trống => stopFinal");
            // Tắt khoá lúc hết đồ => không nhắc rearItemsOff
            t += 5000;
            List<String> evOff = sr.update(false, false, false, false, 0, false, t, true, T710);
            ok(!evOff.contains(SchoolRun.EVENT_REAR_ITEMS_OFF), "hết đồ tắt khoá không báo");
            ok("trống".equals(sr.rearItemsStatusVi()) && "trống".equals(sr.frontPassStatusVi()), "sau trường 2 đều trống");
        }

        // 2. Quên cặp ở trường 1: cửa phụ mở→đóng, CHƯA mở cửa sau, xe chạy > 3 km/h => nhắc NGAY (1 lần/điểm dừng)
        {
            SchoolRun sr = new SchoolRun();
            long t = 1000L;
            sr.update(false, false, false, false, 0, true, t, true, T710);
            t += 1000; sr.update(true, false, false, false, 0, true, t, true, T710);
            t += 1000; sr.update(false, false, false, false, 0, true, t, true, T710);
            t += 1000; sr.update(false, true, false, false, 0, true, t, true, T710);
            t += 1000; sr.update(false, false, false, false, 0, true, t, true, T710);
            // Bé nhẹ không kích cảm biến ghế phụ, chỉ có cửa phụ mở→đóng
            t += 1000; sr.update(false, false, true, false, 0, true, t, true, T710);
            t += 1000; sr.update(false, false, false, false, 0, true, t, true, T710);
            t += 3000; sr.update(false, false, false, false, 20, true, t, true, T710);
            ok(sr.isSchoolMorning(), "bé nhẹ chỉ có cửa phụ vẫn nhận chuyến đi học");

            // Trường 1: dừng, cửa phụ mở→đóng, quên mở cửa sau, bắt đầu chạy 4 km/h
            t += 60_000; sr.update(false, false, false, false, 0, true, t, true, T710);
            t += 1000; sr.update(false, false, true, false, 0, true, t, true, T710);
            t += 2000; sr.update(false, false, false, false, 0, true, t, true, T710);
            t += 1000;
            List<String> ev1 = sr.update(false, false, false, false, 4.0, true, t, true, T710);
            ok(ev1.contains(SchoolRun.EVENT_FORGOT_BAG), "quên cặp trường 1 ở >3 km/h => forgotBag: " + ev1);
            // Không lặp lại ở tick kế tiếp cùng điểm dừng
            t += 1000;
            List<String> ev2 = sr.update(false, false, false, false, 4.5, true, t, true, T710);
            ok(!ev2.contains(SchoolRun.EVENT_FORGOT_BAG), "tối đa 1 lần mỗi điểm dừng");
        }

        // 3. Quên cặp ở trường 2 (trường 1 lấy đúng 1 cặp, trường 2 quên 1 cặp còn lại)
        {
            SchoolRun sr = new SchoolRun();
            long t = 1000L;
            sr.update(false, false, false, false, 0, true, t, true, T710);
            t += 1000; sr.update(true, false, false, false, 0, true, t, true, T710);
            t += 1000; sr.update(false, false, false, false, 0, true, t, true, T710);
            t += 1000; sr.update(false, true, false, false, 0, true, t, true, T710);
            t += 1000; sr.update(false, false, false, false, 0, true, t, true, T710);
            t += 1000; sr.update(false, false, true, true, 0, true, t, true, T710);
            t += 1000; sr.update(false, false, false, true, 0, true, t, true, T710);
            t += 2000; sr.update(false, false, false, true, 20, true, t, true, T710);
            // Trường 1 lấy đúng 1 cặp
            t += 60_000; sr.update(false, false, false, true, 0, true, t, true, T710);
            t += 1000; sr.update(false, false, true, true, 0, true, t, true, T710);
            t += 1000; sr.update(false, true, true, true, 0, true, t, true, T710);
            t += 1000; sr.update(false, false, false, true, 0, true, t, true, T710);
            t += 2000; sr.update(false, false, false, true, 15, true, t, true, T710);
            ok(sr.rearItems() == 1, "còn 1 cặp trước trường 2");
            // Trường 2: mở→đóng cửa phụ, quên lấy cặp cuối, chạy > 3 km/h => forgotBag
            t += 60_000; sr.update(false, false, false, true, 0, true, t, true, T710);
            t += 1000; sr.update(false, false, true, false, 0, true, t, true, T710);
            t += 2000; sr.update(false, false, false, false, 0, true, t, true, T710);
            t += 2000;
            List<String> ev = sr.update(false, false, false, false, 6, true, t, true, T710);
            ok(ev.contains(SchoolRun.EVENT_FORGOT_BAG), "quên cặp ở trường 2 => forgotBag");
        }

        // 4. Tắt khoá còn đồ ở ghế sau => rearItemsOff; mở cửa sau => xoá cờ
        {
            SchoolRun sr = new SchoolRun();
            long t = 1000L;
            sr.update(false, false, false, false, 0, true, t, true, T1030);
            t += 1000; sr.update(true, false, false, false, 0, true, t, true, T1030);
            t += 1000; sr.update(false, false, false, false, 0, true, t, true, T1030);
            t += 3000; sr.update(false, false, false, false, 30, true, t, true, T1030);
            ok(!sr.isSchoolTrip(), "10:30 không phải chuyến đưa đón");
            t += 60_000; sr.update(false, false, false, false, 0, true, t, true, T1030);
            t += 1000;
            List<String> evOff = sr.update(false, false, false, false, 0, false, t, true, T1030);
            ok(evOff.contains(SchoolRun.EVENT_REAR_ITEMS_OFF), "tắt khoá còn đồ => rearItemsOff");
            ok(sr.rearItems() == 1, "chưa mở cửa sau vẫn còn 1 đồ");
            t += 2000; sr.update(true, false, false, false, 0, false, t, true, T1030);
            t += 2000; sr.update(false, false, false, false, 0, false, t, true, T1030);
            ok(sr.rearItems() == 0, "mở cửa sau sau tắt khoá => xoá cờ đồ");
        }

        // 5. Chuyến chiều đón con (16:45): nhắc quên cặp áp dụng y như sáng
        {
            SchoolRun sr = new SchoolRun();
            long t = 1000L;
            sr.update(false, false, false, false, 0, true, t, true, T1645);
            t += 1000; sr.update(false, true, false, false, 0, true, t, true, T1645);
            t += 1000; sr.update(false, false, false, false, 0, true, t, true, T1645);
            t += 1000; sr.update(false, false, true, true, 0, true, t, true, T1645);
            t += 1000; sr.update(false, false, false, true, 0, true, t, true, T1645);
            t += 2000; sr.update(false, false, false, true, 20, true, t, true, T1645);
            ok(sr.isSchoolAfternoon() && sr.isSchoolTrip(), "nhận chuyến chiều đón con");
            // Về nhà / dừng mở cửa phụ quên cặp rồi nhích chạy => vẫn nhắc quên cặp
            t += 60_000; sr.update(false, false, false, true, 0, true, t, true, T1645);
            t += 1000;
            List<String> evPause = sr.update(false, false, true, false, 0, true, t, true, T1645);
            ok(evPause.contains(SchoolRun.EVENT_PAUSE_MEDIA), "chuyến chiều mở cửa phụ => pauseMedia");
            t += 2000; sr.update(false, false, false, false, 0, true, t, true, T1645);
            t += 2000;
            List<String> evBag = sr.update(false, false, false, false, 5, true, t, true, T1645);
            ok(evBag.contains(SchoolRun.EVENT_FORGOT_BAG), "chuyến chiều quên cặp => forgotBag");
        }

        // 6. Sáng chưa học vị trí (dùng luật cửa) + tự học 2 trường sau >= 2 lần trong 120 m
        {
            final double S1_LAT = 16.0700, S1_LNG = 108.2100;   // Trường bé lớn (dừng 1)
            final double S2_LAT = 16.0800, S2_LNG = 108.2200;   // Trường bé nhỏ (dừng cuối)
            SchoolRun sr = new SchoolRun();
            ok(!sr.places().hasAnyConfirmed(), "ban đầu chưa học vị trí trường nào");
            long t = 1000L;
            // Chạy 2 buổi sáng liên tiếp để học vị trí 2 trường
            for (int day = 1; day <= 2; day++) {
                double dLat = (day == 2) ? 0.0004 : 0.0; // ~44 m <= 120 m
                double dLng = (day == 2) ? 0.0003 : 0.0;
                t += 10_000; sr.update(false, false, false, false, 0, true, t, true, T710, 16.0600, 108.2000);
                t += 1000; sr.update(true, false, false, false, 0, true, t, true, T710, 16.0600, 108.2000);
                t += 1000; sr.update(false, false, false, false, 0, true, t, true, T710, 16.0600, 108.2000);
                t += 1000; sr.update(false, true, false, false, 0, true, t, true, T710, 16.0600, 108.2000);
                t += 1000; sr.update(false, false, false, false, 0, true, t, true, T710, 16.0600, 108.2000);
                t += 1000; sr.update(false, false, true, true, 0, true, t, true, T710, 16.0600, 108.2000);
                t += 1000; sr.update(false, false, false, true, 0, true, t, true, T710, 16.0600, 108.2000);
                t += 2000; sr.update(false, false, false, true, 25, true, t, true, T710, 16.0650, 108.2050);
                // Dừng 1 tại S1
                t += 120_000; sr.update(false, false, false, true, 0, true, t, true, T710, S1_LAT + dLat, S1_LNG + dLng);
                t += 1000; sr.update(false, false, true, true, 0, true, t, true, T710, S1_LAT + dLat, S1_LNG + dLng);
                t += 1000; sr.update(false, true, true, true, 0, true, t, true, T710, S1_LAT + dLat, S1_LNG + dLng);
                t += 1000; sr.update(false, false, false, true, 0, true, t, true, T710, S1_LAT + dLat, S1_LNG + dLng);
                t += 2000;
                List<String> e1 = sr.update(false, false, false, true, 15, true, t, true, T710, S1_LAT + dLat, S1_LNG + dLng);
                ok(e1.contains(SchoolRun.EVENT_STOP1_DROP), "ngày " + day + " phát stop1Drop");
                // Dừng 2 tại S2
                t += 120_000; sr.update(false, false, false, true, 0, true, t, true, T710, S2_LAT + dLat, S2_LNG + dLng);
                t += 1000; sr.update(true, false, false, true, 0, true, t, true, T710, S2_LAT + dLat, S2_LNG + dLng);
                t += 1000; sr.update(false, false, false, true, 0, true, t, true, T710, S2_LAT + dLat, S2_LNG + dLng);
                t += 1000; sr.update(false, false, true, true, 0, true, t, true, T710, S2_LAT + dLat, S2_LNG + dLng);
                t += 1000; sr.update(false, false, false, false, 0, true, t, true, T710, S2_LAT + dLat, S2_LNG + dLng);
                t += 125_000;
                List<String> e2 = sr.update(false, false, false, false, 0, true, t, true, T710, S2_LAT + dLat, S2_LNG + dLng);
                ok(e2.contains(SchoolRun.EVENT_STOP_FINAL), "ngày " + day + " phát stopFinal");
                // Tắt khoá kết thúc chuyến
                t += 5000; sr.update(false, false, false, false, 0, false, t, true, T710, S2_LAT + dLat, S2_LNG + dLng);
                if (day == 1) {
                    ok(!sr.places().isConfirmed(SchoolRun.SCHOOL_BIG), "1 lần chưa chắc Trường bé lớn");
                    ok(!sr.places().isConfirmed(SchoolRun.SCHOOL_SMALL), "1 lần chưa chắc Trường bé nhỏ");
                }
            }
            ok(sr.places().isConfirmed(SchoolRun.SCHOOL_BIG), "sau 2 lần trong 120 m ⇒ chắc Trường bé lớn");
            ok(sr.places().isConfirmed(SchoolRun.SCHOOL_SMALL), "sau 2 lần trong 120 m ⇒ chắc Trường bé nhỏ");
            ok(sr.places().nearSchool(S1_LAT, S1_LNG) == SchoolRun.SCHOOL_BIG, "nearSchool S1 == SCHOOL_BIG");
            ok(sr.places().nearSchool(S2_LAT, S2_LNG) == SchoolRun.SCHOOL_SMALL, "nearSchool S2 == SCHOOL_SMALL");
            // Round-trip serialize/deserialize + xoá + lưu tay
            SchoolRun.SchoolPlaces restored = SchoolRun.SchoolPlaces.deserialize(sr.places().serialize());
            ok(restored.isConfirmed(SchoolRun.SCHOOL_BIG) && restored.isConfirmed(SchoolRun.SCHOOL_SMALL), "SchoolPlaces round-trip");
            restored.clear(SchoolRun.SCHOOL_BIG);
            ok(!restored.isConfirmed(SchoolRun.SCHOOL_BIG), "clear trường 1");
            restored.setManual(SchoolRun.SCHOOL_BIG, S1_LAT, S1_LNG);
            ok(restored.isConfirmed(SchoolRun.SCHOOL_BIG) && restored.statusVi(SchoolRun.SCHOOL_BIG).contains("Đã lưu tay"), "setManual trường 1");

            // 7. Đón chiều 16:10 tại trường 2 (bé nhỏ) rồi trường 1 (bé lớn), về nhà quên cặp
            final int T1610 = 16 * 60 + 10;
            final int T1620 = 16 * 60 + 20;
            final int T1635 = 16 * 60 + 35;
            SchoolRun pm = new SchoolRun();
            pm.setPlaces(sr.places());
            long tp = 500_000L;
            // Rời cơ quan 1 mình (không cửa sau/phụ)
            pm.update(false, false, false, false, 0, true, tp, true, 16 * 60 + 5, 16.0500, 108.1900);
            tp += 5000; pm.update(false, false, false, false, 30, true, tp, true, 16 * 60 + 5, 16.0550, 108.1950);
            ok(!pm.isSchoolAfternoon() && pm.rearItems() == 0, "rời cơ quan 1 mình chưa đón");
            // 16:10 dừng tại trường 2 (Trường bé nhỏ) trong 120 m: quăng cặp sau + lên ghế phụ
            tp += 300_000; pm.update(false, false, false, false, 0, true, tp, true, T1610, S2_LAT, S2_LNG);
            tp += 1000; pm.update(true, false, false, false, 0, true, tp, true, T1610, S2_LAT, S2_LNG);
            tp += 2000;
            List<String> evP2 = pm.update(false, false, false, false, 0, true, tp, true, T1610, S2_LAT, S2_LNG);
            ok(evP2.contains(SchoolRun.EVENT_PICKUP_SMALL), "16:10 tại trường 2 ⇒ chào bé nhỏ: " + evP2);
            ok(pm.isSchoolAfternoon() && pm.pickedSmall() && pm.rearItems() == 1, "đón trường 2 ⇒ rearItems=1: " + pm.rearItems());
            tp += 1000; pm.update(false, false, true, false, 0, true, tp, true, T1610, S2_LAT, S2_LNG);
            tp += 2000; pm.update(false, false, false, true, 0, true, tp, true, T1610, S2_LAT, S2_LNG);
            // Chạy sang trường 1 (Trường bé lớn) lúc 16:20
            tp += 5000; pm.update(false, false, false, true, 25, true, tp, true, 16 * 60 + 15, 16.0750, 108.2150);
            tp += 300_000; pm.update(false, false, false, true, 0, true, tp, true, T1620, S1_LAT, S1_LNG);
            tp += 1000; pm.update(false, true, false, true, 0, true, tp, true, T1620, S1_LAT, S1_LNG);
            tp += 2000;
            List<String> evP1 = pm.update(false, false, false, true, 0, true, tp, true, T1620, S1_LAT, S1_LNG);
            ok(evP1.contains(SchoolRun.EVENT_PICKUP_BOTH), "16:20 đón tiếp tại trường 1 ⇒ chào cả 2 bé: " + evP1);
            ok(pm.pickedBig() && pm.pickedSmall() && pm.rearItems() == 2, "đủ 2 bé & 2 cặp: " + pm.rearItems());
            // Về nhà (xa 2 trường), mở→đóng cửa phụ, quên cặp rồi nhích chạy >3 km/h ⇒ forgotBag
            tp += 300_000; pm.update(false, false, false, true, 25, true, tp, true, T1635, 16.0600, 108.2000);
            tp += 60_000; pm.update(false, false, false, true, 0, true, tp, true, T1635, 16.0600, 108.2000);
            tp += 1000; pm.update(false, false, true, false, 0, true, tp, true, T1635, 16.0600, 108.2000);
            tp += 2000; pm.update(false, false, false, false, 0, true, tp, true, T1635, 16.0600, 108.2000);
            tp += 2000;
            List<String> evHomeBag = pm.update(false, false, false, false, 5, true, tp, true, T1635, 16.0600, 108.2000);
            ok(evHomeBag.contains(SchoolRun.EVENT_FORGOT_BAG), "về nhà sau đón chiều quên cặp ⇒ forgotBag: " + evHomeBag);

            // 8. Sáng đi thẳng tới chỗ làm (không cửa sau/phụ, không dừng trường nào) ⇒ không chào + morningAlone
            SchoolRun alone = new SchoolRun();
            alone.setPlaces(sr.places());
            long ta = 900_000L;
            alone.update(false, false, false, false, 0, true, ta, true, T710, 16.0600, 108.2000);
            ta += 5000; alone.update(false, false, false, false, 35, true, ta, true, T710, 16.0550, 108.1950);
            ok(!alone.isSchoolMorning() && alone.isMorningAlone(), "sáng không cửa sau/phụ ⇒ morningAlone");
            ta += 600_000; alone.update(false, false, false, false, 0, true, ta, true, 7 * 60 + 25, 16.0500, 108.1900);
            ta += 2000;
            List<String> evAloneOff = alone.update(false, false, false, false, 0, false, ta, true, 7 * 60 + 25, 16.0500, 108.1900);
            ok(evAloneOff.contains(SchoolRun.EVENT_MORNING_ALONE), "tắt khoá ở công ty ⇒ phát morningAlone để học: " + evAloneOff);
            ok(!evAloneOff.contains(SchoolRun.EVENT_STOP1_DROP) && !evAloneOff.contains(SchoolRun.EVENT_STOP_FINAL), "không phát lời chào trường");
        }

        // 9. T08 (QA M1) – Cuối tuần 10:30 (ngoài chuyến đưa đón): 2 bé ngồi ghế sau, vợ ngồi trước;
        //    dừng ở cửa hàng, vợ xuống (cửa phụ mở→đóng), xe lăn bánh ⇒ KHÔNG phát forgotBag;
        //    tắt khoá vẫn giữ nhắc rearItemsOff khi còn đồ/bé ở ghế sau.
        {
            SchoolRun wk = new SchoolRun();
            final int T1030_WK = 10 * 60 + 30;
            long tw = 1_200_000L;
            // Mở→đóng 2 cửa sau (2 bé/đồ ở ghế sau) + cửa phụ (vợ ngồi trước), cuối tuần (weekday = false)
            wk.update(true, false, false, false, 0, true, tw, false, T1030_WK);
            tw += 1000; wk.update(false, false, false, false, 0, true, tw, false, T1030_WK);
            tw += 1000; wk.update(false, true, false, false, 0, true, tw, false, T1030_WK);
            tw += 1000; wk.update(false, false, false, false, 0, true, tw, false, T1030_WK);
            tw += 1000; wk.update(false, false, true, false, 0, true, tw, false, T1030_WK);
            tw += 1000; wk.update(false, false, false, true, 0, true, tw, false, T1030_WK);
            // Bắt đầu chạy
            tw += 3000; wk.update(false, false, false, true, 25, true, tw, false, T1030_WK);
            ok(!wk.isSchoolTrip() && wk.rearItems() == 2, "cuối tuần 10:30 không phải chuyến đưa đón, rearItems=2");
            // Dừng ở cửa hàng, vợ xuống (cửa phụ mở→đóng, không mở cửa sau)
            tw += 30_000; wk.update(false, false, false, true, 0, true, tw, false, T1030_WK);
            tw += 1000; wk.update(false, false, true, false, 0, true, tw, false, T1030_WK);
            tw += 2000; wk.update(false, false, false, false, 0, true, tw, false, T1030_WK);
            // Xe lăn bánh > 3 km/h ⇒ KHÔNG nhắc quên cặp
            tw += 2000;
            List<String> evRoll = wk.update(false, false, false, false, 6, true, tw, false, T1030_WK);
            ok(!evRoll.contains(SchoolRun.EVENT_FORGOT_BAG), "cuối tuần 10:30 vợ xuống xe lăn bánh ⇒ KHÔNG forgotBag: " + evRoll);
            // Tắt khoá khi vẫn còn đồ ở ghế sau ⇒ vẫn nhắc rearItemsOff
            tw += 20_000; wk.update(false, false, false, false, 0, true, tw, false, T1030_WK);
            tw += 1000;
            List<String> evOff = wk.update(false, false, false, false, 0, false, tw, false, T1030_WK);
            ok(evOff.contains(SchoolRun.EVENT_REAR_ITEMS_OFF), "cuối tuần tắt khoá còn đồ ghế sau ⇒ vẫn nhắc rearItemsOff: " + evOff);
        }

        System.out.println("SchoolRunTest: " + pass + " pass, " + fail + " fail");
        if (fail > 0) System.exit(1);
    }
}

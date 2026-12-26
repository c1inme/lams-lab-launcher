import com.lamslab.launcher.GreetWho;
import com.lamslab.launcher.GreetWho.Person;
import com.lamslab.launcher.GreetWho.Result;
import com.lamslab.launcher.PartyGuess;
import com.lamslab.launcher.Phrases;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Random;

/** Unit test cho GreetWho – luật chào theo vai trên xe, không bao giờ chào/gọi bé như người lái. */
public class GreetWhoTest {
    static int pass = 0, fail = 0;

    static void ok(boolean cond, String msg) {
        if (cond) pass++;
        else { fail++; System.out.println("FAIL: " + msg); }
    }

    static void checkSafe(Result r, String label) {
        ok(r.greetName != null && !r.greetName.contains(PartyGuess.KID_BIG) && !r.greetName.contains(PartyGuess.KID_SMALL),
                label + " greetName không gọi tên riêng 1 bé: " + r.greetName);
        ok(r.driverName != null && !r.driverName.contains(PartyGuess.KID_BIG) && !r.driverName.contains(PartyGuess.KID_SMALL),
                label + " driverName không gọi tên riêng 1 bé: " + r.driverName);
    }

    static List<Person> standard(boolean driverPresent, boolean wifePresent, boolean kidPresent) {
        return Arrays.asList(
                new Person("Bác tài", "bác tài", false, driverPresent),
                new Person("Vợ", "vợ", false, wifePresent),
                new Person(PartyGuess.KID_BIG, PartyGuess.KID_BIG, true, kidPresent),
                new Person(PartyGuess.KID_SMALL, PartyGuess.KID_SMALL, true, kidPresent)
        );
    }

    public static void main(String[] args) {
        // 1. Không nhận ra ai → người lớn đầu danh sách ("bác tài")
        Result r1 = GreetWho.resolve(standard(false, false, false), null, "alone", "auto", false, "Nhà Mình", 100);
        checkSafe(r1, "none");
        ok("bác tài".equals(r1.greetName), "không nhận ra ai → bác tài, got: " + r1.greetName);
        ok("bác tài".equals(r1.driverName), "không nhận ra ai driver → bác tài, got: " + r1.driverName);
        ok("Bác tài".equals(r1.driverRiderName), "driverRiderName → Bác tài");
        ok(r1.presentAdults.isEmpty(), "không nhận ra ai → presentAdults rỗng");

        // 2. Chỉ máy bác tài
        Result r2 = GreetWho.resolve(standard(true, false, false), null, "alone", "auto", false, "Nhà Mình", 100);
        checkSafe(r2, "driver_only");
        ok("bác tài".equals(r2.greetName), "chỉ máy bác tài → bác tài");
        ok("bác tài".equals(r2.driverName), "chỉ máy bác tài driver → bác tài");
        ok(r2.presentAdults.size() == 1 && "Bác tài".equals(r2.presentAdults.get(0).name), "presentAdults = [Bác tài]");

        // 3. Chỉ máy vợ → vợ
        Result r3 = GreetWho.resolve(standard(false, true, false), null, "alone", "auto", false, "Nhà Mình", 100);
        checkSafe(r3, "wife_only");
        ok("vợ".equals(r3.greetName), "chỉ máy vợ → vợ, got: " + r3.greetName);
        ok("vợ".equals(r3.driverName), "chỉ máy vợ driver → vợ, got: " + r3.driverName);
        ok("Vợ".equals(r3.driverRiderName), "driverRiderName → Vợ");
        ok(r3.presentAdults.size() == 1 && "Vợ".equals(r3.presentAdults.get(0).name), "presentAdults = [Vợ]");

        // 4. Cả hai người lớn → cả nhà
        Result r4a = GreetWho.resolve(standard(true, true, false), null, "alone", "auto", false, "Nhà Mình", 100);
        checkSafe(r4a, "both_nha");
        ok("cả nhà Mình".equals(r4a.greetName), "cả hai (nhà ...) → cả nhà Mình, got: " + r4a.greetName);
        ok(Phrases.DEFAULT_WHO.equals(r4a.driverName), "cả hai driver → bác tài, got: " + r4a.driverName);
        ok(r4a.family && r4a.presentAdults.size() == 2, "cả hai → family=true, presentAdults=2");

        Result r4b = GreetWho.resolve(standard(true, true, false), null, "alone", "auto", false, "Gia đình nhỏ", 100);
        checkSafe(r4b, "both_plain");
        ok("cả nhà".equals(r4b.greetName), "cả hai (không 'nhà ') → cả nhà, got: " + r4b.greetName);

        // 5. Chọn gia đình (crewManual="family" và override="all") → cả nhà
        Result r5a = GreetWho.resolve(standard(true, false, false), "family", "alone", "auto", false, "Nhà Vui", 100);
        checkSafe(r5a, "manual_family");
        ok("cả nhà Vui".equals(r5a.greetName), "chọn family → cả nhà Vui, got: " + r5a.greetName);
        ok(Phrases.DEFAULT_WHO.equals(r5a.driverName), "chọn family driver → bác tài");
        ok(r5a.family, "chọn family → family=true");

        Result r5b = GreetWho.resolve(standard(false, false, false), null, "alone", "all", false, "Xe Gia Đình", 100);
        checkSafe(r5b, "override_all");
        ok("cả nhà".equals(r5b.greetName), "override all → cả nhà, got: " + r5b.greetName);
        ok(Phrases.DEFAULT_WHO.equals(r5b.driverName), "override all driver → bác tài");
        ok(r5b.family && r5b.hasValidOverride, "override all → family=true, hasValidOverride=true");

        // 6. Chọn có bé / crewNow="kid" → "hai bé" / "các bé" (ổn định theo ngày), người lái vẫn bác tài hoặc vợ
        Result r6a = GreetWho.resolve(standard(false, false, false), "kid", "alone", "auto", false, "Nhà Mình", 10);
        Result r6b = GreetWho.resolve(standard(false, false, false), "kid", "alone", "auto", false, "Nhà Mình", 11);
        Result r6a2 = GreetWho.resolve(standard(false, false, false), "kid", "alone", "auto", false, "Nhà Mình", 10);
        checkSafe(r6a, "manual_kid_d0");
        checkSafe(r6b, "manual_kid_d1");
        ok(GreetWho.KIDS_GREET_A.equals(r6a.greetName), "ngày chẵn → hai bé, got: " + r6a.greetName);
        ok(GreetWho.KIDS_GREET_B.equals(r6b.greetName), "ngày lẻ → các bé, got: " + r6b.greetName);
        ok(r6a.greetName.equals(r6a2.greetName), "cùng ngày ổn định không nhấp nháy");
        ok("bác tài".equals(r6a.driverName), "có bé (không máy) driver → bác tài, got: " + r6a.driverName);
        ok(r6a.kids, "kids=true");

        Result r6c = GreetWho.resolve(standard(false, true, false), null, "kid", "auto", false, "Nhà Mình", 10);
        checkSafe(r6c, "crewNow_kid_wife");
        ok(GreetWho.KIDS_GREET_A.equals(r6c.greetName), "crewNow kid → hai bé");
        ok("vợ".equals(r6c.driverName), "crewNow kid + máy vợ → driver vợ, got: " + r6c.driverName);

        Result r6d = GreetWho.resolve(standard(false, false, false), "alone", "kid", "auto", false, "Nhà Mình", 10);
        checkSafe(r6d, "manual_alone_beats_crewNow_kid");
        ok("bác tài".equals(r6d.greetName) && !r6d.kids, "crewManual=alone thắng crewNow=kid");

        // 7. Bé đứng đầu danh sách
        List<Person> kidFirst = Arrays.asList(
                new Person(PartyGuess.KID_BIG, PartyGuess.KID_BIG, true, false),
                new Person(PartyGuess.KID_SMALL, PartyGuess.KID_SMALL, true, false),
                new Person("Bác tài", "bác tài", false, false),
                new Person("Vợ", "vợ", false, false)
        );
        Result r7 = GreetWho.resolve(kidFirst, null, "alone", "auto", false, "Nhà Mình", 100);
        checkSafe(r7, "kid_first");
        ok("bác tài".equals(r7.greetName), "bé đứng đầu → bác tài, got: " + r7.greetName);
        ok("bác tài".equals(r7.driverName), "bé đứng đầu driver → bác tài");
        ok("Bác tài".equals(r7.driverRiderName), "bé đứng đầu driverRiderName → Bác tài");

        // 8. Bé có máy gán và có mặt một mình → bỏ qua, trả bác tài
        Result r8 = GreetWho.resolve(standard(false, false, true), null, "alone", "auto", false, "Nhà Mình", 100);
        checkSafe(r8, "kid_bt_alone");
        ok("bác tài".equals(r8.greetName), "bé có máy gán và có mặt 1 mình → bác tài, got: " + r8.greetName);
        ok("bác tài".equals(r8.driverName), "bé có máy gán driver → bác tài");
        ok(r8.presentAdults.isEmpty(), "bé có máy gán → presentAdults rỗng");

        // 9. Bé thiếu cờ kid (dữ liệu cũ thiếu cờ k), kể cả đứng đầu và có mặt
        List<Person> missingKidFlag = Arrays.asList(
                new Person(PartyGuess.KID_BIG, PartyGuess.KID_BIG, false, true),
                new Person(PartyGuess.KID_SMALL, PartyGuess.KID_SMALL, false, true),
                new Person("Bác tài", "bác tài", false, false)
        );
        Result r9 = GreetWho.resolve(missingKidFlag, null, "alone", "auto", false, "Nhà Mình", 100);
        checkSafe(r9, "missing_kid_flag");
        ok("bác tài".equals(r9.greetName), "bé thiếu cờ kid → bác tài, got: " + r9.greetName);
        ok("bác tài".equals(r9.driverName), "bé thiếu cờ kid driver → bác tài");
        ok(r9.presentAdults.isEmpty(), "bé thiếu cờ kid → presentAdults rỗng");

        // 10. Override trỏ tên bé → coi như auto
        Result r10a = GreetWho.resolve(standard(false, false, false), null, "alone", PartyGuess.KID_BIG, false, "Nhà Mình", 100);
        checkSafe(r10a, "override_kid_none");
        ok("bác tài".equals(r10a.greetName) && !r10a.hasValidOverride, "override tên bé → auto → bác tài");

        Result r10b = GreetWho.resolve(standard(false, true, false), null, "alone", PartyGuess.KID_SMALL, false, "Nhà Mình", 100);
        checkSafe(r10b, "override_kid_wife");
        ok("vợ".equals(r10b.greetName) && !r10b.hasValidOverride, "override tên bé + máy vợ → vợ");

        // 11. Người lạ giữ nguyên (ưu tiên cao nhất)
        Result r11 = GreetWho.resolve(standard(false, false, false), "kid", "kid", "auto", true, "Nhà Mình", 100);
        checkSafe(r11, "stranger");
        ok(GreetWho.STRANGER_GREET.equals(r11.greetName), "người lạ → người lạ ơi 👋, got: " + r11.greetName);
        ok(Phrases.DEFAULT_WHO.equals(r11.driverName), "người lạ driver → bác tài");
        ok(r11.stranger, "stranger=true");

        // 12. Danh sách rỗng / null / chỉ có bé → bác tài
        Result r12a = GreetWho.resolve(Collections.<Person>emptyList(), null, "alone", "auto", false, "Nhà Mình", 100);
        checkSafe(r12a, "empty_list");
        ok("bác tài".equals(r12a.greetName) && "bác tài".equals(r12a.driverName) && r12a.driverRiderName == null, "danh sách rỗng → bác tài");

        Result r12b = GreetWho.resolve(null, null, "alone", "auto", false, null, 100);
        checkSafe(r12b, "null_list");
        ok("bác tài".equals(r12b.greetName) && "bác tài".equals(r12b.driverName), "danh sách null → bác tài");

        List<Person> onlyKids = Arrays.asList(
                new Person(PartyGuess.KID_BIG, PartyGuess.KID_BIG, true, true),
                new Person(PartyGuess.KID_SMALL, PartyGuess.KID_SMALL, false, true)
        );
        Result r12c = GreetWho.resolve(onlyKids, null, "alone", "auto", false, "Nhà Mình", 100);
        checkSafe(r12c, "only_kids");
        ok("bác tài".equals(r12c.greetName) && "bác tài".equals(r12c.driverName) && r12c.driverRiderName == null, "chỉ có bé → bác tài");

        // 13. Helper nhận diện tên chào hai bé
        ok(GreetWho.isKidsGreetName("hai bé"), "isKidsGreetName(hai bé)");
        ok(GreetWho.isKidsGreetName("các bé"), "isKidsGreetName(các bé)");
        ok(!GreetWho.isKidsGreetName("bác tài"), "!isKidsGreetName(bác tài)");
        ok(!GreetWho.isKidsGreetName("cả nhà"), "!isKidsGreetName(cả nhà)");

        // Chọn lại ở thẻ số người (crewManual) thắng override "all" cũ còn hạn
        Result old1 = GreetWho.resolve(standard(true, false, false), "alone", "alone", "all", false, "Nhà Mình", 100);
        ok(!old1.family && "bác tài".equals(old1.greetName), "alone thắng override all cũ: " + old1.greetName);
        Result old2 = GreetWho.resolve(standard(true, false, false), "kid", "kid", "all", false, "Nhà Mình", 100);
        ok(old2.kids && !old2.family, "kid thắng override all cũ: " + old2.greetName);

        // 14. migrateLegacyGreet giữ nguyên tên tự đặt
        ok("Vợ yêu".equals(GreetWho.migrateLegacyGreet("Vợ yêu")), "giữ nguyên tên tự đặt Vợ yêu");
        ok(GreetWho.migrateLegacyGreet(null) == null, "null trả null");

        // 15. Gọi xen kẽ khi greet là "vợ": ~60% vợ, 20% vợ yêu, 20% bà xã, không lặp thân mật liền nhau
        Random rng = new Random(20261225L);
        int cntMain = 0, cntAltA = 0, cntAltB = 0;
        int trips = 10000;
        String prevCall = null;
        boolean repeatedIntimate = false;
        for (int i = 0; i < trips; i++) {
            String cur = GreetWho.pickWifeTripCall("vợ", prevCall, rng);
            if (GreetWho.WIFE_CALL_MAIN.equals(cur)) cntMain++;
            else if (GreetWho.WIFE_CALL_ALT_A.equals(cur)) cntAltA++;
            else if (GreetWho.WIFE_CALL_ALT_B.equals(cur)) cntAltB++;
            else ok(false, "giá trị lạ từ pickWifeTripCall: " + cur);
            if (GreetWho.isIntimateWifeCall(cur) && cur.equals(prevCall)) {
                repeatedIntimate = true;
            }
            prevCall = cur;
        }
        double pMain = cntMain * 100.0 / trips;
        double pA = cntAltA * 100.0 / trips;
        double pB = cntAltB * 100.0 / trips;
        ok(!repeatedIntimate, "không lặp cùng cách gọi thân mật 2 chuyến liền");
        ok(pMain >= 57.0 && pMain <= 63.0, "tỉ lệ vợ ~60% (got=" + pMain + "%)");
        ok(pA >= 17.0 && pA <= 23.0, "tỉ lệ vợ yêu ~20% (got=" + pA + "%)");
        ok(pB >= 17.0 && pB <= 23.0, "tỉ lệ bà xã ~20% (got=" + pB + "%)");
        ok("Mẹ bé".equals(GreetWho.pickWifeTripCall("Mẹ bé", GreetWho.WIFE_CALL_ALT_A, rng)), "greet tự đặt không xen kẽ");

        // 16. Ổn định trong chuyến kể cả khi Launcher khởi động lại do tự cập nhật im lặng
        long trip1 = GreetWho.nextTripIdForLaunch(0L, false, false);
        ok(trip1 == 1L, "chuyến đầu tiên = 1");
        long sameAfterUpd = GreetWho.nextTripIdForLaunch(trip1, false, true);
        ok(sameAfterUpd == trip1, "tự cập nhật khởi động lại giữa chuyến giữ nguyên tripId");
        long sameProcRecreate = GreetWho.nextTripIdForLaunch(trip1, true, false);
        ok(sameProcRecreate == trip1, "tạo lại Activity trong cùng tiến trình giữ nguyên tripId");
        String lockedB = GreetWho.resolveTripWifeCall("vợ", sameAfterUpd, trip1, GreetWho.WIFE_CALL_ALT_B, GreetWho.WIFE_CALL_MAIN, new Random(99));
        ok(GreetWho.WIFE_CALL_ALT_B.equals(lockedB), "sau tự cập nhật vẫn giữ nguyên cách gọi suốt chuyến, got: " + lockedB);
        long trip2 = GreetWho.nextTripIdForLaunch(trip1, false, false);
        ok(trip2 == 2L, "mở máy chuyến mới tăng tripId");
        for (int k = 0; k < 200; k++) {
            String nextAfterB = GreetWho.resolveTripWifeCall("vợ", trip2, trip1, GreetWho.WIFE_CALL_ALT_B, GreetWho.WIFE_CALL_ALT_B, new Random(k));
            ok(!GreetWho.WIFE_CALL_ALT_B.equals(nextAfterB), "chuyến sau bà xã không lặp bà xã");
            String nextAfterA = GreetWho.resolveTripWifeCall("vợ", trip2, trip1, GreetWho.WIFE_CALL_ALT_A, GreetWho.WIFE_CALL_ALT_A, new Random(k));
            ok(!GreetWho.WIFE_CALL_ALT_A.equals(nextAfterA), "chuyến sau vợ yêu không lặp vợ yêu");
        }

        // 17. Nhận người lái qua Bluetooth/loại người; áp wifeTripCall đúng người
        Result rWifeB = GreetWho.resolve(standard(false, true, false), null, "alone", "auto", false, "Nhà Mình", 100, GreetWho.WIFE_CALL_ALT_B);
        checkSafe(rWifeB, "wife_trip_b");
        ok(GreetWho.WIFE_CALL_ALT_B.equals(rWifeB.greetName) && GreetWho.WIFE_CALL_ALT_B.equals(rWifeB.driverName), "chuyến bà xã: " + rWifeB.greetName);
        ok("Vợ".equals(rWifeB.driverRiderName), "driverRiderName vẫn là Vợ");

        Result rDriverWithWifeTrip = GreetWho.resolve(standard(true, false, false), null, "alone", "auto", false, "Nhà Mình", 100, GreetWho.WIFE_CALL_ALT_B);
        ok("bác tài".equals(rDriverWithWifeTrip.greetName), "wifeTripCall không ảnh hưởng khi máy bác tài lái");

        List<Person> customGreetWife = Arrays.asList(
                new Person("Bác tài", "bác tài", false, false),
                new Person("Vợ", "Mẹ bé", false, true)
        );
        Result rCustomWife = GreetWho.resolve(customGreetWife, null, "alone", "auto", false, "Nhà Mình", 100, GreetWho.WIFE_CALL_ALT_B);
        ok("Mẹ bé".equals(rCustomWife.greetName) && "Vợ".equals(rCustomWife.driverRiderName),
                "nhận người lái theo BT kể cả khi đổi chuỗi greet: " + rCustomWife.greetName);

        // 18. Ngữ pháp câu đọc (Phrases) với bác tài / vợ / vợ yêu / bà xã
        String[] calls = {"bác tài", "vợ", "vợ yêu", "bà xã"};
        Random pr = new Random(123);
        Phrases.resetMemory();
        for (int cIdx = 0; cIdx < calls.length; cIdx++) {
            String w = calls[cIdx];
            for (int k = 0; k < 10; k++) {
                String[] lines = {
                        Phrases.beltDriver(pr, w),
                        Phrases.beltPass(pr, w),
                        Phrases.beltBoth(pr, w),
                        Phrases.overSpeed(pr, w, 60),
                        Phrases.fuelCap(pr, w),
                        Phrases.park(pr, w, Arrays.asList("cửa sổ trời", "cốp")),
                        Phrases.regreet(pr, w),
                        Phrases.spoken(pr, w, "Cốp đang mở"),
                        Phrases.arriveWork(pr, w, 2, true),
                        Phrases.arriveHome(pr, w, 18, false),
                        Phrases.arriveGeneric(pr, w, 9)
                };
                for (int j = 0; j < lines.length; j++) {
                    String s = lines[j];
                    ok(s != null && s.length() > 8 && !s.contains("{"), "câu đọc tự nhiên: " + s);
                }
            }
        }
        String hintMain = GreetWho.aiWifeHint("vợ", "vợ");
        ok(hintMain.contains("vợ") && hintMain.length() > 10, "aiWifeHint vợ");
        String hintAlt = GreetWho.aiWifeHint("vợ", GreetWho.WIFE_CALL_ALT_B);
        ok(hintAlt.contains(GreetWho.WIFE_CALL_ALT_B), "aiWifeHint bà xã");

        System.out.println("GreetWhoTest: " + pass + " pass, " + fail + " fail");
        if (fail > 0) System.exit(1);
    }
}

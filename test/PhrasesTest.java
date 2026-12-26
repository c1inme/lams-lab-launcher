import com.lamslab.launcher.*;
import java.util.*;

/** Test Phrases (2.1.72): câu nói tự nhiên, không lặp liên tiếp, chèn đúng tên/số. */
public class PhrasesTest {
    static int fail = 0;
    static void ok(boolean c, String m) { if (!c) { fail++; System.out.println("FAIL " + m); } }

    public static void main(String[] a) {
        Random r = new Random(7);
        Phrases.resetMemory();
        // mỗi loại có câu, không trùng liên tiếp, không còn placeholder
        for (int k = 0; k < 8; k++) {
            String[] cur = {
                Phrases.beltDriver(r, "bác tài"), Phrases.beltPass(r, "bác tài"), Phrases.beltBoth(r, "bác tài"),
                Phrases.overSpeed(r, "bác tài", 50),
                Phrases.fuelCap(r, "bác tài"), Phrases.park(r, "bác tài", Arrays.asList("capo")), Phrases.regreet(r, "bác tài")};
            for (String s : cur) ok(s.length() > 8 && !s.contains("{") && !s.contains("máy"), "câu rỗng/placeholder: " + s);
        }
        for (int k = 0; k < 30; k++) {
            String x = Phrases.beltDriver(r, "bác tài"), y = Phrases.beltDriver(r, "bác tài");
            ok(!x.equals(y), "lặp liên tiếp beltDriver: " + x);
            x = Phrases.overSpeed(r, "bác tài", 60); y = Phrases.overSpeed(r, "bác tài", 60);
            ok(!x.equals(y), "lặp liên tiếp overSpeed");
        }
        // tên + số
        ok(Phrases.overSpeed(r, "bác tài", 60).contains("60"), "số giới hạn");
        boolean named = false;
        for (int k = 0; k < 20; k++) if (Phrases.beltDriver(r, "vợ yêu").contains("ợ yêu")) named = true;
        ok(named, "chèn tên");
        ok(Phrases.who("cả nhà vui").equals("bác tài") && Phrases.who("").equals("bác tài") && Phrases.who("người lạ ơi").equals("bác tài"), "who mặc định");
        ok(Phrases.who("vợ yêu ").equals("vợ yêu"), "who tên");
        ok(Phrases.park(r, "bác tài", Arrays.asList("cửa sổ trời", "capo", "cốp")).contains("cửa sổ trời, capo và cốp"), "park nối nhãn");
        // đổi câu chuẩn
        Phrases.resetMemory();
        String[] canon = {"Cửa lái đang mở", "Cửa phụ đang mở", "Cửa sau đang mở", "Cốp đang mở", "Bạn chưa cài dây an toàn", "Ghế phụ chưa cài dây an toàn",
            "Cửa sổ trời đang mở", "Nắp capo chưa đóng chặt", "Đèn khẩn cấp đang bật", "Xi nhan vẫn đang bật", "Nhớ kiểm tra ghế sau nhé",
            "Ắc quy yếu, nên kiểm tra", "Máy còn nguội, đi nhẹ chân nhé", "Cốp còn mở", "Đã tới hạn thay dầu"};
        for (String c : canon) {
            String s = Phrases.spoken(r, "bác tài", c);
            ok(s.length() > 8 && !s.equals(c) && !s.contains("{"), "spoken: " + c + " -> " + s);
        }
        ok(Phrases.spoken(r, "bác tài", "Xe đã nổ máy đứng yên 5 phút, hao khoảng 50 ml xăng").contains("50 ml"), "idle giữ số");
        ok(Phrases.spoken(r, "bác tài", "Đã tới hạn thay dầu và lọc gió").contains("thay dầu và lọc gió"), "maint giữ nội dung");
        ok(Phrases.spoken(r, "bác tài", "Câu lạ").equals("Câu lạ"), "câu lạ giữ nguyên");
        ok(Phrases.spokenAll(r, "bác tài", Arrays.asList("Cốp đang mở", "Nắp capo chưa đóng chặt")).contains(". "), "spokenAll nối");
        // lời chào nhắc dây
        ok(Phrases.beltGreeting(r, "bác tài", true, true, false, true).equals(""), "cài đủ → rỗng");
        ok(Phrases.beltGreeting(r, "bác tài", true, true, true, false).toLowerCase().contains("ghế phụ"), "ghế phụ");
        ok(Phrases.beltGreeting(r, "bác tài", true, false, false, true).toLowerCase().contains("dây an toàn"), "tài xế");
        ok(Phrases.beltGreeting(r, "bác tài", false, true, false, true).length() > 8, "không dữ liệu");
        // nhịp chào
        long t = 1_000_000_000L;
        ok(Phrases.greetedRecently(t, t + 59 * 60000L), "<60 phút → chào rồi");
        ok(!Phrases.greetedRecently(t, t + 61 * 60000L), ">60 phút → chào lại");
        ok(!Phrases.greetedRecently(0, t), "chưa từng chào");
        ok(!Phrases.greetedRecently(t + 5000, t), "đồng hồ lệch");
        ok(Phrases.nextGreetCount(null, "2026-349") == 1, "lần đầu");
        ok(Phrases.nextGreetCount("2026-349|1", "2026-349") == 2, "lần 2");
        ok(Phrases.nextGreetCount("2026-348|3", "2026-349") == 1, "ngày mới");
        ok(Phrases.nextGreetCount("rác", "2026-349") == 1, "rác");
        // chào tới công ty / về nhà + haversineMeters
        Phrases.resetMemory();
        for (int k = 0; k < 6; k++) {
            String wNorm = Phrases.arriveWork(r, "bác tài", 4, false);
            String wMon = Phrases.arriveWork(r, "bác tài", 2, false);
            String wFri = Phrases.arriveWork(r, "bác tài", 6, false);
            String wRain = Phrases.arriveWork(r, "bác tài", 4, true);
            ok(wNorm.length() > 15 && !wNorm.contains("{") && wNorm.contains("Bác tài"), "arriveWork chuẩn: " + wNorm);
            ok(wMon.toLowerCase().contains("tuần mới") && !wMon.contains("{") && wMon.contains("Bác tài"), "arriveWork thứ 2: " + wMon);
            ok(wFri.toLowerCase().contains("cuối tuần") && !wFri.contains("{") && wFri.contains("Bác tài"), "arriveWork thứ 6: " + wFri);
            ok(wRain.toLowerCase().contains("ô") && !wRain.contains("{") && wRain.contains("Bác tài"), "arriveWork mưa: " + wRain);
            String hDay = Phrases.arriveHome(r, "bác tài", 18, false);
            String hLate = Phrases.arriveHome(r, "bác tài", 23, false);
            String hFam = Phrases.arriveHome(r, "bác tài", 19, true);
            String hFamLate = Phrases.arriveHome(r, "bác tài", 22, true);
            ok(hDay.length() > 15 && !hDay.contains("{") && hDay.contains("Bác tài"), "arriveHome thường: " + hDay);
            ok(hLate.toLowerCase().contains("nhẹ nhàng") && hLate.toLowerCase().contains("bé") && !hLate.contains("{"), "arriveHome khuya: " + hLate);
            ok(hFam.toLowerCase().contains("cả nhà") && !hFam.contains("{") && hFam.contains("Bác tài"), "arriveHome cả nhà: " + hFam);
            ok(hFamLate.toLowerCase().contains("cả nhà") && hFamLate.toLowerCase().contains("nhẹ nhàng") && !hFamLate.contains("{"), "arriveHome cả nhà khuya: " + hFamLate);
        }
        // khoảng cách Haversine (Hà Nội ~100 m và 0 m và NaN)
        ok(Phrases.haversineMeters(21.0285, 105.8542, 21.0285, 105.8542) < 0.01, "haversine trùng điểm");
        double d111 = Phrases.haversineMeters(21.0285, 105.8542, 21.0295, 105.8542);
        ok(d111 > 105.0 && d111 < 118.0, "haversine ~111 m: " + d111);
        ok(Double.isNaN(Phrases.haversineMeters(Double.NaN, 105.8542, 21.0285, 105.8542)), "haversine NaN");
        if (fail > 0) { System.out.println(fail + " FAIL"); System.exit(1); }
        System.out.println("PhrasesTest OK");
    }
}

import com.lamslab.launcher.PartyGuess;

import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.Random;
import java.util.Set;

/** 2.2.5 (T06 lượt 2): Unit test cho PartyGuess (đoán số người, học lịch sử ≤500 dòng, độ chính xác, câu chào 2 bé). */
public class PartyGuessTest {
    static int pass = 0, fail = 0;

    static void ok(boolean c, String m) {
        if (c) pass++;
        else { fail++; System.out.println("FAIL: " + m); }
    }

    public static void main(String[] args) {
        PartyGuess pg = new PartyGuess();

        // Câu chào mặc định cho các bé dùng vai chung ("hai bé", "bé")
        ok("Chào hai bé!".equals(PartyGuess.soften("Chào hai bé!")), "soften giữ nguyên câu chuẩn");
        for (String g : PartyGuess.MORNING_GREETINGS) ok(g.toLowerCase().contains("hai bé"), "chào sáng gọi hai bé: " + g);
        for (String g : PartyGuess.AFTERNOON_GREETINGS) ok(g.toLowerCase().contains("hai bé"), "chào chiều gọi hai bé: " + g);
        ok(pg.nextAfternoonSingleGreeting("", new Random(1)).toLowerCase().contains("bé"), "đón 1 bé mặc định → bé");
        ok(pg.nextAfternoonSingleGreeting(PartyGuess.KID_SMALL, new Random(1)).contains(PartyGuess.KID_SMALL), "đón 1 bé theo tên hiển thị");

        // 1. Khung giờ đưa đón mặc định (ngày thường 6:00-8:30, 15:00-17:00 – lượt 3)
        ok(pg.isMorningWindow(true, 7 * 60 + 15), "07:15 T2 trong khung sáng");
        ok(!pg.isMorningWindow(false, 7 * 60 + 15), "Chủ nhật không trong khung sáng");
        ok(pg.isAfternoonWindow(true, 16 * 60 + 10), "16:10 T2 trong khung chiều 15:00-17:00");
        ok(pg.isAfternoonWindow(true, 15 * 60), "15:00 T2 trong khung chiều");
        ok(!pg.isAfternoonWindow(true, 17 * 60 + 30), "17:30 ngoài khung chiều 15:00-17:00");
        ok(!pg.isSchoolWindow(true, 11 * 60), "11:00 ngoài khung đưa đón");

        // Lượt 3: shouldPromptParty (sáng đi thẳng làm không cửa phụ/sau => KHÔNG hỏi)
        PartyGuess.Features fAmAlone = new PartyGuess.Features();
        fAmAlone.dow = 2; fAmAlone.hour = 7; fAmAlone.minute = 15;
        ok(!pg.shouldPromptParty(fAmAlone), "sáng đi 1 mình không mở cửa sau/phụ ⇒ không hiện thẻ hỏi");
        fAmAlone.frontPassDoor = true;
        ok(pg.shouldPromptParty(fAmAlone), "sáng có mở cửa phụ ⇒ hiện thẻ hỏi");

        // Chào từng bé khi đón chiều ở trường tương ứng
        String sSmall = pg.nextAfternoonSingleGreeting(PartyGuess.KID_SMALL, new Random(3));
        String sBig = pg.nextAfternoonSingleGreeting(PartyGuess.KID_BIG, new Random(4));
        ok(sSmall.contains(PartyGuess.KID_SMALL) && !sSmall.contains("{"), "đón 1 bé nhỏ: " + sSmall);
        ok(sBig.contains(PartyGuess.KID_BIG) && !sBig.contains("{"), "đón 1 bé lớn: " + sBig);

        // 2. Luật cảm biến khi chưa có lịch sử
        PartyGuess.Features fSchool = new PartyGuess.Features();
        fSchool.dow = 2; fSchool.hour = 7; fSchool.minute = 10;
        fSchool.frontPassDoor = true; fSchool.rearDoorCount = 2;
        PartyGuess.Guess g1 = pg.guess(fSchool);
        ok(g1.count == 3 && g1.hasBothKids(), "sáng đi học có cửa phụ+sau => đoán 3 (Bé lớn, Bé nhỏ): " + g1.count + " " + g1.members);

        PartyGuess.Features fAlone = new PartyGuess.Features();
        fAlone.dow = 3; fAlone.hour = 10; fAlone.minute = 0;
        PartyGuess.Guess g2 = pg.guess(fAlone);
        ok(g2.count == 1 && g2.members.isEmpty(), "không cửa/ghế phụ/BLE => đoán 1 người");

        PartyGuess.Features fWife = new PartyGuess.Features();
        fWife.dow = 7; fWife.hour = 19; fWife.minute = 0; fWife.bleWifePresent = true; fWife.passOccupied = true;
        PartyGuess.Guess g3 = pg.guess(fWife);
        ok(g3.count == 2 && g3.members.contains(PartyGuess.WIFE), "có máy Vợ => đoán 2 (Vợ)");

        // 3. Học lại theo tần suất + serialize/deserialize + độ chính xác + xoay vòng 500 dòng
        PartyGuess.Features fLearn = new PartyGuess.Features();
        fLearn.dow = 4; fLearn.hour = 17; fLearn.minute = 0; fLearn.frontPassDoor = true; fLearn.rearDoorCount = 1;
        pg.addRecord(new PartyGuess.Record(1000L, fLearn, 3, 2, true, Collections.singletonList(PartyGuess.KID_BIG)));
        pg.addRecord(new PartyGuess.Record(2000L, fLearn, 3, 2, true, Collections.singletonList(PartyGuess.KID_BIG)));
        pg.addRecord(new PartyGuess.Record(3000L, fLearn, 2, 2, true, Collections.singletonList(PartyGuess.KID_BIG)));
        PartyGuess.Guess gLearned = pg.guess(fLearn);
        ok("history".equals(gLearned.source) && gLearned.count == 2 && gLearned.members.contains(PartyGuess.KID_BIG),
                "học theo tần suất bucket => 2 (Bé lớn): " + gLearned.source + " " + gLearned.count);

        int[] acc = pg.accuracyRecent(20);
        ok(acc[0] == 1 && acc[1] == 3, "độ chính xác 1/3: " + acc[0] + "/" + acc[1]);
        ok("đoán đúng 1/3 chuyến gần đây".equals(pg.accuracyLabelVi(20)), "nhãn độ chính xác: " + pg.accuracyLabelVi(20));

        // Bản ghi không xác nhận (timeout 15s) không tính vào mẫu số độ chính xác
        pg.addRecord(new PartyGuess.Record(4000L, fLearn, 2, 2, false, Collections.singletonList(PartyGuess.KID_BIG)));
        int[] acc2 = pg.accuracyRecent(20);
        ok(acc2[0] == 1 && acc2[1] == 3, "chuyến không xác nhận không làm lệch độ chính xác");

        // Serialize / deserialize round-trip + toEventJson
        String saved = pg.serialize();
        PartyGuess pg2 = PartyGuess.deserialize(saved);
        ok(pg2.historySize() == 4, "round-trip size=4: " + pg2.historySize());
        ok("đoán đúng 1/3 chuyến gần đây".equals(pg2.accuracyLabelVi(20)), "round-trip accuracy giữ nguyên");
        String evJson = PartyGuess.toEventJson(pg2.historyCopy().get(0));
        ok(evJson.startsWith("{\"type\":\"party\",\"data\":{") && evJson.contains("\"" + PartyGuess.KID_BIG + "\""), "toEventJson đúng chuẩn: " + evJson);

        // Xoay vòng tối đa 500 dòng
        PartyGuess cap = new PartyGuess();
        for (int i = 0; i < 530; i++) {
            cap.addRecord(new PartyGuess.Record(i, fAlone, 1, 1, true, Collections.<String>emptyList()));
        }
        ok(cap.historySize() == PartyGuess.MAX_HISTORY, "giới hạn xoay vòng 500 dòng: " + cap.historySize());
        ok(cap.historyCopy().get(0).ts == 30L, "cắt bỏ 30 bản ghi cũ nhất: " + cap.historyCopy().get(0).ts);

        // 4. Câu chào 2 bé (≥ 6 câu sáng & ≥ 6 câu chiều, không lặp liền nhau)
        ok(PartyGuess.MORNING_GREETINGS.length >= 6, "≥6 câu chào sáng: " + PartyGuess.MORNING_GREETINGS.length);
        ok(PartyGuess.AFTERNOON_GREETINGS.length >= 6, "≥6 câu chào chiều: " + PartyGuess.AFTERNOON_GREETINGS.length);
        Random rnd = new Random(7);
        String prevM = null;
        Set<String> seenM = new HashSet<String>();
        for (int i = 0; i < 20; i++) {
            String s = pg.nextMorningGreeting(3, rnd);
            ok(!s.equals(prevM), "chào sáng không lặp liền nhau");
            ok(s.toLowerCase().contains(PartyGuess.KIDS_BOTH), "có gọi hai bé: " + s);
            seenM.add(s);
            prevM = s;
        }
        ok(seenM.size() >= 4, "đa dạng câu chào sáng: " + seenM.size());

        String prevA = null;
        for (int i = 0; i < 12; i++) {
            String s = pg.nextAfternoonGreeting(4, rnd);
            ok(!s.equals(prevA), "chào chiều không lặp liền nhau");
            ok(s.toLowerCase().contains(PartyGuess.KIDS_BOTH), "chào chiều có gọi hai bé: " + s);
            prevA = s;
        }

        // Chỉnh khung giờ tuỳ biến
        pg.setWindows(7 * 60, 8 * 60, 17 * 60, 18 * 60);
        ok(!pg.isMorningWindow(true, 6 * 60 + 30), "sau khi chỉnh 7:00-8:00 thì 6:30 ngoài khung");
        ok(pg.isMorningWindow(true, 7 * 60 + 30), "7:30 trong khung mới");

        System.out.println("PartyGuessTest: " + pass + " pass, " + fail + " fail");
        if (fail > 0) System.exit(1);
    }
}

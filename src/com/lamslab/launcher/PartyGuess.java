package com.lamslab.launcher;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.Set;

/**
 * Bộ đoán số người & ai trên xe đầu chuyến + học lại lịch sử (≤500 dòng xoay vòng)
 * + câu chào các bé theo thứ/buổi (≥6 biến thể, không lặp liền nhau).
 * Java thuần, không phụ thuộc Android.
 */
public final class PartyGuess {
    public static final int MAX_HISTORY = 500;
    public static final String KID_BIG = "Bé lớn";
    public static final String KID_SMALL = "Bé nhỏ";
    public static final String WIFE = "Vợ";
    public static final String GUEST = "Khách";
    public static final String[] MEMBER_OPTIONS = {KID_BIG, KID_SMALL, WIFE, GUEST};

    /** Đặc trưng đầu chuyến để đoán số người. */
    public static final class Features {
        /** Calendar.DAY_OF_WEEK (1=CN, 2=T2..7=T7). */
        public int dow = 2;
        public int hour = 7;
        public int minute = 0;
        public boolean passOccupied;
        public boolean frontPassDoor;
        public int rearDoorCount;
        public boolean bleWifePresent;
        public int bleStrangerCount;

        public boolean isWeekday() { return dow >= 2 && dow <= 6; }
        public int minuteOfDay() { return hour * 60 + minute; }

        /** Mẫu cửa/ghế rút gọn để gom bucket tần suất: 0=chỉ lái, 1=có ghế/cửa phụ, 2=chỉ cửa sau, 3=cả trước+sau. */
        public int doorPattern() {
            int f = (passOccupied || frontPassDoor) ? 1 : 0;
            int r = rearDoorCount > 0 ? 2 : 0;
            return f | r;
        }
    }

    /** Kết quả đoán đầu chuyến. */
    public static final class Guess {
        public final int count; // 1..4
        public final List<String> members;
        public final String source; // "history" | "rule"

        public Guess(int count, List<String> members, String source) {
            this.count = Math.max(1, Math.min(4, count));
            this.members = members == null ? new ArrayList<String>() : new ArrayList<String>(members);
            this.source = source == null ? "rule" : source;
        }

        public boolean hasBothKids() {
            return members.contains(KID_BIG) && members.contains(KID_SMALL);
        }

        public boolean hasAnyKid() {
            return members.contains(KID_BIG) || members.contains(KID_SMALL);
        }
    }

    /** Bản ghi 1 chuyến để học & gửi sự kiện 'party' qua ObdRecorder. */
    public static final class Record {
        public final long ts;
        public final int dow;
        public final int hour;
        public final int minute;
        public final boolean passOccupied;
        public final boolean frontPassDoor;
        public final int rearDoorCount;
        public final boolean bleWifePresent;
        public final int bleStrangerCount;
        public final int guessed;
        public final int actual;
        public final boolean confirmed;
        public final List<String> who;

        public Record(long ts, Features f, int guessed, int actual, boolean confirmed, List<String> who) {
            this.ts = ts;
            this.dow = f.dow;
            this.hour = f.hour;
            this.minute = f.minute;
            this.passOccupied = f.passOccupied;
            this.frontPassDoor = f.frontPassDoor;
            this.rearDoorCount = f.rearDoorCount;
            this.bleWifePresent = f.bleWifePresent;
            this.bleStrangerCount = f.bleStrangerCount;
            this.guessed = Math.max(1, Math.min(4, guessed));
            this.actual = Math.max(1, Math.min(4, actual));
            this.confirmed = confirmed;
            this.who = who == null ? new ArrayList<String>() : new ArrayList<String>(who);
        }

        public boolean isWeekday() { return dow >= 2 && dow <= 6; }

        public int doorPattern() {
            int f = (passOccupied || frontPassDoor) ? 1 : 0;
            int r = rearDoorCount > 0 ? 2 : 0;
            return f | r;
        }

        public boolean guessCorrect() { return confirmed && guessed == actual; }
    }

    private final List<Record> history = new ArrayList<Record>();
    private int amStartMin = SchoolRun.DEFAULT_AM_START;
    private int amEndMin = SchoolRun.DEFAULT_AM_END;
    private int pmStartMin = SchoolRun.DEFAULT_PM_START;
    private int pmEndMin = SchoolRun.DEFAULT_PM_END;
    private int lastMorningIdx = -1;
    private int lastAfternoonIdx = -1;

    public void setWindows(int amStart, int amEnd, int pmStart, int pmEnd) {
        this.amStartMin = amStart;
        this.amEndMin = amEnd;
        this.pmStartMin = pmStart;
        this.pmEndMin = pmEnd;
    }

    public boolean isMorningWindow(boolean weekday, int minuteOfDay) {
        return weekday && minuteOfDay >= amStartMin && minuteOfDay <= amEndMin;
    }

    public boolean isAfternoonWindow(boolean weekday, int minuteOfDay) {
        return weekday && minuteOfDay >= pmStartMin && minuteOfDay <= pmEndMin;
    }

    public boolean isSchoolWindow(boolean weekday, int minuteOfDay) {
        return isMorningWindow(weekday, minuteOfDay) || isAfternoonWindow(weekday, minuteOfDay);
    }

    /**
     * Lượt 3: Điều kiện hiện thẻ hỏi số người đầu chuyến.
     * - Bắt buộc trong khung giờ đưa đón (điều kiện cần).
     * - Phải có dấu hiệu khách/đồ (ghế phụ, cửa phụ, cửa sau, hoặc BLE người nhà) ⇒ nếu sáng bác tài lên xe 1 mình
     *   đi thẳng chỗ làm (không mở cửa sau/cửa phụ) thì KHÔNG hỏi, KHÔNG chào bé.
     */
    public boolean shouldPromptParty(Features f) {
        if (f == null) return false;
        if (!isSchoolWindow(f.isWeekday(), f.minuteOfDay())) return false;
        return f.passOccupied || f.frontPassDoor || f.rearDoorCount > 0 || f.bleWifePresent;
    }

    public int historySize() { return history.size(); }

    public List<Record> historyCopy() { return new ArrayList<Record>(history); }

    public void addRecord(Record r) {
        if (r == null) return;
        history.add(r);
        while (history.size() > MAX_HISTORY) history.remove(0);
    }

    /** Đoán số người + ai đi cùng: đếm tần suất theo (ngày thường/cuối tuần, giờ, mẫu cửa) + luật cảm biến. */
    public Guess guess(Features f) {
        if (f == null) return new Guess(1, Collections.<String>emptyList(), "rule");
        boolean wk = f.isWeekday();
        int pat = f.doorPattern();

        // 1. Đếm tần suất theo bucket (weekday, hour, doorPattern) từ các chuyến đã xác nhận
        Map<Integer, Integer> cntFreq = new HashMap<Integer, Integer>();
        Map<String, Integer> whoFreq = new HashMap<String, Integer>();
        int matched = 0;
        for (int i = 0; i < history.size(); i++) {
            Record r = history.get(i);
            if (!r.confirmed) continue;
            if (r.isWeekday() == wk && r.hour == f.hour && r.doorPattern() == pat) {
                matched++;
                Integer c = cntFreq.get(r.actual);
                cntFreq.put(r.actual, c == null ? 1 : c + 1);
                String wkKey = joinWho(r.who);
                Integer w = whoFreq.get(wkKey);
                whoFreq.put(wkKey, w == null ? 1 : w + 1);
            }
        }
        if (matched >= 2) {
            int bestCnt = 1, bestScore = -1;
            for (Map.Entry<Integer, Integer> e : cntFreq.entrySet()) {
                if (e.getValue() > bestScore) { bestScore = e.getValue(); bestCnt = e.getKey(); }
            }
            if ((f.passOccupied || f.bleWifePresent) && bestCnt < 2) bestCnt = 2;
            String bestWhoKey = "";
            int bestWhoScore = -1;
            for (Map.Entry<String, Integer> e : whoFreq.entrySet()) {
                if (e.getValue() > bestWhoScore) { bestWhoScore = e.getValue(); bestWhoKey = e.getKey(); }
            }
            List<String> members = bestCnt <= 1 ? new ArrayList<String>() : splitWho(bestWhoKey);
            if (bestCnt >= 2 && members.isEmpty()) members = defaultMembersFor(bestCnt, f);
            return new Guess(bestCnt, members, "history");
        }

        // 2. Luật cảm biến + giờ/thứ + BLE
        boolean schoolWin = isSchoolWindow(wk, f.minuteOfDay());
        boolean hasFront = f.passOccupied || f.frontPassDoor;
        boolean hasRear = f.rearDoorCount > 0;

        if (schoolWin && (hasFront || hasRear)) {
            if (f.bleWifePresent) {
                return new Guess(4, Arrays.asList(KID_BIG, KID_SMALL, WIFE), "rule");
            }
            return new Guess(3, Arrays.asList(KID_BIG, KID_SMALL), "rule");
        }
        if (f.bleWifePresent) {
            if (hasRear) return new Guess(4, Arrays.asList(KID_BIG, KID_SMALL, WIFE), "rule");
            return new Guess(2, Collections.singletonList(WIFE), "rule");
        }
        if (f.bleStrangerCount >= 2 && (hasFront || hasRear)) {
            return new Guess(hasRear && hasFront ? 3 : 2, Collections.singletonList(GUEST), "rule");
        }
        if (hasFront) {
            return new Guess(2, Collections.singletonList(wk ? GUEST : WIFE), "rule");
        }
        return new Guess(1, Collections.<String>emptyList(), "rule");
    }

    public List<String> defaultMembersFor(int count, Features f) {
        if (count <= 1) return new ArrayList<String>();
        boolean schoolWin = f != null && isSchoolWindow(f.isWeekday(), f.minuteOfDay());
        if (count == 2) {
            if (f != null && f.bleWifePresent) return new ArrayList<String>(Collections.singletonList(WIFE));
            if (schoolWin) return new ArrayList<String>(Collections.singletonList(KID_BIG));
            return new ArrayList<String>(Collections.singletonList(f != null && f.bleStrangerCount >= 2 ? GUEST : WIFE));
        }
        if (count == 3) {
            if (f != null && f.bleWifePresent) return new ArrayList<String>(Arrays.asList(WIFE, KID_BIG));
            return new ArrayList<String>(Arrays.asList(KID_BIG, KID_SMALL));
        }
        return new ArrayList<String>(Arrays.asList(KID_BIG, KID_SMALL, WIFE));
    }

    /** Độ chính xác trên tối đa lastN chuyến gần nhất đã xác nhận: {correct, total}. */
    public int[] accuracyRecent(int lastN) {
        int correct = 0, total = 0;
        for (int i = history.size() - 1; i >= 0 && total < lastN; i--) {
            Record r = history.get(i);
            if (!r.confirmed) continue;
            total++;
            if (r.guessed == r.actual) correct++;
        }
        return new int[]{correct, total};
    }

    /** Dòng hiển thị trong Chi tiết OBD. */
    public String accuracyLabelVi(int lastN) {
        int[] a = accuracyRecent(lastN);
        if (a[1] == 0) return "chưa có chuyến xác nhận";
        return "đoán đúng " + a[0] + "/" + a[1] + " chuyến gần đây";
    }

    // ---- Lưu / đọc lịch sử dạng JSONL (≤500 dòng xoay vòng) ----

    public String serialize() {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < history.size(); i++) {
            if (i > 0) sb.append('\n');
            sb.append(recordToJson(history.get(i)));
        }
        return sb.toString();
    }

    public static PartyGuess deserialize(String raw) {
        PartyGuess pg = new PartyGuess();
        if (raw == null || raw.trim().length() == 0) return pg;
        String[] lines = raw.split("\\r?\\n");
        for (int i = 0; i < lines.length; i++) {
            String ln = lines[i].trim();
            if (ln.length() < 2 || ln.charAt(0) != '{') continue;
            Record r = parseRecordJson(ln);
            if (r != null) pg.addRecord(r);
        }
        return pg;
    }

    /** JSON sự kiện gửi qua ObdRecorder: {"type":"party","data":{...}}. */
    public static String toEventJson(Record r) {
        return "{\"type\":\"party\",\"data\":" + recordToJson(r) + "}";
    }

    public static String recordToJson(Record r) {
        StringBuilder sb = new StringBuilder();
        sb.append("{\"ts\":").append(r.ts)
                .append(",\"dow\":").append(r.dow)
                .append(",\"h\":").append(r.hour)
                .append(",\"m\":").append(r.minute)
                .append(",\"pass\":").append(r.passOccupied)
                .append(",\"fr\":").append(r.frontPassDoor)
                .append(",\"rear\":").append(r.rearDoorCount)
                .append(",\"wife\":").append(r.bleWifePresent)
                .append(",\"ble_str\":").append(r.bleStrangerCount)
                .append(",\"guessed\":").append(r.guessed)
                .append(",\"actual\":").append(r.actual)
                .append(",\"confirmed\":").append(r.confirmed)
                .append(",\"who\":[");
        for (int i = 0; i < r.who.size(); i++) {
            if (i > 0) sb.append(',');
            sb.append('"').append(esc(r.who.get(i))).append('"');
        }
        sb.append("]}");
        return sb.toString();
    }

    @SuppressWarnings("unchecked")
    private static Record parseRecordJson(String json) {
        try {
            Object obj = ObdbGlossary.MiniJson.parse(json);
            if (!(obj instanceof Map)) return null;
            Map<String, Object> m = (Map<String, Object>) obj;
            Features f = new Features();
            f.dow = intVal(m.get("dow"), 2);
            f.hour = intVal(m.get("h"), 7);
            f.minute = intVal(m.get("m"), 0);
            f.passOccupied = Boolean.TRUE.equals(m.get("pass"));
            f.frontPassDoor = Boolean.TRUE.equals(m.get("fr"));
            f.rearDoorCount = intVal(m.get("rear"), 0);
            f.bleWifePresent = Boolean.TRUE.equals(m.get("wife"));
            f.bleStrangerCount = intVal(m.get("ble_str"), 0);
            long ts = longVal(m.get("ts"), 0L);
            int guessed = intVal(m.get("guessed"), 1);
            int actual = intVal(m.get("actual"), guessed);
            boolean confirmed = Boolean.TRUE.equals(m.get("confirmed"));
            List<String> who = new ArrayList<String>();
            Object wo = m.get("who");
            if (wo instanceof List) {
                for (Object item : (List<?>) wo) {
                    if (item != null) who.add(String.valueOf(item));
                }
            }
            return new Record(ts, f, guessed, actual, confirmed, who);
        } catch (Throwable ignored) {
            return null;
        }
    }

    // ---- Câu chào 2 bé (≥6 biến thể, không lặp liền nhau) ----

    // Cách gọi mặc định cho các bé: cả hai = "hai bé", một bé = "bé".
    public static final String KIDS_BOTH = "hai bé";
    public static final String KID_ONE = "bé";

    public static final String[] MORNING_GREETINGS = {
            "Chào hai bé! Sẵn sàng đi học chưa nào?",
            "Chào hai bé yêu! Hôm nay đi học thật vui nhé!",
            "Hai bé ơi! Thắt dây gọn gàng rồi cùng đi học nào!",
            "Chào buổi sáng hai bé! Chúc hai bé một ngày học thật nhiều niềm vui!",
            "Hai bé đã sẵn sàng chinh phục ngày mới chưa nào?",
            "Chào hai bé! Nhớ mang đủ cặp sách rồi cùng lên đường nhé!",
            "Chào buổi sáng nhà mình! Hai bé hôm nay học thật ngoan nha!"
    };

    public static final String[] AFTERNOON_GREETINGS = {
            "Hai bé tan học rồi! Hôm nay ở trường vui không?",
            "Chào hai bé! Hôm nay đi học có chuyện gì vui kể nghe nào!",
            "Đón hai bé về nhà thôi! Hôm nay ở lớp học ngoan chứ?",
            "Hai bé lên xe rồi! Về nhà nghỉ ngơi ăn cơm ngon nha!",
            "Chào buổi chiều hai bé! Hôm nay ở lớp có gì thú vị không nào?",
            "Hai bé tan trường rồi! Mình về nhà thôi nhé!"
    };

    private static final String[] AFTERNOON_SINGLE_TEMPLATES = {
            "{kid} tan học rồi! Hôm nay ở trường vui không con?",
            "Chào {kid} tan trường nhé! Hôm nay ở lớp có chuyện gì vui kể nghe nào!",
            "Đón {kid} về thôi! Hôm nay ở lớp có ngoan không nào?"
    };
    private int lastSingleIdx = -1;

    public static final String NICK_BIG = "bé lớn", NICK_SMALL = "bé nhỏ";
    /** Luật nhắc các bé cho prompt AI: xưng hô thân thiện, ấm áp. */
    public static final String AI_KID_RULE = "Khi có các bé trên xe, hãy xưng hô thân thiện, ấm áp: "
            + "nhắc cả hai thì gọi \"hai bé\", nhắc một bé thì gọi \"bé\". ";

    /** Bộ lọc cuối cho câu hiện/đọc (điểm mở rộng giữ chữ ký cũ). */
    public static String soften(String text) {
        return text;
    }

    /** Giữ tên cũ cho chỗ gọi cũ: đi qua soften(). */
    public static String pairKids(String text, Random rnd) {
        return soften(text);
    }

    public static String nick(String text, Random rnd) {
        return soften(text);
    }

    /** Chọn câu chào sáng cho 2 bé (ưu tiên điểm nhấn thứ 2 đầu tuần / thứ 6 cuối tuần, không lặp câu liền trước). */
    public String nextMorningGreeting(int dow, Random rnd) {
        return pairKids(pickGreeting(MORNING_GREETINGS, dow, true, rnd), rnd);
    }

    /** Chọn câu chào chiều đón 2 bé tan học (không lặp câu liền trước). */
    public String nextAfternoonGreeting(int dow, Random rnd) {
        return pairKids(pickGreeting(AFTERNOON_GREETINGS, dow, false, rnd), rnd);
    }

    /** Chào 1 bé vừa đón tại trường tương ứng (vd bé nhỏ ở trường 2 trước khi sang đón bé lớn). */
    public String nextAfternoonSingleGreeting(String kidName, Random rnd) {
        int n = AFTERNOON_SINGLE_TEMPLATES.length;
        int idx = rnd == null ? (lastSingleIdx + 1) % n : rnd.nextInt(n);
        if (n > 1 && idx == lastSingleIdx) idx = (idx + 1) % n;
        lastSingleIdx = idx;
        String name = (kidName != null && kidName.trim().length() > 0) ? kidName.trim() : KID_ONE;
        String tpl = AFTERNOON_SINGLE_TEMPLATES[idx];
        String use = tpl.startsWith("{kid}") ? Phrases.cap(name) : name;
        return soften(tpl.replace("{kid}", use));
    }

    private String pickGreeting(String[] pool, int dow, boolean morning, Random rnd) {
        int last = morning ? lastMorningIdx : lastAfternoonIdx;
        int n = pool.length;
        int idx;
        if (rnd == null) {
            idx = (last + 1) % n;
        } else {
            idx = rnd.nextInt(n);
            if (n > 1 && idx == last) idx = (idx + 1 + rnd.nextInt(n - 1)) % n;
        }
        if (morning) lastMorningIdx = idx; else lastAfternoonIdx = idx;
        String base = pool[idx];
        if (morning && dow == 2 && idx == 0) {
            return "Thứ hai đầu tuần rồi! " + base;
        }
        if (morning && dow == 6 && idx == 1) {
            return "Thứ sáu sắp cuối tuần rồi! " + base;
        }
        return base;
    }

    public static String fmtMin(int minuteOfDay) {
        int m = Math.max(0, Math.min(23 * 60 + 59, minuteOfDay));
        return String.format(Locale.US, "%02d:%02d", m / 60, m % 60);
    }

    private static String joinWho(List<String> who) {
        if (who == null || who.isEmpty()) return "";
        Set<String> s = new LinkedHashSet<String>(who);
        List<String> l = new ArrayList<String>(s);
        Collections.sort(l);
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < l.size(); i++) {
            if (i > 0) sb.append('|');
            sb.append(l.get(i));
        }
        return sb.toString();
    }

    private static List<String> splitWho(String key) {
        List<String> out = new ArrayList<String>();
        if (key == null || key.length() == 0) return out;
        String[] parts = key.split("\\|");
        for (int i = 0; i < parts.length; i++) {
            if (parts[i].length() > 0) out.add(parts[i]);
        }
        return out;
    }

    private static int intVal(Object o, int def) {
        return o instanceof Number ? ((Number) o).intValue() : def;
    }

    private static long longVal(Object o, long def) {
        return o instanceof Number ? ((Number) o).longValue() : def;
    }

    private static String esc(String s) {
        if (s == null) return "";
        return s.replace("\\", "\\\\").replace("\"", "\\\"");
    }
}

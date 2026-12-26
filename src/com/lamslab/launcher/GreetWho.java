package com.lamslab.launcher;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Random;

/**
 * Luật chào theo người trên xe – Java thuần (không import Android).
 * Ưu tiên từ trên xuống:
 * 1. Người lạ (stranger) → "người lạ ơi 👋"; người lái = "bác tài".
 * 2. Gia đình (crewManual="family", override="all", hoặc ≥ 2 máy người lớn) → "cả nhà [họ]"; người lái = "bác tài".
 * 3. Có bé (crewManual="kid", hoặc crewManual==null && crewNow="kid") → "hai bé" / "các bé" (ổn định theo ngày);
 *    người lái vẫn theo mục 4.
 * 4. 1 người lái: 1 máy người lớn nhận ra (hoặc override 1 người lớn) → cách chào người đó;
 *    không nhận ra ai → người lớn đầu danh sách, không có thì "bác tài".
 */
public final class GreetWho {
    public static final String DEFAULT_DRIVER = "bác tài";
    public static final String STRANGER_GREET = "người lạ ơi \uD83D\uDC4B";
    public static final String KIDS_GREET_A = PartyGuess.KIDS_BOTH;   // "hai bé"
    public static final String KIDS_GREET_B = "các bé";

    // Cách gọi vai vợ: gọi xen kẽ mỗi chuyến khi greet mặc định là "vợ".
    public static final String WIFE_CANON = "vợ";
    public static final String WIFE_CALL_MAIN = "vợ";
    public static final String WIFE_CALL_ALT_A = "vợ yêu";
    public static final String WIFE_CALL_ALT_B = "bà xã";

    private GreetWho() { }

    /** Giữ tương thích chữ ký cho dữ liệu cũ; không tự đổi tên do người dùng đặt. */
    public static String migrateLegacyGreet(String greet) {
        return greet;
    }

    /** Greet cấu hình có đang là "vợ" (để kích hoạt xen kẽ theo chuyến) hay không. */
    public static boolean isWifeCanonGreet(String greet) {
        return greet != null && WIFE_CANON.equalsIgnoreCase(greet.trim());
    }

    /** Một trong 3 cách gọi hợp lệ của chuyến khi greet là "vợ". */
    public static boolean isValidWifeTripCall(String call) {
        if (call == null) return false;
        String s = call.trim();
        return WIFE_CALL_MAIN.equals(s) || WIFE_CALL_ALT_A.equals(s) || WIFE_CALL_ALT_B.equals(s);
    }

    /** Cách gọi thân mật xen kẽ (không lặp cùng loại hai chuyến liền). */
    public static boolean isIntimateWifeCall(String call) {
        if (call == null) return false;
        String s = call.trim();
        return WIFE_CALL_ALT_A.equals(s) || WIFE_CALL_ALT_B.equals(s);
    }

    /**
     * Chọn cách gọi cho 1 chuyến mới khi greet gốc là "vợ".
     * Phân phối dừng: 60% "vợ", 20% "vợ yêu", 20% "bà xã";
     * không bao giờ lặp cùng cách gọi thân mật ("vợ yêu" / "bà xã") hai chuyến liền.
     * Nếu rawGreet khác "vợ" -> trả nguyên rawGreet.
     */
    public static String pickWifeTripCall(String rawGreet, String prevTripCall, Random rnd) {
        if (!isWifeCanonGreet(rawGreet)) {
            return rawGreet == null ? "" : rawGreet.trim();
        }
        int r = rnd == null ? 0 : rnd.nextInt(100);
        String prev = prevTripCall == null ? "" : prevTripCall.trim();
        if (WIFE_CALL_ALT_A.equals(prev)) {
            return r < 75 ? WIFE_CALL_MAIN : WIFE_CALL_ALT_B;
        }
        if (WIFE_CALL_ALT_B.equals(prev)) {
            return r < 75 ? WIFE_CALL_MAIN : WIFE_CALL_ALT_A;
        }
        if (WIFE_CALL_MAIN.equals(prev)) {
            if (r < 50) return WIFE_CALL_MAIN;
            if (r < 75) return WIFE_CALL_ALT_A;
            return WIFE_CALL_ALT_B;
        }
        if (r < 60) return WIFE_CALL_MAIN;
        if (r < 80) return WIFE_CALL_ALT_A;
        return WIFE_CALL_ALT_B;
    }

    /**
     * Giữ ổn định mã chuyến khi Activity khởi tạo lại trong cùng tiến trình hoặc vừa khởi động lại
     * do tự cập nhật im lặng; chỉ tăng mã chuyến khi mở máy/chuyến mới thật sự.
     */
    public static long nextTripIdForLaunch(long savedTripId, boolean sameProcess, boolean updateRestart) {
        if ((sameProcess || updateRestart) && savedTripId > 0L) {
            return savedTripId;
        }
        return savedTripId > 0L ? (savedTripId + 1L) : 1L;
    }

    /**
     * Trả cách gọi ổn định trong suốt một chuyến (kể cả khi Launcher khởi động lại giữa chuyến do tự cập nhật).
     * Khi sang chuyến mới (currentTripId != savedTripId) mới bốc cách gọi mới qua {@link #pickWifeTripCall}.
     */
    public static String resolveTripWifeCall(String rawGreet, long currentTripId,
                                             long savedTripId, String savedCall,
                                             String prevTripCall, Random rnd) {
        if (!isWifeCanonGreet(rawGreet)) {
            return rawGreet == null ? "" : rawGreet.trim();
        }
        if (currentTripId > 0L && savedTripId == currentTripId && isValidWifeTripCall(savedCall)) {
            return savedCall.trim();
        }
        return pickWifeTripCall(rawGreet, prevTripCall, rnd);
    }

    /** Áp cách gọi của chuyến (nếu rawGreet là "vợ"), vẫn đi qua PartyGuess.soften. */
    public static String effectiveGreet(String rawGreet, String fallbackName, String wifeTripCall) {
        String raw = rawGreet != null && rawGreet.trim().length() > 0
                ? rawGreet.trim()
                : (fallbackName == null ? "" : fallbackName.trim());
        if (raw.length() == 0) return DEFAULT_DRIVER;
        if (isWifeCanonGreet(raw) && isValidWifeTripCall(wifeTripCall)) {
            return PartyGuess.soften(wifeTripCall.trim());
        }
        return PartyGuess.soften(raw);
    }

    /** Ghi chú bối cảnh cho prompt AI giữ đúng cách gọi thân mật cho vai vợ trong chuyến. */
    public static String aiWifeHint(String rawGreet, String tripCall) {
        String call = tripCall == null ? "" : tripCall.trim();
        if (!isWifeCanonGreet(rawGreet) && !WIFE_CALL_MAIN.equalsIgnoreCase(call)) return "";
        String useCall = call.length() > 0 ? call : WIFE_CALL_MAIN;
        return "(Chuyến này gọi vợ của bác tài là \"" + useCall
                + "\", giữ giọng thân mật, ấm áp và xưng hô nhất quán). ";
    }

    /** Dữ liệu thuần 1 người trong danh sách riders. */
    public static final class Person {
        public final String name;
        public final String greet;
        public final boolean kid;
        public final boolean present;

        public Person(String name, String greet, boolean kid, boolean present) {
            this.name = name == null ? "" : name.trim();
            this.greet = greet == null ? "" : greet.trim();
            this.kid = kid;
            this.present = present;
        }
    }

    /** Kết quả xác định tên chào, tên gọi người lái và danh sách người lớn có mặt. */
    public static final class Result {
        public final String greetName;
        public final String driverName;
        public final String driverRiderName;
        public final List<Person> presentAdults;
        public final boolean stranger;
        public final boolean family;
        public final boolean kids;
        public final boolean hasValidOverride;

        public Result(String greetName, String driverName, String driverRiderName,
                      List<Person> presentAdults, boolean stranger, boolean family,
                      boolean kids, boolean hasValidOverride) {
            this.greetName = greetName;
            this.driverName = driverName;
            this.driverRiderName = driverRiderName;
            this.presentAdults = Collections.unmodifiableList(new ArrayList<Person>(presentAdults));
            this.stranger = stranger;
            this.family = family;
            this.kids = kids;
            this.hasValidOverride = hasValidOverride;
        }
    }

    /** Bé = cờ kid HOẶC tên trùng vai bé lớn / bé nhỏ (dữ liệu cũ có thể thiếu cờ k). */
    public static boolean isKid(boolean kidFlag, String name) {
        if (kidFlag) return true;
        if (name == null) return false;
        String n = name.trim();
        return PartyGuess.KID_BIG.equalsIgnoreCase(n) || PartyGuess.KID_SMALL.equalsIgnoreCase(n);
    }

    public static boolean isKid(Person p) {
        return p != null && isKid(p.kid, p.name);
    }

    /** Tên chào hiện tại đã là tên gọi hai bé ("hai bé" / "các bé")? */
    public static boolean isKidsGreetName(String s) {
        if (s == null) return false;
        String lo = s.trim().toLowerCase(Locale.ROOT);
        return lo.contains(KIDS_GREET_A.toLowerCase(Locale.ROOT))
                || lo.contains(KIDS_GREET_B.toLowerCase(Locale.ROOT));
    }

    /** Chọn ổn định theo ngày giữa "hai bé" và "các bé" (không nhấp nháy mỗi lần vẽ). */
    public static String kidsGreetForDay(long dayIndex) {
        return (dayIndex & 1L) == 0L ? KIDS_GREET_A : KIDS_GREET_B;
    }

    /** Giữ kiểu "cả nhà <họ>" nếu tên gia đình bắt đầu bằng "nhà ". */
    public static String familyGreet(String familyName) {
        String fam = familyName == null ? "" : familyName.trim();
        String out;
        if (fam.toLowerCase(Locale.ROOT).startsWith("nhà ")) {
            String rest = fam.substring(4).trim();
            out = rest.length() > 0 ? "cả nhà " + rest : "cả nhà";
        } else {
            out = "cả nhà";
        }
        return PartyGuess.soften(out);
    }

    public static Result resolve(List<Person> people, String crewManual, String crewNow,
                                 String override, boolean stranger, String familyName, long dayIndex) {
        return resolve(people, crewManual, crewNow, override, stranger, familyName, dayIndex, null);
    }

    public static Result resolve(List<Person> people, String crewManual, String crewNow,
                                 String override, boolean stranger, String familyName,
                                 long dayIndex, String wifeTripCall) {
        List<Person> adults = new ArrayList<Person>();
        List<Person> presentAdults = new ArrayList<Person>();
        if (people != null) {
            for (Person p : people) {
                if (p == null || isKid(p)) continue;
                adults.add(p);
                if (p.present) presentAdults.add(p);
            }
        }

        String cm = trimOrNull(crewManual);
        String cn = trimOrNull(crewNow);
        String ov = trimOrNull(override);
        boolean ovAll = "all".equals(ov);
        Person ovAdult = null;
        if (ov != null && !"auto".equals(ov) && !ovAll && !isKid(false, ov)) {
            for (Person a : adults) {
                if (a.name.equals(ov)) {
                    ovAdult = a;
                    break;
                }
            }
        }
        boolean hasValidOverride = ovAll || ovAdult != null;

        // Luật 4: 1 người lái (ưu tiên override người lớn → 1 máy người lớn có mặt → người lớn đầu danh sách → "bác tài")
        // Nhận diện hoàn toàn theo máy Bluetooth / cờ kid / danh sách người, KHÔNG so chuỗi cách gọi.
        Person driverPerson = null;
        if (ovAdult != null) {
            driverPerson = ovAdult;
        } else if (presentAdults.size() == 1) {
            driverPerson = presentAdults.get(0);
        } else if (!adults.isEmpty()) {
            driverPerson = adults.get(0);
        }
        String driverRiderName = driverPerson != null ? driverPerson.name : null;
        String driverGreet = driverPerson != null ? displayGreet(driverPerson, wifeTripCall) : DEFAULT_DRIVER;
        String driverCall = PartyGuess.soften(Phrases.who(stripEmoji(driverGreet)));

        // 1. Người lạ
        if (stranger) {
            return new Result(PartyGuess.soften(STRANGER_GREET), Phrases.DEFAULT_WHO, driverRiderName,
                    presentAdults, true, false, false, hasValidOverride);
        }

        // 2. Gia đình: chọn tay "family" / override "all" / nhận ra máy ≥ 2 người lớn (khi không override 1 người)
        boolean isFamily = "family".equals(cm) || (cm == null && ovAll) || (ovAdult == null && presentAdults.size() >= 2);
        if (isFamily) {
            return new Result(familyGreet(familyName), Phrases.DEFAULT_WHO, driverRiderName,
                    presentAdults, false, true, false, hasValidOverride);
        }

        // 3. Có bé: chọn tay "kid", hoặc không chọn tay và crewNow == "kid"
        boolean isKids = "kid".equals(cm) || (cm == null && "kid".equals(cn));
        if (isKids) {
            return new Result(PartyGuess.soften(kidsGreetForDay(dayIndex)), driverCall, driverRiderName,
                    presentAdults, false, false, true, hasValidOverride);
        }

        // 4. 1 người lái
        return new Result(driverGreet, driverCall, driverRiderName,
                presentAdults, false, false, false, hasValidOverride);
    }

    private static String displayGreet(Person p, String wifeTripCall) {
        if (p == null) return DEFAULT_DRIVER;
        return effectiveGreet(p.greet, p.name, wifeTripCall);
    }

    private static String stripEmoji(String s) {
        if (s == null) return "";
        return s.replaceAll("[\\p{So}\\p{Cn}\\x{1F000}-\\x{1FAFF}\\x{2600}-\\x{27BF}\\x{FE0F}]", "").trim();
    }

    private static String trimOrNull(String s) {
        if (s == null) return null;
        String t = s.trim();
        return t.length() == 0 ? null : t;
    }
}

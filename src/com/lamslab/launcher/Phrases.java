package com.lamslab.launcher;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Mọi câu launcher đọc to gom về đây – thân mật như người ngồi cạnh nhắc, không kiểu cảnh báo máy móc.
 * Java thuần (không Android), Random truyền vào để test. Mỗi loại 2–4 biến thể, không lặp câu vừa nói cho cùng loại.
 * Mẫu: {W} = cách gọi viết hoa đầu câu ("Bác tài", "Vợ"), {w} = cách gọi giữa câu, {n} = số liệu, {x} = vế thêm.
 */
public final class Phrases {
    private Phrases() { }

    public static final String DEFAULT_WHO = "bác tài";

    private static final Map<String, Integer> LAST = new HashMap<String, Integer>();

    /** Chỉ cho test. */
    public static synchronized void resetMemory() { LAST.clear(); }

    /** Cách gọi người lái: 1 người biết tên (đã bỏ emoji) → dùng; còn lại "bác tài". */
    public static String who(String cleaned) {
        if (cleaned == null) return DEFAULT_WHO;
        String s = cleaned.trim().replaceAll("(?i)\\s*ơi$", "");   // tránh lặp "ơi ơi"
        String lo = s.toLowerCase();
        if (s.length() == 0 || lo.startsWith("cả nhà") || lo.startsWith("người lạ") || lo.startsWith("nhà ")) return DEFAULT_WHO;
        return s.replaceAll("[\\s,.!]+$", "");
    }

    public static String cap(String s) {
        return s == null || s.length() == 0 ? "" : s.substring(0, 1).toUpperCase() + s.substring(1);
    }

    /** Chọn 1 biến thể, tránh trùng biến thể vừa dùng cho cùng loại (kind). */
    public static synchronized String pick(Random r, String kind, String[] opts) {
        int n = opts.length;
        int i = r.nextInt(n);
        Integer last = LAST.get(kind);
        if (n > 1 && last != null && last == i) i = (i + 1 + r.nextInt(n - 1)) % n;
        LAST.put(kind, i);
        return opts[i];
    }

    static String fill(String tpl, String who, String n, String x) {
        String w = who == null || who.length() == 0 ? DEFAULT_WHO : who;
        return cap(tpl.replace("{W}", cap(w)).replace("{w}", w).replace("{n}", n == null ? "" : n).replace("{x}", x == null ? "" : x));
    }

    private static String say(Random r, String kind, String[] opts, String who, String n, String x) {
        return fill(pick(r, kind, opts), who, n, x);
    }

    // ---------- dây an toàn ----------
    public static String beltDriver(Random r, String who) {
        return say(r, "beltD", new String[]{
                "{W} ơi, mình chưa cài dây an toàn đó",
                "{W} ơi, cài dây an toàn giúp mình nha",
                "Dây an toàn chưa cài kìa {w}, cài vào cho yên tâm nha"}, who, null, null);
    }

    public static String beltPass(Random r, String who) {
        return say(r, "beltP", new String[]{
                "Người ngồi ghế phụ ơi, mình thắt dây an toàn vào nha",
                "Ghế phụ ơi, mình chưa thắt dây an toàn nè",
                "Ghế phụ thắt giúp dây an toàn nha, đi cho yên tâm"}, who, null, null);
    }

    public static String beltBoth(Random r, String who) {
        return say(r, "beltB", new String[]{
                "{W} ơi, người ngồi ghế phụ ơi, mình cùng thắt dây an toàn nha",
                "Cả {w} và ghế phụ chưa thắt dây an toàn nè, mình thắt vào rồi đi nha",
                "Hai bên chưa thắt dây an toàn kìa, mình thắt vào nha {w}"}, who, null, null);
    }

    /** Câu nhắc dây trong lời chào. "" = đã cài đủ. valid=false (không có dữ liệu thân xe) → nhắc chung. */
    public static String beltGreeting(Random r, String who, boolean valid, boolean belt, boolean passOcc, boolean passBelt) {
        if (!valid) return say(r, "beltG0", new String[]{
                "Mình nhớ cài dây an toàn trước khi đi nha",
                "Nhớ thắt dây an toàn rồi mình đi nha",
                "Trước khi đi, mình thắt dây an toàn nha"}, who, null, null);
        if (!belt && passOcc && !passBelt) return beltBoth(r, who);
        if (!belt) return say(r, "beltG1", new String[]{
                "{W} ơi, mình chưa cài dây an toàn, cài vào rồi đi nha",
                "Cài dây an toàn giúp mình nha {w}, rồi mình đi",
                "Dây an toàn chưa cài kìa {w}, cài vào rồi mình đi nha"}, who, null, null);
        if (passOcc && !passBelt) return say(r, "beltG2", new String[]{
                "Người ngồi ghế phụ ơi, mình thắt dây an toàn vào nha",
                "Ghế phụ chưa thắt dây an toàn nè, thắt vào rồi mình đi nha"}, who, null, null);
        return "";
    }

    // ---------- tốc độ ----------
    public static String overSpeed(Random r, String who, int lim) {
        return say(r, "over", new String[]{
                "{W} ơi, mình đang chạy hơi nhanh, giới hạn là {n} ki lô mét giờ đó",
                "Nhẹ chân một chút nha {w}, đoạn này giới hạn {n} ki lô mét giờ",
                "Nhanh quá rồi {w} ơi, ở đây giới hạn {n} ki lô mét giờ nè"}, who, String.valueOf(lim), null);
    }

    // ---------- nắp xăng / đỗ xe ----------
    public static String fuelCap(Random r, String who) {
        return say(r, "cap", new String[]{
                "Nắp xăng hình như chưa vặn chặt đó {w}, lúc dừng xe mình kiểm tra lại nha",
                "{W} ơi, nắp bình xăng có thể chưa chặt, dừng xe thì xem lại giúp mình nha",
                "Hình như nắp xăng chưa vặn kỹ đó {w}, khi nào dừng xe mình vặn lại nha"}, who, null, null);
    }

    /** labels đã là chữ thường ("cửa sổ trời", "capo"…); nối bằng ", " và " và ". */
    public static String park(Random r, String who, List<String> labels) {
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < labels.size(); i++) {
            if (i > 0) b.append(i == labels.size() - 1 ? " và " : ", ");
            b.append(labels.get(i));
        }
        return say(r, "park", new String[]{
                "{W} ơi, mình chưa đóng {x} kìa",
                "Khoan xuống xe đã {w}, {x} vẫn chưa đóng nè",
                "Nhớ đóng {x} lại nha {w}"}, who, null, b.toString());
    }

    // ---------- gặp lại ----------
    public static String regreet(Random r, String name) {
        String nm = name == null || name.trim().length() == 0 ? "bác tài" : name.trim();
        return say(r, "regreet", new String[]{
                "Lại gặp {w} rồi, mình đi tiếp nhé!",
                "{W} quay lại rồi nè, mình đi tiếp thôi!",
                "Gặp lại {w} rồi, mình lên đường tiếp nhé!"}, nm, null, null);
    }

    // ---------- cảnh báo thân xe (BodyAlerts / CarInsights trả câu chuẩn, đổi thành câu nói ở đây) ----------
    private static final Pattern IDLE = Pattern.compile("hao khoảng (\\d+) ml");

    /** Đổi một câu chuẩn của BodyAlerts/CarInsights thành câu nói tự nhiên; câu lạ trả nguyên. */
    public static String spoken(Random r, String who, String canon) {
        if (canon == null) return "";
        String c = canon.trim();
        if (c.contains(". ")) return spokenAll(r, who, java.util.Arrays.asList(c.split("\\. ")));   // 2.1.72 QA: nhiều câu gộp
        if (c.equals("Bạn chưa cài dây an toàn")) return beltDriver(r, who);
        if (c.equals("Ghế phụ chưa cài dây an toàn")) return beltPass(r, who);
        if (c.equals("Cửa sổ trời đang mở")) return say(r, "sun", new String[]{
                "Cửa sổ trời còn mở kìa {w}",
                "{W} ơi, cửa sổ trời đang mở đó, mình đóng lại nha"}, who, null, null);
        if (c.equals("Nắp capo chưa đóng chặt")) return say(r, "hood", new String[]{
                "{W} ơi, capo chưa đóng kìa",
                "Nắp capo hình như chưa đóng chặt đó {w}"}, who, null, null);
        if (c.equals("Đèn khẩn cấp đang bật")) return say(r, "haz", new String[]{
                "{W} ơi, đèn khẩn cấp đang bật đó, mình tắt chưa nè",
                "Đèn khẩn cấp vẫn đang nháy kìa {w}"}, who, null, null);
        if (c.equals("Xi nhan vẫn đang bật")) return say(r, "turn", new String[]{
                "Xi nhan vẫn đang nháy kìa {w}, mình tắt đi nha",
                "{W} ơi, quên tắt xi nhan rồi nè"}, who, null, null);
        if (c.endsWith(" đang mở") && c.length() > 8) {   // Cửa lái/phụ/sau, Cốp
            String s = c.substring(0, c.length() - 8).toLowerCase();
            return say(r, "door", new String[]{
                    "{W} ơi, " + s + " chưa đóng kìa",
                    "Cái " + s + " đang mở đó {w}, mình đóng lại nha",
                    s + " vẫn mở kìa {w}, đóng giúp mình nha"}, who, null, null);
        }
        if (c.endsWith(" còn mở") && c.length() > 7) {   // lúc tắt máy
            String s = c.substring(0, c.length() - 7).toLowerCase();
            return say(r, "left", new String[]{
                    "{W} ơi, " + s + " vẫn còn mở kìa",
                    "Khoan đi đã {w}, " + s + " chưa đóng nè",
                    "Nhớ đóng " + s + " lại nha {w}"}, who, null, null);
        }
        if (c.equals("Nhớ kiểm tra ghế sau nhé")) return say(r, "rear", new String[]{
                "Mình xem lại ghế sau có để quên đồ không nha {w}",
                "{W} ơi, nhớ nhìn lại ghế sau trước khi đi nha"}, who, null, null);
        if (c.equals("Ắc quy yếu, nên kiểm tra")) return say(r, "batt", new String[]{
                "Ắc quy hình như hơi yếu rồi đó {w}, mình kiểm tra sớm nha",
                "{W} ơi, ắc quy yếu rồi, mình nên kiểm tra sớm nha"}, who, null, null);
        if (c.equals("Máy còn nguội, đi nhẹ chân nhé")) return say(r, "cold", new String[]{
                "Máy còn nguội, mình đi nhẹ chân một chút nha {w}",
                "Máy chưa nóng đâu {w}, mình đi nhẹ ga chút nha"}, who, null, null);
        if (c.startsWith("Xe đã nổ máy đứng yên 5 phút")) {
            Matcher m = IDLE.matcher(c);
            String extra = m.find() ? ", hao khoảng " + m.group(1) + " ml xăng" : "";
            return say(r, "idle", new String[]{
                    "Xe nổ máy đứng yên 5 phút rồi đó {w}" + extra,
                    "{W} ơi, mình đứng yên nổ máy 5 phút rồi nè" + extra}, who, null, null);
        }
        if (c.startsWith("Đã tới hạn ")) {
            String rest = c.substring("Đã tới hạn ".length());
            return say(r, "maint", new String[]{
                    "Xe tới hạn " + rest + " rồi đó {w}, mình sắp xếp đi bảo dưỡng nha",
                    "{W} ơi, tới hạn " + rest + " rồi nè, mình nhớ đi bảo dưỡng nha"}, who, null, null);
        }
        return c;
    }

    /** Ghép nhiều câu chuẩn → một chuỗi nói (mỗi câu đổi riêng, nối ". "). */
    public static String spokenAll(Random r, String who, List<String> canons) {
        StringBuilder sb = new StringBuilder();
        for (String s : canons) {
            if (sb.length() > 0) sb.append(". ");
            sb.append(spoken(r, who, s));
        }
        return sb.toString();
    }

    // ---------- nhịp chào ----------
    public static final long REGREET_MIN_MS = 60L * 60000L;

    /** Cùng người vừa được chào < 60 phút trước (đồng hồ lệch → coi như chưa chào). */
    public static boolean greetedRecently(long last, long now) {
        return last > 0 && now >= last && now - last < REGREET_MIN_MS;
    }

    /** stored = "dayKey|n". Trả số lần chào tiếp theo trong ngày (1 nếu sang ngày mới / chưa có). */
    public static int nextGreetCount(String stored, String dayKey) {
        if (stored == null) return 1;
        int i = stored.indexOf('|');
        if (i < 0 || !stored.substring(0, i).equals(dayKey)) return 1;
        try { return Integer.parseInt(stored.substring(i + 1)) + 1; } catch (Exception e) { return 1; }
    }

    // ---------- 2.1.80: chào khi tới nơi (công ty / nhà) & khoảng cách Haversine ----------

    /** 2.1.80: lời chào khi tới công ty. dow = Calendar.DAY_OF_WEEK (2=Thứ 2, 6=Thứ 6); rain = trời mưa (wCode ≥ 51). */
    public static String arriveWork(Random r, String who, int dow, boolean rain) {
        String base;
        if (dow == 2) {   // Calendar.MONDAY
            base = say(r, "arrWorkMon", new String[]{
                    "Tới công ty rồi {W}. Chúc tuần mới thật suôn sẻ và nhiều năng lượng, nhớ cầm điện thoại với ví nha!",
                    "Đến công ty rồi {W} ơi, tuần mới hanh thông nha! Tắt máy nhớ mang đủ đồ xuống xe đó."}, who, null, null);
        } else if (dow == 6) {   // Calendar.FRIDAY
            base = say(r, "arrWorkFri", new String[]{
                    "Tới công ty rồi {W}. Sắp cuối tuần rồi, làm gọn hôm nay thôi! Nhớ cầm điện thoại với ví nha.",
                    "Đến công ty rồi {W} ơi, thứ sáu sắp cuối tuần rồi! Chúc {w} một ngày làm việc nhẹ nhàng và suôn sẻ."}, who, null, null);
        } else {
            base = say(r, "arrWork", new String[]{
                    "Tới công ty rồi {W}. Tắt máy, nhớ cầm điện thoại với ví nha. Chúc một ngày làm việc thật suôn sẻ!",
                    "Đến công ty rồi đó {W}, nhớ mang đủ điện thoại với đồ đạc nha. Chúc {w} một ngày làm việc hiệu quả!",
                    "Tới nơi làm việc rồi {W} ơi, tắt máy nghỉ chút rồi vào làm nha. Chúc một ngày nhiều năng lượng!"}, who, null, null);
        }
        if (rain) {
            base = base + " " + pick(r, "arrRain", new String[]{
                    "Trời đang mưa, nhớ cầm ô nha!",
                    "Ngoài trời có mưa đó, nhớ mang theo ô kẻo ướt nha!"});
        }
        return base;
    }

    /** 2.1.80: lời chào khi về tới nhà. hour = 0..23; family = cả nhà cùng về. */
    public static String arriveHome(Random r, String who, int hour, boolean family) {
        boolean late = hour >= 22 || hour < 4;
        if (family) {
            if (late) {
                return say(r, "arrHomeFamLate", new String[]{
                        "Cả nhà về tới nhà rồi nè {W}. Khuya rồi, cả nhà vào nhẹ nhàng nghỉ ngơi sớm nha!",
                        "Về tới nhà rồi {W} ơi, muộn rồi cả nhà mình mang đồ vào nhà nhẹ nhàng nghỉ sớm nha!"}, who, null, null);
            }
            return say(r, "arrHomeFam", new String[]{
                    "Cả nhà về tới nhà rồi {W} ơi! Nhớ kiểm tra đồ đạc ghế sau trước khi xuống xe nha.",
                    "Về tới nhà an toàn rồi {W}, cả nhà mình xuống xe nghỉ ngơi thôi nào!",
                    "Tới nhà rồi {W} ơi, cả nhà nhớ mang đủ đồ rồi vào nhà nghỉ ngơi nhé!"}, who, null, null);
        }
        if (late) {
            return say(r, "arrHomeLate", new String[]{
                    "Về tới nhà rồi {W}. Khuya rồi, vào nhẹ nhàng kẻo bé ngủ nha, gác lại ưu tư nghỉ ngơi thôi!",
                    "Về nhà an toàn rồi {W} ơi, đã muộn rồi mình vào nhẹ nhàng kẻo bé tỉnh giấc nha!"}, who, null, null);
        }
        return say(r, "arrHome", new String[]{
                "Về tới nhà rồi {W}. Gác lại mọi ưu tư ngoài kia, vào nghỉ ngơi với cả nhà thôi.",
                "Về tới nhà an toàn rồi {W} ơi. Gác lại công việc ngoài kia, vào nghỉ ngơi với gia đình thôi!",
                "Tới nhà rồi đó {W}. Tắt máy, gác hết mọi ưu tư ngoài kia để về với gia đình nha!"}, who, null, null);
    }

    /** 2.1.84: lời chào chung khi tắt máy (không ở gần nhà/công ty). hour = 0..23; >= 6 biến thể sáng/trưa/chiều/tối/khuya. */
    public static String arriveGeneric(Random r, String who, int hour) {
        if (hour >= 22 || hour < 4) {
            return say(r, "arrGenLate", new String[]{
                    "Tới nơi rồi {w}, khuya rồi tắt máy nghỉ ngơi sớm nha!",
                    "Về tới rồi {w} ơi, đã muộn rồi mình nghỉ ngơi sớm thôi nhé!"}, who, null, null);
        }
        if (hour < 11) {
            return say(r, "arrGenMorn", new String[]{
                    "Tới nơi rồi {w}, tắt máy nhớ cầm điện thoại với ví nha. Chúc buổi sáng suôn sẻ!",
                    "Đến nơi an toàn rồi {w} ơi, kiểm tra đồ rồi xuống xe nhé. Chúc sáng nay nhiều năng lượng!"}, who, null, null);
        }
        if (hour < 14) {
            return say(r, "arrGenNoon", new String[]{
                    "Tới nơi rồi {w}, tắt máy nghỉ trưa chút nhé!",
                    "Đến nơi rồi {w} ơi, trưa rồi nhớ mang đủ đồ xuống xe nghỉ ngơi nha!"}, who, null, null);
        }
        if (hour < 18) {
            return say(r, "arrGenAft", new String[]{
                    "Tới nơi rồi {w}, tắt máy nghỉ ngơi chút nhé!",
                    "Đến nơi an toàn rồi {w} ơi, nhớ cầm điện thoại với ví trước khi xuống xe nha!"}, who, null, null);
        }
        return say(r, "arrGenEve", new String[]{
                "Về tới rồi, nghỉ ngơi thôi {w}!",
                "Tới nơi rồi {w} ơi, tối rồi tắt máy nghỉ ngơi thoải mái nha!"}, who, null, null);
    }

    /** 2.1.80: khoảng cách (mét) giữa 2 toạ độ GPS theo Haversine (Java thuần để test). */
    public static double haversineMeters(double lat1, double lon1, double lat2, double lon2) {
        if (Double.isNaN(lat1) || Double.isNaN(lon1) || Double.isNaN(lat2) || Double.isNaN(lon2)) return Double.NaN;
        double r = 6371000.0;
        double dLat = Math.toRadians(lat2 - lat1);
        double dLon = Math.toRadians(lon2 - lon1);
        double a = Math.sin(dLat / 2) * Math.sin(dLat / 2)
                + Math.cos(Math.toRadians(lat1)) * Math.cos(Math.toRadians(lat2))
                * Math.sin(dLon / 2) * Math.sin(dLon / 2);
        return 2 * r * Math.atan2(Math.sqrt(a), Math.sqrt(Math.max(0.0, 1.0 - a)));
    }

}

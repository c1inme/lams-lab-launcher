import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.util.List;
import java.util.Map;

import com.lamslab.launcher.FamilyDays;
import com.lamslab.launcher.HolidayTheme;
import com.lamslab.launcher.MiniJson;

/**
 * Unit test cho FamilyDays & assets/family_days.json (Java 7 thuần):
 * - Tệp mẫu mặc định có days rỗng [] (không kích hoạt ngày riêng) + _example hợp lệ
 * - JSON hỏng / thiếu / rỗng trả EMPTY, không ném lỗi; không viết cứng ngày/tên trong Java
 * - Tính số năm/tuổi {n}, chọn câu chúc ổn định, ưu tiên ngày gia đình thắng ngày lễ trùng ngày
 */
public class FamilyDaysTest {
    private static int pass = 0;
    private static int fail = 0;

    private static void ok(boolean cond, String msg) {
        if (cond) pass++;
        else { fail++; System.out.println("FAIL: " + msg); }
    }

    private static String readAssetJson() throws IOException {
        File f = new File("assets/family_days.json");
        if (!f.isFile()) throw new IOException("Không tìm thấy assets/family_days.json");
        FileInputStream in = new FileInputStream(f);
        try {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[4096];
            int n;
            while ((n = in.read(buf)) >= 0) {
                if (n > 0) out.write(buf, 0, n);
            }
            return new String(out.toByteArray(), "UTF-8");
        } finally {
            in.close();
        }
    }

    private static boolean hasEmoji(String s) {
        if (s == null) return false;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (Character.isHighSurrogate(c) || Character.isLowSurrogate(c)) return true;
            if ((c >= 0x2600 && c <= 0x27BF) || c == 0xFE0F) return true;
        }
        return false;
    }

    @SuppressWarnings("unchecked")
    public static void main(String[] args) throws Exception {
        // ===== 1. Thiếu tệp / JSON hỏng -> danh sách rỗng, không ném lỗi =====
        String[] badInputs = {
            null, "", "   ", "{broken", "[1, 2, 3]", "null", "{}", "{\"days\":\"oops\"}",
            "[{\"id\":\"x\",\"day\":32,\"month\":1,\"kind\":\"birthday\"}]",
            "[{\"id\":\"x\",\"day\":10,\"month\":5,\"kind\":\"other\"}]"
        };
        for (int i = 0; i < badInputs.length; i++) {
            FamilyDays fd = FamilyDays.parse(badInputs[i]);
            ok(fd != null && fd.isEmpty() && fd.size() == 0, "JSON hỏng/rỗng #" + i + " -> EMPTY không ném lỗi");
        }
        ok(FamilyDays.EMPTY.forDate(15, 6, 2027) == null, "EMPTY không chứa cứng ngày nào");

        // ===== 2. Đọc assets/family_days.json: mặc định days rỗng + có _example giả =====
        String json = readAssetJson();
        FamilyDays defaultFam = FamilyDays.parse(json);
        ok(defaultFam.isEmpty() && defaultFam.size() == 0, "assets/family_days.json mặc định days rỗng");

        Object parsedRoot = MiniJson.parse(json);
        ok(parsedRoot instanceof Map, "assets/family_days.json là JSON object");
        Object exObj = ((Map<String, Object>) parsedRoot).get("_example");
        ok(exObj instanceof List && !((List<?>) exObj).isEmpty(), "assets/family_days.json có mảng _example minh hoạ");

        // ===== 3. Phân tích mẫu giả đầy đủ các vai (couple, driver, wife, kid) =====
        String sampleJson = "{\"days\":["
                + "{\"id\":\"ex_wedding\",\"day\":15,\"month\":6,\"year\":2020,\"kind\":\"wedding\",\"who\":\"couple\",\"image\":\"av_default_1\","
                + "\"wishes\":[\"Chúc mừng {n} năm kỷ niệm ngày cưới!\",\"Hành trình {n} năm chung một chuyến xe\"]},"
                + "{\"id\":\"ex_kid\",\"day\":20,\"month\":10,\"year\":2018,\"kind\":\"birthday\",\"who\":\"kid\",\"image\":\"av_default_2\","
                + "\"wishes\":[\"Chúc mừng sinh nhật bé tròn {n} tuổi!\",\"Bé tròn {n} tuổi rồi, luôn vui khoẻ nhé!\"]},"
                + "{\"id\":\"ex_wife\",\"day\":12,\"month\":3,\"year\":1992,\"kind\":\"birthday\",\"who\":\"wife\",\"image\":\"av_default_3\","
                + "\"wishes\":[\"Chúc mừng sinh nhật vợ yêu thật rạng rỡ\"]},"
                + "{\"id\":\"ex_driver\",\"day\":5,\"month\":9,\"year\":1990,\"kind\":\"birthday\",\"who\":\"driver\",\"image\":\"av_default_1\","
                + "\"wishes\":[\"Chúc mừng sinh nhật bác tài thật vui vẻ\"]}"
                + "]}";
        FamilyDays fam = FamilyDays.parse(sampleJson);
        ok(!fam.isEmpty() && fam.size() == 4, "sample có đủ 4 ngày (got=" + fam.size() + ")");

        FamilyDays.Entry wed = fam.forDate(15, 6, 2027);
        ok(wed != null && FamilyDays.KIND_WEDDING.equals(wed.kind) && wed.themeId() == HolidayTheme.WEDDING, "15/6 -> WEDDING");
        ok(wed != null && "av_default_1".equals(wed.imageName()), "15/6 image=av_default_1");
        ok(wed != null && wed.yearsOf(2027) == 7 && wed.yearsOf() == 7 && fam.yearsOf(15, 6, 2027) == 7, "15/6/2027 -> 7 năm");
        ok(wed != null && "Chúc mừng 7 năm kỷ niệm ngày cưới!".equals(wed.pickWish(0)), "15/6 thay {n} -> 7");

        FamilyDays.Entry kid = fam.forDate(20, 10, 2027);
        ok(kid != null && FamilyDays.WHO_KID.equals(kid.who) && kid.themeId() == HolidayTheme.BIRTHDAY, "20/10 -> BIRTHDAY kid");
        ok(kid != null && kid.yearsOf(2027) == 9, "20/10/2027 -> 9 tuổi");
        ok(kid != null && "Chúc mừng sinh nhật bé tròn 9 tuổi!".equals(kid.pickWish(0)), "20/10 thay {n} -> 9");

        FamilyDays.Entry drv = fam.forDate(5, 9, 2027);
        ok(drv != null && FamilyDays.WHO_DRIVER.equals(drv.who), "5/9 -> driver");

        ok(fam.forDate(14, 5, 2027) == null, "ngày bình thường không khớp");
        ok(fam.forDate(20, 10, 2015) == null, "năm trước năm sinh -> null");

        List<FamilyDays.Entry> all = fam.all();
        for (int i = 0; i < all.size(); i++) {
            FamilyDays.Entry e = all.get(i);
            String[] formatted = e.wishes(2027);
            for (int j = 0; j < formatted.length; j++) {
                String w = formatted[j];
                ok(w != null && w.length() > 0 && w.length() <= 45, e.id + "[" + j + "] <= 45 ký tự: " + w);
                ok(w != null && !w.contains("{n}"), e.id + "[" + j + "] không còn {n}: " + w);
                ok(!hasEmoji(w), e.id + "[" + j + "] không chứa emoji: " + w);
            }
            ok(e.pickWish(-7, 2027) != null && e.pickWish(12, 2027) != null, e.id + " pickWish chịu seed âm/lớn");
            ok(fam.pickWish(e.day, e.month, 2027, 0) != null, e.id + " FamilyDays.pickWish hoạt động");
        }

        // ===== 4. Ngày gia đình ƯU TIÊN hơn mọi ngày lễ trùng ngày =====
        FamilyDays conflict = FamilyDays.parse(
                "["
                + "{\"id\":\"c1\",\"day\":1,\"month\":1,\"year\":2015,\"kind\":\"birthday\",\"who\":\"kid\",\"image\":\"av_default_1\",\"wishes\":[\"Bé tròn {n} tuổi rồi!\"]},"
                + "{\"id\":\"c2\",\"day\":16,\"month\":4,\"year\":2015,\"kind\":\"wedding\",\"who\":\"couple\",\"image\":\"av_default_2\",\"wishes\":[\"{n} năm chung một chuyến xe\"]},"
                + "{\"id\":\"c3\",\"day\":16,\"month\":8,\"year\":2020,\"kind\":\"birthday\",\"who\":\"kid\",\"image\":\"av_default_1\",\"wishes\":[\"Bé tròn {n} tuổi rồi!\"]},"
                + "{\"id\":\"c4\",\"day\":25,\"month\":12,\"year\":2015,\"kind\":\"wedding\",\"who\":\"couple\",\"image\":\"av_default_2\",\"wishes\":[\"{n} năm chung một chuyến xe\"]}"
                + "]"
        );
        ok(HolidayTheme.forDate(1, 1, 2027) == HolidayTheme.TET_DUONG, "1/1/2027 không có fam -> TET_DUONG");
        ok(HolidayTheme.forDate(1, 1, 2027, conflict) == HolidayTheme.BIRTHDAY, "1/1/2027 gia đình thắng Tết Dương");
        ok(HolidayTheme.forDate(16, 4, 2027) == HolidayTheme.GIO_TO, "16/4/2027 không có fam -> GIO_TO");
        ok(HolidayTheme.forDate(16, 4, 2027, conflict) == HolidayTheme.WEDDING, "16/4/2027 gia đình thắng Giỗ Tổ");
        ok(HolidayTheme.forDate(16, 8, 2027) == HolidayTheme.VU_LAN, "16/8/2027 không có fam -> VU_LAN");
        ok(HolidayTheme.forDate(16, 8, 2027, conflict) == HolidayTheme.BIRTHDAY, "16/8/2027 gia đình thắng Vu Lan");
        ok(HolidayTheme.forDate(25, 12, 2027) == HolidayTheme.NOEL, "25/12/2027 không có fam -> NOEL");
        ok(HolidayTheme.forDate(25, 12, 2027, conflict) == HolidayTheme.WEDDING, "25/12/2027 gia đình thắng Noel");

        System.out.println("FamilyDaysTest: " + pass + " pass, " + fail + " fail");
        if (fail > 0) System.exit(1);
    }
}

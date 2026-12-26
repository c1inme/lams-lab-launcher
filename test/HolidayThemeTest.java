import com.lamslab.launcher.FamilyDays;
import com.lamslab.launcher.HolidayTheme;

/**
 * Unit test cho HolidayTheme:
 * - Đủ mọi dịp lễ cũ + mới trong giai đoạn 2026–2030 (dương lịch & âm lịch, tháng nhuận)
 * - Tương phản WCAG >= 4.5:1 (ngày/đêm), không màu nhấn đỏ, màu 8/3 != 20/10
 * - Danh sách xem thử (previewOptions / previewKeys / previewLabels)
 * - Ưu tiên ngày gia đình thắng khi trùng ngày lễ
 * - Câu chúc >= 6 câu/dịp, <= 45 ký tự, không emoji, không chứa tên riêng cá nhân
 */
public class HolidayThemeTest {
    static int pass = 0, fail = 0;

    static void ok(boolean cond, String msg) {
        if (cond) pass++;
        else { fail++; System.out.println("FAIL: " + msg); }
    }

    static void eq(int got, int exp, String msg) {
        ok(got == exp, msg + " expected=" + HolidayTheme.key(exp) + " got=" + HolidayTheme.key(got));
    }

    /** Tính góc sắc độ Hue (0..360) để kiểm chứng không có màu nhấn đỏ. */
    static float hueOf(int argb) {
        float r = ((argb >> 16) & 0xFF) / 255f;
        float g = ((argb >> 8) & 0xFF) / 255f;
        float b = (argb & 0xFF) / 255f;
        float max = Math.max(r, Math.max(g, b));
        float min = Math.min(r, Math.min(g, b));
        float d = max - min;
        if (d == 0f) return 0f;
        float h;
        if (max == r) h = ((g - b) / d) % 6f;
        else if (max == g) h = ((b - r) / d) + 2f;
        else h = ((r - g) / d) + 4f;
        h *= 60f;
        if (h < 0f) h += 360f;
        return h;
    }

    static boolean hasEmoji(String s) {
        if (s == null) return false;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (Character.isHighSurrogate(c) || Character.isLowSurrogate(c)) return true;
            if ((c >= 0x2600 && c <= 0x27BF) || c == 0xFE0F) return true;
        }
        return false;
    }

    public static void main(String[] args) {
        // ===== 1. Giáng sinh (20–25/12) & Tết Dương lịch (31/12–1/1) =====
        eq(HolidayTheme.forDate(19, 12, 2026), HolidayTheme.NONE, "19/12 chưa Noel");
        eq(HolidayTheme.forDate(20, 12, 2026), HolidayTheme.NOEL, "20/12 bắt đầu Noel");
        eq(HolidayTheme.forDate(24, 12, 2026), HolidayTheme.NOEL, "24/12 đêm Noel");
        eq(HolidayTheme.forDate(25, 12, 2026), HolidayTheme.NOEL, "25/12 cuối Noel");
        eq(HolidayTheme.forDate(26, 12, 2026), HolidayTheme.NONE, "26/12 hết Noel");

        for (int y = 2026; y <= 2030; y++) {
            eq(HolidayTheme.forDate(30, 12, y), HolidayTheme.NONE, "30/12/" + y + " chưa Tết Dương");
            eq(HolidayTheme.forDate(31, 12, y), HolidayTheme.TET_DUONG, "31/12/" + y + " Tết Dương");
            eq(HolidayTheme.forDate(1, 1, y), HolidayTheme.TET_DUONG, "1/1/" + y + " Tết Dương");
            eq(HolidayTheme.forDate(2, 1, y), HolidayTheme.NONE, "2/1/" + y + " hết Tết Dương");
        }

        // ===== 2. Quốc khánh (31/8–2/9) cho 2026–2030 =====
        for (int y = 2026; y <= 2030; y++) {
            eq(HolidayTheme.forDate(30, 8, y), HolidayTheme.NONE, "30/8/" + y + " chưa Quốc khánh");
            eq(HolidayTheme.forDate(31, 8, y), HolidayTheme.QUOCKHANH, "31/8/" + y + " bắt đầu Quốc khánh");
            eq(HolidayTheme.forDate(1, 9, y), HolidayTheme.QUOCKHANH, "1/9/" + y + " Quốc khánh");
            eq(HolidayTheme.forDate(2, 9, y), HolidayTheme.QUOCKHANH, "2/9/" + y + " cuối Quốc khánh");
        }
        eq(HolidayTheme.forDate(3, 9, 2026), HolidayTheme.NONE, "3/9/2026 hết Quốc khánh");
        eq(HolidayTheme.forDate(3, 9, 2027), HolidayTheme.NONE, "3/9/2027 hết Quốc khánh");

        // ===== 3. Các ngày lễ dương lịch VN mới 2026–2030 =====
        for (int y = 2026; y <= 2030; y++) {
            eq(HolidayTheme.forDate(7, 3, y), HolidayTheme.NONE, "7/3/" + y + " ngày thường");
            eq(HolidayTheme.forDate(8, 3, y), HolidayTheme.PHU_NU_83, "8/3/" + y + " Quốc tế Phụ nữ");
            eq(HolidayTheme.forDate(9, 3, y), HolidayTheme.NONE, "9/3/" + y + " ngày thường");

            eq(HolidayTheme.forDate(29, 4, y), HolidayTheme.NONE, "29/4/" + y + " chưa 30/4");
            eq(HolidayTheme.forDate(30, 4, y), HolidayTheme.LE_30_4, "30/4/" + y + " lễ 30/4");
            eq(HolidayTheme.forDate(1, 5, y), HolidayTheme.LE_30_4, "1/5/" + y + " lễ 1/5");
            eq(HolidayTheme.forDate(2, 5, y), HolidayTheme.NONE, "2/5/" + y + " hết lễ 30/4-1/5");

            eq(HolidayTheme.forDate(31, 5, y), HolidayTheme.NONE, "31/5/" + y + " chưa 1/6");
            eq(HolidayTheme.forDate(1, 6, y), HolidayTheme.THIEU_NHI, "1/6/" + y + " Quốc tế Thiếu nhi");
            eq(HolidayTheme.forDate(2, 6, y), HolidayTheme.NONE, "2/6/" + y + " hết 1/6");

            eq(HolidayTheme.forDate(19, 10, y), HolidayTheme.NONE, "19/10/" + y + " chưa 20/10");
            eq(HolidayTheme.forDate(20, 10, y), HolidayTheme.PHU_NU_20_10, "20/10/" + y + " Phụ nữ VN");
            eq(HolidayTheme.forDate(21, 10, y), HolidayTheme.NONE, "21/10/" + y + " hết 20/10");

            eq(HolidayTheme.forDate(19, 11, y), HolidayTheme.NONE, "19/11/" + y + " chưa 20/11");
            eq(HolidayTheme.forDate(20, 11, y), HolidayTheme.NHA_GIAO, "20/11/" + y + " Nhà giáo VN");
            eq(HolidayTheme.forDate(21, 11, y), HolidayTheme.NONE, "21/11/" + y + " hết 20/11");
        }

        // ===== 4. Tết Nguyên Đán 2026–2030 & 2024 (tháng Chạp đủ 30 ngày) =====
        // Tết 2026: 23 Chạp Ất Tỵ = 10/2/2026, Mùng 1 = 17/2/2026, Mùng 5 = 21/2/2026
        eq(HolidayTheme.forDate(9, 2, 2026), HolidayTheme.NONE, "22 Chạp 2025 (9/2/2026) chưa Tết");
        eq(HolidayTheme.forDate(10, 2, 2026), HolidayTheme.TET, "23 Chạp 2025 (10/2/2026) bắt đầu Tết");
        eq(HolidayTheme.forDate(17, 2, 2026), HolidayTheme.TET, "Mùng 1 Tết 2026 (17/2/2026)");
        eq(HolidayTheme.forDate(21, 2, 2026), HolidayTheme.TET, "Mùng 5 Tết 2026 (21/2/2026)");
        eq(HolidayTheme.forDate(22, 2, 2026), HolidayTheme.NONE, "Mùng 6 Tết 2026 (22/2/2026) hết Tết");

        // Tết 2027 (mùng 1 = 6/2/2027)
        eq(HolidayTheme.forDate(29, 1, 2027), HolidayTheme.NONE, "22 Chạp 2026 (29/1/2027) chưa Tết");
        eq(HolidayTheme.forDate(30, 1, 2027), HolidayTheme.TET, "23 Chạp 2026 (30/1/2027) bắt đầu Tết");
        eq(HolidayTheme.forDate(5, 2, 2027), HolidayTheme.TET, "29 Tết 2027 (5/2/2027)");
        eq(HolidayTheme.forDate(6, 2, 2027), HolidayTheme.TET, "Mùng 1 Tết 2027 (6/2/2027)");
        eq(HolidayTheme.forDate(10, 2, 2027), HolidayTheme.TET, "Mùng 5 Tết 2027 (10/2/2027)");
        eq(HolidayTheme.forDate(11, 2, 2027), HolidayTheme.NONE, "Mùng 6 Tết 2027 (11/2/2027) hết Tết");

        // Tết 2028 (mùng 1 = 26/1/2028)
        eq(HolidayTheme.forDate(18, 1, 2028), HolidayTheme.NONE, "22 Chạp 2027 (18/1/2028) chưa Tết");
        eq(HolidayTheme.forDate(19, 1, 2028), HolidayTheme.TET, "23 Chạp 2027 (19/1/2028) bắt đầu Tết");
        eq(HolidayTheme.forDate(25, 1, 2028), HolidayTheme.TET, "29 Tết 2028 (25/1/2028)");
        eq(HolidayTheme.forDate(26, 1, 2028), HolidayTheme.TET, "Mùng 1 Tết 2028 (26/1/2028)");
        eq(HolidayTheme.forDate(30, 1, 2028), HolidayTheme.TET, "Mùng 5 Tết 2028 (30/1/2028)");
        eq(HolidayTheme.forDate(31, 1, 2028), HolidayTheme.NONE, "Mùng 6 Tết 2028 (31/1/2028) hết Tết");

        // Tết 2029 (mùng 1 = 13/2/2029)
        eq(HolidayTheme.forDate(5, 2, 2029), HolidayTheme.NONE, "22 Chạp 2028 (5/2/2029) chưa Tết");
        eq(HolidayTheme.forDate(6, 2, 2029), HolidayTheme.TET, "23 Chạp 2028 (6/2/2029) bắt đầu Tết");
        eq(HolidayTheme.forDate(12, 2, 2029), HolidayTheme.TET, "29 Tết 2029 (12/2/2029)");
        eq(HolidayTheme.forDate(13, 2, 2029), HolidayTheme.TET, "Mùng 1 Tết 2029 (13/2/2029)");
        eq(HolidayTheme.forDate(17, 2, 2029), HolidayTheme.TET, "Mùng 5 Tết 2029 (17/2/2029)");
        eq(HolidayTheme.forDate(18, 2, 2029), HolidayTheme.NONE, "Mùng 6 Tết 2029 (18/2/2029) hết Tết");

        // Tết 2030 (mùng 1 = 2/2/2030)
        eq(HolidayTheme.forDate(25, 1, 2030), HolidayTheme.NONE, "22 Chạp 2029 (25/1/2030) chưa Tết");
        eq(HolidayTheme.forDate(26, 1, 2030), HolidayTheme.TET, "23 Chạp 2029 (26/1/2030) bắt đầu Tết");
        eq(HolidayTheme.forDate(1, 2, 2030), HolidayTheme.TET, "29 Tết 2030 (1/2/2030)");
        eq(HolidayTheme.forDate(2, 2, 2030), HolidayTheme.TET, "Mùng 1 Tết 2030 (2/2/2030)");
        eq(HolidayTheme.forDate(6, 2, 2030), HolidayTheme.TET, "Mùng 5 Tết 2030 (6/2/2030)");
        eq(HolidayTheme.forDate(7, 2, 2030), HolidayTheme.NONE, "Mùng 6 Tết 2030 (7/2/2030) hết Tết");

        // Tết 2024 (tháng Chạp đủ 30 ngày)
        eq(HolidayTheme.forDate(1, 2, 2024), HolidayTheme.NONE, "22 Chạp 2023 (1/2/2024) chưa Tết");
        eq(HolidayTheme.forDate(2, 2, 2024), HolidayTheme.TET, "23 Chạp 2023 (2/2/2024) bắt đầu Tết");
        eq(HolidayTheme.forDate(9, 2, 2024), HolidayTheme.TET, "30 Tết 2024 (9/2/2024)");
        eq(HolidayTheme.forDate(10, 2, 2024), HolidayTheme.TET, "Mùng 1 Tết 2024 (10/2/2024)");
        eq(HolidayTheme.forDate(14, 2, 2024), HolidayTheme.TET, "Mùng 5 Tết 2024 (14/2/2024)");
        eq(HolidayTheme.forDate(15, 2, 2024), HolidayTheme.NONE, "Mùng 6 Tết 2024 (15/2/2024) hết Tết");

        // ===== 5. Giỗ Tổ Hùng Vương (10/3 ÂL) & Vu Lan (15/7 ÂL) 2026–2030 =====
        int[][] gioToDates = {
            {26, 4, 2026}, {16, 4, 2027}, {4, 4, 2028}, {23, 4, 2029}, {12, 4, 2030}
        };
        for (int i = 0; i < gioToDates.length; i++) {
            int d = gioToDates[i][0], m = gioToDates[i][1], y = gioToDates[i][2];
            eq(HolidayTheme.forDate(d - 1, m, y), HolidayTheme.NONE, "trước Giỗ Tổ " + y);
            eq(HolidayTheme.forDate(d, m, y), HolidayTheme.GIO_TO, "Giỗ Tổ " + y + " (" + d + "/" + m + "/" + y + ")");
            eq(HolidayTheme.forDate(d + 1, m, y), HolidayTheme.NONE, "sau Giỗ Tổ " + y);
        }

        int[][] vuLanDates = {
            {27, 8, 2026}, {16, 8, 2027}, {3, 9, 2028}, {24, 8, 2029}, {13, 8, 2030}
        };
        for (int i = 0; i < vuLanDates.length; i++) {
            int d = vuLanDates[i][0], m = vuLanDates[i][1], y = vuLanDates[i][2];
            eq(HolidayTheme.forDate(d, m, y), HolidayTheme.VU_LAN, "Vu Lan " + y + " (" + d + "/" + m + "/" + y + ")");
            eq(HolidayTheme.forDate(d + 1, m, y), HolidayTheme.NONE, "sau Vu Lan " + y);
        }
        eq(HolidayTheme.forDate(15, 8, 2027), HolidayTheme.NONE, "trước Vu Lan 2027 (15/8/2027)");

        // ===== 6. Trung thu 2026–2030 & năm có tháng nhuận =====
        eq(HolidayTheme.forDate(25, 9, 2026), HolidayTheme.TRUNGTHU, "15/8 ÂL 2026 (25/9/2026) Trung thu");
        eq(HolidayTheme.forDate(9, 9, 2027), HolidayTheme.NONE, "9/8 ÂL 2027 chưa Trung thu");
        eq(HolidayTheme.forDate(10, 9, 2027), HolidayTheme.TRUNGTHU, "10/8 ÂL 2027 bắt đầu Trung thu");
        eq(HolidayTheme.forDate(15, 9, 2027), HolidayTheme.TRUNGTHU, "15/8 ÂL 2027 Rằm Trung thu");
        eq(HolidayTheme.forDate(16, 9, 2027), HolidayTheme.NONE, "16/8 ÂL 2027 hết Trung thu");
        eq(HolidayTheme.forDate(3, 10, 2028), HolidayTheme.TRUNGTHU, "15/8 ÂL 2028 Rằm Trung thu");
        eq(HolidayTheme.forDate(22, 9, 2029), HolidayTheme.TRUNGTHU, "15/8 ÂL 2029 Rằm Trung thu");
        eq(HolidayTheme.forDate(12, 9, 2030), HolidayTheme.TRUNGTHU, "15/8 ÂL 2030 Rằm Trung thu");

        // Tháng nhuận bị bỏ qua: 8 nhuận 1995/2052, 5 nhuận 2028, 7 nhuận 2006/2044
        eq(HolidayTheme.forDate(9, 9, 1995), HolidayTheme.TRUNGTHU, "15/8 thường 1995 là Trung thu");
        eq(HolidayTheme.forDate(9, 10, 1995), HolidayTheme.NONE, "15/8 nhuận 1995 là NONE");
        eq(HolidayTheme.forDate(7, 10, 2052), HolidayTheme.NONE, "15/8 nhuận 2052 là NONE");
        eq(HolidayTheme.forDate(5, 7, 2028), HolidayTheme.NONE, "Tháng 5 nhuận 2028 là NONE");
        eq(HolidayTheme.forDate(7, 9, 2006), HolidayTheme.NONE, "15/7 nhuận 2006 không phải Vu Lan");
        eq(HolidayTheme.forDate(6, 9, 2044), HolidayTheme.NONE, "15/7 nhuận 2044 không phải Vu Lan");

        // Ngày thường & không hợp lệ
        eq(HolidayTheme.forDate(15, 5, 2027), HolidayTheme.NONE, "15/5 ngày thường -> NONE");
        eq(HolidayTheme.forDate(0, 12, 2026), HolidayTheme.NONE, "ngày 0 -> NONE");
        eq(HolidayTheme.forDate(25, 13, 2026), HolidayTheme.NONE, "tháng 13 -> NONE");

        // ===== 7. Danh sách xem thử (Cài đặt) & resolve(mode, ...) =====
        HolidayTheme.Option[] opts = HolidayTheme.previewOptions();
        String[] pKeys = HolidayTheme.previewKeys();
        String[] pLabels = HolidayTheme.previewLabels();
        ok(opts.length == HolidayTheme.ALL.length && opts.length == 14,
                "previewOptions đủ 14 dịp (got " + opts.length + ")");
        ok(pKeys.length == opts.length && pLabels.length == opts.length,
                "previewKeys & previewLabels khớp độ dài previewOptions");
        for (int i = 0; i < opts.length; i++) {
            HolidayTheme.Option o = opts[i];
            ok(o.id == HolidayTheme.ALL[i], "option[" + i + "] đúng id");
            ok(o.key != null && o.key.length() > 0 && o.key.equals(pKeys[i]), "option[" + i + "] có key");
            ok(o.label != null && o.label.length() > 0 && o.label.equals(pLabels[i]), "option[" + i + "] có nhãn");
            eq(HolidayTheme.resolve(o.key, 15, 5, 2027), o.id, "resolve xem thử " + o.key);
            eq(HolidayTheme.resolve(o.key.toUpperCase(), 15, 5, 2027), o.id, "resolve hoa thường " + o.key);
        }
        eq(HolidayTheme.resolve("auto", 24, 12, 2026), HolidayTheme.NOEL, "auto 24/12 -> NOEL");
        eq(HolidayTheme.resolve(null, 24, 12, 2026), HolidayTheme.NOEL, "null 24/12 -> NOEL");
        eq(HolidayTheme.resolve("off", 24, 12, 2026), HolidayTheme.NONE, "off 24/12 -> NONE");
        eq(HolidayTheme.resolve("unknown", 24, 12, 2026), HolidayTheme.NOEL, "mode lạ rơi về auto");

        // ===== 8. Ưu tiên ngày gia đình thắng khi trùng ngày lễ =====
        FamilyDays overlapFam = FamilyDays.parse(
                "[{\"id\":\"f1\",\"day\":25,\"month\":12,\"year\":2018,\"kind\":\"birthday\",\"who\":\"kid\",\"image\":\"av_default_1\",\"wishes\":[\"Chúc mừng sinh nhật bé tròn {n} tuổi!\"]},"
                + "{\"id\":\"f2\",\"day\":2,\"month\":9,\"year\":2015,\"kind\":\"wedding\",\"who\":\"couple\",\"image\":\"av_default_2\",\"wishes\":[\"{n} năm chung một chuyến xe\"]}]"
        );
        eq(HolidayTheme.forDate(25, 12, 2026, overlapFam), HolidayTheme.BIRTHDAY, "Sinh nhật thắng Noel khi trùng 25/12");
        eq(HolidayTheme.forDate(2, 9, 2026, overlapFam), HolidayTheme.WEDDING, "Kỷ niệm cưới thắng Quốc khánh khi trùng 2/9");
        eq(HolidayTheme.resolve("auto", 25, 12, 2026, overlapFam), HolidayTheme.BIRTHDAY, "resolve auto ưu tiên gia đình");
        eq(HolidayTheme.resolve("off", 25, 12, 2026, overlapFam), HolidayTheme.NONE, "resolve off vẫn tắt dù trùng ngày gia đình");

        // ===== 9. Màu nhấn, tương phản WCAG >= 4.5:1, không đỏ, 8/3 khác màu 20/10 =====
        ok(HolidayTheme.accent(HolidayTheme.NOEL, false) == 0xFF4FD18B, "noel night accent #4FD18B");
        ok(HolidayTheme.accent(HolidayTheme.TET, false) == 0xFFFFC542, "tet night accent #FFC542");
        ok(HolidayTheme.accent(HolidayTheme.TRUNGTHU, false) == 0xFFFFB347, "trungthu night accent #FFB347");
        ok(HolidayTheme.accent(HolidayTheme.QUOCKHANH, false) == 0xFFFFD23F, "quockhanh night accent #FFD23F");
        ok(HolidayTheme.accent(HolidayTheme.NONE, false) == 0 && HolidayTheme.accent(HolidayTheme.NONE, true) == 0,
                "NONE accent = 0");

        ok(HolidayTheme.PHU_NU_83 != HolidayTheme.PHU_NU_20_10, "8/3 và 20/10 là 2 id riêng");
        ok(HolidayTheme.accent(HolidayTheme.PHU_NU_83, false) != HolidayTheme.accent(HolidayTheme.PHU_NU_20_10, false),
                "8/3 và 20/10 khác màu nhấn đêm");
        ok(HolidayTheme.accent(HolidayTheme.PHU_NU_83, true) != HolidayTheme.accent(HolidayTheme.PHU_NU_20_10, true),
                "8/3 và 20/10 khác màu nhấn ngày");
        ok(HolidayTheme.bgTop(HolidayTheme.PHU_NU_83, false) != HolidayTheme.bgTop(HolidayTheme.PHU_NU_20_10, false),
                "8/3 và 20/10 khác nền dải đêm");
        ok(HolidayTheme.bgTop(HolidayTheme.PHU_NU_83, true) != HolidayTheme.bgTop(HolidayTheme.PHU_NU_20_10, true),
                "8/3 và 20/10 khác nền dải ngày");

        for (int i = 0; i < HolidayTheme.ALL.length; i++) {
            int id = HolidayTheme.ALL[i];
            String name = HolidayTheme.key(id);

            int dayAcc = HolidayTheme.accent(id, true);
            int dayOn = HolidayTheme.onAccent(id, true);
            double dayCr = HolidayTheme.contrastRatio(dayAcc, dayOn);
            ok(dayOn == 0xFFFFFFFF, name + " day onAccent là trắng");
            ok(dayCr >= 4.5, name + " day accent tương phản >= 4.5 (got " + String.format("%.2f", dayCr) + ")");

            int nightAcc = HolidayTheme.accent(id, false);
            int nightOn = HolidayTheme.onAccent(id, false);
            double nightCr = HolidayTheme.contrastRatio(nightAcc, nightOn);
            ok(nightCr >= 4.5, name + " night accent tương phản >= 4.5 (got " + String.format("%.2f", nightCr) + ")");

            float dayHue = hueOf(dayAcc);
            float nightHue = hueOf(nightAcc);
            ok(dayHue >= 22f && dayHue <= 335f, name + " day accent không phải đỏ (hue=" + dayHue + ")");
            ok(nightHue >= 22f && nightHue <= 335f, name + " night accent không phải đỏ (hue=" + nightHue + ")");

            int[] bgDay = HolidayTheme.bgColors(id, true);
            int[] bgNight = HolidayTheme.bgColors(id, false);
            ok((bgDay[0] >>> 24) == 0xFF && (bgDay[1] >>> 24) == 0xFF, name + " bg ngày đủ 2 màu đục");
            ok((bgNight[0] >>> 24) == 0xFF && (bgNight[1] >>> 24) == 0xFF, name + " bg đêm đủ 2 màu đục");
            ok(bgDay[0] != bgDay[1] && bgNight[0] != bgNight[1], name + " 2 màu nền dải khác nhau");
        }

        // ===== 10. Câu chúc: >= 6 câu/dịp, <= 45 ký tự, không tên riêng bé, không emoji, simpleWish rỗng =====
        ok(HolidayTheme.wishes(HolidayTheme.NONE).length == 0, "NONE không có câu chúc");
        for (int i = 0; i < HolidayTheme.ALL.length; i++) {
            int id = HolidayTheme.ALL[i];
            String name = HolidayTheme.key(id);
            String[] list = HolidayTheme.wishes(id);
            ok(list.length >= 6, name + " phải có >= 6 câu chúc (got " + list.length + ")");
            for (int j = 0; j < list.length; j++) {
                String w = list[j];
                ok(w != null && w.length() > 0 && w.length() <= 45,
                        name + "[" + j + "] dài <= 45 ký tự (len=" + (w == null ? -1 : w.length()) + "): " + w);
                ok(!hasEmoji(w), name + "[" + j + "] không chứa emoji: " + w);
            }
            ok(HolidayTheme.pickWish(id, 0) != null && HolidayTheme.pickWish(id, -3) != null,
                    name + " pickWish hoạt động với seed âm/dương");
        }

        int[][] removedSimpleDates = {{1, 1}, {8, 3}, {30, 4}, {20, 10}, {15, 5}, {25, 12}};
        for (int i = 0; i < removedSimpleDates.length; i++) {
            ok(HolidayTheme.simpleWish(removedSimpleDates[i][0], removedSimpleDates[i][1]) == null,
                    "simpleWish(" + removedSimpleDates[i][0] + "/" + removedSimpleDates[i][1] + ") đã bỏ -> null");
        }

        System.out.println("HolidayThemeTest: " + pass + " pass, " + fail + " fail");
        if (fail > 0) System.exit(1);
    }
}

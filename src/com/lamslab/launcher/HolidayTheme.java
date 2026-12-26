package com.lamslab.launcher;

/**
 * Lõi giao diện ngày lễ & ngày gia đình (Java 7 thuần, không phụ thuộc android.*).
 * Xác định dịp lễ theo dương lịch & âm lịch (Lunar.java), ưu tiên ngày gia đình (FamilyDays),
 * chế độ xem thử, bảng màu nhấn / nền dải ngày-đêm và câu chúc gia đình.
 */
public final class HolidayTheme {
    private HolidayTheme() { }

    public static final int NONE = 0;
    public static final int NOEL = 1;
    public static final int TET = 2;
    public static final int TRUNGTHU = 3;
    public static final int QUOCKHANH = 4;
    public static final int TET_DUONG = 5;
    public static final int PHU_NU_83 = 6;
    public static final int GIO_TO = 7;
    public static final int LE_30_4 = 8;
    public static final int THIEU_NHI = 9;
    public static final int VU_LAN = 10;
    public static final int PHU_NU_20_10 = 11;
    public static final int NHA_GIAO = 12;
    public static final int BIRTHDAY = 13;
    public static final int WEDDING = 14;

    public static final String MODE_AUTO = "auto";
    public static final String MODE_OFF = "off";
    public static final String MODE_NOEL = "noel";
    public static final String MODE_TET = "tet";
    public static final String MODE_TRUNGTHU = "trungthu";
    public static final String MODE_QUOCKHANH = "quockhanh";
    public static final String MODE_TET_DUONG = "tet_duong";
    public static final String MODE_PHU_NU_83 = "phu_nu_83";
    public static final String MODE_GIO_TO = "gio_to";
    public static final String MODE_LE_30_4 = "le_30_4";
    public static final String MODE_THIEU_NHI = "thieu_nhi";
    public static final String MODE_VU_LAN = "vu_lan";
    public static final String MODE_PHU_NU_20_10 = "phu_nu_20_10";
    public static final String MODE_NHA_GIAO = "nha_giao";
    public static final String MODE_BIRTHDAY = "birthday";
    public static final String MODE_WEDDING = "wedding";

    /** Tất cả các dịp có giao diện đầy đủ (không tính NONE). */
    public static final int[] ALL = {
        NOEL, TET, TRUNGTHU, QUOCKHANH,
        TET_DUONG, PHU_NU_83, GIO_TO, LE_30_4,
        THIEU_NHI, VU_LAN, PHU_NU_20_10, NHA_GIAO,
        BIRTHDAY, WEDDING
    };

    /** Một mục lựa chọn xem thử cho hộp Cài đặt. */
    public static final class Option {
        public final int id;
        public final String key;
        public final String label;

        public Option(int id, String key, String label) {
            this.id = id;
            this.key = key;
            this.label = label;
        }
    }

    // Màu nhấn đêm (tương phản >= 4.5:1 với ON_ACCENT_NIGHT 0xFF06121C) – KHÔNG dùng màu nhấn đỏ.
    private static final int[] NIGHT_ACCENT = {
        0,
        0xFF4FD18B, // NOEL: xanh lá thông sáng
        0xFFFFC542, // TET: vàng mai
        0xFFFFB347, // TRUNGTHU: cam hổ phách lồng đèn
        0xFFFFD23F, // QUOCKHANH: vàng sao
        0xFF5CD6FF, // TET_DUONG: xanh pháo hoa sáng
        0xFFFF85C8, // PHU_NU_83: hồng hoa hồng sáng
        0xFFE8B85C, // GIO_TO: vàng đồng trống đồng
        0xFFFFCC33, // LE_30_4: vàng sao đại lễ
        0xFF4EE3C1, // THIEU_NHI: xanh ngọc tươi
        0xFFE8A6E8, // VU_LAN: hồng sen tím dịu
        0xFFC49BFF, // PHU_NU_20_10: tím oải hương (khác hẳn 8/3)
        0xFF6CC4FF, // NHA_GIAO: xanh phấn trời
        0xFFFFB84D, // BIRTHDAY: cam vàng nến sinh nhật
        0xFFF595C8  // WEDDING: hồng phấn hoa cưới
    };

    // Màu nhấn ngày (bản đậm, đạt tương phản >= 4.5:1 với chữ trắng 0xFFFFFFFF) – KHÔNG dùng màu nhấn đỏ.
    private static final int[] DAY_ACCENT = {
        0,
        0xFF157A46, // NOEL: xanh thông đậm (~5.38:1)
        0xFF9A6300, // TET: vàng nâu đậm (~5.05:1)
        0xFFB05400, // TRUNGTHU: cam hổ phách đậm (~5.10:1)
        0xFF8F6600, // QUOCKHANH: vàng đất đậm (~5.16:1)
        0xFF0B6E99, // TET_DUONG: xanh biển đậm (~5.70:1)
        0xFFA81F6B, // PHU_NU_83: hồng cánh sen đậm (~6.70:1)
        0xFF8A5A10, // GIO_TO: đồng cổ đậm (~5.70:1)
        0xFF8F6000, // LE_30_4: vàng đồng đậm (~5.50:1)
        0xFF0D7A63, // THIEU_NHI: xanh ngọc đậm (~5.40:1)
        0xFF823882, // VU_LAN: tím sen trầm (~7.20:1)
        0xFF6B3FA0, // PHU_NU_20_10: tím hoa lan đậm (~7.20:1, khác hẳn 8/3)
        0xFF1765A3, // NHA_GIAO: xanh mực học trò (~6.20:1)
        0xFFA65200, // BIRTHDAY: cam hổ phách đậm (~5.40:1)
        0xFF9E2562  // WEDDING: hồng rượu vang dịu (~7.10:1)
    };

    public static final int ON_ACCENT_DAY = 0xFFFFFFFF;
    public static final int ON_ACCENT_NIGHT = 0xFF06121C;

    // 2 màu nền dải (trên -> dưới) bản đêm.
    private static final int[][] NIGHT_BG = {
        {0, 0},
        {0xFF5A1020, 0xFF0D3B2A}, // NOEL
        {0xFF7A1212, 0xFFB5371F}, // TET
        {0xFF2A1A5E, 0xFF7A3B1C}, // TRUNGTHU
        {0xFF8F0F14, 0xFFC4201F}, // QUOCKHANH
        {0xFF10224A, 0xFF2C1A5E}, // TET_DUONG
        {0xFF4A1438, 0xFF7A2256}, // PHU_NU_83
        {0xFF3D2310, 0xFF6B3D18}, // GIO_TO
        {0xFF7D1118, 0xFF163E6B}, // LE_30_4
        {0xFF163A63, 0xFF1D5C63}, // THIEU_NHI
        {0xFF341942, 0xFF5C2854}, // VU_LAN
        {0xFF2E1652, 0xFF5B246E}, // PHU_NU_20_10
        {0xFF122D4A, 0xFF234E5E}, // NHA_GIAO
        {0xFF2B1B5E, 0xFF692363}, // BIRTHDAY
        {0xFF4A1432, 0xFF6E2448}  // WEDDING
    };

    // 2 màu nền dải (trên -> dưới) bản ngày (tông sáng dịu, hoà hợp với thẻ ban ngày).
    private static final int[][] DAY_BG = {
        {0, 0},
        {0xFFF4E1E6, 0xFFDCF0E6}, // NOEL
        {0xFFFBE5DF, 0xFFFDF1D6}, // TET
        {0xFFE6E2F5, 0xFFFBF0DD}, // TRUNGTHU
        {0xFFFCE3E3, 0xFFFCF2D8}, // QUOCKHANH
        {0xFFDCEEFF, 0xFFEBE4FA}, // TET_DUONG
        {0xFFFCE2F0, 0xFFF9D8E8}, // PHU_NU_83
        {0xFFF5E8D6, 0xFFEFE0C6}, // GIO_TO
        {0xFFFCE4E2, 0xFFDFECF8}, // LE_30_4
        {0xFFDFF6F2, 0xFFFFF4D6}, // THIEU_NHI
        {0xFFF3E4F5, 0xFFFAF0E4}, // VU_LAN
        {0xFFECE2FA, 0xFFF8E4F2}, // PHU_NU_20_10
        {0xFFE0EEFA, 0xFFF7F1DC}, // NHA_GIAO
        {0xFFFFF0D9, 0xFFFCE3F2}, // BIRTHDAY
        {0xFFFCE5EF, 0xFFFAF0E2}  // WEDDING
    };

    private static final String[] KEYS = {
        "none",
        MODE_NOEL, MODE_TET, MODE_TRUNGTHU, MODE_QUOCKHANH,
        MODE_TET_DUONG, MODE_PHU_NU_83, MODE_GIO_TO, MODE_LE_30_4,
        MODE_THIEU_NHI, MODE_VU_LAN, MODE_PHU_NU_20_10, MODE_NHA_GIAO,
        MODE_BIRTHDAY, MODE_WEDDING
    };

    private static final String[] LABELS = {
        "Mặc định",
        "Giáng sinh",
        "Tết Nguyên Đán",
        "Trung thu",
        "Quốc khánh",
        "Tết Dương lịch",
        "Quốc tế Phụ nữ 8/3",
        "Giỗ Tổ Hùng Vương",
        "30/4 – 1/5",
        "Quốc tế Thiếu nhi 1/6",
        "Lễ Vu Lan",
        "Phụ nữ Việt Nam 20/10",
        "Nhà giáo Việt Nam 20/11",
        "Sinh nhật gia đình",
        "Kỷ niệm ngày cưới"
    };

    private static final String[] EMPTY_WISHES = new String[0];

    private static final String[][] WISHES = {
        EMPTY_WISHES,
        { // NOEL (mọi câu <= 45 ký tự, ấm áp gia đình, không gọi tên riêng từng bé)
            "Giáng sinh an lành, cả nhà mình",
            "Noel ấm áp, bình an trên mọi nẻo đường",
            "Chúc nhà mình mùa Giáng sinh thật vui",
            "Đêm Noel lung linh, cả nhà sum vầy",
            "Giáng sinh hạnh phúc, đi đâu cũng vui",
            "Mùa đông ấm áp bên gia đình thân yêu"
        },
        { // TET
            "Chúc mừng năm mới, vạn sự như ý",
            "Năm mới bình an, cả nhà luôn mạnh khoẻ",
            "Xuân về ấm áp, đi đâu cũng thuận lợi",
            "Chúc gia đình năm mới thật nhiều niềm vui",
            "Tết đoàn viên, hành trình mới an khang",
            "Năm mới an khang, ngập tràn tiếng cười"
        },
        { // TRUNGTHU
            "Trung thu rồi, về rước đèn thôi",
            "Trăng rằm sáng tỏ, cả nhà sum vầy",
            "Chúc nhà mình đêm Trung thu thật vui",
            "Đêm trăng tròn ấm áp bên gia đình",
            "Trung thu đoàn viên, ngập tràn niềm vui",
            "Rước đèn phá cỗ, cả nhà cùng vui"
        },
        { // QUOCKHANH
            "Mừng Quốc khánh 2/9, cả nhà đi chơi vui",
            "Nghỉ lễ 2/9 bình an trên mọi cung đường",
            "Mừng ngày Quốc khánh, chúc nhà mình vui",
            "Lễ 2/9 thảnh thơi, vi vu cùng gia đình",
            "Quốc khánh rộn ràng, vạn dặm bình an",
            "Chúc cả nhà kỳ nghỉ lễ thật trọn vẹn"
        },
        { // TET_DUONG
            "Chúc mừng năm mới, vạn dặm bình an",
            "Năm mới rộn ràng, cả nhà luôn vui khoẻ",
            "Khởi đầu năm mới thật nhiều năng lượng",
            "Chúc gia đình năm mới mọi điều thuận lợi",
            "Chào năm mới, đi đâu cũng gặp may mắn",
            "Năm mới hạnh phúc, ngập tràn tiếng cười"
        },
        { // PHU_NU_83
            "Chúc mừng 8/3, phái đẹp nhà mình luôn vui",
            "Ngày 8/3 rạng rỡ, ngập tràn hoa và nụ cười",
            "Chúc ngày Quốc tế Phụ nữ thật ngọt ngào",
            "Mừng 8/3, chúc phái đẹp luôn tươi rạng rỡ",
            "Ngày 8/3 thật đẹp, bình an trên mọi nẻo",
            "Chúc phái đẹp 8/3 luôn hạnh phúc, rạng ngời"
        },
        { // GIO_TO
            "Nhớ ngày Giỗ Tổ mùng mười tháng ba",
            "Hướng về đất Tổ, vạn dặm bình an",
            "Giỗ Tổ Hùng Vương, uống nước nhớ nguồn",
            "Nghỉ lễ Giỗ Tổ an lành bên gia đình",
            "Tự hào con Lạc cháu Hồng, đi đâu cũng yên",
            "Ngày Giỗ Tổ trang nghiêm, cả nhà sum vầy"
        },
        { // LE_30_4
            "Mừng đại lễ 30/4 – 1/5, đi chơi thật vui",
            "Nghỉ lễ 30/4 bình an trên mọi cung đường",
            "Chúc cả nhà kỳ nghỉ 30/4 – 1/5 trọn vẹn",
            "Đại lễ rộn ràng, hành trình luôn suôn sẻ",
            "Mừng ngày thống nhất, cả nhà vi vu vui vẻ",
            "Lễ 30/4 – 1/5 thảnh thơi bên người thân"
        },
        { // THIEU_NHI
            "Mừng ngày 1/6, hai bé luôn ngoan và vui",
            "Quốc tế Thiếu nhi vui vẻ, đi chơi thôi nào",
            "Chúc hai bé 1/6 ngập tràn tiếng cười",
            "Ngày 1/6 rộn ràng, tuổi thơ luôn rực rỡ",
            "Mừng 1/6, chúc hai bé học vui chơi khoẻ",
            "Tết Thiếu nhi 1/6, cả nhà cùng đi chơi vui"
        },
        { // VU_LAN
            "Mùa Vu Lan ấm áp, tròn chữ hiếu bên cha mẹ",
            "Vu Lan báo hiếu, chúc gia đình luôn bình an",
            "Rằm tháng Bảy an yên, yêu thương đong đầy",
            "Chúc cha mẹ luôn khoẻ mạnh, an vui mỗi ngày",
            "Mùa Vu Lan hiền hoà, gia đình luôn sum vầy",
            "Hoa đăng Vu Lan dịu êm, bình an mọi nẻo"
        },
        { // PHU_NU_20_10
            "Chúc mừng 20/10, ngày Phụ nữ Việt Nam vui",
            "Mừng 20/10, chúc phái đẹp luôn rạng rỡ",
            "Ngày 20/10 ấm áp, tràn ngập yêu thương",
            "Chúc ngày 20/10 thật nhiều hoa và niềm vui",
            "Mừng Phụ nữ Việt Nam, luôn tươi trẻ, an vui",
            "Ngày 20/10 trọn vẹn niềm vui bên gia đình"
        },
        { // NHA_GIAO
            "Chúc mừng ngày Nhà giáo Việt Nam 20/11",
            "Tri ân thầy cô 20/11, chúc luôn mạnh khoẻ",
            "Ngày 20/11 ấm áp, ngập tràn hoa điểm mười",
            "Chúc quý thầy cô 20/11 thật nhiều niềm vui",
            "Mừng 20/11, tri ân những người gieo chữ",
            "Ngày Nhà giáo 20/11 tươi vui và ý nghĩa"
        },
        { // BIRTHDAY (dùng cho xem thử khi không gắn mục cụ thể trong family_days.json)
            "Chúc mừng sinh nhật, cả nhà cùng chung vui",
            "Thêm tuổi mới rộn ràng, vạn sự như ý nhé",
            "Sinh nhật thật vui, bánh kem và quà đầy xe",
            "Chúc ngày sinh nhật ngập tràn tiếng cười",
            "Thêm một tuổi mới thật nhiều niềm vui mới",
            "Mừng sinh nhật ấm áp bên gia đình thân yêu"
        },
        { // WEDDING (dùng cho xem thử khi không gắn mục cụ thể trong family_days.json)
            "Chúc mừng kỷ niệm ngày cưới thật ngọt ngào",
            "Thêm một năm đồng hành trên mọi cung đường",
            "Kỷ niệm ngày cưới ấm áp, luôn nắm tay nhau",
            "Chúc hai vợ chồng mãi hạnh phúc, vui khoẻ",
            "Hành trình chung đôi luôn tràn tiếng cười",
            "Mừng ngày kỷ niệm, gia đình mãi rộn rã"
        }
    };

    /**
     * Xác định dịp lễ cho ngày dương lịch (d, m, y) – không gồm ngày gia đình:
     * - Giáng sinh: 20–25/12 DL
     * - Tết Dương lịch: 31/12–1/1 DL
     * - Quốc tế Phụ nữ: 8/3 DL
     * - 30/4 – 1/5: 30/4–1/5 DL
     * - Quốc tế Thiếu nhi: 1/6 DL
     * - Quốc khánh: 31/8–2/9 DL
     * - Phụ nữ Việt Nam: 20/10 DL
     * - Nhà giáo Việt Nam: 20/11 DL
     * - Tết Nguyên Đán: 23 tháng Chạp – mùng 5 tháng Giêng ÂL (bỏ tháng nhuận)
     * - Giỗ Tổ Hùng Vương: 10/3 ÂL (bỏ tháng nhuận)
     * - Lễ Vu Lan: 15/7 ÂL (bỏ tháng nhuận)
     * - Trung thu: 10–15/8 ÂL (bỏ tháng nhuận)
     */
    public static int forDate(int d, int m, int y) {
        if (d < 1 || d > 31 || m < 1 || m > 12) return NONE;

        // Dịp dương lịch cố định (giữ nguyên 2 dịp cũ trước)
        if (m == 12 && d >= 20 && d <= 25) return NOEL;
        if ((m == 8 && d == 31) || (m == 9 && d >= 1 && d <= 2)) return QUOCKHANH;

        // Các dịp dương lịch Việt Nam mới
        if ((m == 12 && d == 31) || (m == 1 && d == 1)) return TET_DUONG;
        if (m == 3 && d == 8) return PHU_NU_83;
        if ((m == 4 && d == 30) || (m == 5 && d == 1)) return LE_30_4;
        if (m == 6 && d == 1) return THIEU_NHI;
        if (m == 10 && d == 20) return PHU_NU_20_10;
        if (m == 11 && d == 20) return NHA_GIAO;

        // Dịp âm lịch (l = {ngày, tháng, năm, nhuận(0/1)})
        int[] l = Lunar.fromSolar(d, m, y);
        if (l[3] != 0) return NONE; // bỏ qua tháng nhuận

        int lDay = l[0];
        int lMonth = l[1];
        if ((lMonth == 12 && lDay >= 23) || (lMonth == 1 && lDay >= 1 && lDay <= 5)) {
            return TET;
        }
        if (lMonth == 8 && lDay >= 10 && lDay <= 15) {
            return TRUNGTHU;
        }
        if (lMonth == 3 && lDay == 10) {
            return GIO_TO;
        }
        if (lMonth == 7 && lDay == 15) {
            return VU_LAN;
        }
        return NONE;
    }

    /**
     * Xác định dịp lễ có xét ngày gia đình: ngày gia đình LUÔN ƯU TIÊN hơn mọi ngày lễ trùng ngày.
     * Khi familyDays == null hoặc rỗng thì hoạt động như {@link #forDate(int, int, int)}.
     */
    public static int forDate(int d, int m, int y, FamilyDays familyDays) {
        if (familyDays != null && !familyDays.isEmpty()) {
            int famId = familyDays.themeIdForDate(d, m, y);
            if (isHoliday(famId)) return famId;
        }
        return forDate(d, m, y);
    }

    /**
     * Xác định dịp lễ thực tế theo chế độ cài đặt (không gồm ngày gia đình).
     */
    public static int resolve(String mode, int d, int m, int y) {
        return resolve(mode, d, m, y, null);
    }

    /**
     * Xác định dịp lễ thực tế theo chế độ cài đặt & danh sách ngày gia đình:
     * "auto" (hoặc null/rỗng/không rõ) -> forDate(d, m, y, familyDays);
     * "off" -> NONE;
     * key của bất kỳ dịp nào trong ALL -> xem thử dịp tương ứng.
     */
    public static int resolve(String mode, int d, int m, int y, FamilyDays familyDays) {
        if (mode == null) return forDate(d, m, y, familyDays);
        String s = mode.trim().toLowerCase();
        if (s.length() == 0 || MODE_AUTO.equals(s)) return forDate(d, m, y, familyDays);
        if (MODE_OFF.equals(s)) return NONE;
        int byKey = fromKey(s);
        if (byKey != NONE) return byKey;
        return forDate(d, m, y, familyDays);
    }

    /** Tra ID dịp lễ từ khoá chuỗi (vd "tet_duong" -> TET_DUONG); trả NONE nếu không khớp. */
    public static int fromKey(String key) {
        if (key == null) return NONE;
        String s = key.trim().toLowerCase();
        for (int i = 0; i < ALL.length; i++) {
            int id = ALL[i];
            if (KEYS[id].equals(s)) return id;
        }
        return NONE;
    }

    public static boolean isHoliday(int id) {
        return id >= NOEL && id <= WEDDING;
    }

    public static boolean isFamilyTheme(int id) {
        return id == BIRTHDAY || id == WEDDING;
    }

    public static String key(int id) {
        return isHoliday(id) ? KEYS[id] : KEYS[NONE];
    }

    public static String label(int id) {
        return isHoliday(id) ? LABELS[id] : LABELS[NONE];
    }

    /** Danh sách đầy đủ tất cả dịp kèm key & nhãn tiếng Việt để hộp Cài đặt dựng mục "Xem thử". */
    public static Option[] previewOptions() {
        Option[] out = new Option[ALL.length];
        for (int i = 0; i < ALL.length; i++) {
            int id = ALL[i];
            out[i] = new Option(id, KEYS[id], LABELS[id]);
        }
        return out;
    }

    /** Mảng khoá mode tương ứng với {@link #previewOptions()}. */
    public static String[] previewKeys() {
        String[] out = new String[ALL.length];
        for (int i = 0; i < ALL.length; i++) {
            out[i] = KEYS[ALL[i]];
        }
        return out;
    }

    /** Mảng nhãn tiếng Việt tương ứng với {@link #previewOptions()}. */
    public static String[] previewLabels() {
        String[] out = new String[ALL.length];
        for (int i = 0; i < ALL.length; i++) {
            out[i] = LABELS[ALL[i]];
        }
        return out;
    }

    /** Màu nhấn ARGB cho dịp lễ (trả 0 nếu id == NONE). */
    public static int accent(int id, boolean day) {
        if (!isHoliday(id)) return 0;
        return day ? DAY_ACCENT[id] : NIGHT_ACCENT[id];
    }

    /** Màu chữ/icon đặt trên nền màu nhấn. */
    public static int onAccent(int id, boolean day) {
        if (!isHoliday(id)) return 0;
        return day ? ON_ACCENT_DAY : ON_ACCENT_NIGHT;
    }

    /** Màu nền dải phía trên (trả 0 nếu id == NONE). */
    public static int bgTop(int id, boolean day) {
        if (!isHoliday(id)) return 0;
        return day ? DAY_BG[id][0] : NIGHT_BG[id][0];
    }

    /** Màu nền dải phía dưới (trả 0 nếu id == NONE). */
    public static int bgBottom(int id, boolean day) {
        if (!isHoliday(id)) return 0;
        return day ? DAY_BG[id][1] : NIGHT_BG[id][1];
    }

    /** Trả bản sao mảng 2 màu nền dải {top, bottom}; trả {0, 0} nếu NONE. */
    public static int[] bgColors(int id, boolean day) {
        if (!isHoliday(id)) return new int[]{0, 0};
        int[] src = day ? DAY_BG[id] : NIGHT_BG[id];
        return new int[]{src[0], src[1]};
    }

    /** Danh sách câu chúc cho dịp lễ (>= 6 câu/dịp, <= 45 ký tự); rỗng nếu NONE. */
    public static String[] wishes(int id) {
        if (!isHoliday(id)) return new String[0];
        String[] src = WISHES[id];
        String[] copy = new String[src.length];
        System.arraycopy(src, 0, copy, 0, src.length);
        return copy;
    }

    /** Chọn 1 câu chúc ổn định theo hạt giống (ví dụ ngày trong năm); trả null nếu NONE. */
    public static String pickWish(int id, int seed) {
        if (!isHoliday(id)) return null;
        String[] list = WISHES[id];
        int idx = seed % list.length;
        if (idx < 0) idx += list.length;
        return list[idx];
    }

    /**
     * Trước đây dùng cho câu chúc ngắn 1/1, 8/3, 30/4, 20/10; nay cả 4 dịp đã có theme đầy đủ
     * nên trả null (giữ chữ ký để tương thích chỗ gọi cũ).
     */
    public static String simpleWish(int d, int m) {
        return null;
    }

    /** Độ chói tương đối WCAG 2.1 (0.0 – 1.0) của màu RGB/ARGB. */
    public static double relativeLuminance(int argb) {
        double r = linearize(((argb >> 16) & 0xFF) / 255.0);
        double g = linearize(((argb >> 8) & 0xFF) / 255.0);
        double b = linearize((argb & 0xFF) / 255.0);
        return 0.2126 * r + 0.7152 * g + 0.0722 * b;
    }

    /** Tỷ lệ tương phản WCAG 2.1 giữa hai màu (1.0 – 21.0). */
    public static double contrastRatio(int c1, int c2) {
        double l1 = relativeLuminance(c1);
        double l2 = relativeLuminance(c2);
        double hi = l1 > l2 ? l1 : l2;
        double lo = l1 > l2 ? l2 : l1;
        return (hi + 0.05) / (lo + 0.05);
    }

    private static double linearize(double c) {
        return c <= 0.03928 ? (c / 12.92) : Math.pow((c + 0.055) / 1.055, 2.4);
    }
}

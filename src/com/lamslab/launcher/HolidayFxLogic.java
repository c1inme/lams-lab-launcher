package com.lamslab.launcher;

import java.nio.FloatBuffer;
import java.nio.IntBuffer;
import java.util.Random;

/**
 * Lõi mô phỏng hiệu ứng động ngày lễ (Java 7 thuần, không phụ thuộc android.*).
 * Quản lý hồ hạt nguyên thuỷ cố định (0 cấp phát trong step), lịch bắn pháo hoa,
 * gió/giật tuyết, đèn trời/đom đóm/sao băng Trung thu, kim tuyến sao Quốc khánh,
 * tự chuyển FULL (25 s) -> CALM, giới hạn số hạt & FPS, giảm alpha qua vùng đọc chữ
 * và chặn tâm nổ pháo hoa trong vùng chữ của thẻ hero.
 *
 * Lộ bộ đệm trạng thái chỉ-đọc (FloatBuffer/IntBuffer asReadOnlyBuffer) và getter theo chỉ số
 * để HolidayFxView (Android) và công cụ vẽ thử Java2D đọc trực tiếp mà không phụ thuộc android.*.
 */
public class HolidayFxLogic {

    // ===== Hằng giới hạn chế độ FULL / CALM =====
    public static final int MAX_PARTICLES_FULL = 140;
    public static final int MAX_PARTICLES_CALM = 45;
    public static final int CAPACITY = MAX_PARTICLES_FULL;

    /** Giới hạn FPS: FULL <= 24 fps (delay >= 42 ms), CALM <= 15 fps (delay >= 67 ms). */
    public static final int MAX_FPS_FULL = 24;
    public static final int MAX_FPS_CALM = 15;
    public static final int FRAME_DELAY_FULL_MS = 42;
    public static final int FRAME_DELAY_CALM_MS = 67;

    /** Thời lượng chế độ chào FULL trước khi tự chuyển sang CALM (25 giây chính xác). */
    public static final float FULL_DURATION_SEC = 25.0f;
    private static final long FULL_DURATION_US = 25000000L;

    /** Giới hạn dt tối đa 100 ms để không nhảy hạt khi màn bị dừng tạm. */
    public static final int MAX_DT_MS = 100;
    public static final float MAX_DT_SEC = 0.100f;

    /** Chu kỳ pháo hoa ở chế độ CALM: mỗi 20–40 giây một quả nhỏ. */
    public static final float CALM_FW_MIN_SEC = 20.0f;
    public static final float CALM_FW_MAX_SEC = 40.0f;

    /** Trần alpha khi hạt đi qua vùng chữ hero (<= 45%) và thẻ phải lịch/nhạc (<= 30%). */
    public static final float HERO_ALPHA_CAP = 0.45f;
    public static final float RIGHT_ALPHA_CAP = 0.30f;

    // ===== Loại hạt (KIND_*) =====
    public static final int KIND_NONE = 0;
    public static final int KIND_SNOW = 1;          // Noel: layer 0=xa, 1=vừa, 2=bông 6 cánh gần
    public static final int KIND_ROCKET = 2;        // Tết / Quốc khánh: tên lửa pháo hoa bay lên
    public static final int KIND_SPARK = 3;         // Tết / Quốc khánh: tia & tàn pháo hoa
    public static final int KIND_MAI_PETAL = 4;     // Tết: cánh hoa mai vàng
    public static final int KIND_DAO_PETAL = 5;     // Tết: cánh hoa đào hồng
    public static final int KIND_LANTERN = 6;       // Trung thu: đèn hoa đăng / đèn trời bay lên
    public static final int KIND_FIREFLY = 7;       // Trung thu: đom đóm lượn phát sáng
    public static final int KIND_STAR = 8;          // Trung thu: sao lấp lánh
    public static final int KIND_SHOOTING_STAR = 9; // Trung thu: sao băng vụt ngang
    public static final int KIND_GOLD_STAR = 10;    // Quốc khánh / 30/4: kim tuyến sao vàng 5 cánh
    public static final int KIND_CONFETTI = 11;     // Tết Dương / Sinh nhật: kim tuyến & pháo giấy xoay lật 3D
    public static final int KIND_ROSE_PETAL = 12;   // 8/3, 20/10, Cưới, 20/11: cánh hoa hồng / cánh hoa rơi
    public static final int KIND_LAC_BIRD = 13;     // Giỗ Tổ: chim Lạc bay ngang
    public static final int KIND_BALLOON = 14;      // 1/6, Sinh nhật: bóng bay bay lên
    public static final int KIND_BUBBLE = 15;       // 1/6: bong bóng xà phòng
    public static final int KIND_LOTUS_LANTERN = 16;// Vu Lan: hoa đăng hoa sen trôi ngang
    public static final int KIND_LOTUS_PETAL = 17;  // Vu Lan: cánh sen rơi dịu
    public static final int KIND_PAPER_PLANE = 18;  // 20/11: máy bay giấy bay ngang
    public static final int KIND_HEART = 19;        // Kỷ niệm cưới: tim bay lên

    // ===== Kiểu nổ pháo hoa =====
    public static final int BURST_ROUND = 0;        // Nổ tròn hoa cúc
    public static final int BURST_WILLOW = 1;       // Liễu rủ buông dài
    public static final int BURST_DOUBLE = 2;       // Hai tầng đồng tâm
    public static final int BURST_HEART = 3;        // Kỷ niệm cưới (FULL): nổ hình trái tim

    /** Vòng sáng chớp tâm nổ pháo hoa (tối đa 4 vòng cùng lúc, 0 cấp phát). */
    public static final int MAX_FLASHES = 4;

    private static final float TWO_PI = (float) (Math.PI * 2.0);
    private static final float EDGE_MARGIN = 64f;

    // ===== Mảng trạng thái nguyên thuỷ (package-private để HolidayFxView đọc 0-alloc) =====
    final int[] pKind = new int[CAPACITY];
    final int[] pLayer = new int[CAPACITY];
    final int[] pColor = new int[CAPACITY];
    final float[] pX = new float[CAPACITY];
    final float[] pY = new float[CAPACITY];
    final float[] pPrevX = new float[CAPACITY];
    final float[] pPrevY = new float[CAPACITY];
    final float[] pVx = new float[CAPACITY];
    final float[] pVy = new float[CAPACITY];
    final float[] pSize = new float[CAPACITY];
    final float[] pAngle = new float[CAPACITY];
    final float[] pSpin = new float[CAPACITY];
    final float[] pPhase = new float[CAPACITY];
    final float[] pFreq = new float[CAPACITY];
    final float[] pAmp = new float[CAPACITY];
    final float[] pBaseAlpha = new float[CAPACITY];
    final float[] pAlpha = new float[CAPACITY];      // alpha hiệu dụng đã giảm theo vùng hero/right
    final float[] pLife = new float[CAPACITY];
    final float[] pMaxLife = new float[CAPACITY];
    final float[] pDrag = new float[CAPACITY];
    final float[] pGravity = new float[CAPACITY];
    final float[] pTargetX = new float[CAPACITY];    // dùng cho rocket: toạ độ nổ đích
    final float[] pTargetY = new float[CAPACITY];
    final int[] pBurstStyle = new int[CAPACITY];     // kiểu nổ (ROUND/WILLOW/DOUBLE)
    final float[] pFlip = new float[CAPACITY];       // cos(phase) lật 3D cho sao/cánh hoa

    // Bộ đệm chỉ-đọc bọc trực tiếp mảng nguyên thuỷ (0 bản sao, 0 cấp phát sau khởi tạo)
    private final IntBuffer roKind = IntBuffer.wrap(pKind).asReadOnlyBuffer();
    private final IntBuffer roLayer = IntBuffer.wrap(pLayer).asReadOnlyBuffer();
    private final IntBuffer roColor = IntBuffer.wrap(pColor).asReadOnlyBuffer();
    private final FloatBuffer roX = FloatBuffer.wrap(pX).asReadOnlyBuffer();
    private final FloatBuffer roY = FloatBuffer.wrap(pY).asReadOnlyBuffer();
    private final FloatBuffer roPrevX = FloatBuffer.wrap(pPrevX).asReadOnlyBuffer();
    private final FloatBuffer roPrevY = FloatBuffer.wrap(pPrevY).asReadOnlyBuffer();
    private final FloatBuffer roSize = FloatBuffer.wrap(pSize).asReadOnlyBuffer();
    private final FloatBuffer roAngle = FloatBuffer.wrap(pAngle).asReadOnlyBuffer();
    private final FloatBuffer roAlpha = FloatBuffer.wrap(pAlpha).asReadOnlyBuffer();
    private final FloatBuffer roLife = FloatBuffer.wrap(pLife).asReadOnlyBuffer();
    private final FloatBuffer roMaxLife = FloatBuffer.wrap(pMaxLife).asReadOnlyBuffer();
    private final FloatBuffer roFlip = FloatBuffer.wrap(pFlip).asReadOnlyBuffer();

    // Vòng chớp tâm nổ pháo hoa (chỉ-đọc ngoài gói)
    final float[] flashX = new float[MAX_FLASHES];
    final float[] flashY = new float[MAX_FLASHES];
    final float[] flashRadius = new float[MAX_FLASHES];
    final float[] flashAlpha = new float[MAX_FLASHES];
    final int[] flashColor = new int[MAX_FLASHES];
    final float[] flashLife = new float[MAX_FLASHES];
    final float[] flashMaxLife = new float[MAX_FLASHES];
    private int flashCursor = 0;

    private final FloatBuffer roFlashX = FloatBuffer.wrap(flashX).asReadOnlyBuffer();
    private final FloatBuffer roFlashY = FloatBuffer.wrap(flashY).asReadOnlyBuffer();
    private final FloatBuffer roFlashRadius = FloatBuffer.wrap(flashRadius).asReadOnlyBuffer();
    private final FloatBuffer roFlashAlpha = FloatBuffer.wrap(flashAlpha).asReadOnlyBuffer();
    private final IntBuffer roFlashColor = IntBuffer.wrap(flashColor).asReadOnlyBuffer();

    // Bảng màu Tết (đêm / ngày đậm hơn trên thẻ trắng)
    private static final int[] TET_NIGHT_COLS = {
        0xFFFFD84D, // vàng mai rực
        0xFFFF4655, // đỏ pháo sáng
        0xFFFF7EB6, // hồng đào tươi
        0xFFFFB833  // vàng cam ấm
    };
    private static final int[] TET_DAY_COLS = {
        0xFFD48900, // vàng đậm
        0xFFC91C2B, // đỏ son đậm
        0xFFC72B6E, // hồng sen đậm
        0xFFCC5B00  // cam đất đậm
    };

    // Bảng màu Quốc khánh (đỏ cờ & vàng sao)
    private static final int[] QK_NIGHT_COLS = {
        0xFFFF3636, // đỏ rực
        0xFFFFDF3B, // vàng sao sáng
        0xFFFF5247, // đỏ cam tươi
        0xFFFFC629  // vàng ấm
    };
    private static final int[] QK_DAY_COLS = {
        0xFFC6161C, // đỏ cờ đậm
        0xFFC98A00, // vàng đồng đậm
        0xFFA8141A, // đỏ thẫm
        0xFFB57000  // vàng đất đậm
    };

    // Bảng màu đèn trời Trung thu
    private static final int[] TT_LANTERN_NIGHT = {0xFFFFA534, 0xFFFF822E, 0xFFFFC44D};
    private static final int[] TT_LANTERN_DAY = {0xFFD46A08, 0xFFC24614, 0xFFC98A00};

    // Bảng màu pháo hoa Tết Dương lịch (nhiều màu rực rỡ)
    private static final int[] NY_NIGHT_COLS = {
        0xFF5CD6FF, 0xFFFFDF4D, 0xFFFF72B6, 0xFF5AE8B2, 0xFFC49BFF
    };
    private static final int[] NY_DAY_COLS = {
        0xFF0B6E99, 0xFFC98A00, 0xFFC72B6E, 0xFF158A63, 0xFF6B3FA0
    };

    // Bảng màu pháo hoa trái tim kỷ niệm cưới (FULL)
    private static final int[] WED_FW_NIGHT = {0xFFFF72A8, 0xFFFF9EC8, 0xFFFFDF73};
    private static final int[] WED_FW_DAY = {0xFFC72462, 0xFFD94A84, 0xFFC98A00};

    // Bảng màu kim tuyến & bóng bay (4 màu khớp 4 sprite dựng sẵn)
    private static final int[] CONFETTI_NIGHT = {0xFF5CD6FF, 0xFFFFDF4D, 0xFFFF7EB6, 0xFF5AE8B2};
    private static final int[] CONFETTI_DAY = {0xFF0B6E99, 0xFFD48900, 0xFFC72B6E, 0xFF158A63};
    private static final int[] BALLOON_NIGHT = {0xFFFF7EB6, 0xFFFFC542, 0xFF4EE3C1, 0xFF66C2FF};
    private static final int[] BALLOON_DAY = {0xFFD93B78, 0xFFE07A00, 0xFF0D8A70, 0xFF2274C7};

    // Bảng màu cánh hoa hồng phân biệt rõ 8/3 vs 20/10 vs Cưới vs 20/11
    private static final int[] ROSE_83_NIGHT = {0xFFFF6CA8, 0xFFFF96C4, 0xFFE83E84};
    private static final int[] ROSE_83_DAY = {0xFFC7246A, 0xFFE0488C, 0xFFA31854};
    private static final int[] ROSE_2010_NIGHT = {0xFFC49BFF, 0xFFDFBFFF, 0xFF9A66E6};
    private static final int[] ROSE_2010_DAY = {0xFF6B3FA0, 0xFF8B58C4, 0xFF53288A};
    private static final int[] ROSE_WED_NIGHT = {0xFFFF88B8, 0xFFFFB8D6, 0xFFF25C92};
    private static final int[] ROSE_WED_DAY = {0xFFD13A75, 0xFFE36B9B, 0xFFA82058};
    private static final int[] FLOWER_2011_NIGHT = {0xFFFFD866, 0xFFFF9AC0, 0xFF7AD2FF};
    private static final int[] FLOWER_2011_DAY = {0xFFD48900, 0xFFD13A75, 0xFF1765A3};

    // ===== Trạng thái phiên mô phỏng =====
    private final Random rng;
    private int holiday = HolidayTheme.NONE;
    private boolean day = false;
    private float width = 1920f;
    private float height = 720f;

    // Khung neo (hero, avatar, right) và vùng cấm nổ pháo hoa (vùng chữ hero)
    private float heroL, heroT, heroR, heroB;
    private boolean hasHero;
    private float avatarL, avatarT, avatarR, avatarB;
    private boolean hasAvatar;
    private float rightL, rightT, rightR, rightB;
    private boolean hasRight;
    private float forbidL, forbidT, forbidR, forbidB;
    private boolean hasForbid;

    private boolean running = false;
    private boolean fullMode = false;
    private long fullElapsedUs = 0L;
    private float simTimeSec = 0f;
    private int activeCount = 0;

    // Gió & cơn gió giật cho Giáng sinh
    private float windBase = 14f;
    private float windCurrent = 14f;
    private float gustTimer = 4.5f;
    private float gustElapsed = 0f;
    private float gustDuration = 0f;
    private float gustPeak = 0f;

    // Lịch bắn pháo hoa (Tết / Quốc khánh) & sao băng (Trung thu)
    private float fwTimer = 0.25f;
    private int fwPatternSeq = 0;
    private float lastScheduledCalmFwInterval = 0f;
    private float meteorTimer = 2.0f;

    // Thống kê phục vụ kiểm chứng (test)
    private int recycledCount = 0;
    private int totalBursts = 0;
    private float lastBurstX = -1f;
    private float lastBurstY = -1f;
    private int burstCenterRecordCount = 0;
    private final float[] recentBurstX = new float[64];
    private final float[] recentBurstY = new float[64];

    public HolidayFxLogic() {
        this(20261225L);
    }

    public HolidayFxLogic(long seed) {
        this.rng = new Random(seed);
    }

    public void resetSeed(long seed) {
        this.rng.setSeed(seed);
    }

    // ===== Cấu hình =====

    public void setViewport(float width, float height) {
        if (Float.isNaN(width) || Float.isInfinite(width) || width <= 0f) return;
        if (Float.isNaN(height) || Float.isInfinite(height) || height <= 0f) return;
        this.width = width;
        this.height = height;
    }

    public float getWidth() { return width; }
    public float getHeight() { return height; }

    public void setHoliday(int id, boolean day) {
        int next = HolidayTheme.isHoliday(id) ? id : HolidayTheme.NONE;
        boolean holidayChanged = (this.holiday != next);
        boolean dayChanged = (this.day != day);
        this.holiday = next;
        this.day = day;

        if (this.holiday == HolidayTheme.NONE) {
            stop();
            return;
        }
        if (holidayChanged) {
            clearAllParticles();
            if (running) {
                seedInitialScene();
            }
        } else if (dayChanged && running) {
            recolorActiveParticles();
        }
    }

    public int getHoliday() { return holiday; }
    public boolean isDay() { return day; }

    /** Đặt khung neo hero, avatar, right (toạ độ trong stage). Truyền all-zero hoặc R<=L để bỏ trống. */
    public void setAnchors(
            float heroLeft, float heroTop, float heroRight, float heroBottom,
            float avatarLeft, float avatarTop, float avatarRight, float avatarBottom,
            float rightLeft, float rightTop, float rightRight, float rightBottom) {
        hasHero = validRect(heroLeft, heroTop, heroRight, heroBottom);
        if (hasHero) {
            heroL = heroLeft; heroT = heroTop; heroR = heroRight; heroB = heroBottom;
        } else {
            heroL = heroT = heroR = heroB = 0f;
        }

        hasAvatar = validRect(avatarLeft, avatarTop, avatarRight, avatarBottom);
        if (hasAvatar) {
            avatarL = avatarLeft; avatarT = avatarTop; avatarR = avatarRight; avatarB = avatarBottom;
        } else {
            avatarL = avatarT = avatarR = avatarB = 0f;
        }

        hasRight = validRect(rightLeft, rightTop, rightRight, rightBottom);
        if (hasRight) {
            rightL = rightLeft; rightT = rightTop; rightR = rightRight; rightB = rightBottom;
        } else {
            rightL = rightT = rightR = rightB = 0f;
        }

        recomputeForbiddenZone();
        refreshAllAlphas();
    }

    private static boolean validRect(float l, float t, float r, float b) {
        return !Float.isNaN(l) && !Float.isNaN(t) && !Float.isNaN(r) && !Float.isNaN(b)
                && !Float.isInfinite(l) && !Float.isInfinite(t) && !Float.isInfinite(r) && !Float.isInfinite(b)
                && r > l && b > t;
    }

    /**
     * Tính vùng chữ cấm nổ pháo hoa trong hero:
     * - Có hero & avatar nằm trong hero: phần còn lại của hero (chứa đồng hồ & lời chào), không tính ô avatar.
     * - Chỉ có hero (không avatar): toàn bộ khung hero.
     */
    private void recomputeForbiddenZone() {
        if (!hasHero) {
            hasForbid = false;
            forbidL = forbidT = forbidR = forbidB = 0f;
            return;
        }
        forbidL = heroL;
        forbidT = heroT;
        forbidR = heroR;
        forbidB = heroB;
        hasForbid = true;

        if (hasAvatar) {
            float heroCx = (heroL + heroR) * 0.5f;
            float avCx = (avatarL + avatarR) * 0.5f;
            boolean avInsideHero = avatarR > heroL && avatarL < heroR && avatarB > heroT && avatarT < heroB;
            if (avInsideHero) {
                if (avCx <= heroCx) {
                    // Avatar bên trái (bố cục HomeActivity) -> vùng chữ từ mép phải avatar tới mép phải hero
                    float nl = Math.max(heroL, avatarR - 8f);
                    if (nl < heroR - 16f) {
                        forbidL = nl;
                    }
                } else {
                    // Avatar bên phải -> vùng chữ từ mép trái hero tới mép trái avatar
                    float nr = Math.min(heroR, avatarL + 8f);
                    if (nr > heroL + 16f) {
                        forbidR = nr;
                    }
                }
            }
        }
    }

    public boolean isInHeroTextZone(float x, float y) {
        return hasForbid && x >= forbidL && x <= forbidR && y >= forbidT && y <= forbidB;
    }

    public boolean isInHero(float x, float y) {
        return hasHero && x >= heroL && x <= heroR && y >= heroT && y <= heroB;
    }

    public boolean isInRight(float x, float y) {
        return hasRight && x >= rightL && x <= rightR && y >= rightT && y <= rightB;
    }

    private boolean isInAvatar(float x, float y) {
        return hasAvatar && x >= avatarL && x <= avatarR && y >= avatarT && y <= avatarB;
    }

    public void getHeroTextZone(float[] out4) {
        if (out4 == null || out4.length < 4) return;
        out4[0] = forbidL;
        out4[1] = forbidT;
        out4[2] = forbidR;
        out4[3] = forbidB;
    }

    // ===== Điều khiển chạy / dừng / phát lại FULL =====

    public void start(boolean full) {
        if (!HolidayTheme.isHoliday(holiday)) {
            stop();
            return;
        }
        running = true;
        fullMode = full;
        fullElapsedUs = 0L;
        clearAllParticles();
        seedInitialScene();
    }

    public void stop() {
        running = false;
        fullMode = false;
        fullElapsedUs = 0L;
        clearAllParticles();
    }

    /** Phát lại chế độ FULL 25 giây (chạm logo hoặc xem thử), kèm đợt bùng nổ ngay lập tức. */
    public void burst() {
        if (!HolidayTheme.isHoliday(holiday)) return;
        boolean wasRunning = running;
        running = true;
        fullMode = true;
        fullElapsedUs = 0L;

        if (!wasRunning || activeCount == 0) {
            clearAllParticles();
            seedInitialScene();
        } else {
            topUpAmbientForCurrentMode(false);
        }

        // Phản hồi tức thì theo từng dịp lễ
        if (hasFullFireworks(holiday)) {
            launchFireworkRocket(true);
            fwTimer = randRange(0.75f, 1.35f);
        } else if (holiday == HolidayTheme.NOEL) {
            gustElapsed = 0f;
            gustDuration = randRange(2.8f, 4.0f);
            gustPeak = (rng.nextBoolean() ? 1f : -1f) * randRange(90f, 130f);
            gustTimer = randRange(6.0f, 11.0f);
        } else if (holiday == HolidayTheme.TRUNGTHU) {
            spawnShootingStar();
            meteorTimer = randRange(6.0f, 11.0f);
        } else if (holiday == HolidayTheme.GIO_TO) {
            for (int k = 0; k < 2; k++) spawnLacBird(false);
        } else if (holiday == HolidayTheme.VU_LAN) {
            spawnLotusLantern(false);
        } else if (holiday == HolidayTheme.NHA_GIAO) {
            for (int k = 0; k < 2; k++) spawnPaperPlane(false);
        } else if (holiday == HolidayTheme.BIRTHDAY) {
            for (int k = 0; k < 14; k++) {
                if (spawnConfetti(false) < 0) break;
            }
            for (int k = 0; k < 3; k++) {
                if (spawnBalloon(false) < 0) break;
            }
        } else if (holiday == HolidayTheme.THIEU_NHI) {
            for (int k = 0; k < 6; k++) {
                if (spawnBubble(false) < 0) break;
            }
            for (int k = 0; k < 2; k++) {
                if (spawnBalloon(false) < 0) break;
            }
        } else if (holiday == HolidayTheme.PHU_NU_83 || holiday == HolidayTheme.PHU_NU_20_10) {
            int layer = (holiday == HolidayTheme.PHU_NU_20_10) ? 1 : 0;
            for (int k = 0; k < 8; k++) {
                if (spawnRosePetal(layer, false) < 0) break;
            }
        }
    }

    /** Dịp có pháo hoa ở mức FULL (KHÔNG có cho Giỗ Tổ và Vu Lan). */
    public static boolean hasFullFireworks(int holidayId) {
        return holidayId == HolidayTheme.TET
                || holidayId == HolidayTheme.QUOCKHANH
                || holidayId == HolidayTheme.TET_DUONG
                || holidayId == HolidayTheme.LE_30_4
                || holidayId == HolidayTheme.WEDDING;
    }

    /** Dịp tiếp tục bắn pháo hoa thưa 20–40 s ở mức CALM (Wedding chỉ pháo hoa tim ở FULL). */
    public static boolean hasCalmFireworks(int holidayId) {
        return holidayId == HolidayTheme.TET
                || holidayId == HolidayTheme.QUOCKHANH
                || holidayId == HolidayTheme.TET_DUONG
                || holidayId == HolidayTheme.LE_30_4;
    }

    public boolean isRunning() { return running && HolidayTheme.isHoliday(holiday); }
    public boolean isFullMode() { return running && fullMode; }
    public float getFullElapsedSec() { return fullElapsedUs / 1000000.0f; }
    public int getActiveCount() { return activeCount; }
    public int getCapacity() { return CAPACITY; }
    public int getRecycledCount() { return recycledCount; }
    public int getTotalBursts() { return totalBursts; }
    public float getLastBurstX() { return lastBurstX; }
    public float getLastBurstY() { return lastBurstY; }
    public float getLastScheduledCalmFwInterval() { return lastScheduledCalmFwInterval; }
    public int getBurstCenterRecordCount() { return burstCenterRecordCount; }
    public float getRecordedBurstX(int idx) { return recentBurstX[idx]; }
    public float getRecordedBurstY(int idx) { return recentBurstY[idx]; }

    public int currentMaxParticles() {
        return fullMode ? MAX_PARTICLES_FULL : MAX_PARTICLES_CALM;
    }

    public int currentFrameDelayMs() {
        return frameDelayMs(fullMode);
    }

    public static int frameDelayMs(boolean full) {
        return full ? FRAME_DELAY_FULL_MS : FRAME_DELAY_CALM_MS;
    }

    public static int maxParticlesForMode(boolean full) {
        return full ? MAX_PARTICLES_FULL : MAX_PARTICLES_CALM;
    }

    // ===== Bước cập nhật thời gian thực (0 cấp phát) =====

    /** Bước cập nhật theo mili-giây, tự kẹp trong [0, 100] ms. */
    public void stepMillis(long dtMs) {
        if (dtMs <= 0L) return;
        long clamped = dtMs > MAX_DT_MS ? MAX_DT_MS : dtMs;
        step(clamped / 1000.0f);
    }

    /** Bước cập nhật theo giây, tự kẹp dt <= 0.100 s (100 ms) và lọc NaN/âm. */
    public void step(float dtSec) {
        if (!running || !HolidayTheme.isHoliday(holiday)) return;
        if (Float.isNaN(dtSec) || Float.isInfinite(dtSec) || dtSec <= 0f) return;
        float dt = dtSec > MAX_DT_SEC ? MAX_DT_SEC : dtSec;

        simTimeSec += dt;

        // Kiểm tra mốc 25 s chính xác bằng micro-giây để chuyển FULL -> CALM
        if (fullMode) {
            long addUs = Math.round(dt * 1000000.0);
            if (addUs < 1L) addUs = 1L;
            fullElapsedUs += addUs;
            if (fullElapsedUs >= FULL_DURATION_US) {
                transitionToCalm();
            }
        }

        // Cập nhật vòng chớp nổ pháo hoa
        updateFlashes(dt);

        // Cập nhật bộ điều phối theo từng dịp lễ
        switch (holiday) {
            case HolidayTheme.NOEL:
                updateNoelWind(dt);
                break;
            case HolidayTheme.TET:
            case HolidayTheme.QUOCKHANH:
            case HolidayTheme.TET_DUONG:
            case HolidayTheme.LE_30_4:
            case HolidayTheme.WEDDING:
                updateFireworkScheduler(dt);
                break;
            case HolidayTheme.TRUNGTHU:
                updateTrungThuScheduler(dt);
                break;
            default:
                break;
        }

        // Cập nhật toàn bộ hạt đang sống
        updateParticles(dt);

        // Bổ sung hạt nền nếu thấp hơn ngưỡng mục tiêu của chế độ hiện tại
        topUpAmbientForCurrentMode(false);
    }

    private void transitionToCalm() {
        fullMode = false;
        // Đặt lại lịch pháo hoa về chu kỳ CALM 20–40 s (Wedding dừng bắn khi sang CALM)
        if (hasCalmFireworks(holiday)) {
            fwTimer = nextCalmFireworkInterval();
        } else if (holiday == HolidayTheme.WEDDING) {
            fwTimer = 9999f;
        } else if (holiday == HolidayTheme.TRUNGTHU) {
            meteorTimer = randRange(16.0f, 28.0f);
        }
        // Bảo đảm số hạt đang hoạt động không bao giờ vượt trần CALM (45)
        trimToLimit(MAX_PARTICLES_CALM);
        refreshAllAlphas();
    }

    private float nextCalmFireworkInterval() {
        float iv = randRange(CALM_FW_MIN_SEC, CALM_FW_MAX_SEC);
        lastScheduledCalmFwInterval = iv;
        return iv;
    }

    /** Tắt bớt hạt mờ nhất / phụ nhất để tổng activeCount <= limit ngay lập tức. */
    private void trimToLimit(int limit) {
        if (activeCount <= limit) return;

        // Ưu tiên giữ cân đối: loại trước các hạt có alpha thấp nhất hoặc đời còn ngắn nhất
        while (activeCount > limit) {
            int victim = -1;
            float worstScore = Float.MAX_VALUE;
            for (int i = 0; i < CAPACITY; i++) {
                if (pKind[i] == KIND_NONE) continue;
                float score = pAlpha[i];
                if (pKind[i] == KIND_SPARK || pKind[i] == KIND_ROCKET) {
                    // Tia pháo hoa cũ nhường chỗ cho nền CALM êm dịu
                    score *= 0.45f;
                } else if (pKind[i] == KIND_SNOW && pLayer[i] == 0) {
                    score *= 0.85f;
                }
                if (score < worstScore) {
                    worstScore = score;
                    victim = i;
                }
            }
            if (victim < 0) break;
            deactivateSlot(victim);
        }
    }

    // ===== Khởi tạo & dọn dẹp =====

    private void clearAllParticles() {
        for (int i = 0; i < CAPACITY; i++) {
            pKind[i] = KIND_NONE;
            pLayer[i] = 0;
            pColor[i] = 0;
            pX[i] = 0f;
            pY[i] = 0f;
            pPrevX[i] = 0f;
            pPrevY[i] = 0f;
            pVx[i] = 0f;
            pVy[i] = 0f;
            pSize[i] = 0f;
            pAngle[i] = 0f;
            pSpin[i] = 0f;
            pPhase[i] = 0f;
            pFreq[i] = 0f;
            pAmp[i] = 0f;
            pBaseAlpha[i] = 0f;
            pAlpha[i] = 0f;
            pLife[i] = 0f;
            pMaxLife[i] = 0f;
            pDrag[i] = 0f;
            pGravity[i] = 0f;
            pTargetX[i] = 0f;
            pTargetY[i] = 0f;
            pBurstStyle[i] = 0;
            pFlip[i] = 1f;
        }
        for (int i = 0; i < MAX_FLASHES; i++) {
            flashLife[i] = 0f;
            flashAlpha[i] = 0f;
        }
        activeCount = 0;
    }

    private void seedInitialScene() {
        windBase = randRange(10f, 22f);
        windCurrent = windBase;
        gustDuration = 0f;
        gustElapsed = 0f;
        gustTimer = fullMode ? randRange(3.5f, 7.0f) : randRange(10.0f, 18.0f);

        if (hasCalmFireworks(holiday)) {
            fwTimer = fullMode ? 0.15f : nextCalmFireworkInterval();
        } else if (holiday == HolidayTheme.WEDDING) {
            fwTimer = fullMode ? 0.35f : 9999f;
        } else if (holiday == HolidayTheme.TRUNGTHU) {
            meteorTimer = fullMode ? randRange(1.6f, 3.2f) : randRange(14.0f, 26.0f);
        }

        topUpAmbientForCurrentMode(true);
    }

    /** Bổ sung hạt nền (initialScatter=true trải khắp màn lúc mới bật; false thả từ mép). */
    private void topUpAmbientForCurrentMode(boolean initialScatter) {
        int limit = currentMaxParticles();
        if (activeCount >= limit) return;

        switch (holiday) {
            case HolidayTheme.NOEL: {
                int targetFar = fullMode ? 64 : 22;
                int targetMid = fullMode ? 42 : 14;
                int targetNear = fullMode ? 14 : 6;
                int cFar = countKindLayer(KIND_SNOW, 0);
                int cMid = countKindLayer(KIND_SNOW, 1);
                int cNear = countKindLayer(KIND_SNOW, 2);
                while (cFar < targetFar && activeCount < limit) {
                    if (spawnSnow(0, initialScatter) < 0) break;
                    cFar++;
                }
                while (cMid < targetMid && activeCount < limit) {
                    if (spawnSnow(1, initialScatter) < 0) break;
                    cMid++;
                }
                while (cNear < targetNear && activeCount < limit) {
                    if (spawnSnow(2, initialScatter) < 0) break;
                    cNear++;
                }
                break;
            }
            case HolidayTheme.TET: {
                int targetMai = fullMode ? 22 : 9;
                int targetDao = fullMode ? 16 : 7;
                int cMai = countKind(KIND_MAI_PETAL);
                int cDao = countKind(KIND_DAO_PETAL);
                while (cMai < targetMai && activeCount < limit) {
                    if (spawnTetPetal(KIND_MAI_PETAL, initialScatter) < 0) break;
                    cMai++;
                }
                while (cDao < targetDao && activeCount < limit) {
                    if (spawnTetPetal(KIND_DAO_PETAL, initialScatter) < 0) break;
                    cDao++;
                }
                break;
            }
            case HolidayTheme.TRUNGTHU: {
                int targetLantern = fullMode ? 16 : 7;
                int targetFirefly = fullMode ? 42 : 16;
                int targetStar = fullMode ? 38 : 17;
                int cL = countKind(KIND_LANTERN);
                int cF = countKind(KIND_FIREFLY);
                int cS = countKind(KIND_STAR);
                while (cL < targetLantern && activeCount < limit) {
                    if (spawnLantern(initialScatter) < 0) break;
                    cL++;
                }
                while (cF < targetFirefly && activeCount < limit) {
                    if (spawnFirefly(initialScatter) < 0) break;
                    cF++;
                }
                while (cS < targetStar && activeCount < limit) {
                    if (spawnStar() < 0) break;
                    cS++;
                }
                break;
            }
            case HolidayTheme.QUOCKHANH:
            case HolidayTheme.LE_30_4: {
                int targetStars = fullMode ? 40 : 16;
                int cG = countKind(KIND_GOLD_STAR);
                while (cG < targetStars && activeCount < limit) {
                    if (spawnGoldStarConfetti(initialScatter) < 0) break;
                    cG++;
                }
                break;
            }
            case HolidayTheme.TET_DUONG: {
                int targetConf = fullMode ? 44 : 18;
                int cC = countKind(KIND_CONFETTI);
                while (cC < targetConf && activeCount < limit) {
                    if (spawnConfetti(initialScatter) < 0) break;
                    cC++;
                }
                break;
            }
            case HolidayTheme.PHU_NU_83: {
                int targetRose = fullMode ? 58 : 24;
                int cR = countKind(KIND_ROSE_PETAL);
                while (cR < targetRose && activeCount < limit) {
                    if (spawnRosePetal(0, initialScatter) < 0) break;
                    cR++;
                }
                break;
            }
            case HolidayTheme.PHU_NU_20_10: {
                int targetRose = fullMode ? 58 : 24;
                int cR = countKind(KIND_ROSE_PETAL);
                while (cR < targetRose && activeCount < limit) {
                    if (spawnRosePetal(1, initialScatter) < 0) break;
                    cR++;
                }
                break;
            }
            case HolidayTheme.GIO_TO: {
                int targetBirds = fullMode ? 14 : 6;
                int targetStars = fullMode ? 26 : 12;
                int cB = countKind(KIND_LAC_BIRD);
                int cS = countKind(KIND_STAR);
                while (cB < targetBirds && activeCount < limit) {
                    if (spawnLacBird(initialScatter) < 0) break;
                    cB++;
                }
                while (cS < targetStars && activeCount < limit) {
                    if (spawnStar() < 0) break;
                    cS++;
                }
                break;
            }
            case HolidayTheme.THIEU_NHI: {
                int targetBalloons = fullMode ? 18 : 8;
                int targetBubbles = fullMode ? 42 : 18;
                int cBal = countKind(KIND_BALLOON);
                int cBub = countKind(KIND_BUBBLE);
                while (cBal < targetBalloons && activeCount < limit) {
                    if (spawnBalloon(initialScatter) < 0) break;
                    cBal++;
                }
                while (cBub < targetBubbles && activeCount < limit) {
                    if (spawnBubble(initialScatter) < 0) break;
                    cBub++;
                }
                break;
            }
            case HolidayTheme.VU_LAN: {
                int targetLanterns = fullMode ? 12 : 5;
                int targetPetals = fullMode ? 36 : 16;
                int cL = countKind(KIND_LOTUS_LANTERN);
                int cP = countKind(KIND_LOTUS_PETAL);
                while (cL < targetLanterns && activeCount < limit) {
                    if (spawnLotusLantern(initialScatter) < 0) break;
                    cL++;
                }
                while (cP < targetPetals && activeCount < limit) {
                    if (spawnLotusPetal(initialScatter) < 0) break;
                    cP++;
                }
                break;
            }
            case HolidayTheme.NHA_GIAO: {
                int targetPlanes = fullMode ? 12 : 5;
                int targetFlowers = fullMode ? 38 : 16;
                int cPl = countKind(KIND_PAPER_PLANE);
                int cFl = countKind(KIND_ROSE_PETAL);
                while (cPl < targetPlanes && activeCount < limit) {
                    if (spawnPaperPlane(initialScatter) < 0) break;
                    cPl++;
                }
                while (cFl < targetFlowers && activeCount < limit) {
                    if (spawnRosePetal(3, initialScatter) < 0) break;
                    cFl++;
                }
                break;
            }
            case HolidayTheme.BIRTHDAY: {
                int targetBalloons = fullMode ? 20 : 8;
                int targetConf = fullMode ? 54 : 22;
                int cBal = countKind(KIND_BALLOON);
                int cC = countKind(KIND_CONFETTI);
                while (cBal < targetBalloons && activeCount < limit) {
                    if (spawnBalloon(initialScatter) < 0) break;
                    cBal++;
                }
                while (cC < targetConf && activeCount < limit) {
                    if (spawnConfetti(initialScatter) < 0) break;
                    cC++;
                }
                break;
            }
            case HolidayTheme.WEDDING: {
                int targetHearts = fullMode ? 22 : 10;
                int targetPetals = fullMode ? 26 : 14;
                int cH = countKind(KIND_HEART);
                int cR = countKind(KIND_ROSE_PETAL);
                while (cH < targetHearts && activeCount < limit) {
                    if (spawnHeart(initialScatter) < 0) break;
                    cH++;
                }
                while (cR < targetPetals && activeCount < limit) {
                    if (spawnRosePetal(2, initialScatter) < 0) break;
                    cR++;
                }
                break;
            }
            default:
                break;
        }
    }

    private int countKind(int kind) {
        int n = 0;
        for (int i = 0; i < CAPACITY; i++) {
            if (pKind[i] == kind) n++;
        }
        return n;
    }

    private int countKindLayer(int kind, int layer) {
        int n = 0;
        for (int i = 0; i < CAPACITY; i++) {
            if (pKind[i] == kind && pLayer[i] == layer) n++;
        }
        return n;
    }

    private int allocSlot() {
        int limit = currentMaxParticles();
        if (activeCount >= limit) return -1;
        for (int i = 0; i < CAPACITY; i++) {
            if (pKind[i] == KIND_NONE) {
                activeCount++;
                return i;
            }
        }
        return -1;
    }

    private void deactivateSlot(int i) {
        if (pKind[i] != KIND_NONE) {
            pKind[i] = KIND_NONE;
            pAlpha[i] = 0f;
            pLife[i] = 0f;
            activeCount--;
            if (activeCount < 0) activeCount = 0;
        }
    }

    // ===== Sinh hạt theo từng dịp lễ =====

    private int spawnSnow(int layer, boolean scatter) {
        int i = allocSlot();
        if (i < 0) return -1;
        initSnowSlot(i, layer, scatter);
        return i;
    }

    private void initSnowSlot(int i, int layer, boolean scatter) {
        pKind[i] = KIND_SNOW;
        pLayer[i] = layer;
        pColor[i] = day ? 0xFFCFE8FF : 0xFFFFFFFF;
        pX[i] = randRange(-20f, width + 20f);
        pY[i] = scatter ? randRange(0f, height) : randRange(-40f, -6f);
        pPrevX[i] = pX[i];
        pPrevY[i] = pY[i];
        pPhase[i] = randRange(0f, TWO_PI);
        pAngle[i] = randRange(0f, 360f);
        pFlip[i] = 1f;
        pDrag[i] = 0f;
        pGravity[i] = 0f;
        pLife[i] = 1f;
        pMaxLife[i] = 1f;

        if (layer == 0) {
            pSize[i] = randRange(2.4f, 4.0f);
            pVy[i] = randRange(26f, 48f);
            pFreq[i] = randRange(0.7f, 1.4f);
            pAmp[i] = randRange(10f, 22f);
            pSpin[i] = 0f;
            pBaseAlpha[i] = randRange(0.36f, 0.58f);
        } else if (layer == 1) {
            pSize[i] = randRange(4.8f, 7.6f);
            pVy[i] = randRange(48f, 80f);
            pFreq[i] = randRange(0.9f, 1.8f);
            pAmp[i] = randRange(18f, 36f);
            pSpin[i] = randRange(-25f, 25f);
            pBaseAlpha[i] = randRange(0.56f, 0.82f);
        } else {
            // Bông tuyết 6 cánh lớn ở lớp gần
            pSize[i] = randRange(11.5f, 17.5f);
            pVy[i] = randRange(72f, 114f);
            pFreq[i] = randRange(1.1f, 2.0f);
            pAmp[i] = randRange(26f, 52f);
            pSpin[i] = (rng.nextBoolean() ? 1f : -1f) * randRange(22f, 56f);
            pBaseAlpha[i] = randRange(0.76f, 0.96f);
        }
        pVx[i] = windCurrent;
        pAlpha[i] = computeEffectiveAlpha(pX[i], pY[i], pBaseAlpha[i]);
    }

    private int spawnTetPetal(int kind, boolean scatter) {
        int i = allocSlot();
        if (i < 0) return -1;
        initTetPetalSlot(i, kind, scatter);
        return i;
    }

    private void initTetPetalSlot(int i, int kind, boolean scatter) {
        pKind[i] = kind;
        pLayer[i] = (kind == KIND_MAI_PETAL) ? 0 : 1;
        pColor[i] = petalColor(kind, day);
        if (scatter) {
            pX[i] = randRange(0f, width);
            pY[i] = randRange(0f, height);
        } else if (rng.nextFloat() < 0.72f) {
            // Bay chéo từ mép trên
            pX[i] = randRange(-40f, width * 0.92f);
            pY[i] = randRange(-36f, -8f);
        } else {
            // Hoặc tạt vào từ mép trái
            pX[i] = randRange(-36f, -8f);
            pY[i] = randRange(0f, height * 0.65f);
        }
        pPrevX[i] = pX[i];
        pPrevY[i] = pY[i];
        pVx[i] = randRange(34f, 76f);
        pVy[i] = randRange(30f, 64f);
        pSize[i] = (kind == KIND_MAI_PETAL) ? randRange(7.5f, 13.5f) : randRange(7.0f, 12.5f);
        pAngle[i] = randRange(0f, 360f);
        pSpin[i] = (rng.nextBoolean() ? 1f : -1f) * randRange(42f, 125f);
        pPhase[i] = randRange(0f, TWO_PI);
        pFreq[i] = randRange(1.4f, 2.8f);
        pAmp[i] = randRange(16f, 34f);
        pBaseAlpha[i] = randRange(0.72f, 0.95f);
        pLife[i] = 1f;
        pMaxLife[i] = 1f;
        pDrag[i] = 0f;
        pGravity[i] = 0f;
        pFlip[i] = (float) Math.cos(pPhase[i]);
        pAlpha[i] = computeEffectiveAlpha(pX[i], pY[i], pBaseAlpha[i]);
    }

    private int spawnLantern(boolean scatter) {
        int i = allocSlot();
        if (i < 0) return -1;
        initLanternSlot(i, scatter);
        return i;
    }

    private void initLanternSlot(int i, boolean scatter) {
        pKind[i] = KIND_LANTERN;
        int depth = rng.nextInt(3); // 0=xa, 1=vừa, 2=gần
        pLayer[i] = depth;
        int[] pal = day ? TT_LANTERN_DAY : TT_LANTERN_NIGHT;
        pColor[i] = pal[rng.nextInt(pal.length)];
        pX[i] = randRange(24f, width - 24f);
        pY[i] = scatter ? randRange(30f, height - 20f) : (height + randRange(12f, 52f));
        pPrevX[i] = pX[i];
        pPrevY[i] = pY[i];
        float depthScale = (depth == 0) ? 0.65f : ((depth == 1) ? 0.88f : 1.15f);
        pSize[i] = randRange(13f, 19f) * depthScale;
        pVx[i] = randRange(-6f, 8f);
        pVy[i] = -randRange(18f, 34f) * depthScale;
        pAngle[i] = 0f;
        pSpin[i] = 0f;
        pPhase[i] = randRange(0f, TWO_PI);
        pFreq[i] = randRange(0.65f, 1.35f);
        pAmp[i] = randRange(12f, 26f) * depthScale;
        pBaseAlpha[i] = (depth == 0) ? randRange(0.55f, 0.72f) : randRange(0.75f, 0.94f);
        pLife[i] = 1f;
        pMaxLife[i] = 1f;
        pDrag[i] = 0f;
        pGravity[i] = 0f;
        pFlip[i] = 1f;
        pAlpha[i] = computeEffectiveAlpha(pX[i], pY[i], pBaseAlpha[i]);
    }

    private int spawnFirefly(boolean scatter) {
        int i = allocSlot();
        if (i < 0) return -1;
        initFireflySlot(i, scatter);
        return i;
    }

    private void initFireflySlot(int i, boolean scatter) {
        pKind[i] = KIND_FIREFLY;
        pLayer[i] = rng.nextInt(2);
        pColor[i] = day ? 0xFFB87800 : 0xFFFFEE7A;
        pX[i] = randRange(16f, width - 16f);
        pY[i] = scatter ? randRange(20f, height - 20f) : randRange(height * 0.25f, height - 16f);
        pPrevX[i] = pX[i];
        pPrevY[i] = pY[i];
        pVx[i] = randRange(-22f, 22f);
        pVy[i] = randRange(-18f, 14f);
        pSize[i] = randRange(3.2f, 6.2f);
        pAngle[i] = 0f;
        pSpin[i] = 0f;
        pPhase[i] = randRange(0f, TWO_PI);
        pFreq[i] = randRange(1.6f, 3.6f);
        pAmp[i] = randRange(14f, 28f);
        pBaseAlpha[i] = randRange(0.65f, 0.95f);
        pLife[i] = randRange(6f, 14f);
        pMaxLife[i] = pLife[i];
        pDrag[i] = 0f;
        pGravity[i] = 0f;
        pFlip[i] = 1f;
        pAlpha[i] = computeEffectiveAlpha(pX[i], pY[i], pBaseAlpha[i] * 0.6f);
    }

    private int spawnStar() {
        int i = allocSlot();
        if (i < 0) return -1;
        pKind[i] = KIND_STAR;
        pLayer[i] = rng.nextInt(2);
        pColor[i] = day ? 0xFFC48600 : 0xFFFFF5CC;
        pX[i] = randRange(16f, width - 16f);
        pY[i] = randRange(12f, height * 0.64f);
        pPrevX[i] = pX[i];
        pPrevY[i] = pY[i];
        pVx[i] = 0f;
        pVy[i] = 0f;
        pSize[i] = randRange(4.5f, 10.5f);
        pAngle[i] = 0f;
        pSpin[i] = 0f;
        pPhase[i] = randRange(0f, TWO_PI);
        pFreq[i] = randRange(1.2f, 3.2f);
        pAmp[i] = 0f;
        pBaseAlpha[i] = randRange(0.45f, 0.90f);
        pLife[i] = 1f;
        pMaxLife[i] = 1f;
        pDrag[i] = 0f;
        pGravity[i] = 0f;
        pFlip[i] = 1f;
        pAlpha[i] = computeEffectiveAlpha(pX[i], pY[i], pBaseAlpha[i] * 0.6f);
        return i;
    }

    private void spawnShootingStar() {
        int i = allocSlot();
        if (i < 0) return;
        pKind[i] = KIND_SHOOTING_STAR;
        pLayer[i] = 0;
        pColor[i] = day ? 0xFFD48800 : 0xFFFFF8DC;
        boolean leftToRight = rng.nextFloat() < 0.7f;
        pX[i] = leftToRight ? randRange(width * 0.06f, width * 0.55f) : randRange(width * 0.45f, width * 0.94f);
        pY[i] = randRange(height * 0.04f, height * 0.24f);
        pPrevX[i] = pX[i];
        pPrevY[i] = pY[i];
        float speedX = randRange(480f, 680f);
        pVx[i] = leftToRight ? speedX : -speedX;
        pVy[i] = randRange(130f, 225f);
        pSize[i] = randRange(3.2f, 4.8f);
        pAngle[i] = 0f;
        pSpin[i] = 0f;
        pPhase[i] = 0f;
        pFreq[i] = 0f;
        pAmp[i] = 0f;
        pBaseAlpha[i] = 0.96f;
        pMaxLife[i] = randRange(0.65f, 0.95f);
        pLife[i] = pMaxLife[i];
        pDrag[i] = 0.2f;
        pGravity[i] = 0f;
        pFlip[i] = 1f;
        pAlpha[i] = computeEffectiveAlpha(pX[i], pY[i], pBaseAlpha[i]);
    }

    private int spawnGoldStarConfetti(boolean scatter) {
        int i = allocSlot();
        if (i < 0) return -1;
        initGoldStarSlot(i, scatter);
        return i;
    }

    private void initGoldStarSlot(int i, boolean scatter) {
        pKind[i] = KIND_GOLD_STAR;
        pLayer[i] = rng.nextInt(2);
        pColor[i] = day ? 0xFFD09000 : 0xFFFFDF3B;
        if (scatter) {
            pX[i] = randRange(0f, width);
            pY[i] = randRange(0f, height);
        } else {
            pX[i] = randRange(-24f, width + 24f);
            pY[i] = randRange(-36f, -8f);
        }
        pPrevX[i] = pX[i];
        pPrevY[i] = pY[i];
        pVx[i] = randRange(-20f, 38f);
        pVy[i] = randRange(36f, 76f);
        pSize[i] = randRange(6.5f, 12.5f);
        pAngle[i] = randRange(0f, 360f);
        pSpin[i] = (rng.nextBoolean() ? 1f : -1f) * randRange(50f, 140f);
        pPhase[i] = randRange(0f, TWO_PI);
        pFreq[i] = randRange(2.2f, 4.4f);
        pAmp[i] = randRange(14f, 30f);
        pBaseAlpha[i] = randRange(0.74f, 0.96f);
        pLife[i] = 1f;
        pMaxLife[i] = 1f;
        pDrag[i] = 0f;
        pGravity[i] = 0f;
        pFlip[i] = (float) Math.cos(pPhase[i]);
        pAlpha[i] = computeEffectiveAlpha(pX[i], pY[i], pBaseAlpha[i]);
    }

    private int spawnConfetti(boolean scatter) {
        int i = allocSlot();
        if (i < 0) return -1;
        initConfettiSlot(i, scatter);
        return i;
    }

    private void initConfettiSlot(int i, boolean scatter) {
        pKind[i] = KIND_CONFETTI;
        int colIdx = rng.nextInt(CONFETTI_NIGHT.length);
        pLayer[i] = colIdx;
        pColor[i] = (day ? CONFETTI_DAY : CONFETTI_NIGHT)[colIdx];
        if (scatter) {
            pX[i] = randRange(0f, width);
            pY[i] = randRange(0f, height);
        } else {
            pX[i] = randRange(-20f, width + 20f);
            pY[i] = randRange(-36f, -6f);
        }
        pPrevX[i] = pX[i];
        pPrevY[i] = pY[i];
        pVx[i] = randRange(-22f, 34f);
        pVy[i] = randRange(42f, 86f);
        pSize[i] = randRange(6.5f, 11.5f);
        pAngle[i] = randRange(0f, 360f);
        pSpin[i] = (rng.nextBoolean() ? 1f : -1f) * randRange(70f, 175f);
        pPhase[i] = randRange(0f, TWO_PI);
        pFreq[i] = randRange(2.4f, 5.0f);
        pAmp[i] = randRange(16f, 36f);
        pBaseAlpha[i] = randRange(0.76f, 0.96f);
        pLife[i] = 1f;
        pMaxLife[i] = 1f;
        pDrag[i] = 0f;
        pGravity[i] = 0f;
        pFlip[i] = (float) Math.cos(pPhase[i]);
        pAlpha[i] = computeEffectiveAlpha(pX[i], pY[i], pBaseAlpha[i]);
    }

    /** layer: 0=8/3 hồng, 1=20/10 tím, 2=cưới hồng phấn, 3=20/11 hoa tươi. */
    private int spawnRosePetal(int layer, boolean scatter) {
        int i = allocSlot();
        if (i < 0) return -1;
        initRosePetalSlot(i, layer, scatter);
        return i;
    }

    private void initRosePetalSlot(int i, int layer, boolean scatter) {
        pKind[i] = KIND_ROSE_PETAL;
        pLayer[i] = layer;
        pColor[i] = pickRoseColor(layer, day);
        if (scatter) {
            pX[i] = randRange(0f, width);
            pY[i] = randRange(0f, height);
        } else if (rng.nextFloat() < 0.74f) {
            pX[i] = randRange(-30f, width * 0.94f);
            pY[i] = randRange(-36f, -8f);
        } else {
            pX[i] = randRange(-34f, -8f);
            pY[i] = randRange(0f, height * 0.62f);
        }
        pPrevX[i] = pX[i];
        pPrevY[i] = pY[i];
        pVx[i] = randRange(24f, 58f);
        pVy[i] = randRange(34f, 68f);
        pSize[i] = randRange(8.5f, 14.5f);
        pAngle[i] = randRange(0f, 360f);
        pSpin[i] = (rng.nextBoolean() ? 1f : -1f) * randRange(36f, 108f);
        pPhase[i] = randRange(0f, TWO_PI);
        pFreq[i] = randRange(1.4f, 2.8f);
        pAmp[i] = randRange(18f, 38f);
        pBaseAlpha[i] = randRange(0.74f, 0.94f);
        pLife[i] = 1f;
        pMaxLife[i] = 1f;
        pDrag[i] = 0f;
        pGravity[i] = 0f;
        pFlip[i] = (float) Math.cos(pPhase[i]);
        pAlpha[i] = computeEffectiveAlpha(pX[i], pY[i], pBaseAlpha[i]);
    }

    private int spawnLacBird(boolean scatter) {
        int i = allocSlot();
        if (i < 0) return -1;
        initLacBirdSlot(i, scatter);
        return i;
    }

    private void initLacBirdSlot(int i, boolean scatter) {
        pKind[i] = KIND_LAC_BIRD;
        int depth = rng.nextInt(2); // 0=xa, 1=gần
        pLayer[i] = depth;
        pColor[i] = day ? (depth == 0 ? 0xFFA67322 : 0xFF8A5A10) : (depth == 0 ? 0xFFD4A44C : 0xFFF2C974);
        pX[i] = scatter ? randRange(20f, width - 20f) : randRange(-52f, -18f);
        pY[i] = randRange(height * 0.08f, height * 0.62f);
        pPrevX[i] = pX[i];
        pPrevY[i] = pY[i];
        float scale = (depth == 0) ? 0.72f : 1.08f;
        pVx[i] = randRange(78f, 128f) * scale;
        pVy[i] = randRange(-6f, 6f);
        pSize[i] = randRange(22f, 32f) * scale;
        pAngle[i] = 0f;
        pSpin[i] = 0f;
        pPhase[i] = randRange(0f, TWO_PI);
        pFreq[i] = randRange(1.2f, 2.2f);
        pAmp[i] = randRange(8f, 16f);
        pBaseAlpha[i] = (depth == 0) ? randRange(0.58f, 0.74f) : randRange(0.78f, 0.92f);
        pLife[i] = 1f;
        pMaxLife[i] = 1f;
        pDrag[i] = 0f;
        pGravity[i] = 0f;
        pFlip[i] = 1f;
        pAlpha[i] = computeEffectiveAlpha(pX[i], pY[i], pBaseAlpha[i]);
    }

    private int spawnBalloon(boolean scatter) {
        int i = allocSlot();
        if (i < 0) return -1;
        initBalloonSlot(i, scatter);
        return i;
    }

    private void initBalloonSlot(int i, boolean scatter) {
        pKind[i] = KIND_BALLOON;
        int colIdx = rng.nextInt(BALLOON_NIGHT.length);
        pLayer[i] = colIdx;
        pColor[i] = (day ? BALLOON_DAY : BALLOON_NIGHT)[colIdx];
        pX[i] = randRange(28f, width - 28f);
        pY[i] = scatter ? randRange(24f, height - 16f) : (height + randRange(16f, 52f));
        pPrevX[i] = pX[i];
        pPrevY[i] = pY[i];
        pVx[i] = randRange(-8f, 10f);
        pVy[i] = -randRange(36f, 66f);
        pSize[i] = randRange(14f, 21f);
        pAngle[i] = 0f;
        pSpin[i] = 0f;
        pPhase[i] = randRange(0f, TWO_PI);
        pFreq[i] = randRange(0.8f, 1.6f);
        pAmp[i] = randRange(12f, 24f);
        pBaseAlpha[i] = randRange(0.76f, 0.94f);
        pLife[i] = 1f;
        pMaxLife[i] = 1f;
        pDrag[i] = 0f;
        pGravity[i] = 0f;
        pFlip[i] = 1f;
        pAlpha[i] = computeEffectiveAlpha(pX[i], pY[i], pBaseAlpha[i]);
    }

    private int spawnBubble(boolean scatter) {
        int i = allocSlot();
        if (i < 0) return -1;
        initBubbleSlot(i, scatter);
        return i;
    }

    private void initBubbleSlot(int i, boolean scatter) {
        pKind[i] = KIND_BUBBLE;
        pLayer[i] = rng.nextInt(2);
        pColor[i] = day ? 0xFF3592C4 : 0xFFAEEBFF;
        pX[i] = randRange(20f, width - 20f);
        pY[i] = scatter ? randRange(20f, height - 12f) : (height + randRange(10f, 44f));
        pPrevX[i] = pX[i];
        pPrevY[i] = pY[i];
        pVx[i] = randRange(-10f, 12f);
        pVy[i] = -randRange(30f, 58f);
        pSize[i] = randRange(8f, 17f);
        pAngle[i] = 0f;
        pSpin[i] = 0f;
        pPhase[i] = randRange(0f, TWO_PI);
        pFreq[i] = randRange(1.2f, 2.5f);
        pAmp[i] = randRange(14f, 28f);
        pBaseAlpha[i] = randRange(0.62f, 0.86f);
        pLife[i] = 1f;
        pMaxLife[i] = 1f;
        pDrag[i] = 0f;
        pGravity[i] = 0f;
        pFlip[i] = 1f;
        pAlpha[i] = computeEffectiveAlpha(pX[i], pY[i], pBaseAlpha[i]);
    }

    private int spawnLotusLantern(boolean scatter) {
        int i = allocSlot();
        if (i < 0) return -1;
        initLotusLanternSlot(i, scatter);
        return i;
    }

    private void initLotusLanternSlot(int i, boolean scatter) {
        pKind[i] = KIND_LOTUS_LANTERN;
        int depth = rng.nextInt(2);
        pLayer[i] = depth;
        pColor[i] = day ? 0xFFA84DA8 : 0xFFEBA8EB;
        pX[i] = scatter ? randRange(20f, width - 20f) : randRange(-50f, -16f);
        // Hoa đăng trôi nhẹ ở nửa dưới màn hình
        pY[i] = randRange(height * 0.56f, height * 0.92f);
        pPrevX[i] = pX[i];
        pPrevY[i] = pY[i];
        float scale = (depth == 0) ? 0.78f : 1.08f;
        pVx[i] = randRange(30f, 54f) * scale;
        pVy[i] = 0f;
        pSize[i] = randRange(18f, 25f) * scale;
        pAngle[i] = 0f;
        pSpin[i] = 0f;
        pPhase[i] = randRange(0f, TWO_PI);
        pFreq[i] = randRange(0.9f, 1.6f);
        pAmp[i] = randRange(5f, 10f);
        pBaseAlpha[i] = (depth == 0) ? randRange(0.66f, 0.80f) : randRange(0.80f, 0.94f);
        pLife[i] = 1f;
        pMaxLife[i] = 1f;
        pDrag[i] = 0f;
        pGravity[i] = 0f;
        pFlip[i] = 1f;
        pAlpha[i] = computeEffectiveAlpha(pX[i], pY[i], pBaseAlpha[i]);
    }

    private int spawnLotusPetal(boolean scatter) {
        int i = allocSlot();
        if (i < 0) return -1;
        initLotusPetalSlot(i, scatter);
        return i;
    }

    private void initLotusPetalSlot(int i, boolean scatter) {
        pKind[i] = KIND_LOTUS_PETAL;
        pLayer[i] = rng.nextInt(2);
        pColor[i] = day ? 0xFF9C3E9C : 0xFFEBA8EB;
        pX[i] = scatter ? randRange(0f, width) : randRange(-20f, width + 20f);
        pY[i] = scatter ? randRange(0f, height) : randRange(-36f, -6f);
        pPrevX[i] = pX[i];
        pPrevY[i] = pY[i];
        pVx[i] = randRange(12f, 34f);
        pVy[i] = randRange(28f, 54f);
        pSize[i] = randRange(8f, 13.5f);
        pAngle[i] = randRange(0f, 360f);
        pSpin[i] = (rng.nextBoolean() ? 1f : -1f) * randRange(28f, 84f);
        pPhase[i] = randRange(0f, TWO_PI);
        pFreq[i] = randRange(1.1f, 2.2f);
        pAmp[i] = randRange(16f, 32f);
        pBaseAlpha[i] = randRange(0.70f, 0.92f);
        pLife[i] = 1f;
        pMaxLife[i] = 1f;
        pDrag[i] = 0f;
        pGravity[i] = 0f;
        pFlip[i] = (float) Math.cos(pPhase[i]);
        pAlpha[i] = computeEffectiveAlpha(pX[i], pY[i], pBaseAlpha[i]);
    }

    private int spawnPaperPlane(boolean scatter) {
        int i = allocSlot();
        if (i < 0) return -1;
        initPaperPlaneSlot(i, scatter);
        return i;
    }

    private void initPaperPlaneSlot(int i, boolean scatter) {
        pKind[i] = KIND_PAPER_PLANE;
        int depth = rng.nextInt(2);
        pLayer[i] = depth;
        pColor[i] = day ? 0xFF1765A3 : 0xFFEAF6FF;
        pX[i] = scatter ? randRange(20f, width - 20f) : randRange(-50f, -14f);
        pY[i] = randRange(height * 0.10f, height * 0.72f);
        pPrevX[i] = pX[i];
        pPrevY[i] = pY[i];
        float scale = (depth == 0) ? 0.78f : 1.12f;
        pVx[i] = randRange(96f, 156f) * scale;
        pVy[i] = randRange(-14f, 10f);
        pSize[i] = randRange(17f, 24f) * scale;
        pAngle[i] = -6f;
        pSpin[i] = 0f;
        pPhase[i] = randRange(0f, TWO_PI);
        pFreq[i] = randRange(1.2f, 2.2f);
        pAmp[i] = randRange(16f, 32f);
        pBaseAlpha[i] = (depth == 0) ? randRange(0.68f, 0.82f) : randRange(0.84f, 0.96f);
        pLife[i] = 1f;
        pMaxLife[i] = 1f;
        pDrag[i] = 0f;
        pGravity[i] = 0f;
        pFlip[i] = 1f;
        pAlpha[i] = computeEffectiveAlpha(pX[i], pY[i], pBaseAlpha[i]);
    }

    private int spawnHeart(boolean scatter) {
        int i = allocSlot();
        if (i < 0) return -1;
        initHeartSlot(i, scatter);
        return i;
    }

    private void initHeartSlot(int i, boolean scatter) {
        pKind[i] = KIND_HEART;
        pLayer[i] = rng.nextInt(2);
        pColor[i] = day ? (pLayer[i] == 0 ? 0xFFC9245B : 0xFFE05288)
                        : (pLayer[i] == 0 ? 0xFFFF72A4 : 0xFFFFA8CA);
        pX[i] = randRange(24f, width - 24f);
        pY[i] = scatter ? randRange(24f, height - 16f) : (height + randRange(12f, 48f));
        pPrevX[i] = pX[i];
        pPrevY[i] = pY[i];
        pVx[i] = randRange(-10f, 12f);
        pVy[i] = -randRange(34f, 62f);
        pSize[i] = randRange(10f, 17f);
        pAngle[i] = 0f;
        pSpin[i] = 0f;
        pPhase[i] = randRange(0f, TWO_PI);
        pFreq[i] = randRange(1.1f, 2.1f);
        pAmp[i] = randRange(14f, 28f);
        pBaseAlpha[i] = randRange(0.74f, 0.94f);
        pLife[i] = 1f;
        pMaxLife[i] = 1f;
        pDrag[i] = 0f;
        pGravity[i] = 0f;
        pFlip[i] = 1f;
        pAlpha[i] = computeEffectiveAlpha(pX[i], pY[i], pBaseAlpha[i]);
    }

    // ===== Pháo hoa (Tết, Quốc khánh, Tết Dương, 30/4, Kỷ niệm cưới FULL) =====

    private void updateFireworkScheduler(float dt) {
        if (!fullMode && !hasCalmFireworks(holiday)) {
            return;
        }
        fwTimer -= dt;
        if (fwTimer > 0f) return;

        // Ở 1.5 s cuối của FULL, giảm bắn thêm để chuyển CALM êm
        if (fullMode && fullElapsedUs > FULL_DURATION_US - 1500000L) {
            fwTimer = 0.6f;
            return;
        }

        launchFireworkRocket(fullMode);
        if (fullMode) {
            fwTimer = (holiday == HolidayTheme.WEDDING)
                    ? randRange(1.25f, 2.05f)
                    : randRange(0.95f, 1.85f);
        } else {
            fwTimer = nextCalmFireworkInterval();
        }
    }

    /** Bắn 1 quả pháo hoa từ mép dưới hướng tới điểm nổ an toàn ở nửa trên. */
    private void launchFireworkRocket(boolean isFullBurst) {
        float tx = pickSafeBurstX();
        float ty = pickSafeBurstY(tx);
        if (tx < 0f || ty < 0f || isInHeroTextZone(tx, ty)) {
            // Không tìm được vị trí ngoài vùng cấm -> bỏ qua quả này
            return;
        }

        int slot = allocSlot();
        if (slot < 0) return;

        float startX = clamp(tx + randRange(-95f, 95f), 24f, width - 24f);
        float startY = height + 4f;
        float flightTime = randRange(0.55f, 0.85f);
        float grav = 220f;
        float vx = (tx - startX) / flightTime;
        // y(T) = y0 + vy*T + 0.5*g*T^2 => vy = (ty - y0 - 0.5*g*T^2) / T
        float vy = (ty - startY - 0.5f * grav * flightTime * flightTime) / flightTime;

        int style;
        if (holiday == HolidayTheme.WEDDING) {
            style = BURST_HEART;
        } else {
            style = fwPatternSeq % 3;
            fwPatternSeq++;
        }

        pKind[slot] = KIND_ROCKET;
        pLayer[slot] = isFullBurst ? 1 : 0; // 1 = quả lớn FULL, 0 = quả nhỏ CALM
        pColor[slot] = pickFireworkColor();
        pX[slot] = startX;
        pY[slot] = startY;
        pPrevX[slot] = startX;
        pPrevY[slot] = startY;
        pVx[slot] = vx;
        pVy[slot] = vy;
        pSize[slot] = isFullBurst ? 4.4f : 3.2f;
        pAngle[slot] = 0f;
        pSpin[slot] = 0f;
        pPhase[slot] = 0f;
        pFreq[slot] = 0f;
        pAmp[slot] = 0f;
        pBaseAlpha[slot] = 0.96f;
        pLife[slot] = flightTime;
        pMaxLife[slot] = flightTime;
        pDrag[slot] = 0f;
        pGravity[slot] = grav;
        pTargetX[slot] = tx;
        pTargetY[slot] = ty;
        pBurstStyle[slot] = style;
        pFlip[slot] = 1f;
        pAlpha[slot] = computeEffectiveAlpha(startX, startY, pBaseAlpha[slot]);
    }

    /** Chọn điểm X nổ ở nửa trên, ưu tiên tránh vùng chữ hero và tránh mặt avatar. */
    private float pickSafeBurstX() {
        float minX = Math.max(40f, width * 0.04f);
        float maxX = Math.min(width - 40f, width * 0.96f);
        float minY = height * 0.11f;
        float maxY = height * 0.46f;

        // Thử ngẫu nhiên 28 lần (ưu tiên tránh cả avatar lẫn vùng chữ hero)
        for (int attempt = 0; attempt < 28; attempt++) {
            float cx = randRange(minX, maxX);
            float cy = randRange(minY, maxY);
            if (!isInHeroTextZone(cx, cy) && !isInAvatar(cx, cy)) {
                return cx;
            }
        }
        // Thử ngẫu nhiên 20 lần chỉ cần ngoài vùng chữ hero
        for (int attempt = 0; attempt < 20; attempt++) {
            float cx = randRange(minX, maxX);
            float cy = randRange(minY, maxY);
            if (!isInHeroTextZone(cx, cy)) {
                return cx;
            }
        }
        // Quét có hệ thống bên trái / bên phải vùng cấm
        if (hasForbid) {
            if (forbidL - 24f > minX) {
                return randRange(minX, forbidL - 16f);
            }
            if (forbidR + 24f < maxX) {
                return randRange(forbidR + 16f, maxX);
            }
        }
        // Kiểm tra còn bất kỳ điểm nào ngoài vùng cấm ở nửa trên không
        for (int gx = 0; gx <= 16; gx++) {
            float cx = minX + (maxX - minX) * (gx / 16f);
            for (int gy = 0; gy <= 8; gy++) {
                float cy = minY + (maxY - minY) * (gy / 8f);
                if (!isInHeroTextZone(cx, cy)) return cx;
            }
        }
        return -1f;
    }

    private float pickSafeBurstY(float tx) {
        if (tx < 0f) return -1f;
        float minY = height * 0.11f;
        float maxY = height * 0.46f;

        for (int attempt = 0; attempt < 24; attempt++) {
            float cy = randRange(minY, maxY);
            if (!isInHeroTextZone(tx, cy) && !isInAvatar(tx, cy)) {
                return cy;
            }
        }
        for (int attempt = 0; attempt < 24; attempt++) {
            float cy = randRange(minY, maxY);
            if (!isInHeroTextZone(tx, cy)) {
                return cy;
            }
        }
        // Quét theo cột tx (trên hoặc dưới vùng cấm trong nửa trên)
        if (hasForbid && tx >= forbidL && tx <= forbidR) {
            if (forbidT - 12f > 16f) {
                return randRange(16f, Math.min(maxY, forbidT - 8f));
            }
            if (forbidB + 12f < height * 0.50f) {
                return randRange(forbidB + 8f, height * 0.50f);
            }
            return -1f;
        }
        return randRange(minY, maxY);
    }

    private void detonateRocket(int rocketSlot) {
        float bx = pTargetX[rocketSlot];
        float by = pTargetY[rocketSlot];
        int style = pBurstStyle[rocketSlot];
        int mainColor = pColor[rocketSlot];
        boolean isFullBurst = (pLayer[rocketSlot] == 1) && fullMode;

        // Trả khe rocket về hồ trước khi sinh tia
        deactivateSlot(rocketSlot);
        recycledCount++;

        // Chốt an toàn tuyệt đối: tâm nổ không bao giờ nằm trong vùng chữ hero
        if (isInHeroTextZone(bx, by)) {
            return;
        }

        // Ghi nhận tâm nổ phục vụ kiểm chứng & vòng sáng chớp
        totalBursts++;
        lastBurstX = bx;
        lastBurstY = by;
        if (burstCenterRecordCount < recentBurstX.length) {
            recentBurstX[burstCenterRecordCount] = bx;
            recentBurstY[burstCenterRecordCount] = by;
            burstCenterRecordCount++;
        } else {
            int idx = (totalBursts - 1) % recentBurstX.length;
            recentBurstX[idx] = bx;
            recentBurstY[idx] = by;
        }
        addBurstFlash(bx, by, mainColor, isFullBurst ? 78f : 48f);

        int limit = currentMaxParticles();
        int available = limit - activeCount;
        if (available <= 0) return;

        if (style == BURST_ROUND) {
            int count = Math.min(available, isFullBurst ? 30 : 18);
            float speedMin = isFullBurst ? 115f : 75f;
            float speedMax = isFullBurst ? 215f : 135f;
            for (int k = 0; k < count; k++) {
                float a = (TWO_PI * k) / count + randRange(-0.08f, 0.08f);
                float sp = randRange(speedMin, speedMax);
                spawnSpark(bx, by, (float) Math.cos(a) * sp, (float) Math.sin(a) * sp,
                        mainColor, BURST_ROUND,
                        isFullBurst ? randRange(1.15f, 1.65f) : randRange(0.9f, 1.3f),
                        1.45f, 95f, isFullBurst ? 3.2f : 2.5f);
            }
        } else if (style == BURST_WILLOW) {
            int count = Math.min(available, isFullBurst ? 26 : 16);
            int willowColor = day ? 0xFFD48900 : 0xFFFFD859;
            float speedMin = isFullBurst ? 95f : 65f;
            float speedMax = isFullBurst ? 175f : 115f;
            for (int k = 0; k < count; k++) {
                float a = (TWO_PI * k) / count + randRange(-0.10f, 0.10f);
                float sp = randRange(speedMin, speedMax);
                spawnSpark(bx, by, (float) Math.cos(a) * sp, (float) Math.sin(a) * sp - 20f,
                        willowColor, BURST_WILLOW,
                        isFullBurst ? randRange(1.75f, 2.40f) : randRange(1.30f, 1.80f),
                        0.75f, 148f, isFullBurst ? 2.9f : 2.3f);
            }
        } else if (style == BURST_HEART) {
            // Pháo hoa hình trái tim (Kỷ niệm ngày cưới ở mức FULL)
            int outerWant = isFullBurst ? 26 : 16;
            int innerWant = isFullBurst ? 10 : 0;
            int outerCount = Math.min(available, outerWant);
            int innerCount = Math.min(Math.max(0, available - outerCount), innerWant);
            int innerColor = pickContrastingFireworkColor(mainColor);

            float outScale = isFullBurst ? 168f : 112f;
            for (int k = 0; k < outerCount; k++) {
                float t = (TWO_PI * k) / Math.max(1, outerCount);
                float sinT = (float) Math.sin(t);
                float hx = 16f * sinT * sinT * sinT;
                float hy = -(13f * (float) Math.cos(t)
                        - 5f * (float) Math.cos(2f * t)
                        - 2f * (float) Math.cos(3f * t)
                        - (float) Math.cos(4f * t));
                float vx = (hx / 16f) * outScale;
                float vy = (hy / 16f) * outScale;
                spawnSpark(bx, by, vx, vy, mainColor, BURST_HEART,
                        isFullBurst ? randRange(1.35f, 1.80f) : randRange(1.0f, 1.35f),
                        1.65f, 34f, isFullBurst ? 3.2f : 2.5f);
            }
            float inScale = isFullBurst ? 92f : 65f;
            for (int k = 0; k < innerCount; k++) {
                float t = (TWO_PI * k) / Math.max(1, innerCount);
                float sinT = (float) Math.sin(t);
                float hx = 16f * sinT * sinT * sinT;
                float hy = -(13f * (float) Math.cos(t)
                        - 5f * (float) Math.cos(2f * t)
                        - 2f * (float) Math.cos(3f * t)
                        - (float) Math.cos(4f * t));
                spawnSpark(bx, by, (hx / 16f) * inScale, (hy / 16f) * inScale,
                        innerColor, BURST_HEART,
                        randRange(1.10f, 1.45f), 1.75f, 30f, 2.6f);
            }
        } else {
            // Hai tầng đồng tâm (outer + inner màu tương phản)
            int outerWant = isFullBurst ? 20 : 13;
            int innerWant = isFullBurst ? 12 : 7;
            int outerCount = Math.min(available, outerWant);
            int innerCount = Math.min(Math.max(0, available - outerCount), innerWant);
            int innerColor = pickContrastingFireworkColor(mainColor);

            float outMin = isFullBurst ? 155f : 100f;
            float outMax = isFullBurst ? 220f : 145f;
            for (int k = 0; k < outerCount; k++) {
                float a = (TWO_PI * k) / Math.max(1, outerCount) + randRange(-0.06f, 0.06f);
                float sp = randRange(outMin, outMax);
                spawnSpark(bx, by, (float) Math.cos(a) * sp, (float) Math.sin(a) * sp,
                        mainColor, BURST_DOUBLE,
                        isFullBurst ? randRange(1.20f, 1.65f) : randRange(0.95f, 1.30f),
                        1.35f, 92f, isFullBurst ? 3.2f : 2.5f);
            }
            float inMin = isFullBurst ? 72f : 50f;
            float inMax = isFullBurst ? 112f : 78f;
            for (int k = 0; k < innerCount; k++) {
                float a = (TWO_PI * k) / Math.max(1, innerCount) + 0.18f;
                float sp = randRange(inMin, inMax);
                spawnSpark(bx, by, (float) Math.cos(a) * sp, (float) Math.sin(a) * sp,
                        innerColor, BURST_DOUBLE,
                        isFullBurst ? randRange(0.95f, 1.35f) : randRange(0.75f, 1.05f),
                        1.55f, 76f, isFullBurst ? 2.8f : 2.2f);
            }
        }
    }

    private void spawnSpark(float x, float y, float vx, float vy, int color, int styleLayer,
                            float life, float drag, float gravity, float size) {
        if (fullMode) { vx *= 1.55f; vy *= 1.55f; size *= 1.75f; }   // 2.3.66: màn 1920 px – tia cũ ~3 px gần như không thấy
        int i = allocSlot();
        if (i < 0) return;
        pKind[i] = KIND_SPARK;
        pLayer[i] = styleLayer;
        pColor[i] = color;
        pX[i] = x;
        pY[i] = y;
        pPrevX[i] = x;
        pPrevY[i] = y;
        pVx[i] = vx;
        pVy[i] = vy;
        pSize[i] = size;
        pAngle[i] = 0f;
        pSpin[i] = 0f;
        pPhase[i] = randRange(0f, TWO_PI);
        pFreq[i] = randRange(14f, 24f);
        pAmp[i] = 0f;
        pBaseAlpha[i] = 0.98f;
        pLife[i] = life;
        pMaxLife[i] = life;
        pDrag[i] = drag;
        pGravity[i] = gravity;
        pFlip[i] = 1f;
        pAlpha[i] = fireworkAlpha(x, y, pBaseAlpha[i]);
    }

    private void addBurstFlash(float x, float y, int color, float maxR) {
        int idx = flashCursor % MAX_FLASHES;
        flashCursor++;
        flashX[idx] = x;
        flashY[idx] = y;
        flashColor[idx] = color;
        flashRadius[idx] = maxR;
        flashMaxLife[idx] = 0.28f;
        flashLife[idx] = 0.28f;
        flashAlpha[idx] = fireworkAlpha(x, y, 0.55f);
    }

    private void updateFlashes(float dt) {
        for (int i = 0; i < MAX_FLASHES; i++) {
            if (flashLife[i] <= 0f) continue;
            flashLife[i] -= dt;
            if (flashLife[i] <= 0f) {
                flashLife[i] = 0f;
                flashAlpha[i] = 0f;
            } else {
                float t = flashLife[i] / flashMaxLife[i];
                flashAlpha[i] = computeEffectiveAlpha(flashX[i], flashY[i], 0.52f * t * t);
            }
        }
    }

    // ===== Cập nhật gió Noel & sao băng Trung thu =====

    private void updateNoelWind(float dt) {
        float gustOffset = 0f;
        if (gustDuration > 0f) {
            gustElapsed += dt;
            if (gustElapsed >= gustDuration) {
                gustDuration = 0f;
                gustElapsed = 0f;
            } else {
                float p = gustElapsed / gustDuration;
                gustOffset = gustPeak * (float) Math.sin(p * Math.PI);
            }
        } else {
            gustTimer -= dt;
            if (gustTimer <= 0f) {
                gustDuration = randRange(2.6f, 4.4f);
                gustElapsed = 0f;
                gustPeak = (rng.nextBoolean() ? 1f : -1f) * randRange(65f, 125f);
                gustTimer = fullMode ? randRange(6.0f, 12.5f) : randRange(12.0f, 22.0f);
            }
        }
        float targetWind = windBase + gustOffset;
        windCurrent += (targetWind - windCurrent) * Math.min(1f, dt * 3.0f);
    }

    private void updateTrungThuScheduler(float dt) {
        meteorTimer -= dt;
        if (meteorTimer <= 0f) {
            spawnShootingStar();
            meteorTimer = fullMode ? randRange(6.5f, 12.5f) : randRange(16.0f, 28.0f);
        }
    }

    // ===== Vòng cập nhật vị trí & tái sử dụng hạt =====

    private void updateParticles(float dt) {
        int limit = currentMaxParticles();

        for (int i = 0; i < CAPACITY; i++) {
            int kind = pKind[i];
            if (kind == KIND_NONE) continue;

            pPrevX[i] = pX[i];
            pPrevY[i] = pY[i];

            switch (kind) {
                case KIND_SNOW: {
                    float layerWind = (pLayer[i] == 0) ? 0.38f : ((pLayer[i] == 1) ? 0.72f : 1.15f);
                    float sway = (float) Math.sin(simTimeSec * pFreq[i] + pPhase[i]) * pAmp[i];
                    pVx[i] = windCurrent * layerWind + sway;
                    pX[i] += pVx[i] * dt;
                    pY[i] += pVy[i] * dt;
                    if (pSpin[i] != 0f) {
                        pAngle[i] = wrapAngle(pAngle[i] + pSpin[i] * dt);
                    }
                    if (pY[i] > height + 28f || pX[i] < -EDGE_MARGIN || pX[i] > width + EDGE_MARGIN) {
                        recycledCount++;
                        if (activeCount > limit) {
                            deactivateSlot(i);
                        } else {
                            // Tái sử dụng ngay cùng khe tại mép trên (hoặc mép ngang khi gió mạnh)
                            initSnowSlot(i, pLayer[i], false);
                        }
                        continue;
                    }
                    pAlpha[i] = computeEffectiveAlpha(pX[i], pY[i], pBaseAlpha[i]);
                    break;
                }

                case KIND_MAI_PETAL:
                case KIND_DAO_PETAL: {
                    float flutter = (float) Math.sin(simTimeSec * pFreq[i] + pPhase[i]) * pAmp[i];
                    pX[i] += (pVx[i] + flutter) * dt;
                    pY[i] += (pVy[i] + (float) Math.cos(simTimeSec * pFreq[i] * 0.7f + pPhase[i]) * 10f) * dt;
                    pAngle[i] = wrapAngle(pAngle[i] + pSpin[i] * dt);
                    pFlip[i] = (float) Math.cos(simTimeSec * pFreq[i] + pPhase[i]);
                    if (pY[i] > height + 32f || pX[i] > width + EDGE_MARGIN || pX[i] < -EDGE_MARGIN) {
                        recycledCount++;
                        if (activeCount > limit) {
                            deactivateSlot(i);
                        } else {
                            initTetPetalSlot(i, kind, false);
                        }
                        continue;
                    }
                    pAlpha[i] = computeEffectiveAlpha(pX[i], pY[i], pBaseAlpha[i]);
                    break;
                }

                case KIND_ROCKET: {
                    pVy[i] += pGravity[i] * dt;
                    pX[i] += pVx[i] * dt;
                    pY[i] += pVy[i] * dt;
                    // Kéo dài vệt đuôi tên lửa để nhìn rõ quỹ đạo bay lên
                    pPrevX[i] = pX[i] - pVx[i] * 0.055f;
                    pPrevY[i] = pY[i] - pVy[i] * 0.055f;
                    pLife[i] -= dt;
                    if (pLife[i] <= 0f || pY[i] <= pTargetY[i]) {
                        detonateRocket(i);
                        continue;
                    }
                    if (isOutOfBounds(pX[i], pY[i])) {
                        recycledCount++;
                        deactivateSlot(i);
                        continue;
                    }
                    pAlpha[i] = computeEffectiveAlpha(pX[i], pY[i], pBaseAlpha[i]);
                    break;
                }

                case KIND_SPARK: {
                    float dragFactor = (float) Math.exp(-pDrag[i] * dt);
                    pVx[i] *= dragFactor;
                    pVy[i] = pVy[i] * dragFactor + pGravity[i] * dt;
                    pX[i] += pVx[i] * dt;
                    pY[i] += pVy[i] * dt;
                    // Vệt đuôi tỉ lệ tốc độ, liễu rủ dài hơn
                    float tailSec = (pLayer[i] == BURST_WILLOW) ? 0.135f : 0.075f;
                    pPrevX[i] = pX[i] - pVx[i] * tailSec;
                    pPrevY[i] = pY[i] - pVy[i] * tailSec;

                    pLife[i] -= dt;
                    if (pLife[i] <= 0f || isOutOfBounds(pX[i], pY[i])) {
                        recycledCount++;
                        deactivateSlot(i);
                        continue;
                    }
                    float ratio = pLife[i] / pMaxLife[i];
                    float fade = ratio > 0.35f ? 1f : (ratio / 0.35f);
                    // Lấp lánh nhẹ như tàn pháo rơi ở cuối vòng đời
                    if (ratio < 0.42f) {
                        float tw = 0.65f + 0.35f * (float) Math.sin(simTimeSec * pFreq[i] + pPhase[i]);
                        fade *= tw;
                    }
                    pAlpha[i] = fireworkAlpha(pX[i], pY[i], pBaseAlpha[i] * fade);
                    break;
                }

                case KIND_LANTERN: {
                    float sway = (float) Math.sin(simTimeSec * pFreq[i] + pPhase[i]) * pAmp[i];
                    pX[i] += (pVx[i] + sway) * dt;
                    pY[i] += pVy[i] * dt;
                    pAngle[i] = (float) Math.sin(simTimeSec * pFreq[i] + pPhase[i]) * 6.5f;
                    if (pY[i] < -54f || pX[i] < -EDGE_MARGIN || pX[i] > width + EDGE_MARGIN) {
                        recycledCount++;
                        if (activeCount > limit) {
                            deactivateSlot(i);
                        } else {
                            initLanternSlot(i, false);
                        }
                        continue;
                    }
                    float flicker = 0.88f + 0.12f * (float) Math.sin(simTimeSec * 4.5f + pPhase[i]);
                    float topFade = pY[i] < 48f ? Math.max(0f, (pY[i] + 24f) / 72f) : 1f;
                    pAlpha[i] = computeEffectiveAlpha(pX[i], pY[i], pBaseAlpha[i] * flicker * topFade);
                    break;
                }

                case KIND_FIREFLY: {
                    float curveX = (float) Math.sin(simTimeSec * 1.1f + pPhase[i]) * pAmp[i];
                    float curveY = (float) Math.cos(simTimeSec * 0.9f + pPhase[i] * 1.3f) * (pAmp[i] * 0.75f);
                    pX[i] += (pVx[i] + curveX) * dt;
                    pY[i] += (pVy[i] + curveY) * dt;
                    pLife[i] -= dt;
                    if (pLife[i] <= 0f || isOutOfBounds(pX[i], pY[i])) {
                        recycledCount++;
                        if (activeCount > limit) {
                            deactivateSlot(i);
                        } else {
                            initFireflySlot(i, false);
                        }
                        continue;
                    }
                    float pulse = 0.28f + 0.72f * (0.5f + 0.5f * (float) Math.sin(simTimeSec * pFreq[i] + pPhase[i]));
                    float lifeRatio = pLife[i] / pMaxLife[i];
                    float env = lifeRatio < 0.15f ? (lifeRatio / 0.15f)
                            : (lifeRatio > 0.85f ? ((1f - lifeRatio) / 0.15f) : 1f);
                    pAlpha[i] = computeEffectiveAlpha(pX[i], pY[i], pBaseAlpha[i] * pulse * env);
                    break;
                }

                case KIND_STAR: {
                    float twinkle = 0.25f + 0.75f * (0.5f + 0.5f * (float) Math.sin(simTimeSec * pFreq[i] + pPhase[i]));
                    pAlpha[i] = computeEffectiveAlpha(pX[i], pY[i], pBaseAlpha[i] * twinkle);
                    break;
                }

                case KIND_SHOOTING_STAR: {
                    pX[i] += pVx[i] * dt;
                    pY[i] += pVy[i] * dt;
                    pPrevX[i] = pX[i] - pVx[i] * 0.18f;
                    pPrevY[i] = pY[i] - pVy[i] * 0.18f;
                    pLife[i] -= dt;
                    if (pLife[i] <= 0f || isOutOfBounds(pX[i], pY[i])) {
                        recycledCount++;
                        deactivateSlot(i);
                        continue;
                    }
                    float ratio = pLife[i] / pMaxLife[i];
                    float env = ratio > 0.8f ? ((1f - ratio) / 0.2f) : ratio;
                    pAlpha[i] = computeEffectiveAlpha(pX[i], pY[i], pBaseAlpha[i] * env);
                    break;
                }

                case KIND_GOLD_STAR: {
                    float sway = (float) Math.sin(simTimeSec * pFreq[i] * 0.6f + pPhase[i]) * pAmp[i];
                    pX[i] += (pVx[i] + sway) * dt;
                    pY[i] += pVy[i] * dt;
                    pAngle[i] = wrapAngle(pAngle[i] + pSpin[i] * dt);
                    pFlip[i] = (float) Math.cos(simTimeSec * pFreq[i] + pPhase[i]);
                    if (pY[i] > height + 32f || pX[i] < -EDGE_MARGIN || pX[i] > width + EDGE_MARGIN) {
                        recycledCount++;
                        if (activeCount > limit) {
                            deactivateSlot(i);
                        } else {
                            initGoldStarSlot(i, false);
                        }
                        continue;
                    }
                    float shimmer = 0.72f + 0.28f * Math.abs(pFlip[i]);
                    pAlpha[i] = computeEffectiveAlpha(pX[i], pY[i], pBaseAlpha[i] * shimmer);
                    break;
                }

                case KIND_CONFETTI: {
                    float sway = (float) Math.sin(simTimeSec * pFreq[i] * 0.55f + pPhase[i]) * pAmp[i];
                    pX[i] += (pVx[i] + sway) * dt;
                    pY[i] += pVy[i] * dt;
                    pAngle[i] = wrapAngle(pAngle[i] + pSpin[i] * dt);
                    pFlip[i] = (float) Math.cos(simTimeSec * pFreq[i] + pPhase[i]);
                    if (pY[i] > height + 32f || pX[i] < -EDGE_MARGIN || pX[i] > width + EDGE_MARGIN) {
                        recycledCount++;
                        if (activeCount > limit) {
                            deactivateSlot(i);
                        } else {
                            initConfettiSlot(i, false);
                        }
                        continue;
                    }
                    float shimmer = 0.72f + 0.28f * Math.abs(pFlip[i]);
                    pAlpha[i] = computeEffectiveAlpha(pX[i], pY[i], pBaseAlpha[i] * shimmer);
                    break;
                }

                case KIND_ROSE_PETAL: {
                    float flutter = (float) Math.sin(simTimeSec * pFreq[i] + pPhase[i]) * pAmp[i];
                    pX[i] += (pVx[i] + flutter) * dt;
                    pY[i] += (pVy[i] + (float) Math.cos(simTimeSec * pFreq[i] * 0.7f + pPhase[i]) * 10f) * dt;
                    pAngle[i] = wrapAngle(pAngle[i] + pSpin[i] * dt);
                    pFlip[i] = (float) Math.cos(simTimeSec * pFreq[i] + pPhase[i]);
                    if (pY[i] > height + 32f || pX[i] > width + EDGE_MARGIN || pX[i] < -EDGE_MARGIN) {
                        recycledCount++;
                        if (activeCount > limit) {
                            deactivateSlot(i);
                        } else {
                            initRosePetalSlot(i, pLayer[i], false);
                        }
                        continue;
                    }
                    pAlpha[i] = computeEffectiveAlpha(pX[i], pY[i], pBaseAlpha[i]);
                    break;
                }

                case KIND_LAC_BIRD: {
                    float glideY = (float) Math.sin(simTimeSec * pFreq[i] + pPhase[i]) * pAmp[i];
                    pX[i] += pVx[i] * dt;
                    pY[i] += (pVy[i] + glideY) * dt;
                    pAngle[i] = (float) Math.cos(simTimeSec * pFreq[i] + pPhase[i]) * 5.0f;
                    if (pX[i] > width + EDGE_MARGIN || pY[i] < -EDGE_MARGIN || pY[i] > height + EDGE_MARGIN) {
                        recycledCount++;
                        if (activeCount > limit) {
                            deactivateSlot(i);
                        } else {
                            initLacBirdSlot(i, false);
                        }
                        continue;
                    }
                    pAlpha[i] = computeEffectiveAlpha(pX[i], pY[i], pBaseAlpha[i]);
                    break;
                }

                case KIND_BALLOON: {
                    float sway = (float) Math.sin(simTimeSec * pFreq[i] + pPhase[i]) * pAmp[i];
                    pX[i] += (pVx[i] + sway) * dt;
                    pY[i] += pVy[i] * dt;
                    pAngle[i] = (float) Math.sin(simTimeSec * pFreq[i] + pPhase[i]) * 7.0f;
                    if (pY[i] < -54f || pX[i] < -EDGE_MARGIN || pX[i] > width + EDGE_MARGIN) {
                        recycledCount++;
                        if (activeCount > limit) {
                            deactivateSlot(i);
                        } else {
                            initBalloonSlot(i, false);
                        }
                        continue;
                    }
                    pAlpha[i] = computeEffectiveAlpha(pX[i], pY[i], pBaseAlpha[i]);
                    break;
                }

                case KIND_BUBBLE: {
                    float wobble = (float) Math.sin(simTimeSec * pFreq[i] + pPhase[i]) * pAmp[i];
                    pX[i] += (pVx[i] + wobble) * dt;
                    pY[i] += pVy[i] * dt;
                    if (pY[i] < -42f || pX[i] < -EDGE_MARGIN || pX[i] > width + EDGE_MARGIN) {
                        recycledCount++;
                        if (activeCount > limit) {
                            deactivateSlot(i);
                        } else {
                            initBubbleSlot(i, false);
                        }
                        continue;
                    }
                    float shimmer = 0.78f + 0.22f * (float) Math.sin(simTimeSec * 3.0f + pPhase[i]);
                    pAlpha[i] = computeEffectiveAlpha(pX[i], pY[i], pBaseAlpha[i] * shimmer);
                    break;
                }

                case KIND_LOTUS_LANTERN: {
                    float bobY = (float) Math.sin(simTimeSec * pFreq[i] + pPhase[i]) * pAmp[i];
                    pX[i] += pVx[i] * dt;
                    pY[i] += bobY * dt;
                    pAngle[i] = (float) Math.sin(simTimeSec * pFreq[i] + pPhase[i]) * 3.5f;
                    if (pX[i] > width + EDGE_MARGIN || pY[i] < -EDGE_MARGIN || pY[i] > height + EDGE_MARGIN) {
                        recycledCount++;
                        if (activeCount > limit) {
                            deactivateSlot(i);
                        } else {
                            initLotusLanternSlot(i, false);
                        }
                        continue;
                    }
                    float flicker = 0.88f + 0.12f * (float) Math.sin(simTimeSec * 4.2f + pPhase[i]);
                    pAlpha[i] = computeEffectiveAlpha(pX[i], pY[i], pBaseAlpha[i] * flicker);
                    break;
                }

                case KIND_LOTUS_PETAL: {
                    float flutter = (float) Math.sin(simTimeSec * pFreq[i] + pPhase[i]) * pAmp[i];
                    pX[i] += (pVx[i] + flutter) * dt;
                    pY[i] += pVy[i] * dt;
                    pAngle[i] = wrapAngle(pAngle[i] + pSpin[i] * dt);
                    pFlip[i] = (float) Math.cos(simTimeSec * pFreq[i] + pPhase[i]);
                    if (pY[i] > height + 32f || pX[i] > width + EDGE_MARGIN || pX[i] < -EDGE_MARGIN) {
                        recycledCount++;
                        if (activeCount > limit) {
                            deactivateSlot(i);
                        } else {
                            initLotusPetalSlot(i, false);
                        }
                        continue;
                    }
                    pAlpha[i] = computeEffectiveAlpha(pX[i], pY[i], pBaseAlpha[i]);
                    break;
                }

                case KIND_PAPER_PLANE: {
                    float dy = pVy[i] + (float) Math.sin(simTimeSec * pFreq[i] + pPhase[i]) * pAmp[i];
                    pX[i] += pVx[i] * dt;
                    pY[i] += dy * dt;
                    pPrevX[i] = pX[i] - pVx[i] * 0.22f;
                    pPrevY[i] = pY[i] - dy * 0.22f;
                    pAngle[i] = (float) Math.toDegrees(Math.atan2(dy, pVx[i]));
                    if (pX[i] > width + EDGE_MARGIN || pY[i] < -EDGE_MARGIN || pY[i] > height + EDGE_MARGIN) {
                        recycledCount++;
                        if (activeCount > limit) {
                            deactivateSlot(i);
                        } else {
                            initPaperPlaneSlot(i, false);
                        }
                        continue;
                    }
                    pAlpha[i] = computeEffectiveAlpha(pX[i], pY[i], pBaseAlpha[i]);
                    break;
                }

                case KIND_HEART: {
                    float sway = (float) Math.sin(simTimeSec * pFreq[i] + pPhase[i]) * pAmp[i];
                    pX[i] += (pVx[i] + sway) * dt;
                    pY[i] += pVy[i] * dt;
                    pAngle[i] = (float) Math.sin(simTimeSec * pFreq[i] + pPhase[i]) * 9.0f;
                    if (pY[i] < -48f || pX[i] < -EDGE_MARGIN || pX[i] > width + EDGE_MARGIN) {
                        recycledCount++;
                        if (activeCount > limit) {
                            deactivateSlot(i);
                        } else {
                            initHeartSlot(i, false);
                        }
                        continue;
                    }
                    float pulse = 0.85f + 0.15f * (float) Math.sin(simTimeSec * 3.2f + pPhase[i]);
                    pAlpha[i] = computeEffectiveAlpha(pX[i], pY[i], pBaseAlpha[i] * pulse);
                    break;
                }

                default:
                    deactivateSlot(i);
                    break;
            }
        }
    }

    // ===== Tính alpha an toàn theo vùng neo & bảng màu ngày/đêm =====

    /** Pháo hoa ở mức FULL (25 s đầu, xe đứng yên): trên ô phải cho sáng tới 75% thay vì 30%; vùng chữ hero vẫn theo trần cũ. */
    static final float RIGHT_FIREWORK_CAP = 0.75f;
    private float fireworkAlpha(float x, float y, float baseAlpha) {
        if (fullMode && isInRight(x, y) && !isInHero(x, y)) return Math.min(clamp(baseAlpha, 0f, 1f), RIGHT_FIREWORK_CAP);
        return computeEffectiveAlpha(x, y, baseAlpha);
    }

    /**
     * Tính alpha hiệu dụng (0..1):
     * - Chế độ CALM dịu hơn (nhân 0.72).
     * - Hạt nằm trong vùng hero: luôn <= 0.45 (45%).
     * - Hạt nằm trong vùng right (lịch/nhạc): luôn <= 0.30 (30%).
     */
    public float computeEffectiveAlpha(float x, float y, float baseAlpha) {
        float a = clamp(baseAlpha, 0f, 1f);
        if (!fullMode) {
            a *= 0.72f;
        }
        float zoneCap = 1.0f;
        if (isInHero(x, y)) {
            zoneCap = HERO_ALPHA_CAP;
        }
        if (isInRight(x, y) && RIGHT_ALPHA_CAP < zoneCap) {
            zoneCap = RIGHT_ALPHA_CAP;
        }
        if (zoneCap < 1.0f) {
            a = Math.min(a * zoneCap, zoneCap);
        }
        return clamp(a, 0f, 1f);
    }

    private void refreshAllAlphas() {
        for (int i = 0; i < CAPACITY; i++) {
            if (pKind[i] == KIND_NONE) continue;
            pAlpha[i] = computeEffectiveAlpha(pX[i], pY[i], pBaseAlpha[i]);
        }
        for (int i = 0; i < MAX_FLASHES; i++) {
            if (flashLife[i] > 0f && flashMaxLife[i] > 0f) {
                float t = flashLife[i] / flashMaxLife[i];
                flashAlpha[i] = computeEffectiveAlpha(flashX[i], flashY[i], 0.52f * t * t);
            }
        }
    }

    private void recolorActiveParticles() {
        for (int i = 0; i < CAPACITY; i++) {
            int k = pKind[i];
            if (k == KIND_NONE) continue;
            switch (k) {
                case KIND_SNOW:
                    pColor[i] = day ? 0xFFCFE8FF : 0xFFFFFFFF;
                    break;
                case KIND_MAI_PETAL:
                case KIND_DAO_PETAL:
                    pColor[i] = petalColor(k, day);
                    break;
                case KIND_ROCKET:
                case KIND_SPARK:
                    pColor[i] = pickFireworkColor();
                    break;
                case KIND_LANTERN: {
                    int[] pal = day ? TT_LANTERN_DAY : TT_LANTERN_NIGHT;
                    pColor[i] = pal[i % pal.length];
                    break;
                }
                case KIND_FIREFLY:
                    pColor[i] = day ? 0xFFB87800 : 0xFFFFEE7A;
                    break;
                case KIND_STAR:
                    pColor[i] = day ? 0xFFC48600 : 0xFFFFF5CC;
                    break;
                case KIND_SHOOTING_STAR:
                    pColor[i] = day ? 0xFFD48800 : 0xFFFFF8DC;
                    break;
                case KIND_GOLD_STAR:
                    pColor[i] = day ? 0xFFD09000 : 0xFFFFDF3B;
                    break;
                case KIND_CONFETTI: {
                    int[] pal = day ? CONFETTI_DAY : CONFETTI_NIGHT;
                    pColor[i] = pal[pLayer[i] % pal.length];
                    break;
                }
                case KIND_ROSE_PETAL:
                    pColor[i] = pickRoseColor(pLayer[i], day);
                    break;
                case KIND_LAC_BIRD:
                    pColor[i] = day ? (pLayer[i] == 0 ? 0xFFA67322 : 0xFF8A5A10)
                                    : (pLayer[i] == 0 ? 0xFFD4A44C : 0xFFF2C974);
                    break;
                case KIND_BALLOON: {
                    int[] pal = day ? BALLOON_DAY : BALLOON_NIGHT;
                    pColor[i] = pal[pLayer[i] % pal.length];
                    break;
                }
                case KIND_BUBBLE:
                    pColor[i] = day ? 0xFF3592C4 : 0xFFAEEBFF;
                    break;
                case KIND_LOTUS_LANTERN:
                    pColor[i] = day ? 0xFFA84DA8 : 0xFFEBA8EB;
                    break;
                case KIND_LOTUS_PETAL:
                    pColor[i] = day ? 0xFF9C3E9C : 0xFFEBA8EB;
                    break;
                case KIND_PAPER_PLANE:
                    pColor[i] = day ? 0xFF1765A3 : 0xFFEAF6FF;
                    break;
                case KIND_HEART:
                    pColor[i] = day ? (pLayer[i] == 0 ? 0xFFC9245B : 0xFFE05288)
                                    : (pLayer[i] == 0 ? 0xFFFF72A4 : 0xFFFFA8CA);
                    break;
                default:
                    break;
            }
        }
    }

    private int[] activeFireworkPalette() {
        if (holiday == HolidayTheme.QUOCKHANH || holiday == HolidayTheme.LE_30_4) {
            return day ? QK_DAY_COLS : QK_NIGHT_COLS;
        }
        if (holiday == HolidayTheme.TET_DUONG) {
            return day ? NY_DAY_COLS : NY_NIGHT_COLS;
        }
        if (holiday == HolidayTheme.WEDDING) {
            return day ? WED_FW_DAY : WED_FW_NIGHT;
        }
        return day ? TET_DAY_COLS : TET_NIGHT_COLS;
    }

    private int pickFireworkColor() {
        int[] pal = activeFireworkPalette();
        return pal[rng.nextInt(pal.length)];
    }

    private int pickContrastingFireworkColor(int mainColor) {
        int[] pal = activeFireworkPalette();
        for (int tries = 0; tries < 6; tries++) {
            int c = pal[rng.nextInt(pal.length)];
            if (c != mainColor) return c;
        }
        return pal[0] == mainColor ? pal[1] : pal[0];
    }

    private int pickRoseColor(int layer, boolean isDay) {
        int[] pal;
        if (layer == 1) pal = isDay ? ROSE_2010_DAY : ROSE_2010_NIGHT;
        else if (layer == 2) pal = isDay ? ROSE_WED_DAY : ROSE_WED_NIGHT;
        else if (layer == 3) pal = isDay ? FLOWER_2011_DAY : FLOWER_2011_NIGHT;
        else pal = isDay ? ROSE_83_DAY : ROSE_83_NIGHT;
        return pal[rng.nextInt(pal.length)];
    }

    private static int petalColor(int kind, boolean isDay) {
        if (kind == KIND_MAI_PETAL) {
            return isDay ? 0xFFE09E00 : 0xFFFFD644;
        }
        return isDay ? 0xFFD6457C : 0xFFFF8BB5;
    }

    private boolean isOutOfBounds(float x, float y) {
        return x < -EDGE_MARGIN || x > width + EDGE_MARGIN
                || y < -EDGE_MARGIN || y > height + EDGE_MARGIN;
    }

    private float randRange(float min, float max) {
        if (max <= min) return min;
        return min + rng.nextFloat() * (max - min);
    }

    private static float clamp(float v, float lo, float hi) {
        if (v < lo) return lo;
        if (v > hi) return hi;
        return v;
    }

    private static float wrapAngle(float deg) {
        float a = deg % 360f;
        return a < 0f ? a + 360f : a;
    }

    // ===== API chỉ-đọc cho Java2D preview & kiểm thử =====

    public IntBuffer getKindBuffer() { return roKind; }
    public IntBuffer getLayerBuffer() { return roLayer; }
    public IntBuffer getColorBuffer() { return roColor; }
    public FloatBuffer getXBuffer() { return roX; }
    public FloatBuffer getYBuffer() { return roY; }
    public FloatBuffer getPrevXBuffer() { return roPrevX; }
    public FloatBuffer getPrevYBuffer() { return roPrevY; }
    public FloatBuffer getSizeBuffer() { return roSize; }
    public FloatBuffer getAngleBuffer() { return roAngle; }
    public FloatBuffer getAlphaBuffer() { return roAlpha; }
    public FloatBuffer getLifeBuffer() { return roLife; }
    public FloatBuffer getMaxLifeBuffer() { return roMaxLife; }
    public FloatBuffer getFlipBuffer() { return roFlip; }

    public FloatBuffer getFlashXBuffer() { return roFlashX; }
    public FloatBuffer getFlashYBuffer() { return roFlashY; }
    public FloatBuffer getFlashRadiusBuffer() { return roFlashRadius; }
    public FloatBuffer getFlashAlphaBuffer() { return roFlashAlpha; }
    public IntBuffer getFlashColorBuffer() { return roFlashColor; }

    public boolean isActive(int index) { return pKind[index] != KIND_NONE; }
    public int getKind(int index) { return pKind[index]; }
    public int getLayer(int index) { return pLayer[index]; }
    public int getColor(int index) { return pColor[index]; }
    public float getX(int index) { return pX[index]; }
    public float getY(int index) { return pY[index]; }
    public float getPrevX(int index) { return pPrevX[index]; }
    public float getPrevY(int index) { return pPrevY[index]; }
    public float getVx(int index) { return pVx[index]; }
    public float getVy(int index) { return pVy[index]; }
    public float getSize(int index) { return pSize[index]; }
    public float getAngle(int index) { return pAngle[index]; }
    public float getAlpha(int index) { return pAlpha[index]; }
    public float getLife(int index) { return pLife[index]; }
    public float getMaxLife(int index) { return pMaxLife[index]; }
    public float getFlip(int index) { return pFlip[index]; }

    public int getFlashCapacity() { return MAX_FLASHES; }
    public float getFlashX(int index) { return flashX[index]; }
    public float getFlashY(int index) { return flashY[index]; }
    public float getFlashRadius(int index) { return flashRadius[index]; }
    public float getFlashAlpha(int index) { return flashAlpha[index]; }
    public int getFlashColor(int index) { return flashColor[index]; }
    public float getFlashLife(int index) { return flashLife[index]; }
}

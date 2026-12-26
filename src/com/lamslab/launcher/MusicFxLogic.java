package com.lamslab.launcher;

import java.util.Random;

/**
 * Logic thuần Java cho hiệu ứng widget nhạc & hàng đợi "Tiếp theo" (2.3.64 – T09).
 * 16 hiệu ứng neon có nền hình minh hoạ (1..16), mặc định Ngẫu nhiên (MODE_RANDOM = 0), Tắt (-1).
 * Không phụ thuộc Android SDK để test trực tiếp bằng javac/java trên Mac.
 */
public final class MusicFxLogic {
    public static final int MODE_OFF = -1;
    public static final int MODE_RANDOM = 0;

    // 16 hiệu ứng neon có nền hình minh hoạ (đánh số lại 1..16)
    public static final int MODE_NEON_CAT_EARS = 1;
    public static final int MODE_RAINBOW_RING = 2;
    public static final int MODE_ECLIPSE = 3;
    public static final int MODE_VINYL = 4;
    public static final int MODE_WAVE_WINGS = 5;
    public static final int MODE_NEON_EQ = 6;
    public static final int MODE_FIREWORKS = 7;
    public static final int MODE_STAGE_LIGHTS = 8;
    public static final int MODE_LASER_FAN = 9;
    public static final int MODE_SPEAKER_BUMP = 10;
    public static final int MODE_CONFETTI = 11;
    public static final int MODE_SYNTH_GRID = 12;
    public static final int MODE_SONIC_RINGS = 13;
    public static final int MODE_AURORA = 14;
    public static final int MODE_HEART_NEON = 15;
    public static final int MODE_GALAXY = 16;

    public static final int MIN_FX_MODE = MODE_NEON_CAT_EARS;
    public static final int MAX_FX_MODE = MODE_GALAXY;
    public static final int FX_COUNT = 16;
    public static final int DEFAULT_MODE = MODE_RANDOM;

    public static final String PREF_KEY = "music_fx";
    public static final String PREF_USER_SET_KEY = "music_fx_user";
    public static final String PREF_VERSION_KEY = "music_fx_ver";
    public static final int PREF_VERSION_NEON16 = 2;
    public static final int RECENT_HISTORY_LIMIT = 3;

    // Nền hình minh hoạ fx_bg_1..24: chuyển mờ 500 ms, bài dài đổi ảnh sau 60 s nếu < 40 km/h
    public static final int MAX_SCENE_BGS = 24;
    public static final long BG_CROSSFADE_MS = 500L;
    public static final long BG_LONG_TRACK_ROTATE_MS = 60000L;

    // An toàn lái: không chớp > 3 lần/s, flash ≤ 2.5 lần/s, đêm ≤ 80% alpha
    public static final long BEAT_MIN_INTERVAL_MS = 350L;
    public static final long FLASH_MIN_INTERVAL_MS = 400L;
    public static final int NIGHT_MAX_ALPHA = 204;

    public static final int TIER_FULL = 0;      // < 40 km/h
    public static final int TIER_CALM = 1;      // 40..79 km/h
    public static final int TIER_MINIMAL = 2;   // >= 80 km/h

    /** Khớp MediaSession.QueueItem.UNKNOWN_ID = -1. */
    public static final long UNKNOWN_QUEUE_ID = -1L;

    /** Thứ tự hiển thị trong hộp chọn (1 danh sách phẳng, không chia nhóm): Ngẫu nhiên + 16 FX + Tắt. */
    public static final int[] DIALOG_MODES = {
        MODE_RANDOM,
        MODE_NEON_CAT_EARS, MODE_RAINBOW_RING, MODE_ECLIPSE, MODE_VINYL,
        MODE_WAVE_WINGS, MODE_NEON_EQ, MODE_FIREWORKS, MODE_STAGE_LIGHTS,
        MODE_LASER_FAN, MODE_SPEAKER_BUMP, MODE_CONFETTI, MODE_SYNTH_GRID,
        MODE_SONIC_RINGS, MODE_AURORA, MODE_HEART_NEON, MODE_GALAXY,
        MODE_OFF
    };

    public static final String[] DIALOG_LABELS = {
        "Ngẫu nhiên (mặc định · đổi khi chuyển bài)",
        "1 · Tai mèo neon",
        "2 · Vòng phổ cầu vồng",
        "3 · Nhật thực",
        "4 · Đĩa than neon",
        "5 · Cánh sóng",
        "6 · Cột EQ neon",
        "7 · Pháo hoa",
        "8 · Đèn sân khấu",
        "9 · Tia laser",
        "10 · Loa rung",
        "11 · Confetti",
        "12 · Sàn nhảy synthwave",
        "13 · Vòng sóng âm",
        "14 · Cực quang",
        "15 · Trái tim",
        "16 · Thiên hà",
        "Tắt hiệu ứng (sóng cột tĩnh nhẹ)"
    };

    /** Tên ngắn theo chỉ số 0..16 (0 = Ngẫu nhiên, 1..16 = FX1..FX16). */
    private static final String[] SHORT_NAMES = {
        "Ngẫu nhiên",
        "Tai mèo neon",
        "Vòng phổ cầu vồng",
        "Nhật thực",
        "Đĩa than neon",
        "Cánh sóng",
        "Cột EQ neon",
        "Pháo hoa",
        "Đèn sân khấu",
        "Tia laser",
        "Loa rung",
        "Confetti",
        "Sàn nhảy synthwave",
        "Vòng sóng âm",
        "Cực quang",
        "Trái tim",
        "Thiên hà"
    };

    private MusicFxLogic() {}

    public static int clampMode(int mode) {
        if (mode < MODE_OFF || mode > MAX_FX_MODE) return DEFAULT_MODE;
        return mode;
    }

    /**
     * Chuyển đổi 1 lần từ thang cũ 1..30 sang thang mới 1..16.
     * MODE_OFF (-1) và MODE_RANDOM (0) giữ nguyên giá trị; các mode cũ không có trong bảng chuyển sang MODE_RANDOM.
     */
    public static int migrateLegacyMode(int oldMode) {
        if (oldMode == MODE_OFF) return MODE_OFF;
        if (oldMode == MODE_RANDOM) return MODE_RANDOM;
        switch (oldMode) {
            case 27: return MODE_NEON_CAT_EARS;  // 1
            case 29: return MODE_RAINBOW_RING;   // 2
            case 28: return MODE_ECLIPSE;        // 3
            case 2:  return MODE_VINYL;          // 4
            case 5:  return MODE_WAVE_WINGS;     // 5
            case 20: return MODE_NEON_EQ;        // 6
            case 19: return MODE_FIREWORKS;      // 7
            case 17: return MODE_STAGE_LIGHTS;   // 8
            case 23: return MODE_LASER_FAN;      // 9
            case 18: return MODE_SPEAKER_BUMP;   // 10
            case 25: return MODE_CONFETTI;       // 11
            case 22: return MODE_SYNTH_GRID;     // 12
            case 26: return MODE_SONIC_RINGS;    // 13
            case 1:  return MODE_AURORA;         // 14
            default: return MODE_RANDOM;
        }
    }

    /**
     * Xác định chế độ hiệu lực từ SharedPreferences có kiểm khoá phiên bản để không chuyển hai lần:
     * - Nếu người dùng chưa từng tự chọn (music_fx_user == false) → MODE_RANDOM (0).
     * - Nếu storedVersion < PREF_VERSION_NEON16 → chuyển 1 lần từ thang 1..30 sang 1..16.
     * - Nếu đã ở phiên bản mới → giữ nguyên giá trị đã lưu (clamp về -1..16).
     */
    public static int resolvePrefMode(int storedMode, boolean userChosen, int storedVersion) {
        if (!userChosen) return MODE_RANDOM;
        if (storedVersion < PREF_VERSION_NEON16) {
            return migrateLegacyMode(storedMode);
        }
        return clampMode(storedMode);
    }

    /** Overload cho pref đã ở phiên bản hiện tại. */
    public static int resolvePrefMode(int storedMode, boolean userChosen) {
        return resolvePrefMode(storedMode, userChosen, PREF_VERSION_NEON16);
    }

    public static boolean isVisualFx(int mode) {
        return mode >= MIN_FX_MODE && mode <= MAX_FX_MODE;
    }

    /** Mọi hiệu ứng 1..16 đều dùng nền hình minh hoạ (không ảnh → thành phố neon vẽ tay). */
    public static boolean usesSceneBg(int mode) {
        return isVisualFx(mode);
    }

    /** Bài dài: 60 s đổi ảnh 1 lần nếu đang phát, có >1 ảnh và xe < 40 km/h. */
    public static boolean shouldRotateBgOnLongTrack(long elapsedSinceLastBgMs, float speedKmh, boolean playing, int bgCount) {
        return playing
                && bgCount > 1
                && speedTier(speedKmh) == TIER_FULL
                && elapsedSinceLastBgMs >= BG_LONG_TRACK_ROTATE_MS;
    }

    public static String modeName(int mode) {
        int m = clampMode(mode);
        if (m == MODE_OFF) return "Tắt hiệu ứng";
        return SHORT_NAMES[m];
    }

    public static String modeLabel(int mode) {
        int m = clampMode(mode);
        if (m == MODE_OFF) return "Tắt hiệu ứng";
        if (m == MODE_RANDOM) return "Ngẫu nhiên";
        return m + " · " + SHORT_NAMES[m];
    }

    public static int dialogIndexForMode(int mode) {
        int m = clampMode(mode);
        for (int i = 0; i < DIALOG_MODES.length; i++) {
            if (DIALOG_MODES[i] == m) return i;
        }
        return 0; // MODE_RANDOM
    }

    public static int modeForDialogIndex(int idx) {
        if (idx < 0 || idx >= DIALOG_MODES.length) return DEFAULT_MODE;
        return DIALOG_MODES[idx];
    }

    /**
     * Vòng bấm chuyển hiệu ứng tuần tự:
     * 1 → 2 → … → 16 → Ngẫu nhiên (0) → 1.
     * Nếu đang Tắt hiệu ứng (-1) hoặc giá trị lạ → chuyển sang 1.
     */
    public static int nextCycleMode(int currentPrefMode) {
        int m = clampMode(currentPrefMode);
        if (m >= MIN_FX_MODE && m < MAX_FX_MODE) return m + 1;
        if (m == MAX_FX_MODE) return MODE_RANDOM;
        return MIN_FX_MODE;
    }

    /**
     * Chọn hiệu ứng ngẫu nhiên trong [1..16] KHÁC hiệu ứng đang chạy (nếu đang trong 1..16).
     * Dùng rawPick bất kỳ (int) để kiểm thử tất định không phụ thuộc Random.
     */
    public static int pickRandomFx(int currentActiveFx, int rawPick) {
        if (isVisualFx(currentActiveFx)) {
            int avail = FX_COUNT - 1;
            int step = ((rawPick % avail) + avail) % avail;
            int candidate = MIN_FX_MODE + step;
            if (candidate >= currentActiveFx) candidate++;
            return candidate;
        }
        int step = ((rawPick % FX_COUNT) + FX_COUNT) % FX_COUNT;
        return MIN_FX_MODE + step;
    }

    /** Chọn hiệu ứng ngẫu nhiên bằng java.util.Random, luôn khác hiệu ứng đang chạy. */
    public static int pickRandomFx(int currentActiveFx, Random rng) {
        int avail = isVisualFx(currentActiveFx) ? (FX_COUNT - 1) : FX_COUNT;
        int raw = rng != null ? rng.nextInt(avail) : 0;
        return pickRandomFx(currentActiveFx, raw);
    }

    /**
     * Chọn hiệu ứng ngẫu nhiên trong [1..16], tránh lặp các hiệu ứng trong recentHistory[0..recentCount-1]
     * (tối đa RECENT_HISTORY_LIMIT = 3 bài gần nhất, không cấp phát bộ nhớ).
     */
    public static int pickRandomFxAvoiding(int[] recentHistory, int recentCount, int rawPick) {
        long excludedMask = 0L;
        int excludedCount = 0;
        if (recentHistory != null && recentCount > 0) {
            int lim = Math.min(recentCount, recentHistory.length);
            for (int i = 0; i < lim && excludedCount < FX_COUNT - 1; i++) {
                int fx = recentHistory[i];
                if (isVisualFx(fx)) {
                    long bit = 1L << fx;
                    if ((excludedMask & bit) == 0L) {
                        excludedMask |= bit;
                        excludedCount++;
                    }
                }
            }
        }
        int avail = FX_COUNT - excludedCount;
        int ord = ((rawPick % avail) + avail) % avail;
        for (int m = MIN_FX_MODE; m <= MAX_FX_MODE; m++) {
            if ((excludedMask & (1L << m)) == 0L) {
                if (ord == 0) return m;
                ord--;
            }
        }
        return MIN_FX_MODE;
    }

    /** Chọn hiệu ứng ngẫu nhiên tránh lặp các bài gần nhất bằng java.util.Random. */
    public static int pickRandomFxAvoiding(int[] recentHistory, int recentCount, Random rng) {
        long excludedMask = 0L;
        int excludedCount = 0;
        if (recentHistory != null && recentCount > 0) {
            int lim = Math.min(recentCount, recentHistory.length);
            for (int i = 0; i < lim && excludedCount < FX_COUNT - 1; i++) {
                int fx = recentHistory[i];
                if (isVisualFx(fx)) {
                    long bit = 1L << fx;
                    if ((excludedMask & bit) == 0L) {
                        excludedMask |= bit;
                        excludedCount++;
                    }
                }
            }
        }
        int avail = FX_COUNT - excludedCount;
        int raw = rng != null ? rng.nextInt(avail) : 0;
        return pickRandomFxAvoiding(recentHistory, recentCount, raw);
    }

    /**
     * Đẩy hiệu ứng mới vào đầu mảng lịch sử gần nhất (không cấp phát).
     * Trả về số phần tử hợp lệ mới trong mảng.
     */
    public static int pushRecentFx(int[] buf, int currentCount, int fx) {
        if (buf == null || buf.length == 0 || !isVisualFx(fx)) {
            return Math.max(0, currentCount);
        }
        int c = Math.max(0, Math.min(currentCount, buf.length));
        if (c > 0 && buf[0] == fx) return c;
        int newCount = Math.min(buf.length, c + 1);
        for (int i = newCount - 1; i > 0; i--) {
            buf[i] = buf[i - 1];
        }
        buf[0] = fx;
        return newCount;
    }

    /** Kiểm tra metadata đổi tên bài (chỉ tính khi cả tên cũ và tên mới đều khác rỗng và khác nhau). */
    public static boolean isTrackTitleChanged(String prevTitle, String newTitle) {
        if (prevTitle == null || newTitle == null) return false;
        String p = prevTitle.trim();
        String n = newTitle.trim();
        return p.length() > 0 && n.length() > 0 && !p.equals(n);
    }

    /** Phân tầng an toàn lái xe theo tốc độ (km/h). */
    public static int speedTier(float speedKmh) {
        if (Float.isNaN(speedKmh) || speedKmh < 40f) return TIER_FULL;
        if (speedKmh < 80f) return TIER_CALM;
        return TIER_MINIMAL;
    }

    /** Hệ số biên độ chuyển động: <40 -> 1.0, 40..79 -> 0.5, >=80 -> 0.15. */
    public static float amplitudeScale(float speedKmh) {
        int tier = speedTier(speedKmh);
        if (tier == TIER_FULL) return 1.0f;
        if (tier == TIER_CALM) return 0.5f;
        return 0.15f;
    }

    /** Chu kỳ vẽ khung hình (ms): <40 -> 33ms (~30fps), 40..79 -> 42ms (~24fps), >=80 -> 66ms (~15fps). */
    public static long frameDelayMs(float speedKmh) {
        int tier = speedTier(speedKmh);
        if (tier == TIER_FULL) return 33L;
        if (tier == TIER_CALM) return 42L;
        return 66L;
    }

    /** Hệ số tốc độ xoay đĩa / chuyển động: <40 -> 1.0, 40..79 -> 0.5, >=80 -> 0.0 (đứng yên). */
    public static float vinylSpinScale(float speedKmh) {
        int tier = speedTier(speedKmh);
        if (tier == TIER_FULL) return 1.0f;
        if (tier == TIER_CALM) return 0.5f;
        return 0.0f;
    }

    public static float mysticMotionScale(float speedKmh) {
        return vinylSpinScale(speedKmh);
    }

    public static float partyMotionScale(float speedKmh) {
        return vinylSpinScale(speedKmh);
    }

    /** Cho phép flash cục bộ theo beat mạnh hay không: chỉ < 40 km/h; từ 40 km/h trở lên bỏ hẳn flash. */
    public static boolean flashAllowed(float speedKmh) {
        return speedTier(speedKmh) == TIER_FULL;
    }

    /** Giới hạn alpha đỉnh cho bản đêm (≤ 80% = 204) để không gây chói mắt. */
    public static int partyAlpha(int alpha, boolean isNight) {
        int a = alpha < 0 ? 0 : (alpha > 255 ? 255 : alpha);
        if (isNight && a > NIGHT_MAX_ALPHA) return NIGHT_MAX_ALPHA;
        return a;
    }

    /** Số hạt hiển thị theo tốc độ (<40: 100%, 40..79: ~55%, >=80: ~25%). */
    public static int particleCount(float speedKmh, int maxCount) {
        if (maxCount <= 0) return 0;
        int tier = speedTier(speedKmh);
        if (tier == TIER_FULL) return maxCount;
        if (tier == TIER_CALM) return Math.max(1, (maxCount * 55 + 50) / 100);
        return Math.max(1, (maxCount * 25 + 50) / 100);
    }

    /** Nhãn trạng thái an toàn tốc độ (null nếu <40 km/h). */
    public static String safetyBadgeLabel(float speedKmh) {
        int tier = speedTier(speedKmh);
        if (tier == TIER_CALM) return "Dịu nhẹ";
        if (tier == TIER_MINIMAL) return "Tối giản";
        return null;
    }

    /**
     * Tìm vị trí bài kế tiếp trong danh sách hàng đợi.
     * Ưu tiên khớp activeQueueId; nếu không rõ/không thấy thì khớp theo currentTitle;
     * nếu vẫn không thấy (app chỉ trả các bài sắp phát) thì lấy phần tử đầu (index 0).
     * Trả -1 nếu danh sách rỗng hoặc bài đang phát đã là bài cuối cùng.
     */
    public static int findNextQueueIndex(long[] queueIds, String[] titles, long activeQueueId, String currentTitle) {
        if (queueIds == null || queueIds.length == 0) return -1;
        if (activeQueueId != UNKNOWN_QUEUE_ID) {
            for (int i = 0; i < queueIds.length; i++) {
                if (queueIds[i] == activeQueueId) {
                    return (i + 1 < queueIds.length) ? (i + 1) : -1;
                }
            }
        }
        if (currentTitle != null && currentTitle.length() > 0 && titles != null && titles.length == queueIds.length) {
            for (int i = 0; i < titles.length; i++) {
                if (currentTitle.equals(titles[i])) {
                    return (i + 1 < queueIds.length) ? (i + 1) : -1;
                }
            }
        }
        return 0;
    }

    /** Trả mảng chỉ số tối đa maxCount bài sắp phát liên tiếp từ vị trí kế tiếp. */
    public static int[] pickUpcomingIndices(long[] queueIds, String[] titles, long activeQueueId, String currentTitle, int maxCount) {
        if (maxCount <= 0) return new int[0];
        int start = findNextQueueIndex(queueIds, titles, activeQueueId, currentTitle);
        if (start < 0 || queueIds == null || start >= queueIds.length) return new int[0];
        int count = Math.min(maxCount, queueIds.length - start);
        int[] res = new int[count];
        for (int i = 0; i < count; i++) res[i] = start + i;
        return res;
    }

    /** Có dùng transportControls.skipToQueueItem(id) hay rơi về skipToNext(). */
    public static boolean shouldUseSkipToQueueItem(long queueId) {
        return queueId != UNKNOWN_QUEUE_ID;
    }

    /** Pha trộn tuyến tính hai màu RGB (trả về ARGB với alpha = 0xFF). */
    public static int mixArgb(int c1, int c2, float t) {
        float k = t < 0f ? 0f : (t > 1f ? 1f : t);
        int r1 = (c1 >> 16) & 0xFF, g1 = (c1 >> 8) & 0xFF, b1 = c1 & 0xFF;
        int r2 = (c2 >> 16) & 0xFF, g2 = (c2 >> 8) & 0xFF, b2 = c2 & 0xFF;
        int r = Math.round(r1 + (r2 - r1) * k);
        int g = Math.round(g1 + (g2 - g1) * k);
        int b = Math.round(b1 + (b2 - b1) * k);
        return 0xFF000000 | (r << 16) | (g << 8) | b;
    }

    /** Gắn kênh alpha (0..255) vào màu RGB. */
    public static int withAlpha(int argb, int alpha) {
        int a = alpha < 0 ? 0 : (alpha > 255 ? 255 : alpha);
        return (a << 24) | (argb & 0x00FFFFFF);
    }

    /**
     * Xoay sắc độ (hue) của màu ARGB theo deltaDeg độ và điều chỉnh độ bão hoà/sáng (zero-allocation).
     */
    public static int shiftHueArgb(int argb, float deltaDeg, float satScale, float valScale) {
        float r = ((argb >> 16) & 0xFF) / 255f;
        float g = ((argb >> 8) & 0xFF) / 255f;
        float b = (argb & 0xFF) / 255f;

        float max = Math.max(r, Math.max(g, b));
        float min = Math.min(r, Math.min(g, b));
        float d = max - min;

        float h;
        if (d < 1e-5f) {
            h = 0f;
        } else if (max == r) {
            h = 60f * (((g - b) / d) % 6f);
        } else if (max == g) {
            h = 60f * (((b - r) / d) + 2f);
        } else {
            h = 60f * (((r - g) / d) + 4f);
        }
        h = (h + deltaDeg) % 360f;
        if (h < 0f) h += 360f;

        float s = (max < 1e-5f) ? 0f : (d / max);
        s = Math.max(0.45f, Math.min(1f, s * satScale));
        float v = Math.max(0.35f, Math.min(1f, max * valScale));

        float c = v * s;
        float x = c * (1f - Math.abs(((h / 60f) % 2f) - 1f));
        float m = v - c;
        float r1, g1, b1;
        if (h < 60f) { r1 = c; g1 = x; b1 = 0f; }
        else if (h < 120f) { r1 = x; g1 = c; b1 = 0f; }
        else if (h < 180f) { r1 = 0f; g1 = c; b1 = x; }
        else if (h < 240f) { r1 = 0f; g1 = x; b1 = c; }
        else if (h < 300f) { r1 = x; g1 = 0f; b1 = c; }
        else { r1 = c; g1 = 0f; b1 = x; }

        int ri = Math.max(0, Math.min(255, Math.round((r1 + m) * 255f)));
        int gi = Math.max(0, Math.min(255, Math.round((g1 + m) * 255f)));
        int bi = Math.max(0, Math.min(255, Math.round((b1 + m) * 255f)));
        return 0xFF000000 | (ri << 16) | (gi << 8) | bi;
    }

    /**
     * Túi xáo trộn chỉ số ảnh nền không lặp tới khi hết bộ (Fisher-Yates, zero-allocation sau reset).
     * Khi bắt đầu vòng mới với count > 1, tránh lặp ngay ảnh cuối của vòng trước.
     */
    public static final class BgShuffleBag {
        private final int[] order = new int[MAX_SCENE_BGS];
        private int count = 0;
        private int cursor = 0;
        private int lastReturned = -1;

        public void reset(int n, Random rng) {
            int clamped = n < 0 ? 0 : (n > MAX_SCENE_BGS ? MAX_SCENE_BGS : n);
            count = clamped;
            cursor = 0;
            lastReturned = -1;
            if (count > 0) {
                refill(rng);
            }
        }

        public int size() { return count; }

        public int remaining() { return Math.max(0, count - cursor); }

        public int next(Random rng) {
            if (count <= 0) return -1;
            if (count == 1) {
                lastReturned = 0;
                return 0;
            }
            if (cursor >= count) {
                refill(rng);
            }
            int picked = order[cursor++];
            lastReturned = picked;
            return picked;
        }

        private void refill(Random rng) {
            for (int i = 0; i < count; i++) order[i] = i;
            if (rng != null && count > 1) {
                for (int i = count - 1; i > 0; i--) {
                    int j = rng.nextInt(i + 1);
                    int tmp = order[i];
                    order[i] = order[j];
                    order[j] = tmp;
                }
            }
            if (count > 1 && lastReturned >= 0 && order[0] == lastReturned) {
                int swapIdx = (rng != null) ? (1 + rng.nextInt(count - 1)) : (count - 1);
                int tmp = order[0];
                order[0] = order[swapIdx];
                order[swapIdx] = tmp;
            }
            cursor = 0;
        }
    }

    /**
     * Bộ phát hiện beat dùng chung cho các hiệu ứng (zero-allocation sau khởi tạo).
     * Giới hạn an toàn lái xe:
     * - Khoảng cách tối thiểu giữa 2 beat: ≥ 350 ms (< 3 lần/s).
     * - Flash cục bộ mạnh: chỉ ở < 40 km/h, khoảng cách tối thiểu ≥ 400 ms (≤ 2,5 lần/s).
     * - 40–79 km/h: giảm biên độ beat 50%, bỏ hẳn flash.
     * - ≥ 80 km/h: không kích beat/flash, chỉ giữ chế độ tĩnh nhẹ.
     */
    public static final class BeatTracker {
        private float bassAvg = 0f;
        private float beatPulse = 0f;
        private float flashPulse = 0f;
        private long lastBeatMs = -10000L;
        private long lastFlashMs = -10000L;
        private int beatCount = 0;
        private int flashCount = 0;
        private boolean initialized = false;

        public void reset() {
            bassAvg = 0f;
            beatPulse = 0f;
            flashPulse = 0f;
            lastBeatMs = -10000L;
            lastFlashMs = -10000L;
            beatCount = 0;
            flashCount = 0;
            initialized = false;
        }

        public boolean update(float bassLevel, float dtSec, long nowMs, float speedKmh, boolean playing) {
            float dt = dtSec < 0f ? 0f : (dtSec > 0.25f ? 0.25f : dtSec);
            beatPulse = Math.max(0f, beatPulse - dt * 3.1f);
            flashPulse = Math.max(0f, flashPulse - dt * 4.4f);

            int tier = speedTier(speedKmh);
            boolean allowFlash = flashAllowed(speedKmh);
            if (!allowFlash) flashPulse = 0f;

            if (!playing) {
                bassAvg = Math.max(0f, bassAvg - dt * 0.9f);
                return false;
            }

            float bass = bassLevel < 0f ? 0f : (bassLevel > 1f ? 1f : bassLevel);
            if (!initialized) {
                bassAvg = bass;
                initialized = true;
                return false;
            }

            boolean triggered = false;
            float delta = bass - bassAvg;
            float threshold = Math.max(0.055f, bassAvg * 0.16f + 0.032f);
            boolean cooldownOk = (lastBeatMs < 0L) || (nowMs - lastBeatMs >= BEAT_MIN_INTERVAL_MS);

            if (tier != TIER_MINIMAL && bass >= 0.22f && delta >= threshold && cooldownOk) {
                lastBeatMs = nowMs;
                beatCount++;
                float amp = amplitudeScale(speedKmh);
                float strength = Math.min(1f, Math.max(0.35f, 0.42f + delta * 2.8f)) * amp;
                if (strength > beatPulse) beatPulse = strength;
                triggered = true;

                boolean flashCooldownOk = (lastFlashMs < 0L) || (nowMs - lastFlashMs >= FLASH_MIN_INTERVAL_MS);
                if (allowFlash && strength >= 0.46f && flashCooldownOk) {
                    lastFlashMs = nowMs;
                    flashCount++;
                    flashPulse = Math.min(1f, strength);
                }
            }

            float ema = Math.min(1f, Math.max(0.02f, dt * 1.9f));
            bassAvg += (bass - bassAvg) * ema;
            return triggered;
        }

        /**
         * Kích beat trực tiếp từ onset bass thật (spectral flux của AudioSpectrum),
         * giữ nguyên toàn bộ giới hạn an toàn lái.
         */
        public boolean updateFromOnset(float onsetStrength, float dtSec, long nowMs, float speedKmh, boolean playing) {
            float dt = dtSec < 0f ? 0f : (dtSec > 0.25f ? 0.25f : dtSec);
            beatPulse = Math.max(0f, beatPulse - dt * 3.1f);
            flashPulse = Math.max(0f, flashPulse - dt * 4.4f);

            int tier = speedTier(speedKmh);
            boolean allowFlash = flashAllowed(speedKmh);
            if (!allowFlash) flashPulse = 0f;

            if (!playing || tier == TIER_MINIMAL) {
                return false;
            }

            float onset = onsetStrength < 0f ? 0f : (onsetStrength > 1f ? 1f : onsetStrength);
            boolean cooldownOk = (lastBeatMs < 0L) || (nowMs - lastBeatMs >= BEAT_MIN_INTERVAL_MS);
            if (onset >= 0.20f && cooldownOk) {
                lastBeatMs = nowMs;
                beatCount++;
                float amp = amplitudeScale(speedKmh);
                float strength = Math.min(1f, Math.max(0.38f, onset)) * amp;
                if (strength > beatPulse) beatPulse = strength;

                boolean flashCooldownOk = (lastFlashMs < 0L) || (nowMs - lastFlashMs >= FLASH_MIN_INTERVAL_MS);
                if (allowFlash && strength >= 0.46f && flashCooldownOk) {
                    lastFlashMs = nowMs;
                    flashCount++;
                    flashPulse = Math.min(1f, strength);
                }
                return true;
            }
            return false;
        }

        public float getBassAvg() { return bassAvg; }
        public float getBeatPulse() { return beatPulse; }
        public float getFlashPulse() { return flashPulse; }
        public long getLastBeatMs() { return lastBeatMs; }
        public long getLastFlashMs() { return lastFlashMs; }
        public int getBeatCount() { return beatCount; }
        public int getFlashCount() { return flashCount; }
    }
}

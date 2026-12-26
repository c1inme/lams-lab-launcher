package com.lamslab.launcher;

/**
 * Học tín hiệu bật/tắt đèn xe (dây ILL) qua 2 mức độ sáng màn hình ổn định hoặc uiMode night (2.1.88 A6).
 * Java thuần, không phụ thuộc android.*.
 *
 * Quy tắc:
 * - Học 2 cụm độ sáng ổn định (mỗi mức giữ >= 10 s, cách nhau >= 25% mức cao): mức thấp = đèn bật.
 * - Chưa học đủ 2 mức (và uiNight == null) → trả null.
 * - Đổi trạng thái từ độ sáng có trễ chống nháy 5 s.
 * - uiNight != null luôn được ưu tiên hơn độ sáng.
 */
public final class CarIll {
    public static final long STABLE_MS = 10_000L;
    public static final long DEBOUNCE_MS = 5_000L;
    public static final int SAME_TOL = 8;
    public static final int MIN_DIFF = 10;

    private int learnedLo = -1;
    private int learnedHi = -1;
    private int firstStable = -1;
    private boolean learnedDirty = false;

    private int candB = -1;
    private long candSince = -1L;
    private boolean candCommitted = false;

    private int lastB = -1;
    private long lastT = -1L;
    private Boolean lastUiNight = null;

    private Boolean brightLights = null;
    private Boolean pendingBright = null;
    private long pendingSince = -1L;

    public CarIll() {
        this(-1, -1);
    }

    public CarIll(int savedLo, int savedHi) {
        if (savedLo >= 0 && savedHi >= 0 && isValidPair(savedLo, savedHi)) {
            this.learnedLo = Math.min(savedLo, savedHi);
            this.learnedHi = Math.max(savedLo, savedHi);
        }
    }

    /** Hai mức độ sáng 0..255 hợp lệ khi cách nhau >= 25% mức cao và >= MIN_DIFF. */
    public static boolean isValidPair(int a, int b) {
        int lo = Math.min(a, b);
        int hi = Math.max(a, b);
        if (lo < 0 || hi > 255 || hi <= 0) return false;
        int diff = hi - lo;
        return diff >= MIN_DIFF && diff * 4 >= hi;
    }

    /**
     * Nhận mẫu mới.
     *
     * @param tMs        mốc thời gian đơn điệu (ms)
     * @param brightness độ sáng màn hình 0..255 (hoặc < 0 nếu mẫu chỉ cập nhật uiNight)
     * @param uiNight    chế độ đêm hệ thống (null = không dùng / chưa xác định; khác null = ưu tiên)
     */
    public void sample(long tMs, int brightness, Boolean uiNight) {
        if (lastT >= 0L && tMs < lastT) return;
        if (lastT >= 0L) {
            settle(tMs);
        }
        lastT = tMs;
        lastUiNight = uiNight;

        if (brightness >= 0 && brightness <= 255) {
            lastB = brightness;
            if (candB < 0 || Math.abs(brightness - candB) > SAME_TOL) {
                candB = brightness;
                candSince = tMs;
                candCommitted = false;
            }
            settle(tMs);
        }
    }

    /** Trạng thái đèn tại thời điểm mẫu cuối cùng (null = chưa đủ dữ liệu). */
    public Boolean lightsOn() {
        return lightsOn(lastT);
    }

    /** Cập nhật bộ đếm ổn định / chống nháy tới nowMs và trả trạng thái đèn. */
    public Boolean lightsOn(long nowMs) {
        if (lastT >= 0L && nowMs >= lastT) {
            settle(nowMs);
        }
        if (lastUiNight != null) return lastUiNight;
        return brightLights;
    }

    public boolean hasPair() {
        return learnedLo >= 0 && learnedHi >= 0;
    }

    public int lo() {
        return learnedLo;
    }

    public int hi() {
        return learnedHi;
    }

    /** Trả true một lần mỗi khi lo/hi vừa học mới hoặc cập nhật (để lưu prefs). */
    public boolean consumeDirty() {
        boolean d = learnedDirty;
        learnedDirty = false;
        return d;
    }

    private void settle(long nowMs) {
        if (candB >= 0 && !candCommitted && candSince >= 0L && nowMs - candSince >= STABLE_MS) {
            candCommitted = true;
            commitStable(candB);
        }
        if (hasPair() && lastB >= 0) {
            Boolean raw = classify(lastB);
            if (brightLights == null) {
                brightLights = raw;
                pendingBright = null;
                pendingSince = -1L;
            } else if (raw.equals(brightLights)) {
                pendingBright = null;
                pendingSince = -1L;
            } else {
                if (!raw.equals(pendingBright)) {
                    pendingBright = raw;
                    pendingSince = nowMs;
                } else if (pendingSince >= 0L && nowMs - pendingSince >= DEBOUNCE_MS) {
                    brightLights = raw;
                    pendingBright = null;
                    pendingSince = -1L;
                }
            }
        }
    }

    private void commitStable(int b) {
        if (!hasPair()) {
            if (firstStable < 0) {
                firstStable = b;
            } else if (isValidPair(firstStable, b)) {
                learnedLo = Math.min(firstStable, b);
                learnedHi = Math.max(firstStable, b);
                learnedDirty = true;
            } else {
                firstStable = b;
            }
            return;
        }
        double mid = (learnedLo + learnedHi) / 2.0;
        if (b <= mid) {
            if (b != learnedLo && isValidPair(b, learnedHi)) {
                learnedLo = b;
                learnedDirty = true;
            }
        } else {
            if (b != learnedHi && isValidPair(learnedLo, b)) {
                learnedHi = b;
                learnedDirty = true;
            }
        }
    }

    private Boolean classify(int b) {
        double mid = (learnedLo + learnedHi) / 2.0;
        return b <= mid ? Boolean.TRUE : Boolean.FALSE;
    }
}

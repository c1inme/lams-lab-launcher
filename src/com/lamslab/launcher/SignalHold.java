package com.lamslab.launcher;

import java.util.Arrays;

/**
 * Giữ số OBD hiển thị đứng yên, chống nhảy số và mờ/trống khi thiếu 1–2 vòng đọc.
 * Java thuần (không import android).
 */
public final class SignalHold {
    private final int confirmN;
    private final double minStep;
    private final long holdMs;

    private final double[] pending;
    private int pendingCount;
    private int pendingDir; // -1 giảm, 0 chưa có, +1 tăng

    private boolean hasValue;
    private double shownVal = Double.NaN;
    private long lastOkMs;

    public SignalHold(int confirmN, double minStep, long holdMs) {
        this.confirmN = Math.max(1, confirmN);
        this.minStep = Math.max(0.0, minStep);
        this.holdMs = Math.max(0L, holdMs);
        this.pending = new double[this.confirmN];
    }

    /** Đưa mẫu mới vào ở thời điểm now (ms); trả giá trị đang hiển thị (hoặc NaN nếu chưa có/quá hạn). */
    public double push(double raw, long now) {
        if (Double.isNaN(raw) || Double.isInfinite(raw)) {
            return shown(now);
        }
        if (!hasValue || (now - lastOkMs) > holdMs) {
            hasValue = true;
            shownVal = raw;
            lastOkMs = now;
            pendingCount = 0;
            pendingDir = 0;
            return shownVal;
        }
        lastOkMs = now;
        double diff = raw - shownVal;
        if (diff == 0.0 || (minStep > 0.0 && Math.abs(diff) + 1e-9 < minStep)) {
            pendingCount = 0;
            pendingDir = 0;
            return shownVal;
        }
        int dir = diff > 0.0 ? 1 : -1;
        if (dir != pendingDir) {
            pendingDir = dir;
            pendingCount = 0;
        }
        pending[pendingCount++] = raw;
        if (pendingCount >= confirmN) {
            shownVal = median(pending, confirmN);
            pendingCount = 0;
            pendingDir = 0;
        }
        return shownVal;
    }

    /** Giá trị đang hiển thị tại thời điểm now (ms); trả NaN nếu chưa có mẫu hoặc đã quá holdMs. */
    public double shown(long now) {
        if (!hasValue) return Double.NaN;
        if ((now - lastOkMs) > holdMs) return Double.NaN;
        return shownVal;
    }

    /** Xoá trạng thái (dùng khi mất kết nối OBD hẳn). */
    public void reset() {
        hasValue = false;
        shownVal = Double.NaN;
        lastOkMs = 0L;
        pendingCount = 0;
        pendingDir = 0;
    }

    private static double median(double[] buf, int n) {
        if (n == 1) return buf[0];
        double[] copy = Arrays.copyOf(buf, n);
        Arrays.sort(copy);
        if ((n & 1) == 1) return copy[n / 2];
        return (copy[n / 2 - 1] + copy[n / 2]) * 0.5;
    }
}

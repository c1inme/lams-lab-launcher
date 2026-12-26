package com.lamslab.launcher;

/**
 * 2.3.4: "hỏi lại OBD trước khi báo". Một lần xác nhận = mốc yêu cầu (wall + elapsed) + hạn chót + {@link Probe}.
 * Probe chỉ được công nhận mẫu MỚI hơn mốc yêu cầu; mẫu cũ bị bỏ. poll() gọi định kỳ (UI thread).
 * Java thuần, không phụ thuộc Android – kiểm thử trong test/FreshConfirmTest.java.
 */
public final class FreshConfirm {
    public static final int PENDING = 0, CONFIRMED = 1, REJECTED = 2, TIMEOUT = 3;

    public interface Probe {
        /** null = chưa có mẫu mới hơn mốc yêu cầu; TRUE = mẫu mới vẫn thoả điều kiện báo; FALSE = mẫu mới không còn thoả. */
        Boolean sample(long sinceWallMs, long sinceElapsedMs);
    }

    private final long wallAt, elapsedAt, timeoutMs;
    private final Probe probe;
    private int state = PENDING;

    public FreshConfirm(long wallAt, long elapsedAt, long timeoutMs, Probe probe) {
        this.wallAt = wallAt; this.elapsedAt = elapsedAt; this.timeoutMs = timeoutMs; this.probe = probe;
    }

    public int state() { return state; }

    /** @param elapsedNow mốc elapsed hiện tại (cùng đồng hồ với elapsedAt). */
    public int poll(long elapsedNow) {
        if (state != PENDING) return state;
        Boolean r = probe == null ? null : probe.sample(wallAt, elapsedAt);
        if (r != null) state = r.booleanValue() ? CONFIRMED : REJECTED;
        else if (elapsedNow - elapsedAt >= timeoutMs) state = TIMEOUT;
        return state;
    }
}

package com.lamslab.launcher;

/**
 * Bộ giới hạn thử lại theo chu kỳ cho tín hiệu OBD (thay cho cờ tắt hẳn tới hết phiên).
 * 3 lần hỏng liền → coi như mất tín hiệu nhưng VẪN hỏi lại: 2, 4, 8, 15 s… (xe chưa từng trả lời: giãn tới 60 s). Java thuần.
 */
final class RetryGate {
    static final int LOST = 3;
    private int fails;
    private long until;
    private boolean everOk;

    void reset() { fails = 0; until = 0; everOk = false; }
    boolean ready(long now) { return now >= until; }
    boolean lost() { return fails >= LOST; }
    void ok() { fails = 0; until = 0; everOk = true; }
    void fail(long now) {
        fails++;
        if (fails < LOST) return;
        int k = Math.min(6, fails - LOST);
        until = now + Math.min(everOk ? 15000L : fails > 20 ? 60000L : 15000L, 2000L << k);
    }
}

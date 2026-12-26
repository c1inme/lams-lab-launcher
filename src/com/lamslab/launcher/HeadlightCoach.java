package com.lamslab.launcher;

/**
 * Bộ nhắc đèn pha/cos khi vào hầm (2.1.88, Java thuần, không android.*).
 * Pha A: khi chưa giải mã bit đèn (low == null && high == null) luôn im lặng.
 */
public final class HeadlightCoach {
    public static final String CODE_HIGH_UNDERGROUND = "high_underground";
    public static final String CODE_DARK_NO_LIGHT = "dark_no_light";
    public static final String CODE_TUNNEL_AHEAD_OFF = "tunnel_ahead_off";

    public static final long HIGH_HOLD_MS = 3000L;
    public static final long HIGH_COOLDOWN_MS = 120_000L;
    public static final long DARK_HOLD_MS = 5000L;
    public static final long DARK_COOLDOWN_MS = 300_000L;
    public static final long TUNNEL_COOLDOWN_MS = 600_000L;
    public static final double MIN_KMH = 3.0;

    private long highSince = -1L;
    private long darkSince = -1L;
    private long lastHighMs = -1L;
    private long lastDarkMs = -1L;
    private long lastTunnelMs = -1L;

    public void reset() {
        highSince = -1L;
        darkSince = -1L;
        lastHighMs = -1L;
        lastDarkMs = -1L;
        lastTunnelMs = -1L;
    }

    /**
     * Chạy mỗi ~1 Hz.
     *
     * @param nowMs        mốc thời gian đơn điệu (ms)
     * @param low          trạng thái đèn cos (null = chưa biết)
     * @param high         trạng thái đèn pha (null = chưa biết)
     * @param underground  đang trong hầm / mất GPS > 20 s lúc có OBD tốc độ
     * @param dark         cảm biến ánh sáng / ban đêm báo tối
     * @param tunnelAheadM khoảng cách tới biển hầm gần nhất (m), -1 nếu không có
     * @param kmh          tốc độ xe (km/h)
     * @return mã câu nhắc hoặc null
     */
    public String tick(long nowMs, Boolean low, Boolean high, boolean underground, boolean dark, int tunnelAheadM, double kmh) {
        if (low == null && high == null) {
            highSince = -1L;
            darkSince = -1L;
            return null;
        }
        boolean moving = !Double.isNaN(kmh) && kmh > MIN_KMH;
        if (!moving) {
            highSince = -1L;
            darkSince = -1L;
            return null;
        }

        boolean nearTunnel = tunnelAheadM >= 0 && tunnelAheadM <= 150;
        boolean condHigh = (underground || nearTunnel) && Boolean.TRUE.equals(high);
        if (condHigh) {
            if (highSince < 0L) highSince = nowMs;
        } else {
            highSince = -1L;
        }

        boolean condDark = underground && dark && !Boolean.TRUE.equals(low) && !Boolean.TRUE.equals(high) && (low != null);
        if (condDark) {
            if (darkSince < 0L) darkSince = nowMs;
        } else {
            darkSince = -1L;
        }

        boolean condTunnel = (tunnelAheadM >= 50 && tunnelAheadM <= 400)
                && Boolean.FALSE.equals(low) && !Boolean.TRUE.equals(high);

        if (condHigh && nowMs - highSince >= HIGH_HOLD_MS
                && (lastHighMs < 0L || nowMs - lastHighMs >= HIGH_COOLDOWN_MS)) {
            lastHighMs = nowMs;
            return CODE_HIGH_UNDERGROUND;
        }

        if (condDark && nowMs - darkSince >= DARK_HOLD_MS
                && (lastDarkMs < 0L || nowMs - lastDarkMs >= DARK_COOLDOWN_MS)) {
            lastDarkMs = nowMs;
            return CODE_DARK_NO_LIGHT;
        }

        if (condTunnel && (lastTunnelMs < 0L || nowMs - lastTunnelMs >= TUNNEL_COOLDOWN_MS)) {
            lastTunnelMs = nowMs;
            return CODE_TUNNEL_AHEAD_OFF;
        }

        return null;
    }

    /** Câu nói giọng "Vợ Ngồi Cạnh" theo mã nhắc. */
    public static String speech(String code, String who) {
        if (code == null) return null;
        String w = (who == null || who.trim().length() == 0) ? Phrases.DEFAULT_WHO : who.trim();
        if (CODE_HIGH_UNDERGROUND.equals(code)) return "Dưới hầm rồi " + w + ", chuyển cos kẻo loá xe trước nha.";
        if (CODE_DARK_NO_LIGHT.equals(code)) return "Hầm tối đó " + w + ", bật đèn cos lên nha.";
        if (CODE_TUNNEL_AHEAD_OFF.equals(code)) return "Sắp vào hầm rồi, bật đèn cos nha " + w + ".";
        return null;
    }
}

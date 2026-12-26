package com.lamslab.launcher;

import java.util.ArrayList;
import java.util.List;

/**
 * 2.3.18: theo dõi tín hiệu lái cho "Vợ Ngồi Cạnh" (CoPilot) và HeadlightCoach: cảm biến sáng (có trễ), gương gập khi chạy,
 * gạt mưa, đèn, nước rửa kính. Java thuần, có test. Mỗi lượt (≈1 Hz) gọi {@link #update}; khoá điện tắt → xoá hết (không nhắc).
 * Lời nhắc nằm ở assets/copilot.json (cooldown/giờ yên lặng/giọng do CoPilot lo).
 */
public final class DriveSignals {
    /** Ngưỡng cảm biến sáng 7A0 B003 b[9] (ban ngày ~0x47–0x51; che kín 0x0B–0x2B): vào tối khi &lt;0x30 liên tục ≥3 s, thoát khi &gt;0x3C. */
    public static final int LUX_DARK = 0x30, LUX_BRIGHT = 0x3C;
    public static final double MOVING_KMH = 10.0;
    public static final long WASHER_WINDOW_MS = 120000L, DARK_SUSTAIN_MS = 3000L;

    public boolean dark, ign;
    public int mirrorFoldedSec, darkOffSec, wiperSec, wiperNoBeamSec, highSlowSec, washes;
    private boolean prevWasher;
    private long darkSince = -1, tPrev;
    private long mirrorT, darkOffT, wiperT, wiperNoBeamT, highSlowT;   // thời điểm bắt đầu liên tục (0 = chưa)
    private final List<Long> washTimes = new ArrayList<Long>();

    private void clear() {
        dark = false; mirrorFoldedSec = darkOffSec = wiperSec = wiperNoBeamSec = highSlowSec = washes = 0;
        prevWasher = false; darkSince = -1; mirrorT = darkOffT = wiperT = wiperNoBeamT = highSlowT = 0; washTimes.clear();
    }

    private static long start(boolean cond, long t0, long now) { return cond ? (t0 == 0 ? now : t0) : 0; }
    private static int sec(long t0, long now) { return t0 == 0 ? 0 : (int) ((now - t0) / 1000L); }

    /** @param kmh tốc độ (NaN = không rõ → 0). now &gt; 0. */
    public void update(BodyState b, double kmh, long now) {
        boolean on = b != null && b.valid && b.ign;
        if (!on) { ign = false; clear(); return; }
        if (!ign) clear();   // chuyến mới
        ign = true;
        double v = Double.isNaN(kmh) ? 0 : kmh;
        boolean moving = v > MOVING_KMH;
        BodyState.Aux a = b.aux == null ? BodyState.Aux.NONE : b.aux;
        boolean beam = b.lightsLow || b.lightsHigh;
        if (a.lux >= 0) {
            CarProfile cp = CarProfile.get();   // 2.3.23: ngưỡng cảm biến sáng theo hồ sơ xe (Seltos 0x30 / 0x3C / 3000 ms)
            if (a.lux < (int) cp.th("lux_dark", LUX_DARK)) { if (darkSince < 0) darkSince = now; if (now - darkSince >= (long) cp.th("lux_dark_sustain_ms", DARK_SUSTAIN_MS)) dark = true; }
            else { darkSince = -1; if (a.lux > (int) cp.th("lux_bright", LUX_BRIGHT)) dark = false; }
        } else { darkSince = -1; dark = false; }
        if (a.washer && !prevWasher) washTimes.add(now);
        prevWasher = a.washer;
        while (!washTimes.isEmpty() && now - washTimes.get(0) > WASHER_WINDOW_MS) washTimes.remove(0);
        washes = washTimes.size();
        mirrorT = start(moving && b.mirror == BodyState.MIRROR_FOLDED, mirrorT, now);
        darkOffT = start(moving && dark && b.lightsKnown && !beam, darkOffT, now);
        wiperT = start(a.wiper, wiperT, now);
        wiperNoBeamT = start(a.wiper && b.lightsKnown && !beam, wiperNoBeamT, now);
        highSlowT = start(b.lightsHigh && v > 5 && v < 40, highSlowT, now);
        mirrorFoldedSec = sec(mirrorT, now); darkOffSec = sec(darkOffT, now); wiperSec = sec(wiperT, now);
        wiperNoBeamSec = sec(wiperNoBeamT, now); highSlowSec = sec(highSlowT, now);
    }
}

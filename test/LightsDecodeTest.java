import com.lamslab.launcher.BodyState;
import com.lamslab.launcher.DriveSignals;
import com.lamslab.launcher.ObdParse;

/** 2.3.18: giải mã đèn/gương/lux/gạt mưa/nước rửa kính bằng chuỗi THẬT từ wizard 19/12 + DriveSignals. */
public class LightsDecodeTest {
    static int fail = 0;
    static void eq(Object a, Object b, String m) { if (!String.valueOf(a).equals(String.valueOf(b))) { fail++; System.out.println("FAIL " + m + ": got " + a + " want " + b); } }
    static String L(Boolean[] a) { return a == null ? "null" : a[0] + "/" + a[1] + "/" + a[2]; }   // cos/pha/demi

    public static void main(String[] x) {
        // B00D (7A0): idle 00, park 02, low 03, high 13
        eq(L(ObdParse.parseLights("00B 0:62B00DFCFEFC 1:0000000000AAAA", null)), "false/false/false", "idle");
        eq(L(ObdParse.parseLights("00B 0:62B00DFCFEFC 1:0002000000AAAA", null)), "false/false/true", "park");
        eq(L(ObdParse.parseLights("00B 0:62B00DFCFEFC 1:0003000000AAAA", null)), "true/false/true", "low (cos + demi)");
        eq(L(ObdParse.parseLights("00B 0:62B00DFCFEFC 1:0013000000AAAA", null)), "true/true/true", "high");
        eq(L(ObdParse.parseLights("00B 0:62B00DFCFEFC 1:000B000000AAAA", null)), "true/true/true", "high held 0x08");
        eq(L(ObdParse.parseLights("00B 0:62B00DFCFEFC 1:0003580000AAAA", null)), "true/false/true", "wiper step value ignored");
        eq(L(ObdParse.parseLights("7F2231", null)), "null", "no data");
        // dự phòng 770 BC09 b[10]: C0 = đèn bật, &3 = pha
        eq(L(ObdParse.parseLights(null, "00B 0:62BC09040033 1:FF20000000AAAA")), "false/false/false", "bc09 idle");
        eq(L(ObdParse.parseLights(null, "00B 0:62BC09040033 1:FF200000C0AAAA")), "false/false/true", "bc09 lamps on");
        eq(L(ObdParse.parseLights(null, "00B 0:62BC09040033 1:FF2000C0C3AAAA")), "false/true/true", "bc09 high");
        eq(L(ObdParse.parseLights("7F2231", "00B 0:62BC09040033 1:FF200000C0AAAA")), "false/false/true", "fallback when B00D negative");
        // B00C gương
        eq(ObdParse.parseMirrorMotion("00B 0:62B00C030000 1:0000000000AAAA"), 0, "mirror idle");
        eq(ObdParse.parseMirrorMotion("00B 0:62B00C030000 1:0040000000AAAA"), 0x40, "mirror folding");
        eq(ObdParse.parseMirrorMotion("00B 0:62B00C030000 1:0080000000AAAA"), 0x80, "mirror unfolding");
        eq(ObdParse.parseMirrorMotion("7F2231"), -1, "mirror none");
        BodyState.MirrorLatch ml = new BodyState.MirrorLatch(0);
        eq(ml.update(0), BodyState.MIRROR_UNKNOWN, "mirror unknown until motion");
        eq(ml.update(0x40), BodyState.MIRROR_MOVING, "folding = moving");
        eq(ml.update(0), BodyState.MIRROR_FOLDED, "after fold");
        eq(ml.update(-1), BodyState.MIRROR_FOLDED, "read fail keeps");
        eq(ml.update(0x80), BodyState.MIRROR_MOVING, "unfolding = moving");
        eq(ml.update(0), BodyState.MIRROR_OPEN, "after unfold");
        eq(new BodyState.MirrorLatch(BodyState.MIRROR_FOLDED).update(0), BodyState.MIRROR_FOLDED, "restored from prefs");
        // B003 lux b[9], B007 wiper, B004 washer
        eq(ObdParse.parseLux("0:62B003AFC384 1:00B3002B00D8FE 2:FEFEDFFE000000 3:00AEADAE000000 4:00ADAAAAAAAAAA"), 0x2B, "lux covered");
        eq(ObdParse.parseLux("0:62B003AFC384 1:00B2004F00D8FE 2:FEFEDFFE000000"), 0x4F, "lux day");
        eq(ObdParse.parseWiper("0:62B007A00000 1:0004000000AAAA"), true, "wiper on");
        eq(ObdParse.parseWiper("0:62B007A00000 1:0000000000AAAA"), false, "wiper off");
        eq(ObdParse.parseWasher("0:62B004700149 1:4E0E001010AAAA"), true, "washer on");
        eq(ObdParse.parseWasher("0:62B004700149 1:4E0E008000AAAA"), false, "washer off");
        // BodyState
        BodyState b = lamps(true, 0x50, false, false, false, null, BodyState.MIRROR_UNKNOWN, false);
        eq(BodyState.HEADLIGHTS_DECODED, true, "decoded flag");
        eq(b.lightsKnown, false, "unknown lights");

        // DriveSignals
        DriveSignals s = new DriveSignals();
        long t = 1000;
        for (int i = 0; i < 12; i++, t += 1000) s.update(lamps(true, 0x50, false, false, false, Boolean.FALSE, BodyState.MIRROR_FOLDED, false), 30, t);
        eq(s.mirrorFoldedSec >= 10, true, "mirror folded while moving 10 s");
        s.update(lamps(true, 0x50, false, false, false, Boolean.FALSE, BodyState.MIRROR_OPEN, false), 30, t += 1000);
        eq(s.mirrorFoldedSec, 0, "mirror open resets");
        s.update(lamps(false, 0x50, false, false, false, Boolean.FALSE, BodyState.MIRROR_FOLDED, false), 30, t += 1000);
        eq(s.ign, false, "ign off clears");
        // dark (hồ sơ 2026.12.21): <36 liên tục ≥6 s mới tính; trễ 0x3C
        s = new DriveSignals(); t = 1000;
        s.update(lamps(true, 0x10, false, false, false, Boolean.FALSE, 0, false), 30, t);
        s.update(lamps(true, 0x10, false, false, false, Boolean.FALSE, 0, false), 30, t += 3500);
        eq(s.dark, false, "dark needs 6 s");
        s.update(lamps(true, 0x10, false, false, false, Boolean.FALSE, 0, false), 30, t += 3000);
        eq(s.dark, true, "dark after 6.5 s");
        s.update(lamps(true, 0x26, false, false, false, Boolean.FALSE, 0, false), 30, t += 1000);
        eq(s.dark, true, "0x26 (38) giữa 36..60 vẫn tối");
        s.update(lamps(true, 0x38, false, false, false, Boolean.FALSE, 0, false), 30, t += 1000);
        eq(s.dark, true, "hysteresis 0x38 still dark");
        for (int i = 0; i < 30; i++) s.update(lamps(true, 0x10, false, false, false, Boolean.FALSE, 0, false), 30, t += 1000);
        eq(s.darkOffSec >= 30, true, "dark + lamps off 30 s");
        s.update(lamps(true, 0x10, false, true, false, Boolean.FALSE, 0, false), 30, t += 1000);
        eq(s.darkOffSec, 0, "low beam on clears");
        s.update(lamps(true, 0x50, false, true, false, Boolean.FALSE, 0, false), 30, t += 1000);
        eq(s.dark, false, "bright exits dark");
        // gạt mưa
        s = new DriveSignals(); t = 1000;
        for (int i = 0; i < 12; i++, t += 1000) s.update(lamps(true, 0x50, false, false, false, Boolean.FALSE, 0, true), 90, t);
        eq(s.wiperSec >= 10 && s.wiperNoBeamSec >= 10, true, "wiper 10 s no beam");
        // pha chậm
        s = new DriveSignals(); t = 1000;
        for (int i = 0; i < 62; i++, t += 1000) s.update(lamps(true, 0x50, true, true, false, Boolean.FALSE, 0, false), 20, t);
        eq(s.highSlowSec >= 60, true, "high beam slow 60 s");
        // nước rửa kính: 3 lần cạnh lên trong 2 phút
        s = new DriveSignals(); t = 1000;
        for (int k = 0; k < 3; k++) { s.update(lamps(true, 0x50, false, false, false, Boolean.TRUE, 0, false), 40, t += 5000); s.update(lamps(true, 0x50, false, false, false, Boolean.FALSE, 0, false), 40, t += 5000); }
        eq(s.washes, 3, "3 washer presses");
        s.update(lamps(true, 0x50, false, false, false, Boolean.FALSE, 0, false), 40, t += 130000);
        eq(s.washes, 0, "washes expire after 2 min");
        System.out.println(fail == 0 ? "LightsDecodeTest OK" : "LightsDecodeTest FAIL " + fail);
        if (fail > 0) System.exit(1);
    }

    /** ign, lux, cos, pha, (demi=cos), washer, mirror, wiper */
    static BodyState lamps(boolean ign, int lux, boolean low, boolean high, boolean unusedPark, Boolean washer, int mirror, boolean wiper) {
        boolean known = washer != null;
        return new BodyState(true, false, false, false, false, 0, true, false, false, false, false, false, false, null, false, false, false, null, ign,
                known ? Boolean.valueOf(low) : null, known ? Boolean.valueOf(high) : null, known ? Boolean.valueOf(low || high) : null, mirror,
                new BodyState.Aux(lux, wiper, Boolean.TRUE.equals(washer), true));
    }
}

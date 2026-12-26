import java.util.Random;
import com.lamslab.launcher.SideFxLogic;

public class SideFxLogicTest {
    static int fail = 0;

    static void ok(String name, boolean c) {
        System.out.println((c ? "PASS " : "FAIL ") + name);
        if (!c) fail++;
    }

    static boolean finite(float v) {
        return !Float.isNaN(v) && !Float.isInfinite(v);
    }

    public static void main(String[] args) {
        final float W = 1920f, H = 720f;
        SideFxLogic.SideBounds b = new SideFxLogic.SideBounds();

        // 1. Hình học vùng trống: ảnh dọc (9:16), vuông (1:1), 3:2, 16:9, ngang phủ kín, khoảng < 120px
        // Ảnh dọc 9:16 → w = 405, left = 757.5, right = 1162.5
        SideFxLogic.computeSideBounds(W, 757.5f, 1162.5f, false, b);
        ok("ảnh dọc 9:16: vẽ cả hai bên, không chờm lên ảnh",
                b.hasLeft && b.hasRight && b.leftEnd <= 757.5f && b.rightStart >= 1162.5f
                        && Math.abs(b.leftWidth() - 757.5f) < 0.1f && Math.abs(b.rightWidth() - 757.5f) < 0.1f
                        && Math.abs(b.maxOpacity - 1f) < 0.001f);

        // Ảnh vuông 1:1 → w = 720, left = 600, right = 1320
        SideFxLogic.computeSideBounds(W, 600f, 1320f, false, b);
        ok("ảnh vuông 1:1: hai bên 600 px",
                b.hasLeft && b.hasRight && Math.abs(b.leftWidth() - 600f) < 0.1f && Math.abs(b.rightWidth() - 600f) < 0.1f);

        // Ảnh 3:2 → w = 1080, left = 420, right = 1500
        SideFxLogic.computeSideBounds(W, 420f, 1500f, false, b);
        ok("ảnh 3:2: hai bên 420 px",
                b.hasLeft && b.hasRight && Math.abs(b.leftWidth() - 420f) < 0.1f && Math.abs(b.rightWidth() - 420f) < 0.1f);

        // Ảnh 16:9 → w = 1280, left = 320, right = 1600
        SideFxLogic.computeSideBounds(W, 320f, 1600f, false, b);
        ok("ảnh 16:9: hai bên 320 px",
                b.hasLeft && b.hasRight && Math.abs(b.leftWidth() - 320f) < 0.1f && Math.abs(b.rightWidth() - 320f) < 0.1f);

        // Ảnh ngang phủ kín (tỉ lệ >= 2.2) → chỉ vẽ 45% trái, tối đa 60% độ mờ, bên phải tắt
        SideFxLogic.computeSideBounds(W, 0f, W, true, b);
        ok("ảnh ngang phủ kín: chỉ 45% trái, maxOpacity <= 0.60, tắt bên phải",
                b.hasLeft && !b.hasRight && Math.abs(b.leftStart) < 0.01f
                        && Math.abs(b.leftEnd - W * 0.45f) < 0.1f
                        && b.maxOpacity <= 0.6001f && b.maxOpacity >= 0.59f);

        // Khoảng trống < 120 px → không vẽ bên đó
        SideFxLogic.computeSideBounds(W, 119f, 1805f, false, b);
        ok("khoảng trống < 120 px thì tắt cả hai bên", !b.hasLeft && !b.hasRight);

        SideFxLogic.computeSideBounds(W, 150f, 1850f, false, b);
        ok("trái >= 120 px, phải < 120 px → chỉ vẽ trái", b.hasLeft && !b.hasRight);

        // 2. Không vẽ lên ảnh: độ dài cột & bề dày cột
        float barLen = SideFxLogic.barLengthPx(1.0f, 320f);
        ok("độ dài cột <= 85% khoảng trống và không vượt mép ảnh", barLen > 0f && barLen <= 320f * 0.85f);
        ok("bề dày cột luôn >= 8 px", SideFxLogic.barThicknessPx(H) >= 8f && SideFxLogic.barThicknessPx(200f) >= 8f);
        ok("mép tiếp giáp ảnh mờ về 0", SideFxLogic.edgeFadeScale(320f, 0f, 320f, true) <= 0.001f
                && SideFxLogic.edgeFadeScale(1600f, 1600f, 1920f, false) <= 0.001f);

        // 3. Không lặp kiểu vừa rồi
        boolean noRepeat = true;
        for (int cur = 0; cur < SideFxLogic.STYLE_COUNT; cur++) {
            for (int raw = -10; raw <= 20; raw++) {
                int nxt = SideFxLogic.pickNextStyle(cur, raw);
                if (nxt < 0 || nxt >= SideFxLogic.STYLE_COUNT || nxt == cur) {
                    noRepeat = false;
                }
            }
        }
        ok("pickNextStyle không bao giờ lặp kiểu vừa chạy", noRepeat);

        // 4. Tắt dần trong 0,6 s rồi dừng hẳn
        float alpha = 1f;
        for (int i = 0; i < 6; i++) alpha = SideFxLogic.stepFadeAlpha(alpha, false, 0.05f); // 0.30s
        ok("sau 0,3 s vẫn đang mờ dần (~0.5), chưa dừng",
                alpha > 0.45f && alpha < 0.55f && !SideFxLogic.shouldStopDrawing(alpha, false));
        for (int i = 0; i < 7; i++) alpha = SideFxLogic.stepFadeAlpha(alpha, false, 0.05f); // tổng 0.65s > 0.6s
        ok("sau 0,6 s mờ về 0 và ngừng vẽ hẳn",
                alpha == 0f && SideFxLogic.shouldStopDrawing(alpha, false));

        // 5. Quiet zone <= 35%
        float[] zones = new float[]{
                60f, 450f, 760f, 670f,     // đồng hồ & ngày
                190f, 240f, 370f, 445f     // biển giới hạn tốc độ
        };
        float qIn1 = SideFxLogic.quietAlphaScale(200f, 500f, zones, 2);
        float qIn2 = SideFxLogic.quietAlphaScale(250f, 300f, zones, 2);
        float qRect = SideFxLogic.quietAlphaScaleForRect(100f, 440f, 220f, 460f, zones, 2);
        float qOut = SideFxLogic.quietAlphaScale(10f, 10f, zones, 2);
        ok("quiet zone giảm độ mờ <= 35%, ngoài vùng = 100%",
                qIn1 <= 0.3501f && qIn2 <= 0.3501f && qRect <= 0.3501f && Math.abs(qOut - 1f) < 0.001f);

        // 6. FPS trần: <= 24 fps khi đỗ, <= 15 fps khi chạy > 5 km/h
        ok("FPS đỗ <= 24 fps (>= 42 ms) và chạy > 5 km/h <= 15 fps (>= 67 ms)",
                SideFxLogic.frameDelayMs(0f) >= 42L && SideFxLogic.frameDelayMs(5f) >= 42L
                        && SideFxLogic.frameDelayMs(5.5f) >= 67L && SideFxLogic.frameDelayMs(80f) >= 67L);

        // 7. Số lượng hạt và vòng có trần cứng + giữ hạt trong vùng trống
        SideFxLogic.computeSideBounds(W, 420f, 1500f, false, b);
        SideFxLogic.ParticlePool pool = new SideFxLogic.ParticlePool();
        SideFxLogic.RingPool rings = new SideFxLogic.RingPool();
        Random rng = new Random(7L);
        boolean capOk = true;
        boolean insideOk = true;
        for (int step = 0; step < 400; step++) {
            pool.step(0.05f, 1.0f, b, H, rng);
            rings.step(0.05f, 0.9f, 0.8f);
            if (pool.activeNoteCount() > SideFxLogic.MAX_NOTES
                    || pool.activeSparkCount() > SideFxLogic.MAX_SPARKS
                    || pool.activeCount() > SideFxLogic.MAX_PARTICLES
                    || rings.activeCount() > SideFxLogic.MAX_RINGS) {
                capOk = false;
            }
            for (int i = 0; i < SideFxLogic.MAX_PARTICLES; i++) {
                if (pool.life[i] > 0f) {
                    float px = pool.x[i];
                    if (px > b.leftEnd && px < b.rightStart) insideOk = false;
                }
            }
        }
        ok("bể hạt và vòng có trần cứng, có hạt hoạt động", capOk && pool.activeCount() > 0 && rings.activeCount() > 0);
        ok("mọi hạt nằm trong vùng trống hai bên, không chờm lên ảnh", insideOk);

        // 8. Chuỗi khung cực trị không NaN / Infinity
        float[] extremeIn = new float[SideFxLogic.BANDS];
        float[] sanitized = new float[SideFxLogic.BANDS];
        for (int i = 0; i < SideFxLogic.BANDS; i++) {
            if (i % 4 == 0) extremeIn[i] = Float.NaN;
            else if (i % 4 == 1) extremeIn[i] = Float.POSITIVE_INFINITY;
            else if (i % 4 == 2) extremeIn[i] = Float.NEGATIVE_INFINITY;
            else extremeIn[i] = (i % 8 == 3) ? -9999f : 999999f;
        }
        SideFxLogic.sanitizeBands(extremeIn, sanitized);
        boolean noNaN = true;
        for (int i = 0; i < SideFxLogic.BANDS; i++) {
            if (!finite(sanitized[i]) || sanitized[i] < 0f || sanitized[i] > 1f) noNaN = false;
        }
        SideFxLogic.computeSideBounds(Float.NaN, Float.NEGATIVE_INFINITY, Float.POSITIVE_INFINITY, false, b);
        if (!finite(b.leftStart) || !finite(b.leftEnd) || !finite(b.rightStart) || !finite(b.rightEnd) || !finite(b.maxOpacity)) {
            noNaN = false;
        }
        float[] synth = new float[SideFxLogic.BANDS];
        float[] extremeTimes = {Float.NaN, Float.POSITIVE_INFINITY, Float.NEGATIVE_INFINITY, -1e8f, 1e8f, 0f};
        for (int k = 0; k < extremeTimes.length; k++) {
            float t = extremeTimes[k];
            SideFxLogic.fillSyntheticBands(t, synth);
            for (int i = 0; i < SideFxLogic.BANDS; i++) {
                if (!finite(synth[i]) || synth[i] < 0f || synth[i] > 1f) noNaN = false;
            }
            if (!finite(SideFxLogic.syntheticBass(t)) || !finite(SideFxLogic.syntheticEnergy(t))
                    || !finite(SideFxLogic.syntheticOnset(t, t - 0.05f))) {
                noNaN = false;
            }
        }
        if (!finite(SideFxLogic.stepFadeAlpha(Float.NaN, true, Float.POSITIVE_INFINITY))
                || !finite(SideFxLogic.quietAlphaScale(Float.NaN, Float.NEGATIVE_INFINITY, zones, 2))
                || SideFxLogic.frameDelayMs(Float.NaN) <= 0L) {
            noNaN = false;
        }
        SideFxLogic.computeSideBounds(W, 420f, 1500f, false, b);
        pool.step(Float.NaN, Float.POSITIVE_INFINITY, b, H, rng);
        rings.step(Float.NEGATIVE_INFINITY, Float.NaN, Float.POSITIVE_INFINITY);
        for (int i = 0; i < SideFxLogic.MAX_PARTICLES; i++) {
            if (!finite(pool.x[i]) || !finite(pool.y[i]) || !finite(pool.life[i])) noNaN = false;
        }
        for (int i = 0; i < SideFxLogic.MAX_RINGS; i++) {
            if (!finite(rings.prog[i]) || !finite(rings.strength[i])) noNaN = false;
        }
        ok("chuỗi khung cực trị (NaN/Inf/âm/rất lớn) không sinh NaN", noNaN);

        System.out.println("SideFxLogicTest done, fail=" + fail);
        if (fail > 0) System.exit(1);
    }
}

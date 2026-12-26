package com.lamslab.launcher;

import java.util.Random;

/**
 * Thuần Java (không import android.*): toàn bộ hình học, chọn kiểu, mờ dần, vùng tĩnh (quiet zone),
 * bộ lọc khung cực trị và bể hạt có trần cho hiệu ứng nhạc hai bên màn ảnh toàn màn hình (SideFxView).
 */
public final class SideFxLogic {
    public static final int STYLE_BARS = 0;
    public static final int STYLE_WAVES = 1;
    public static final int STYLE_RINGS = 2;
    public static final int STYLE_NOTES = 3;
    public static final int STYLE_COUNT = 4;

    public static final int BANDS = 28;
    public static final float MIN_SIDE_PX = 120f;
    public static final float WIDE_LEFT_FRAC = 0.45f;
    public static final float WIDE_MAX_OPACITY = 0.60f;
    public static final float QUIET_ZONE_MAX_ALPHA = 0.35f;
    public static final float QUIET_FEATHER_PX = 16f;
    public static final float EDGE_GAP_PX = 4f;
    public static final float EDGE_FADE_PX = 36f;

    public static final float FADE_IN_SEC = 0.25f;
    public static final float FADE_OUT_SEC = 0.60f;

    public static final float DRIVING_SPEED_KMH = 5f;
    public static final long FRAME_DELAY_IDLE_MS = 42L;      // <= 24 fps
    public static final long FRAME_DELAY_DRIVING_MS = 67L;   // <= 15 fps

    public static final float MIN_BAR_THICKNESS_PX = 8f;
    public static final float BAR_MAX_LEN_FRAC = 0.85f;

    public static final int MAX_NOTES = 24;
    public static final int MAX_SPARKS = 36;
    public static final int MAX_PARTICLES = MAX_NOTES + MAX_SPARKS;
    public static final int MAX_RINGS = 6;

    private SideFxLogic() { }

    /** Vùng vẽ hai bên đã cắt gọn: không bao giờ chờm lên ảnh thật. */
    public static final class SideBounds {
        public float leftStart;
        public float leftEnd;
        public float rightStart;
        public float rightEnd;
        public boolean hasLeft;
        public boolean hasRight;
        public float maxOpacity;
        public boolean wideMode;

        public float leftWidth() { return hasLeft ? Math.max(0f, leftEnd - leftStart) : 0f; }
        public float rightWidth() { return hasRight ? Math.max(0f, rightEnd - rightStart) : 0f; }
    }

    /**
     * Tính hình học vùng trống trái [0..photoLeft] và phải [photoRight..screenW].
     * - Ảnh ngang phủ kín (wide = true): chỉ vẽ ở 45% bên trái, tối đa 60% độ mờ, bên phải tắt.
     * - Khoảng trống < 120 px → bên đó không vẽ.
     */
    public static void computeSideBounds(float screenW, float photoLeft, float photoRight, boolean wide, SideBounds out) {
        if (out == null) return;
        float sw = sanitizePositive(screenW);
        out.wideMode = wide;
        if (sw <= 0f) {
            out.leftStart = out.leftEnd = out.rightStart = out.rightEnd = 0f;
            out.hasLeft = false;
            out.hasRight = false;
            out.maxOpacity = wide ? WIDE_MAX_OPACITY : 1f;
            return;
        }
        if (wide) {
            float le = sw * WIDE_LEFT_FRAC;
            out.leftStart = 0f;
            out.leftEnd = le;
            out.hasLeft = le >= MIN_SIDE_PX;
            out.rightStart = sw;
            out.rightEnd = sw;
            out.hasRight = false;
            out.maxOpacity = WIDE_MAX_OPACITY;
            return;
        }
        float pl = clamp(sanitizeFinite(photoLeft, 0f), 0f, sw);
        float pr = clamp(sanitizeFinite(photoRight, sw), pl, sw);

        out.leftStart = 0f;
        out.leftEnd = pl;
        out.hasLeft = (pl - 0f) >= MIN_SIDE_PX;

        out.rightStart = pr;
        out.rightEnd = sw;
        out.hasRight = (sw - pr) >= MIN_SIDE_PX;

        out.maxOpacity = 1f;
    }

    /** Chọn kiểu mới trong 0..3 luôn khác kiểu vừa chạy. */
    public static int pickNextStyle(int currentStyle, int rawPick) {
        if (currentStyle >= 0 && currentStyle < STYLE_COUNT) {
            int avail = STYLE_COUNT - 1;
            int step = ((rawPick % avail) + avail) % avail;
            int candidate = step;
            if (candidate >= currentStyle) candidate++;
            return candidate;
        }
        return ((rawPick % STYLE_COUNT) + STYLE_COUNT) % STYLE_COUNT;
    }

    public static int pickNextStyle(int currentStyle, Random rng) {
        int raw = rng != null ? rng.nextInt(STYLE_COUNT) : 0;
        return pickNextStyle(currentStyle, raw);
    }

    /** Trả pal.accent cùng 2 màu neon phụ nổi bật. */
    public static void buildNeonPalette(int accent, int[] out3) {
        if (out3 == null || out3.length < 3) return;
        int main = (accent & 0x00FFFFFF) | 0xFF000000;
        int r = (main >> 16) & 0xFF;
        int g = (main >> 8) & 0xFF;
        int b = main & 0xFF;
        out3[0] = main;
        // Chọn 2 màu neon phụ có tương phản tốt với màu nhấn
        if (b > r && g >= r) {
            // Nhấn xanh dương / cyan → phụ hồng neon & tím điện
            out3[1] = 0xFFFF2EDB;
            out3[2] = 0xFF9B4DFF;
        } else if (r >= g && r >= b) {
            // Nhấn đỏ / cam / hồng → phụ cyan neon & vàng chanh neon
            out3[1] = 0xFF00F5FF;
            out3[2] = 0xFFFFE600;
        } else {
            // Nhấn xanh lá → phụ cyan neon & hồng neon
            out3[1] = 0xFF00F5FF;
            out3[2] = 0xFFFF2EDB;
        }
    }

    /** Tốc độ khung hình: ≤ 24 fps khi đỗ, ≤ 15 fps khi xe chạy > 5 km/h. */
    public static long frameDelayMs(float speedKmh) {
        float s = sanitizePositive(speedKmh);
        return s > DRIVING_SPEED_KMH ? FRAME_DELAY_DRIVING_MS : FRAME_DELAY_IDLE_MS;
    }

    /** Cập nhật độ mờ bật/tắt mượt; tắt hoàn toàn sau 0,6 s. */
    public static float stepFadeAlpha(float currentAlpha, boolean active, float dtSec) {
        float cur = sanitizeUnit(currentAlpha);
        float dt = clamp(sanitizePositive(dtSec), 0f, 0.25f);
        if (active) {
            float next = cur + dt / FADE_IN_SEC;
            return next > 1f ? 1f : next;
        } else {
            float next = cur - dt / FADE_OUT_SEC;
            return next < 0f ? 0f : next;
        }
    }

    public static boolean shouldStopDrawing(float fadeAlpha, boolean active) {
        return !active && sanitizeUnit(fadeAlpha) <= 0.0001f;
    }

    /**
     * Hệ số độ mờ cho điểm (x, y) theo danh sách vùng tĩnh (quietZones dạng [l, t, r, b, ...]).
     * Trong vùng tĩnh luôn ≤ 0.35; ngoài vùng tĩnh + biên mượt trả 1.0.
     */
    public static float quietAlphaScale(float x, float y, float[] zoneRects, int zoneCount) {
        if (zoneRects == null || zoneCount <= 0) return 1f;
        float fx = sanitizeFinite(x, 0f);
        float fy = sanitizeFinite(y, 0f);
        int maxZ = Math.min(zoneCount, zoneRects.length / 4);
        float scale = 1f;
        for (int i = 0; i < maxZ; i++) {
            int o = i * 4;
            float l = zoneRects[o];
            float t = zoneRects[o + 1];
            float r = zoneRects[o + 2];
            float b = zoneRects[o + 3];
            if (r <= l || b <= t) continue;
            float dx = fx < l ? (l - fx) : (fx > r ? (fx - r) : 0f);
            float dy = fy < t ? (t - fy) : (fy > b ? (fy - b) : 0f);
            float dist = dx > dy ? dx : dy;
            if (dist <= 0f) {
                return QUIET_ZONE_MAX_ALPHA;
            }
            if (dist < QUIET_FEATHER_PX) {
                float u = dist / QUIET_FEATHER_PX;
                float s = QUIET_ZONE_MAX_ALPHA + (1f - QUIET_ZONE_MAX_ALPHA) * u;
                if (s < scale) scale = s;
            }
        }
        return scale;
    }

    /** Hệ số độ mờ cho hình chữ nhật (l, t, r, b): nếu giao với bất kỳ vùng tĩnh nào → ≤ 0.35. */
    public static float quietAlphaScaleForRect(float l, float t, float r, float b, float[] zoneRects, int zoneCount) {
        if (zoneRects == null || zoneCount <= 0) return 1f;
        float fl = sanitizeFinite(l, 0f);
        float ft = sanitizeFinite(t, 0f);
        float fr = sanitizeFinite(r, fl);
        float fb = sanitizeFinite(b, ft);
        int maxZ = Math.min(zoneCount, zoneRects.length / 4);
        for (int i = 0; i < maxZ; i++) {
            int o = i * 4;
            float zl = zoneRects[o];
            float zt = zoneRects[o + 1];
            float zr = zoneRects[o + 2];
            float zb = zoneRects[o + 3];
            if (zr <= zl || zb <= zt) continue;
            if (fr > zl && fl < zr && fb > zt && ft < zb) {
                return QUIET_ZONE_MAX_ALPHA;
            }
        }
        return quietAlphaScale((fl + fr) * 0.5f, (ft + fb) * 0.5f, zoneRects, zoneCount);
    }

    /** Mờ dần ở mép tiếp giáp ảnh để không tạo đường cắt cứng hoặc chờm lên ảnh. */
    public static float edgeFadeScale(float x, float regionStart, float regionEnd, boolean photoOnRight) {
        float w = regionEnd - regionStart;
        if (w <= 0f) return 0f;
        float fadeW = Math.min(EDGE_FADE_PX, w * 0.25f);
        if (fadeW <= 0.001f) return 1f;
        float dist = photoOnRight ? (regionEnd - x) : (x - regionStart);
        if (dist <= 0f) return 0f;
        if (dist >= fadeW) return 1f;
        return dist / fadeW;
    }

    /** Độ dài cột ngang (STYLE_BARS), không vượt 85% khoảng trống và không vượt mép vùng. */
    public static float barLengthPx(float level01, float regionWidth) {
        float lv = sanitizeUnit(level01);
        float rw = sanitizePositive(regionWidth);
        float maxLen = Math.max(0f, rw * BAR_MAX_LEN_FRAC - EDGE_GAP_PX);
        return lv * maxLen;
    }

    /** Bề dày cột ngang: luôn ≥ 8 px. */
    public static float barThicknessPx(float viewHeight) {
        float h = sanitizePositive(viewHeight);
        float pitch = h / (float) BANDS;
        float t = pitch * 0.54f;
        return t < MIN_BAR_THICKNESS_PX ? MIN_BAR_THICKNESS_PX : t;
    }

    /** Làm sạch 28 dải phổ từ AudioTap (chống NaN, ±Infinity, âm, >1). */
    public static void sanitizeBands(float[] in, float[] out28) {
        if (out28 == null || out28.length < BANDS) return;
        if (in == null || in.length == 0) {
            for (int i = 0; i < BANDS; i++) out28[i] = 0f;
            return;
        }
        int n = Math.min(BANDS, in.length);
        for (int i = 0; i < n; i++) {
            out28[i] = sanitizeUnit(in[i]);
        }
        for (int i = n; i < BANDS; i++) {
            out28[i] = 0f;
        }
    }

    /** Chuyển động giả theo nhịp (~116 BPM) khi không có quyền ghi âm hoặc không có tín hiệu thật. */
    public static void fillSyntheticBands(float timeSec, float[] out28) {
        if (out28 == null || out28.length < BANDS) return;
        float t = sanitizeFinite(timeSec, 0f);
        // Giữ pha nhỏ để sin/cos không mất độ chính xác khi timeSec lớn
        double beatPhase = (t * 1.9333333) % 1.0;
        if (beatPhase < 0.0) beatPhase += 1.0;
        float beatPulse = (float) Math.pow(Math.max(0.0, 1.0 - beatPhase * 2.4), 2.0);
        double slow = (t * 1.1) % (Math.PI * 2.0);
        double fast = (t * 3.7) % (Math.PI * 2.0);
        for (int i = 0; i < BANDS; i++) {
            float u = i / (float) (BANDS - 1);
            float bassWeight = (1f - u) * (1f - u);
            float wave = 0.5f + 0.5f * (float) Math.sin(slow + i * 0.42);
            float shimmer = 0.5f + 0.5f * (float) Math.cos(fast - i * 0.65);
            float v = 0.16f + 0.44f * bassWeight * (0.4f + 0.6f * beatPulse)
                    + 0.24f * wave + 0.14f * shimmer;
            out28[i] = sanitizeUnit(v);
        }
    }

    public static float syntheticBass(float timeSec) {
        float t = sanitizeFinite(timeSec, 0f);
        double beatPhase = (t * 1.9333333) % 1.0;
        if (beatPhase < 0.0) beatPhase += 1.0;
        float pulse = (float) Math.pow(Math.max(0.0, 1.0 - beatPhase * 2.2), 2.0);
        return sanitizeUnit(0.24f + 0.66f * pulse);
    }

    public static float syntheticEnergy(float timeSec) {
        float t = sanitizeFinite(timeSec, 0f);
        double slow = (t * 0.85) % (Math.PI * 2.0);
        return sanitizeUnit(0.45f + 0.25f * (0.5f + 0.5f * (float) Math.sin(slow)));
    }

    public static float syntheticOnset(float timeSec, float prevTimeSec) {
        float t = sanitizeFinite(timeSec, 0f);
        float p = sanitizeFinite(prevTimeSec, t);
        if (t < p) return 0f;
        int curBeat = (int) Math.floor(t * 1.9333333);
        int prevBeat = (int) Math.floor(p * 1.9333333);
        return curBeat > prevBeat ? 0.68f : 0f;
    }

    public static float sanitizeUnit(float v) {
        if (Float.isNaN(v) || Float.isInfinite(v) || v <= 0f) return 0f;
        return v >= 1f ? 1f : v;
    }

    public static float sanitizePositive(float v) {
        if (Float.isNaN(v) || Float.isInfinite(v) || v <= 0f) return 0f;
        return v;
    }

    public static float sanitizeFinite(float v, float fallback) {
        return (Float.isNaN(v) || Float.isInfinite(v)) ? fallback : v;
    }

    public static float clamp(float v, float min, float max) {
        if (Float.isNaN(v)) return min;
        return v < min ? min : (v > max ? max : v);
    }

    public static int withAlpha(int argb, int alpha) {
        int a = alpha < 0 ? 0 : (alpha > 255 ? 255 : alpha);
        return (argb & 0x00FFFFFF) | (a << 24);
    }

    /**
     * Bể hạt cố định (zero-allocation): chứa cả nốt nhạc (MAX_NOTES) và đốm sáng (MAX_SPARKS).
     * Tốc độ bay lên tăng theo năng lượng âm thanh; số hạt sống luôn ≤ MAX_PARTICLES.
     */
    public static final class ParticlePool {
        public final float[] x = new float[MAX_PARTICLES];
        public final float[] y = new float[MAX_PARTICLES];
        public final float[] vx = new float[MAX_PARTICLES];
        public final float[] vy = new float[MAX_PARTICLES];
        public final float[] size = new float[MAX_PARTICLES];
        public final float[] life = new float[MAX_PARTICLES];
        public final float[] maxLife = new float[MAX_PARTICLES];
        public final float[] phase = new float[MAX_PARTICLES];
        public final int[] colorIdx = new int[MAX_PARTICLES];
        public final boolean[] isNote = new boolean[MAX_PARTICLES];
        public final boolean[] onRight = new boolean[MAX_PARTICLES];
        private int noteCursor = 0;
        private int sparkCursor = 0;
        private float spawnAccum = 0f;

        public void clear() {
            for (int i = 0; i < MAX_PARTICLES; i++) life[i] = 0f;
            spawnAccum = 0f;
        }

        public int activeCount() {
            int c = 0;
            for (int i = 0; i < MAX_PARTICLES; i++) if (life[i] > 0f) c++;
            return c;
        }

        public int activeNoteCount() {
            int c = 0;
            for (int i = 0; i < MAX_NOTES; i++) if (life[i] > 0f) c++;
            return c;
        }

        public int activeSparkCount() {
            int c = 0;
            for (int i = MAX_NOTES; i < MAX_PARTICLES; i++) if (life[i] > 0f) c++;
            return c;
        }

        public void step(float dtSec, float energy01, SideBounds bounds, float viewH, Random rng) {
            float dt = clamp(sanitizePositive(dtSec), 0f, 0.25f);
            float e = sanitizeUnit(energy01);
            float h = sanitizePositive(viewH);
            if (h <= 0f || bounds == null || (!bounds.hasLeft && !bounds.hasRight)) return;

            float speedBoost = 0.65f + 1.45f * e;
            for (int i = 0; i < MAX_PARTICLES; i++) {
                if (life[i] <= 0f) continue;
                life[i] -= dt;
                if (life[i] <= 0f) {
                    life[i] = 0f;
                    continue;
                }
                phase[i] += dt * (2.2f + e * 2.0f);
                x[i] += (vx[i] + (float) Math.sin(phase[i]) * 14f) * dt;
                y[i] += vy[i] * speedBoost * dt;

                // Giữ hạt trong đúng vùng bên của nó, không chờm lên ảnh
                float rStart = onRight[i] ? bounds.rightStart : bounds.leftStart;
                float rEnd = onRight[i] ? bounds.rightEnd : bounds.leftEnd;
                if (rEnd <= rStart) {
                    life[i] = 0f;
                } else {
                    float pad = Math.min(12f, (rEnd - rStart) * 0.1f);
                    if (x[i] < rStart + pad) x[i] = rStart + pad;
                    if (x[i] > rEnd - pad) x[i] = rEnd - pad;
                    if (y[i] < -24f) life[i] = 0f;
                }
            }

            // Sinh thêm hạt theo năng lượng (có trần cứng MAX_NOTES / MAX_SPARKS)
            float spawnRate = 6f + 18f * e;
            spawnAccum += dt * spawnRate;
            int toSpawn = (int) spawnAccum;
            if (toSpawn > 4) toSpawn = 4;
            spawnAccum -= toSpawn;

            for (int k = 0; k < toSpawn; k++) {
                boolean rightSide;
                if (bounds.hasLeft && bounds.hasRight) {
                    rightSide = rng != null ? rng.nextBoolean() : ((k & 1) == 1);
                } else {
                    rightSide = bounds.hasRight;
                }
                boolean spawnNote = (rng != null ? (rng.nextInt(5) < 2) : ((k & 1) == 0));
                spawnOne(spawnNote, rightSide, bounds, h, e, rng);
            }
        }

        private void spawnOne(boolean note, boolean rightSide, SideBounds bounds, float viewH, float e, Random rng) {
            int idx;
            if (note) {
                idx = noteCursor;
                noteCursor = (noteCursor + 1) % MAX_NOTES;
            } else {
                idx = MAX_NOTES + sparkCursor;
                sparkCursor = (sparkCursor + 1) % MAX_SPARKS;
            }
            float rStart = rightSide ? bounds.rightStart : bounds.leftStart;
            float rEnd = rightSide ? bounds.rightEnd : bounds.leftEnd;
            float rw = rEnd - rStart;
            if (rw <= 0f) return;

            float f1 = rng != null ? rng.nextFloat() : 0.5f;
            float f2 = rng != null ? rng.nextFloat() : 0.5f;
            float f3 = rng != null ? rng.nextFloat() : 0.5f;

            x[idx] = rStart + rw * (0.12f + 0.76f * f1);
            y[idx] = viewH * (0.72f + 0.26f * f2);
            vx[idx] = (f3 - 0.5f) * 18f;
            vy[idx] = -(note ? (65f + 55f * f2) : (85f + 80f * f2));
            size[idx] = note ? (18f + 12f * f3) : (4.5f + 5.5f * f3);
            maxLife[idx] = note ? (2.6f + 1.4f * f1) : (1.8f + 1.4f * f1);
            life[idx] = maxLife[idx];
            phase[idx] = f1 * 6.283185f;
            colorIdx[idx] = rng != null ? rng.nextInt(3) : (idx % 3);
            isNote[idx] = note;
            onRight[idx] = rightSide;
        }
    }

    /** Bể vòng sóng nở theo tiếng trầm (STYLE_RINGS), tối đa MAX_RINGS vòng. */
    public static final class RingPool {
        public final float[] prog = new float[MAX_RINGS];
        public final float[] strength = new float[MAX_RINGS];
        public final int[] colorIdx = new int[MAX_RINGS];
        private int cursor = 0;
        private float cooldown = 0f;

        public RingPool() {
            clear();
        }

        public void clear() {
            for (int i = 0; i < MAX_RINGS; i++) prog[i] = -1f;
            cooldown = 0f;
        }

        public int activeCount() {
            int c = 0;
            for (int i = 0; i < MAX_RINGS; i++) if (prog[i] >= 0f && prog[i] <= 1f) c++;
            return c;
        }

        public void step(float dtSec, float bass01, float onset01) {
            float dt = clamp(sanitizePositive(dtSec), 0f, 0.25f);
            float b = sanitizeUnit(bass01);
            float o = sanitizeUnit(onset01);
            cooldown = Math.max(0f, cooldown - dt);

            float speed = 0.55f + 0.75f * b;
            for (int i = 0; i < MAX_RINGS; i++) {
                if (prog[i] < 0f) continue;
                prog[i] += dt * speed;
                if (prog[i] > 1f) prog[i] = -1f;
            }

            if ((o >= 0.22f || b >= 0.55f) && cooldown <= 0f) {
                int idx = cursor;
                cursor = (cursor + 1) % MAX_RINGS;
                prog[idx] = 0f;
                strength[idx] = clamp(0.45f + Math.max(o, b) * 0.55f, 0.35f, 1f);
                colorIdx[idx] = idx % 3;
                cooldown = 0.32f;
            }
        }
    }
}

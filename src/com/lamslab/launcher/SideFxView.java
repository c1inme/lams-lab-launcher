package com.lamslab.launcher;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.os.SystemClock;
import android.view.MotionEvent;
import android.view.View;

import java.util.Random;

/**
 * Hiệu ứng nhạc hai bên cho màn ảnh toàn màn hình (nền trong suốt, KHÔNG nhận chạm).
 * - Chỉ vẽ ở khoảng trống trái [0..photoLeft] và phải [photoRight..W]; ảnh ngang phủ kín chỉ vẽ 45% trái (≤ 60% alpha).
 * - 4 kiểu tự đổi khi sang bài, không lặp kiểu vừa rồi: BARS, WAVES, RINGS, NOTES.
 * - Tôn trọng quietZones (≤ 35% alpha), mờ dần 0,6 s khi nhạc dừng rồi ngừng vẽ hẳn.
 * - Zero-allocation trong onDraw; ≤ 24 fps (≤ 15 fps khi chạy > 5 km/h).
 */
public class SideFxView extends View {
    private static final int MAX_QUIET_ZONES = 16;
    private static final int WAVE_STEPS = 24;

    private final SideFxLogic.SideBounds bounds = new SideFxLogic.SideBounds();
    private final SideFxLogic.ParticlePool particles = new SideFxLogic.ParticlePool();
    private final SideFxLogic.RingPool rings = new SideFxLogic.RingPool();
    private final Random rng = new Random();

    private final int[] palette = new int[]{0xFF00F5FF, 0xFFFF2EDB, 0xFF9B4DFF};
    private final float[] quietRects = new float[MAX_QUIET_ZONES * 4];
    private int quietCount = 0;

    private float photoLeft = 0f;
    private float photoRight = 0f;
    private boolean photoWide = false;
    private boolean hasPhotoRect = false;

    private int style = SideFxLogic.STYLE_BARS;
    private boolean enabledFx = true;
    private boolean playing = false;
    private boolean paused = false;
    private float speedKmh = 0f;

    // Staging âm thanh thật từ AudioTap (thread-safe, zero-allocation)
    private final Object audioLock = new Object();
    private final float[] stagingBands = new float[SideFxLogic.BANDS];
    private float stagingBass = 0f;
    private float stagingEnergy = 0f;
    private float stagingOnset = 0f;
    private boolean stagingHasSignal = false;
    private long stagingUpdatedMs = 0L;

    private final float[] liveBands = new float[SideFxLogic.BANDS];
    private final float[] synthBands = new float[SideFxLogic.BANDS];
    private final float[] curBands = new float[SideFxLogic.BANDS];
    private float smoothBass = 0f;
    private float smoothEnergy = 0f;

    private float fadeAlpha = 0f;
    private float animSec = 0f;
    private long lastDrawMs = 0L;

    // Pre-allocated drawing objects (zero allocation in onDraw)
    private final Paint fillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint strokePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF tmpRect = new RectF();
    private final Path tmpPath = new Path();

    public SideFxView(Context context) {
        super(context);
        setClickable(false);
        setFocusable(false);
        setWillNotDraw(false);
        fillPaint.setStyle(Paint.Style.FILL);
        strokePaint.setStyle(Paint.Style.STROKE);
        strokePaint.setStrokeCap(Paint.Cap.ROUND);
        strokePaint.setStrokeJoin(Paint.Join.ROUND);
        style = SideFxLogic.pickNextStyle(-1, rng);
    }

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        return false;
    }

    public void setColors(Palette pal) {
        int acc = pal != null ? pal.accent : 0xFF00F5FF;
        SideFxLogic.buildNeonPalette(acc, palette);
        invalidate();
    }

    public void setPhotoRect(float left, float right, boolean wide) {
        this.photoLeft = left;
        this.photoRight = right;
        this.photoWide = wide;
        this.hasPhotoRect = true;
        recomputeBounds();
        if (fadeAlpha > 0f || isActive()) invalidate();
    }

    public void setQuietZones(RectF[] zones) {
        quietCount = 0;
        if (zones != null) {
            int n = Math.min(MAX_QUIET_ZONES, zones.length);
            for (int i = 0; i < n; i++) {
                RectF r = zones[i];
                if (r == null || r.right <= r.left || r.bottom <= r.top) continue;
                int o = quietCount * 4;
                quietRects[o] = r.left;
                quietRects[o + 1] = r.top;
                quietRects[o + 2] = r.right;
                quietRects[o + 3] = r.bottom;
                quietCount++;
            }
        }
    }

    public void setEnabledFx(boolean enabled) {
        if (this.enabledFx != enabled) {
            this.enabledFx = enabled;
            if (isActive() || fadeAlpha > 0f) kick();
        }
    }

    public void setPlaying(boolean pl) {
        if (this.playing != pl) {
            this.playing = pl;
            if (isActive() || fadeAlpha > 0f) kick();
        }
    }

    public void setSpeedKmh(float kmh) {
        this.speedKmh = SideFxLogic.sanitizePositive(kmh);
    }

    public void setPaused(boolean p) {
        if (this.paused == p) return;
        this.paused = p;
        if (p) {
            lastDrawMs = 0L;
        } else if (isActive() || fadeAlpha > 0f) {
            kick();
        }
    }

    /** Dừng ngay lập tức (khi onPause, tắt màn, đóng màn ảnh, onDestroy, build). */
    public void stopNow() {
        paused = true;
        playing = false;
        fadeAlpha = 0f;
        lastDrawMs = 0L;
        clearLiveAudio();
        particles.clear();
        rings.clear();
        for (int i = 0; i < SideFxLogic.BANDS; i++) curBands[i] = 0f;
        smoothBass = 0f;
        smoothEnergy = 0f;
        invalidate();
    }

    public void onTrackChanged() {
        style = SideFxLogic.pickNextStyle(style, rng);
        particles.clear();
        rings.clear();
        if (isActive() || fadeAlpha > 0f) kick();
    }

    public int currentStyle() {
        return style;
    }

    public void setAudioFrame(float[] bands28, float bassEnergy, float totalEnergy, float bassOnset, boolean hasSignal) {
        long now = SystemClock.uptimeMillis();
        synchronized (audioLock) {
            SideFxLogic.sanitizeBands(bands28, stagingBands);
            stagingBass = SideFxLogic.sanitizeUnit(bassEnergy);
            stagingEnergy = SideFxLogic.sanitizeUnit(totalEnergy);
            float on = SideFxLogic.sanitizeUnit(bassOnset);
            if (on > stagingOnset) stagingOnset = on;
            stagingHasSignal = hasSignal;
            stagingUpdatedMs = now;
        }
    }

    public void clearLiveAudio() {
        synchronized (audioLock) {
            for (int i = 0; i < SideFxLogic.BANDS; i++) stagingBands[i] = 0f;
            stagingBass = 0f;
            stagingEnergy = 0f;
            stagingOnset = 0f;
            stagingHasSignal = false;
            stagingUpdatedMs = 0L;
        }
    }

    private boolean isActive() {
        return enabledFx && playing && !paused;
    }

    private void kick() {
        if (isShown()) invalidate();
    }

    private void recomputeBounds() {
        int w = getWidth();
        if (w <= 0) return;
        if (!hasPhotoRect) {
            SideFxLogic.computeSideBounds(w, 0f, w, false, bounds);
        } else {
            SideFxLogic.computeSideBounds(w, photoLeft, photoRight, photoWide, bounds);
        }
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        recomputeBounds();
    }

    @Override
    protected void onVisibilityChanged(View changedView, int visibility) {
        super.onVisibilityChanged(changedView, visibility);
        if (visibility == VISIBLE && isShown()) {
            if (isActive() || fadeAlpha > 0f) kick();
        } else {
            lastDrawMs = 0L;
        }
    }

    @Override
    protected void onDetachedFromWindow() {
        super.onDetachedFromWindow();
        lastDrawMs = 0L;
        clearLiveAudio();
    }

    @Override
    protected void onDraw(Canvas c) {
        int w = getWidth(), h = getHeight();
        if (w <= 0 || h <= 0) return;
        if (paused) {
            lastDrawMs = 0L;
            return;
        }

        boolean active = isActive();
        if (SideFxLogic.shouldStopDrawing(fadeAlpha, active)) {
            lastDrawMs = 0L;
            return;
        }

        long now = SystemClock.uptimeMillis();
        float dt = (lastDrawMs == 0L) ? 0.042f : SideFxLogic.clamp((now - lastDrawMs) / 1000f, 0.004f, 0.12f);
        lastDrawMs = now;

        fadeAlpha = SideFxLogic.stepFadeAlpha(fadeAlpha, active, dt);
        if (SideFxLogic.shouldStopDrawing(fadeAlpha, active)) {
            lastDrawMs = 0L;
            return;
        }

        // Cập nhật tín hiệu âm thanh thật hoặc chuyển động giả theo nhịp
        float bassIn;
        float energyIn;
        float onsetIn;
        boolean liveSignal;
        synchronized (audioLock) {
            liveSignal = stagingHasSignal && stagingUpdatedMs > 0L && (now - stagingUpdatedMs <= 1500L);
            if (liveSignal) {
                System.arraycopy(stagingBands, 0, liveBands, 0, SideFxLogic.BANDS);
                bassIn = stagingBass;
                energyIn = stagingEnergy;
                onsetIn = stagingOnset;
                stagingOnset = 0f;
            } else {
                bassIn = 0f;
                energyIn = 0f;
                onsetIn = 0f;
            }
        }

        float prevAnim = animSec;
        animSec += dt;
        float[] targetBands;
        if (liveSignal) {
            targetBands = liveBands;
        } else {
            SideFxLogic.fillSyntheticBands(animSec, synthBands);
            targetBands = synthBands;
            bassIn = SideFxLogic.syntheticBass(animSec);
            energyIn = SideFxLogic.syntheticEnergy(animSec);
            onsetIn = SideFxLogic.syntheticOnset(animSec, prevAnim);
        }

        float att = 1f - (float) Math.exp(-dt / 0.045f);
        float dec = 1f - (float) Math.exp(-dt / 0.15f);
        for (int i = 0; i < SideFxLogic.BANDS; i++) {
            float tgt = active ? targetBands[i] : 0f;
            float cur = curBands[i];
            cur += (tgt - cur) * (tgt > cur ? att : dec);
            curBands[i] = SideFxLogic.sanitizeUnit(cur);
        }
        float tgtBass = active ? bassIn : 0f;
        float tgtEnergy = active ? energyIn : 0f;
        smoothBass += (tgtBass - smoothBass) * (tgtBass > smoothBass ? att : dec);
        smoothEnergy += (tgtEnergy - smoothEnergy) * (tgtEnergy > smoothEnergy ? att : dec);

        recomputeBounds();
        float masterAlpha = fadeAlpha * bounds.maxOpacity;
        if (masterAlpha > 0.003f && (bounds.hasLeft || bounds.hasRight)) {
            switch (style) {
                case SideFxLogic.STYLE_WAVES:
                    drawWaves(c, h, masterAlpha);
                    break;
                case SideFxLogic.STYLE_RINGS:
                    rings.step(dt, smoothBass, active ? onsetIn : 0f);
                    drawRings(c, h, masterAlpha);
                    break;
                case SideFxLogic.STYLE_NOTES:
                    particles.step(dt, active ? smoothEnergy : 0f, bounds, h, rng);
                    drawNotes(c, h, masterAlpha);
                    break;
                case SideFxLogic.STYLE_BARS:
                default:
                    drawBars(c, h, masterAlpha);
                    break;
            }
        }

        if ((active || fadeAlpha > 0.0001f) && isShown() && !paused) {
            postInvalidateDelayed(SideFxLogic.frameDelayMs(speedKmh));
        } else {
            lastDrawMs = 0L;
        }
    }

    // ───────────────────────────── 4 kiểu hiệu ứng ─────────────────────────────

    /** Kiểu 0: Cột ngang mọc từ mép ảnh ra ngoài theo 28 dải, hai bên đối xứng. */
    private void drawBars(Canvas c, int h, float masterAlpha) {
        float thickness = SideFxLogic.barThicknessPx(h);
        float pitch = h / (float) SideFxLogic.BANDS;
        float corner = thickness * 0.45f;

        if (bounds.hasLeft) {
            c.save();
            c.clipRect(bounds.leftStart, 0f, bounds.leftEnd, h);
            float rw = bounds.leftWidth();
            for (int i = 0; i < SideFxLogic.BANDS; i++) {
                float lv = curBands[i];
                float len = SideFxLogic.barLengthPx(lv, rw);
                if (len < 4f) continue;
                float cy = (i + 0.5f) * pitch;
                float top = cy - thickness * 0.5f;
                float bot = cy + thickness * 0.5f;
                float bl, br;
                if (bounds.wideMode) {
                    bl = bounds.leftStart + SideFxLogic.EDGE_GAP_PX;
                    br = Math.min(bounds.leftEnd - SideFxLogic.EDGE_GAP_PX, bl + len);
                } else {
                    br = bounds.leftEnd - SideFxLogic.EDGE_GAP_PX;
                    bl = Math.max(bounds.leftStart, br - len);
                }
                drawOneBar(c, bl, top, br, bot, corner, i, lv, masterAlpha,
                        bounds.leftStart, bounds.leftEnd, true);
            }
            c.restore();
        }

        if (bounds.hasRight) {
            c.save();
            c.clipRect(bounds.rightStart, 0f, bounds.rightEnd, h);
            float rw = bounds.rightWidth();
            for (int i = 0; i < SideFxLogic.BANDS; i++) {
                float lv = curBands[i];
                float len = SideFxLogic.barLengthPx(lv, rw);
                if (len < 4f) continue;
                float cy = (i + 0.5f) * pitch;
                float top = cy - thickness * 0.5f;
                float bot = cy + thickness * 0.5f;
                float bl = bounds.rightStart + SideFxLogic.EDGE_GAP_PX;
                float br = Math.min(bounds.rightEnd, bl + len);
                drawOneBar(c, bl, top, br, bot, corner, i, lv, masterAlpha,
                        bounds.rightStart, bounds.rightEnd, false);
            }
            c.restore();
        }
    }

    private void drawOneBar(Canvas c, float l, float t, float r, float b, float corner,
                            int bandIdx, float lv, float masterAlpha,
                            float regStart, float regEnd, boolean photoOnRight) {
        if (r <= l) return;
        float q = SideFxLogic.quietAlphaScaleForRect(l, t, r, b, quietRects, quietCount);
        float midX = (l + r) * 0.5f;
        float edge = SideFxLogic.edgeFadeScale(midX, regStart, regEnd, photoOnRight);
        float aScale = masterAlpha * q * (0.45f + 0.55f * edge);
        int col = palette[bandIdx % 3];

        // Quầng neon mềm
        int glowA = Math.round(92f * aScale * (0.55f + 0.45f * lv));
        fillPaint.setColor(SideFxLogic.withAlpha(col, glowA));
        tmpRect.set(l - 2f, t - 3f, r + 2f, b + 3f);
        c.drawRoundRect(tmpRect, corner + 2f, corner + 2f, fillPaint);

        // Thân cột rực
        int coreA = Math.round(225f * aScale * (0.65f + 0.35f * lv));
        fillPaint.setColor(SideFxLogic.withAlpha(col, coreA));
        tmpRect.set(l, t, r, b);
        c.drawRoundRect(tmpRect, corner, corner, fillPaint);

        // Đỉnh sáng trắng nhẹ ở đầu ngoài cột
        int tipA = Math.round(180f * aScale * lv);
        if (tipA > 10 && (r - l) > 10f) {
            fillPaint.setColor(SideFxLogic.withAlpha(0xFFFFFFFF, tipA));
            if (photoOnRight && !bounds.wideMode) {
                tmpRect.set(l, t + 1.5f, l + 5f, b - 1.5f);
            } else {
                tmpRect.set(r - 5f, t + 1.5f, r, b - 1.5f);
            }
            c.drawRoundRect(tmpRect, 2.5f, 2.5f, fillPaint);
        }
    }

    /** Kiểu 1: 3 dải sóng neon dọc chạy đối xứng hai bên. */
    private void drawWaves(Canvas c, int h, float masterAlpha) {
        if (bounds.hasLeft) {
            drawWaveRegion(c, bounds.leftStart, bounds.leftEnd, h, masterAlpha, true);
        }
        if (bounds.hasRight) {
            drawWaveRegion(c, bounds.rightStart, bounds.rightEnd, h, masterAlpha, false);
        }
    }

    private void drawWaveRegion(Canvas c, float rStart, float rEnd, int h, float masterAlpha, boolean photoOnRight) {
        float rw = rEnd - rStart;
        if (rw <= 0f) return;
        c.save();
        c.clipRect(rStart, 0f, rEnd, h);
        float stepY = h / (float) WAVE_STEPS;

        for (int wIdx = 0; wIdx < 3; wIdx++) {
            int col = palette[wIdx];
            float baseFrac = 0.28f + wIdx * 0.22f;
            float baseX = rStart + rw * (photoOnRight ? (1f - baseFrac) : baseFrac);
            float maxAmp = rw * (0.20f - wIdx * 0.03f);
            float freq = 3.2f + wIdx * 1.3f;
            float speed = 2.4f + wIdx * 0.9f;

            float prevX = 0f, prevY = 0f;
            for (int s = 0; s <= WAVE_STEPS; s++) {
                float u = s / (float) WAVE_STEPS;
                float y = u * h;
                int bIdx = Math.min(SideFxLogic.BANDS - 1, (s * SideFxLogic.BANDS) / (WAVE_STEPS + 1));
                float amp = maxAmp * (0.28f + 0.72f * curBands[bIdx]) * (0.65f + 0.35f * smoothEnergy);
                float offset = (float) Math.sin(u * Math.PI * freq + animSec * speed + wIdx * 1.4f) * amp;
                float x = SideFxLogic.clamp(baseX + offset, rStart + SideFxLogic.EDGE_GAP_PX, rEnd - SideFxLogic.EDGE_GAP_PX);

                if (s > 0) {
                    float mx = (prevX + x) * 0.5f;
                    float my = (prevY + y) * 0.5f;
                    float q = SideFxLogic.quietAlphaScale(mx, my, quietRects, quietCount);
                    float edge = SideFxLogic.edgeFadeScale(mx, rStart, rEnd, photoOnRight);
                    float aScale = masterAlpha * q * edge;

                    // Quầng ngoài
                    strokePaint.setStrokeWidth(14f - wIdx * 2f);
                    strokePaint.setColor(SideFxLogic.withAlpha(col, Math.round(78f * aScale)));
                    c.drawLine(prevX, prevY, x, y, strokePaint);

                    // Lõi neon
                    strokePaint.setStrokeWidth(5.5f - wIdx * 0.8f);
                    strokePaint.setColor(SideFxLogic.withAlpha(col, Math.round(230f * aScale)));
                    c.drawLine(prevX, prevY, x, y, strokePaint);
                }
                prevX = x;
                prevY = y;
            }
        }
        c.restore();
    }

    /** Kiểu 2: Vòng tròn nở theo tiếng trầm, cắt gọn trong vùng trống hai bên. */
    private void drawRings(Canvas c, int h, float masterAlpha) {
        if (bounds.hasLeft) {
            drawRingRegion(c, bounds.leftStart, bounds.leftEnd, h, masterAlpha, true);
        }
        if (bounds.hasRight) {
            drawRingRegion(c, bounds.rightStart, bounds.rightEnd, h, masterAlpha, false);
        }
    }

    private void drawRingRegion(Canvas c, float rStart, float rEnd, int h, float masterAlpha, boolean photoOnRight) {
        float rw = rEnd - rStart;
        if (rw <= 0f) return;
        c.save();
        c.clipRect(rStart, 0f, rEnd, h);

        float cx = rStart + rw * (photoOnRight && rw >= 520f ? 0.76f : 0.5f);   // bên trái rộng: né nút Thoát + biển
        float cy = h * 0.5f;
        float maxR = Math.min(rw * 0.48f, h * 0.44f);
        float qCenter = SideFxLogic.quietAlphaScale(cx, cy, quietRects, quietCount);

        // Tâm đập nhẹ theo bass
        float coreR = (30f + 34f * smoothBass);
        fillPaint.setColor(SideFxLogic.withAlpha(palette[0], Math.round(200f * masterAlpha * qCenter)));
        c.drawCircle(cx, cy, coreR, fillPaint);

        // 2.3.67: vành tia phổ nhạc quanh tâm (28 dải soi gương 2 nửa) – không cấp phát
        float r0 = coreR + 18f;
        float lenMax = Math.max(24f, maxR - r0);
        int spokes = SideFxLogic.BANDS * 2;
        strokePaint.setStrokeWidth(9f);
        for (int i = 0; i < spokes; i++) {
            int b = i < SideFxLogic.BANDS ? i : spokes - 1 - i;
            double a = -Math.PI / 2 + Math.PI * 2 * (i + 0.5) / spokes;
            float ca = (float) Math.cos(a), sa = (float) Math.sin(a);
            float r1 = r0 + 8f + lenMax * 0.8f * Math.max(0f, Math.min(1f, curBands[b]));
            float ex = cx + ca * r1, ey = cy + sa * r1;
            float q = SideFxLogic.quietAlphaScale(ex, ey, quietRects, quietCount);
            strokePaint.setColor(SideFxLogic.withAlpha(palette[b % 3], Math.round(225f * masterAlpha * q)));
            c.drawLine(cx + ca * r0, cy + sa * r0, ex, ey, strokePaint);
        }

        for (int i = 0; i < SideFxLogic.MAX_RINGS; i++) {
            float p = rings.prog[i];
            if (p < 0f || p > 1f) continue;
            float r = r0 + p * (maxR - r0);
            float fade = (1f - p) * rings.strength[i];
            int col = palette[rings.colorIdx[i] % 3];

            // Kiểm quiet zone trên bounding box vòng tròn
            float q = SideFxLogic.quietAlphaScaleForRect(cx - r, cy - r, cx + r, cy + r, quietRects, quietCount);
            float edge = SideFxLogic.edgeFadeScale(photoOnRight ? (cx + r) : (cx - r), rStart, rEnd, photoOnRight);
            float aScale = masterAlpha * fade * q * (0.35f + 0.65f * edge);

            strokePaint.setStrokeWidth(20f * (1f - p * 0.4f));
            strokePaint.setColor(SideFxLogic.withAlpha(col, Math.round(110f * aScale)));
            c.drawCircle(cx, cy, r, strokePaint);

            strokePaint.setStrokeWidth(8f * (1f - p * 0.35f));
            strokePaint.setColor(SideFxLogic.withAlpha(col, Math.round(255f * aScale)));
            c.drawCircle(cx, cy, r, strokePaint);
        }
        c.restore();
    }

    /** Kiểu 3: Nốt nhạc và đốm sáng bay lên, nhanh theo năng lượng. */
    private void drawNotes(Canvas c, int h, float masterAlpha) {
        if (bounds.hasLeft) {
            drawNotesRegion(c, bounds.leftStart, bounds.leftEnd, h, masterAlpha, false);
        }
        if (bounds.hasRight) {
            drawNotesRegion(c, bounds.rightStart, bounds.rightEnd, h, masterAlpha, true);
        }
    }

    private void drawNotesRegion(Canvas c, float rStart, float rEnd, int h, float masterAlpha, boolean rightSide) {
        if (rEnd <= rStart) return;
        c.save();
        c.clipRect(rStart, 0f, rEnd, h);

        for (int i = 0; i < SideFxLogic.MAX_PARTICLES; i++) {
            if (particles.life[i] <= 0f || particles.onRight[i] != rightSide) continue;
            float px = particles.x[i];
            float py = particles.y[i];
            float frac = particles.life[i] / Math.max(0.01f, particles.maxLife[i]);
            float env = frac < 0.2f ? (frac / 0.2f) : (frac > 0.85f ? ((1f - frac) / 0.15f) : 1f);
            float q = SideFxLogic.quietAlphaScale(px, py, quietRects, quietCount);
            float edge = SideFxLogic.edgeFadeScale(px, rStart, rEnd, !rightSide);
            float aScale = masterAlpha * env * q * edge;
            int col = palette[particles.colorIdx[i] % 3];
            float sz = particles.size[i];

            if (particles.isNote[i]) {
                // Vẽ nốt nhạc đơn (đầu bầu dục + thân + cờ) không cấp phát
                int glowA = Math.round(90f * aScale);
                fillPaint.setColor(SideFxLogic.withAlpha(col, glowA));
                c.drawCircle(px, py, sz * 0.72f, fillPaint);

                int coreA = Math.round(235f * aScale);
                fillPaint.setColor(SideFxLogic.withAlpha(col, coreA));
                tmpRect.set(px - sz * 0.38f, py - sz * 0.26f, px + sz * 0.38f, py + sz * 0.26f);
                c.drawOval(tmpRect, fillPaint);

                strokePaint.setStrokeWidth(Math.max(2.6f, sz * 0.13f));
                strokePaint.setColor(SideFxLogic.withAlpha(col, coreA));
                float stemX = px + sz * 0.30f;
                float stemTop = py - sz * 1.15f;
                c.drawLine(stemX, py, stemX, stemTop, strokePaint);

                tmpPath.reset();
                tmpPath.moveTo(stemX, stemTop);
                tmpPath.quadTo(stemX + sz * 0.55f, stemTop + sz * 0.25f, stemX + sz * 0.36f, stemTop + sz * 0.65f);
                c.drawPath(tmpPath, strokePaint);
            } else {
                // Đốm sáng neon
                fillPaint.setColor(SideFxLogic.withAlpha(col, Math.round(95f * aScale)));
                c.drawCircle(px, py, sz * 2.1f, fillPaint);
                fillPaint.setColor(SideFxLogic.withAlpha(col, Math.round(235f * aScale)));
                c.drawCircle(px, py, sz, fillPaint);
                fillPaint.setColor(SideFxLogic.withAlpha(0xFFFFFFFF, Math.round(180f * aScale)));
                c.drawCircle(px, py, sz * 0.45f, fillPaint);
            }
        }
        c.restore();
    }
}

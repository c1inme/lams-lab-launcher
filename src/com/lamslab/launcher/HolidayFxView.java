package com.lamslab.launcher;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.os.SystemClock;
import android.util.AttributeSet;
import android.view.MotionEvent;
import android.view.View;

/**
 * Lớp hiệu ứng động ngày lễ trong suốt phủ toàn stage (1920×720), không nhận chạm.
 * Hỗ trợ 4 dịp lễ (Giáng sinh, Tết Nguyên Đán, Trung thu, Quốc khánh) với 2 mức:
 * FULL (25 s, <= 24 fps, <= 140 hạt) rồi tự chuyển CALM (<= 15 fps, <= 45 hạt).
 *
 * Hiệu năng:
 * - Zero-allocation trong onDraw (toàn bộ Paint/Matrix/Path/RectF và sprite Bitmap dựng sẵn).
 * - Đo dt thật qua SystemClock.uptimeMillis(), giới hạn <= 100 ms.
 * - Ẩn / detach / paused thì dừng hẳn vòng vẽ; giải phóng toàn bộ Bitmap khi detach.
 */
public class HolidayFxView extends View {

    private final HolidayFxLogic logic = new HolidayFxLogic();

    private int holiday = HolidayTheme.NONE;
    private boolean day = false;
    private boolean started = false;
    private boolean paused = false;
    private boolean attached = false;
    private boolean frameScheduled = false;
    private long lastFrameMs = 0L;

    // Công cụ vẽ dựng sẵn (0 cấp phát trong onDraw)
    private final Paint spritePaint = new Paint(Paint.FILTER_BITMAP_FLAG | Paint.ANTI_ALIAS_FLAG);
    private final Paint linePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint corePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Matrix drawMatrix = new Matrix();
    private final Path tmpPath = new Path();

    // Sprite Bitmap nhỏ vẽ sẵn theo từng dịp lễ & chế độ ngày/đêm
    private boolean spritesDirty = true;
    private int spritesForHoliday = HolidayTheme.NONE;
    private boolean spritesForDay = false;

    private Bitmap bmpSnowFar;
    private Bitmap bmpSnowMid;
    private Bitmap bmpSnowCrystal;
    private Bitmap bmpMai;
    private Bitmap bmpDao;
    private Bitmap bmpLantern;
    private Bitmap bmpFirefly;
    private Bitmap bmpStar4;
    private Bitmap bmpGoldStar;
    private Bitmap bmpGlowGold;
    private Bitmap bmpGlowRed;
    private Bitmap bmpGlowPink;
    private Bitmap bmpGlowCyan;
    private Bitmap bmpGlowViolet;
    private final Bitmap[] bmpConfetti = new Bitmap[4];
    private final Bitmap[] bmpBalloons = new Bitmap[4];
    private Bitmap bmpRosePetal;
    private Bitmap bmpLacBird;
    private Bitmap bmpBubble;
    private Bitmap bmpLotusLantern;
    private Bitmap bmpLotusPetal;
    private Bitmap bmpPaperPlane;
    private Bitmap bmpHeart;

    // Runnable cố định cho nhịp vẽ (Java 7, không lambda, 0 cấp phát)
    private final Runnable frameRunnable = new Runnable() {
        @Override
        public void run() {
            frameScheduled = false;
            if (shouldAnimate()) {
                invalidate();
            } else {
                lastFrameMs = 0L;
            }
        }
    };

    public HolidayFxView(Context context) {
        super(context);
        init();
    }

    public HolidayFxView(Context context, AttributeSet attrs) {
        super(context, attrs);
        init();
    }

    private void init() {
        setClickable(false);
        setFocusable(false);
        setWillNotDraw(false);

        linePaint.setStyle(Paint.Style.STROKE);
        linePaint.setStrokeCap(Paint.Cap.ROUND);
        linePaint.setStrokeJoin(Paint.Join.ROUND);

        corePaint.setStyle(Paint.Style.FILL);
    }

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        return false;
    }

    // ===== API công khai =====

    public void setHoliday(int id, boolean day) {
        int next = HolidayTheme.isHoliday(id) ? id : HolidayTheme.NONE;
        boolean changed = (this.holiday != next || this.day != day);
        this.holiday = next;
        this.day = day;

        if (this.holiday == HolidayTheme.NONE) {
            stop();
            releaseSprites();
            return;
        }
        logic.setHoliday(this.holiday, this.day);
        if (changed) {
            spritesDirty = true;
            if (attached) {
                ensureSprites();
            }
            if (shouldAnimate()) {
                kickAnimation();
            } else {
                invalidate();
            }
        }
    }

    public void setAnchors(RectF hero, RectF avatar, RectF right) {
        logic.setAnchors(
                hero == null ? 0f : hero.left,
                hero == null ? 0f : hero.top,
                hero == null ? 0f : hero.right,
                hero == null ? 0f : hero.bottom,
                avatar == null ? 0f : avatar.left,
                avatar == null ? 0f : avatar.top,
                avatar == null ? 0f : avatar.right,
                avatar == null ? 0f : avatar.bottom,
                right == null ? 0f : right.left,
                right == null ? 0f : right.top,
                right == null ? 0f : right.right,
                right == null ? 0f : right.bottom
        );
    }

    public void start(boolean full) {
        if (!HolidayTheme.isHoliday(holiday)) {
            stop();
            return;
        }
        int w = getWidth();
        int h = getHeight();
        if (w > 0 && h > 0) {
            logic.setViewport(w, h);
        }
        started = true;
        lastFrameMs = 0L;
        logic.start(full);
        if (attached) {
            ensureSprites();
        }
        if (shouldAnimate()) {
            kickAnimation();
        }
    }

    public void stop() {
        started = false;
        cancelFrame();
        logic.stop();
        invalidate();
    }

    public void setPaused(boolean paused) {
        if (this.paused == paused) return;
        this.paused = paused;
        if (this.paused) {
            cancelFrame();
        } else if (shouldAnimate()) {
            lastFrameMs = 0L;
            kickAnimation();
        }
    }

    /** Chạm logo hoặc xem thử: phát lại đợt FULL 25 s ngay lập tức. */
    public void burst() {
        if (!HolidayTheme.isHoliday(holiday)) return;
        int w = getWidth();
        int h = getHeight();
        if (w > 0 && h > 0) {
            logic.setViewport(w, h);
        }
        started = true;
        logic.burst();
        if (attached) {
            ensureSprites();
        }
        if (shouldAnimate()) {
            lastFrameMs = 0L;
            kickAnimation();
        }
    }

    public boolean isRunning() {
        return started && !paused && HolidayTheme.isHoliday(holiday) && logic.isRunning();
    }

    public boolean isPaused() { return paused; }
    public int getHoliday() { return holiday; }
    public boolean isDay() { return day; }
    public boolean isFullMode() { return logic.isFullMode(); }
    public HolidayFxLogic getLogic() { return logic; }

    // ===== Vòng đời View =====

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        if (w > 0 && h > 0) {
            logic.setViewport(w, h);
        }
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        attached = true;
        if (HolidayTheme.isHoliday(holiday)) {
            ensureSprites();
        }
        if (shouldAnimate()) {
            lastFrameMs = 0L;
            kickAnimation();
        }
    }

    @Override
    protected void onDetachedFromWindow() {
        super.onDetachedFromWindow();
        attached = false;
        cancelFrame();
        releaseSprites();
    }

    @Override
    protected void onVisibilityChanged(View changedView, int visibility) {
        super.onVisibilityChanged(changedView, visibility);
        if (visibility == VISIBLE && shouldAnimate()) {
            lastFrameMs = 0L;
            kickAnimation();
        } else if (visibility != VISIBLE || !isShown()) {
            cancelFrame();
        }
    }

    @Override
    protected void onWindowVisibilityChanged(int visibility) {
        super.onWindowVisibilityChanged(visibility);
        if (visibility == VISIBLE && shouldAnimate()) {
            lastFrameMs = 0L;
            kickAnimation();
        } else if (visibility != VISIBLE) {
            cancelFrame();
        }
    }

    private boolean shouldAnimate() {
        return started && !paused && attached
                && HolidayTheme.isHoliday(holiday)
                && getWindowVisibility() == VISIBLE
                && isShown();
    }

    private void kickAnimation() {
        cancelFrame();
        invalidate();
    }

    private void cancelFrame() {
        removeCallbacks(frameRunnable);
        frameScheduled = false;
        lastFrameMs = 0L;
    }

    private void scheduleNextFrame() {
        if (frameScheduled || !shouldAnimate()) return;
        frameScheduled = true;
        postDelayed(frameRunnable, logic.currentFrameDelayMs());
    }

    // ===== Vòng vẽ chính (Zero-Allocation) =====

    @Override
    protected void onDraw(Canvas canvas) {
        if (!started || !HolidayTheme.isHoliday(holiday)) return;
        int w = getWidth();
        int h = getHeight();
        if (w <= 0 || h <= 0) return;

        if (logic.getWidth() != w || logic.getHeight() != h) {
            logic.setViewport(w, h);
        }

        if (spritesDirty || spritesForHoliday != holiday || spritesForDay != day) {
            ensureSprites();
        }

        boolean animateNow = shouldAnimate();
        if (animateNow) {
            long now = SystemClock.uptimeMillis();
            long dtMs;
            if (lastFrameMs == 0L) {
                dtMs = 16L;
            } else {
                dtMs = now - lastFrameMs;
                if (dtMs < 0L) dtMs = 0L;
                if (dtMs > HolidayFxLogic.MAX_DT_MS) dtMs = HolidayFxLogic.MAX_DT_MS;
            }
            lastFrameMs = now;
            logic.stepMillis(dtMs);
        }

        // 1. Vẽ vòng sáng chớp ở tâm nổ pháo hoa (nếu có)
        drawBurstFlashes(canvas);

        // 2. Vẽ toàn bộ hạt đang hoạt động từ mảng nguyên thuỷ của HolidayFxLogic
        final int cap = HolidayFxLogic.CAPACITY;
        final int[] kinds = logic.pKind;
        final int[] layers = logic.pLayer;
        final int[] colors = logic.pColor;
        final float[] xs = logic.pX;
        final float[] ys = logic.pY;
        final float[] pxs = logic.pPrevX;
        final float[] pys = logic.pPrevY;
        final float[] sizes = logic.pSize;
        final float[] angles = logic.pAngle;
        final float[] alphas = logic.pAlpha;
        final float[] flips = logic.pFlip;

        for (int i = 0; i < cap; i++) {
            int kind = kinds[i];
            if (kind == HolidayFxLogic.KIND_NONE) continue;
            float alpha = alphas[i];
            if (alpha <= 0.01f) continue;

            int a255 = Math.round(alpha * 255f);
            if (a255 <= 1) continue;
            if (a255 > 255) a255 = 255;

            float x = xs[i];
            float y = ys[i];
            float sz = sizes[i];

            switch (kind) {
                case HolidayFxLogic.KIND_SNOW: {
                    int layer = layers[i];
                    if (layer == 0 && bmpSnowFar != null) {
                        drawScaledSprite(canvas, bmpSnowFar, x, y, sz * 2.4f, 0f, 1f, a255);
                    } else if (layer == 1 && bmpSnowMid != null) {
                        drawScaledSprite(canvas, bmpSnowMid, x, y, sz * 2.5f, angles[i], 1f, a255);
                    } else if (bmpSnowCrystal != null) {
                        drawScaledSprite(canvas, bmpSnowCrystal, x, y, sz * 2.4f, angles[i], 1f, a255);
                    }
                    break;
                }

                case HolidayFxLogic.KIND_ROCKET: {
                    int col = colors[i];
                    // Vệt đuôi sáng mảnh từ prev -> current
                    linePaint.setColor(withAlpha(col, (int) (a255 * 0.72f)));
                    linePaint.setStrokeWidth(Math.max(1.8f, sz * 0.65f));
                    canvas.drawLine(pxs[i], pys[i], x, y, linePaint);

                    // Đầu tên lửa có quầng sáng từ sprite dựng sẵn
                    Bitmap glow = pickGlowBitmap(col);
                    if (glow != null) {
                        drawScaledSprite(canvas, glow, x, y, sz * 4.5f, 0f, 1f, a255);
                    }
                    corePaint.setColor(withAlpha(day ? col : 0xFFFFFFFF, a255));
                    canvas.drawCircle(x, y, sz * 0.65f, corePaint);
                    break;
                }

                case HolidayFxLogic.KIND_SPARK: {
                    int col = colors[i];
                    // Vệt đuôi pháo hoa (liễu rủ mảnh dài, hoa cúc rõ nét)
                    int trailAlpha = (int) (a255 * (layers[i] == HolidayFxLogic.BURST_WILLOW ? 0.78f : 0.68f));
                    linePaint.setColor(withAlpha(col, trailAlpha));
                    linePaint.setStrokeWidth(Math.max(1.4f, sz * 0.78f));
                    canvas.drawLine(pxs[i], pys[i], x, y, linePaint);

                    // Quầng sáng đầu tia
                    Bitmap glow = pickGlowBitmap(col);
                    if (glow != null) {
                        drawScaledSprite(canvas, glow, x, y, sz * 3.6f, 0f, 1f, (int) (a255 * 0.85f));
                    }
                    // Nhân sáng trắng ấm (đêm) hoặc đậm sắc (ngày)
                    corePaint.setColor(withAlpha(day ? col : 0xFFFFF8E0, a255));
                    canvas.drawCircle(x, y, sz * 0.52f, corePaint);
                    break;
                }

                case HolidayFxLogic.KIND_MAI_PETAL: {
                    if (bmpMai != null) {
                        float scaleX = 0.38f + 0.62f * Math.abs(flips[i]);
                        drawScaledSprite(canvas, bmpMai, x, y, sz * 2.1f, angles[i], scaleX, a255);
                    }
                    break;
                }

                case HolidayFxLogic.KIND_DAO_PETAL: {
                    if (bmpDao != null) {
                        float scaleX = 0.35f + 0.65f * Math.abs(flips[i]);
                        drawScaledSprite(canvas, bmpDao, x, y, sz * 2.1f, angles[i], scaleX, a255);
                    }
                    break;
                }

                case HolidayFxLogic.KIND_LANTERN: {
                    if (bmpLantern != null) {
                        drawScaledSprite(canvas, bmpLantern, x, y, sz * 2.3f, angles[i], 1f, a255);
                    }
                    break;
                }

                case HolidayFxLogic.KIND_FIREFLY: {
                    if (bmpFirefly != null) {
                        drawScaledSprite(canvas, bmpFirefly, x, y, sz * 3.2f, 0f, 1f, a255);
                    }
                    break;
                }

                case HolidayFxLogic.KIND_STAR: {
                    if (bmpStar4 != null) {
                        drawScaledSprite(canvas, bmpStar4, x, y, sz * 2.2f, 0f, 1f, a255);
                    }
                    break;
                }

                case HolidayFxLogic.KIND_SHOOTING_STAR: {
                    int col = colors[i];
                    float tx = pxs[i];
                    float ty = pys[i];
                    // Đuôi sao băng 2 lớp (ngoài mờ + lõi sáng)
                    linePaint.setColor(withAlpha(col, (int) (a255 * 0.38f)));
                    linePaint.setStrokeWidth(sz * 1.4f);
                    canvas.drawLine(tx, ty, x, y, linePaint);

                    float mx = (tx + x) * 0.5f;
                    float my = (ty + y) * 0.5f;
                    linePaint.setColor(withAlpha(day ? col : 0xFFFFFFFF, (int) (a255 * 0.85f)));
                    linePaint.setStrokeWidth(sz * 0.65f);
                    canvas.drawLine(mx, my, x, y, linePaint);

                    if (bmpStar4 != null) {
                        drawScaledSprite(canvas, bmpStar4, x, y, sz * 4.2f, 0f, 1f, a255);
                    }
                    break;
                }

                case HolidayFxLogic.KIND_GOLD_STAR: {
                    if (bmpGoldStar != null) {
                        float scaleX = 0.25f + 0.75f * Math.abs(flips[i]);
                        drawScaledSprite(canvas, bmpGoldStar, x, y, sz * 2.2f, angles[i], scaleX, a255);
                    }
                    break;
                }

                case HolidayFxLogic.KIND_CONFETTI: {
                    Bitmap cb = bmpConfetti[layers[i] & 3];
                    if (cb != null) {
                        float scaleX = 0.22f + 0.78f * Math.abs(flips[i]);
                        drawScaledSprite(canvas, cb, x, y, sz * 1.9f, angles[i], scaleX, a255);
                    }
                    break;
                }

                case HolidayFxLogic.KIND_ROSE_PETAL: {
                    if (bmpRosePetal != null) {
                        float scaleX = 0.34f + 0.66f * Math.abs(flips[i]);
                        drawScaledSprite(canvas, bmpRosePetal, x, y, sz * 2.0f, angles[i], scaleX, a255);
                    }
                    break;
                }

                case HolidayFxLogic.KIND_LAC_BIRD: {
                    if (bmpLacBird != null) {
                        drawScaledSprite(canvas, bmpLacBird, x, y, sz * 2.2f, angles[i], 1f, a255);
                    }
                    break;
                }

                case HolidayFxLogic.KIND_BALLOON: {
                    Bitmap bb = bmpBalloons[layers[i] & 3];
                    if (bb != null) {
                        drawScaledSprite(canvas, bb, x, y, sz * 2.0f, angles[i], 1f, a255);
                    }
                    break;
                }

                case HolidayFxLogic.KIND_BUBBLE: {
                    if (bmpBubble != null) {
                        drawScaledSprite(canvas, bmpBubble, x, y, sz * 2.1f, 0f, 1f, a255);
                    }
                    break;
                }

                case HolidayFxLogic.KIND_LOTUS_LANTERN: {
                    if (bmpLotusLantern != null) {
                        drawScaledSprite(canvas, bmpLotusLantern, x, y, sz * 2.2f, angles[i], 1f, a255);
                    }
                    break;
                }

                case HolidayFxLogic.KIND_LOTUS_PETAL: {
                    if (bmpLotusPetal != null) {
                        float scaleX = 0.35f + 0.65f * Math.abs(flips[i]);
                        drawScaledSprite(canvas, bmpLotusPetal, x, y, sz * 2.0f, angles[i], scaleX, a255);
                    }
                    break;
                }

                case HolidayFxLogic.KIND_PAPER_PLANE: {
                    // Vệt bay mảnh phía sau máy bay giấy
                    linePaint.setColor(withAlpha(colors[i], (int) (a255 * 0.35f)));
                    linePaint.setStrokeWidth(1.6f);
                    canvas.drawLine(pxs[i], pys[i], x, y, linePaint);
                    if (bmpPaperPlane != null) {
                        drawScaledSprite(canvas, bmpPaperPlane, x, y, sz * 2.1f, angles[i], 1f, a255);
                    }
                    break;
                }

                case HolidayFxLogic.KIND_HEART: {
                    if (bmpHeart != null) {
                        drawScaledSprite(canvas, bmpHeart, x, y, sz * 2.0f, angles[i], 1f, a255);
                    }
                    break;
                }

                default:
                    break;
            }
        }

        if (animateNow) {
            scheduleNextFrame();
        }
    }

    private void drawBurstFlashes(Canvas canvas) {
        final float[] fx = logic.flashX;
        final float[] fy = logic.flashY;
        final float[] fr = logic.flashRadius;
        final float[] fa = logic.flashAlpha;
        final int[] fc = logic.flashColor;
        for (int i = 0; i < HolidayFxLogic.MAX_FLASHES; i++) {
            float a = fa[i];
            if (a <= 0.01f) continue;
            Bitmap glow = pickGlowBitmap(fc[i]);
            if (glow == null) continue;
            int a255 = Math.round(a * 255f);
            if (a255 > 255) a255 = 255;
            if (a255 <= 1) continue;
            drawScaledSprite(canvas, glow, fx[i], fy[i], fr[i] * 2.0f, 0f, 1f, a255);
        }
    }

    private void drawScaledSprite(Canvas canvas, Bitmap bmp, float cx, float cy,
                                  float targetWidth, float angleDeg, float flipScaleX, int alpha255) {
        int bw = bmp.getWidth();
        int bh = bmp.getHeight();
        if (bw <= 0 || bh <= 0) return;

        float uniformScale = targetWidth / bw;
        drawMatrix.reset();
        drawMatrix.postTranslate(-bw * 0.5f, -bh * 0.5f);
        drawMatrix.postScale(uniformScale * flipScaleX, uniformScale);
        if (angleDeg != 0f) {
            drawMatrix.postRotate(angleDeg);
        }
        drawMatrix.postTranslate(cx, cy);

        spritePaint.setAlpha(alpha255);
        canvas.drawBitmap(bmp, drawMatrix, spritePaint);
    }

    private Bitmap pickGlowBitmap(int argb) {
        int r = (argb >> 16) & 0xFF;
        int g = (argb >> 8) & 0xFF;
        int b = argb & 0xFF;
        if (b > 170 && r < 140 && bmpGlowCyan != null) {
            return bmpGlowCyan;
        }
        if (b > 160 && r > 120 && g < 165 && bmpGlowViolet != null) {
            return bmpGlowViolet;
        }
        if (b > 110 && r > 180 && bmpGlowPink != null) {
            return bmpGlowPink;
        }
        if (g < 110 && r > 160 && bmpGlowRed != null) {
            return bmpGlowRed;
        }
        if (bmpGlowGold != null) return bmpGlowGold;
        if (bmpGlowRed != null) return bmpGlowRed;
        if (bmpGlowPink != null) return bmpGlowPink;
        if (bmpGlowCyan != null) return bmpGlowCyan;
        return bmpGlowViolet;
    }

    private static int withAlpha(int argb, int alpha255) {
        int a = alpha255 < 0 ? 0 : (alpha255 > 255 ? 255 : alpha255);
        return (argb & 0x00FFFFFF) | (a << 24);
    }

    // ===== Dựng & giải phóng sprite Bitmap nhỏ (chỉ chạy khi đổi lễ/ngày hoặc attach) =====

    private void ensureSprites() {
        if (!spritesDirty && spritesForHoliday == holiday && spritesForDay == day) {
            return;
        }
        releaseSprites();
        spritesForHoliday = holiday;
        spritesForDay = day;
        spritesDirty = false;

        switch (holiday) {
            case HolidayTheme.NOEL:
                bmpSnowFar = makeSnowDotSprite(14, day);
                bmpSnowMid = makeSnowMidSprite(24, day);
                bmpSnowCrystal = makeSnowCrystalSprite(48, day);
                break;
            case HolidayTheme.TET:
                bmpMai = makeFlowerSprite(32, day ? 0xFFE6A600 : 0xFFFFD84D,
                        day ? 0xFF8F2F06 : 0xFFB4460F, day ? 0xFFA66B00 : 0);
                bmpDao = makeFlowerSprite(30, day ? 0xFFDE4680 : 0xFFFF94BC,
                        day ? 0xFF8F1B4A : 0xFFE8437F, day ? 0xFFA62658 : 0);
                bmpGlowGold = makeRadialGlowSprite(24, day ? 0xFFD99100 : 0xFFFFDF5C);
                bmpGlowRed = makeRadialGlowSprite(24, day ? 0xFFC91C2B : 0xFFFF4655);
                bmpGlowPink = makeRadialGlowSprite(24, day ? 0xFFC72B6E : 0xFFFF7EB6);
                break;
            case HolidayTheme.TRUNGTHU:
                bmpLantern = makeLanternSprite(40, 52, day);
                bmpFirefly = makeRadialGlowSprite(22, day ? 0xFFB87800 : 0xFFFFEE7A);
                bmpStar4 = makeStar4Sprite(24, day);
                break;
            case HolidayTheme.QUOCKHANH:
            case HolidayTheme.LE_30_4:
                bmpGoldStar = makeGoldStar5Sprite(36, day);
                bmpGlowGold = makeRadialGlowSprite(24, day ? 0xFFC98A00 : 0xFFFFDF3B);
                bmpGlowRed = makeRadialGlowSprite(24, day ? 0xFFC6161C : 0xFFFF3636);
                break;
            case HolidayTheme.TET_DUONG:
                buildConfettiSprites(day);
                bmpGlowGold = makeRadialGlowSprite(24, day ? 0xFFC98A00 : 0xFFFFDF4D);
                bmpGlowCyan = makeRadialGlowSprite(24, day ? 0xFF0B6E99 : 0xFF5CD6FF);
                bmpGlowPink = makeRadialGlowSprite(24, day ? 0xFFC72B6E : 0xFFFF72B6);
                bmpGlowViolet = makeRadialGlowSprite(24, day ? 0xFF6B3FA0 : 0xFFC49BFF);
                break;
            case HolidayTheme.PHU_NU_83:
                bmpRosePetal = makeRosePetalSprite(30, 24,
                        day ? 0xFFC7246A : 0xFFFF78B4,
                        day ? 0xFF8F144A : 0xFFE03D82);
                break;
            case HolidayTheme.PHU_NU_20_10:
                bmpRosePetal = makeRosePetalSprite(30, 24,
                        day ? 0xFF7B4BB8 : 0xFFC89EFF,
                        day ? 0xFF53288A : 0xFF935DE0);
                break;
            case HolidayTheme.GIO_TO:
                bmpLacBird = makeLacBirdSprite(64, 34, day);
                bmpStar4 = makeStar4Sprite(22, day);
                break;
            case HolidayTheme.THIEU_NHI:
                buildBalloonSprites(day);
                bmpBubble = makeBubbleSprite(32, day);
                break;
            case HolidayTheme.VU_LAN:
                bmpLotusLantern = makeLotusLanternSprite(48, 38, day);
                bmpLotusPetal = makeLotusPetalSprite(26, 22, day);
                break;
            case HolidayTheme.NHA_GIAO:
                bmpPaperPlane = makePaperPlaneSprite(44, 28, day);
                bmpRosePetal = makeRosePetalSprite(28, 24,
                        day ? 0xFFD96488 : 0xFFFFB2C8,
                        day ? 0xFFCC8200 : 0xFFFFDF66);
                break;
            case HolidayTheme.BIRTHDAY:
                buildBalloonSprites(day);
                buildConfettiSprites(day);
                break;
            case HolidayTheme.WEDDING:
                bmpHeart = makeHeartSprite(30, 28, day);
                bmpRosePetal = makeRosePetalSprite(30, 24,
                        day ? 0xFFD13A75 : 0xFFFF96C2,
                        day ? 0xFFA31D52 : 0xFFE84D8C);
                bmpGlowPink = makeRadialGlowSprite(24, day ? 0xFFC72462 : 0xFFFF72A8);
                bmpGlowGold = makeRadialGlowSprite(24, day ? 0xFFC98A00 : 0xFFFFDF73);
                break;
            default:
                break;
        }
    }

    private void buildConfettiSprites(boolean isDay) {
        int[] cols = isDay
                ? new int[]{0xFF0B6E99, 0xFFD48900, 0xFFC72B6E, 0xFF158A63}
                : new int[]{0xFF5CD6FF, 0xFFFFDF4D, 0xFFFF7EB6, 0xFF5AE8B2};
        for (int i = 0; i < 4; i++) {
            bmpConfetti[i] = makeConfettiSprite(18, 12, cols[i]);
        }
    }

    private void buildBalloonSprites(boolean isDay) {
        int[] cols = isDay
                ? new int[]{0xFFD93B78, 0xFFE07A00, 0xFF0D8A70, 0xFF2274C7}
                : new int[]{0xFFFF7EB6, 0xFFFFC542, 0xFF4EE3C1, 0xFF66C2FF};
        for (int i = 0; i < 4; i++) {
            bmpBalloons[i] = makeBalloonSprite(34, 48, cols[i], isDay);
        }
    }

    private void releaseSprites() {
        bmpSnowFar = recycleBitmap(bmpSnowFar);
        bmpSnowMid = recycleBitmap(bmpSnowMid);
        bmpSnowCrystal = recycleBitmap(bmpSnowCrystal);
        bmpMai = recycleBitmap(bmpMai);
        bmpDao = recycleBitmap(bmpDao);
        bmpLantern = recycleBitmap(bmpLantern);
        bmpFirefly = recycleBitmap(bmpFirefly);
        bmpStar4 = recycleBitmap(bmpStar4);
        bmpGoldStar = recycleBitmap(bmpGoldStar);
        bmpGlowGold = recycleBitmap(bmpGlowGold);
        bmpGlowRed = recycleBitmap(bmpGlowRed);
        bmpGlowPink = recycleBitmap(bmpGlowPink);
        bmpGlowCyan = recycleBitmap(bmpGlowCyan);
        bmpGlowViolet = recycleBitmap(bmpGlowViolet);
        for (int i = 0; i < 4; i++) {
            bmpConfetti[i] = recycleBitmap(bmpConfetti[i]);
            bmpBalloons[i] = recycleBitmap(bmpBalloons[i]);
        }
        bmpRosePetal = recycleBitmap(bmpRosePetal);
        bmpLacBird = recycleBitmap(bmpLacBird);
        bmpBubble = recycleBitmap(bmpBubble);
        bmpLotusLantern = recycleBitmap(bmpLotusLantern);
        bmpLotusPetal = recycleBitmap(bmpLotusPetal);
        bmpPaperPlane = recycleBitmap(bmpPaperPlane);
        bmpHeart = recycleBitmap(bmpHeart);
        spritesDirty = true;
    }

    private static Bitmap recycleBitmap(Bitmap b) {
        if (b != null) {
            b.recycle();
        }
        return null;
    }

    // ----- Các hàm dựng sprite chi tiết -----

    private Bitmap makeSnowDotSprite(int size, boolean isDay) {
        Bitmap bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(bmp);
        float cx = size * 0.5f;
        float r = size * 0.44f;
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        if (isDay) {
            p.setStyle(Paint.Style.FILL);
            p.setColor(0xFFD6EEFF);
            c.drawCircle(cx, cx, r * 0.85f, p);
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(1.3f);
            p.setColor(0xB05A8EC0);
            c.drawCircle(cx, cx, r * 0.85f, p);
        } else {
            p.setShader(new RadialGradient(cx, cx, r,
                    new int[]{0xFFFFFFFF, 0xCCEEFAFF, 0x00FFFFFF},
                    new float[]{0f, 0.55f, 1f}, Shader.TileMode.CLAMP));
            c.drawCircle(cx, cx, r, p);
        }
        return bmp;
    }

    private Bitmap makeSnowMidSprite(int size, boolean isDay) {
        Bitmap bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(bmp);
        float cx = size * 0.5f;
        float r = size * 0.44f;
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        if (isDay) {
            p.setStyle(Paint.Style.FILL);
            p.setColor(0xFFE0F2FF);
            c.drawCircle(cx, cx, r * 0.78f, p);
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(1.6f);
            p.setColor(0xCC4E84B8);
            c.drawCircle(cx, cx, r * 0.78f, p);
        } else {
            p.setShader(new RadialGradient(cx, cx, r,
                    new int[]{0xFFFFFFFF, 0xD8E8F8FF, 0x00FFFFFF},
                    new float[]{0f, 0.5f, 1f}, Shader.TileMode.CLAMP));
            c.drawCircle(cx, cx, r, p);
        }
        return bmp;
    }

    /** Bông tuyết 6 cánh sắc nét; nền ngày dùng xanh nhạt có viền đậm để nổi trên thẻ trắng. */
    private Bitmap makeSnowCrystalSprite(int size, boolean isDay) {
        Bitmap bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(bmp);
        float cx = size * 0.5f;
        float r = size * 0.42f;
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeCap(Paint.Cap.ROUND);

        if (isDay) {
            // Viền xanh đậm hơn bọc ngoài 6 cánh
            drawSnowflakeArms(c, cx, cx, r, p, 0xD0467CB2, 3.6f);
            // Lõi xanh băng sáng
            drawSnowflakeArms(c, cx, cx, r, p, 0xFFEBF6FF, 1.9f);
        } else {
            // Quầng băng mềm
            drawSnowflakeArms(c, cx, cx, r, p, 0x58BBE8FF, 4.2f);
            // Cánh tuyết trắng tinh
            drawSnowflakeArms(c, cx, cx, r, p, 0xFFFFFFFF, 1.8f);
        }

        // Tâm lục giác nhỏ
        p.setStyle(Paint.Style.FILL);
        p.setColor(isDay ? 0xFFD2EAFF : 0xFFFFFFFF);
        c.drawCircle(cx, cx, size * 0.065f, p);
        if (isDay) {
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(1.2f);
            p.setColor(0xD0467CB2);
            c.drawCircle(cx, cx, size * 0.065f, p);
        }
        return bmp;
    }

    private static void drawSnowflakeArms(Canvas c, float cx, float cy, float r, Paint p, int color, float sw) {
        p.setColor(color);
        p.setStrokeWidth(sw);
        for (int k = 0; k < 6; k++) {
            double rad = k * Math.PI / 3.0;
            float cos = (float) Math.cos(rad);
            float sin = (float) Math.sin(rad);
            float ex = cx + cos * r;
            float ey = cy + sin * r;
            c.drawLine(cx, cy, ex, ey, p);

            // Hai cặp nhánh chữ V dọc mỗi cánh
            for (int b = 0; b < 2; b++) {
                float frac = (b == 0) ? 0.52f : 0.78f;
                float blen = (b == 0) ? (r * 0.30f) : (r * 0.20f);
                float bx = cx + cos * (r * frac);
                float by = cy + sin * (r * frac);
                double a1 = rad + 0.62;
                double a2 = rad - 0.62;
                c.drawLine(bx, by, bx + (float) Math.cos(a1) * blen, by + (float) Math.sin(a1) * blen, p);
                c.drawLine(bx, by, bx + (float) Math.cos(a2) * blen, by + (float) Math.sin(a2) * blen, p);
            }
        }
    }

    private Bitmap makeFlowerSprite(int size, int petalColor, int centerColor, int outlineColor) {
        Bitmap bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(bmp);
        float cx = size * 0.5f;
        float baseR = size * 0.26f;
        float pr = baseR * 0.66f;
        float dist = baseR * 0.88f;

        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        if (outlineColor != 0) {
            p.setStyle(Paint.Style.FILL);
            p.setColor(outlineColor);
            for (int a = 0; a < 5; a++) {
                double rad = a * 1.2566370614359172 - Math.PI * 0.5;
                c.drawCircle(cx + (float) (dist * Math.cos(rad)), cx + (float) (dist * Math.sin(rad)), pr + 1.1f, p);
            }
        }

        p.setStyle(Paint.Style.FILL);
        p.setColor(petalColor);
        for (int a = 0; a < 5; a++) {
            double rad = a * 1.2566370614359172 - Math.PI * 0.5;
            c.drawCircle(cx + (float) (dist * Math.cos(rad)), cx + (float) (dist * Math.sin(rad)), pr, p);
        }

        p.setColor(centerColor);
        c.drawCircle(cx, cx, baseR * 0.42f, p);
        return bmp;
    }

    private Bitmap makeRadialGlowSprite(int size, int color) {
        Bitmap bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(bmp);
        float cx = size * 0.5f;
        float r = size * 0.48f;
        int rgb = color & 0x00FFFFFF;
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setShader(new RadialGradient(cx, cx, r,
                new int[]{0xFF000000 | rgb, 0x99000000 | rgb, 0x26000000 | rgb, rgb},
                new float[]{0f, 0.35f, 0.72f, 1f}, Shader.TileMode.CLAMP));
        c.drawCircle(cx, cx, r, p);
        return bmp;
    }

    /** Đèn hoa đăng / đèn trời Trung thu phát sáng ấm áp. */
    private Bitmap makeLanternSprite(int w, int h, boolean isDay) {
        Bitmap bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(bmp);
        float cx = w * 0.5f;
        float cy = h * 0.48f;
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);

        // Quầng sáng ấm bao quanh
        int auraCol = isDay ? 0xFFD47210 : 0xFFFFA93A;
        p.setShader(new RadialGradient(cx, cy, w * 0.48f,
                new int[]{withAlpha(auraCol, isDay ? 90 : 140), withAlpha(auraCol, 0)},
                new float[]{0.2f, 1f}, Shader.TileMode.CLAMP));
        c.drawCircle(cx, cy, w * 0.48f, p);
        p.setShader(null);

        // Thân đèn hình thang bo tròn nhẹ
        tmpPath.reset();
        float topY = h * 0.16f;
        float botY = h * 0.78f;
        float topHalf = w * 0.28f;
        float midHalf = w * 0.34f;
        float botHalf = w * 0.18f;
        tmpPath.moveTo(cx - topHalf, topY);
        tmpPath.quadTo(cx, topY - h * 0.08f, cx + topHalf, topY);
        tmpPath.quadTo(cx + midHalf, (topY + botY) * 0.46f, cx + botHalf, botY);
        tmpPath.lineTo(cx - botHalf, botY);
        tmpPath.quadTo(cx - midHalf, (topY + botY) * 0.46f, cx - topHalf, topY);
        tmpPath.close();

        p.setStyle(Paint.Style.FILL);
        p.setShader(new RadialGradient(cx, botY - h * 0.14f, h * 0.52f,
                isDay ? new int[]{0xFFFFE599, 0xFFE3831E, 0xFFB84514}
                      : new int[]{0xFFFFF8D6, 0xFFFFB238, 0xFFE05A1E},
                new float[]{0f, 0.52f, 1f}, Shader.TileMode.CLAMP));
        c.drawPath(tmpPath, p);
        p.setShader(null);

        if (isDay) {
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(1.3f);
            p.setColor(0xAA8F350C);
            c.drawPath(tmpPath, p);
        }

        // Lõi nến sáng ở đáy đèn
        p.setStyle(Paint.Style.FILL);
        p.setColor(0xFFFFFCE0);
        c.drawCircle(cx, botY - h * 0.11f, w * 0.09f, p);

        // Vành đáy nhỏ
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(1.5f);
        p.setColor(isDay ? 0xFF7D340E : 0xFFFFD885);
        c.drawLine(cx - botHalf * 0.9f, botY, cx + botHalf * 0.9f, botY, p);
        return bmp;
    }

    private Bitmap makeStar4Sprite(int size, boolean isDay) {
        Bitmap bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(bmp);
        float cx = size * 0.5f;
        float rOuter = size * 0.44f;
        float rInner = size * 0.11f;
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);

        int glowCol = isDay ? 0xFFC98A00 : 0xFFFFF2B8;
        p.setShader(new RadialGradient(cx, cx, rOuter,
                new int[]{withAlpha(glowCol, 150), withAlpha(glowCol, 0)},
                new float[]{0f, 1f}, Shader.TileMode.CLAMP));
        c.drawCircle(cx, cx, rOuter, p);
        p.setShader(null);

        tmpPath.reset();
        for (int k = 0; k < 8; k++) {
            float r = (k % 2 == 0) ? rOuter : rInner;
            double a = k * Math.PI * 0.25;
            float px = cx + (float) (Math.cos(a) * r);
            float py = cx + (float) (Math.sin(a) * r);
            if (k == 0) tmpPath.moveTo(px, py);
            else tmpPath.lineTo(px, py);
        }
        tmpPath.close();
        p.setStyle(Paint.Style.FILL);
        p.setColor(isDay ? 0xFFD99500 : 0xFFFFFAEB);
        c.drawPath(tmpPath, p);
        return bmp;
    }

    private Bitmap makeGoldStar5Sprite(int size, boolean isDay) {
        Bitmap bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(bmp);
        float cx = size * 0.5f;
        float rOuter = size * 0.44f;
        float rInner = rOuter * 0.42f;

        tmpPath.reset();
        for (int k = 0; k < 10; k++) {
            float r = (k % 2 == 0) ? rOuter : rInner;
            double a = k * Math.PI / 5.0;
            float px = cx + (float) (Math.sin(a) * r);
            float py = cx - (float) (Math.cos(a) * r);
            if (k == 0) tmpPath.moveTo(px, py);
            else tmpPath.lineTo(px, py);
        }
        tmpPath.close();

        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setStyle(Paint.Style.FILL);
        p.setColor(isDay ? 0xFFD89800 : 0xFFFFDF3B);
        c.drawPath(tmpPath, p);

        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(1.4f);
        p.setColor(isDay ? 0xFF8C5A00 : 0xFFFFF5B0);
        c.drawPath(tmpPath, p);
        return bmp;
    }

    private Bitmap makeConfettiSprite(int w, int h, int color) {
        Bitmap bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(bmp);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setStyle(Paint.Style.FILL);
        p.setColor(color);
        RectF r = new RectF(1.5f, 1.5f, w - 1.5f, h - 1.5f);
        c.drawRoundRect(r, 2.2f, 2.2f, p);
        p.setColor(0x55FFFFFF);
        c.drawRect(3f, 2.5f, w - 3f, h * 0.48f, p);
        return bmp;
    }

    private Bitmap makeRosePetalSprite(int w, int h, int mainCol, int edgeCol) {
        Bitmap bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(bmp);
        float cx = w * 0.5f;
        float cy = h * 0.5f;
        tmpPath.reset();
        tmpPath.moveTo(cx, h * 0.14f);
        tmpPath.cubicTo(w * 0.88f, h * 0.04f, w * 0.94f, h * 0.72f, cx, h * 0.90f);
        tmpPath.cubicTo(w * 0.06f, h * 0.72f, w * 0.12f, h * 0.04f, cx, h * 0.14f);
        tmpPath.close();

        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setStyle(Paint.Style.FILL);
        p.setColor(mainCol);
        c.drawPath(tmpPath, p);

        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(1.2f);
        p.setColor(edgeCol);
        c.drawPath(tmpPath, p);
        return bmp;
    }

    private Bitmap makeLacBirdSprite(int w, int h, boolean isDay) {
        Bitmap bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(bmp);
        float cx = w * 0.5f;
        float cy = h * 0.52f;
        float sz = w * 0.42f;

        tmpPath.reset();
        tmpPath.moveTo(cx + sz * 1.12f, cy - sz * 0.05f);
        tmpPath.lineTo(cx + sz * 0.34f, cy - sz * 0.14f);
        tmpPath.quadTo(cx + sz * 0.04f, cy - sz * 0.62f, cx - sz * 0.36f, cy - sz * 0.50f);
        tmpPath.quadTo(cx - sz * 0.10f, cy - sz * 0.18f, cx - sz * 0.34f, cy - sz * 0.03f);
        tmpPath.lineTo(cx - sz * 1.02f, cy - sz * 0.18f);
        tmpPath.lineTo(cx - sz * 0.82f, cy + sz * 0.04f);
        tmpPath.lineTo(cx - sz * 1.02f, cy + sz * 0.22f);
        tmpPath.lineTo(cx - sz * 0.30f, cy + sz * 0.10f);
        tmpPath.quadTo(cx - sz * 0.06f, cy + sz * 0.32f, cx - sz * 0.28f, cy + sz * 0.52f);
        tmpPath.quadTo(cx + sz * 0.08f, cy + sz * 0.36f, cx + sz * 0.35f, cy + sz * 0.06f);
        tmpPath.close();

        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setStyle(Paint.Style.FILL);
        p.setColor(isDay ? 0xFF8A5A10 : 0xFFEEC56B);
        c.drawPath(tmpPath, p);

        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(1.1f);
        p.setColor(isDay ? 0xFF5C3908 : 0xFFFFE5A6);
        c.drawPath(tmpPath, p);
        return bmp;
    }

    private Bitmap makeBalloonSprite(int w, int h, int color, boolean isDay) {
        Bitmap bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(bmp);
        float cx = w * 0.5f;
        float cy = h * 0.36f;
        float rx = w * 0.38f;
        float ry = h * 0.32f;

        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        // Dây bóng bay
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(1.4f);
        p.setColor(isDay ? 0x90506070 : 0xAAFFFFFF);
        tmpPath.reset();
        tmpPath.moveTo(cx, cy + ry + 2f);
        tmpPath.quadTo(cx - 4f, h * 0.82f, cx + 3f, h - 2f);
        c.drawPath(tmpPath, p);

        // Thân bóng
        p.setStyle(Paint.Style.FILL);
        p.setColor(color);
        RectF oval = new RectF(cx - rx, cy - ry, cx + rx, cy + ry);
        c.drawOval(oval, p);

        // Nút buộc
        tmpPath.reset();
        tmpPath.moveTo(cx - 3f, cy + ry + 3f);
        tmpPath.lineTo(cx + 3f, cy + ry + 3f);
        tmpPath.lineTo(cx, cy + ry - 1f);
        tmpPath.close();
        c.drawPath(tmpPath, p);

        // Phản chiếu sáng
        p.setColor(0x66FFFFFF);
        c.drawCircle(cx - rx * 0.36f, cy - ry * 0.34f, rx * 0.24f, p);
        return bmp;
    }

    private Bitmap makeBubbleSprite(int size, boolean isDay) {
        Bitmap bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(bmp);
        float cx = size * 0.5f;
        float r = size * 0.44f;
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);

        p.setStyle(Paint.Style.FILL);
        p.setShader(new RadialGradient(cx, cx, r,
                isDay ? new int[]{0x10FFFFFF, 0x3058C4E8, 0x60A878E8}
                      : new int[]{0x14FFFFFF, 0x3888E8FF, 0x70E8B8FF},
                new float[]{0f, 0.72f, 1f}, Shader.TileMode.CLAMP));
        c.drawCircle(cx, cx, r, p);
        p.setShader(null);

        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(1.4f);
        p.setColor(isDay ? 0xAA3592C4 : 0xCCD8F6FF);
        c.drawCircle(cx, cx, r, p);

        p.setStyle(Paint.Style.FILL);
        p.setColor(0xDDFFFFFF);
        c.drawCircle(cx - r * 0.34f, cx - r * 0.34f, r * 0.22f, p);
        return bmp;
    }

    private Bitmap makeLotusLanternSprite(int w, int h, boolean isDay) {
        Bitmap bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(bmp);
        float cx = w * 0.5f;
        float cy = h * 0.60f;
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);

        // Quầng nến ấm
        int glowCol = isDay ? 0xFFD48900 : 0xFFFFD866;
        p.setShader(new RadialGradient(cx, cy - h * 0.16f, w * 0.46f,
                new int[]{withAlpha(glowCol, isDay ? 90 : 150), withAlpha(glowCol, 0)},
                new float[]{0.15f, 1f}, Shader.TileMode.CLAMP));
        c.drawCircle(cx, cy - h * 0.16f, w * 0.46f, p);
        p.setShader(null);

        // Cánh hoa sen tỏa ngang
        int darkCol = isDay ? 0xFF7D2E7D : 0xFFC778C7;
        int mainCol = isDay ? 0xFFA84DA8 : 0xFFEBA8EB;
        p.setStyle(Paint.Style.FILL);
        float[] degs = {-62f, -32f, 32f, 62f};
        for (int i = 0; i < degs.length; i++) {
            c.save();
            c.translate(cx, cy + 2f);
            c.rotate(degs[i]);
            tmpPath.reset();
            tmpPath.moveTo(0f, -h * 0.42f);
            tmpPath.quadTo(w * 0.16f, -h * 0.14f, 0f, h * 0.10f);
            tmpPath.quadTo(-w * 0.16f, -h * 0.14f, 0f, -h * 0.42f);
            tmpPath.close();
            p.setColor(darkCol);
            c.drawPath(tmpPath, p);
            c.restore();
        }
        // Cánh chính giữa
        tmpPath.reset();
        tmpPath.moveTo(cx, cy - h * 0.44f);
        tmpPath.quadTo(cx + w * 0.22f, cy - h * 0.12f, cx, cy + h * 0.12f);
        tmpPath.quadTo(cx - w * 0.22f, cy - h * 0.12f, cx, cy - h * 0.44f);
        tmpPath.close();
        p.setColor(mainCol);
        c.drawPath(tmpPath, p);

        // Ngọn nến sáng ở giữa
        p.setColor(0xFFFFFCE0);
        c.drawCircle(cx, cy - h * 0.14f, w * 0.08f, p);
        return bmp;
    }

    private Bitmap makeLotusPetalSprite(int w, int h, boolean isDay) {
        Bitmap bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(bmp);
        float cx = w * 0.5f;
        tmpPath.reset();
        tmpPath.moveTo(cx, h * 0.08f);
        tmpPath.quadTo(w * 0.90f, h * 0.45f, cx, h * 0.92f);
        tmpPath.quadTo(w * 0.10f, h * 0.45f, cx, h * 0.08f);
        tmpPath.close();
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setStyle(Paint.Style.FILL);
        p.setColor(isDay ? 0xFFA84DA8 : 0xFFEBA8EB);
        c.drawPath(tmpPath, p);
        return bmp;
    }

    private Bitmap makePaperPlaneSprite(int w, int h, boolean isDay) {
        Bitmap bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(bmp);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setStyle(Paint.Style.FILL);

        // Cánh trên
        tmpPath.reset();
        tmpPath.moveTo(w * 0.94f, h * 0.48f);
        tmpPath.lineTo(w * 0.08f, h * 0.10f);
        tmpPath.lineTo(w * 0.28f, h * 0.54f);
        tmpPath.close();
        p.setColor(isDay ? 0xFF1765A3 : 0xFFEAF6FF);
        c.drawPath(tmpPath, p);

        // Nếp gấp bóng dưới
        tmpPath.reset();
        tmpPath.moveTo(w * 0.94f, h * 0.48f);
        tmpPath.lineTo(w * 0.28f, h * 0.54f);
        tmpPath.lineTo(w * 0.18f, h * 0.88f);
        tmpPath.close();
        p.setColor(isDay ? 0xFF0E4573 : 0xFF9ACCF2);
        c.drawPath(tmpPath, p);
        return bmp;
    }

    private Bitmap makeHeartSprite(int w, int h, boolean isDay) {
        Bitmap bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(bmp);
        float cx = w * 0.5f;
        float cy = h * 0.50f;
        float sz = Math.min(w, h) * 0.42f;
        tmpPath.reset();
        tmpPath.moveTo(cx, cy + sz * 0.82f);
        tmpPath.cubicTo(cx - sz * 1.24f, cy + sz * 0.08f,
                cx - sz * 1.00f, cy - sz * 0.94f, cx, cy - sz * 0.26f);
        tmpPath.cubicTo(cx + sz * 1.00f, cy - sz * 0.94f,
                cx + sz * 1.24f, cy + sz * 0.08f, cx, cy + sz * 0.82f);
        tmpPath.close();

        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setStyle(Paint.Style.FILL);
        p.setColor(isDay ? 0xFFC9245B : 0xFFFF78A8);
        c.drawPath(tmpPath, p);

        p.setColor(0x55FFFFFF);
        c.drawCircle(cx - sz * 0.36f, cy - sz * 0.28f, sz * 0.18f, p);
        return bmp;
    }
}

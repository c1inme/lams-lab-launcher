package com.lamslab.launcher;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.util.AttributeSet;
import android.view.MotionEvent;
import android.view.View;

import java.util.Random;

/**
 * Lớp trang trí ngày lễ trong suốt phủ toàn stage (1920×720), không nhận chạm.
 * TĨNH: vẽ 1 lần ra Bitmap đệm mỗi khi dịp lễ, chế độ ngày/đêm, neo hoặc kích thước đổi.
 * Vẽ theo các khung neo thật (hero, avatar, rightCard), chừa góc phải trên 80×80 của rightCard
 * cho nút phóng to và giữ trang trí rightCard trong dải 0–92 px phía trên.
 */
public class HolidayDecorView extends View {
    private static final float RIGHT_BAND_HEIGHT = 92f;
    private static final float RIGHT_BUTTON_GUARD = 80f;

    private int holiday = HolidayTheme.NONE;
    private boolean day = false;
    private boolean rightDecor = true;

    private final RectF hero = new RectF();
    private final RectF avatar = new RectF();
    private final RectF rightCard = new RectF();

    private Bitmap cache;
    private boolean dirty = true;

    private final Paint fillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint strokePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path tmpPath = new Path();
    private final RectF tmpRect = new RectF();

    public HolidayDecorView(Context context) {
        super(context);
        init();
    }

    public HolidayDecorView(Context context, AttributeSet attrs) {
        super(context, attrs);
        init();
    }

    private void init() {
        setClickable(false);
        setFocusable(false);
        setWillNotDraw(false);
        fillPaint.setStyle(Paint.Style.FILL);
        strokePaint.setStyle(Paint.Style.STROKE);
        strokePaint.setStrokeCap(Paint.Cap.ROUND);
        strokePaint.setStrokeJoin(Paint.Join.ROUND);
    }

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        return false;
    }

    public void setHoliday(int id, boolean day) {
        int next = HolidayTheme.isHoliday(id) ? id : HolidayTheme.NONE;
        if (this.holiday == next && this.day == day) return;
        this.holiday = next;
        this.day = day;
        if (this.holiday == HolidayTheme.NONE) {
            releaseCache();
        }
        markDirty();
    }

    public int getHoliday() {
        return holiday;
    }

    /** Đặt khung neo thật (toạ độ trong HolidayDecorView) cho thẻ hero, vòng avatar và thẻ bên phải. */
    public void setAnchors(RectF heroRect, RectF avatarRect, RectF rightCardRect) {
        boolean changed = copyRect(this.hero, heroRect);
        changed |= copyRect(this.avatar, avatarRect);
        changed |= copyRect(this.rightCard, rightCardRect);
        if (changed) markDirty();
    }

    /** Bật/tắt phần trang trí trên rightCard (tắt khi ô phải không phải mặt Lịch). */
    public void setRightDecor(boolean enabled) {
        if (this.rightDecor == enabled) return;
        this.rightDecor = enabled;
        markDirty();
    }

    public boolean isRightDecorEnabled() {
        return rightDecor;
    }

    private static boolean copyRect(RectF dst, RectF src) {
        float l = src == null ? 0f : src.left;
        float t = src == null ? 0f : src.top;
        float r = src == null ? 0f : src.right;
        float b = src == null ? 0f : src.bottom;
        if (dst.left == l && dst.top == t && dst.right == r && dst.bottom == b) {
            return false;
        }
        dst.set(l, t, r, b);
        return true;
    }

    private void markDirty() {
        dirty = true;
        invalidate();
    }

    private void releaseCache() {
        if (cache != null) {
            cache.recycle();
            cache = null;
        }
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        if (w != oldw || h != oldh) {
            releaseCache();
            dirty = true;
        }
    }

    @Override
    protected void onDetachedFromWindow() {
        super.onDetachedFromWindow();
        releaseCache();
        dirty = true;
    }

    @Override
    protected void onDraw(Canvas canvas) {
        if (holiday == HolidayTheme.NONE) return;
        int w = getWidth();
        int h = getHeight();
        if (w <= 0 || h <= 0) return;

        if (dirty || cache == null || cache.getWidth() != w || cache.getHeight() != h) {
            rebuildCache(w, h);
            dirty = false;
        }
        if (cache != null) {
            canvas.drawBitmap(cache, 0f, 0f, null);
        }
    }

    private void rebuildCache(int w, int h) {
        if (cache == null || cache.getWidth() != w || cache.getHeight() != h) {
            releaseCache();
            cache = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        } else {
            cache.eraseColor(0);
        }
        Canvas c = new Canvas(cache);
        switch (holiday) {
            case HolidayTheme.NOEL:
                drawNoel(c);
                break;
            case HolidayTheme.TET:
                drawTet(c);
                break;
            case HolidayTheme.TRUNGTHU:
                drawTrungThu(c);
                break;
            case HolidayTheme.QUOCKHANH:
                drawQuocKhanh(c);
                break;
            case HolidayTheme.TET_DUONG:
                drawTetDuong(c);
                break;
            case HolidayTheme.PHU_NU_83:
                drawPhuNu(c, false);
                break;
            case HolidayTheme.GIO_TO:
                drawGioTo(c);
                break;
            case HolidayTheme.LE_30_4:
                drawLe304(c);
                break;
            case HolidayTheme.THIEU_NHI:
                drawThieuNhi(c);
                break;
            case HolidayTheme.VU_LAN:
                drawVuLan(c);
                break;
            case HolidayTheme.PHU_NU_20_10:
                drawPhuNu(c, true);
                break;
            case HolidayTheme.NHA_GIAO:
                drawNhaGiao(c);
                break;
            case HolidayTheme.BIRTHDAY:
                drawBirthday(c);
                break;
            case HolidayTheme.WEDDING:
                drawWedding(c);
                break;
            default:
                break;
        }
    }

    // ==================== NOEL ====================

    private void drawNoel(Canvas c) {
        // 1. Dây đèn dọc mép trên thẻ hero
        if (!hero.isEmpty()) {
            float y0 = Math.max(4f, hero.top - 6f);
            float span = hero.width();
            int segs = Math.max(4, Math.round(span / 130f));
            float segW = span / segs;

            tmpPath.reset();
            tmpPath.moveTo(hero.left, y0);
            for (int i = 0; i < segs; i++) {
                float x1 = hero.left + i * segW;
                tmpPath.quadTo(x1 + segW * 0.5f, y0 + 26f, x1 + segW, y0);
            }
            strokePaint.setColor(day ? 0xFF20633C : 0xFF2F7D4F);
            strokePaint.setStrokeWidth(4f);
            c.drawPath(tmpPath, strokePaint);

            int[] bulbs = {0xFFFF6B6B, 0xFFFFD23F, 0xFF5AD17F, 0xFF6CC3FF};
            int count = Math.max(8, Math.round((span - 32f) / 33f));
            float step = count > 1 ? (span - 32f) / (count - 1) : 0f;
            for (int i = 0; i < count; i++) {
                float bx = hero.left + 16f + i * step;
                float phase = ((bx - hero.left) % segW) / segW;
                float by = y0 + 6f + 8f * (float) Math.sin(phase * Math.PI);
                fillPaint.setColor(bulbs[i % bulbs.length]);
                c.drawCircle(bx, by, 7f, fillPaint);
            }
        }

        // 2. Mũ Noel đậu ở mép trên-phải vòng avatar (không che mặt, không đè lời chào/giờ)
        if (!avatar.isEmpty()) {
            float r = Math.min(avatar.width(), avatar.height()) * 0.5f;
            float sc = r / 104f;
            float hx = avatar.centerX() + r * 0.36f;
            float hy = avatar.centerY() - r * 1.12f;

            c.save();
            c.translate(hx, hy);
            c.rotate(28f);
            c.scale(sc, sc);

            // Thân mũ đỏ
            tmpPath.reset();
            tmpPath.moveTo(-62f, 26f);
            tmpPath.quadTo(-30f, -62f, 58f, -34f);
            tmpPath.lineTo(34f, -16f);
            tmpPath.quadTo(44f, 6f, 56f, 26f);
            tmpPath.close();
            fillPaint.setColor(0xFFE0343F);
            c.drawPath(tmpPath, fillPaint);

            // Viền bông trắng
            tmpRect.set(-70f, 18f, 68f, 42f);
            fillPaint.setColor(0xFFFFFFFF);
            c.drawRoundRect(tmpRect, 12f, 12f, fillPaint);
            if (day) {
                strokePaint.setColor(0x280F1722);
                strokePaint.setStrokeWidth(1.5f);
                c.drawRoundRect(tmpRect, 12f, 12f, strokePaint);
            }

            // Quả bông đỉnh mũ
            fillPaint.setColor(0xFFFFFFFF);
            c.drawCircle(60f, -34f, 14f, fillPaint);
            if (day) {
                strokePaint.setColor(0x280F1722);
                strokePaint.setStrokeWidth(1.5f);
                c.drawCircle(60f, -34f, 14f, strokePaint);
            }
            c.restore();
        }

        // 3. Tuyết rơi tĩnh trong dải 0–92 px đầu rightCard, chừa góc phải trên 80×80
        if (rightDecor && !rightCard.isEmpty()) {
            RectF band = rightSafeBand();
            if (band != null) {
                c.save();
                c.clipRect(band);
                Random rnd = new Random(4L);
                int snowColor = day ? 0x806BA3C8 : 0x73FFFFFF;
                fillPaint.setColor(snowColor);
                float minX = band.left + 6f;
                float spanX = Math.max(1f, band.width() - 12f);
                float minY = band.top + 6f;
                float spanY = Math.max(1f, band.height() - 12f);
                float[] radii = {2f, 3f, 4f};
                for (int i = 0; i < 65; i++) {
                    float sx = minX + rnd.nextFloat() * spanX;
                    float sy = minY + rnd.nextFloat() * spanY;
                    float sr = radii[rnd.nextInt(radii.length)];
                    c.drawCircle(sx, sy, sr, fillPaint);
                }
                c.restore();
            }
        }
    }

    // ==================== TẾT NGUYÊN ĐÁN ====================

    private void drawTet(Canvas c) {
        int petalColor = day ? 0xFFF2B705 : 0xFFFFD23F;
        int stamenColor = day ? 0xFF9E3B08 : 0xFFB4460F;

        // 1. Cành mai uốn quanh mép trên vòng avatar (giữ ngoài vòng mặt & tránh lời chào)
        if (!avatar.isEmpty()) {
            float r = Math.min(avatar.width(), avatar.height()) * 0.5f;
            float sc = r / 104f;
            float cx = avatar.centerX();
            float cy = avatar.centerY();
            float topY = !hero.isEmpty() ? hero.top : (cy - r * 1.65f);

            float rootX = cx + r * 1.32f;
            float rootY = topY;
            float midX = cx + r * 1.04f;
            float midY = topY + 36f * sc;
            float tipRightX = cx + r * 0.77f;
            float tipRightY = topY + 58f * sc;
            float tipLeftX = cx - r * 0.40f;
            float tipLeftY = topY + 38f * sc;
            float twigX = cx + r * 0.90f;
            float twigY = topY + 70f * sc;

            strokePaint.setColor(0xFF7A4A22);
            strokePaint.setStrokeWidth(7f * sc);

            tmpPath.reset();
            tmpPath.moveTo(rootX, rootY);
            tmpPath.quadTo(midX, topY + 40f * sc, tipRightX, tipRightY);
            c.drawPath(tmpPath, strokePaint);

            tmpPath.reset();
            tmpPath.moveTo(rootX, rootY);
            tmpPath.quadTo(cx + r * 0.36f, topY + 20f * sc, tipLeftX, tipLeftY);
            c.drawPath(tmpPath, strokePaint);

            strokePaint.setStrokeWidth(5.5f * sc);
            c.drawLine(midX, midY, twigX, twigY, strokePaint);

            drawFlower(c, tipRightX, tipRightY + 2f * sc, 18f * sc, petalColor, stamenColor);
            drawFlower(c, cx + r * 0.36f, topY + 22f * sc, 15f * sc, petalColor, stamenColor);
            drawFlower(c, cx - r * 0.06f, topY + 32f * sc, 19f * sc, petalColor, stamenColor);
            drawFlower(c, tipLeftX, tipLeftY + 2f * sc, 13f * sc, petalColor, stamenColor);
            drawFlower(c, midX, topY + 28f * sc, 16f * sc, petalColor, stamenColor);
            drawFlower(c, twigX, twigY + 6f * sc, 12f * sc, petalColor, stamenColor);
        }

        // 2. Lồng đèn đỏ + hoa mai nhỏ trong dải 0–92 px đầu rightCard, chừa góc phải trên 80×80
        if (rightDecor && !rightCard.isEmpty()) {
            RectF band = rightSafeBand();
            if (band != null) {
                c.save();
                c.clipRect(band);
                int gold = day ? 0xFFC88A16 : 0xFFFFD98A;
                // Hai lồng đèn đỏ treo phía phải dải an toàn (cách nút ⤢ >= 80 px)
                float lx1 = band.right - 102f;
                float lx2 = band.right - 40f;
                if (lx1 > band.left + 24f) {
                    drawLantern(c, lx1, band.top, 6f, 18f, 0xFFE0343F, gold);
                }
                if (lx2 > band.left + 24f) {
                    drawLantern(c, lx2, band.top, 14f, 22f, 0xFFE0343F, gold);
                }

                // Hoa mai rơi nhỏ ở phần trái/giữa dải an toàn
                float flowerMaxX = Math.max(band.left + 20f, lx1 - 36f);
                Random rnd = new Random(4L);
                for (int i = 0; i < 12; i++) {
                    float fx = band.left + 12f + rnd.nextFloat() * Math.max(1f, flowerMaxX - band.left - 12f);
                    float fy = band.top + 14f + rnd.nextFloat() * Math.max(1f, band.height() - 28f);
                    drawFlower(c, fx, fy, 6f, petalColor, stamenColor);
                }
                c.restore();
            }
        }
    }

    // ==================== TRUNG THU ====================

    private void drawTrungThu(Canvas c) {
        int gold = day ? 0xFFC88A16 : 0xFFFFD98A;

        // 1. Đèn ông sao ở mép 1h30 của vòng avatar (không che khuôn mặt)
        if (!avatar.isEmpty()) {
            float r = Math.min(avatar.width(), avatar.height()) * 0.5f;
            float sc = r / 104f;
            float sx = avatar.centerX() + r * 0.81f;
            float sy = avatar.centerY() - r * 0.89f;
            drawStar(c, sx, sy, 34f * sc, 0xFFFF5A3C);
            strokePaint.setColor(gold);
            strokePaint.setStrokeWidth(4f * sc);
            c.drawCircle(sx, sy, 38f * sc, strokePaint);
        }

        // 2. Trăng rằm + 3 lồng đèn trong dải 0–92 px đầu rightCard, chừa góc phải trên 80×80
        if (rightDecor && !rightCard.isEmpty()) {
            RectF band = rightSafeBand();
            if (band != null) {
                c.save();
                c.clipRect(band);
                float moonX = band.left + band.width() * 0.44f;
                float moonY = band.top + Math.min(46f, band.height() * 0.5f);
                float moonR = Math.min(30f, band.height() * 0.34f);

                fillPaint.setColor(day ? 0xFFF5C85B : 0xFFFFE7A3);
                c.drawCircle(moonX, moonY, moonR, fillPaint);
                fillPaint.setColor(day ? 0xFFE2AE3A : 0xFFF3CF77);
                c.drawCircle(moonX - moonR * 0.28f, moonY - moonR * 0.22f, moonR * 0.18f, fillPaint);
                c.drawCircle(moonX + moonR * 0.32f, moonY + moonR * 0.22f, moonR * 0.23f, fillPaint);

                float l3 = band.right - 34f;
                float l2 = band.right - 102f;
                float l1 = band.right - 170f;
                if (l1 > moonX + moonR + 24f) {
                    drawLantern(c, l1, band.top, 8f, 18f, 0xFFFF7043, gold);
                }
                if (l2 > moonX + moonR + 24f) {
                    drawLantern(c, l2, band.top, 16f, 21f, 0xFFFFB300, gold);
                }
                if (l3 > moonX + moonR + 24f) {
                    drawLantern(c, l3, band.top, 6f, 18f, 0xFFE0343F, gold);
                }
                c.restore();
            }
        }
    }

    // ==================== QUỐC KHÁNH ====================

    private void drawQuocKhanh(Canvas c) {
        // 1. Huy hiệu sao vàng nền đỏ ở mép 1h30 của vòng avatar
        if (!avatar.isEmpty()) {
            float r = Math.min(avatar.width(), avatar.height()) * 0.5f;
            float sc = r / 104f;
            float bx = avatar.centerX() + r * 0.81f;
            float by = avatar.centerY() - r * 0.89f;
            fillPaint.setColor(0xFFDA251D);
            c.drawCircle(bx, by, 32f * sc, fillPaint);
            drawStar(c, bx, by, 22f * sc, 0xFFFFDD00);
        }

        // 2. Dây cờ Tổ quốc trong dải 0–92 px đầu rightCard, chừa góc phải trên 80×80
        if (rightDecor && !rightCard.isEmpty()) {
            RectF band = rightSafeBand();
            if (band != null) {
                c.save();
                c.clipRect(band);
                float left = band.left + 12f;
                float right = band.right - 10f;
                float span = right - left;
                if (span > 48f) {
                    float cordY = band.top + 14f;
                    int segs = Math.max(3, Math.round(span / 100f));
                    float segW = span / segs;

                    tmpPath.reset();
                    tmpPath.moveTo(left, cordY);
                    for (int i = 0; i < segs; i++) {
                        float x1 = left + i * segW;
                        tmpPath.quadTo(x1 + segW * 0.5f, cordY + 14f, x1 + segW, cordY);
                    }
                    strokePaint.setColor(day ? 0xFFB8860B : 0xFFFFD98A);
                    strokePaint.setStrokeWidth(2f);
                    c.drawPath(tmpPath, strokePaint);

                    float flagW = 36f;
                    float flagH = 24f;
                    float pitch = 48f;
                    int count = Math.max(1, (int) ((span - 8f) / pitch));
                    float totalW = (count - 1) * pitch + flagW;
                    float startX = left + (span - totalW) * 0.5f;
                    float flagY = cordY + 6f;

                    for (int i = 0; i < count; i++) {
                        float fx = startX + i * pitch;
                        tmpRect.set(fx, flagY, fx + flagW, flagY + flagH);
                        fillPaint.setColor(0xFFDA251D);
                        c.drawRoundRect(tmpRect, 3f, 3f, fillPaint);
                        drawStar(c, fx + flagW * 0.5f, flagY + flagH * 0.5f, 8.5f, 0xFFFFDD00);
                    }
                }
                c.restore();
            }
        }
    }

    // ==================== TẾT DƯƠNG LỊCH (31/12 – 1/1) ====================

    private void drawTetDuong(Canvas c) {
        int[] cols = day
                ? new int[]{0xFF0B6E99, 0xFFD48900, 0xFFC72B6E, 0xFF157A46, 0xFF6B3FA0}
                : new int[]{0xFF5CD6FF, 0xFFFFDF5C, 0xFFFF85C8, 0xFF5CE6B0, 0xFFC49BFF};

        // 1. Dây kim tuyến mảnh dọc mép trên thẻ hero
        if (!hero.isEmpty()) {
            float y0 = Math.max(6f, hero.top - 4f);
            float span = hero.width();
            int count = Math.max(10, Math.round((span - 24f) / 48f));
            float step = count > 1 ? (span - 24f) / (count - 1) : 0f;
            for (int i = 0; i < count; i++) {
                float px = hero.left + 12f + i * step;
                float py = y0 + (i % 2 == 0 ? 4f : 11f);
                if (i % 3 == 0) {
                    drawStar4(c, px, py, 9f, cols[i % cols.length]);
                } else {
                    fillPaint.setColor(cols[i % cols.length]);
                    c.drawCircle(px, py, 4.5f, fillPaint);
                }
            }
        }

        // 2. Chùm sao 4 cánh ở góc 1h30 vòng avatar
        if (!avatar.isEmpty()) {
            float r = Math.min(avatar.width(), avatar.height()) * 0.5f;
            float sc = r / 104f;
            float sx = avatar.centerX() + r * 0.80f;
            float sy = avatar.centerY() - r * 0.88f;
            drawStar4(c, sx, sy, 28f * sc, cols[1]);
            drawStar4(c, sx - 26f * sc, sy - 16f * sc, 15f * sc, cols[0]);
            drawStar4(c, sx + 22f * sc, sy + 16f * sc, 13f * sc, cols[2]);
        }

        // 3. Dải kim tuyến & sao lấp lánh trên rightCard
        if (rightDecor && !rightCard.isEmpty()) {
            RectF band = rightSafeBand();
            if (band != null) {
                c.save();
                c.clipRect(band);
                Random rnd = new Random(2027L);
                for (int i = 0; i < 28; i++) {
                    float px = band.left + 12f + rnd.nextFloat() * Math.max(1f, band.width() - 24f);
                    float py = band.top + 10f + rnd.nextFloat() * Math.max(1f, band.height() - 20f);
                    int col = cols[i % cols.length];
                    if (i % 4 == 0) {
                        drawStar4(c, px, py, 8f + rnd.nextFloat() * 5f, col);
                    } else {
                        c.save();
                        c.translate(px, py);
                        c.rotate(rnd.nextFloat() * 180f);
                        fillPaint.setColor(col);
                        tmpRect.set(-6f, -3f, 6f, 3f);
                        c.drawRoundRect(tmpRect, 1.5f, 1.5f, fillPaint);
                        c.restore();
                    }
                }
                c.restore();
            }
        }
    }

    // ==================== QUỐC TẾ PHỤ NỮ 8/3 & PHỤ NỮ VIỆT NAM 20/10 ====================

    private void drawPhuNu(Canvas c, boolean isOct20) {
        // 8/3 dùng tông hồng cánh sen/hồng tươi; 20/10 dùng tông tím oải hương/tím hoa lan (khác hẳn màu)
        int outerCol = isOct20
                ? (day ? 0xFF6B3FA0 : 0xFFA46EE8)
                : (day ? 0xFFB8246E : 0xFFE84A94);
        int innerCol = isOct20
                ? (day ? 0xFF9C6FD1 : 0xFFD9B8FF)
                : (day ? 0xFFE65C9C : 0xFFFF9ECE);
        int coreCol = isOct20
                ? (day ? 0xFF472078 : 0xFF7B43BD)
                : (day ? 0xFF821249 : 0xFFC72B6E);
        int leafCol = day ? 0xFF287A4A : 0xFF45A86E;

        // 1. Hoa hồng ở góc trên-trái thẻ hero
        if (!hero.isEmpty()) {
            float hx = hero.left + 20f;
            float hy = hero.top + 16f;
            drawRoseCluster(c, hx, hy, 18f, outerCol, innerCol, coreCol, leafCol, isOct20);
        }

        // 2. Hoa hồng ở mép 1h30 vòng avatar
        if (!avatar.isEmpty()) {
            float r = Math.min(avatar.width(), avatar.height()) * 0.5f;
            float sc = r / 104f;
            float rx = avatar.centerX() + r * 0.78f;
            float ry = avatar.centerY() - r * 0.86f;
            drawRoseCluster(c, rx, ry, 24f * sc, outerCol, innerCol, coreCol, leafCol, isOct20);
        }

        // 3. Hoa hồng ở góc trái band + cánh hồng rơi trong dải 0–92 px của rightCard
        if (rightDecor && !rightCard.isEmpty()) {
            RectF band = rightSafeBand();
            if (band != null) {
                c.save();
                c.clipRect(band);
                drawRoseCluster(c, band.left + 32f, band.top + 36f, 18f,
                        outerCol, innerCol, coreCol, leafCol, isOct20);
                Random rnd = new Random(isOct20 ? 2010L : 803L);
                for (int i = 0; i < 16; i++) {
                    float px = band.left + 68f + rnd.nextFloat() * Math.max(1f, band.width() - 80f);
                    float py = band.top + 12f + rnd.nextFloat() * Math.max(1f, band.height() - 24f);
                    float ang = rnd.nextFloat() * 360f;
                    int pCol = (i % 2 == 0) ? innerCol : outerCol;
                    drawPetalShape(c, px, py, 7f + rnd.nextFloat() * 4f, ang, pCol);
                }
                c.restore();
            }
        }
    }

    // ==================== GIỖ TỔ HÙNG VƯƠNG (10/3 ÂL) ====================

    private void drawGioTo(Canvas c) {
        int bronze = day ? 0xFF8A5A10 : 0xFFE8B85C;
        int bronzeLight = day ? 0xFFB87F24 : 0xFFFFD98A;
        int bronzeDark = day ? 0xFF5C3908 : 0xFFB07E28;

        // 1. Vầng mặt trời trống đồng Đông Sơn ở mép 1h30 vòng avatar
        if (!avatar.isEmpty()) {
            float r = Math.min(avatar.width(), avatar.height()) * 0.5f;
            float sc = r / 104f;
            float sx = avatar.centerX() + r * 0.80f;
            float sy = avatar.centerY() - r * 0.88f;
            drawBronzeSun(c, sx, sy, 32f * sc, bronze, bronzeLight, bronzeDark);
        }

        // 2. Mặt trời trống đồng + đàn chim Lạc bay ngang trong dải 0–92 px của rightCard
        if (rightDecor && !rightCard.isEmpty()) {
            RectF band = rightSafeBand();
            if (band != null) {
                c.save();
                c.clipRect(band);
                float sunX = band.left + 44f;
                float sunY = band.top + Math.min(46f, band.height() * 0.5f);
                drawBronzeSun(c, sunX, sunY, 26f, bronze, bronzeLight, bronzeDark);

                // Ba cánh chim Lạc bay ngang về phía phải
                float span = band.right - (sunX + 46f);
                if (span > 60f) {
                    drawLacBird(c, sunX + 52f + span * 0.16f, band.top + 28f, 22f, bronzeLight);
                    drawLacBird(c, sunX + 52f + span * 0.48f, band.top + 54f, 26f, bronze);
                    drawLacBird(c, sunX + 52f + span * 0.78f, band.top + 32f, 20f, bronzeLight);
                }
                c.restore();
            }
        }
    }

    // ==================== 30/4 – 1/5 ====================

    private void drawLe304(Canvas c) {
        int red = 0xFFDA251D;
        int gold = 0xFFFFDD00;
        int cordCol = day ? 0xFFB8860B : 0xFFFFD98A;

        // 1. Dây cờ đỏ sao vàng nhỏ gọn dọc mép trên thẻ hero
        if (!hero.isEmpty()) {
            float y0 = Math.max(4f, hero.top - 4f);
            float left = hero.left + 16f;
            float right = hero.right - 16f;
            float span = right - left;
            if (span > 80f) {
                int segs = Math.max(4, Math.round(span / 150f));
                float segW = span / segs;
                tmpPath.reset();
                tmpPath.moveTo(left, y0);
                for (int i = 0; i < segs; i++) {
                    float x1 = left + i * segW;
                    tmpPath.quadTo(x1 + segW * 0.5f, y0 + 12f, x1 + segW, y0);
                }
                strokePaint.setColor(cordCol);
                strokePaint.setStrokeWidth(2f);
                c.drawPath(tmpPath, strokePaint);

                float fw = 28f;
                float fh = 18f;
                float pitch = 52f;
                int count = Math.max(2, (int) ((span - 12f) / pitch));
                float totalW = (count - 1) * pitch + fw;
                float startX = left + (span - totalW) * 0.5f;
                for (int i = 0; i < count; i++) {
                    float fx = startX + i * pitch;
                    float fy = y0 + 5f;
                    tmpRect.set(fx, fy, fx + fw, fy + fh);
                    fillPaint.setColor(red);
                    c.drawRoundRect(tmpRect, 2.5f, 2.5f, fillPaint);
                    drawStar(c, fx + fw * 0.5f, fy + fh * 0.5f, 6.2f, gold);
                }
            }
        }

        // 2. Lá cờ đỏ sao vàng ở mép 1h30 vòng avatar
        if (!avatar.isEmpty()) {
            float r = Math.min(avatar.width(), avatar.height()) * 0.5f;
            float sc = r / 104f;
            float bx = avatar.centerX() + r * 0.80f;
            float by = avatar.centerY() - r * 0.88f;
            c.save();
            c.translate(bx, by);
            c.rotate(-12f);
            tmpRect.set(-28f * sc, -18f * sc, 28f * sc, 18f * sc);
            fillPaint.setColor(red);
            c.drawRoundRect(tmpRect, 4f * sc, 4f * sc, fillPaint);
            drawStar(c, 0f, 0f, 12f * sc, gold);
            c.restore();
        }

        // 3. Dây cờ đỏ sao vàng + sao vàng rơi trên rightCard
        if (rightDecor && !rightCard.isEmpty()) {
            RectF band = rightSafeBand();
            if (band != null) {
                c.save();
                c.clipRect(band);
                drawFlagGarland(c, band, cordCol, red, gold);
                drawStar(c, band.left + 26f, band.top + 66f, 7f, gold);
                drawStar(c, band.left + band.width() * 0.5f, band.top + 70f, 8f, gold);
                drawStar(c, band.right - 26f, band.top + 64f, 6.5f, gold);
                c.restore();
            }
        }
    }

    // ==================== QUỐC TẾ THIẾU NHI (1/6) ====================

    private void drawThieuNhi(Canvas c) {
        int[] cols = day
                ? new int[]{0xFF0D8A70, 0xFFE07A00, 0xFFD93B78, 0xFF2274C7}
                : new int[]{0xFF4EE3C1, 0xFFFFB84D, 0xFFFF7EB6, 0xFF66C2FF};

        // 1. Hai quả bóng bay nhỏ ở góc trên-trái hero
        if (!hero.isEmpty()) {
            drawBalloon(c, hero.left + 22f, hero.top + 22f, 13f, cols[0]);
            drawBalloon(c, hero.left + 44f, hero.top + 14f, 11f, cols[2]);
        }

        // 2. Chong chóng 4 cánh ở mép 1h30 vòng avatar
        if (!avatar.isEmpty()) {
            float r = Math.min(avatar.width(), avatar.height()) * 0.5f;
            float sc = r / 104f;
            float px = avatar.centerX() + r * 0.80f;
            float py = avatar.centerY() - r * 0.88f;
            drawPinwheel(c, px, py, 28f * sc, cols);
        }

        // 3. Bóng bay, chong chóng & bong bóng xà phòng trên rightCard
        if (rightDecor && !rightCard.isEmpty()) {
            RectF band = rightSafeBand();
            if (band != null) {
                c.save();
                c.clipRect(band);
                drawPinwheel(c, band.left + 38f, band.top + 38f, 22f, cols);

                float bx = band.right - 36f;
                if (bx > band.left + 90f) {
                    drawBalloon(c, bx - 28f, band.top + 26f, 13f, cols[1]);
                    drawBalloon(c, bx - 6f, band.top + 32f, 14f, cols[2]);
                    drawBalloon(c, bx + 14f, band.top + 22f, 12f, cols[3]);
                }

                // Bong bóng xà phòng trong suốt giữa dải
                Random rnd = new Random(106L);
                float midL = band.left + 76f;
                float midSpan = Math.max(1f, (band.right - 84f) - midL);
                for (int i = 0; i < 9; i++) {
                    float sx = midL + rnd.nextFloat() * midSpan;
                    float sy = band.top + 14f + rnd.nextFloat() * Math.max(1f, band.height() - 28f);
                    float sr = 6f + rnd.nextFloat() * 7f;
                    drawSoapBubble(c, sx, sy, sr);
                }
                c.restore();
            }
        }
    }

    // ==================== LỄ VU LAN (15/7 ÂL) ====================

    private void drawVuLan(Canvas c) {
        int petalCol = day ? 0xFFA84DA8 : 0xFFEBA8EB;
        int petalDark = day ? 0xFF7A2D7A : 0xFFC778C7;
        int gold = day ? 0xFFD48900 : 0xFFFFDF73;

        // 1. Đóa hoa sen ở mép 1h30 vòng avatar
        if (!avatar.isEmpty()) {
            float r = Math.min(avatar.width(), avatar.height()) * 0.5f;
            float sc = r / 104f;
            float lx = avatar.centerX() + r * 0.78f;
            float ly = avatar.centerY() - r * 0.85f;
            drawLotus(c, lx, ly, 28f * sc, petalCol, petalDark, gold);
        }

        // 2. Hoa sen, hoa đăng trôi & cánh sen trong dải 0–92 px của rightCard
        if (rightDecor && !rightCard.isEmpty()) {
            RectF band = rightSafeBand();
            if (band != null) {
                c.save();
                c.clipRect(band);
                drawLotus(c, band.left + 44f, band.top + 52f, 24f, petalCol, petalDark, gold);

                // Hai hoa đăng nến ấm trôi trên gợn nước nhẹ
                float w1 = band.left + band.width() * 0.48f;
                float w2 = band.right - 46f;
                if (w1 > band.left + 84f) {
                    drawLotusLanternStatic(c, w1, band.top + 54f, 18f, petalCol, petalDark, gold);
                }
                if (w2 > w1 + 48f) {
                    drawLotusLanternStatic(c, w2, band.top + 48f, 15f, petalCol, petalDark, gold);
                }

                // Vài cánh sen rơi dịu
                Random rnd = new Random(1507L);
                for (int i = 0; i < 10; i++) {
                    float px = band.left + 80f + rnd.nextFloat() * Math.max(1f, band.width() - 96f);
                    float py = band.top + 12f + rnd.nextFloat() * 32f;
                    drawPetalShape(c, px, py, 7f, rnd.nextFloat() * 360f, petalCol);
                }
                c.restore();
            }
        }
    }

    // ==================== NHÀ GIÁO VIỆT NAM (20/11) ====================

    private void drawNhaGiao(Canvas c) {
        int flower1 = day ? 0xFFD94A7B : 0xFFFF8BB5;
        int flower2 = day ? 0xFFD48900 : 0xFFFFD24D;
        int center = day ? 0xFF8A3808 : 0xFFB85414;
        int planeCol = day ? 0xFF1765A3 : 0xFFEAF6FF;
        int planeShade = day ? 0xFF0E4573 : 0xFF9ACCF2;

        // 1. Cụm hoa tri ân ở mép 1h30 vòng avatar
        if (!avatar.isEmpty()) {
            float r = Math.min(avatar.width(), avatar.height()) * 0.5f;
            float sc = r / 104f;
            float fx = avatar.centerX() + r * 0.78f;
            float fy = avatar.centerY() - r * 0.86f;
            drawFlower(c, fx - 14f * sc, fy + 6f * sc, 15f * sc, flower2, center);
            drawFlower(c, fx + 12f * sc, fy + 8f * sc, 14f * sc, flower2, center);
            drawFlower(c, fx, fy - 8f * sc, 18f * sc, flower1, center);
        }

        // 2. Hoa + máy bay giấy bay ngang trong dải 0–92 px của rightCard
        if (rightDecor && !rightCard.isEmpty()) {
            RectF band = rightSafeBand();
            if (band != null) {
                c.save();
                c.clipRect(band);
                drawFlower(c, band.left + 28f, band.top + 40f, 13f, flower1, center);
                drawFlower(c, band.left + 52f, band.top + 56f, 11f, flower2, center);

                // Máy bay giấy bay ngang kèm đường nét đứt mảnh
                float p1x = band.left + band.width() * 0.46f;
                float p2x = band.right - 44f;
                if (p1x > band.left + 84f) {
                    drawPaperPlaneStatic(c, p1x, band.top + 32f, 22f, -8f, planeCol, planeShade);
                }
                if (p2x > p1x + 60f) {
                    drawPaperPlaneStatic(c, p2x, band.top + 54f, 18f, -12f, planeCol, planeShade);
                }
                c.restore();
            }
        }
    }

    // ==================== SINH NHẬT GIA ĐÌNH ====================

    private void drawBirthday(Canvas c) {
        int[] cols = day
                ? new int[]{0xFFD94A7B, 0xFFDF7E00, 0xFF158A6E, 0xFF2874C7, 0xFF7E46B8}
                : new int[]{0xFFFF7EB6, 0xFFFFC542, 0xFF4EE3C1, 0xFF66C2FF, 0xFFC49BFF};

        // 1. Dây cờ tam giác (bunting) dọc mép trên thẻ hero
        if (!hero.isEmpty()) {
            float y0 = Math.max(4f, hero.top - 4f);
            float left = hero.left + 12f;
            float right = hero.right - 12f;
            float span = right - left;
            if (span > 60f) {
                int segs = Math.max(4, Math.round(span / 160f));
                float segW = span / segs;
                tmpPath.reset();
                tmpPath.moveTo(left, y0);
                for (int i = 0; i < segs; i++) {
                    float x1 = left + i * segW;
                    tmpPath.quadTo(x1 + segW * 0.5f, y0 + 16f, x1 + segW, y0);
                }
                strokePaint.setColor(day ? 0xFFA66B18 : 0xFFFFDF8A);
                strokePaint.setStrokeWidth(2.2f);
                c.drawPath(tmpPath, strokePaint);

                float triW = 24f;
                float triH = 22f;
                float pitch = 30f;
                int count = Math.max(3, (int) ((span - 8f) / pitch));
                float startX = left + (span - (count * pitch)) * 0.5f;
                for (int i = 0; i < count; i++) {
                    float tx = startX + i * pitch;
                    float phase = ((tx - left) % segW) / segW;
                    float ty = y0 + 8f * (float) Math.sin(phase * Math.PI);
                    tmpPath.reset();
                    tmpPath.moveTo(tx, ty);
                    tmpPath.lineTo(tx + triW, ty);
                    tmpPath.lineTo(tx + triW * 0.5f, ty + triH);
                    tmpPath.close();
                    fillPaint.setColor(cols[i % cols.length]);
                    c.drawPath(tmpPath, fillPaint);
                }
            }
        }

        // 2. Mũ sinh nhật đậu nghiêng ở mép trên-phải vòng avatar (không che khuôn mặt)
        if (!avatar.isEmpty()) {
            float r = Math.min(avatar.width(), avatar.height()) * 0.5f;
            float sc = r / 104f;
            float hx = avatar.centerX() + r * 0.42f;
            float hy = avatar.centerY() - r * 1.12f;

            c.save();
            c.translate(hx, hy);
            c.rotate(26f);
            c.scale(sc, sc);

            // Chóp mũ tam giác
            tmpPath.reset();
            tmpPath.moveTo(-42f, 28f);
            tmpPath.lineTo(0f, -56f);
            tmpPath.lineTo(42f, 28f);
            tmpPath.close();
            fillPaint.setColor(cols[0]);
            c.drawPath(tmpPath, fillPaint);

            // Sọc trang trí ngang trên mũ
            strokePaint.setColor(cols[1]);
            strokePaint.setStrokeWidth(6f);
            c.drawLine(-28f, 2f, 28f, 2f, strokePaint);
            strokePaint.setColor(cols[2]);
            strokePaint.setStrokeWidth(5f);
            c.drawLine(-16f, -22f, 16f, -22f, strokePaint);

            // Viền đáy mũ
            tmpRect.set(-46f, 22f, 46f, 34f);
            fillPaint.setColor(cols[1]);
            c.drawRoundRect(tmpRect, 6f, 6f, fillPaint);

            // Quả bông đỉnh mũ
            fillPaint.setColor(0xFFFFFFFF);
            c.drawCircle(0f, -60f, 11f, fillPaint);
            if (day) {
                strokePaint.setColor(0x300F1722);
                strokePaint.setStrokeWidth(1.5f);
                c.drawCircle(0f, -60f, 11f, strokePaint);
            }
            c.restore();
        }

        // 3. Bánh sinh nhật + chùm bóng bay trong dải 0–92 px của rightCard
        if (rightDecor && !rightCard.isEmpty()) {
            RectF band = rightSafeBand();
            if (band != null) {
                c.save();
                c.clipRect(band);
                drawBirthdayCake(c, band.left + 50f, band.top + 74f, cols);

                float bx = band.right - 38f;
                if (bx > band.left + 110f) {
                    drawBalloon(c, bx - 24f, band.top + 24f, 13f, cols[0]);
                    drawBalloon(c, bx, band.top + 30f, 14f, cols[1]);
                    drawBalloon(c, bx + 20f, band.top + 20f, 12f, cols[3]);
                }

                // Chấm kim tuyến giữa dải
                Random rnd = new Random(1313L);
                float midL = band.left + 96f;
                float midSpan = Math.max(1f, (band.right - 84f) - midL);
                for (int i = 0; i < 16; i++) {
                    float px = midL + rnd.nextFloat() * midSpan;
                    float py = band.top + 12f + rnd.nextFloat() * Math.max(1f, band.height() - 24f);
                    fillPaint.setColor(cols[i % cols.length]);
                    c.drawCircle(px, py, 3.2f, fillPaint);
                }
                c.restore();
            }
        }
    }

    // ==================== KỶ NIỆM NGÀY CƯỚI ====================

    private void drawWedding(Canvas c) {
        int roseOuter = day ? 0xFFB82462 : 0xFFF05D9B;
        int roseInner = day ? 0xFFE86A9C : 0xFFFFB0D2;
        int roseCore = day ? 0xFF821242 : 0xFFC72B6E;
        int leafCol = day ? 0xFF287A4A : 0xFF4FB377;
        int heartCol = day ? 0xFFC9245B : 0xFFFF6E9F;
        int heartGold = day ? 0xFFD48900 : 0xFFFFD875;

        // 1. Vòm hoa hồng uốn cong dọc mép trên vòng avatar
        if (!avatar.isEmpty()) {
            float r = Math.min(avatar.width(), avatar.height()) * 0.5f;
            float sc = r / 104f;
            float cx = avatar.centerX();
            float cy = avatar.centerY();
            float archR = r * 1.12f;

            // Cung lá xanh mảnh
            tmpRect.set(cx - archR, cy - archR, cx + archR, cy + archR);
            strokePaint.setColor(leafCol);
            strokePaint.setStrokeWidth(4.5f * sc);
            c.drawArc(tmpRect, -155f, 130f, false, strokePaint);

            // 5 bông hoa hồng dọc theo vòm trên
            float[] anglesDeg = {-142f, -116f, -90f, -64f, -38f};
            for (int i = 0; i < anglesDeg.length; i++) {
                double rad = Math.toRadians(anglesDeg[i]);
                float rx = cx + (float) (Math.cos(rad) * archR);
                float ry = cy + (float) (Math.sin(rad) * archR);
                float sz = (i == 2 ? 15f : (i == 1 || i == 3 ? 12.5f : 10.5f)) * sc;
                drawRose(c, rx, ry, sz, roseOuter, roseInner, roseCore);
            }
        }

        // 2. Hai trái tim lồng nhau + hoa hồng & tim nhỏ trên rightCard
        if (rightDecor && !rightCard.isEmpty()) {
            RectF band = rightSafeBand();
            if (band != null) {
                c.save();
                c.clipRect(band);
                float midX = band.left + band.width() * 0.5f;
                float midY = band.top + 48f;
                drawHeart(c, midX - 14f, midY, 20f, heartCol);
                drawHeart(c, midX + 14f, midY + 4f, 17f, roseInner);

                // Hai cụm hoa hồng nhỏ hai bên
                drawRoseCluster(c, band.left + 36f, band.top + 44f, 15f,
                        roseOuter, roseInner, roseCore, leafCol, false);
                if (band.right - 40f > midX + 54f) {
                    drawRoseCluster(c, band.right - 36f, band.top + 44f, 15f,
                            roseOuter, roseInner, roseCore, leafCol, false);
                }

                // Tim nhỏ điểm xuyết
                drawHeart(c, midX - 58f, band.top + 26f, 8f, heartGold);
                drawHeart(c, midX + 58f, band.top + 24f, 8f, heartCol);
                drawHeart(c, midX, band.top + 18f, 7f, heartGold);
                c.restore();
            }
        }
    }

    // ==================== VÙNG AN TOÀN & HÌNH CƠ BẢN ====================

    /** Dải 0–92 px đầu rightCard, đã trừ 80 px bên phải cho nút phóng to ⤢. */
    private RectF rightSafeBand() {
        float left = rightCard.left;
        float top = rightCard.top;
        float right = rightCard.right - RIGHT_BUTTON_GUARD;
        float bottom = Math.min(rightCard.bottom, rightCard.top + RIGHT_BAND_HEIGHT);
        if (right <= left + 16f || bottom <= top + 16f) return null;
        return new RectF(left, top, right, bottom);
    }

    private void drawStar(Canvas c, float cx, float cy, float radius, int color) {
        tmpPath.reset();
        for (int i = 0; i < 10; i++) {
            float r = (i % 2 == 0) ? radius : (radius * 0.4f);
            double angle = i * Math.PI / 5.0;
            float px = cx + (float) (r * Math.sin(angle));
            float py = cy - (float) (r * Math.cos(angle));
            if (i == 0) tmpPath.moveTo(px, py);
            else tmpPath.lineTo(px, py);
        }
        tmpPath.close();
        fillPaint.setColor(color);
        c.drawPath(tmpPath, fillPaint);
    }

    private void drawFlower(Canvas c, float cx, float cy, float size, int petalColor, int centerColor) {
        fillPaint.setColor(petalColor);
        float pr = size * 0.5f;
        float dist = size * 0.62f;
        for (int a = 0; a < 5; a++) {
            double rad = a * 1.2566370614359172; // 2*PI/5
            float px = cx + (float) (dist * Math.cos(rad));
            float py = cy + (float) (dist * Math.sin(rad));
            c.drawCircle(px, py, pr, fillPaint);
        }
        fillPaint.setColor(centerColor);
        c.drawCircle(cx, cy, size * 0.28f, fillPaint);
    }

    private void drawLantern(Canvas c, float cx, float topY, float stringLen, float size, int bodyColor, int goldColor) {
        float y = topY + stringLen;
        // Dây treo
        strokePaint.setColor(goldColor);
        strokePaint.setStrokeWidth(2f);
        c.drawLine(cx, topY, cx, y, strokePaint);

        // Thân lồng đèn
        float cy = y + size * 0.8f;
        tmpRect.set(cx - size, cy - size * 0.8f, cx + size, cy + size * 0.8f);
        fillPaint.setColor(bodyColor);
        c.drawOval(tmpRect, fillPaint);

        // Nan vàng giữa
        tmpRect.set(cx - size * 0.45f, cy - size * 0.8f, cx + size * 0.45f, cy + size * 0.8f);
        strokePaint.setColor(goldColor);
        strokePaint.setStrokeWidth(2f);
        c.drawOval(tmpRect, strokePaint);

        // Tua rua phía dưới
        strokePaint.setStrokeWidth(4f);
        c.drawLine(cx, y + size * 1.6f, cx, y + size * 2.4f, strokePaint);
    }

    private void drawStar4(Canvas c, float cx, float cy, float rOuter, int color) {
        float rInner = rOuter * 0.28f;
        tmpPath.reset();
        for (int k = 0; k < 8; k++) {
            float r = (k % 2 == 0) ? rOuter : rInner;
            double a = k * Math.PI * 0.25;
            float px = cx + (float) (Math.cos(a) * r);
            float py = cy + (float) (Math.sin(a) * r);
            if (k == 0) tmpPath.moveTo(px, py);
            else tmpPath.lineTo(px, py);
        }
        tmpPath.close();
        fillPaint.setColor(color);
        c.drawPath(tmpPath, fillPaint);
    }

    private void drawRose(Canvas c, float cx, float cy, float radius, int outerCol, int innerCol, int coreCol) {
        fillPaint.setColor(outerCol);
        for (int i = 0; i < 5; i++) {
            double a = i * 1.2566370614359172;
            c.drawCircle(cx + (float) (Math.cos(a) * radius * 0.42f),
                    cy + (float) (Math.sin(a) * radius * 0.42f), radius * 0.56f, fillPaint);
        }
        fillPaint.setColor(innerCol);
        for (int i = 0; i < 4; i++) {
            double a = i * Math.PI * 0.5 + 0.4;
            c.drawCircle(cx + (float) (Math.cos(a) * radius * 0.22f),
                    cy + (float) (Math.sin(a) * radius * 0.22f), radius * 0.36f, fillPaint);
        }
        fillPaint.setColor(coreCol);
        c.drawCircle(cx, cy, radius * 0.24f, fillPaint);
    }

    private void drawRoseCluster(Canvas c, float cx, float cy, float size,
                                 int outerCol, int innerCol, int coreCol, int leafCol, boolean withBud) {
        // Hai chiếc lá xanh phía sau
        fillPaint.setColor(leafCol);
        c.save();
        c.translate(cx - size * 0.85f, cy + size * 0.35f);
        c.rotate(-28f);
        tmpRect.set(-size * 0.55f, -size * 0.24f, size * 0.55f, size * 0.24f);
        c.drawOval(tmpRect, fillPaint);
        c.restore();

        c.save();
        c.translate(cx + size * 0.85f, cy + size * 0.30f);
        c.rotate(26f);
        tmpRect.set(-size * 0.55f, -size * 0.24f, size * 0.55f, size * 0.24f);
        c.drawOval(tmpRect, fillPaint);
        c.restore();

        drawRose(c, cx, cy, size, outerCol, innerCol, coreCol);
        if (withBud) {
            drawRose(c, cx + size * 0.88f, cy - size * 0.52f, size * 0.56f, outerCol, innerCol, coreCol);
        }
    }

    private void drawPetalShape(Canvas c, float cx, float cy, float size, float angleDeg, int color) {
        c.save();
        c.translate(cx, cy);
        c.rotate(angleDeg);
        tmpPath.reset();
        tmpPath.moveTo(0f, -size);
        tmpPath.quadTo(size * 0.85f, -size * 0.2f, 0f, size);
        tmpPath.quadTo(-size * 0.85f, -size * 0.2f, 0f, -size);
        tmpPath.close();
        fillPaint.setColor(color);
        c.drawPath(tmpPath, fillPaint);
        c.restore();
    }

    private void drawBronzeSun(Canvas c, float cx, float cy, float rOuter, int mainCol, int lightCol, int darkCol) {
        float rInner = rOuter * 0.50f;
        tmpPath.reset();
        for (int i = 0; i < 24; i++) {
            float r = (i % 2 == 0) ? rOuter : rInner;
            double a = i * Math.PI / 12.0;
            float px = cx + (float) (Math.cos(a) * r);
            float py = cy + (float) (Math.sin(a) * r);
            if (i == 0) tmpPath.moveTo(px, py);
            else tmpPath.lineTo(px, py);
        }
        tmpPath.close();
        fillPaint.setColor(mainCol);
        c.drawPath(tmpPath, fillPaint);

        fillPaint.setColor(lightCol);
        c.drawCircle(cx, cy, rOuter * 0.42f, fillPaint);
        strokePaint.setColor(darkCol);
        strokePaint.setStrokeWidth(Math.max(1.5f, rOuter * 0.08f));
        c.drawCircle(cx, cy, rOuter * 0.30f, strokePaint);
        c.drawCircle(cx, cy, rOuter * 0.52f, strokePaint);
    }

    private void drawLacBird(Canvas c, float cx, float cy, float size, int color) {
        c.save();
        c.translate(cx, cy);
        tmpPath.reset();
        // Mỏ dài hướng phải, thân mảnh, đôi cánh dang rộng & đuôi xòe
        tmpPath.moveTo(size * 1.15f, -size * 0.06f);
        tmpPath.lineTo(size * 0.35f, -size * 0.16f);
        tmpPath.quadTo(size * 0.05f, -size * 0.75f, -size * 0.38f, -size * 0.62f);
        tmpPath.quadTo(-size * 0.10f, -size * 0.22f, -size * 0.35f, -size * 0.04f);
        tmpPath.lineTo(-size * 1.05f, -size * 0.22f);
        tmpPath.lineTo(-size * 0.85f, size * 0.04f);
        tmpPath.lineTo(-size * 1.05f, size * 0.26f);
        tmpPath.lineTo(-size * 0.32f, size * 0.12f);
        tmpPath.quadTo(-size * 0.08f, size * 0.36f, -size * 0.30f, size * 0.62f);
        tmpPath.quadTo(size * 0.08f, size * 0.44f, size * 0.36f, size * 0.06f);
        tmpPath.close();
        fillPaint.setColor(color);
        c.drawPath(tmpPath, fillPaint);
        c.restore();
    }

    private void drawFlagGarland(Canvas c, RectF band, int cordCol, int red, int gold) {
        float left = band.left + 12f;
        float right = band.right - 10f;
        float span = right - left;
        if (span <= 48f) return;

        float cordY = band.top + 14f;
        int segs = Math.max(3, Math.round(span / 100f));
        float segW = span / segs;

        tmpPath.reset();
        tmpPath.moveTo(left, cordY);
        for (int i = 0; i < segs; i++) {
            float x1 = left + i * segW;
            tmpPath.quadTo(x1 + segW * 0.5f, cordY + 12f, x1 + segW, cordY);
        }
        strokePaint.setColor(cordCol);
        strokePaint.setStrokeWidth(2f);
        c.drawPath(tmpPath, strokePaint);

        float flagW = 34f;
        float flagH = 22f;
        float pitch = 46f;
        int count = Math.max(1, (int) ((span - 8f) / pitch));
        float totalW = (count - 1) * pitch + flagW;
        float startX = left + (span - totalW) * 0.5f;
        float flagY = cordY + 6f;

        for (int i = 0; i < count; i++) {
            float fx = startX + i * pitch;
            tmpRect.set(fx, flagY, fx + flagW, flagY + flagH);
            fillPaint.setColor(red);
            c.drawRoundRect(tmpRect, 3f, 3f, fillPaint);
            drawStar(c, fx + flagW * 0.5f, flagY + flagH * 0.5f, 8f, gold);
        }
    }

    private void drawBalloon(Canvas c, float cx, float cy, float r, int color) {
        // Dây bóng bay uốn nhẹ
        strokePaint.setColor(day ? 0x80506070 : 0x99FFFFFF);
        strokePaint.setStrokeWidth(1.5f);
        tmpPath.reset();
        tmpPath.moveTo(cx, cy + r * 1.25f);
        tmpPath.quadTo(cx - r * 0.35f, cy + r * 1.9f, cx + r * 0.2f, cy + r * 2.55f);
        c.drawPath(tmpPath, strokePaint);

        // Thân bóng hình bầu dục
        tmpRect.set(cx - r * 0.88f, cy - r * 1.15f, cx + r * 0.88f, cy + r * 1.15f);
        fillPaint.setColor(color);
        c.drawOval(tmpRect, fillPaint);

        // Nút buộc đáy bóng
        tmpPath.reset();
        tmpPath.moveTo(cx - r * 0.18f, cy + r * 1.24f);
        tmpPath.lineTo(cx + r * 0.18f, cy + r * 1.24f);
        tmpPath.lineTo(cx, cy + r * 1.08f);
        tmpPath.close();
        c.drawPath(tmpPath, fillPaint);

        // Điểm sáng phản chiếu
        fillPaint.setColor(0x66FFFFFF);
        c.drawCircle(cx - r * 0.32f, cy - r * 0.42f, r * 0.24f, fillPaint);
    }

    private void drawPinwheel(Canvas c, float cx, float cy, float radius, int[] cols) {
        // Que cầm
        strokePaint.setColor(day ? 0xFF7D5A38 : 0xFFE6C89C);
        strokePaint.setStrokeWidth(Math.max(2f, radius * 0.12f));
        c.drawLine(cx, cy, cx, cy + radius * 1.45f, strokePaint);

        // 4 cánh tam giác xoay đều
        for (int i = 0; i < 4; i++) {
            c.save();
            c.translate(cx, cy);
            c.rotate(i * 90f + 15f);
            tmpPath.reset();
            tmpPath.moveTo(0f, 0f);
            tmpPath.lineTo(radius, -radius * 0.18f);
            tmpPath.lineTo(radius * 0.46f, -radius * 0.72f);
            tmpPath.close();
            fillPaint.setColor(cols[i % cols.length]);
            c.drawPath(tmpPath, fillPaint);
            c.restore();
        }
        fillPaint.setColor(0xFFFFFFFF);
        c.drawCircle(cx, cy, radius * 0.16f, fillPaint);
    }

    private void drawSoapBubble(Canvas c, float cx, float cy, float r) {
        fillPaint.setColor(day ? 0x2648B8E0 : 0x28A8EEFF);
        c.drawCircle(cx, cy, r, fillPaint);
        strokePaint.setColor(day ? 0x993592C4 : 0xB8C4F2FF);
        strokePaint.setStrokeWidth(1.4f);
        c.drawCircle(cx, cy, r, strokePaint);
        fillPaint.setColor(0xCCFFFFFF);
        c.drawCircle(cx - r * 0.32f, cy - r * 0.32f, r * 0.22f, fillPaint);
    }

    private void drawLotus(Canvas c, float cx, float cy, float size, int petalCol, int darkCol, int gold) {
        // Cánh ngoài tỏa hai bên
        float[] degs = {-62f, -34f, 34f, 62f};
        for (int i = 0; i < degs.length; i++) {
            c.save();
            c.translate(cx, cy + size * 0.18f);
            c.rotate(degs[i]);
            drawPetalShape(c, 0f, -size * 0.48f, size * 0.56f, 0f, darkCol);
            c.restore();
        }
        // Ba cánh chính giữa
        drawPetalShape(c, cx - size * 0.24f, cy - size * 0.18f, size * 0.54f, -18f, petalCol);
        drawPetalShape(c, cx + size * 0.24f, cy - size * 0.18f, size * 0.54f, 18f, petalCol);
        drawPetalShape(c, cx, cy - size * 0.26f, size * 0.62f, 0f, petalCol);

        // Nhụy sen vàng ấm
        fillPaint.setColor(gold);
        c.drawCircle(cx, cy + size * 0.08f, size * 0.18f, fillPaint);
    }

    private void drawLotusLanternStatic(Canvas c, float cx, float cy, float size,
                                        int petalCol, int darkCol, int gold) {
        // Gợn nước nhẹ dưới hoa đăng
        strokePaint.setColor(day ? 0x55823882 : 0x55FFD885);
        strokePaint.setStrokeWidth(1.5f);
        c.drawLine(cx - size * 1.15f, cy + size * 0.55f, cx + size * 1.15f, cy + size * 0.55f, strokePaint);

        drawLotus(c, cx, cy, size, petalCol, darkCol, gold);
        // Ngọn nến nhỏ ở tâm
        fillPaint.setColor(0xFFFFFCE0);
        c.drawCircle(cx, cy - size * 0.12f, size * 0.18f, fillPaint);
    }

    private void drawPaperPlaneStatic(Canvas c, float cx, float cy, float size, float angleDeg,
                                      int mainCol, int shadeCol) {
        // Vệt bay nét đứt phía sau
        strokePaint.setColor(day ? 0x661765A3 : 0x779ACCF2);
        strokePaint.setStrokeWidth(1.6f);
        for (int i = 1; i <= 3; i++) {
            float dx = cx - size * (0.9f + i * 0.65f);
            float dy = cy + i * 3.5f;
            c.drawLine(dx, dy, dx - size * 0.32f, dy + 1.5f, strokePaint);
        }

        c.save();
        c.translate(cx, cy);
        c.rotate(angleDeg);
        // Cánh trên
        tmpPath.reset();
        tmpPath.moveTo(size, 0f);
        tmpPath.lineTo(-size * 0.85f, -size * 0.55f);
        tmpPath.lineTo(-size * 0.45f, 0.08f * size);
        tmpPath.close();
        fillPaint.setColor(mainCol);
        c.drawPath(tmpPath, fillPaint);
        // Nếp gấp dưới
        tmpPath.reset();
        tmpPath.moveTo(size, 0f);
        tmpPath.lineTo(-size * 0.45f, 0.08f * size);
        tmpPath.lineTo(-size * 0.65f, size * 0.46f);
        tmpPath.close();
        fillPaint.setColor(shadeCol);
        c.drawPath(tmpPath, fillPaint);
        c.restore();
    }

    private void drawBirthdayCake(Canvas c, float cx, float baseY, int[] cols) {
        // Tầng dưới
        tmpRect.set(cx - 30f, baseY - 22f, cx + 30f, baseY);
        fillPaint.setColor(day ? 0xFFF2C6D8 : 0xFFFFD6E8);
        c.drawRoundRect(tmpRect, 5f, 5f, fillPaint);
        // Dải kem giữa
        tmpRect.set(cx - 30f, baseY - 24f, cx + 30f, baseY - 17f);
        fillPaint.setColor(cols[0]);
        c.drawRoundRect(tmpRect, 3f, 3f, fillPaint);
        // Tầng trên
        tmpRect.set(cx - 20f, baseY - 40f, cx + 20f, baseY - 22f);
        fillPaint.setColor(day ? 0xFFFFE4B5 : 0xFFFFF2D6);
        c.drawRoundRect(tmpRect, 4f, 4f, fillPaint);
        // 3 cây nến + ngọn lửa vàng
        for (int i = -1; i <= 1; i++) {
            float nx = cx + i * 11f;
            fillPaint.setColor(cols[(i + 2) % cols.length]);
            tmpRect.set(nx - 2f, baseY - 52f, nx + 2f, baseY - 40f);
            c.drawRect(tmpRect, fillPaint);
            fillPaint.setColor(0xFFFFC83D);
            c.drawCircle(nx, baseY - 56f, 3.6f, fillPaint);
        }
    }

    private void drawHeart(Canvas c, float cx, float cy, float size, int color) {
        tmpPath.reset();
        tmpPath.moveTo(cx, cy + size * 0.72f);
        tmpPath.cubicTo(cx - size * 1.18f, cy + size * 0.05f,
                cx - size * 0.96f, cy - size * 0.92f, cx, cy - size * 0.28f);
        tmpPath.cubicTo(cx + size * 0.96f, cy - size * 0.92f,
                cx + size * 1.18f, cy + size * 0.05f, cx, cy + size * 0.72f);
        tmpPath.close();
        fillPaint.setColor(color);
        c.drawPath(tmpPath, fillPaint);
    }
}

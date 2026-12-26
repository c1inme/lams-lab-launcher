package com.lamslab.launcher;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffColorFilter;
import android.graphics.RadialGradient;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;
import android.os.SystemClock;
import android.view.View;

/**
 * 2.1.25: hình xe thật nhìn từ trên (res/drawable-nodpi/car_top.png, 400x800, đầu xe lên trên).
 * Bộ phận đang mở (cửa/capo/cốp/cửa sổ trời) = vùng ảnh đó tô ĐỎ + quầng đỏ, đứng yên.
 * Khẩn cấp = 4 quầng vàng ở 4 góc nhấp nháy 500 ms. Dây an toàn chưa cài (đang chạy) = biểu tượng tròn đỏ BÊN PHẢI
 * hình xe + chữ ghế, nhấp nháy 500 ms. Không còn nháy thì không postInvalidate (không tốn CPU).
 */
public class CarBodyView extends View {
    private static final int RED = 0xFFE5484D, HAZ_RED = 0xFFFF2020;
    private static final long BLINK_MS = 500;
    /** Vùng theo phần của ảnh: x, y, w, h. */
    private static final float[] DOOR_FL = {0.091f, 0.258f, 0.078f, 0.202f};
    private static final float[] DOOR_FR = {0.851f, 0.258f, 0.078f, 0.202f};
    private static final float[] DOOR_RL = {0.091f, 0.460f, 0.078f, 0.201f};
    private static final float[] DOOR_RR = {0.851f, 0.460f, 0.078f, 0.201f};
    /** 2.3.28: 2 gương chiếu hậu (đo trên car_top.png 400x800). */
    private static final float[] MIRROR_L = {0.012f, 0.266f, 0.080f, 0.060f};
    private static final float[] MIRROR_R = {0.908f, 0.266f, 0.080f, 0.060f};
    private static final float[] HOOD = {0.124f, 0.018f, 0.752f, 0.165f};
    private static final float[] TRUNK = {0.119f, 0.779f, 0.764f, 0.198f};
    private static final float[] SUNROOF = {0.294f, 0.366f, 0.410f, 0.335f};
    /** Tâm 4 đèn khẩn cấp (phần ảnh), bán kính 0.074 x rộng ảnh. */
    private static final float[][] HAZ = {{0.19f, 0.087f}, {0.81f, 0.087f}, {0.174f, 0.905f}, {0.826f, 0.905f}};
    private static final float HAZ_R = 0.074f;

    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint bp = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final RectF dst = new RectF();
    private final Rect src = new Rect();
    private final PorterDuffColorFilter redFilter;
    private Bitmap car;
    private BodyState st;
    private boolean moving;

    public CarBodyView(Context c) {
        super(c);
        try { car = BitmapFactory.decodeResource(c.getResources(), R.drawable.car_top); } catch (Throwable ignored) { car = null; }
        // MULTIPLY đỏ ~70%: trộn 70% đỏ + 30% trắng để vẫn thấy chi tiết ảnh
        int mix = Color.rgb(mixc(0xFF, 0xE5), mixc(0xFF, 0x48), mixc(0xFF, 0x4D));
        redFilter = new PorterDuffColorFilter(mix, PorterDuff.Mode.MULTIPLY);
    }

    private static int mixc(int white, int red) { return Math.round(red * 0.7f + white * 0.3f); }

    /** Giữ chữ ký cũ (HomeActivity có thể gọi theo theme): màu không còn dùng vì vẽ bằng ảnh. */
    public void setColors(int bodyColor, int lineColor) { invalidate(); }

    /** @param moving đang chạy &gt;= 5 km/h (để báo dây an toàn). */
    public void setState(BodyState s, boolean moving) {
        this.st = (s != null && s.valid) ? s : null;
        this.moving = moving;
        setVisibility(this.st == null ? View.GONE : View.VISIBLE);
        invalidate();
    }

    @Override protected void onDraw(Canvas cv) {
        BodyState s = st;
        if (s == null || car == null) return;
        float w = getWidth(), h = getHeight();
        if (w <= 0 || h <= 0) return;
        long now = SystemClock.elapsedRealtime();
        boolean on = (now / BLINK_MS) % 2 == 0;

        boolean beltL = moving && !s.belt;
        boolean beltP = moving && s.passOccupied && !s.passBelt;
        boolean showBelt = beltL || beltP;
        float zone = showBelt ? w * 0.34f : 0f;
        float cw = Math.min(h / 2f, w - zone), ch = cw * 2f;
        float group = cw + zone;
        float cl = (w - group) / 2f, ct = (h - ch) / 2f;

        // thân xe
        dst.set(cl, ct, cl + cw, ct + ch);
        cv.drawBitmap(car, null, dst, bp);

        // bộ phận mở: đỏ đứng yên + quầng đỏ
        if (s.doorFL) part(cv, DOOR_FL, cl, ct, cw, ch);
        if (s.doorFR) part(cv, DOOR_FR, cl, ct, cw, ch);
        if ((s.rawDoors & 0x01) != 0) part(cv, DOOR_RL, cl, ct, cw, ch);
        if (s.doorRR) part(cv, DOOR_RR, cl, ct, cw, ch);
        if (s.hood) part(cv, HOOD, cl, ct, cw, ch);
        if (s.trunk) part(cv, TRUNK, cl, ct, cw, ch);
        if (s.sunroof) part(cv, SUNROOF, cl, ct, cw, ch);
        if (moving && s.mirror == BodyState.MIRROR_FOLDED) { part(cv, MIRROR_L, cl, ct, cw, ch); part(cv, MIRROR_R, cl, ct, cw, ch); }

        // đèn khẩn cấp: 4 quầng ĐỎ nháy (vàng bị chìm)
        if (s.hazard && on) {
            float r = HAZ_R * cw;
            for (float[] c : HAZ) {
                float x = cl + c[0] * cw, y = ct + c[1] * ch;
                p.setShader(new RadialGradient(x, y, r, new int[]{HAZ_RED, (HAZ_RED & 0x00FFFFFF) | 0xAA000000, HAZ_RED & 0x00FFFFFF},
                        new float[]{0f, 0.55f, 1f}, Shader.TileMode.CLAMP));
                p.setStyle(Paint.Style.FILL);
                cv.drawCircle(x, y, r, p);
            }
            p.setShader(null);
        }

        // dây an toàn: biểu tượng bên phải hình xe, xếp dọc, nháy
        if (showBelt) {
            float zl = cl + cw, zw = w - zl - (w - group) / 2f;
            float rad = Math.min(zw * 0.36f, h * 0.15f);
            int n = (beltL ? 1 : 0) + (beltP ? 1 : 0);
            float slot = Math.min(h / n, rad * 3.4f);
            float y0 = (h - slot * n) / 2f;
            int i = 0;
            if (beltL) { beltIcon(cv, zl + zw / 2f, y0 + slot * i, slot, rad, "Ghế lái", on); i++; }
            if (beltP) { beltIcon(cv, zl + zw / 2f, y0 + slot * i, slot, rad, "Ghế phụ", on); }
        }

        if ((s.hazard) || showBelt) postInvalidateDelayed(BLINK_MS - (now % BLINK_MS) + 5);
    }

    private void part(Canvas cv, float[] f, float cl, float ct, float cw, float ch) {
        float x = cl + f[0] * cw, y = ct + f[1] * ch, ww = f[2] * cw, hh = f[3] * ch;
        // quầng đỏ mờ quanh phần mở (vài lớp nét rộng dần, không cần BlurMaskFilter)
        p.setStyle(Paint.Style.STROKE);
        for (int i = 3; i >= 1; i--) {
            p.setStrokeWidth(i * cw * 0.018f);
            p.setColor((RED & 0x00FFFFFF) | ((0x30 / i) << 24));
            dst.set(x, y, x + ww, y + hh);
            cv.drawRoundRect(dst, cw * 0.02f, cw * 0.02f, p);
        }
        p.setStyle(Paint.Style.FILL);
        // vẽ lại vùng bitmap với bộ lọc đỏ
        src.set(Math.round(f[0] * car.getWidth()), Math.round(f[1] * car.getHeight()),
                Math.round((f[0] + f[2]) * car.getWidth()), Math.round((f[1] + f[3]) * car.getHeight()));
        dst.set(x, y, x + ww, y + hh);
        bp.setColorFilter(redFilter);
        cv.drawBitmap(car, src, dst, bp);
        bp.setColorFilter(null);
        // viền đỏ rõ để thấy ngay cả khi vùng ảnh sáng
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(Math.max(1.5f, cw * 0.01f));
        p.setColor(RED);
        cv.drawRoundRect(dst, cw * 0.015f, cw * 0.015f, p);
        p.setStyle(Paint.Style.FILL);
    }

    /** Biểu tượng tròn đỏ: hình người + dây chéo; dưới là chữ ghế. cx = tâm ngang, top = đỉnh ô. */
    private void beltIcon(Canvas cv, float cx, float top, float slot, float rad, String label, boolean on) {
        float cy = top + slot * 0.38f;
        if (on) {
            p.setStyle(Paint.Style.FILL);
            p.setColor(RED);
            cv.drawCircle(cx, cy, rad, p);
            p.setColor(Color.WHITE);
            cv.drawCircle(cx, cy - rad * 0.42f, rad * 0.2f, p);                     // đầu
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeCap(Paint.Cap.ROUND);
            p.setStrokeWidth(rad * 0.2f);
            cv.drawLine(cx, cy - rad * 0.18f, cx, cy + rad * 0.38f, p);              // thân
            cv.drawLine(cx - rad * 0.3f, cy - rad * 0.02f, cx + rad * 0.3f, cy - rad * 0.02f, p);   // vai
            p.setStrokeWidth(rad * 0.13f);
            cv.drawLine(cx - rad * 0.32f, cy - rad * 0.12f, cx + rad * 0.34f, cy + rad * 0.42f, p); // dây chéo
            p.setStrokeCap(Paint.Cap.BUTT);
            p.setStyle(Paint.Style.FILL);
        }
        p.setColor(0xFFF2F4F7);
        p.setTextAlign(Paint.Align.CENTER);
        p.setTextSize(Math.max(9f, rad * 0.62f));
        p.setFakeBoldText(true);
        cv.drawText(label, cx, cy + rad + p.getTextSize() * 1.05f, p);
        p.setFakeBoldText(false);
        p.setTextAlign(Paint.Align.LEFT);
    }
}

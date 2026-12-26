package com.lamslab.launcher;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.ColorMatrix;
import android.graphics.ColorMatrixColorFilter;
import android.graphics.Paint;
import android.graphics.RectF;
import android.os.SystemClock;
import android.view.View;

/** Nền toàn màn hình: ảnh gia đình làm mờ, "thở" chậm, phủ lớp tối/sáng. */
public class BackgroundView extends View {
    private final Paint paint = new Paint(Paint.FILTER_BITMAP_FLAG | Paint.ANTI_ALIAS_FLAG);
    private Bitmap blurred;
    private int overlay, base;
    private final RectF dst = new RectF();

    public BackgroundView(Context c) { super(c); }

    public void setPhoto(Bitmap src, boolean day) { setImage(src, day, true, 100); }

    private Bitmap lastSrc;
    private int lastLevel = -1;

    /** 2.1.8: nền tuỳ chọn – ảnh/hình nghệ thuật, độ nhoè 0–100 (0 = nét). tint = tăng sáng/bão hoà như ảnh gia đình cũ. */
    public void setImage(Bitmap src, boolean day, boolean tint, int level) {
        if (src != lastSrc || level != lastLevel) {
            blurred = src == null ? null : blur(src, level);
            lastSrc = src; lastLevel = level;
        }
        ColorMatrix cm = new ColorMatrix();
        if (tint) {
            cm.setSaturation(day ? 1.1f : 1.2f);
            if (day) {
                ColorMatrix bright = new ColorMatrix();
                bright.setScale(1.15f, 1.15f, 1.15f, 1f);
                cm.postConcat(bright);
            }
        }
        paint.setColorFilter(tint ? new ColorMatrixColorFilter(cm) : null);
        invalidate();
    }

    public void setColors(int base, int overlay) { this.base = base; this.overlay = overlay; invalidate(); }

    /** Thu nhỏ rồi làm mờ hộp nhiều lượt; khi phóng lại với lọc song tuyến sẽ mềm như blur. */
    private static Bitmap blur(Bitmap src, int level) {
        if (level <= 0) {
            float k = Math.min(1f, 1280f / src.getWidth());
            return k < 1f ? Bitmap.createScaledBitmap(src, 1280, Math.max(1, Math.round(src.getHeight() * k)), true) : src;
        }
        float f = 1f - Math.min(100, level) / 100f;
        int w = Math.round(64 + f * f * 520);
        int h = Math.max(1, Math.round(src.getHeight() * (w / (float) src.getWidth())));
        Bitmap small = Bitmap.createScaledBitmap(src, w, h, true).copy(Bitmap.Config.ARGB_8888, true);
        int[] px = new int[w * h];
        small.getPixels(px, 0, w, 0, 0, w, h);
        for (int pass = 0; pass < 3; pass++) {
            px = boxH(px, w, h, 2);
            px = boxV(px, w, h, 2);
        }
        small.setPixels(px, 0, w, 0, 0, w, h);
        return small;
    }

    private static int[] boxH(int[] in, int w, int h, int r) {
        int[] out = new int[in.length];
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                int rs = 0, gs = 0, bs = 0, n = 0;
                for (int k = -r; k <= r; k++) {
                    int xx = Math.max(0, Math.min(w - 1, x + k));
                    int c = in[y * w + xx];
                    rs += (c >> 16) & 255; gs += (c >> 8) & 255; bs += c & 255; n++;
                }
                out[y * w + x] = 0xFF000000 | ((rs / n) << 16) | ((gs / n) << 8) | (bs / n);
            }
        }
        return out;
    }

    private static int[] boxV(int[] in, int w, int h, int r) {
        int[] out = new int[in.length];
        for (int x = 0; x < w; x++) {
            for (int y = 0; y < h; y++) {
                int rs = 0, gs = 0, bs = 0, n = 0;
                for (int k = -r; k <= r; k++) {
                    int yy = Math.max(0, Math.min(h - 1, y + k));
                    int c = in[yy * w + x];
                    rs += (c >> 16) & 255; gs += (c >> 8) & 255; bs += c & 255; n++;
                }
                out[y * w + x] = 0xFF000000 | ((rs / n) << 16) | ((gs / n) << 8) | (bs / n);
            }
        }
        return out;
    }

    @Override
    protected void onDraw(Canvas c) {
        int w = getWidth(), h = getHeight();
        c.drawColor(base);
        if (blurred != null) {
            long t = SystemClock.uptimeMillis();
            double ph = (t % 24000) / 24000.0 * Math.PI * 2;
            float zoom = 1.12f + 0.08f * (float) (0.5 - 0.5 * Math.cos(ph));
            float s = Math.max(w / (float) blurred.getWidth(), h / (float) blurred.getHeight()) * zoom;
            float bw = blurred.getWidth() * s, bh = blurred.getHeight() * s;
            float left = (w - bw) / 2f, top = (h - bh) * 0.30f;
            dst.set(left, top, left + bw, top + bh);
            c.drawBitmap(blurred, null, dst, paint);
            // nền thở rất chậm: vẽ lại ~10 khung/giây là đủ mượt
            if (isShown()) postInvalidateDelayed(100);
        }
        c.drawColor(overlay);
    }
}

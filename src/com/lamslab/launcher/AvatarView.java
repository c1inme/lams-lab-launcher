package com.lamslab.launcher;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapShader;
import android.graphics.BlurMaskFilter;
import android.graphics.Canvas;
import android.graphics.DashPathEffect;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Shader;
import android.os.SystemClock;
import android.view.View;

/** Ảnh tròn có quầng sáng "thở" và 2 vòng xoay ngược chiều. */
public class AvatarView extends View {
    private final Paint glow = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint ring1 = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint ring2 = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint photo = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final Paint prevPhoto = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final Paint border = new Paint(Paint.ANTI_ALIAS_FLAG);
    private Bitmap bitmap;
    private Bitmap prevBitmap;
    private long fadeStartMs;
    private int fadeDurationMs;
    private int accent, amber, bg;
    private final long start = SystemClock.uptimeMillis();
    private final Paint bubble = new Paint(Paint.ANTI_ALIAS_FLAG);
    private boolean beat;
    private float beatMix; // 0 → 1: chuyển mượt giữa bình thường và nhún theo nhạc

    /** Bật hiệu ứng "bong bóng nhún theo nhạc" (khi đang phát nhạc mà thẻ bên phải không ở mặt Nhạc). */
    public void setBeat(boolean b) {
        if (beat == b) return;
        beat = b;
        invalidate();
    }

    public AvatarView(Context c) {
        super(c);
        setLayerType(LAYER_TYPE_SOFTWARE, null); // cần cho BlurMaskFilter
        ring1.setStyle(Paint.Style.STROKE);
        ring1.setStrokeCap(Paint.Cap.ROUND);
        ring2.setStyle(Paint.Style.STROKE);
        ring2.setStrokeCap(Paint.Cap.ROUND);
    }

    public void setColors(int accent, int amber, int bg) {
        this.accent = accent; this.amber = amber; this.bg = bg;
        invalidate();
    }

    public void setBitmap(Bitmap b) {
        prevBitmap = null;
        prevPhoto.setShader(null);
        fadeDurationMs = 0;
        bitmap = b;
        updateShader();
        invalidate();
    }

    /** Đổi ảnh kèm chuyển mờ (crossfade) trong durationMs ms; nếu cùng ảnh hoặc chưa có ảnh cũ thì đổi ngay. */
    public void setBitmapCrossfade(Bitmap b, int durationMs) {
        if (b == bitmap) return;
        if (bitmap == null || durationMs <= 0) {
            setBitmap(b);
            return;
        }
        prevBitmap = bitmap;
        bitmap = b;
        fadeStartMs = SystemClock.uptimeMillis();
        fadeDurationMs = durationMs;
        updateShader();
        invalidate();
    }

    @Override
    protected void onSizeChanged(int w, int h, int ow, int oh) {
        super.onSizeChanged(w, h, ow, oh);
        float k = Math.min(w, h) / 280f;
        glow.setMaskFilter(new BlurMaskFilter(34 * k, BlurMaskFilter.Blur.NORMAL));
        ring1.setStrokeWidth(4 * k);
        ring1.setPathEffect(new DashPathEffect(new float[]{120 * k, 40 * k, 30 * k, 40 * k}, 0));
        ring2.setStrokeWidth(2 * k);
        ring2.setPathEffect(new DashPathEffect(new float[]{4 * k, 14 * k}, 0));
        updateShader();
    }

    private void updateShader() {
        updateShaderFor(bitmap, photo);
        updateShaderFor(prevBitmap, prevPhoto);
    }

    private void updateShaderFor(Bitmap bmp, Paint target) {
        int w = getWidth(), h = getHeight();
        if (bmp == null || w == 0) { target.setShader(null); return; }
        float k = Math.min(w, h) / 280f;
        float d = 216 * k; // đường kính ảnh
        float cx = w / 2f, cy = h / 2f;
        float scale = Math.max(d / bmp.getWidth(), d / bmp.getHeight());
        float bw = bmp.getWidth() * scale, bh = bmp.getHeight() * scale;
        Matrix m = new Matrix();
        m.setScale(scale, scale);
        // cắt vuông, lệch lên trên (28%) để lấy khuôn mặt
        m.postTranslate(cx - bw / 2f, cy - d / 2f - (bh - d) * 0.28f);
        BitmapShader s = new BitmapShader(bmp, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP);
        s.setLocalMatrix(m);
        target.setShader(s);
    }

    @Override
    protected void onDraw(Canvas c) {
        int w = getWidth(), h = getHeight();
        float k = Math.min(w, h) / 280f;
        float cx = w / 2f, cy = h / 2f;
        long t = SystemClock.uptimeMillis() - start;

        beatMix += ((beat ? 1f : 0f) - beatMix) * 0.08f;
        if (Math.abs(beatMix - (beat ? 1f : 0f)) < 0.01f) beatMix = beat ? 1f : 0f;

        // nhịp ~120 BPM: cú "kick" mỗi 500 ms + nhịp phụ lệch pha, giống vu-meter
        float bp = (t % 500) / 500f;
        float kick = (float) Math.exp(-bp * 5.5);
        float sub = (float) (0.5 + 0.5 * Math.sin(t / 1000.0 * Math.PI * 2 * 3.1));
        float lvl = beatMix * (0.75f * kick + 0.25f * sub);

        // quầng sáng thở (4 giây)
        double ph = (t % 4000) / 4000.0 * Math.PI * 2;
        float breathe = (float) (0.5 - 0.5 * Math.cos(ph));
        // Quầng sáng bằng RadialGradient tắt hẳn ở mép view (tránh dùng Blur vượt mép làm lộ khung vuông)
        float a = Math.min(1f, 0.55f + 0.35f * breathe * (1 - beatMix) + 0.4f * lvl);
        float edge = Math.min(w, h) / 2f;
        float inner = Math.min(0.93f, (108f * k) / edge + 0.04f * breathe * (1 - beatMix) + 0.05f * lvl);
        int ca = (Math.round(255 * a) << 24) | (accent & 0x00FFFFFF);
        int cm = (Math.round(110 * a) << 24) | (accent & 0x00FFFFFF);
        glow.setMaskFilter(null);
        glow.setShader(new android.graphics.RadialGradient(cx, cy, edge, new int[]{ca, ca, cm, accent & 0x00FFFFFF},
                new float[]{0f, inner * 0.9f, inner + (1f - inner) * 0.45f, 1f}, Shader.TileMode.CLAMP));
        c.drawCircle(cx, cy, edge, glow);
        glow.setShader(null);

        // bong bóng bay ra từ ảnh theo nhịp
        if (beatMix > 0.02f) {
            for (int i = 0; i < 10; i++) {
                long life = 1600;
                long tt = t + i * 160L;
                int gen = (int) (tt / life);
                float f = (tt % life) / (float) life;
                int hsh = (gen * 7919 + i * 104729) & 0x7fffffff;
                double ang = (hsh % 360) * Math.PI / 180.0;
                float r0 = 110 * k, r1 = 138 * k;
                float rr = r0 + (r1 - r0) * f;
                float br = (3.5f + (hsh % 5)) * k * (1f - 0.5f * f);
                bubble.setColor((i & 1) == 0 ? accent : amber);
                bubble.setAlpha((int) (230 * beatMix * (1f - f)));
                c.drawCircle(cx + (float) Math.cos(ang) * rr, cy + (float) Math.sin(ang) * rr, br, bubble);
            }
        }

        // vòng ngoài: 12s/vòng
        ring1.setColor(accent);
        c.save();
        c.rotate((t % 12000) / 12000f * 360f, cx, cy);
        c.drawCircle(cx, cy, 134 * k * (1f - 0.04f * beatMix + 0.04f * lvl), ring1);
        c.restore();

        // vòng trong ngược chiều: 20s/vòng
        ring2.setColor(amber);
        c.save();
        c.rotate(-(t % 20000) / 20000f * 360f, cx, cy);
        c.drawCircle(cx, cy, 124 * k * (1f + 0.03f * lvl), ring2);
        c.restore();

        // ảnh "nhún" nhẹ theo nhịp
        float ps = 1f + 0.035f * lvl;
        c.save();
        c.scale(ps, ps, cx, cy);
        border.setColor(bg);
        c.drawCircle(cx, cy, 112 * k, border);
        if (fadeDurationMs > 0 && prevPhoto.getShader() != null) {
            float f = (SystemClock.uptimeMillis() - fadeStartMs) / (float) fadeDurationMs;
            if (f >= 1f) {
                fadeDurationMs = 0;
                prevBitmap = null;
                prevPhoto.setShader(null);
                photo.setAlpha(255);
                if (photo.getShader() != null) c.drawCircle(cx, cy, 108 * k, photo);
            } else {
                if (f < 0f) f = 0f;
                float ease = f * f * (3f - 2f * f);
                prevPhoto.setAlpha(255);
                c.drawCircle(cx, cy, 108 * k, prevPhoto);
                if (photo.getShader() != null) {
                    photo.setAlpha(Math.round(255 * ease));
                    c.drawCircle(cx, cy, 108 * k, photo);
                    photo.setAlpha(255);
                }
            }
        } else if (photo.getShader() != null) {
            photo.setAlpha(255);
            c.drawCircle(cx, cy, 108 * k, photo);
        }
        c.restore();

        if (isShown()) postInvalidateDelayed(33); // ~30 khung/giây: đủ mượt, nhẹ cho box yếu
    }
}

package com.lamslab.launcher;

import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.drawable.Drawable;

/** Nền carbon: gradient #1B1F26 → #0A0C0F + lưới caro 6px rất nhẹ, bo góc. */
public class CarbonDrawable extends Drawable {
    private static final int CELL = 6;
    private final Paint bg = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint weave = new Paint();
    private final Path clip = new Path();
    private final RectF rf = new RectF();
    private final float radius;
    private int alpha = 255;
    private static android.graphics.BitmapShader tileShader;

    private static synchronized android.graphics.BitmapShader tile() {
        if (tileShader == null) {
            android.graphics.Bitmap bm = android.graphics.Bitmap.createBitmap(CELL * 2, CELL * 2, android.graphics.Bitmap.Config.ARGB_8888);
            Canvas t = new Canvas(bm);
            Paint p = new Paint();
            for (int r = 0; r < 2; r++) for (int cc = 0; cc < 2; cc++) {
                p.setColor(((r + cc) & 1) == 0 ? 0x0CFFFFFF : 0x14000000);
                t.drawRect(cc * CELL, r * CELL, (cc + 1) * CELL, (r + 1) * CELL, p);
            }
            tileShader = new android.graphics.BitmapShader(bm, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT);
        }
        return tileShader;
    }

    public CarbonDrawable(float radiusPx) { radius = radiusPx; }

    @Override
    protected void onBoundsChange(Rect b) {
        bg.setShader(new LinearGradient(b.left, b.top, b.right, b.bottom, 0xFF1B1F26, 0xFF0A0C0F, Shader.TileMode.CLAMP));
        rf.set(b);
        clip.reset();
        clip.addRoundRect(rf, radius, radius, Path.Direction.CW);
    }

    @Override
    public void draw(Canvas c) {
        Rect b = getBounds();
        if (b.isEmpty()) return;
        bg.setAlpha(alpha);
        c.drawRoundRect(rf, radius, radius, bg);
        int save = c.save();
        c.clipPath(clip);
        // 2.1.75: caro vẽ 1 lần vào tile 12x12 (2x2 ô) rồi lặp bằng BitmapShader – thay ~36k drawRect/lần
        weave.setShader(tile());
        c.translate(b.left, b.top);
        c.drawRect(0, 0, b.width(), b.height(), weave);
        c.restoreToCount(save);
    }

    @Override public void setAlpha(int a) { alpha = a; invalidateSelf(); }
    @Override public void setColorFilter(ColorFilter f) { bg.setColorFilter(f); }
    @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
}

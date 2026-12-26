package com.lamslab.launcher;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.view.View;

/** Nút tròn trắng hiện logo công ty: ảnh logo do người dùng chọn, hoặc chữ viết tắt trên các ô màu nghiêng. */
public class LogoBadge extends View {
    private static final int[] TILE = {0xFF1F5FAD, 0xFFF37021, 0xFF2BAA4A, 0xFF8B5CF6};
    private final Paint bg = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint tile = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint txt = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint img = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private Bitmap logo;
    private String abbr = "";

    public LogoBadge(Context c) {
        super(c);
        bg.setColor(0xFFFFFFFF);
        txt.setColor(0xFFFFFFFF);
        txt.setTextAlign(Paint.Align.CENTER);
    }

    public void set(Bitmap logo, String abbr, Typeface bold) {
        this.logo = logo;
        this.abbr = abbr == null ? "" : abbr.trim().toUpperCase();
        if (this.abbr.length() > 4) this.abbr = this.abbr.substring(0, 4);
        txt.setTypeface(bold);
        invalidate();
    }

    @Override
    protected void onDraw(Canvas c) {
        float w = getWidth(), h = getHeight(), r = Math.min(w, h) / 2f, cx = w / 2f, cy = h / 2f;
        c.drawCircle(cx, cy, r, bg);
        if (logo != null) {
            float box = r * 1.58f;   // logo ngang (≈1,6:1) vẫn nằm gọn trong hình tròn
            float s = Math.min(box / logo.getWidth(), box / logo.getHeight());
            float lw = logo.getWidth() * s, lh = logo.getHeight() * s;
            c.drawBitmap(logo, null, new RectF(cx - lw / 2, cy - lh / 2, cx + lw / 2, cy + lh / 2), img);
            return;
        }
        int n = Math.max(1, abbr.length());
        float tw = r * (n <= 3 ? 0.50f : 0.40f), th = r * 0.78f, gap = r * 0.05f, skew = tw * 0.22f;
        float total = n * tw + (n - 1) * gap;
        float x0 = cx - total / 2f;
        txt.setTextSize(th * 0.78f);
        for (int i = 0; i < n; i++) {
            float l = x0 + i * (tw + gap), t = cy - th / 2f, b = cy + th / 2f;
            Path p = new Path();
            p.moveTo(l + skew, t);
            p.lineTo(l + tw + skew, t);
            p.lineTo(l + tw - skew, b);
            p.lineTo(l - skew, b);
            p.close();
            tile.setColor(TILE[i % TILE.length]);
            c.drawPath(p, tile);
            if (abbr.length() > i) c.drawText(abbr.substring(i, i + 1), l + tw / 2f, cy + th * 0.28f, txt);
        }
    }
}

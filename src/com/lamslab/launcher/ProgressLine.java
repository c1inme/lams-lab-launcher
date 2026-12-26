package com.lamslab.launcher;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.view.View;

/** Thanh tiến trình bài hát. */
public class ProgressLine extends View {
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF r = new RectF();
    private int track, fill;
    private float value;

    public ProgressLine(Context c) { super(c); }

    public void setColors(int track, int fill) { this.track = track; this.fill = fill; invalidate(); }

    public void setValue(float v) {
        v = Math.max(0f, Math.min(1f, v));
        if (Math.abs(v - value) > 0.0005f) { value = v; invalidate(); }
    }

    @Override
    protected void onDraw(Canvas c) {
        float h = getHeight(), w = getWidth();
        p.setColor(track);
        r.set(0, 0, w, h);
        c.drawRoundRect(r, h / 2, h / 2, p);
        if (value > 0) {
            p.setColor(fill);
            r.set(0, 0, Math.max(h, w * value), h);
            c.drawRoundRect(r, h / 2, h / 2, p);
        }
    }
}

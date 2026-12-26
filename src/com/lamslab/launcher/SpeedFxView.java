package com.lamslab.launcher;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.view.View;

/** Hiệu ứng ô tốc độ: viền phát sáng nhấp nháy + sóng tròn lan ra (vàng = sắp tới biển/camera, đỏ = đang quá tốc độ). */
public class SpeedFxView extends View {
    static final int NONE = 0, APPROACH = 1, OVER = 2;
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF r = new RectF();
    private int mode = NONE;
    private float cx = -1, cy = -1;
    private long start;

    public SpeedFxView(Context c) {
        super(c);
        p.setStyle(Paint.Style.STROKE);
    }

    void setMode(int m) {
        if (m == mode) return;
        mode = m;
        start = System.currentTimeMillis();
        invalidate();
    }

    /** Tâm sóng (thường là tâm biển giới hạn). */
    void setCenter(float x, float y) { cx = x; cy = y; }

    @Override
    protected void onDraw(Canvas c) {
        if (mode == NONE) return;
        float t = (System.currentTimeMillis() - start) / 1000f;
        int color = mode == OVER ? 0xFFFFFFFF : 0xFFF5A524;
        float period = mode == OVER ? 0.9f : 1.6f;
        // viền nhấp nháy
        float pulse = 0.5f + 0.5f * (float) Math.sin(t * Math.PI * 2 / period);
        p.setColor(color);
        p.setAlpha((int) (90 + 165 * pulse));
        p.setStrokeWidth(4 + 4 * pulse);
        float in = p.getStrokeWidth() / 2 + 1;
        r.set(in, in, getWidth() - in, getHeight() - in);
        c.drawRoundRect(r, HomeActivity.CARD_R, HomeActivity.CARD_R, p);
        // sóng lan
        float x = cx >= 0 ? cx : getWidth() * 0.75f, y = cy >= 0 ? cy : getHeight() / 2f;
        float maxR = Math.max(getWidth(), getHeight()) * 0.75f;
        p.setStrokeWidth(3);
        for (int i = 0; i < 3; i++) {
            float k = ((t / period) + i / 3f) % 1f;
            p.setAlpha((int) (150 * (1 - k)));
            c.drawCircle(x, y, 40 + k * maxR, p);
        }
        postInvalidateOnAnimation();
    }
}

package com.lamslab.launcher;

import android.content.Context;
import android.graphics.BlurMaskFilter;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.os.SystemClock;
import android.view.View;

/** Dải 10 đèn báo sang số: 3 xanh, 3 vàng, 4 đỏ; vượt redline nhấp nháy đỏ. */
public class ShiftLightView extends View {
    private static final int N = 10;
    private static final int GREEN = 0xFF2FD37A, YELLOW = 0xFFFFC233, RED = 0xFFFF3B3B, OFF = 0xFF252B34;
    private static final float[] TH = {0.55f, 0.60f, 0.65f, 0.70f, 0.75f, 0.80f, 0.85f, 0.90f, 0.95f, 1.0f};
    private final Paint on = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint glow = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint off = new Paint(Paint.ANTI_ALIAS_FLAG);
    private double rpm;
    private int redline = (int) CarProfile.get().car("redline_rpm", 6500.0);   // 2.3.24: mặc định theo hồ sơ xe
    private float glowRadius = -1;

    public ShiftLightView(Context c) {
        super(c);
        setLayerType(LAYER_TYPE_SOFTWARE, null);
        off.setColor(OFF);
    }

    public void setRpm(double r) {
        if (Double.isNaN(r) || r < 0) r = 0;
        if (r == rpm) return;
        rpm = r;
        invalidate();
    }

    public void setRedline(int r) { if (r > 0) { redline = r; invalidate(); } }

    private static int colorOf(int i) { return i < 3 ? GREEN : (i < 6 ? YELLOW : RED); }

    @Override
    protected void onDraw(Canvas c) {
        int w = getWidth(), h = getHeight();
        if (w <= 0 || h <= 0) return;
        float cell = w / (float) N;
        float r = Math.min(cell * 0.38f, h * 0.42f);
        float cy = h / 2f;
        if (glowRadius != r) {
            glowRadius = r;
            glow.setMaskFilter(new BlurMaskFilter(Math.max(2f, r * 0.8f), BlurMaskFilter.Blur.NORMAL));
        }
        double frac = rpm / redline;
        boolean over = frac >= 1.0;
        boolean blinkOn = (SystemClock.uptimeMillis() / 125) % 2 == 0;
        for (int i = 0; i < N; i++) {
            float cx = cell * (i + 0.5f);
            boolean lit = frac >= TH[i];
            if (over) {
                if (blinkOn) {
                    glow.setColor(RED); glow.setAlpha(200);
                    c.drawCircle(cx, cy, r * 1.25f, glow);
                    on.setColor(RED);
                    c.drawCircle(cx, cy, r, on);
                } else {
                    off.setColor(0xFF4A1A1A);
                    c.drawCircle(cx, cy, r, off);
                    off.setColor(OFF);
                }
            } else if (lit) {
                int col = colorOf(i);
                glow.setColor(col); glow.setAlpha(190);
                c.drawCircle(cx, cy, r * 1.25f, glow);
                on.setColor(col);
                c.drawCircle(cx, cy, r, on);
            } else {
                c.drawCircle(cx, cy, r, off);
            }
        }
        if (over) postInvalidateOnAnimation();
    }
}

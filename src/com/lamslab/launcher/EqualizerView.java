package com.lamslab.launcher;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.os.SystemClock;
import android.view.View;

/** 32 cột sóng nhạc nhún theo nhịp; chậm lại và hạ xuống khi tạm dừng. */
public class EqualizerView extends View {
    private static final int N = 32;
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF r = new RectF();
    private final float[] dur = new float[N], phase = new float[N], peak = new float[N];
    private final float[] cur = new float[N];
    private int accent, amber;
    private boolean playing = true;
    private long last;

    public EqualizerView(Context c) {
        super(c);
        for (int i = 0; i < N; i++) {
            dur[i] = 0.55f + ((i * 37) % 11) / 14f;
            phase[i] = ((i * 53) % 17) / 17f;
            peak[i] = 0.4f + ((i * 29) % 7) * 0.1f;
            cur[i] = 0.2f;
        }
    }

    public void setColors(int accent, int amber) { this.accent = accent; this.amber = amber; invalidate(); }

    public void setPlaying(boolean pl) {
        if (playing != pl) { playing = pl; invalidate(); }
    }

    @Override
    protected void onDraw(Canvas c) {
        long now = SystemClock.uptimeMillis();
        float dt = last == 0 ? 0.016f : Math.min(0.1f, (now - last) / 1000f);
        last = now;
        float sec = now / 1000f;
        int w = getWidth(), h = getHeight();
        float bw = 12f * Math.max(0.6f, Math.min(1.4f, w / 632f));
        float gap = (w - N * bw) / (N - 1);
        boolean moving = false;
        for (int i = 0; i < N; i++) {
            float target;
            if (playing) {
                double x = (sec / dur[i] + phase[i]) * Math.PI * 2;
                target = 0.15f + 0.85f * (float) (0.5 - 0.5 * Math.cos(x));
            } else {
                target = 0.12f;
            }
            cur[i] += (target - cur[i]) * Math.min(1f, dt * 14f);
            if (Math.abs(target - cur[i]) > 0.002f) moving = true;
            float bh = Math.max(bw, h * peak[i] * cur[i]);
            float x0 = i * (bw + gap);
            r.set(x0, h - bh, x0 + bw, h);
            p.setColor(i % 5 == 2 ? amber : accent);
            c.drawRoundRect(r, bw / 2, bw / 2, p);
        }
        if ((playing || moving) && isShown()) postInvalidateOnAnimation();
        else last = 0;
    }
}

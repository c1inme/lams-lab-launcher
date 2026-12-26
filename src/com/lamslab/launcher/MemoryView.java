package com.lamslab.launcher;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.PorterDuff;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;
import android.view.MotionEvent;
import android.view.View;

import java.util.Random;

/** Trò lật thẻ tìm cặp 4×4 (8 cặp hình). */
public class MemoryView extends View {
    interface Listener { void onMove(int moves, int pairs, boolean won); }

    private static final int[] ICONS = {R.drawable.ic_heart, R.drawable.ic_sun, R.drawable.ic_moon, R.drawable.ic_music,
            R.drawable.ic_house, R.drawable.ic_car, R.drawable.ic_phone, R.drawable.ic_cloud};
    private static final int[] COLORS = {0xFFE5484D, 0xFFF5A524, 0xFF8B7CF6, 0xFF3DA9FC,
            0xFF2DD4BF, 0xFF0F7B6C, 0xFF22A06B, 0xFF6B8AFD};

    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint txt = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF r = new RectF();
    private final Drawable[] icons = new Drawable[8];
    private final int[] cards = new int[16];
    private final boolean[] open = new boolean[16], done = new boolean[16];
    private int first = -1, second = -1, moves, pairs;
    private int backColor = 0xFF3DA9FC, faceColor = 0xFFF2F5F8, onBack = 0xFF06121C;
    private boolean busy;
    private Listener listener;
    private final Random rnd = new Random();

    public MemoryView(Context c) {
        super(c);
        for (int i = 0; i < 8; i++) {
            icons[i] = c.getResources().getDrawable(ICONS[i]).mutate();
            icons[i].setColorFilter(COLORS[i], PorterDuff.Mode.SRC_IN);
        }
        txt.setTextAlign(Paint.Align.CENTER);
        txt.setFakeBoldText(true);
        newGame();
    }

    void setListener(Listener l) { listener = l; }

    void setColors(int back, int onBack, int face) {
        backColor = back; this.onBack = onBack; faceColor = face; invalidate();
    }

    void newGame() {
        for (int i = 0; i < 16; i++) { cards[i] = i / 2; open[i] = false; done[i] = false; }
        for (int i = 15; i > 0; i--) { int j = rnd.nextInt(i + 1); int t = cards[i]; cards[i] = cards[j]; cards[j] = t; }
        first = second = -1;
        moves = pairs = 0;
        busy = false;
        if (listener != null) listener.onMove(0, 0, false);
        invalidate();
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        if (e.getActionMasked() == MotionEvent.ACTION_DOWN) return true;
        if (e.getActionMasked() != MotionEvent.ACTION_UP || busy) return true;
        float s = Math.min(getWidth(), getHeight());
        float ox = (getWidth() - s) / 2f, oy = (getHeight() - s) / 2f;
        int c = (int) ((e.getX() - ox) / (s / 4)), rr = (int) ((e.getY() - oy) / (s / 4));
        if (c < 0 || rr < 0 || c > 3 || rr > 3) return true;
        final int i = rr * 4 + c;
        if (open[i] || done[i]) return true;
        open[i] = true;
        if (first < 0) {
            first = i;
        } else {
            second = i;
            moves++;
            if (cards[first] == cards[second]) {
                done[first] = done[second] = true;
                pairs++;
                first = second = -1;
            } else {
                busy = true;
                postDelayed(new Runnable() {
                    public void run() {
                        open[first] = open[second] = false;
                        first = second = -1;
                        busy = false;
                        invalidate();
                    }
                }, 800);
            }
            if (listener != null) listener.onMove(moves, pairs, pairs == 8);
        }
        invalidate();
        return true;
    }

    @Override
    protected void onDraw(Canvas canvas) {
        float s = Math.min(getWidth(), getHeight());
        float ox = (getWidth() - s) / 2f, oy = (getHeight() - s) / 2f;
        float cell = s / 4, gap = 8;
        txt.setTextSize(cell * 0.38f);
        for (int i = 0; i < 16; i++) {
            float x = ox + (i % 4) * cell, y = oy + (i / 4) * cell;
            r.set(x + gap, y + gap, x + cell - gap, y + cell - gap);
            if (open[i] || done[i]) {
                p.setColor(faceColor);
                p.setAlpha(done[i] ? 150 : 255);
                canvas.drawRoundRect(r, 18, 18, p);
                Drawable d = icons[cards[i]];
                int pad = (int) (cell * 0.25f);
                d.setBounds((int) r.left + pad, (int) r.top + pad, (int) r.right - pad, (int) r.bottom - pad);
                d.setAlpha(done[i] ? 150 : 255);
                d.draw(canvas);
            } else {
                p.setColor(backColor);
                p.setAlpha(255);
                canvas.drawRoundRect(r, 18, 18, p);
                txt.setColor(onBack);
                canvas.drawText("L", r.centerX(), r.centerY() - (txt.descent() + txt.ascent()) / 2, txt);
            }
        }
    }
}

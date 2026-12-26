package com.lamslab.launcher;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.os.SystemClock;
import android.view.MotionEvent;
import android.view.View;

import java.util.Random;

/** Đếm số cho bé (2.1.7): đếm đồ vật rồi chọn số đúng; chạm từng món để máy đếm cùng bé. */
public class CountView extends View {
    interface Listener { void onScore(int stars); }

    private static final String[] ITEMS = {"🍎", "🍌", "🍓", "🐟", "🐥", "⭐", "🚗", "🎈", "🐞", "🌸", "🍉", "🦆"};
    private static final String[] NAMES = {"quả táo", "quả chuối", "quả dâu", "con cá", "chú gà con", "ngôi sao", "chiếc xe", "quả bóng bay", "con bọ rùa", "bông hoa", "miếng dưa hấu", "con vịt"};

    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint txt = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF rf = new RectF();
    private final Random rnd = new Random();
    private final float[] ix = new float[12], iy = new float[12];
    private final int[] tapOrder = new int[12];
    private final int[] choices = new int[3];
    private final boolean[] wrong = new boolean[3];
    private int max = 5, n, item, tapped, stars;
    private long solvedAt, shakeAt;
    private int shakeIdx = -1;
    private int bg = 0xFFFFF8E7, accent = 0xFF7950F2;
    private Listener listener;
    private KidVoice voice;
    private final Typeface bold;

    public CountView(Context c, Typeface bold) {
        super(c);
        this.bold = bold;
        txt.setTextAlign(Paint.Align.CENTER);
    }

    void setListener(Listener l) { listener = l; }
    void setVoice(KidVoice v) { voice = v; }
    void setColors(int bg, int accent) { this.bg = bg; this.accent = accent; }
    void setMax(int m) { max = m; next(); }
    int max() { return max; }

    void next() {
        n = 1 + rnd.nextInt(max);
        item = rnd.nextInt(ITEMS.length);
        tapped = 0; solvedAt = 0; shakeIdx = -1;
        for (int i = 0; i < 12; i++) tapOrder[i] = 0;
        int pos = rnd.nextInt(3);
        choices[pos] = n;
        java.util.HashSet<Integer> used = new java.util.HashSet<Integer>();
        used.add(n);
        for (int k = 0; k < 3; k++) {
            wrong[k] = false;
            if (k == pos) continue;
            int v;
            do { v = 1 + rnd.nextInt(Math.max(max, 5)); } while (used.contains(v));
            used.add(v);
            choices[k] = v;
        }
        layoutItems();
        if (voice != null) voice.say("Có mấy " + NAMES[item] + "?");
        invalidate();
    }

    private float areaW() { return getWidth() * 0.66f; }

    private void layoutItems() {
        float w = areaW(), h = getHeight();
        if (w <= 0 || h <= 0) return;
        int cols = n <= 4 ? 2 : n <= 9 ? 3 : 4;
        int rows = (n + cols - 1) / cols;
        float cw = (w - 60) / cols, ch = (h - 150) / rows;
        for (int i = 0; i < n; i++) {
            int r = i / cols, cc = i % cols;
            ix[i] = 30 + cw * (cc + 0.5f) + (rnd.nextFloat() - 0.5f) * cw * 0.3f;
            iy[i] = 120 + ch * (r + 0.5f) + (rnd.nextFloat() - 0.5f) * ch * 0.25f;
        }
    }

    @Override
    protected void onSizeChanged(int w, int h, int ow, int oh) { super.onSizeChanged(w, h, ow, oh); if (n == 0) next(); else layoutItems(); }

    @Override
    protected void onDraw(Canvas c) {
        int w = getWidth(), h = getHeight();
        long now = SystemClock.uptimeMillis();
        rf.set(0, 0, w, h);
        p.setColor(bg);
        c.drawRoundRect(rf, HomeActivity.CARD_R, HomeActivity.CARD_R, p);
        txt.setTypeface(bold);
        txt.setTextSize(34);
        txt.setColor(0xFF2B3A55);
        c.drawText("Có mấy " + NAMES[item] + "?", areaW() / 2f, 64, txt);
        txt.setTextAlign(Paint.Align.LEFT);
        txt.setTextSize(28);
        c.drawText("⭐ " + stars, 24, h - 24, txt);
        txt.setTextAlign(Paint.Align.CENTER);
        boolean ok = solvedAt > 0;
        float isz = Math.min(110, Math.min(areaW() / 3.2f, (h - 150) / (float) ((n + 2) / 3) * 0.75f));
        for (int i = 0; i < n; i++) {
            float bounce = ok ? (float) Math.abs(Math.sin((now - solvedAt) / 120.0 + i)) * 18 : 0;
            txt.setTextSize(isz);
            c.drawText(ITEMS[item], ix[i], iy[i] + isz * 0.36f - bounce, txt);
            if (tapOrder[i] > 0) {
                p.setColor(accent);
                c.drawCircle(ix[i] + isz * 0.45f, iy[i] - isz * 0.45f, 22, p);
                txt.setTextSize(26);
                txt.setColor(0xFFFFFFFF);
                c.drawText(String.valueOf(tapOrder[i]), ix[i] + isz * 0.45f, iy[i] - isz * 0.45f + 9, txt);
                txt.setColor(0xFF2B3A55);
            }
        }
        // 3 nút số
        float bx = areaW() + (w - areaW()) / 2f, br = Math.min((w - areaW()) * 0.32f, h / 7.5f);
        for (int k = 0; k < 3; k++) {
            float by = h * (0.2f + k * 0.3f);
            float dx = 0;
            if (k == shakeIdx && now - shakeAt < 400) { dx = (float) Math.sin((now - shakeAt) / 25.0) * 10; }
            boolean right = ok && choices[k] == n;
            p.setColor(wrong[k] ? 0xFFCED4DA : right ? 0xFF40C057 : accent);
            c.drawCircle(bx + dx, by, br, p);
            txt.setTextSize(br * 1.05f);
            txt.setColor(0xFFFFFFFF);
            c.drawText(String.valueOf(choices[k]), bx + dx, by + br * 0.37f, txt);
            txt.setColor(0xFF2B3A55);
        }
        if (ok) {
            txt.setTextSize(44);
            txt.setColor(0xFF2F9E44);
            c.drawText("Đúng rồi! 🎉", areaW() / 2f, h - 30, txt);
            txt.setColor(0xFF2B3A55);
            if (now - solvedAt > 1800) { next(); return; }
        }
        if (ok || (shakeIdx >= 0 && now - shakeAt < 400)) postInvalidateOnAnimation();
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        if (e.getActionMasked() != MotionEvent.ACTION_DOWN || solvedAt > 0) return true;
        float x = e.getX(), y = e.getY();
        int w = getWidth(), h = getHeight();
        if (x < areaW()) {
            float isz = Math.min(110, areaW() / 3.2f);
            for (int i = 0; i < n; i++) {
                if (Math.abs(x - ix[i]) < isz * 0.6f && Math.abs(y - iy[i]) < isz * 0.6f && tapOrder[i] == 0) {
                    tapOrder[i] = ++tapped;
                    if (voice != null) voice.say(String.valueOf(tapped));
                    invalidate();
                    break;
                }
            }
            return true;
        }
        float bx = areaW() + (w - areaW()) / 2f, br = Math.min((w - areaW()) * 0.32f, h / 7.5f);
        for (int k = 0; k < 3; k++) {
            float by = h * (0.2f + k * 0.3f);
            if ((x - bx) * (x - bx) + (y - by) * (y - by) <= br * br * 1.4f && !wrong[k]) {
                if (choices[k] == n) {
                    solvedAt = SystemClock.uptimeMillis();
                    stars++;
                    if (listener != null) listener.onScore(stars);
                    if (voice != null) voice.say("Đúng rồi! Có " + n + " " + NAMES[item]);
                } else {
                    wrong[k] = true; shakeIdx = k; shakeAt = SystemClock.uptimeMillis();
                    if (voice != null) voice.say("Chưa đúng, bé đếm lại nhé");
                }
                invalidate();
                break;
            }
        }
        return true;
    }
}

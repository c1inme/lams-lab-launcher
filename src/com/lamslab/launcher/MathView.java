package com.lamslab.launcher;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.os.SystemClock;
import android.view.MotionEvent;
import android.view.View;

import java.util.Random;

/** Tính nhanh (2.1.7, bé lớn): 60 giây trả lời càng nhiều phép tính càng tốt; bàn phím số to, gõ đúng là tự qua câu. */
public class MathView extends View {
    interface Listener { void onEnd(int score, int best); }

    static final String[] LEVELS = {"Cộng trừ", "Nhân chia", "Thử thách"};
    private static final long ROUND_MS = 60000;
    private static final String[] KEYS = {"7", "8", "9", "4", "5", "6", "1", "2", "3", "⌫", "0", "↻"};

    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint txt = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF rf = new RectF();
    private final Random rnd = new Random();
    private final SharedPreferences prefs;
    private final Typeface bold;
    private int level, score, combo, answer;
    private String question = "", typed = "";
    private long startAt, flashAt;
    private boolean flashOk;
    private int bg = 0xFFF3F0FF, accent = 0xFF7950F2, text = 0xFF2B3A55, key = 0xFFFFFFFF;
    private Listener listener;

    public MathView(Context c, SharedPreferences prefs, Typeface bold) {
        super(c);
        this.prefs = prefs;
        this.bold = bold;
        txt.setTextAlign(Paint.Align.CENTER);
        txt.setTypeface(bold);
        level = prefs.getInt("math_level", 0);
    }

    void setListener(Listener l) { listener = l; }
    void setColors(int bg, int accent, int text, int key) { this.bg = bg; this.accent = accent; this.text = text; this.key = key; }
    void setLevel(int l) { level = l; prefs.edit().putInt("math_level", l).apply(); startAt = 0; invalidate(); }
    int level() { return level; }
    int best() { return prefs.getInt("math_best_" + level, 0); }

    private void newQuestion() {
        int a, b;
        switch (level) {
            case 0:
                if (rnd.nextBoolean()) { a = 5 + rnd.nextInt(90); b = 2 + rnd.nextInt(99 - a + 1); question = a + " + " + b; answer = a + b; }
                else { a = 10 + rnd.nextInt(90); b = 1 + rnd.nextInt(a); question = a + " − " + b; answer = a - b; }
                break;
            case 1:
                a = 2 + rnd.nextInt(8); b = 2 + rnd.nextInt(8);
                if (rnd.nextBoolean()) { question = a + " × " + b; answer = a * b; }
                else { question = (a * b) + " : " + a; answer = b; }
                break;
            default:
                a = 2 + rnd.nextInt(11); b = 2 + rnd.nextInt(11);
                int c = 1 + rnd.nextInt(30);
                int t = rnd.nextInt(3);
                if (t == 0) { question = a + " × " + b + " + " + c; answer = a * b + c; }
                else if (t == 1 && a * b > c) { question = a + " × " + b + " − " + c; answer = a * b - c; }
                else { int d = 2 + rnd.nextInt(9); question = "(" + (a * d) + " : " + d + ") × " + b; answer = a * b; }
        }
        typed = "";
    }

    private boolean running() { return startAt > 0 && SystemClock.uptimeMillis() - startAt < ROUND_MS; }

    private void start() { score = 0; combo = 0; startAt = SystemClock.uptimeMillis(); newQuestion(); invalidate(); }

    @Override
    protected void onDraw(Canvas c) {
        int w = getWidth(), h = getHeight();
        long now = SystemClock.uptimeMillis();
        rf.set(0, 0, w, h);
        p.setColor(bg);
        c.drawRoundRect(rf, HomeActivity.CARD_R, HomeActivity.CARD_R, p);
        float leftW = w * 0.55f;
        if (startAt == 0 || !running()) {
            boolean ended = startAt > 0;
            if (ended) { startAt = -1; }
            txt.setColor(text);
            txt.setTextSize(46);
            c.drawText(startAt == -1 ? "Hết giờ! Đúng " + score + " câu" : LEVELS[level] + " · 60 giây", w / 2f, h * 0.36f, txt);
            txt.setTextSize(26);
            txt.setColor(0xFF868E96);
            c.drawText("Kỷ lục: " + best() + " câu", w / 2f, h * 0.36f + 48, txt);
            p.setColor(accent);
            rf.set(w / 2f - 170, h * 0.58f, w / 2f + 170, h * 0.58f + 92);
            c.drawRoundRect(rf, 46, 46, p);
            txt.setColor(0xFFFFFFFF);
            txt.setTextSize(34);
            c.drawText(startAt == -1 ? "Chơi lại" : "Bắt đầu", w / 2f, h * 0.58f + 58, txt);
            if (ended) {
                if (score > best()) prefs.edit().putInt("math_best_" + level, score).apply();
                if (listener != null) listener.onEnd(score, best());
            }
            return;
        }
        // thanh thời gian
        float left = 1f - (now - startAt) / (float) ROUND_MS;
        p.setColor(0x22000000);
        rf.set(24, 22, leftW - 24, 34);
        c.drawRoundRect(rf, 6, 6, p);
        p.setColor(left < 0.2f ? 0xFFE03131 : accent);
        rf.set(24, 22, 24 + (leftW - 48) * left, 34);
        c.drawRoundRect(rf, 6, 6, p);
        txt.setColor(text);
        txt.setTextSize(26);
        txt.setTextAlign(Paint.Align.LEFT);
        c.drawText("Đúng " + score + (combo >= 3 ? "  🔥" + combo : ""), 24, 78, txt);
        txt.setTextAlign(Paint.Align.CENTER);
        txt.setTextSize(Math.min(84, leftW / (question.length() * 0.62f)));
        c.drawText(question + " =", leftW / 2f, h * 0.48f, txt);
        // ô trả lời
        boolean flash = now - flashAt < 350;
        p.setColor(flash ? (flashOk ? 0xFF51CF66 : 0xFFFF6B6B) : key);
        rf.set(leftW * 0.2f, h * 0.58f, leftW * 0.8f, h * 0.58f + 110);
        c.drawRoundRect(rf, 22, 22, p);
        txt.setTextSize(72);
        txt.setColor(text);
        c.drawText(typed.length() > 0 ? typed : "?", leftW / 2f, h * 0.58f + 82, txt);
        // bàn phím 4×3
        float kx = leftW, kw = (w - leftW - 24) / 3f, kh = (h - 40) / 4f;
        for (int i = 0; i < KEYS.length; i++) {
            float x0 = kx + (i % 3) * kw, y0 = 20 + (i / 3) * kh;
            rf.set(x0 + 6, y0 + 6, x0 + kw - 6, y0 + kh - 6);
            p.setColor(i == 9 || i == 11 ? 0x22000000 : key);
            c.drawRoundRect(rf, 18, 18, p);
            txt.setTextSize(Math.min(kh * 0.5f, 48));
            c.drawText(KEYS[i], x0 + kw / 2f, y0 + kh / 2f + txt.getTextSize() * 0.36f, txt);
        }
        postInvalidateDelayed(flash ? 16 : 100);
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        if (e.getActionMasked() != MotionEvent.ACTION_DOWN) return true;
        float x = e.getX(), y = e.getY();
        int w = getWidth(), h = getHeight();
        if (!running()) {
            if (Math.abs(x - w / 2f) < 190 && y > h * 0.55f && y < h * 0.58f + 110) start();
            return true;
        }
        float leftW = w * 0.55f, kw = (w - leftW - 24) / 3f, kh = (h - 40) / 4f;
        if (x < leftW || y < 20) return true;
        int col = (int) ((x - leftW) / kw), row = (int) ((y - 20) / kh);
        if (col > 2 || row > 3) return true;
        String k = KEYS[row * 3 + col];
        if (k.equals("⌫")) { if (typed.length() > 0) typed = typed.substring(0, typed.length() - 1); }
        else if (k.equals("↻")) { combo = 0; newQuestion(); }
        else if (typed.length() < 4) {
            typed += k;
            String ans = String.valueOf(answer);
            if (typed.equals(ans)) { score++; combo++; flashOk = true; flashAt = SystemClock.uptimeMillis(); newQuestion(); }
            else if (typed.length() >= ans.length()) { combo = 0; flashOk = false; flashAt = SystemClock.uptimeMillis(); typed = ""; }
        }
        invalidate();
        return true;
    }
}

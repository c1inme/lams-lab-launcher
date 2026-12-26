package com.lamslab.launcher;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.media.AudioManager;
import android.media.ToneGenerator;
import android.os.SystemClock;
import android.view.MotionEvent;
import android.view.View;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/** Bóng bay cho bé (2.1.7): bóng bay lên, chạm để nổ; bóng có màu / số / chữ cái / con vật, đọc to khi nổ. */
public class BalloonView extends View {
    interface Listener { void onPop(int score); }

    static final int MODE_COLOR = 0, MODE_NUMBER = 1, MODE_LETTER = 2, MODE_ANIMAL = 3;
    private static final int[] COLORS = {0xFFFF5A6E, 0xFFFFA62B, 0xFFFFD43B, 0xFF51CF66, 0xFF339AF0, 0xFF845EF7, 0xFFF06595, 0xFF20C997};
    private static final String[] COLOR_NAMES = {"màu đỏ", "màu cam", "màu vàng", "màu xanh lá", "màu xanh dương", "màu tím", "màu hồng", "màu xanh ngọc"};
    private static final String LETTERS = "ABCDEGHIKLMNOPQRSTUVXY";
    private static final String[] ANIMALS = {"🐶", "🐱", "🐰", "🐻", "🐼", "🐸", "🐵", "🦁", "🐷", "🐮", "🐔", "🐘", "🦒", "🐢", "🐠", "🦋"};
    private static final String[] ANIMAL_NAMES = {"con chó", "con mèo", "con thỏ", "con gấu", "gấu trúc", "con ếch", "con khỉ", "sư tử", "con heo", "con bò", "con gà", "con voi", "hươu cao cổ", "con rùa", "con cá", "con bướm"};

    private static final class Balloon {
        float x, y, r, vy, phase; int color; String label, spoken; boolean star;
    }
    private static final class Bit { float x, y, vx, vy, life; int color; }

    private final List<Balloon> balloons = new ArrayList<Balloon>();
    private final List<Bit> bits = new ArrayList<Bit>();
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint txt = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint line = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();
    private final RectF rf = new RectF();
    private final Random rnd = new Random();
    private int mode = MODE_ANIMAL, score, bg = 0xFFEAF6FF;
    private long last, nextSpawn;
    private boolean running = true;
    private Listener listener;
    private KidVoice voice;
    private ToneGenerator tone;

    public BalloonView(Context c, Typeface bold) {
        super(c);
        txt.setTextAlign(Paint.Align.CENTER);
        txt.setTypeface(bold);
        txt.setColor(Color.WHITE);
        line.setStyle(Paint.Style.STROKE);
        line.setStrokeWidth(2.5f);
        line.setColor(0x66000000);
    }

    void setListener(Listener l) { listener = l; }
    void setVoice(KidVoice v) { voice = v; }
    void setBg(int c) { bg = c; }
    void setMode(int m) { mode = m; balloons.clear(); bits.clear(); invalidate(); }
    int mode() { return mode; }
    void reset() { score = 0; balloons.clear(); bits.clear(); if (listener != null) listener.onPop(0); invalidate(); }
    void pause() { running = false; }
    void resume() { if (!running) { running = true; last = 0; invalidate(); } }

    private void spawn() {
        int w = getWidth(), h = getHeight();
        if (w == 0) return;
        Balloon b = new Balloon();
        b.r = Math.min(w, h) * (0.085f + rnd.nextFloat() * 0.03f);
        b.x = b.r + rnd.nextFloat() * (w - 2 * b.r);
        b.y = h + b.r * 1.3f;
        b.vy = h / (6.5f + rnd.nextFloat() * 3f);        // 6,5–9,5 giây đi hết màn
        b.phase = rnd.nextFloat() * 6.28f;
        int ci = rnd.nextInt(COLORS.length);
        b.color = COLORS[ci];
        b.star = rnd.nextInt(12) == 0;
        if (b.star) { b.color = 0xFFFFC21A; b.label = "⭐"; b.spoken = "Ngôi sao may mắn!"; }
        else if (mode == MODE_NUMBER) { int n = 1 + rnd.nextInt(10); b.label = String.valueOf(n); b.spoken = "Số " + n; }
        else if (mode == MODE_LETTER) { char ch = LETTERS.charAt(rnd.nextInt(LETTERS.length())); b.label = String.valueOf(ch); b.spoken = "Chữ " + ch; }
        else if (mode == MODE_ANIMAL) { int a = rnd.nextInt(ANIMALS.length); b.label = ANIMALS[a]; b.spoken = ANIMAL_NAMES[a]; }
        else { b.label = ""; b.spoken = COLOR_NAMES[ci]; }
        balloons.add(b);
    }

    @Override
    protected void onDraw(Canvas c) {
        int w = getWidth(), h = getHeight();
        long now = SystemClock.uptimeMillis();
        float dt = last == 0 ? 0 : Math.min(0.05f, (now - last) / 1000f);
        last = now;
        rf.set(0, 0, w, h);
        p.setShader(null);
        p.setColor(bg);
        c.drawRoundRect(rf, HomeActivity.CARD_R, HomeActivity.CARD_R, p);

        if (running && now >= nextSpawn && balloons.size() < 7) { spawn(); nextSpawn = now + 700 + rnd.nextInt(700); }

        for (int i = balloons.size() - 1; i >= 0; i--) {
            Balloon b = balloons.get(i);
            if (running) { b.y -= b.vy * dt; b.phase += dt * 1.6f; }
            if (b.y < -b.r * 3) { balloons.remove(i); continue; }
            float bx = b.x + (float) Math.sin(b.phase) * b.r * 0.25f;
            // dây
            path.reset();
            path.moveTo(bx, b.y + b.r * 1.18f);
            path.quadTo(bx - b.r * 0.3f, b.y + b.r * 1.7f, bx + (float) Math.sin(b.phase * 1.3) * b.r * 0.2f, b.y + b.r * 2.4f);
            c.drawPath(path, line);
            // nút thắt
            path.reset();
            path.moveTo(bx, b.y + b.r * 1.1f);
            path.lineTo(bx - b.r * 0.12f, b.y + b.r * 1.26f);
            path.lineTo(bx + b.r * 0.12f, b.y + b.r * 1.26f);
            path.close();
            p.setShader(null);
            p.setColor(darker(b.color));
            c.drawPath(path, p);
            // thân bóng có ánh sáng
            p.setShader(new RadialGradient(bx - b.r * 0.35f, b.y - b.r * 0.45f, b.r * 1.5f,
                    new int[]{lighter(b.color), b.color, darker(b.color)}, new float[]{0f, 0.55f, 1f}, Shader.TileMode.CLAMP));
            rf.set(bx - b.r, b.y - b.r * 1.15f, bx + b.r, b.y + b.r * 1.15f);
            c.drawOval(rf, p);
            p.setShader(null);
            p.setColor(0x66FFFFFF);
            rf.set(bx - b.r * 0.55f, b.y - b.r * 0.8f, bx - b.r * 0.2f, b.y - b.r * 0.3f);
            c.drawOval(rf, p);
            if (b.label.length() > 0) {
                boolean emoji = b.label.length() > 1 || b.star;
                txt.setTextSize(b.r * (emoji ? 0.95f : 1.0f));
                txt.setColor(Color.WHITE);
                txt.setShadowLayer(4, 0, 2, 0x55000000);
                c.drawText(b.label, bx, b.y + txt.getTextSize() * 0.36f, txt);
                txt.clearShadowLayer();
            }
        }
        for (int i = bits.size() - 1; i >= 0; i--) {
            Bit t = bits.get(i);
            t.life -= dt * 1.6f;
            if (t.life <= 0) { bits.remove(i); continue; }
            t.x += t.vx * dt; t.y += t.vy * dt; t.vy += 900 * dt;
            p.setColor(t.color);
            p.setAlpha((int) (255 * Math.max(0, t.life)));
            c.drawCircle(t.x, t.y, 7 * t.life + 2, p);
        }
        p.setAlpha(255);
        txt.setTextSize(30);
        txt.setColor(0xFF2B3A55);
        txt.setTextAlign(Paint.Align.LEFT);
        c.drawText("⭐ " + score, 24, 48, txt);
        txt.setTextAlign(Paint.Align.CENTER);
        if (running && isShown()) postInvalidateOnAnimation();
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        int a = e.getActionMasked();
        if (a != MotionEvent.ACTION_DOWN && a != MotionEvent.ACTION_POINTER_DOWN) return true;
        int idx = e.getActionIndex();
        float x = e.getX(idx), y = e.getY(idx);
        for (int i = balloons.size() - 1; i >= 0; i--) {
            Balloon b = balloons.get(i);
            float bx = b.x + (float) Math.sin(b.phase) * b.r * 0.25f;
            float dx = x - bx, dy = (y - b.y) / 1.15f;
            if (dx * dx + dy * dy <= b.r * b.r * 1.6f) { pop(b, bx); balloons.remove(i); break; }
        }
        return true;
    }

    private void pop(Balloon b, float bx) {
        score += b.star ? 3 : 1;
        for (int k = 0; k < 18; k++) {
            Bit t = new Bit();
            double ang = rnd.nextDouble() * Math.PI * 2;
            float sp = 250 + rnd.nextFloat() * 450;
            t.x = bx; t.y = b.y; t.vx = (float) Math.cos(ang) * sp; t.vy = (float) Math.sin(ang) * sp - 200;
            t.life = 1f; t.color = k % 3 == 0 ? 0xFFFFFFFF : b.color;
            bits.add(t);
        }
        try {
            if (tone == null) tone = new ToneGenerator(AudioManager.STREAM_MUSIC, 45);
            tone.startTone(ToneGenerator.TONE_PROP_BEEP2, 90);
        } catch (Exception ignored) { }
        if (voice != null && b.spoken != null) voice.say(b.spoken);
        if (listener != null) listener.onPop(score);
        invalidate();
    }

    @Override
    protected void onDetachedFromWindow() {
        super.onDetachedFromWindow();
        if (tone != null) { tone.release(); tone = null; }
    }

    static int lighter(int c) {
        return Color.rgb(Math.min(255, Color.red(c) + 70), Math.min(255, Color.green(c) + 70), Math.min(255, Color.blue(c) + 70));
    }

    static int darker(int c) {
        return Color.rgb((int) (Color.red(c) * 0.72f), (int) (Color.green(c) * 0.72f), (int) (Color.blue(c) * 0.72f));
    }
}

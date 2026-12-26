package com.lamslab.launcher;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffColorFilter;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.os.SystemClock;
import android.view.MotionEvent;
import android.view.View;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Random;

/** Tìm bóng cho bé (2.1.7): kéo con vật vào đúng cái bóng của nó. */
public class ShadowView extends View {
    interface Listener { void onScore(int rounds); }

    private static final String[] ANIMALS = {"🐶", "🐱", "🐰", "🐻", "🐼", "🐸", "🐵", "🦁", "🐷", "🐮", "🐔", "🐘", "🦒", "🐢", "🐠", "🦋", "🐝", "🦀", "🐳", "🦄"};
    private static final String[] NAMES = {"con chó", "con mèo", "con thỏ", "con gấu", "gấu trúc", "con ếch", "con khỉ", "sư tử", "con heo", "con bò", "con gà", "con voi", "hươu cao cổ", "con rùa", "con cá", "con bướm", "con ong", "con cua", "cá voi", "kỳ lân"};

    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint sh = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint txt = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF rf = new RectF();
    private final Random rnd = new Random();
    private int count = 3, rounds;
    private final int[] pick = new int[5];
    private final Bitmap[] bmps = new Bitmap[5];
    private final float[] hx = new float[5], hy = new float[5];   // vị trí bóng
    private final float[] ax = new float[5], ay = new float[5];   // vị trí gốc con vật
    private final float[] cx = new float[5], cy = new float[5];   // vị trí hiện tại
    private final boolean[] done = new boolean[5];
    private int drag = -1;
    private float offX, offY, size;
    private long wonAt;
    private int bg = 0xFFEFFAF1;
    private Listener listener;
    private KidVoice voice;
    private final Typeface bold;

    public ShadowView(Context c, Typeface bold) {
        super(c);
        this.bold = bold;
        txt.setTextAlign(Paint.Align.CENTER);
        sh.setColorFilter(new PorterDuffColorFilter(0xFF3A4A5E, PorterDuff.Mode.SRC_IN));
        sh.setAlpha(150);
    }

    void setListener(Listener l) { listener = l; }
    void setVoice(KidVoice v) { voice = v; }
    void setBg(int c) { bg = c; }
    void setCount(int n) { count = n; next(); }
    int count() { return count; }

    void next() {
        int w = getWidth(), h = getHeight();
        if (w == 0) return;
        List<Integer> all = new ArrayList<Integer>();
        for (int i = 0; i < ANIMALS.length; i++) all.add(i);
        Collections.shuffle(all, rnd);
        size = Math.min(h * 0.3f, (w - 60f) / count * 0.7f);
        List<Integer> order = new ArrayList<Integer>();
        for (int i = 0; i < count; i++) { pick[i] = all.get(i); bmps[i] = render(ANIMALS[pick[i]], (int) size); done[i] = false; order.add(i); }
        Collections.shuffle(order, rnd);
        float slot = (w - 40f) / count;
        for (int i = 0; i < count; i++) {
            int k = order.get(i);
            hx[k] = 20 + slot * (i + 0.5f);
            hy[k] = h * 0.3f;
        }
        Collections.shuffle(order, rnd);
        for (int i = 0; i < count; i++) {
            int k = order.get(i);
            ax[k] = 20 + slot * (i + 0.5f);
            ay[k] = h * 0.76f;
            cx[k] = ax[k]; cy[k] = ay[k];
        }
        wonAt = 0; drag = -1;
        invalidate();
    }

    private Bitmap render(String emoji, int s) {
        Bitmap b = Bitmap.createBitmap(Math.max(8, s), Math.max(8, s), Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(b);
        Paint tp = new Paint(Paint.ANTI_ALIAS_FLAG);
        tp.setTextAlign(Paint.Align.CENTER);
        tp.setTextSize(s * 0.82f);
        c.drawText(emoji, s / 2f, s / 2f + s * 0.29f, tp);
        return b;
    }

    @Override
    protected void onSizeChanged(int w, int h, int ow, int oh) { super.onSizeChanged(w, h, ow, oh); next(); }

    @Override
    protected void onDraw(Canvas c) {
        int w = getWidth(), h = getHeight();
        long now = SystemClock.uptimeMillis();
        rf.set(0, 0, w, h);
        p.setColor(bg);
        c.drawRoundRect(rf, HomeActivity.CARD_R, HomeActivity.CARD_R, p);
        p.setColor(0x14000000);
        rf.set(20, h * 0.3f - size * 0.72f, w - 20, h * 0.3f + size * 0.72f);
        c.drawRoundRect(rf, 20, 20, p);
        txt.setTypeface(bold);
        txt.setColor(0xFF2B3A55);
        txt.setTextSize(28);
        txt.setTextAlign(Paint.Align.LEFT);
        c.drawText("⭐ " + rounds, 24, h - 22, txt);
        txt.setTextAlign(Paint.Align.CENTER);
        boolean anim = false;
        for (int i = 0; i < count; i++) {
            if (bmps[i] == null) continue;
            if (!done[i]) c.drawBitmap(bmps[i], hx[i] - size / 2, hy[i] - size / 2, sh);
        }
        for (int i = 0; i < count; i++) {
            if (bmps[i] == null || i == drag) continue;
            float tx = done[i] ? hx[i] : ax[i], ty = done[i] ? hy[i] : ay[i];
            if (Math.abs(cx[i] - tx) > 1 || Math.abs(cy[i] - ty) > 1) { cx[i] += (tx - cx[i]) * 0.25f; cy[i] += (ty - cy[i]) * 0.25f; anim = true; }
            float bounce = wonAt > 0 ? (float) Math.abs(Math.sin((now - wonAt) / 130.0 + i)) * 16 : 0;
            c.drawBitmap(bmps[i], cx[i] - size / 2, cy[i] - size / 2 - bounce, null);
        }
        if (drag >= 0) {
            c.drawBitmap(bmps[drag], cx[drag] - size * 0.55f, cy[drag] - size * 0.55f, null);
        }
        if (wonAt > 0) {
            txt.setTextSize(44);
            txt.setColor(0xFF2F9E44);
            c.drawText("Giỏi quá! 🎉", w / 2f, h * 0.64f, txt);
            anim = true;
            if (now - wonAt > 2000) { next(); return; }
        }
        if (anim) postInvalidateOnAnimation();
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        float x = e.getX(), y = e.getY();
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                if (wonAt > 0) return true;
                for (int i = 0; i < count; i++) {
                    if (!done[i] && Math.abs(x - cx[i]) < size * 0.6f && Math.abs(y - cy[i]) < size * 0.6f) {
                        drag = i; offX = cx[i] - x; offY = cy[i] - y;
                        if (voice != null) voice.say(NAMES[pick[i]]);
                        break;
                    }
                }
                return true;
            case MotionEvent.ACTION_MOVE:
                if (drag >= 0) { cx[drag] = x + offX; cy[drag] = y + offY; invalidate(); }
                return true;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                if (drag >= 0) {
                    int i = drag;
                    drag = -1;
                    float dx = cx[i] - hx[i], dy = cy[i] - hy[i];
                    if (dx * dx + dy * dy < size * size * 0.35f) {
                        done[i] = true;
                        boolean all = true;
                        for (int k = 0; k < count; k++) all &= done[k];
                        if (all) {
                            wonAt = SystemClock.uptimeMillis();
                            rounds++;
                            if (listener != null) listener.onScore(rounds);
                            if (voice != null) voice.say("Giỏi quá! Bé tìm đúng hết rồi");
                        } else if (voice != null) voice.say("Đúng rồi!");
                    } else if (voice != null && e.getActionMasked() == MotionEvent.ACTION_UP) voice.say("Chưa đúng bóng, thử lại nhé");
                    invalidate();
                }
                return true;
        }
        return true;
    }
}

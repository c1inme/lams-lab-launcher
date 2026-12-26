package com.lamslab.launcher;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.view.MotionEvent;
import android.view.View;

/** Vẽ tranh cho bé (2.1.7): màu to, cọ cầu vồng, đóng dấu hình, tẩy, xoá. Thanh công cụ vẽ ngay trong khung. */
public class DrawView extends View {
    private static final int[] COLORS = {0xFFE03131, 0xFFFF922B, 0xFFFCC419, 0xFF40C057, 0xFF228BE6, 0xFF7950F2, 0xFFF06595, 0xFF8B5A2B, 0xFF212529, 0};
    private static final String[] STAMPS = {"⭐", "🌸", "🐱", "🐶", "🦋", "🍎", "❤️", "🚗", "🌈", "🐟"};
    private static final int RAINBOW = 9;     // ô màu cuối = cầu vồng

    private Bitmap bmp;
    private Canvas bc;
    private final Paint brush = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint txt = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF rf = new RectF();
    private int color = 0, size = 1, stamp = -1;          // size 0/1/2
    private boolean eraser;
    private float lx, ly, hue;
    private boolean drawing;
    private int paper = 0xFFFFFFFF, frame = 0xFFF1F3F5;
    private KidVoice voice;

    public DrawView(Context c) {
        super(c);
        brush.setStyle(Paint.Style.STROKE);
        brush.setStrokeCap(Paint.Cap.ROUND);
        brush.setStrokeJoin(Paint.Join.ROUND);
        txt.setTextAlign(Paint.Align.CENTER);
    }

    void setVoice(KidVoice v) { voice = v; }
    void setFrame(int c) { frame = c; }

    private float bar() { return Math.max(96, getHeight() * 0.17f); }

    @Override
    protected void onSizeChanged(int w, int h, int ow, int oh) {
        super.onSizeChanged(w, h, ow, oh);
        int ph = (int) (h - bar());
        if (w <= 0 || ph <= 0) return;
        Bitmap nb = Bitmap.createBitmap(w, ph, Bitmap.Config.ARGB_8888);
        Canvas nc = new Canvas(nb);
        nc.drawColor(paper);
        if (bmp != null) nc.drawBitmap(bmp, 0, 0, null);
        bmp = nb; bc = nc;
    }

    void clear() {
        if (bc != null) bc.drawColor(paper);
        if (voice != null) voice.say("Giấy mới rồi, vẽ tiếp nào!");
        invalidate();
    }

    private float width() { return size == 0 ? 10 : size == 1 ? 22 : 42; }

    @Override
    protected void onDraw(Canvas c) {
        int w = getWidth(), h = getHeight();
        float bh = bar();
        rf.set(0, 0, w, h);
        p.setColor(frame);
        c.drawRoundRect(rf, HomeActivity.CARD_R, HomeActivity.CARD_R, p);
        if (bmp != null) c.drawBitmap(bmp, 0, 0, null);
        // thanh công cụ: 10 ô màu + cỡ cọ + dấu + tẩy + xoá
        int n = COLORS.length + 4;
        float cell = w / (float) n, cy = h - bh / 2f, r = Math.min(cell, bh) * 0.36f;
        for (int i = 0; i < COLORS.length; i++) {
            float cx = cell * (i + 0.5f);
            boolean sel = !eraser && stamp < 0 && color == i;
            if (sel) { p.setColor(0xFF343A40); c.drawCircle(cx, cy, r + 7, p); p.setColor(Color.WHITE); c.drawCircle(cx, cy, r + 3, p); }
            if (i == RAINBOW) {
                for (int k = 0; k < 6; k++) {
                    p.setColor(Color.HSVToColor(new float[]{k * 60f, 0.8f, 1f}));
                    rf.set(cx - r, cy - r, cx + r, cy + r);
                    c.drawArc(rf, k * 60 - 90, 61, true, p);
                }
            } else {
                p.setColor(COLORS[i]);
                c.drawCircle(cx, cy, r, p);
            }
        }
        float ts = r * 1.5f;
        txt.setTextSize(ts);
        // cỡ cọ
        float sx = cell * (COLORS.length + 0.5f);
        p.setColor(0xFF495057);
        c.drawCircle(sx, cy, 4 + size * 7, p);
        // dấu hình
        float stx = cell * (COLORS.length + 1.5f);
        if (stamp >= 0) { p.setColor(0x33228BE6); c.drawCircle(stx, cy, r + 6, p); }
        c.drawText(STAMPS[Math.max(0, stamp)], stx, cy + ts * 0.36f, txt);
        float ex = cell * (COLORS.length + 2.5f);
        if (eraser) { p.setColor(0x33228BE6); c.drawCircle(ex, cy, r + 6, p); }
        c.drawText("🧽", ex, cy + ts * 0.36f, txt);
        c.drawText("🗑️", cell * (COLORS.length + 3.5f), cy + ts * 0.36f, txt);
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        float x = e.getX(), y = e.getY();
        int h = getHeight();
        float bh = bar();
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                if (y > h - bh) { tapBar(x); drawing = false; return true; }
                drawing = true; lx = x; ly = y;
                if (stamp >= 0 && bc != null) {
                    txt.setTextSize(width() * 3.2f + 30);
                    bc.drawText(STAMPS[stamp], x, y + txt.getTextSize() * 0.36f, txt);
                    drawing = false;
                } else dot(x, y);
                invalidate();
                return true;
            case MotionEvent.ACTION_MOVE:
                if (!drawing || bc == null) return true;
                for (int i = 0; i < e.getHistorySize(); i++) seg(e.getHistoricalX(i), e.getHistoricalY(i));
                seg(x, y);
                invalidate();
                return true;
            default:
                drawing = false;
                return true;
        }
    }

    private void setBrush() {
        brush.setStrokeWidth(eraser ? width() * 1.8f : width());
        if (eraser) brush.setColor(paper);
        else if (color == RAINBOW) { hue = (hue + 4) % 360; brush.setColor(Color.HSVToColor(new float[]{hue, 0.85f, 1f})); }
        else brush.setColor(COLORS[color]);
    }

    private void dot(float x, float y) {
        if (bc == null) return;
        setBrush();
        bc.drawPoint(x, y, brush);
    }

    private void seg(float x, float y) {
        if (y > bmp.getHeight()) y = bmp.getHeight();
        setBrush();
        bc.drawLine(lx, ly, x, y, brush);
        lx = x; ly = y;
    }

    private void tapBar(float x) {
        int n = COLORS.length + 4;
        int i = (int) (x / (getWidth() / (float) n));
        if (i < COLORS.length) {
            color = i; eraser = false; stamp = -1;
            if (voice != null) voice.say(i == RAINBOW ? "Cầu vồng" : new String[]{"Màu đỏ", "Màu cam", "Màu vàng", "Màu xanh lá", "Màu xanh dương", "Màu tím", "Màu hồng", "Màu nâu", "Màu đen"}[i]);
        } else if (i == COLORS.length) size = (size + 1) % 3;
        else if (i == COLORS.length + 1) { stamp = (stamp + 1) % STAMPS.length; eraser = false; }
        else if (i == COLORS.length + 2) { eraser = !eraser; stamp = -1; }
        else clear();
        invalidate();
    }
}

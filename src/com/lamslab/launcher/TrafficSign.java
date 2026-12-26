package com.lamslab.launcher;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.view.View;
import android.view.animation.LinearInterpolator;

/**
 * Biển báo vẽ vector theo mẫu QCVN 41 (biển cấm viền đỏ, biển nguy hiểm tam giác vàng viền đỏ,
 * biển hiệu lệnh tròn xanh, biển chỉ dẫn chữ nhật xanh).
 * Camera vẽ cùng họ biển cấm (đĩa trắng + viền RED + máy quay đen); hỗ trợ vòng sóng đỏ (setPulse) cho camera gần ≤ 300 m.
 */
public class TrafficSign extends View {
    static final int RED = 0xFFD71920, BLUE = 0xFF0057A8, YELLOW = 0xFFFFC20E, BLACK = 0xFF111111, WHITE = 0xFFFFFFFF, GREY = 0xFF8A8F96;
    private int type = RoadAlerts.SPEED, limit = -1;
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();
    private final RectF r = new RectF();
    private Typeface face = Typeface.create("sans-serif-condensed", Typeface.BOLD);

    public TrafficSign(Context c) { super(c); }

    private boolean pulsing, attached;
    private float pulsePhase;
    private ValueAnimator pulseAnim;

    /** 2.1.80 (T03): bật/tắt vòng sóng đỏ toả ra quanh biển (camera ≤ 300 m). */
    void setPulse(boolean on) {
        if (pulsing == on) {
            if (on && pulseAnim == null && attached && getVisibility() == View.VISIBLE) startPulseAnim();
            return;
        }
        pulsing = on;
        if (on) {
            if (attached && getVisibility() == View.VISIBLE) startPulseAnim();
        } else {
            stopPulseAnim();
            pulsePhase = 0f;
            invalidate();
        }
    }

    private void startPulseAnim() {
        if (pulseAnim != null) return;
        pulseAnim = ValueAnimator.ofFloat(0f, 1f);
        pulseAnim.setDuration(1300L);
        pulseAnim.setRepeatCount(ValueAnimator.INFINITE);
        pulseAnim.setRepeatMode(ValueAnimator.RESTART);
        pulseAnim.setInterpolator(new LinearInterpolator());
        pulseAnim.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
            @Override public void onAnimationUpdate(ValueAnimator a) {
                pulsePhase = ((Float) a.getAnimatedValue()).floatValue();
                invalidate();
            }
        });
        pulseAnim.start();
    }

    private void stopPulseAnim() {
        if (pulseAnim != null) {
            pulseAnim.cancel();
            pulseAnim = null;
        }
    }

    @Override protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        attached = true;
        if (pulsing && getVisibility() == View.VISIBLE) startPulseAnim();
    }

    @Override protected void onDetachedFromWindow() {
        attached = false;
        stopPulseAnim();
        super.onDetachedFromWindow();
    }

    @Override protected void onVisibilityChanged(View changedView, int visibility) {
        super.onVisibilityChanged(changedView, visibility);
        if (visibility == View.VISIBLE && attached && pulsing) startPulseAnim();
        else if (visibility != View.VISIBLE) stopPulseAnim();
    }

    void set(int type, int limit) {
        if (type == this.type && limit == this.limit) return;
        this.type = type; this.limit = limit; invalidate();
    }

    void setTypeface(Typeface t) { if (t != null) { face = t; invalidate(); } }

    @Override
    protected void onDraw(Canvas c) {
        float w = getWidth(), h = getHeight();
        if (w <= 0 || h <= 0) return;
        float pl = getPaddingLeft(), pt = getPaddingTop(), pr = getPaddingRight(), pb = getPaddingBottom();
        float cw = Math.max(1f, w - pl - pr), ch = Math.max(1f, h - pt - pb);
        float s = Math.min(cw, ch);
        float cx = pl + cw / 2f, cy = pt + ch / 2f;
        float maxHalf = Math.min(Math.min(cx, w - cx), Math.min(cy, h - cy));
        float availPad = Math.max(0f, maxHalf - s * 0.5f);
        if (pulsing && availPad < 3f) {
            s *= 0.86f;
            availPad = Math.max(3f, maxHalf - s * 0.5f);
        }
        if (pulsing) {
            drawPulseRings(c, cx, cy, s * 0.45f, s * 0.48f + availPad - 1.5f);
        }
        c.save();
        c.translate(cx - s / 2f, cy - s / 2f);
        c.scale(s / 100f, s / 100f);   // vẽ trong hệ 100×100
        switch (type) {
            case RoadAlerts.SPEED: case RoadAlerts.CHECKPOINT:
                prohibit(false); number(limit > 0 ? String.valueOf(limit) : "?", BLACK);
                if (type == RoadAlerts.CHECKPOINT) badge("✓", BLUE); break;
            case RoadAlerts.NO_PASS: prohibit(false); car(16, 38, RED); car(52, 38, BLACK); break;
            case RoadAlerts.END_NO_PASS: endSign(); car(16, 38, GREY); car(52, 38, GREY); endStripes(); break;
            case RoadAlerts.NO_ENTRY:   // P.102: đỏ, vạch ngang trắng
                p.setStyle(Paint.Style.FILL); p.setColor(RED); c.drawCircle(50, 50, 46, p);
                p.setColor(WHITE); r.set(16, 42, 84, 58); c.drawRect(r, p); break;
            case RoadAlerts.NO_LEFT: prohibit(false); arrowTurn(c, true, BLACK); slash(); break;
            case RoadAlerts.NO_RIGHT: prohibit(false); arrowTurn(c, false, BLACK); slash(); break;
            case RoadAlerts.NO_UTURN: prohibit(false); uturn(c); slash(); break;
            case RoadAlerts.NO_LEFT_RIGHT: prohibit(false); arrowTurn(c, true, BLACK); arrowTurn(c, false, BLACK); slash(); break;
            case RoadAlerts.ONLY_STRAIGHT: mandatory(); arrowUp(c, 50, WHITE); break;
            case RoadAlerts.ONLY_LEFT: mandatory(); arrowTurn(c, true, WHITE); break;
            case RoadAlerts.ONLY_RIGHT: mandatory(); arrowTurn(c, false, WHITE); break;
            case RoadAlerts.RES_IN: case RoadAlerts.RES_OUT:   // R.420 / R.421
                info(); houses(c); if (type == RoadAlerts.RES_OUT) { p.setColor(RED); p.setStrokeWidth(6); p.setStyle(Paint.Style.STROKE); c.drawLine(12, 82, 88, 22, p); } break;
            case RoadAlerts.RAILWAY: warning(); train(c); break;
            case RoadAlerts.TUNNEL: warning(); tunnel(c); break;
            case RoadAlerts.SLOW: warning(); p.setStyle(Paint.Style.FILL); p.setColor(BLACK); p.setTypeface(face); p.setTextAlign(Paint.Align.CENTER);
                p.setTextSize(15); c.drawText("ĐI", 50, 66, p); c.drawText("CHẬM", 50, 80, p); break;
            case RoadAlerts.LIGHT: warning(); light(c); break;
            case RoadAlerts.TOLL: info(); p.setStyle(Paint.Style.FILL); p.setColor(BLACK); p.setTypeface(face); p.setTextAlign(Paint.Align.CENTER);
                p.setTextSize(34); c.drawText("₫", 50, 62, p); p.setTextSize(13); c.drawText("THU PHÍ", 50, 80, p); break;
            case RoadAlerts.REST_AREA: info(); p.setStyle(Paint.Style.FILL); p.setColor(BLACK); p.setTypeface(face); p.setTextAlign(Paint.Align.CENTER);
                p.setTextSize(40); c.drawText("P", 50, 64, p); break;
            case RoadAlerts.NO_PARK: case RoadAlerts.NO_PARK_ODD: case RoadAlerts.NO_PARK_EVEN: case RoadAlerts.NO_STOP_PARK:
                noPark(c, type == RoadAlerts.NO_STOP_PARK);
                if (type == RoadAlerts.NO_PARK_ODD) badge("I", BLACK); else if (type == RoadAlerts.NO_PARK_EVEN) badge("II", BLACK); break;
            case RoadAlerts.CAM_SPEED: case RoadAlerts.CAM_PENALTY: case RoadAlerts.CAM_AI: case RoadAlerts.CAM_TRAFFIC:
                prohibit(false); camera(c);
                if (type == RoadAlerts.CAM_SPEED) { if (limit > 0) badgeLimit(limit); else badge("⚡", RED); }
                else if (type == RoadAlerts.CAM_PENALTY) badge("₫", RED);
                else if (type == RoadAlerts.CAM_AI) badge("AI", RED);
                break;
            default: warning(); p.setStyle(Paint.Style.FILL); p.setColor(BLACK); p.setTextAlign(Paint.Align.CENTER); p.setTypeface(face);
                p.setTextSize(40); c.drawText("!", 50, 78, p);
        }
        c.restore();
    }

    // ---- khung biển
    private void prohibit(boolean filled) {   // biển cấm: nền trắng, viền đỏ
        Canvas c = cv;
        p.setStyle(Paint.Style.FILL); p.setColor(WHITE); c.drawCircle(50, 50, 48, p);
        p.setStyle(Paint.Style.STROKE); p.setColor(RED); p.setStrokeWidth(10); c.drawCircle(50, 50, 41, p);
    }
    private void endSign() {   // biển hết lệnh cấm: nền trắng, viền đen mảnh
        Canvas c = cv;
        p.setStyle(Paint.Style.FILL); p.setColor(WHITE); c.drawCircle(50, 50, 48, p);
        p.setStyle(Paint.Style.STROKE); p.setColor(BLACK); p.setStrokeWidth(2); c.drawCircle(50, 50, 46, p);
    }
    private void endStripes() {
        Canvas c = cv; p.setStyle(Paint.Style.STROKE); p.setColor(BLACK); p.setStrokeWidth(2.5f);
        for (int i = -2; i <= 2; i++) c.drawLine(22 + i * 6, 84 + i * 2, 80 + i * 6, 18 + i * 2, p);
    }
    private void slash() { Canvas c = cv; p.setStyle(Paint.Style.STROKE); p.setColor(RED); p.setStrokeWidth(9); c.drawLine(22, 22, 78, 78, p); }
    private void mandatory() { Canvas c = cv; p.setStyle(Paint.Style.FILL); p.setColor(WHITE); c.drawCircle(50, 50, 48, p); p.setColor(BLUE); c.drawCircle(50, 50, 45, p); }
    private void warning() {
        Canvas c = cv; path.reset(); path.moveTo(50, 6); path.lineTo(96, 90); path.lineTo(4, 90); path.close();
        p.setStyle(Paint.Style.FILL); p.setColor(YELLOW); c.drawPath(path, p);
        p.setStyle(Paint.Style.STROKE); p.setColor(RED); p.setStrokeWidth(8); p.setStrokeJoin(Paint.Join.ROUND); c.drawPath(path, p);
    }
    private void info() {
        Canvas c = cv; p.setStyle(Paint.Style.FILL); p.setColor(BLUE); r.set(3, 3, 97, 97); c.drawRoundRect(r, 8, 8, p);
        p.setColor(WHITE); r.set(10, 10, 90, 90); c.drawRoundRect(r, 4, 4, p);
    }

    // ---- hình bên trong
    private void number(String t, int col) {
        Canvas c = cv; p.setStyle(Paint.Style.FILL); p.setColor(col); p.setTypeface(face); p.setTextAlign(Paint.Align.CENTER);
        p.setTextSize(t.length() >= 3 ? 32 : 40); Paint.FontMetrics fm = p.getFontMetrics();
        c.drawText(t, 50, 50 - (fm.ascent + fm.descent) / 2f, p);
    }
    private void car(float x, float y, int col) {   // xe nhìn từ sau, rộng 32
        Canvas c = cv; p.setStyle(Paint.Style.FILL); p.setColor(col);
        path.reset(); path.moveTo(x + 4, y + 10); path.lineTo(x + 8, y); path.lineTo(x + 24, y); path.lineTo(x + 28, y + 10);
        path.lineTo(x + 32, y + 12); path.lineTo(x + 32, y + 24); path.lineTo(x, y + 24); path.lineTo(x, y + 12); path.close();
        c.drawPath(path, p);
        p.setColor(WHITE); r.set(x + 9, y + 3, x + 23, y + 9); c.drawRect(r, p);
    }
    private void arrowUp(Canvas c, float x, int col) {
        p.setStyle(Paint.Style.FILL); p.setColor(col); r.set(x - 5, 40, x + 5, 80); c.drawRect(r, p);
        path.reset(); path.moveTo(x, 18); path.lineTo(x + 16, 42); path.lineTo(x - 16, 42); path.close(); c.drawPath(path, p);
    }
    private void arrowTurn(Canvas c, boolean left, int col) {
        float sx = left ? 1 : -1;
        c.save(); if (!left) c.scale(-1, 1, 50, 50);
        p.setStyle(Paint.Style.STROKE); p.setColor(col); p.setStrokeWidth(9); p.setStrokeCap(Paint.Cap.BUTT);
        path.reset(); path.moveTo(58, 80); path.lineTo(58, 50); path.quadTo(58, 40, 48, 40); path.lineTo(38, 40); c.drawPath(path, p);
        p.setStyle(Paint.Style.FILL); path.reset(); path.moveTo(22, 40); path.lineTo(40, 26); path.lineTo(40, 54); path.close(); c.drawPath(path, p);
        c.restore();
    }
    private void uturn(Canvas c) {
        p.setStyle(Paint.Style.STROKE); p.setColor(BLACK); p.setStrokeWidth(8);
        r.set(36, 26, 64, 54); path.reset(); path.moveTo(64, 80); path.lineTo(64, 40); path.arcTo(r, 0, -180); path.lineTo(36, 60); c.drawPath(path, p);
        p.setStyle(Paint.Style.FILL); path.reset(); path.moveTo(36, 76); path.lineTo(24, 58); path.lineTo(48, 58); path.close(); c.drawPath(path, p);
    }
    private void houses(Canvas c) {
        p.setStyle(Paint.Style.FILL); p.setColor(BLACK);
        path.reset(); path.moveTo(16, 56); path.lineTo(30, 42); path.lineTo(44, 56); path.close(); c.drawPath(path, p);
        r.set(19, 56, 41, 76); c.drawRect(r, p);
        path.reset(); path.moveTo(44, 50); path.lineTo(62, 32); path.lineTo(80, 50); path.close(); c.drawPath(path, p);
        r.set(48, 50, 76, 76); c.drawRect(r, p);
        p.setColor(WHITE); r.set(57, 62, 66, 76); c.drawRect(r, p);
    }
    private void train(Canvas c) {
        p.setStyle(Paint.Style.FILL); p.setColor(BLACK);
        r.set(30, 48, 64, 72); c.drawRect(r, p); r.set(54, 38, 68, 72); c.drawRect(r, p); r.set(34, 40, 40, 48); c.drawRect(r, p);
        c.drawCircle(38, 76, 5, p); c.drawCircle(58, 76, 5, p);
    }
    private void tunnel(Canvas c) {
        p.setStyle(Paint.Style.FILL); p.setColor(BLACK); r.set(26, 42, 74, 96); c.drawArc(r, 180, 180, true, p);
        r.set(26, 68, 74, 82); c.drawRect(r, p); p.setColor(YELLOW); r.set(36, 52, 64, 100); c.drawArc(r, 180, 180, true, p);
        r.set(36, 66, 64, 82); c.drawRect(r, p);
    }
    private void light(Canvas c) {
        p.setStyle(Paint.Style.FILL); p.setColor(BLACK); r.set(40, 34, 60, 84); c.drawRoundRect(r, 5, 5, p);
        p.setColor(0xFFE5484D); c.drawCircle(50, 43, 5, p); p.setColor(0xFFFFC20E); c.drawCircle(50, 59, 5, p); p.setColor(0xFF2EB872); c.drawCircle(50, 75, 5, p);
    }
    private void noPark(Canvas c, boolean noStop) {   // P.131a cấm đỗ / P.130 cấm dừng và đỗ: nền xanh, viền đỏ
        p.setStyle(Paint.Style.FILL); p.setColor(BLUE); c.drawCircle(50, 50, 44, p);
        p.setStyle(Paint.Style.STROKE); p.setColor(RED); p.setStrokeWidth(9); c.drawCircle(50, 50, 42, p);
        c.drawLine(22, 22, 78, 78, p); if (noStop) c.drawLine(78, 22, 22, 78, p);
    }
    private void drawPulseRings(Canvas c, float cx, float cy, float r0, float r1) {
        if (r1 <= r0) return;
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(Math.max(2f, Math.min(3.5f, (r1 - r0) * 0.28f)));
        for (int i = 0; i < 2; i++) {
            float t = (pulsePhase + i * 0.5f) % 1f;
            float e = 1f - (1f - t) * (1f - t);
            float rad = r0 + (r1 - r0) * e;
            int alpha = Math.round(190 * (1f - t));
            if (alpha <= 2) continue;
            p.setColor((RED & 0x00FFFFFF) | (alpha << 24));
            c.drawCircle(cx, cy, rad, p);
        }
    }

    private void camera(Canvas c) {
        p.setStyle(Paint.Style.FILL); p.setColor(BLACK);
        r.set(22, 38, 59, 63); c.drawRoundRect(r, 5, 5, p);
        path.reset(); path.moveTo(59, 45); path.lineTo(75, 37); path.lineTo(75, 64); path.lineTo(59, 56); path.close(); c.drawPath(path, p);
        p.setColor(WHITE); c.drawCircle(40, 50.5f, 7, p); p.setColor(BLACK); c.drawCircle(40, 50.5f, 3.5f, p);
    }
    private void badge(String t, int col) {
        Canvas c = cv; p.setStyle(Paint.Style.FILL); p.setColor(col); c.drawCircle(82, 18, 17, p);
        p.setColor(WHITE); p.setTypeface(face); p.setTextAlign(Paint.Align.CENTER); p.setTextSize(t.length() > 1 ? 15 : 20);
        Paint.FontMetrics fm = p.getFontMetrics(); c.drawText(t, 82, 18 - (fm.ascent + fm.descent) / 2f, p);
    }
    private void badgeLimit(int n) {   // camera bắn tốc độ có giới hạn → biển tốc độ nhỏ ở góc
        Canvas c = cv; p.setStyle(Paint.Style.FILL); p.setColor(WHITE); c.drawCircle(80, 20, 19, p);
        p.setStyle(Paint.Style.STROKE); p.setColor(RED); p.setStrokeWidth(5); c.drawCircle(80, 20, 16, p);
        p.setStyle(Paint.Style.FILL); p.setColor(BLACK); p.setTypeface(face); p.setTextAlign(Paint.Align.CENTER); p.setTextSize(n >= 100 ? 13 : 16);
        Paint.FontMetrics fm = p.getFontMetrics(); c.drawText(String.valueOf(n), 80, 20 - (fm.ascent + fm.descent) / 2f, p);
    }

    private Canvas cv;
    @Override public void draw(Canvas canvas) { cv = canvas; super.draw(canvas); }
}

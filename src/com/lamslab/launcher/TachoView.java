package com.lamslab.launcher;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.SweepGradient;
import android.graphics.Typeface;
import android.os.SystemClock;
import android.view.View;

/** Đồng hồ vòng tua kiểu thể thao: cung 270°, gradient xanh→vàng→đỏ, kim nội suy mượt, nhấp nháy khi quá redline. */
public class TachoView extends View {
    private static final int GREEN = 0xFF2FD37A, YELLOW = 0xFFFFC233, RED = 0xFFFF3B3B;
    private int TRACK = 0xFF1F242B, WHITE = 0xFFE8EAED, GREY = 0xFF8A93A0;   // đổi được theo theme (setColors)
    private static final float START = 135f, SWEEP = 270f;

    private final Paint track = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint arc = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint zone = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint tick = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint txt = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF oval = new RectF(), ovalZone = new RectF();
    private final Matrix mx = new Matrix();

    private Typeface bold = Typeface.DEFAULT_BOLD, semi = Typeface.DEFAULT;
    private String speedUnit = "KM/H";
    private int maxRpm = 8000, redline = (int) CarProfile.get().car("redline_rpm", 6500.0);   // 2.3.24: redline mặc định theo hồ sơ xe
    private boolean compact;
    private double target, shown;
    private double speed = Double.NaN;
    private String speedStr = "--", rpmStr = "0";
    private String[] tickLabels = buildLabels(8000);
    private int rpmStrVal = 0;
    private int lastW, lastH;
    private Shader gradient;

    public TachoView(Context c) {
        super(c);
        track.setStyle(Paint.Style.STROKE);
        track.setStrokeCap(Paint.Cap.ROUND);
        track.setColor(TRACK);
        arc.setStyle(Paint.Style.STROKE);
        arc.setStrokeCap(Paint.Cap.ROUND);
        zone.setStyle(Paint.Style.STROKE);
        tick.setStyle(Paint.Style.STROKE);
        txt.setTextAlign(Paint.Align.CENTER);
    }

    private static String[] buildLabels(int max) {
        int n = max / 1000 + 1;
        String[] s = new String[n];
        for (int i = 0; i < n; i++) s[i] = String.valueOf(i);
        return s;
    }

    public void setRpm(double rpm) {
        double v = Double.isNaN(rpm) || rpm < 0 ? 0 : rpm;
        if (v == target) return;
        target = v;
        postInvalidateOnAnimation();
    }

    public void setSpeed(double kmh) {
        if (Double.isNaN(kmh) || kmh < 0) {
            if (!Double.isNaN(speed)) { speed = Double.NaN; speedStr = "--"; invalidate(); }
            return;
        }
        int r = (int) Math.round(kmh);
        if (Double.isNaN(speed) || (int) Math.round(speed) != r) { speedStr = String.valueOf(r); invalidate(); }
        speed = kmh;
    }

    public void setMaxRpm(int m) {
        if (m < 1000) m = 1000;
        maxRpm = m;
        tickLabels = buildLabels(m);
        invalidate();
    }

    /** Màu chữ chính / phụ / rãnh cung theo theme (màn chính dùng pal). */
    public void setColors(int text, int sub, int trackColor) {
        WHITE = text; GREY = sub; TRACK = trackColor; track.setColor(TRACK); invalidate();
    }

    public void setRedline(int r) { redline = r; invalidate(); }

    public void setCompact(boolean b) { compact = b; invalidate(); }

    private float minSpeedPx, minRpmPx, minUnitPx;
    /** 2.3.3 (T04): cỡ chữ tối thiểu (px) cho số km/h, số rpm và nhãn KM/H (0 = theo tỉ lệ vòng như cũ) – màn xe đọc khi lái. */
    public void setMinTextPx(float speed, float rpm, float unit) { minSpeedPx = speed; minRpmPx = rpm; minUnitPx = unit; invalidate(); }

    public void setTypeface(Typeface b, Typeface s) {
        if (b != null) bold = b;
        if (s != null) semi = s;
        invalidate();
    }

    public void setLabels(String unit) { if (unit != null) speedUnit = unit; invalidate(); }

    private int zoneColor(double rpm) {
        if (rpm >= redline) return RED;
        if (rpm >= redline * 0.8) return YELLOW;
        return GREEN;
    }

    private void buildShader(float cx, float cy) {
        SweepGradient g = new SweepGradient(cx, cy,
                new int[]{GREEN, YELLOW, RED, RED}, new float[]{0f, 0.34f, 0.75f, 1f});
        mx.reset();
        mx.setRotate(START, cx, cy);
        g.setLocalMatrix(mx);
        gradient = g;
        arc.setShader(gradient);
    }

    @Override
    protected void onDraw(Canvas c) {
        int w = getWidth(), h = getHeight();
        float s = Math.min(w, h);
        if (s <= 0) return;
        float cx = w / 2f, cy = h / 2f;
        if (gradient == null || w != lastW || h != lastH) { lastW = w; lastH = h; buildShader(cx, cy); }

        // nội suy
        boolean over = target >= redline;
        double diff = target - shown;
        if (Math.abs(diff) < 1) shown = target; else shown += diff * 0.25;
        boolean blinkOn = !over || ((SystemClock.uptimeMillis() / 125) % 2 == 0);

        float stroke = s * (compact ? 0.075f : 0.06f);
        float rad = s / 2f - stroke * 0.5f - s * 0.01f;
        oval.set(cx - rad, cy - rad, cx + rad, cy + rad);

        track.setStrokeWidth(stroke);
        c.drawArc(oval, START, SWEEP, false, track);

        // vùng đỏ mờ trên rãnh
        float redFrac = Math.min(1f, Math.max(0f, (float) redline / maxRpm));
        if (redFrac < 1f) {
            zone.setColor(0x55FF3B3B);
            zone.setStrokeWidth(stroke);
            c.drawArc(oval, START + SWEEP * redFrac, SWEEP * (1f - redFrac), false, zone);
        }

        // cung giá trị
        float frac = (float) Math.min(1.0, shown / maxRpm);
        arc.setStrokeWidth(stroke);
        if (frac > 0.002f) {
            if (over) {
                arc.setShader(null);
                arc.setColor(blinkOn ? RED : 0xFF7A1F1F);
                c.drawArc(oval, START, SWEEP * frac, false, arc);
                arc.setShader(gradient);
            } else {
                c.drawArc(oval, START, SWEEP * frac, false, arc);
            }
        }

        // vạch chia + số
        if (!compact) {
            float rOut = rad - stroke * 0.75f;
            int steps = maxRpm / 500;
            txt.setTypeface(semi);
            txt.setTextSize(s * 0.05f);
            for (int i = 0; i <= steps; i++) {
                boolean major = i % 2 == 0;
                float rpmAt = i * 500f;
                double a = Math.toRadians(START + SWEEP * rpmAt / maxRpm);
                float cs = (float) Math.cos(a), sn = (float) Math.sin(a);
                float len = s * (major ? 0.035f : 0.02f);
                tick.setStrokeWidth(s * (major ? 0.006f : 0.004f));
                tick.setColor(rpmAt >= redline ? RED : (major ? WHITE : GREY));
                c.drawLine(cx + cs * rOut, cy + sn * rOut, cx + cs * (rOut - len), cy + sn * (rOut - len), tick);
                if (major && (i / 2) < tickLabels.length) {
                    float rl = rOut - s * 0.085f;
                    txt.setColor(rpmAt >= redline ? RED : GREY);
                    c.drawText(tickLabels[i / 2], cx + cs * rl, cy + sn * rl + s * 0.018f, txt);
                }
            }
        }

        // tốc độ giữa
        txt.setTypeface(bold);
        txt.setColor(WHITE);
        txt.setTextSize(Math.max(minSpeedPx, s * (compact ? 0.30f : 0.28f)));
        float sy = cy + s * (compact ? 0.06f : 0.04f);
        c.drawText(speedStr, cx, sy, txt);
        txt.setTypeface(semi);
        txt.setColor(GREY);
        txt.setTextSize(Math.max(minUnitPx, s * (compact ? 0.07f : 0.055f)));
        c.drawText(speedUnit, cx, sy + s * (compact ? 0.10f : 0.085f), txt);

        // vòng tua dưới, đổi màu theo vùng
        int rv = (int) Math.round(shown);
        if (rv != rpmStrVal || rpmStr == null) { rpmStrVal = rv; rpmStr = String.valueOf(rv); }
        txt.setTypeface(bold);
        txt.setColor(over && !blinkOn ? 0xFF7A1F1F : zoneColor(shown));
        txt.setTextSize(Math.max(minRpmPx, s * (compact ? 0.135f : 0.085f)));   // số vòng tua to hơn cho dễ nhìn
        float ry = cy + rad * (compact ? 0.80f : 0.74f);
        c.drawText(rpmStr, cx, ry, txt);
        txt.setTypeface(semi);
        txt.setColor(GREY);
        txt.setTextSize(Math.max(minRpmPx > 0 ? 10f : 0f, s * 0.04f));
        c.drawText("RPM", cx, ry + s * (compact ? 0.075f : 0.055f), txt);

        if (over || shown != target) postInvalidateOnAnimation();
    }
}

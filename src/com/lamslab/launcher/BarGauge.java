package com.lamslab.launcher;

import android.animation.ArgbEvaluator;
import android.content.Context;
import android.graphics.BlurMaskFilter;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.view.View;

/** Thanh chỉ số: nhãn + giá trị + thanh bo tròn, màu xanh/vàng/đỏ theo ngưỡng, chạy mượt. */
public class BarGauge extends View {
    private static final int GREEN = 0xFF2FD37A, YELLOW = 0xFFFFC233, RED = 0xFFFF3B3B;
    private int okColor = GREEN;
    /** Màu thanh khi bình thường (mặc định xanh lá; trang Xe dùng accent theme). */
    public void setOkColor(int c) { okColor = c; targetColor = c; shownColor = c; recompute(); }
    private int WHITE = 0xFFE8EAED, GREY = 0xFF8A93A0, TRACK = 0xFF252B34;   // đổi được theo theme (setColors)
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF r = new RectF();
    private final ArgbEvaluator ev = new ArgbEvaluator();
    private Typeface bold = Typeface.DEFAULT_BOLD, semi = Typeface.DEFAULT;
    private String label = "", text = "—";
    private double min = 0, max = 100, value = Double.NaN;
    private double warn = Double.NaN, crit = Double.NaN;
    private boolean inverted, mini, unsupported;
    private float shownFrac = 0f, targetFrac = 0f;
    private int shownColor = GREEN, targetColor = GREEN;

    // ---- Kiểu "đua" (racing, 2.1.62): vạch LED + quầng sáng + icon tô màu, không chữ nhãn. Mặc định tắt. ----
    public static final int SEGMENTS = 14;
    private static final int ORANGE = 0xFFFF8A1F;
    private boolean racing, rowMode;
    private int level;   // 0 bình thường, 1 cảnh báo, 2 nguy hiểm
    private BlurMaskFilter glow;
    private float glowRad = -1f;

    /** Số vạch sáng (0..n): có giá trị > 0 thì tối thiểu 1 vạch. Hàm thuần để test. */
    public static int litSegments(double frac, int n) {
        if (Double.isNaN(frac) || frac <= 0.001 || n <= 0) return 0;
        int k = (int) Math.round(Math.min(1.0, frac) * n);
        return Math.max(1, Math.min(n, k));
    }

    /** Mức theo ngưỡng: 0 ok, 1 warn, 2 crit (inverted: nhỏ hơn là xấu). Hàm thuần để test. */
    public static int levelFor(double v, double warn, double crit, boolean inverted) {
        if (Double.isNaN(v)) return 0;
        if (!inverted) {
            if (!Double.isNaN(crit) && v >= crit) return 2;
            if (!Double.isNaN(warn) && v >= warn) return 1;
        } else {
            if (!Double.isNaN(crit) && v <= crit) return 2;
            if (!Double.isNaN(warn) && v <= warn) return 1;
        }
        return 0;
    }

    /** Bật kiểu đua. Dùng BlurMaskFilter nên cần layer phần mềm. */
    public void setRacing(boolean on) {
        racing = on;
        setLayerType(on ? View.LAYER_TYPE_SOFTWARE : View.LAYER_TYPE_NONE, null);
        recompute();
    }

    public BarGauge(Context c) { super(c); }

    public void setLabel(String l) { label = l == null ? "" : l; invalidate(); }

    private android.graphics.drawable.Drawable icon;
    /** Biểu tượng thay cho chữ nhãn trên màn chính. null = dùng chữ. */
    public void setIcon(android.graphics.drawable.Drawable d) {
        icon = d == null ? null : d.mutate();
        if (icon != null) icon.setTint(GREY);
        invalidate();
    }

    public void setRange(double mn, double mx) {
        min = mn; max = mx > mn ? mx : mn + 1;
        recompute();
    }

    public void setThresholds(double w, double cr, boolean inv) {
        warn = w; crit = cr; inverted = inv;
        recompute();
    }

    /** Màu chữ chính / phụ / rãnh thanh theo theme. */
    public void setColors(int text, int sub, int trackColor) { WHITE = text; GREY = sub; TRACK = trackColor; if (icon != null) icon.setTint(GREY); invalidate(); }

    /** 2.3.3: 1 dòng [icon 18][vạch ngắn][giá trị phải, rộng 92] – dùng ở cột Xe Chế độ Lái (cần racing). */
    public void setRowMode(boolean on) { rowMode = on; requestLayout(); invalidate(); }

    public void setMini(boolean m) { mini = m; requestLayout(); invalidate(); }

    public void setUnsupported(boolean u) { unsupported = u; invalidate(); }

    public void setTypeface(Typeface b, Typeface s) {
        if (b != null) bold = b;
        if (s != null) semi = s;
        invalidate();
    }

    public void setValue(double v, String t) {
        value = v;
        // 2.3.3 (T04): chưa có số → "—" (hoặc \"— + đơn vị\" nếu nơi gọi truyền chuỗi); trước đây luôn \"—\"
        text = Double.isNaN(v) ? (t == null || t.length() == 0 ? "—" : t) : (t == null ? "" : t);
        recompute();
    }

    private void recompute() {
        if (Double.isNaN(value)) {
            targetFrac = 0f;
            targetColor = GREEN;
            level = 0;
        } else {
            targetFrac = (float) Math.max(0, Math.min(1, (value - min) / (max - min)));
            level = levelFor(value, warn, crit, inverted);
            targetColor = racing ? (level == 2 ? RED : level == 1 ? ORANGE : okColor) : colorFor(value);
        }
        postInvalidateOnAnimation();
    }

    private int colorFor(double v) {
        if (Double.isNaN(warn) && Double.isNaN(crit)) return okColor;
        if (!inverted) {
            if (!Double.isNaN(crit) && v >= crit) return RED;
            if (!Double.isNaN(warn) && v >= warn) return YELLOW;
        } else {
            if (!Double.isNaN(crit) && v <= crit) return RED;
            if (!Double.isNaN(warn) && v <= warn) return YELLOW;
        }
        return okColor;
    }

    @Override
    protected void onMeasure(int wSpec, int hSpec) {
        int w = MeasureSpec.getSize(wSpec);
        float d = getResources().getDisplayMetrics().density;
        int h = (int) ((mini ? 40 : 64) * d);
        if (MeasureSpec.getMode(hSpec) == MeasureSpec.EXACTLY) h = MeasureSpec.getSize(hSpec);
        setMeasuredDimension(w, h);
    }

    @Override
    protected void onDraw(Canvas c) {
        int w = getWidth(), h = getHeight();
        if (w <= 0 || h <= 0) return;
        if (racing) { drawRacing(c, w, h); return; }
        boolean anim = false;
        float df = targetFrac - shownFrac;
        if (Math.abs(df) < 0.002f) shownFrac = targetFrac; else { shownFrac += df * 0.2f; anim = true; }
        if (shownColor != targetColor) {
            shownColor = (Integer) ev.evaluate(0.2f, shownColor, targetColor);
            if (shownColor != targetColor && Math.abs((shownColor & 0xFF) - (targetColor & 0xFF)) < 3
                    && Math.abs(((shownColor >> 8) & 0xFF) - ((targetColor >> 8) & 0xFF)) < 3
                    && Math.abs(((shownColor >> 16) & 0xFF) - ((targetColor >> 16) & 0xFF)) < 3) shownColor = targetColor;
            else anim = true;
        }
        float pad = h * (mini ? 0.08f : 0.1f);
        float barH = h * (mini ? 0.26f : 0.2f);
        float barTop = h - pad - barH;
        float ts = (barTop - pad) * 0.8f;
        float ty = pad + (barTop - pad) * 0.78f;
        if (unsupported) p.setAlpha(110); else p.setAlpha(255);

        p.setTextSize(ts);
        p.setTypeface(semi);
        p.setColor(GREY);
        p.setTextAlign(Paint.Align.LEFT);
        if (icon != null) {
            int is = Math.round(ts * 1.25f), top = Math.round(ty - ts * 0.95f);
            icon.setBounds(0, top, is, top + is);
            icon.setAlpha(unsupported ? 110 : 255);
            icon.draw(c);
        } else c.drawText(label, 0, ty, p);

        String shownText = unsupported ? "Xe không hỗ trợ" : text;
        p.setTypeface(bold);
        p.setColor(unsupported ? GREY : WHITE);
        p.setTextAlign(Paint.Align.RIGHT);
        c.drawText(shownText, w, ty, p);

        float rad = barH / 2f;
        r.set(0, barTop, w, barTop + barH);
        p.setColor(TRACK);
        p.setAlpha(unsupported ? 80 : 255);
        c.drawRoundRect(r, rad, rad, p);
        if (!unsupported && shownFrac > 0.001f) {
            float fw = Math.max(barH, w * shownFrac);
            r.set(0, barTop, fw, barTop + barH);
            p.setColor(shownColor);
            c.drawRoundRect(r, rad, rad, p);
        }
        p.setAlpha(255);
        if (anim) postInvalidateOnAnimation();
    }

    /** Vẽ kiểu đua: [icon] ........ giá trị đậm, bên dưới 14 vạch LED. Chỉ icon + giá trị, không nhãn. */
    private void drawRacing(Canvas c, int w, int h) {
        boolean anim = false;
        float d = getResources().getDisplayMetrics().density;
        float df = targetFrac - shownFrac;
        if (Math.abs(df) < 0.002f) shownFrac = targetFrac; else { shownFrac += df * 0.2f; anim = true; }
        if (shownColor != targetColor) {
            shownColor = (Integer) ev.evaluate(0.25f, shownColor, targetColor);
            if (Math.abs((shownColor & 0xFF) - (targetColor & 0xFF)) < 4
                    && Math.abs(((shownColor >> 8) & 0xFF) - ((targetColor >> 8) & 0xFF)) < 4
                    && Math.abs(((shownColor >> 16) & 0xFF) - ((targetColor >> 16) & 0xFF)) < 4) shownColor = targetColor;
            else anim = true;
        }
        boolean live = !unsupported && !Double.isNaN(value);
        // nhấp nháy nhẹ ở mức đỏ (~1 Hz); chỉ chạy khi view đang hiển thị
        float blink = 1f;
        if (live && level == 2) {
            double ph = (System.currentTimeMillis() % 1000L) / 1000.0;
            blink = (float) (0.725 + 0.275 * Math.cos(2 * Math.PI * ph));   // 1.0 ↔ 0.45
            if (isShown()) anim = true;
        }
        if (rowMode) { drawRow(c, w, h, d, live, blink); if (anim) postInvalidateOnAnimation(); return; }
        float pad = h * 0.06f;
        float barH = Math.max(4 * d, h * 0.27f);
        float barTop = h - pad - barH;
        float rowH = barTop - pad * 1.5f;
        int tint = live ? shownColor : GREY;
        // icon (tô màu theo trạng thái)
        float is = Math.max(10 * d, rowH * 0.95f);
        if (icon != null) {
            int top = Math.round(pad + (rowH - is) / 2f);
            icon.setTint(tint);
            icon.setAlpha(Math.round((unsupported ? 110 : 255) * blink));
            icon.setBounds(0, top, Math.round(is), top + Math.round(is));
            icon.draw(c);
        }
        // giá trị chữ đậm lớn, bên phải
        String shownText = unsupported ? "—" : text;
        p.setTypeface(bold);
        p.setTextSize(rowH * 0.92f);
        p.setTextAlign(Paint.Align.RIGHT);
        p.setColor(live ? WHITE : GREY);
        p.setAlpha(Math.round(255 * blink));
        c.drawText(shownText, w, pad + rowH * 0.86f, p);
        p.setAlpha(255);
        // vạch LED
        int n = SEGMENTS;
        float gap = 2.5f * d;
        float segW = (w - gap * (n - 1)) / n;
        float rad = Math.min(2 * d, segW / 2f);
        int lit = live ? litSegments(shownFrac, n) : 0;
        for (int i = 0; i < n; i++) {
            float x = i * (segW + gap);
            r.set(x, barTop, x + segW, barTop + barH);
            if (i < lit) {
                p.setColor(shownColor);
                if (i == lit - 1) {
                    float gr = 5 * d;
                    if (glow == null || glowRad != gr) { glow = new BlurMaskFilter(gr, BlurMaskFilter.Blur.NORMAL); glowRad = gr; }
                    p.setMaskFilter(glow);
                    p.setAlpha(190);
                    c.drawRoundRect(r, rad, rad, p);
                    p.setMaskFilter(null);
                    p.setAlpha(255);
                }
                c.drawRoundRect(r, rad, rad, p);
            } else {
                p.setColor(TRACK);
                p.setAlpha(unsupported ? 80 : 255);
                c.drawRoundRect(r, rad, rad, p);
                p.setAlpha(255);
            }
        }
        if (anim) postInvalidateOnAnimation();
    }

    private void drawRow(Canvas c, int w, int h, float d, boolean live, float blink) {
        int tint = live ? shownColor : GREY;
        float is = 18 * d;
        float valW = 92 * d;
        if (icon != null) {
            int top = Math.round((h - is) / 2f);
            icon.setTint(tint);
            icon.setAlpha(Math.round((unsupported ? 110 : 255) * blink));
            icon.setBounds(0, top, Math.round(is), top + Math.round(is));
            icon.draw(c);
        }
        String shownText = unsupported ? "—" : text;
        p.setTypeface(bold);
        float ts = 17 * d;
        p.setTextSize(ts);
        float tw = p.measureText(shownText);
        if (tw > valW) { ts = ts * valW / tw; p.setTextSize(ts); }
        p.setTextAlign(Paint.Align.RIGHT);
        p.setColor(live ? WHITE : GREY);
        p.setAlpha(Math.round(255 * blink));
        c.drawText(shownText, w, h / 2f + ts * 0.36f, p);
        p.setAlpha(255);
        float x0 = is + 8 * d, x1 = w - valW - 8 * d;
        if (x1 - x0 < 20 * d) return;
        int n = SEGMENTS;
        float gap = 2f * d;
        float segW = (x1 - x0 - gap * (n - 1)) / n;
        float barH = Math.max(6 * d, h * 0.4f);
        float top = (h - barH) / 2f;
        float rad = Math.min(2 * d, segW / 2f);
        int lit = live ? litSegments(shownFrac, n) : 0;
        for (int i = 0; i < n; i++) {
            float x = x0 + i * (segW + gap);
            r.set(x, top, x + segW, top + barH);
            if (i < lit) {
                p.setColor(shownColor);
                p.setAlpha(Math.round(255 * blink));
            } else {
                p.setColor(TRACK);
                p.setAlpha(unsupported ? 80 : 255);
            }
            c.drawRoundRect(r, rad, rad, p);
        }
        p.setAlpha(255);
    }
}

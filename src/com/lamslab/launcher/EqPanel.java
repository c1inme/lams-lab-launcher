package com.lamslab.launcher;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.CompoundButton;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.Switch;
import android.widget.TextView;

/** Bảng EQ 2.1.27 (đặt trong hộp thoại): công tắc, chip kiểu sẵn, thanh dọc từng band, Bass / Không gian / Tăng âm lượng, Đặt lại. */
public class EqPanel extends LinearLayout {
    private final SoundFx fx;
    private final int accent, text, muted, btn, track;
    private final Typeface tf;
    private final float scale;
    private final LinearLayout chips;
    private final Bands bands;
    private final SeekBar bassBar, virtBar, loudBar;
    private final TextView bassLab, virtLab, loudLab, note;
    private final Switch sw;
    private boolean syncing;

    public EqPanel(Context c, SoundFx fx, int accent, int text, int muted, int btn, int track, Typeface tf, float scale) {
        super(c);
        this.fx = fx; this.accent = accent; this.text = text; this.muted = muted; this.btn = btn; this.track = track;
        this.tf = tf; this.scale = scale;
        setOrientation(VERTICAL);
        setPadding(40, 10, 40, 10);

        // hàng 1: công tắc + Đặt lại
        LinearLayout top = new LinearLayout(c);
        top.setGravity(Gravity.CENTER_VERTICAL);
        sw = new Switch(c);
        sw.setText("Bật EQ");
        sw.setTextColor(text);
        sw.setTextSize(TypedValue.COMPLEX_UNIT_PX, 20 * scale);
        sw.setMinHeight(56);
        top.addView(sw, new LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView reset = pill("Đặt lại", false);
        reset.setOnClickListener(new OnClickListener() {
            public void onClick(View v) { EqPanel.this.fx.reset(); refresh(); }
        });
        top.addView(reset, new LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, 56));
        addView(top);

        // hàng 2: chip kiểu sẵn (cuộn ngang)
        HorizontalScrollView hs = new HorizontalScrollView(c);
        hs.setHorizontalScrollBarEnabled(false);
        chips = new LinearLayout(c);
        hs.addView(chips);
        LayoutParams hl = new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        hl.topMargin = 6;
        addView(hs, hl);
        for (int i = 0; i < EqCurve.KEYS.length; i++) {
            final String key = EqCurve.KEYS[i];
            TextView chip = pill(EqCurve.NAMES[i], false);
            chip.setTag(key);
            chip.setOnClickListener(new OnClickListener() {
                public void onClick(View v) { EqPanel.this.fx.setPreset(key); refresh(); }
            });
            LayoutParams cl = new LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, 56);
            cl.rightMargin = 10;
            chips.addView(chip, cl);
        }
        TextView cust = pill("Tuỳ chỉnh", false);
        cust.setTag("custom");
        cust.setOnClickListener(new OnClickListener() {
            public void onClick(View v) { EqPanel.this.fx.setPreset("custom"); refresh(); }
        });
        chips.addView(cust, new LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, 56));

        // hàng 3: thanh band (trái) + 3 thanh ngang (phải)
        LinearLayout mid = new LinearLayout(c);
        mid.setGravity(Gravity.CENTER_VERTICAL);
        bands = new Bands(c);
        mid.addView(bands, new LayoutParams(0, 250, 3f));
        LinearLayout right = new LinearLayout(c);
        right.setOrientation(VERTICAL);
        right.setPadding(30, 0, 0, 0);
        bassLab = lab(); bassBar = bar(1000, "eq_bass");
        virtLab = lab(); virtBar = bar(1000, "eq_virt");
        loudLab = lab(); loudBar = bar(600, "eq_loud");
        right.addView(bassLab); right.addView(bassBar, new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 56));
        right.addView(virtLab); right.addView(virtBar, new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 56));
        right.addView(loudLab); right.addView(loudBar, new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 56));
        mid.addView(right, new LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 2f));
        LayoutParams ml = new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        ml.topMargin = 8;
        addView(mid, ml);

        note = new TextView(c);
        note.setTextColor(muted);
        note.setTypeface(tf);
        note.setTextSize(TypedValue.COMPLEX_UNIT_PX, 15 * scale);
        addView(note);

        sw.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
            public void onCheckedChanged(CompoundButton b, boolean on) {
                if (syncing) return;
                EqPanel.this.fx.setOn(on);
                refresh();
            }
        });
        refresh();
    }

    private TextView pill(String s, boolean sel) {
        TextView t = new TextView(getContext());
        t.setText(s);
        t.setGravity(Gravity.CENTER);
        t.setTypeface(tf);
        t.setTextSize(TypedValue.COMPLEX_UNIT_PX, 18 * scale);
        t.setPadding(26, 0, 26, 0);
        t.setSingleLine(true);
        style(t, sel);
        return t;
    }

    private void style(TextView t, boolean sel) {
        GradientDrawable g = new GradientDrawable();
        g.setCornerRadius(28);
        g.setColor(sel ? accent : btn);
        t.setBackground(g);
        t.setTextColor(sel ? 0xFFFFFFFF : text);
    }

    private TextView lab() {
        TextView t = new TextView(getContext());
        t.setTextColor(text);
        t.setTypeface(tf);
        t.setTextSize(TypedValue.COMPLEX_UNIT_PX, 17 * scale);
        return t;
    }

    private SeekBar bar(int max, final String pref) {
        SeekBar b = new SeekBar(getContext());
        b.setMax(max);
        b.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            public void onProgressChanged(SeekBar sb, int v, boolean user) {
                if (!user || syncing) return;
                if (sb == bassBar) fx.setBass(v); else if (sb == virtBar) fx.setVirt(v); else fx.setLoud(v);
                labels();
            }
            public void onStartTrackingTouch(SeekBar sb) { }
            public void onStopTrackingTouch(SeekBar sb) { }
        });
        return b;
    }

    private void labels() {
        bassLab.setText("Bass: " + (fx.bass() / 10) + "%");
        virtLab.setText("Không gian: " + (fx.virt() / 10) + "%");
        loudLab.setText("Tăng âm lượng: +" + String.format("%.1f", fx.loud() / 100f) + " dB");
    }

    /** Đồng bộ giao diện theo prefs. */
    private void refresh() {
        syncing = true;
        try {
            sw.setChecked(fx.isOn());
            String cur = fx.preset();
            for (int i = 0; i < chips.getChildCount(); i++) {
                TextView t = (TextView) chips.getChildAt(i);
                style(t, cur.equals(t.getTag()));
            }
            bassBar.setProgress(fx.bass()); virtBar.setProgress(fx.virt()); loudBar.setProgress(fx.loud());
            boolean lo = fx.loudSupported();
            loudLab.setVisibility(lo ? VISIBLE : GONE);
            loudBar.setVisibility(lo ? VISIBLE : GONE);
            labels();
            bands.invalidate();
            bands.setAlpha(fx.isOn() ? 1f : 0.5f);
            note.setText(fx.isOn() && !fx.globalOk()
                    ? "Box không cho chỉnh toàn hệ thống – chỉ áp dụng cho app nhạc có báo phiên âm thanh"
                    : (fx.isOn() ? "Đổi là nghe ngay." : "EQ đang tắt – bật công tắc để áp dụng."));
        } finally { syncing = false; }
    }

    /** Thanh dọc từng band: chạm / kéo để chỉnh. */
    private final class Bands extends View {
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF r = new RectF();

        Bands(Context c) { super(c); }

        private float padT() { return 26; }
        private float padB() { return 30; }

        @Override
        protected void onDraw(Canvas cv) {
            int n = fx.bandCount();
            float w = getWidth(), h = getHeight();
            float top = padT(), bot = h - padB();
            float colW = w / n;
            float lo = fx.minMb() / 100f, hi = fx.maxMb() / 100f;
            p.setTypeface(tf);
            // đường 0 dB
            float zy = bot - (0 - lo) / (hi - lo) * (bot - top);
            p.setColor(track); p.setStrokeWidth(2); p.setStyle(Paint.Style.STROKE);
            cv.drawLine(0, zy, w, zy, p);
            p.setStyle(Paint.Style.FILL);
            for (int b = 0; b < n; b++) {
                float cx = colW * (b + 0.5f);
                float tw = Math.min(26, colW * 0.35f);
                r.set(cx - tw / 2, top, cx + tw / 2, bot);
                p.setColor(track);
                cv.drawRoundRect(r, tw / 2, tw / 2, p);
                float db = fx.bandDb(b);
                float y = bot - (db - lo) / (hi - lo) * (bot - top);
                p.setColor(accent);
                r.set(cx - tw / 2, Math.min(y, zy), cx + tw / 2, Math.max(y, zy));
                cv.drawRect(r, p);
                cv.drawCircle(cx, y, tw * 0.8f, p);
                p.setTextAlign(Paint.Align.CENTER);
                p.setColor(text);
                p.setTextSize(15 * scale);
                cv.drawText((db > 0 ? "+" : "") + Math.round(db), cx, 18, p);
                p.setColor(muted);
                int hz = fx.bandCenterHz(b);
                cv.drawText(hz >= 1000 ? (hz % 1000 == 0 ? (hz / 1000) + "k" : String.format("%.1fk", hz / 1000f)) : String.valueOf(hz), cx, h - 6, p);
            }
        }

        @Override
        public boolean onTouchEvent(MotionEvent e) {
            if (!fx.isOn()) return true;
            int a = e.getActionMasked();
            if (a == MotionEvent.ACTION_DOWN) getParent().requestDisallowInterceptTouchEvent(true);
            if (a == MotionEvent.ACTION_DOWN || a == MotionEvent.ACTION_MOVE || a == MotionEvent.ACTION_UP) {
                int n = fx.bandCount();
                int b = Math.max(0, Math.min(n - 1, (int) (e.getX() / (getWidth() / (float) n))));
                float top = padT(), bot = getHeight() - padB();
                float f = 1f - Math.max(0f, Math.min(1f, (e.getY() - top) / (bot - top)));
                float lo = fx.minMb() / 100f, hi = fx.maxMb() / 100f;
                float db = Math.round(lo + f * (hi - lo));
                fx.setBandDb(b, db, a == MotionEvent.ACTION_UP);
                if (a == MotionEvent.ACTION_UP) EqPanel.this.refresh(); else invalidate();
                if (a == MotionEvent.ACTION_MOVE || a == MotionEvent.ACTION_DOWN) {
                    // chip chuyển sang "Tuỳ chỉnh" ngay khi kéo
                    for (int i = 0; i < chips.getChildCount(); i++) style((TextView) chips.getChildAt(i), "custom".equals(chips.getChildAt(i).getTag()));
                }
            }
            return true;
        }
    }
}

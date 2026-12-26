package com.lamslab.launcher;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.List;

/**
 * Mặt Radio (mặt thứ 5 của ô bên phải, chuẩn 712x580, co giãn từ 480x420 trở lên):
 * - Chừa góc phải trên 76x76 cho nút ⤢ sẵn có của HomeActivity (không tự vẽ nút này).
 * - Màu lấy hoàn toàn từ Palette (chấm trực tiếp dùng pal.heart).
 * - Sóng chỉ chuyển động khi PLAYING và đang hiện, <= 24 fps, không cấp phát trong onDraw.
 * - Vùng bấm >= 56 px, contentDescription tiếng Việt đầy đủ.
 */
public class RadioFace extends FrameLayout {

    private static final float BASE_W = 712f;
    private static final float BASE_H = 580f;
    private static final int RESERVE_TOP_RIGHT = 76;
    private static final int MIN_TOUCH_PX = 56;
    private static final long WAVE_FRAME_MS = 42L; // ~23.8 fps (<= 24 fps)

    private Palette pal;
    private final Typeface tfReg;
    private final Typeface tfBold;
    private final List<RadioLogic.Station> stations;

    private final LinearLayout rootCol;
    private final GradientDrawable cardBg;

    private final LinearLayout headerBox;
    private final TextView titleTv;
    private final LinearLayout subRow;
    private final TextView freqTv;
    private final View liveDot;
    private final GradientDrawable liveDotBg;
    private final TextView statusTv;

    private final FrameLayout midWrap;
    private final WaveView waveView;

    private final LinearLayout ctrlRow;
    private final ControlButton prevBtn;
    private final ControlButton mainBtn;
    private final ControlButton nextBtn;

    private final LinearLayout stationRow;
    private final StationTile[] tiles;

    private RadioService.State curState;
    private int curIndex;
    private float curScale = 1f;
    private boolean attached = false;

    private final RadioService.Listener svcListener = new RadioService.Listener() {
        @Override
        public void onRadioState(RadioService.State state, RadioLogic.Station station, int index) {
            curState = state;
            curIndex = index;
            refreshStateUi();
        }
    };

    public RadioFace(Context ctx, Palette pal, Typeface regular, Typeface bold) {
        super(ctx);
        this.pal = pal;
        this.tfReg = regular != null ? regular : Typeface.SANS_SERIF;
        this.tfBold = bold != null ? bold : Typeface.DEFAULT_BOLD;
        this.stations = RadioService.stations(ctx);
        this.curState = RadioService.state();
        this.curIndex = RadioService.stationIndex();

        cardBg = new GradientDrawable();
        cardBg.setShape(GradientDrawable.RECTANGLE);
        setBackground(cardBg);

        rootCol = new LinearLayout(ctx);
        rootCol.setOrientation(LinearLayout.VERTICAL);
        addView(rootCol, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        // 1. Header (chừa góc phải trên 76x76 cho nút ⤢ của HomeActivity)
        headerBox = new LinearLayout(ctx);
        headerBox.setOrientation(LinearLayout.VERTICAL);
        rootCol.addView(headerBox, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        titleTv = new TextView(ctx);
        titleTv.setTypeface(tfBold);
        titleTv.setSingleLine(true);
        titleTv.setEllipsize(TextUtils.TruncateAt.END);
        titleTv.setIncludeFontPadding(false);
        headerBox.addView(titleTv, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        subRow = new LinearLayout(ctx);
        subRow.setOrientation(LinearLayout.HORIZONTAL);
        subRow.setGravity(Gravity.CENTER_VERTICAL);
        headerBox.addView(subRow, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        freqTv = new TextView(ctx);
        freqTv.setTypeface(tfBold);
        freqTv.setSingleLine(true);
        freqTv.setIncludeFontPadding(false);
        subRow.addView(freqTv, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        liveDot = new View(ctx);
        liveDotBg = new GradientDrawable();
        liveDotBg.setShape(GradientDrawable.OVAL);
        liveDot.setBackground(liveDotBg);
        subRow.addView(liveDot, new LinearLayout.LayoutParams(12, 12));

        statusTv = new TextView(ctx);
        statusTv.setTypeface(tfBold);
        statusTv.setSingleLine(true);
        statusTv.setEllipsize(TextUtils.TruncateAt.END);
        statusTv.setIncludeFontPadding(false);
        subRow.addView(statusTv, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        // 2. Waveform giữa thẻ
        midWrap = new FrameLayout(ctx);
        LinearLayout.LayoutParams midLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f);
        rootCol.addView(midWrap, midLp);

        waveView = new WaveView(ctx);
        midWrap.addView(waveView, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT, Gravity.CENTER));

        // 3. Hàng nút điều khiển: ⏮ · Phát/Dừng · ⏭
        ctrlRow = new LinearLayout(ctx);
        ctrlRow.setOrientation(LinearLayout.HORIZONTAL);
        ctrlRow.setGravity(Gravity.CENTER);
        rootCol.addView(ctrlRow, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        prevBtn = new ControlButton(ctx, ControlButton.KIND_PREV);
        prevBtn.setContentDescription("Kênh trước");
        prevBtn.setOnClickListener(new OnClickListener() {
            @Override
            public void onClick(View v) {
                RadioService.prev(getContext());
            }
        });
        ctrlRow.addView(prevBtn);

        mainBtn = new ControlButton(ctx, ControlButton.KIND_MAIN);
        mainBtn.setContentDescription("Phát radio");
        mainBtn.setOnClickListener(new OnClickListener() {
            @Override
            public void onClick(View v) {
                RadioService.State s = RadioService.state();
                if (s == RadioService.State.PLAYING || s == RadioService.State.LOADING) {
                    RadioService.stop(getContext());
                } else {
                    RadioService.play(getContext(), curIndex);
                }
            }
        });
        ctrlRow.addView(mainBtn);

        nextBtn = new ControlButton(ctx, ControlButton.KIND_NEXT);
        nextBtn.setContentDescription("Kênh sau");
        nextBtn.setOnClickListener(new OnClickListener() {
            @Override
            public void onClick(View v) {
                RadioService.next(getContext());
            }
        });
        ctrlRow.addView(nextBtn);

        // 4. Hàng 6 ô chọn kênh
        stationRow = new LinearLayout(ctx);
        stationRow.setOrientation(LinearLayout.HORIZONTAL);
        rootCol.addView(stationRow, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        int n = stations.size();
        tiles = new StationTile[n];
        for (int i = 0; i < n; i++) {
            final int stIdx = i;
            RadioLogic.Station st = stations.get(i);
            StationTile tile = new StationTile(ctx, st, tfBold, tfReg);
            tile.setContentDescription("Chọn kênh " + st.name);
            tile.setOnClickListener(new OnClickListener() {
                @Override
                public void onClick(View v) {
                    RadioService.play(getContext(), stIdx);
                }
            });
            tiles[i] = tile;
            stationRow.addView(tile);
        }

        applyMetrics(1f);
        applyPalette();
        refreshStateUi();
    }

    /** Cập nhật bảng màu khi đổi giao diện ngày/đêm hoặc màu nhấn. */
    public void setPalette(Palette newPal) {
        if (newPal == null) return;
        this.pal = newPal;
        applyPalette();
        refreshStateUi();
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        if (w <= 0 || h <= 0) return;
        float s = Math.min(w / BASE_W, h / BASE_H);
        if (s < 0.55f) s = 0.55f;
        if (Math.abs(s - curScale) > 0.005f) {
            applyMetrics(s);
            applyPalette();
        }
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        attached = true;
        curState = RadioService.state();
        curIndex = RadioService.stationIndex();
        RadioService.setListener(svcListener);
        refreshStateUi();
    }

    @Override
    protected void onDetachedFromWindow() {
        attached = false;
        RadioService.setListener(null);
        waveView.setAnimating(false);
        super.onDetachedFromWindow();
    }

    @Override
    protected void onVisibilityChanged(View changedView, int visibility) {
        super.onVisibilityChanged(changedView, visibility);
        updateWaveAnimation();
    }

    @Override
    protected void onWindowVisibilityChanged(int visibility) {
        super.onWindowVisibilityChanged(visibility);
        updateWaveAnimation();
    }

    private void applyMetrics(float s) {
        curScale = s;
        int padH = Math.round(28f * s);
        int padTop = Math.round(26f * s);
        int padBot = Math.round(24f * s);
        rootCol.setPadding(padH, padTop, padH, padBot);
        cardBg.setCornerRadius(20f * s);

        // Chừa góc phải trên đúng 76x76 cho nút ⤢ sẵn có của HomeActivity
        int reserveRight = Math.max(0, RESERVE_TOP_RIGHT - padH);
        LinearLayout.LayoutParams hlp = (LinearLayout.LayoutParams) headerBox.getLayoutParams();
        hlp.rightMargin = reserveRight;
        headerBox.setLayoutParams(hlp);

        titleTv.setTextSize(TypedValue.COMPLEX_UNIT_PX, 40f * s);
        freqTv.setTextSize(TypedValue.COMPLEX_UNIT_PX, 23f * s);
        statusTv.setTextSize(TypedValue.COMPLEX_UNIT_PX, 23f * s);

        LinearLayout.LayoutParams slp = (LinearLayout.LayoutParams) subRow.getLayoutParams();
        slp.topMargin = Math.round(8f * s);
        subRow.setLayoutParams(slp);

        int dotSz = Math.max(8, Math.round(12f * s));
        LinearLayout.LayoutParams dlp = (LinearLayout.LayoutParams) liveDot.getLayoutParams();
        dlp.width = dotSz;
        dlp.height = dotSz;
        dlp.rightMargin = Math.round(8f * s);
        liveDot.setLayoutParams(dlp);

        waveView.setScale(s);

        int sideBtnSz = Math.max(MIN_TOUCH_PX, Math.round(84f * s));
        int mainBtnSz = Math.max(MIN_TOUCH_PX, Math.round(112f * s));
        int btnGap = Math.round(44f * s);

        LinearLayout.LayoutParams crLp = (LinearLayout.LayoutParams) ctrlRow.getLayoutParams();
        crLp.bottomMargin = Math.round(26f * s);
        ctrlRow.setLayoutParams(crLp);

        LinearLayout.LayoutParams pLp = new LinearLayout.LayoutParams(sideBtnSz, sideBtnSz);
        prevBtn.setLayoutParams(pLp);
        prevBtn.setScale(s);

        LinearLayout.LayoutParams mLp = new LinearLayout.LayoutParams(mainBtnSz, mainBtnSz);
        mLp.leftMargin = btnGap;
        mLp.rightMargin = btnGap;
        mainBtn.setLayoutParams(mLp);
        mainBtn.setScale(s);

        LinearLayout.LayoutParams nLp = new LinearLayout.LayoutParams(sideBtnSz, sideBtnSz);
        nextBtn.setLayoutParams(nLp);
        nextBtn.setScale(s);

        int tileH = Math.max(MIN_TOUCH_PX, Math.round(112f * s));
        int tileGap = Math.round(10f * s);
        for (int i = 0; i < tiles.length; i++) {
            LinearLayout.LayoutParams tLp = new LinearLayout.LayoutParams(0, tileH, 1f);
            if (i > 0) tLp.leftMargin = tileGap;
            tiles[i].setLayoutParams(tLp);
            tiles[i].applyMetrics(s);
        }
    }

    private void applyPalette() {
        cardBg.setColor(pal.card);
        cardBg.setStroke(Math.max(1, Math.round(1f * curScale)), pal.border);
        titleTv.setTextColor(pal.text);
        liveDotBg.setColor(pal.heart);

        prevBtn.setColors(pal.btn, pal.text);
        nextBtn.setColors(pal.btn, pal.text);
        mainBtn.setColors(pal.accent, pal.onAccent);

        waveView.setColors(pal.accent, pal.muted);

        for (int i = 0; i < tiles.length; i++) {
            tiles[i].applyColors(pal, i == curIndex, curScale);
        }
    }

    private void refreshStateUi() {
        int idx = RadioLogic.clampIndex(curIndex, stations.size());
        curIndex = idx;
        RadioLogic.Station st = stations.get(idx);
        titleTv.setText(st.name);
        freqTv.setText(st.freq + " · ");

        if (curState == RadioService.State.PLAYING) {
            liveDot.setVisibility(View.VISIBLE);
            statusTv.setText("TRỰC TIẾP");
            freqTv.setTextColor(pal.muted);
            statusTv.setTextColor(pal.muted);
            mainBtn.setPlayState(ControlButton.STATE_PLAYING);
            mainBtn.setContentDescription("Dừng radio");
        } else if (curState == RadioService.State.LOADING) {
            liveDot.setVisibility(View.GONE);
            statusTv.setText("Đang nối…");
            freqTv.setTextColor(pal.amber);
            statusTv.setTextColor(pal.amber);
            mainBtn.setPlayState(ControlButton.STATE_LOADING);
            mainBtn.setContentDescription("Đang kết nối radio, chạm để dừng");
        } else if (curState == RadioService.State.LOST) {
            liveDot.setVisibility(View.GONE);
            statusTv.setText("Mất sóng · tự nối lại");
            freqTv.setTextColor(pal.amber);
            statusTv.setTextColor(pal.amber);
            mainBtn.setPlayState(ControlButton.STATE_PAUSED);
            mainBtn.setContentDescription("Mất sóng, chạm để kết nối lại");
        } else {
            liveDot.setVisibility(View.GONE);
            statusTv.setText(curState == RadioService.State.STOPPED ? "Đã dừng" : "Chạm để nghe");
            freqTv.setTextColor(pal.muted);
            statusTv.setTextColor(pal.muted);
            mainBtn.setPlayState(ControlButton.STATE_PAUSED);
            mainBtn.setContentDescription("Phát radio");
        }

        waveView.setPlaying(curState == RadioService.State.PLAYING);
        updateWaveAnimation();

        for (int i = 0; i < tiles.length; i++) {
            tiles[i].applyColors(pal, i == idx, curScale);
        }
    }

    private void updateWaveAnimation() {
        boolean visible = attached && getWindowVisibility() == View.VISIBLE && isShown();
        waveView.setAnimating(visible && curState == RadioService.State.PLAYING);
    }

    // ── Waveform View: 19 thanh sóng, <= 24 fps, không cấp phát trong onDraw ──

    private static final class WaveView extends View {
        private static final int[] BASE_H_PX = {
            18, 34, 52, 40, 64, 46, 30, 56, 70, 48, 28, 42, 60, 36, 22, 44, 58, 32, 20
        };
        private static final float[] PHASES = {
            0.0f, 0.7f, 1.4f, 2.1f, 0.4f, 1.9f, 2.8f, 0.9f, 1.5f, 2.5f,
            0.3f, 1.2f, 2.3f, 0.8f, 1.7f, 2.9f, 0.5f, 1.6f, 2.4f
        };
        private static final float[] SPEEDS = {
            2.4f, 3.1f, 2.7f, 3.5f, 2.2f, 3.3f, 2.9f, 2.6f, 2.1f, 3.2f,
            2.8f, 3.4f, 2.5f, 3.0f, 2.3f, 3.1f, 2.6f, 3.3f, 2.7f
        };

        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF rect = new RectF();
        private float scale = 1f;
        private int accentColor;
        private int idleColor;
        private boolean playing = false;
        private boolean animating = false;
        private float phaseT = 0f;

        private final Runnable tick = new Runnable() {
            @Override
            public void run() {
                if (!animating) return;
                phaseT += 0.14f;
                if (phaseT > 628.3185f) phaseT -= 628.3185f;
                invalidate();
                postDelayed(this, WAVE_FRAME_MS);
            }
        };

        WaveView(Context ctx) {
            super(ctx);
            paint.setStyle(Paint.Style.FILL);
        }

        void setScale(float s) {
            scale = s;
            invalidate();
        }

        void setColors(int accent, int muted) {
            accentColor = accent;
            idleColor = (muted & 0x00FFFFFF) | 0x80000000;
            invalidate();
        }

        void setPlaying(boolean isPlaying) {
            if (playing != isPlaying) {
                playing = isPlaying;
                invalidate();
            }
        }

        void setAnimating(boolean run) {
            if (animating == run) return;
            animating = run;
            removeCallbacks(tick);
            if (animating) {
                postDelayed(tick, WAVE_FRAME_MS);
            }
        }

        @Override
        protected void onDraw(Canvas c) {
            int w = getWidth();
            int h = getHeight();
            if (w <= 0 || h <= 0) return;

            int count = BASE_H_PX.length;
            float barW = 9f * scale;
            float gap = 11f * scale;
            float totalW = count * barW + (count - 1) * gap;
            if (totalW > w) {
                float k = w / totalW;
                barW *= k;
                gap *= k;
                totalW = w;
            }
            float startX = (w - totalW) * 0.5f;
            float cy = h * 0.5f;
            float radius = barW * 0.5f;
            float maxBarH = Math.min(h * 0.92f, 76f * scale);
            float dotH = Math.max(4f, 6f * scale);

            paint.setColor(playing ? accentColor : idleColor);

            for (int i = 0; i < count; i++) {
                float bh;
                if (playing) {
                    float wave = 0.68f + 0.32f * (float) Math.sin(phaseT * SPEEDS[i] + PHASES[i]);
                    bh = BASE_H_PX[i] * scale * wave;
                    if (bh < dotH) bh = dotH;
                    if (bh > maxBarH) bh = maxBarH;
                } else {
                    bh = dotH;
                }
                float left = startX + i * (barW + gap);
                float halfH = bh * 0.5f;
                rect.set(left, cy - halfH, left + barW, cy + halfH);
                c.drawRoundRect(rect, radius, radius, paint);
            }
        }
    }

    // ── Nút điều khiển tròn (Prev / Main / Next), vẽ vector không cấp phát trong onDraw ──

    private static final class ControlButton extends View {
        static final int KIND_PREV = 0;
        static final int KIND_MAIN = 1;
        static final int KIND_NEXT = 2;

        static final int STATE_PAUSED = 0;
        static final int STATE_PLAYING = 1;
        static final int STATE_LOADING = 2;

        private final int kind;
        private final Paint bgPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint fgPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint ringPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path iconPath = new Path();
        private final RectF arcRect = new RectF();
        private int playState = STATE_PAUSED;
        private float scale = 1f;

        ControlButton(Context ctx, int kind) {
            super(ctx);
            this.kind = kind;
            setClickable(true);
            setFocusable(true);
            bgPaint.setStyle(Paint.Style.FILL);
            fgPaint.setStyle(Paint.Style.FILL);
            ringPaint.setStyle(Paint.Style.STROKE);
            ringPaint.setStrokeCap(Paint.Cap.ROUND);
        }

        void setScale(float s) {
            scale = s;
            invalidate();
        }

        void setColors(int bg, int fg) {
            bgPaint.setColor(bg);
            fgPaint.setColor(fg);
            ringPaint.setColor(fg);
            invalidate();
        }

        void setPlayState(int st) {
            if (playState != st) {
                playState = st;
                invalidate();
            }
        }

        @Override
        protected void drawableStateChanged() {
            super.drawableStateChanged();
            setAlpha(isPressed() ? 0.78f : 1.0f);
        }

        @Override
        protected void onDraw(Canvas c) {
            int w = getWidth();
            int h = getHeight();
            if (w <= 0 || h <= 0) return;

            float cx = w * 0.5f;
            float cy = h * 0.5f;
            float r = Math.min(w, h) * 0.5f;
            c.drawCircle(cx, cy, r, bgPaint);

            if (kind == KIND_MAIN && playState == STATE_LOADING) {
                float ringR = 20f * scale;
                float sw = Math.max(3f, 6f * scale);
                ringPaint.setStrokeWidth(sw);
                arcRect.set(cx - ringR, cy - ringR, cx + ringR, cy + ringR);
                c.drawArc(arcRect, 35f, 290f, false, ringPaint);
                return;
            }

            float iconSz = (kind == KIND_MAIN ? 54f : 38f) * scale;
            float u = iconSz / 24f;
            float ox = cx - iconSz * 0.5f;
            float oy = cy - iconSz * 0.5f;

            iconPath.reset();
            if (kind == KIND_PREV) {
                // M6 5h2v14H6z + M20 5v14L9 12z
                iconPath.addRect(ox + 6f * u, oy + 5f * u, ox + 8f * u, oy + 19f * u, Path.Direction.CW);
                iconPath.moveTo(ox + 20f * u, oy + 5f * u);
                iconPath.lineTo(ox + 20f * u, oy + 19f * u);
                iconPath.lineTo(ox + 9f * u, oy + 12f * u);
                iconPath.close();
            } else if (kind == KIND_NEXT) {
                // M16 5h2v14h-2z + M4 5v14l11-7z
                iconPath.addRect(ox + 16f * u, oy + 5f * u, ox + 18f * u, oy + 19f * u, Path.Direction.CW);
                iconPath.moveTo(ox + 4f * u, oy + 5f * u);
                iconPath.lineTo(ox + 4f * u, oy + 19f * u);
                iconPath.lineTo(ox + 15f * u, oy + 12f * u);
                iconPath.close();
            } else if (playState == STATE_PLAYING) {
                // Pause: M7 5h4v14H7z + M13 5h4v14h-4z
                iconPath.addRect(ox + 7f * u, oy + 5f * u, ox + 11f * u, oy + 19f * u, Path.Direction.CW);
                iconPath.addRect(ox + 13f * u, oy + 5f * u, ox + 17f * u, oy + 19f * u, Path.Direction.CW);
            } else {
                // Play: M8 5v14l11-7z
                iconPath.moveTo(ox + 8f * u, oy + 5f * u);
                iconPath.lineTo(ox + 8f * u, oy + 19f * u);
                iconPath.lineTo(ox + 19f * u, oy + 12f * u);
                iconPath.close();
            }
            c.drawPath(iconPath, fgPaint);
        }
    }

    // ── Ô chọn kênh (6 ô phía dưới) ──

    private static final class StationTile extends LinearLayout {
        private final GradientDrawable bg = new GradientDrawable();
        private final TextView shortTv;
        private final TextView nameTv;

        StationTile(Context ctx, RadioLogic.Station st, Typeface bold, Typeface reg) {
            super(ctx);
            setOrientation(VERTICAL);
            setGravity(Gravity.CENTER);
            setClickable(true);
            setFocusable(true);
            bg.setShape(GradientDrawable.RECTANGLE);
            setBackground(bg);

            shortTv = new TextView(ctx);
            shortTv.setTypeface(bold);
            shortTv.setText(st.shortLabel);
            shortTv.setSingleLine(true);
            shortTv.setIncludeFontPadding(false);
            shortTv.setGravity(Gravity.CENTER);
            addView(shortTv, new LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));

            nameTv = new TextView(ctx);
            nameTv.setTypeface(reg);
            nameTv.setText(st.name);
            nameTv.setMaxLines(2);
            nameTv.setEllipsize(TextUtils.TruncateAt.END);
            nameTv.setIncludeFontPadding(false);
            nameTv.setGravity(Gravity.CENTER);
            nameTv.setLineSpacing(0f, 1.15f);
            addView(nameTv, new LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        }

        void applyMetrics(float s) {
            bg.setCornerRadius(16f * s);
            int padH = Math.round(4f * s);
            setPadding(padH, 0, padH, 0);
            shortTv.setTextSize(TypedValue.COMPLEX_UNIT_PX, 30f * s);
            nameTv.setTextSize(TypedValue.COMPLEX_UNIT_PX, 17f * s);
            LayoutParams nlp = (LayoutParams) nameTv.getLayoutParams();
            nlp.topMargin = Math.round(6f * s);
            nameTv.setLayoutParams(nlp);
        }

        void applyColors(Palette pal, boolean selected, float s) {
            bg.setColor(pal.btn);
            int stroke = selected ? Math.max(2, Math.round(3f * s)) : 0;
            bg.setStroke(stroke, selected ? pal.accent : 0);
            shortTv.setTextColor(selected ? pal.accent : pal.text);
            nameTv.setTextColor(selected ? pal.text : pal.muted);
        }

        @Override
        protected void drawableStateChanged() {
            super.drawableStateChanged();
            setAlpha(isPressed() ? 0.78f : 1.0f);
        }
    }
}

package com.lamslab.launcher;

import android.content.Context;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * Màn hình "Động cơ" hoàn chỉnh (gói T06 sẽ gắn vào HomeActivity):
 * - Thanh tiêu đề: nút "←" quay lại, tiêu đề "Động cơ", nút bật/tắt chế độ thử (demo).
 * - Trung tâm: EngineView (mô phỏng 4 xi lanh 1-3-4-2 + highlight bỏ máy).
 * - Hàng chân trang: ghi chú nguồn dữ liệu OBDb & trạng thái bộ đếm bỏ máy.
 */
public class EngineScreen extends LinearLayout {
    public interface Callback {
        void onBack();
    }

    private final TextView backBtn;
    private final TextView titleView;
    private final TextView demoBtn;
    private final EngineView engineView;
    private final TextView sourceNote;

    private int colBg, colCard, colText, colMuted, colAccent, colBtn, colTrack, colBorder, colAmber, colDanger;
    private boolean dayMode;

    /**
     * Dựng màn hình "Động cơ" theo bảng màu Palette của launcher.
     * Trả về EngineScreen (là một View) để HomeActivity gắn trực tiếp và gọi {@link #update(EngineModel.Sample)}.
     */
    public static EngineScreen build(Context ctx, Palette pal, Callback onBack) {
        Palette p = pal != null ? pal : new Palette(false, 0);
        return build(ctx, p.bg, p.card, p.text, p.muted, p.accent, p.btn, p.track,
                p.border, p.amber, 0xFFFF3B3B, p.day, onBack);
    }

    /** Dựng màn hình "Động cơ" với các mã màu int truyền trực tiếp. */
    public static EngineScreen build(Context ctx, int bg, int card, int text, int muted,
                                     int accent, int btn, int track, int border,
                                     int amber, int danger, boolean day, Callback onBack) {
        return new EngineScreen(ctx, bg, card, text, muted, accent, btn, track, border, amber, danger, day, onBack);
    }

    /** Tiện ích gọi tĩnh nếu caller chỉ giữ tham chiếu View từ {@link #build}. */
    public static void update(View screen, EngineModel.Sample sample) {
        if (screen instanceof EngineScreen) {
            ((EngineScreen) screen).update(sample);
        }
    }

    private EngineScreen(Context ctx, int bg, int card, int text, int muted,
                         int accent, int btn, int track, int border,
                         int amber, int danger, boolean day, final Callback onBack) {
        super(ctx);
        setOrientation(VERTICAL);
        setLayoutParams(new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        int pH = dp(ctx, 14);
        int pV = dp(ctx, 10);
        setPadding(pH, pV, pH, pV);

        // 1. Thanh tiêu đề: nút ← quay lại + tiêu đề "Động cơ" + nút chế độ thử
        LinearLayout header = new LinearLayout(ctx);
        header.setOrientation(HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        LayoutParams headerLp = new LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        headerLp.bottomMargin = dp(ctx, 6);

        backBtn = new TextView(ctx);
        backBtn.setText("←");
        backBtn.setContentDescription("Quay lại");
        backBtn.setGravity(Gravity.CENTER);
        backBtn.setTypeface(Typeface.DEFAULT_BOLD);
        backBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 22f);
        backBtn.setMinWidth(dp(ctx, 52));
        backBtn.setMinHeight(dp(ctx, 48));
        backBtn.setPadding(dp(ctx, 14), dp(ctx, 6), dp(ctx, 14), dp(ctx, 6));
        backBtn.setOnClickListener(new OnClickListener() {
            @Override
            public void onClick(View v) {
                if (onBack != null) onBack.onBack();
            }
        });
        LayoutParams backLp = new LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        backLp.rightMargin = dp(ctx, 12);
        header.addView(backBtn, backLp);

        titleView = new TextView(ctx);
        titleView.setText("Động cơ");
        titleView.setTypeface(Typeface.DEFAULT_BOLD);
        titleView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 22f);
        titleView.setSingleLine(true);
        LayoutParams titleLp = new LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        header.addView(titleView, titleLp);

        demoBtn = new TextView(ctx);
        demoBtn.setGravity(Gravity.CENTER);
        demoBtn.setTypeface(Typeface.DEFAULT_BOLD);
        demoBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f);
        demoBtn.setMinHeight(dp(ctx, 44));
        demoBtn.setPadding(dp(ctx, 14), dp(ctx, 8), dp(ctx, 14), dp(ctx, 8));
        demoBtn.setOnClickListener(new OnClickListener() {
            @Override
            public void onClick(View v) {
                setDemoMode(!engineView.isDemoMode());
            }
        });
        header.addView(demoBtn, new LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        addView(header, headerLp);

        // 2. Trung tâm: EngineView mô phỏng 4 xi lanh
        engineView = new EngineView(ctx);
        LayoutParams evLp = new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f);
        addView(engineView, evLp);

        // 3. Hàng ghi chú nguồn dữ liệu (chữ >= 16sp)
        sourceNote = new TextView(ctx);
        sourceNote.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f);
        sourceNote.setGravity(Gravity.CENTER_VERTICAL);
        LayoutParams noteLp = new LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        noteLp.topMargin = dp(ctx, 6);
        addView(sourceNote, noteLp);

        applyColors(bg, card, text, muted, accent, btn, track, border, amber, danger, day);
        refreshFooterAndDemo();
    }

    /** Cập nhật mẫu OBD mới nhất vào mô hình & giao diện. */
    public void update(EngineModel.Sample sample) {
        engineView.updateSample(sample);
        refreshFooterAndDemo();
    }

    /** Đổi bảng màu trực tiếp khi launcher chuyển ngày/đêm hoặc màu nhấn. */
    public void setPalette(Palette pal) {
        if (pal == null) return;
        applyColors(pal.bg, pal.card, pal.text, pal.muted, pal.accent, pal.btn, pal.track,
                pal.border, pal.amber, 0xFFFF3B3B, pal.day);
    }

    /** Bật/tắt chế độ demo (800–3000 v/ph + bỏ máy giả xi lanh 3) để QA chụp màn. */
    public void setDemoMode(boolean enabled) {
        engineView.setDemoMode(enabled);
        refreshFooterAndDemo();
    }

    public boolean isDemoMode() {
        return engineView.isDemoMode();
    }

    public EngineView getEngineView() {
        return engineView;
    }

    public EngineModel getModel() {
        return engineView.getModel();
    }

    public void setTypeface(Typeface bold, Typeface regular) {
        if (bold != null) {
            backBtn.setTypeface(bold);
            titleView.setTypeface(bold);
            demoBtn.setTypeface(bold);
        }
        if (regular != null) {
            sourceNote.setTypeface(regular);
        }
        engineView.setTypeface(bold, regular);
    }

    private void applyColors(int bg, int card, int text, int muted, int accent,
                             int btn, int track, int border, int amber, int danger, boolean day) {
        this.colBg = bg;
        this.colCard = card;
        this.colText = text;
        this.colMuted = muted;
        this.colAccent = accent;
        this.colBtn = btn;
        this.colTrack = track;
        this.colBorder = border;
        this.colAmber = amber;
        this.colDanger = danger;
        this.dayMode = day;

        setBackgroundColor(colBg);
        titleView.setTextColor(colText);
        backBtn.setTextColor(colText);
        backBtn.setBackground(pillBg(colBtn, colBorder, dp(getContext(), 12)));

        engineView.setColors(colBg, colCard, colText, colMuted, colAccent,
                colTrack, colBorder, colAmber, colDanger, dayMode);
        refreshFooterAndDemo();
    }

    private void refreshFooterAndDemo() {
        boolean demo = engineView.isDemoMode();
        Context ctx = getContext();
        if (demo) {
            demoBtn.setText("Đang mô phỏng");
            demoBtn.setTextColor(dayMode ? 0xFFFFFFFF : 0xFF06121C);
            demoBtn.setBackground(pillBg(colAccent, colAccent, dp(ctx, 12)));
            sourceNote.setTextColor(colAmber);
            sourceNote.setText("Chế độ mô phỏng 800–3000 v/ph (bỏ máy giả xi lanh 3) · Thứ tự nổ 1-3-4-2");
        } else {
            demoBtn.setText("Mô phỏng");
            demoBtn.setTextColor(colText);
            demoBtn.setBackground(pillBg(colBtn, colBorder, dp(ctx, 12)));
            if (engineView.getModel().isNoMisfireData()) {
                sourceNote.setTextColor(colAmber);
                sourceNote.setText("Hộp máy chưa trả bộ đếm bỏ máy · Nguồn: 7E0 (22E00D bỏ máy · 22E00A kích nổ · 22E002 phun)");
            } else {
                sourceNote.setTextColor(colMuted);
                sourceNote.setText("Nguồn: Hộp máy 7E0 (22E00D bỏ máy · 22E00A kích nổ · 22E002 phun xăng) · Thứ tự nổ 1-3-4-2");
            }
        }
    }

    private static GradientDrawable pillBg(int fillColor, int strokeColor, int radiusPx) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(fillColor);
        d.setCornerRadius(radiusPx);
        d.setStroke(2, strokeColor);
        return d;
    }

    private static int dp(Context ctx, int v) {
        return Math.round(v * ctx.getResources().getDisplayMetrics().density);
    }
}

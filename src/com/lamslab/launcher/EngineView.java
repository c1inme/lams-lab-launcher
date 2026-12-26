package com.lamslab.launcher;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.os.SystemClock;
import android.view.View;

import java.util.Locale;

/**
 * View tuỳ biến vẽ mặt cắt động cơ 4 xi lanh thẳng hàng nhìn ngang:
 * - Khối máy, 4 xi lanh, piston, tay biên, trục khuỷu quay đồng bộ theo vòng tua thật (giảm tốc hiển thị).
 * - Tia lửa bugi + ánh cháy buồng đốt loé đúng thứ tự nổ 1-3-4-2.
 * - Xi lanh bỏ máy nháy đỏ viền/nền + huy hiệu "Bỏ máy ×n" giữ 5 giây.
 * - Góc trên: vòng tua, tải động cơ (hoặc MAP), nhiệt nước làm mát, trạng thái bộ đếm bỏ máy.
 * - Dưới mỗi xi lanh: thời gian phun (ms) + góc trễ kích nổ (nếu có).
 * - Animation bằng postInvalidateOnAnimation(), dừng hẳn khi view ẩn hoặc tách khỏi cửa sổ.
 */
public class EngineView extends View {
    private static final int GREEN = 0xFF2FD37A;
    private static final int SPARK_CORE = 0xFFFFFFFF;
    private static final int SPARK_HALO = 0xFF7CE8FF;
    private static final int COMBUST_HOT = 0xFFFFB733;
    private static final int COMBUST_DEEP = 0xFFFF5E1A;
    private static final int INTAKE_TINT = 0xFF3DA9FC;
    private static final int COMPRESS_TINT = 0xFF6366F1;
    private static final int EXHAUST_TINT = 0xFF94A3B8;

    private final EngineModel model;

    // Màu theo Palette (có giá trị mặc định chế độ đêm)
    private boolean dayMode = false;
    private int colBg = 0xFF0A0C10;
    private int colCard = 0xD9151A22;
    private int colText = 0xFFF2F5F8;
    private int colMuted = 0xFFA9B4C2;
    private int colAccent = 0xFF3DA9FC;
    private int colTrack = 0xFF262E3A;
    private int colBorder = 0x24FFFFFF;
    private int colAmber = 0xFFF5A524;
    private int colDanger = 0xFFFF3B3B;

    private Typeface tfBold = Typeface.DEFAULT_BOLD;
    private Typeface tfRegular = Typeface.DEFAULT;

    // Paint & hình học cấp phát sẵn (không cấp phát mới trong onDraw)
    private final Paint fillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint strokePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint metalPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint pistonPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint glowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint textPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint subTextPaint = new Paint(Paint.ANTI_ALIAS_FLAG);

    private final RectF rect = new RectF();
    private final RectF blockRect = new RectF();
    private final RectF boreRect = new RectF();
    private final RectF bayRect = new RectF();
    private final RectF pillRect = new RectF();
    private final Path sparkPath = new Path();

    private Shader blockShader;
    private Shader pistonShader;
    private float cachedBlockTop, cachedBlockBottom;
    private float cachedPistonW;
    private boolean shaderDirty = true;

    private boolean attached = false;
    private boolean windowVisible = true;
    private long lastFrameMs = 0L;

    public EngineView(Context context) {
        this(context, new EngineModel());
    }

    public EngineView(Context context, EngineModel model) {
        super(context);
        this.model = model != null ? model : new EngineModel();

        fillPaint.setStyle(Paint.Style.FILL);
        strokePaint.setStyle(Paint.Style.STROKE);
        strokePaint.setStrokeCap(Paint.Cap.ROUND);
        strokePaint.setStrokeJoin(Paint.Join.ROUND);
        metalPaint.setStyle(Paint.Style.FILL);
        pistonPaint.setStyle(Paint.Style.FILL);
        glowPaint.setStyle(Paint.Style.FILL);
        textPaint.setTextAlign(Paint.Align.CENTER);
        subTextPaint.setTextAlign(Paint.Align.CENTER);
    }

    public EngineModel getModel() {
        return model;
    }

    /** Đặt bảng màu trực tiếp từ Palette của launcher. */
    public void setPalette(Palette pal) {
        if (pal == null) return;
        setColors(pal.bg, pal.card, pal.text, pal.muted, pal.accent,
                pal.track, pal.border, pal.amber, 0xFFFF3B3B, pal.day);
    }

    /** Đặt màu thủ công theo int (truyền từ pal.*). */
    public void setColors(int bg, int card, int text, int muted, int accent,
                          int track, int border, int amber, int danger, boolean day) {
        this.colBg = bg;
        this.colCard = card;
        this.colText = text;
        this.colMuted = muted;
        this.colAccent = accent;
        this.colTrack = track;
        this.colBorder = border;
        this.colAmber = amber;
        this.colDanger = danger;
        this.dayMode = day;
        this.shaderDirty = true;
        invalidate();
    }

    public void setTypeface(Typeface bold, Typeface regular) {
        if (bold != null) tfBold = bold;
        if (regular != null) tfRegular = regular;
        invalidate();
    }

    /** Cập nhật mẫu dữ liệu OBD mới và đánh thức animation nếu cần. */
    public void updateSample(EngineModel.Sample sample) {
        long now = SystemClock.uptimeMillis();
        model.update(sample, now);
        wakeIfNeeded();
    }

    /** Bật/tắt chế độ demo mô phỏng 800–3000 v/ph + bỏ máy xi lanh 3. */
    public void setDemoMode(boolean enabled) {
        long now = SystemClock.uptimeMillis();
        model.setDemoMode(enabled, now);
        lastFrameMs = now;
        wakeIfNeeded();
    }

    public boolean isDemoMode() {
        return model.isDemoMode();
    }

    private boolean isViewVisible() {
        return attached && windowVisible && getVisibility() == VISIBLE;
    }

    private boolean shouldAnimate(long nowMs) {
        if (!isViewVisible()) return false;
        return model.isDemoMode()
                || model.getRpm() > 0.0
                || model.hasActiveMisfireHighlight(nowMs);
    }

    private void wakeIfNeeded() {
        if (isViewVisible()) {
            postInvalidateOnAnimation();
        }
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        attached = true;
        windowVisible = (getWindowVisibility() == VISIBLE);
        lastFrameMs = 0L;
        wakeIfNeeded();
    }

    @Override
    protected void onDetachedFromWindow() {
        attached = false;
        lastFrameMs = 0L;
        super.onDetachedFromWindow();
    }

    @Override
    protected void onWindowVisibilityChanged(int visibility) {
        super.onWindowVisibilityChanged(visibility);
        windowVisible = (visibility == VISIBLE);
        if (windowVisible) {
            lastFrameMs = 0L;
            wakeIfNeeded();
        }
    }

    @Override
    protected void onVisibilityChanged(View changedView, int visibility) {
        super.onVisibilityChanged(changedView, visibility);
        if (visibility == VISIBLE && isViewVisible()) {
            lastFrameMs = 0L;
            wakeIfNeeded();
        }
    }

    @Override
    protected void onDraw(Canvas canvas) {
        int w = getWidth();
        int h = getHeight();
        if (w <= 0 || h <= 0) return;

        long now = SystemClock.uptimeMillis();
        if (lastFrameMs > 0L) {
            long dt = now - lastFrameMs;
            if (dt > 0L) {
                // Chặn bước nhảy lớn sau khi tạm ẩn màn hình
                long cappedDt = Math.min(dt, 100L);
                if (model.isDemoMode()) {
                    model.step(now);
                } else {
                    model.advance(cappedDt / 1000.0);
                }
            }
        } else {
            model.step(now);
        }
        lastFrameMs = now;

        float dp = getResources().getDisplayMetrics().density;
        float sp = getResources().getDisplayMetrics().scaledDensity;
        float minTextPx = 16f * sp;
        boolean narrow = (w / dp) < 640f;
        boolean compactH = (h / dp) < 420f;

        float padX = Math.max(8f * dp, w * 0.018f);
        float padY = Math.max(6f * dp, h * 0.018f);

        // 1. Vẽ dải thông số góc trên (vòng tua, tải, nhiệt nước + trạng thái bỏ máy)
        float topAreaH = drawTopTelemetry(canvas, w, padX, padY, dp, sp, minTextPx, narrow, now);

        // 2. Tính vùng khối động cơ (giữa) và vùng thông số dưới mỗi xi lanh
        float bottomInfoH = Math.max(minTextPx * (compactH ? 3.2f : 3.9f), 64f * dp);
        float blockTop = padY + topAreaH + 8f * dp;
        float blockBottom = h - padY - bottomInfoH;
        if (blockBottom - blockTop < 120f * dp) {
            blockBottom = Math.max(blockTop + 100f * dp, h - padY - minTextPx * 2.5f);
        }

        blockRect.set(padX, blockTop, w - padX, blockBottom);
        drawEngineBlock(canvas, blockRect, dp, sp, minTextPx, narrow, now);

        // 3. Vẽ thông số dưới từng xi lanh (phun xăng, kích nổ, huy hiệu bỏ máy)
        drawCylinderFooter(canvas, blockRect.left, blockRect.right, blockBottom + 6f * dp,
                h - padY, dp, minTextPx, narrow, now);

        // 4. Lên lịch khung tiếp theo chỉ khi đang hiển thị và còn chuyển động / nháy cảnh báo
        if (shouldAnimate(now)) {
            postInvalidateOnAnimation();
        }
    }

    private float drawTopTelemetry(Canvas c, int w, float padX, float padY,
                                   float dp, float sp, float minTextPx, boolean narrow, long now) {
        float valSize = Math.max(minTextPx, (narrow ? 17f : 20f) * sp);
        float lblSize = Math.max(minTextPx, (narrow ? 16f : 16f) * sp);
        float pillH = Math.max(valSize + lblSize + 14f * dp, 52f * dp);
        float gap = 8f * dp;
        float availW = w - padX * 2f;

        // 3 thẻ thông số chính: Vòng tua | Tải/MAP | Nước máy (+ thẻ trạng thái ở màn rộng)
        boolean showStatusInline = !narrow && availW >= 740f * dp;
        int cols = showStatusInline ? 4 : 3;
        float cardW = (availW - gap * (cols - 1)) / cols;
        float yTop = padY;

        // Thẻ 1: Vòng tua
        double rawRpm = model.getRawRpm();
        String rpmText = isFinite(rawRpm) ? String.format(Locale.US, "%,.0f v/ph", Math.max(0.0, rawRpm)) : "--- v/ph";
        int rpmColor = colText;
        if (isFinite(rawRpm)) {
            if (rawRpm >= 6000.0) rpmColor = colDanger;
            else if (rawRpm >= 4800.0) rpmColor = colAmber;
            else if (rawRpm > 0.0) rpmColor = dayMode ? colAccent : GREEN;
        }
        drawMetricPill(c, padX, yTop, cardW, pillH, "Vòng tua", rpmText, rpmColor, lblSize, valSize, dp);

        // Thẻ 2: Tải động cơ (ưu tiên %, dự phòng MAP kPa)
        double load = model.getLoadPct();
        double map = model.getMapKpa();
        String loadLabel = "Tải máy";
        String loadText = "---";
        int loadColor = colText;
        if (isFinite(load)) {
            loadText = String.format(Locale.US, "%.0f%%", load);
            if (load >= 85.0) loadColor = colAmber;
        } else if (isFinite(map)) {
            loadLabel = "Áp suất hút";
            loadText = String.format(Locale.US, "%.0f kPa", map);
        }
        drawMetricPill(c, padX + (cardW + gap), yTop, cardW, pillH, loadLabel, loadText, loadColor, lblSize, valSize, dp);

        // Thẻ 3: Nhiệt nước làm mát
        double coolant = model.getCoolantC();
        String coolText = isFinite(coolant) ? String.format(Locale.US, "%.0f°C", coolant) : "---";
        int coolColor = colText;
        if (isFinite(coolant)) {
            if (coolant >= CarProfile.get().th("coolant_view_danger_c", 110.0)) coolColor = colDanger;   // 2.3.24: ngưỡng theo hồ sơ xe
            else if (coolant >= CarProfile.get().th("coolant_view_warn_c", 102.0)) coolColor = colAmber;
            else if (coolant < CarProfile.get().th("coolant_view_cold_c", 50.0)) coolColor = colAccent;
        }
        drawMetricPill(c, padX + 2f * (cardW + gap), yTop, cardW, pillH, "Nước máy", coolText, coolColor, lblSize, valSize, dp);

        boolean activeMisfire = model.hasActiveMisfireHighlight(now);
        boolean noMisfire = model.isNoMisfireData();

        if (showStatusInline) {
            float sx = padX + 3f * (cardW + gap);
            drawStatusPill(c, sx, yTop, cardW, pillH, activeMisfire, noMisfire, lblSize, dp, now);
            return pillH;
        }

        // Màn hẹp: hiện dòng trạng thái nhỏ gọn ngay bên dưới nếu không có dữ liệu bỏ máy hoặc đang bỏ máy
        if (noMisfire || activeMisfire) {
            float bannerH = Math.max(minTextPx + 12f * dp, 30f * dp);
            float by = yTop + pillH + 6f * dp;
            drawStatusBanner(c, padX, by, availW, bannerH, activeMisfire, noMisfire, minTextPx, dp, now);
            return pillH + 6f * dp + bannerH;
        }
        return pillH;
    }

    private void drawMetricPill(Canvas c, float x, float y, float w, float h,
                                String label, String value, int valueColor,
                                float lblSize, float valSize, float dp) {
        float r = 12f * dp;
        pillRect.set(x, y, x + w, y + h);
        fillPaint.setColor(colCard);
        c.drawRoundRect(pillRect, r, r, fillPaint);

        strokePaint.setColor(colBorder);
        strokePaint.setStrokeWidth(Math.max(1f, 1.2f * dp));
        c.drawRoundRect(pillRect, r, r, strokePaint);

        float cx = x + w * 0.5f;
        subTextPaint.setTypeface(tfRegular);
        subTextPaint.setTextSize(lblSize);
        subTextPaint.setColor(colMuted);
        c.drawText(label, cx, y + h * 0.38f, subTextPaint);

        textPaint.setTypeface(tfBold);
        textPaint.setTextSize(valSize);
        textPaint.setColor(valueColor);
        c.drawText(value, cx, y + h * 0.84f, textPaint);
    }

    private void drawStatusPill(Canvas c, float x, float y, float w, float h,
                                boolean activeMisfire, boolean noMisfire,
                                float textSize, float dp, long now) {
        float r = 12f * dp;
        pillRect.set(x, y, x + w, y + h);

        int bgColor = colCard;
        int bdColor = colBorder;
        String line1 = "Thứ tự nổ";
        String line2 = "1 - 3 - 4 - 2";
        int line2Color = colAccent;

        if (activeMisfire) {
            float pulse = pulseAlpha(now);
            bgColor = withAlpha(colDanger, (int) (45 + 65 * pulse));
            bdColor = withAlpha(colDanger, (int) (160 + 95 * pulse));
            line1 = "Cảnh báo";
            line2 = "Bỏ máy ×" + model.getTotalSessionMisfires();
            line2Color = dayMode ? 0xFFB91C1C : 0xFFFF6B6B;
        } else if (noMisfire) {
            bgColor = withAlpha(colAmber, dayMode ? 28 : 34);
            bdColor = withAlpha(colAmber, 130);
            line1 = "Bộ đếm bỏ máy";
            line2 = "Hộp máy chưa trả";
            line2Color = colAmber;
        }

        fillPaint.setColor(bgColor);
        c.drawRoundRect(pillRect, r, r, fillPaint);
        strokePaint.setColor(bdColor);
        strokePaint.setStrokeWidth(Math.max(1.5f, 1.5f * dp));
        c.drawRoundRect(pillRect, r, r, strokePaint);

        float cx = x + w * 0.5f;
        subTextPaint.setTypeface(tfRegular);
        subTextPaint.setTextSize(textSize);
        subTextPaint.setColor(colMuted);
        c.drawText(line1, cx, y + h * 0.38f, subTextPaint);

        textPaint.setTypeface(tfBold);
        textPaint.setTextSize(textSize);
        textPaint.setColor(line2Color);
        c.drawText(line2, cx, y + h * 0.82f, textPaint);
    }

    private void drawStatusBanner(Canvas c, float x, float y, float w, float h,
                                  boolean activeMisfire, boolean noMisfire,
                                  float textSize, float dp, long now) {
        float r = 10f * dp;
        pillRect.set(x, y, x + w, y + h);
        String msg;
        int bgColor;
        int fgColor;
        if (activeMisfire) {
            float pulse = pulseAlpha(now);
            bgColor = withAlpha(colDanger, (int) (55 + 65 * pulse));
            fgColor = dayMode ? 0xFFB91C1C : 0xFFFF8585;
            msg = "Phát hiện bỏ máy (tổng phiên: ×" + model.getTotalSessionMisfires() + ")";
        } else {
            bgColor = withAlpha(colAmber, dayMode ? 30 : 38);
            fgColor = colAmber;
            msg = "Hộp máy chưa trả bộ đếm bỏ máy";
        }
        fillPaint.setColor(bgColor);
        c.drawRoundRect(pillRect, r, r, fillPaint);
        textPaint.setTypeface(tfBold);
        textPaint.setTextSize(textSize);
        textPaint.setColor(fgColor);
        float textY = y + h * 0.5f - (textPaint.ascent() + textPaint.descent()) * 0.5f;
        c.drawText(msg, x + w * 0.5f, textY, textPaint);
    }

    private void drawEngineBlock(Canvas c, RectF area, float dp, float sp,
                                 float minTextPx, boolean narrow, long now) {
        float r = 18f * dp;
        ensureShaders(area.top, area.bottom, area.width() * 0.14f);

        // Vỏ khối động cơ (nền kim loại đúc)
        metalPaint.setShader(blockShader);
        c.drawRoundRect(area, r, r, metalPaint);
        metalPaint.setShader(null);

        strokePaint.setColor(dayMode ? 0x330F1722 : 0x2EFFFFFF);
        strokePaint.setStrokeWidth(Math.max(1.5f, 1.8f * dp));
        c.drawRoundRect(area, r, r, strokePaint);

        float innerPadX = Math.max(10f * dp, area.width() * 0.025f);
        float innerPadY = Math.max(8f * dp, area.height() * 0.04f);
        float headerH = Math.max(minTextPx + 8f * dp, 26f * dp);

        // Bố cục hình học trục khuỷu + tay biên + xi lanh
        float availH = Math.max(80f * dp, area.height() - innerPadY * 2f - headerH);
        float headTop = area.top + innerPadY + headerH;

        float colGap = Math.max(6f * dp, area.width() * 0.015f);
        float colW = (area.width() - innerPadX * 2f - colGap * 3f) / 4f;

        // Phân bổ chiều cao bên trong mỗi khoang xi lanh:
        // bugi (14%) | buồng xi lanh + hành trình piston (52%) | trục khuỷu (34%)
        float sparkZoneH = availH * 0.14f;
        float boreTop = headTop + sparkZoneH;
        float crankCy = headTop + availH * 0.81f;
        float crankR = Math.min(availH * 0.135f, colW * 0.25f);
        float rodLen = crankR / (float) EngineModel.ROD_RATIO; // tỉ lệ r/L khớp chính xác với EngineModel
        // Đảm bảo rodLen + crankR vừa đẹp trong chiều cao hiện có
        float maxReach = (crankCy - boreTop) * 0.86f;
        if (rodLen + crankR > maxReach) {
            float k = maxReach / (rodLen + crankR);
            crankR *= k;
            rodLen *= k;
        }

        float pistonH = Math.max(18f * dp, crankR * 1.15f);
        float boreW = Math.min(colW * 0.68f, Math.max(44f * dp, crankR * 3.1f));
        float pistonW = boreW - Math.max(4f * dp, boreW * 0.08f);
        // Điểm chết trên và dưới của đỉnh piston
        float tdcWristY = crankCy - rodLen - crankR;
        float bdcWristY = crankCy - rodLen + crankR;
        float boreChamberTop = Math.max(boreTop, tdcWristY - pistonH * 0.72f - crankR * 0.35f);
        float boreBottom = Math.min(crankCy - crankR * 0.65f, bdcWristY + pistonH * 0.48f);

        ensureShaders(area.top, area.bottom, pistonW);

        // Vẽ trục khuỷu ngang liên tục nối cả 4 xi lanh (phía sau tay biên)
        float shaftH = Math.max(6f * dp, crankR * 0.42f);
        rect.set(area.left + innerPadX * 0.5f, crankCy - shaftH * 0.5f,
                area.right - innerPadX * 0.5f, crankCy + shaftH * 0.5f);
        fillPaint.setColor(dayMode ? 0xFF475569 : 0xFF334155);
        c.drawRoundRect(rect, shaftH * 0.4f, shaftH * 0.4f, fillPaint);

        // Bạc đỡ trục khuỷu giữa các xi lanh
        for (int b = 0; b <= 4; b++) {
            float bx = area.left + innerPadX + b * (colW + colGap) - colGap * 0.5f;
            if (b == 0) bx = area.left + innerPadX * 0.7f;
            if (b == 4) bx = area.right - innerPadX * 0.7f;
            float bw = Math.max(5f * dp, crankR * 0.34f);
            float bh = shaftH * 1.9f;
            rect.set(bx - bw * 0.5f, crankCy - bh * 0.5f, bx + bw * 0.5f, crankCy + bh * 0.5f);
            fillPaint.setColor(dayMode ? 0xFF64748B : 0xFF475569);
            c.drawRoundRect(rect, 3f * dp, 3f * dp, fillPaint);
        }

        // Vẽ từng khoang xi lanh 1..4
        float pulse = pulseAlpha(now);
        float titleSize = Math.max(minTextPx, (narrow ? 16f : 18f) * sp);
        boolean shortCylLabel = (colW < 105f * dp);

        for (int i = 0; i < EngineModel.CYLINDER_COUNT; i++) {
            float bayLeft = area.left + innerPadX + i * (colW + colGap);
            float bayRight = bayLeft + colW;
            float cx = (bayLeft + bayRight) * 0.5f;

            boolean misfiring = model.isMisfiring(i, now);
            float spark = model.getSparkIntensity(i);
            float glow = model.getCombustionGlow(i);
            int stroke = model.getStroke(i);

            // Khung khoang xi lanh (nháy đỏ nổi bật khi bỏ máy)
            bayRect.set(bayLeft, area.top + innerPadY * 0.6f, bayRight, area.bottom - innerPadY * 0.6f);
            if (misfiring) {
                fillPaint.setColor(withAlpha(colDanger, (int) (45 + 75 * pulse)));
                c.drawRoundRect(bayRect, 12f * dp, 12f * dp, fillPaint);
                strokePaint.setColor(withAlpha(colDanger, (int) (180 + 75 * pulse)));
                strokePaint.setStrokeWidth(Math.max(2.5f * dp, 3.2f * dp));
                c.drawRoundRect(bayRect, 12f * dp, 12f * dp, strokePaint);
            } else {
                fillPaint.setColor(dayMode ? 0x160F1722 : 0x12FFFFFF);
                c.drawRoundRect(bayRect, 12f * dp, 12f * dp, fillPaint);
                if (spark > 0.05f) {
                    strokePaint.setColor(withAlpha(COMBUST_HOT, (int) (180 * spark)));
                    strokePaint.setStrokeWidth(Math.max(1.5f, 2f * dp));
                    c.drawRoundRect(bayRect, 12f * dp, 12f * dp, strokePaint);
                }
            }

            // Nhãn Xi lanh 1..4
            String cylLabel = (shortCylLabel ? "XL " : "Xi lanh ") + (i + 1);
            textPaint.setTypeface(tfBold);
            textPaint.setTextSize(titleSize);
            if (misfiring) {
                textPaint.setColor(dayMode ? 0xFFB91C1C : 0xFFFF6B6B);
            } else if (spark > 0.1f) {
                textPaint.setColor(COMBUST_HOT);
            } else {
                textPaint.setColor(colText);
            }
            float labelY = area.top + innerPadY + headerH * 0.72f;
            c.drawText(cylLabel, cx, labelY, textPaint);

            // Lòng xi lanh (nền tối để lửa bugi & buồng đốt nổi rõ cả ban ngày lẫn ban đêm)
            boreRect.set(cx - boreW * 0.5f, boreChamberTop, cx + boreW * 0.5f, boreBottom);
            fillPaint.setColor(dayMode ? 0xFF1E2633 : 0xFF0C1017);
            c.drawRoundRect(boreRect, 6f * dp, 6f * dp, fillPaint);

            // Tính vị trí tay quay, chốt khuỷu, chốt piston (slider-crank chính xác)
            double crankRad = Math.toRadians(model.getCrankAngleDeg(i));
            float sinA = (float) Math.sin(crankRad);
            float cosA = (float) Math.cos(crankRad);
            float pinX = cx + crankR * sinA;
            float pinY = crankCy - crankR * cosA;
            float dx = pinX - cx;
            float dyRod = (float) Math.sqrt(Math.max(1.0, rodLen * rodLen - dx * dx));
            float wristY = pinY - dyRod;
            float pistonTop = wristY - pistonH * 0.55f;
            float pistonBot = wristY + pistonH * 0.45f;

            // Ánh sáng / khí trong buồng đốt phía trên đỉnh piston
            float chamberBottom = Math.max(boreChamberTop + 2f, Math.min(pistonTop, boreBottom));
            rect.set(boreRect.left + 2f, boreChamberTop + 2f, boreRect.right - 2f, chamberBottom);
            if (misfiring) {
                fillPaint.setColor(withAlpha(colDanger, (int) (75 + 90 * pulse)));
                c.drawRect(rect, fillPaint);
            } else if (glow > 0.02f) {
                int alpha = (int) Math.min(230, 50 + 180 * glow);
                fillPaint.setColor(withAlpha(COMBUST_DEEP, alpha));
                c.drawRect(rect, fillPaint);
                // Lõi cháy sáng phía trên
                float coreH = Math.max(4f, (chamberBottom - boreChamberTop) * 0.55f);
                rect.set(boreRect.left + 3f, boreChamberTop + 2f, boreRect.right - 3f, boreChamberTop + coreH);
                fillPaint.setColor(withAlpha(COMBUST_HOT, (int) (210 * glow)));
                c.drawRect(rect, fillPaint);
            } else if (model.getRpm() > 0.0) {
                int tint = 0;
                if (stroke == EngineModel.STROKE_INTAKE) tint = withAlpha(INTAKE_TINT, 48);
                else if (stroke == EngineModel.STROKE_COMPRESSION) tint = withAlpha(COMPRESS_TINT, 52);
                else if (stroke == EngineModel.STROKE_EXHAUST) tint = withAlpha(EXHAUST_TINT, 38);
                if (tint != 0) {
                    fillPaint.setColor(tint);
                    c.drawRect(rect, fillPaint);
                }
            }

            // Thành xi lanh (viền kim loại mài bóng)
            strokePaint.setColor(misfiring ? colDanger : (dayMode ? 0xFF64748B : 0xFF475569));
            strokePaint.setStrokeWidth(Math.max(2f, 2.4f * dp));
            c.drawRoundRect(boreRect, 6f * dp, 6f * dp, strokePaint);

            // Xupap nạp & xả ở nắp máy (nhún nhẹ đúng kỳ nạp / xả)
            float valveLift = Math.max(3f * dp, crankR * 0.24f);
            float intakeDrop = (model.getRpm() > 0 && stroke == EngineModel.STROKE_INTAKE)
                    ? valveLift * (float) Math.sin(Math.toRadians(model.getLocalPhaseDeg(i) - 360.0)) : 0f;
            float exhaustDrop = (model.getRpm() > 0 && stroke == EngineModel.STROKE_EXHAUST)
                    ? valveLift * (float) Math.sin(Math.toRadians(model.getLocalPhaseDeg(i) - 180.0)) : 0f;
            drawValve(c, cx - boreW * 0.26f, boreChamberTop, intakeDrop, boreW * 0.16f, dp, INTAKE_TINT, intakeDrop > 0.5f);
            drawValve(c, cx + boreW * 0.26f, boreChamberTop, exhaustDrop, boreW * 0.16f, dp, EXHAUST_TINT, exhaustDrop > 0.5f);

            // Bugi & tia lửa đánh lửa theo thứ tự 1-3-4-2
            drawSparkPlug(c, cx, headTop + 2f * dp, boreChamberTop, boreW, spark, misfiring, dp);

            // Đĩa đối trọng & má khuỷu quay quanh (cx, crankCy)
            drawCrankThrow(c, cx, crankCy, pinX, pinY, crankR, dp);

            // Tay biên nối chốt khuỷu -> chốt piston
            drawConnectingRod(c, pinX, pinY, cx, wristY, crankR, dp);

            // Piston & 2 vòng xéc-măng + chốt piston
            drawPiston(c, cx, pistonTop, pistonBot, pistonW, wristY, misfiring, dp);
        }
    }

    private void drawValve(Canvas c, float vx, float seatY, float drop, float headW,
                           float dp, int activeColor, boolean active) {
        strokePaint.setColor(active ? activeColor : (dayMode ? 0xFF64748B : 0xFF64748B));
        strokePaint.setStrokeWidth(Math.max(1.8f, 2f * dp));
        c.drawLine(vx, seatY - 7f * dp + drop, vx, seatY + drop, strokePaint);
        c.drawLine(vx - headW * 0.5f, seatY + drop, vx + headW * 0.5f, seatY + drop, strokePaint);
    }

    private void drawSparkPlug(Canvas c, float cx, float topY, float boreTopY, float boreW,
                               float spark, boolean misfiring, float dp) {
        float plugW = Math.max(6f * dp, boreW * 0.14f);
        float tipY = boreTopY + Math.max(4f * dp, boreW * 0.08f);

        // Thân sứ bugi phía trên nắp máy
        rect.set(cx - plugW * 0.45f, topY, cx + plugW * 0.45f, boreTopY - 2f * dp);
        fillPaint.setColor(dayMode ? 0xFFF8FAFC : 0xFFE2E8F0);
        c.drawRoundRect(rect, 2f * dp, 2f * dp, fillPaint);

        // Đai ốc lục giác bugi
        rect.set(cx - plugW * 0.72f, boreTopY - 5f * dp, cx + plugW * 0.72f, boreTopY + 1f * dp);
        fillPaint.setColor(0xFF94A3B8);
        c.drawRoundRect(rect, 1.5f * dp, 1.5f * dp, fillPaint);

        // Điện cực bugi thò vào đỉnh buồng đốt
        strokePaint.setColor(0xFFCBD5E1);
        strokePaint.setStrokeWidth(Math.max(1.5f, 1.8f * dp));
        c.drawLine(cx, boreTopY, cx, tipY, strokePaint);

        // Tia lửa loé sáng khi đánh lửa
        if (spark > 0.03f) {
            float rad = Math.max(10f * dp, boreW * 0.30f) * (0.65f + 0.5f * spark);
            int haloColor = misfiring ? colDanger : SPARK_HALO;
            glowPaint.setColor(withAlpha(haloColor, (int) (185 * spark)));
            c.drawCircle(cx, tipY + 2f * dp, rad, glowPaint);

            glowPaint.setColor(withAlpha(misfiring ? 0xFFFF9E80 : COMBUST_HOT, (int) (220 * spark)));
            c.drawCircle(cx, tipY + 2f * dp, rad * 0.55f, glowPaint);

            // Tia sét 3 nhánh quanh điện cực
            strokePaint.setColor(withAlpha(SPARK_CORE, (int) (255 * Math.min(1f, spark * 1.3f))));
            strokePaint.setStrokeWidth(Math.max(1.8f, 2.2f * dp));
            float r2 = rad * 0.85f;
            sparkPath.reset();
            sparkPath.moveTo(cx, tipY);
            sparkPath.lineTo(cx - r2 * 0.45f, tipY + r2 * 0.4f);
            sparkPath.lineTo(cx - r2 * 0.15f, tipY + r2 * 0.55f);
            sparkPath.lineTo(cx - r2 * 0.55f, tipY + r2 * 0.95f);
            c.drawPath(sparkPath, strokePaint);

            sparkPath.reset();
            sparkPath.moveTo(cx, tipY);
            sparkPath.lineTo(cx + r2 * 0.45f, tipY + r2 * 0.35f);
            sparkPath.lineTo(cx + r2 * 0.15f, tipY + r2 * 0.55f);
            sparkPath.lineTo(cx + r2 * 0.55f, tipY + r2 * 0.9f);
            c.drawPath(sparkPath, strokePaint);

            fillPaint.setColor(SPARK_CORE);
            c.drawCircle(cx, tipY + 2f * dp, Math.max(2.5f * dp, rad * 0.22f), fillPaint);
        }
    }

    private void drawCrankThrow(Canvas c, float cx, float cy, float pinX, float pinY, float crankR, float dp) {
        // Vòng quét trục khuỷu mờ
        strokePaint.setColor(dayMode ? 0x260F1722 : 0x22FFFFFF);
        strokePaint.setStrokeWidth(Math.max(1f, 1.2f * dp));
        c.drawCircle(cx, cy, crankR, strokePaint);

        // Đối trọng phía đối diện chốt khuỷu
        float oppX = cx - (pinX - cx) * 0.72f;
        float oppY = cy - (pinY - cy) * 0.72f;
        fillPaint.setColor(dayMode ? 0xFF64748B : 0xFF475569);
        c.drawCircle(oppX, oppY, crankR * 0.58f, fillPaint);

        // Má khuỷu nối tâm trục với chốt khuỷu
        strokePaint.setColor(dayMode ? 0xFF475569 : 0xFF64748B);
        strokePaint.setStrokeWidth(Math.max(5f * dp, crankR * 0.55f));
        c.drawLine(cx, cy, pinX, pinY, strokePaint);

        // Tâm trục khuỷu
        fillPaint.setColor(dayMode ? 0xFF334155 : 0xFF94A3B8);
        c.drawCircle(cx, cy, Math.max(3.5f * dp, crankR * 0.28f), fillPaint);
    }

    private void drawConnectingRod(Canvas c, float pinX, float pinY, float wristX, float wristY,
                                   float crankR, float dp) {
        // Thân tay biên (bóng ngoài + gân giữa)
        strokePaint.setColor(dayMode ? 0xFF64748B : 0xFF94A3B8);
        strokePaint.setStrokeWidth(Math.max(5f * dp, crankR * 0.34f));
        c.drawLine(pinX, pinY, wristX, wristY, strokePaint);

        strokePaint.setColor(dayMode ? 0xFF94A3B8 : 0xFFCBD5E1);
        strokePaint.setStrokeWidth(Math.max(2f * dp, crankR * 0.14f));
        c.drawLine(pinX, pinY, wristX, wristY, strokePaint);

        // Đầu to tay biên tại chốt khuỷu
        float bigR = Math.max(4.5f * dp, crankR * 0.30f);
        fillPaint.setColor(dayMode ? 0xFF475569 : 0xFFCBD5E1);
        c.drawCircle(pinX, pinY, bigR, fillPaint);
        fillPaint.setColor(dayMode ? 0xFF1E293B : 0xFF334155);
        c.drawCircle(pinX, pinY, bigR * 0.48f, fillPaint);
    }

    private void drawPiston(Canvas c, float cx, float top, float bot, float w, float wristY,
                            boolean misfiring, float dp) {
        float left = cx - w * 0.5f;
        float right = cx + w * 0.5f;
        rect.set(left, top, right, bot);

        // Thân piston ánh kim
        c.save();
        c.translate(left, 0f);
        pistonPaint.setShader(pistonShader);
        rect.set(0f, top, w, bot);
        c.drawRoundRect(rect, 4f * dp, 4f * dp, pistonPaint);
        c.restore();
        pistonPaint.setShader(null);

        // Viền đỉnh piston
        rect.set(left, top, right, bot);
        strokePaint.setColor(misfiring ? colDanger : (dayMode ? 0xFF334155 : 0xFFE2E8F0));
        strokePaint.setStrokeWidth(Math.max(1.2f, 1.5f * dp));
        c.drawRoundRect(rect, 4f * dp, 4f * dp, strokePaint);

        // 2 rãnh xéc-măng khí
        float h = bot - top;
        strokePaint.setColor(0xFF1E293B);
        strokePaint.setStrokeWidth(Math.max(1.4f, 1.6f * dp));
        c.drawLine(left + 2f, top + h * 0.20f, right - 2f, top + h * 0.20f, strokePaint);
        c.drawLine(left + 2f, top + h * 0.34f, right - 2f, top + h * 0.34f, strokePaint);

        // Chốt piston (wrist pin)
        float pinR = Math.max(3f * dp, h * 0.14f);
        fillPaint.setColor(0xFF334155);
        c.drawCircle(cx, wristY, pinR, fillPaint);
        fillPaint.setColor(0xFFCBD5E1);
        c.drawCircle(cx, wristY, pinR * 0.45f, fillPaint);
    }

    private void drawCylinderFooter(Canvas c, float left, float right, float top, float bottom,
                                    float dp, float minTextPx, boolean narrow, long now) {
        float availW = right - left;
        float innerPadX = Math.max(10f * dp, availW * 0.025f);
        float colGap = Math.max(6f * dp, availW * 0.015f);
        float colW = (availW - innerPadX * 2f - colGap * 3f) / 4f;
        float pulse = pulseAlpha(now);

        float lineH = Math.max(minTextPx * 1.18f, (bottom - top) / 3f);

        for (int i = 0; i < EngineModel.CYLINDER_COUNT; i++) {
            float colLeft = left + innerPadX + i * (colW + colGap);
            float cx = colLeft + colW * 0.5f;

            boolean misfiring = model.isMisfiring(i, now);
            int totalMis = model.getSessionMisfires(i);
            double inj = model.getInjDur(i);
            double knock = model.getKnockRetard(i);

            float curY = top;

            // Dòng 1: Huy hiệu bỏ máy nếu đang nháy đỏ hoặc có ghi nhận trong phiên
            if (misfiring || totalMis > 0) {
                float badgeH = Math.max(minTextPx + 6f * dp, 24f * dp);
                float badgeW = Math.min(colW, Math.max(colW * 0.88f, minTextPx * 5.8f));
                pillRect.set(cx - badgeW * 0.5f, curY, cx + badgeW * 0.5f, curY + badgeH);
                if (misfiring) {
                    fillPaint.setColor(withAlpha(colDanger, (int) (175 + 80 * pulse)));
                    c.drawRoundRect(pillRect, badgeH * 0.5f, badgeH * 0.5f, fillPaint);
                    textPaint.setColor(0xFFFFFFFF);
                } else {
                    fillPaint.setColor(withAlpha(colDanger, dayMode ? 32 : 48));
                    c.drawRoundRect(pillRect, badgeH * 0.5f, badgeH * 0.5f, fillPaint);
                    textPaint.setColor(dayMode ? 0xFFB91C1C : 0xFFFF8A8A);
                }
                textPaint.setTypeface(tfBold);
                textPaint.setTextSize(minTextPx);
                String badgeText = "Bỏ máy ×" + totalMis;
                float ty = curY + badgeH * 0.5f - (textPaint.ascent() + textPaint.descent()) * 0.5f;
                c.drawText(badgeText, cx, ty, textPaint);
                curY += badgeH + 4f * dp;
            }

            // Dòng 2 & 3: Thời gian phun (ms) + góc trễ kích nổ (nếu có)
            boolean hasInj = isFinite(inj);
            boolean hasKnock = isFinite(knock);
            boolean tightVertical = (bottom - curY) < (lineH * 1.85f);

            subTextPaint.setTextSize(minTextPx);
            if (hasInj && hasKnock && tightVertical) {
                // Ghép 1 dòng khi màn thấp để không bao giờ bị cắt chữ >= 16sp
                String combined = String.format(Locale.US, "%.1fms · %+.1f°", inj, knock);
                subTextPaint.setTypeface(Math.abs(knock) >= 0.05 ? tfBold : tfRegular);
                subTextPaint.setColor(knock <= -3.0 ? colDanger : (Math.abs(knock) >= 0.05 ? colAmber : colText));
                c.drawText(combined, cx, curY - subTextPaint.ascent(), subTextPaint);
            } else {
                if (hasInj) {
                    String injStr = (narrow || colW < 120f * dp)
                            ? String.format(Locale.US, "%.1f ms", inj)
                            : String.format(Locale.US, "Phun %.1f ms", inj);
                    subTextPaint.setTypeface(tfRegular);
                    subTextPaint.setColor(colText);
                    c.drawText(injStr, cx, curY - subTextPaint.ascent(), subTextPaint);
                    curY += lineH;
                } else if (!misfiring && totalMis == 0 && !hasKnock) {
                    subTextPaint.setTypeface(tfRegular);
                    subTextPaint.setColor(colMuted);
                    c.drawText("--", cx, curY - subTextPaint.ascent(), subTextPaint);
                    curY += lineH;
                }

                if (hasKnock) {
                    String knockStr = (narrow || colW < 125f * dp)
                            ? String.format(Locale.US, "%+.1f°", knock)
                            : String.format(Locale.US, "Trễ %+.1f°", knock);
                    if (Math.abs(knock) < 0.05) {
                        knockStr = (narrow || colW < 125f * dp) ? "0.0°" : "Trễ 0.0°";
                        subTextPaint.setColor(colMuted);
                    } else if (knock <= -3.0) {
                        subTextPaint.setColor(colDanger);
                    } else {
                        subTextPaint.setColor(colAmber);
                    }
                    subTextPaint.setTypeface(Math.abs(knock) >= 0.05 ? tfBold : tfRegular);
                    c.drawText(knockStr, cx, curY - subTextPaint.ascent(), subTextPaint);
                }
            }
        }
    }

    private void ensureShaders(float bTop, float bBottom, float pW) {
        if (!shaderDirty && Math.abs(bTop - cachedBlockTop) < 1f
                && Math.abs(bBottom - cachedBlockBottom) < 1f
                && Math.abs(pW - cachedPistonW) < 1f
                && blockShader != null && pistonShader != null) {
            return;
        }
        cachedBlockTop = bTop;
        cachedBlockBottom = bBottom;
        cachedPistonW = Math.max(10f, pW);
        shaderDirty = false;

        if (dayMode) {
            blockShader = new LinearGradient(0f, bTop, 0f, bBottom,
                    new int[]{0xFFE6ECF3, 0xFFD5DFE9, 0xFFC8D4E0},
                    new float[]{0f, 0.55f, 1f}, Shader.TileMode.CLAMP);
            pistonShader = new LinearGradient(0f, 0f, cachedPistonW, 0f,
                    new int[]{0xFF94A3B8, 0xFFE2E8F0, 0xFFCBD5E1, 0xFF64748B},
                    new float[]{0f, 0.35f, 0.65f, 1f}, Shader.TileMode.CLAMP);
        } else {
            blockShader = new LinearGradient(0f, bTop, 0f, bBottom,
                    new int[]{0xFF1D2430, 0xFF141A24, 0xFF0E131B},
                    new float[]{0f, 0.55f, 1f}, Shader.TileMode.CLAMP);
            pistonShader = new LinearGradient(0f, 0f, cachedPistonW, 0f,
                    new int[]{0xFF64748B, 0xFFE2E8F0, 0xFF94A3B8, 0xFF475569},
                    new float[]{0f, 0.32f, 0.68f, 1f}, Shader.TileMode.CLAMP);
        }
    }

    private static float pulseAlpha(long nowMs) {
        return (float) (0.5 + 0.5 * Math.sin(nowMs * 0.022));
    }

    private static int withAlpha(int color, int alpha) {
        int a = Math.max(0, Math.min(255, alpha));
        return (color & 0x00FFFFFF) | (a << 24);
    }

    private static boolean isFinite(double v) {
        return !Double.isNaN(v) && !Double.isInfinite(v);
    }
}

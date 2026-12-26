package com.lamslab.launcher;

/**
 * Mô hình thuần Java (không phụ thuộc Android) cho màn hình "Động cơ" 4 xi lanh thẳng hàng.
 * - Thứ tự nổ: 1-3-4-2 (chu kỳ 4 kỳ = 720° trục khuỷu: XL1=0°, XL3=180°, XL4=360°, XL2=540°).
 * - Giảm tốc hiển thị theo vòng tua thật: visualRps = min(MAX_VISUAL_RPS, (rpm / 60) / VISUAL_DIVISOR).
 * - Phát hiện bỏ máy khi bộ đếm MISFIRES_Cx_CUR tăng so với mẫu trước, giữ highlight 5 giây, cộng dồn phiên.
 * - Trạng thái không có dữ liệu bỏ máy khi cả 4 bộ đếm đều NaN.
 * - Chế độ demo mô phỏng 800–3000 v/ph và bỏ máy giả ở xi lanh 3.
 */
public class EngineModel {
    public static final int CYLINDER_COUNT = 4;
    /** Thứ tự nổ 4 xi lanh thẳng hàng (đánh số 1..4). */
    public static final int[] FIRING_ORDER = {1, 3, 4, 2};
    /** Góc trục khuỷu (trong chu kỳ 0..720°) tại thời điểm nổ của từng xi lanh (chỉ số 0..3 = XL1..XL4). */
    public static final double[] FIRE_ANGLE_DEG = {0.0, 540.0, 180.0, 360.0};

    public static final int STROKE_POWER = 0;       // Nổ (0..180°)
    public static final int STROKE_EXHAUST = 1;     // Xả (180..360°)
    public static final int STROKE_INTAKE = 2;      // Nạp (360..540°)
    public static final int STROKE_COMPRESSION = 3; // Nén (540..720°)

    /** Hệ số giảm tốc hiển thị từ vòng/giây thật sang vòng/giây trên màn hình. */
    public static final double VISUAL_DIVISOR = 25.0;
    /** Giới hạn tốc độ quay hiển thị tối đa (vòng/giây) để mắt nhìn rõ ở 60 fps. */
    public static final double MAX_VISUAL_RPS = 3.0;
    /** Thời gian giữ viền/nền đỏ nháy sau mỗi lần phát hiện bỏ máy (ms). */
    public static final long MISFIRE_HOLD_MS = 5000L;
    /** Cửa sổ góc trục khuỷu (°) mà tia lửa bugi loé sáng sau điểm nổ. */
    public static final double SPARK_WINDOW_DEG = 42.0;
    /** Cửa sổ góc trục khuỷu (°) có ánh lửa cháy trong buồng đốt ở kỳ nổ. */
    public static final double COMBUSTION_WINDOW_DEG = 140.0;
    /** Tỉ số r/L điển hình (bán kính khuỷu / chiều dài tay biên) cho chuyển động slider-crank. */
    public static final double ROD_RATIO = 0.30;

    /** Mẫu dữ liệu đầu vào từ OBDb (7E0: 22E00D bỏ máy, 22E00A kích nổ, 22E002 phun xăng) + vòng tua/tải/nhiệt nước. */
    public static final class Sample {
        public double rpm = Double.NaN;
        public double loadPct = Double.NaN;
        public double mapKpa = Double.NaN;
        public double coolantC = Double.NaN;
        public final double[] misfireCur = {Double.NaN, Double.NaN, Double.NaN, Double.NaN};
        public final double[] knockRetard = {Double.NaN, Double.NaN, Double.NaN, Double.NaN};
        public final double[] injDur = {Double.NaN, Double.NaN, Double.NaN, Double.NaN};

        public Sample() {}

        public Sample(double rpm, double loadPct, double mapKpa, double coolantC) {
            this.rpm = rpm;
            this.loadPct = loadPct;
            this.mapKpa = mapKpa;
            this.coolantC = coolantC;
        }

        public Sample setMisfires(double c1, double c2, double c3, double c4) {
            misfireCur[0] = c1; misfireCur[1] = c2; misfireCur[2] = c3; misfireCur[3] = c4;
            return this;
        }

        public Sample setKnockRetard(double c1, double c2, double c3, double c4) {
            knockRetard[0] = c1; knockRetard[1] = c2; knockRetard[2] = c3; knockRetard[3] = c4;
            return this;
        }

        public Sample setInjDur(double c1, double c2, double c3, double c4) {
            injDur[0] = c1; injDur[1] = c2; injDur[2] = c3; injDur[3] = c4;
            return this;
        }

        public Sample copyFrom(Sample other) {
            if (other == null) return this;
            this.rpm = other.rpm;
            this.loadPct = other.loadPct;
            this.mapKpa = other.mapKpa;
            this.coolantC = other.coolantC;
            for (int i = 0; i < CYLINDER_COUNT; i++) {
                this.misfireCur[i] = other.misfireCur[i];
                this.knockRetard[i] = other.knockRetard[i];
                this.injDur[i] = other.injDur[i];
            }
            return this;
        }
    }

    private final Sample latest = new Sample();
    private final double[] prevMisfireCur = {Double.NaN, Double.NaN, Double.NaN, Double.NaN};
    private final int[] sessionMisfires = new int[CYLINDER_COUNT];
    private final long[] misfireHighlightUntilMs = new long[CYLINDER_COUNT];

    private boolean hasMisfireData = false;
    private double cycleDeg = 0.0; // 0.0 .. < 720.0
    private long lastTickMs = -1L;

    // Trạng thái chế độ demo
    private boolean demoMode = false;
    private long demoStartMs = -1L;
    private int demoLastPulseStep = -1;
    private final Sample demoSample = new Sample();

    /** Cập nhật mẫu dữ liệu thực từ OBD. Bỏ qua nếu đang bật chế độ demo. */
    public void update(Sample sample, long nowMs) {
        if (demoMode) return;
        applySample(sample, nowMs);
    }

    private void applySample(Sample sample, long nowMs) {
        if (sample == null) return;
        latest.copyFrom(sample);

        boolean anyValidMisfire = false;
        for (int i = 0; i < CYLINDER_COUNT; i++) {
            double v = sample.misfireCur[i];
            if (isFiniteNonNeg(v)) {
                anyValidMisfire = true;
                double prev = prevMisfireCur[i];
                if (isFiniteNonNeg(prev)) {
                    double delta = v - prev;
                    if (delta >= 0.5) {
                        int inc = (int) Math.round(delta);
                        if (inc > 0) {
                            sessionMisfires[i] += inc;
                            misfireHighlightUntilMs[i] = nowMs + MISFIRE_HOLD_MS;
                        }
                    }
                    // Nếu v < prev (bộ đếm ECU reset về 0) -> chỉ cập nhật mốc mới, không báo bỏ máy giả.
                }
                prevMisfireCur[i] = v;
            }
        }
        hasMisfireData = anyValidMisfire;
    }

    /** Bật/tắt chế độ demo (800–3000 v/ph, giả lập bỏ máy ở xi lanh 3). */
    public void setDemoMode(boolean enabled, long nowMs) {
        if (this.demoMode == enabled) return;
        this.demoMode = enabled;
        resetMisfireTracking();
        if (enabled) {
            demoStartMs = nowMs;
            demoLastPulseStep = -1;
            lastTickMs = nowMs;
            synthesizeDemoSample(nowMs);
        } else {
            demoStartMs = -1L;
            demoLastPulseStep = -1;
            clearSample();
            lastTickMs = nowMs;
        }
    }

    public boolean isDemoMode() {
        return demoMode;
    }

    /** Đặt lại tổng số lần bỏ máy phiên và trạng thái highlight. */
    public void resetSession() {
        for (int i = 0; i < CYLINDER_COUNT; i++) {
            sessionMisfires[i] = 0;
            misfireHighlightUntilMs[i] = Long.MIN_VALUE;
        }
    }

    private void resetMisfireTracking() {
        hasMisfireData = false;
        for (int i = 0; i < CYLINDER_COUNT; i++) {
            prevMisfireCur[i] = Double.NaN;
            sessionMisfires[i] = 0;
            misfireHighlightUntilMs[i] = Long.MIN_VALUE;
        }
    }

    private void clearSample() {
        latest.rpm = Double.NaN;
        latest.loadPct = Double.NaN;
        latest.mapKpa = Double.NaN;
        latest.coolantC = Double.NaN;
        for (int i = 0; i < CYLINDER_COUNT; i++) {
            latest.misfireCur[i] = Double.NaN;
            latest.knockRetard[i] = Double.NaN;
            latest.injDur[i] = Double.NaN;
        }
    }

    /** Tiến thời gian mô phỏng theo mốc đồng hồ (ms). */
    public void step(long nowMs) {
        if (demoMode) {
            if (demoStartMs < 0L) demoStartMs = nowMs;
            synthesizeDemoSample(nowMs);
        }
        if (lastTickMs < 0L) {
            lastTickMs = nowMs;
            return;
        }
        long dtMs = nowMs - lastTickMs;
        lastTickMs = nowMs;
        if (dtMs <= 0L) return;
        advance(dtMs / 1000.0);
    }

    /** Tiến pha trục khuỷu theo bước thời gian (giây). Hữu ích cho unit test định lượng. */
    public void advance(double dtSec) {
        if (dtSec <= 0.0 || Double.isNaN(dtSec) || Double.isInfinite(dtSec)) return;
        double rps = getVisualRps();
        if (rps <= 0.0) return;
        cycleDeg = norm720(cycleDeg + rps * 360.0 * dtSec);
    }

    private void synthesizeDemoSample(long nowMs) {
        double elapsedSec = Math.max(0.0, (nowMs - demoStartMs) / 1000.0);
        // Dao động mượt 800 -> 3000 -> 800 v/ph trong chu kỳ 10 giây
        double wave = 0.5 - 0.5 * Math.cos(2.0 * Math.PI * elapsedSec / 10.0);
        double rpm = 800.0 + 2200.0 * wave;
        double load = 22.0 + 48.0 * wave;
        double map = 32.0 + 54.0 * wave;
        double baseInj = 2.4 + 4.4 * wave;

        // Giả lập bộ đếm bỏ máy xi lanh 3 tăng lần đầu sau 0,5s và lặp lại mỗi 3,5s
        int pulseStep = elapsedSec < 0.5 ? 0 : 1 + (int) ((elapsedSec - 0.5) / 3.5);
        demoSample.rpm = rpm;
        demoSample.loadPct = load;
        demoSample.mapKpa = map;
        demoSample.coolantC = 89.0;
        demoSample.setInjDur(baseInj, baseInj + 0.05, baseInj - 0.12, baseInj + 0.03);
        demoSample.setKnockRetard(0.0, 0.0, pulseStep > 0 ? -1.4 : 0.0, 0.0);
        demoSample.setMisfires(0.0, 0.0, pulseStep, 0.0);

        if (pulseStep != demoLastPulseStep || !hasMisfireData) {
            demoLastPulseStep = pulseStep;
            applySample(demoSample, nowMs);
        } else {
            // Cập nhật mượt các đại lượng liên tục mà không lặp lại bước kiểm tra bộ đếm
            latest.rpm = demoSample.rpm;
            latest.loadPct = demoSample.loadPct;
            latest.mapKpa = demoSample.mapKpa;
            latest.coolantC = demoSample.coolantC;
            for (int i = 0; i < CYLINDER_COUNT; i++) {
                latest.injDur[i] = demoSample.injDur[i];
                latest.knockRetard[i] = demoSample.knockRetard[i];
                latest.misfireCur[i] = demoSample.misfireCur[i];
            }
        }
    }

    /** Vòng tua hiện tại (0 nếu chưa có dữ liệu hoặc âm). */
    public double getRpm() {
        return (Double.isNaN(latest.rpm) || Double.isInfinite(latest.rpm) || latest.rpm < 0.0)
                ? 0.0 : latest.rpm;
    }

    /** Giá trị RPM thô (NaN nếu chưa có). */
    public double getRawRpm() { return latest.rpm; }
    public double getLoadPct() { return latest.loadPct; }
    public double getMapKpa() { return latest.mapKpa; }
    public double getCoolantC() { return latest.coolantC; }
    public double getInjDur(int cylIndex) { return latest.injDur[cylIndex]; }
    public double getKnockRetard(int cylIndex) { return latest.knockRetard[cylIndex]; }
    public double getMisfireCur(int cylIndex) { return latest.misfireCur[cylIndex]; }

    /** Tốc độ quay hiển thị (vòng/giây) đã giảm tốc để mắt nhìn được. */
    public double getVisualRps() {
        return computeVisualRps(latest.rpm);
    }

    public static double computeVisualRps(double rpm) {
        if (Double.isNaN(rpm) || Double.isInfinite(rpm) || rpm <= 0.0) return 0.0;
        double rps = (rpm / 60.0) / VISUAL_DIVISOR;
        return Math.min(MAX_VISUAL_RPS, rps);
    }

    /** Góc trục khuỷu hiện tại trong chu kỳ 4 kỳ [0, 720). */
    public double getCycleDeg() {
        return cycleDeg;
    }

    /** Đặt góc trục khuỷu (dùng cho test). */
    public void setCycleDeg(double deg) {
        this.cycleDeg = norm720(deg);
    }

    /** Pha cục bộ [0, 720) của xi lanh i (0..3), với 0° là điểm nổ (TDC cuối kỳ nén). */
    public double getLocalPhaseDeg(int cylIndex) {
        return norm720(cycleDeg - FIRE_ANGLE_DEG[cylIndex]);
    }

    /** Góc tay quay trục khuỷu [0, 360) của xi lanh i (XL1 & XL4 đồng pha; XL2 & XL3 lệch 180°). */
    public double getCrankAngleDeg(int cylIndex) {
        double deg = getLocalPhaseDeg(cylIndex) % 360.0;
        return deg < 0.0 ? deg + 360.0 : deg;
    }

    /** Kỳ hiện tại của xi lanh i: STROKE_POWER / EXHAUST / INTAKE / COMPRESSION. */
    public int getStroke(int cylIndex) {
        double local = getLocalPhaseDeg(cylIndex);
        if (local < 180.0) return STROKE_POWER;
        if (local < 360.0) return STROKE_EXHAUST;
        if (local < 540.0) return STROKE_INTAKE;
        return STROKE_COMPRESSION;
    }

    /**
     * Vị trí piston chuẩn hoá trong [0.0, 1.0] theo động học slider-crank thực:
     * 1.0 = điểm chết trên (TDC), 0.0 = điểm chết dưới (BDC).
     */
    public double getPistonNormalized(int cylIndex) {
        double rad = Math.toRadians(getCrankAngleDeg(cylIndex));
        double s = Math.sin(rad);
        double c = Math.cos(rad);
        // Với L = 1, r = ROD_RATIO: y = r*cos(t) + sqrt(1 - (r*sin(t))^2); y_min = 1 - r, y_max = 1 + r
        double r = ROD_RATIO;
        double y = r * c + Math.sqrt(Math.max(0.0, 1.0 - r * r * s * s));
        double norm = (y - (1.0 - r)) / (2.0 * r);
        return Math.max(0.0, Math.min(1.0, norm));
    }

    /**
     * Số hiệu xi lanh (1..4) đang loé tia lửa bugi theo thứ tự nổ 1-3-4-2,
     * hoặc 0 nếu động cơ đứng yên (rpm <= 0) / không có xi lanh nào trong cửa sổ đánh lửa.
     */
    public int getFiringCylinder() {
        if (getRpm() <= 0.0) return 0;
        for (int i = 0; i < CYLINDER_COUNT; i++) {
            if (getLocalPhaseDeg(i) < SPARK_WINDOW_DEG) {
                return i + 1;
            }
        }
        return 0;
    }

    /** Cường độ tia lửa bugi [0..1] của xi lanh i (0 khi máy đứng yên hoặc ngoài cửa sổ đánh lửa). */
    public float getSparkIntensity(int cylIndex) {
        if (getRpm() <= 0.0) return 0f;
        double local = getLocalPhaseDeg(cylIndex);
        if (local >= SPARK_WINDOW_DEG) return 0f;
        float t = (float) (1.0 - local / SPARK_WINDOW_DEG);
        return t * t;
    }

    /** Cường độ ánh lửa cháy buồng đốt [0..1] trong kỳ nổ. */
    public float getCombustionGlow(int cylIndex) {
        if (getRpm() <= 0.0) return 0f;
        double local = getLocalPhaseDeg(cylIndex);
        if (local >= COMBUSTION_WINDOW_DEG) return 0f;
        return (float) (1.0 - local / COMBUSTION_WINDOW_DEG);
    }

    /** True nếu hiện không có dữ liệu bộ đếm bỏ máy (cả 4 xi lanh đều NaN). */
    public boolean isNoMisfireData() {
        return !hasMisfireData;
    }

    /** True nếu xi lanh i đang trong cửa sổ highlight bỏ máy 5 giây tại thời điểm nowMs. */
    public boolean isMisfiring(int cylIndex, long nowMs) {
        long until = misfireHighlightUntilMs[cylIndex];
        return until != Long.MIN_VALUE && nowMs < until;
    }

    /** True nếu bất kỳ xi lanh nào đang nháy cảnh báo bỏ máy. */
    public boolean hasActiveMisfireHighlight(long nowMs) {
        for (int i = 0; i < CYLINDER_COUNT; i++) {
            if (isMisfiring(i, nowMs)) return true;
        }
        return false;
    }

    /** Tổng số lần bỏ máy cộng dồn trong phiên của xi lanh i (0..3). */
    public int getSessionMisfires(int cylIndex) {
        return sessionMisfires[cylIndex];
    }

    /** Tổng số lần bỏ máy toàn bộ 4 xi lanh trong phiên. */
    public int getTotalSessionMisfires() {
        return sessionMisfires[0] + sessionMisfires[1] + sessionMisfires[2] + sessionMisfires[3];
    }

    private static boolean isFiniteNonNeg(double v) {
        return !Double.isNaN(v) && !Double.isInfinite(v) && v >= 0.0;
    }

    private static double norm720(double deg) {
        double m = deg % 720.0;
        return m < 0.0 ? m + 720.0 : m;
    }
}

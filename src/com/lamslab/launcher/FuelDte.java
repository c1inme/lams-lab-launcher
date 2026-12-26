package com.lamslab.launcher;

import java.util.Arrays;

/**
 * Làm mượt nhẹ mức xăng theo lít (median 5 mẫu, bỏ FF/NaN, nhận ngay khi đổ xăng ≥4 L lúc đỗ)
 * và tính quãng đường còn lại DTE = max(0, (fuel_L - reserveL) * econ); fuel_L <= reserveL ⇒ NaN ("---").
 * Hiệu suất econ (km/L) khởi tạo 14.0, reserveL mặc định 2.5 L; cập nhật econ bằng EMA cửa sổ dài
 * α = seg_km / 500 (khi seg >= 2 km & >= 0.2 L) hoặc học (econ, reserveL) bằng bình phương tối thiểu
 * từ các mốc taplo qua {@link #learnFromCluster(double, double)}.
 * Java thuần, không android.*.
 */
public final class FuelDte {
    public static final int MEDIAN_WINDOW = 5;
    public static final double REFUEL_JUMP_L = 4.0;
    public static final int REFUEL_CONFIRM_SAMPLES = 3;
    public static final double REFUEL_STABLE_TOL_L = 1.0;
    public static final double MAX_VALID_FUEL_L = 55.0;
    public static final double DEFAULT_RESERVE_L = 2.5;
    public static final double INIT_ECON = 14.0;
    public static final double ECON_WINDOW_KM = 500.0;
    public static final double MIN_DIST_KM = 2.0;
    public static final double MIN_FUEL_USED_L = 0.2;

    public static final int MAX_CLUSTER_SAMPLES = 10;
    public static final double MIN_CLUSTER_FUEL_SPAN_L = 5.0;
    public static final double MIN_FIT_ECON = 8.0;
    public static final double MAX_FIT_ECON = 20.0;
    public static final double MIN_FIT_RESERVE_L = 0.0;
    public static final double MAX_FIT_RESERVE_L = 8.0;

    private static final double MIN_SEG_ECON = 1.0;
    private static final double MAX_SEG_ECON = 50.0;
    private static final double MAX_VALID_CLUSTER_DTE_KM = 2000.0;

    private final double[] window = new double[MEDIAN_WINDOW];
    private int winCount = 0;
    private int winHead = 0;

    private final double[] refuelBuf = new double[REFUEL_CONFIRM_SAMPLES];
    private int refuelCount = 0;

    private final double[] sampleFuel = new double[MAX_CLUSTER_SAMPLES];
    private final double[] sampleDte = new double[MAX_CLUSTER_SAMPLES];
    private int sampleCount = 0;

    private double currentFuelL = Double.NaN;
    private double burnL = 0.0;
    private double dispFuelL = Double.NaN;
    private double econ;
    private double reserveL;
    private long lastFuelTsMs = -1L;
    private long lastRefuelTsMs = -1L;

    public FuelDte() {
        this(INIT_ECON, DEFAULT_RESERVE_L);
    }

    public FuelDte(double initEcon, double reserveL) {
        this.econ = (Double.isNaN(initEcon) || Double.isInfinite(initEcon) || initEcon <= 0.0)
                ? INIT_ECON : initEcon;
        this.reserveL = (Double.isNaN(reserveL) || Double.isInfinite(reserveL) || reserveL < 0.0)
                ? DEFAULT_RESERVE_L : reserveL;
    }

    /**
     * Nạp 1 mẫu mức xăng (lít) từ 7C6 22B002 kèm thời điểm (ms) và tốc độ xe (km/h).
     * Bỏ qua NaN / âm / >55 L (bình 50 L, loại 0xAA = 85 L và 0xFF).
     * Nếu xe đỗ (kmh == 0) và nhảy ≥4 L: chỉ nhận "đổ xăng" khi mức mới giữ ổn định ≥3 mẫu liên tiếp (±1 L) và ≤55 L.
     * Ngược lại lọc nhẹ bằng trung vị 5 mẫu gần nhất.
     */
    public void pushFuel(double liters, long tMs, double kmh) {
        if (Double.isNaN(liters) || Double.isInfinite(liters) || liters < 0.0 || liters > MAX_VALID_FUEL_L) {
            return;
        }
        this.lastFuelTsMs = tMs;

        // Phát hiện đổ xăng: nhảy lên ≥4 L khi xe đứng yên (kmh == 0) và ổn định ≥3 mẫu liên tiếp (±1 L)
        if (!Double.isNaN(currentFuelL) && !Double.isNaN(kmh) && Math.abs(kmh) < 1e-6
                && (liters - currentFuelL) >= REFUEL_JUMP_L) {
            if (refuelCount > 0 && Math.abs(liters - refuelBuf[0]) <= REFUEL_STABLE_TOL_L) {
                refuelBuf[refuelCount++] = liters;
            } else {
                refuelBuf[0] = liters;
                refuelCount = 1;
            }
            if (refuelCount >= REFUEL_CONFIRM_SAMPLES) {
                winCount = 0;
                winHead = 0;
                for (int i = 0; i < refuelCount; i++) {
                    addToWindow(refuelBuf[i]);
                }
                currentFuelL = computeMedian();
                burnL = 0.0;
                dispFuelL = currentFuelL;
                lastRefuelTsMs = tMs;
                refuelCount = 0;
            }
            return;
        }

        double prevFuel = currentFuelL;
        refuelCount = 0;
        addToWindow(liters);
        currentFuelL = computeMedian();
        if (Double.isNaN(prevFuel)) {
            burnL = 0.0;
            dispFuelL = currentFuelL;
        } else if (Math.abs(currentFuelL - prevFuel) > 1e-6) {
            // 2.3.2 (A1): nấc cảm biến đổi (median đổi) → reset burnL = 0 nhưng không tăng khi đang chạy (giữ min, trừ đổ xăng)
            burnL = 0.0;
            dispFuelL = Double.isNaN(dispFuelL) ? currentFuelL : Math.min(dispFuelL, currentFuelL);
        }
    }

    /**
     * 2.3.2 (A1): cộng lượng xăng đã đốt (lít) kể từ lần đổi nấc cảm biến gần nhất
     * để mức xăng ước tính & DTE giảm đều ngay cả khi cảm biến 7C6 đứng yên (< 1 nấc).
     */
    public void addBurn(double litersDelta) {
        if (Double.isNaN(litersDelta) || Double.isInfinite(litersDelta) || litersDelta <= 0.0) return;
        if (Double.isNaN(currentFuelL)) return;
        burnL += litersDelta;
        double est = currentFuelL > reserveL ? Math.max(reserveL, currentFuelL - burnL) : currentFuelL;
        dispFuelL = Double.isNaN(dispFuelL) ? est : Math.min(dispFuelL, est);
    }

    /**
     * Cập nhật hiệu suất tiêu hao econ (km/L) theo 1 chặng đi:
     * chỉ cập nhật khi kmDelta >= 2 km và litersUsed >= 0.2 L.
     * EMA cửa sổ dài theo quãng đường: α = min(1, kmDelta / 500).
     */
    public void pushTrip(double kmDelta, double litersUsed) {
        if (Double.isNaN(kmDelta) || Double.isInfinite(kmDelta)
                || Double.isNaN(litersUsed) || Double.isInfinite(litersUsed)) {
            return;
        }
        if (kmDelta < MIN_DIST_KM || litersUsed < MIN_FUEL_USED_L) {
            return;
        }
        double segEcon = kmDelta / litersUsed;
        if (segEcon < MIN_SEG_ECON || segEcon > MAX_SEG_ECON) {
            return;
        }
        double alpha = Math.min(1.0, kmDelta / ECON_WINDOW_KM);
        econ = alpha * segEcon + (1.0 - alpha) * econ;
    }

    /**
     * Học (econ, reserveL) từ các cặp (fuelL, clusterDteKm) báo trên taplo.
     * Lưu tối đa 10 cặp gần nhất; khi có ≥2 cặp với chênh lệch fuelL ≥5 L thì khớp bình phương tối thiểu
     * mô hình clusterDteKm = econ * (fuelL - reserveL), kẹp econ ∈ [8, 20] và reserveL ∈ [0, 8].
     *
     * @return true nếu đã đủ dữ liệu và cập nhật (econ, reserveL), ngược lại false.
     */
    public boolean learnFromCluster(double fuelL, double clusterDteKm) {
        if (Double.isNaN(fuelL) || Double.isInfinite(fuelL) || fuelL <= 0.0 || fuelL > MAX_VALID_FUEL_L
                || Double.isNaN(clusterDteKm) || Double.isInfinite(clusterDteKm)
                || clusterDteKm < 0.0 || clusterDteKm > MAX_VALID_CLUSTER_DTE_KM) {
            return false;
        }

        if (sampleCount < MAX_CLUSTER_SAMPLES) {
            sampleFuel[sampleCount] = fuelL;
            sampleDte[sampleCount] = clusterDteKm;
            sampleCount++;
        } else {
            System.arraycopy(sampleFuel, 1, sampleFuel, 0, MAX_CLUSTER_SAMPLES - 1);
            System.arraycopy(sampleDte, 1, sampleDte, 0, MAX_CLUSTER_SAMPLES - 1);
            sampleFuel[MAX_CLUSTER_SAMPLES - 1] = fuelL;
            sampleDte[MAX_CLUSTER_SAMPLES - 1] = clusterDteKm;
        }

        if (sampleCount < 2) { anchorEcon(fuelL, clusterDteKm); return false; }

        double minF = sampleFuel[0];
        double maxF = sampleFuel[0];
        double sumX = 0.0;
        double sumY = 0.0;
        for (int i = 0; i < sampleCount; i++) {
            double x = sampleFuel[i];
            double y = sampleDte[i];
            if (x < minF) minF = x;
            if (x > maxF) maxF = x;
            sumX += x;
            sumY += y;
        }
        if ((maxF - minF) < MIN_CLUSTER_FUEL_SPAN_L) { anchorEcon(fuelL, clusterDteKm); return false; }

        double meanX = sumX / sampleCount;
        double meanY = sumY / sampleCount;
        double sxx = 0.0;
        double sxy = 0.0;
        for (int i = 0; i < sampleCount; i++) {
            double dx = sampleFuel[i] - meanX;
            double dy = sampleDte[i] - meanY;
            sxx += dx * dx;
            sxy += dx * dy;
        }
        if (sxx <= 1e-9) return false;

        double rawEcon = sxy / sxx;
        double b = meanY - rawEcon * meanX;
        double clampedEcon = clamp(rawEcon, MIN_FIT_ECON, MAX_FIT_ECON);
        double rawReserve = (rawEcon > 1e-9) ? (-b / rawEcon) : ((clampedEcon * meanX - meanY) / clampedEcon);
        double clampedReserve = clamp(rawReserve, MIN_FIT_RESERVE_L, MAX_FIT_RESERVE_L);

        this.econ = clampedEcon;
        this.reserveL = clampedReserve;
        return true;
    }

    /**
     * Chưa đủ mốc để khớp OLS thì vẫn neo econ theo mốc taplo mới nhất
     * (econ = dte / (fuelL - reserveL), kẹp [8, 20]) – để km còn lại bám số taplo ngay từ mốc đầu tiên.
     */
    private void anchorEcon(double fuelL, double clusterDteKm) {
        double usable = fuelL - reserveL;
        if (usable < 3.0 || clusterDteKm <= 0.0) return;
        this.econ = clamp(clusterDteKm / usable, MIN_FIT_ECON, MAX_FIT_ECON);
    }

    public int clusterSampleCount() {
        return sampleCount;
    }

    private static double clamp(double v, double lo, double hi) {
        if (v < lo) return lo;
        if (v > hi) return hi;
        return v;
    }

    private void addToWindow(double v) {
        window[winHead] = v;
        winHead = (winHead + 1) % MEDIAN_WINDOW;
        if (winCount < MEDIAN_WINDOW) winCount++;
    }

    private double computeMedian() {
        double[] tmp = new double[winCount];
        System.arraycopy(window, 0, tmp, 0, winCount);
        Arrays.sort(tmp);
        int mid = winCount / 2;
        if ((winCount & 1) == 1) {
            return tmp[mid];
        }
        return (tmp[mid - 1] + tmp[mid]) * 0.5;
    }

    /** Mức xăng sau lọc median 5 (lít), hoặc NaN nếu chưa có mẫu hợp lệ. */
    public double fuelL() {
        return currentFuelL;
    }

    /**
     * 2.3.2 (A1): mức xăng ước tính (lít) sau khi trừ xăng đã đốt kể từ nấc gần nhất,
     * kẹp đáy reserveL (khi bình > reserveL) và không nhảy tăng khi đang chạy (chỉ tăng khi đổ xăng).
     */
    public double fuelEstL() {
        if (Double.isNaN(currentFuelL)) return Double.NaN;
        double f = Double.isNaN(dispFuelL) ? currentFuelL : dispFuelL;
        if (currentFuelL > reserveL && f < reserveL) f = reserveL;
        return f;
    }

    /** Lượng xăng đã đốt tích luỹ (lít) kể từ lần đổi nấc gần nhất. */
    public double burnL() {
        return burnL;
    }

    /** Mốc thời gian (ms) lần xác nhận đổ xăng gần nhất, hoặc -1 nếu chưa đổ xăng trong phiên. */
    public long lastRefuelTsMs() {
        return lastRefuelTsMs;
    }

    /** Hiệu suất tiêu hao hiện tại (km/L), khởi tạo 14.0. */
    public double econ() {
        return econ;
    }

    /** Khôi phục / đặt hiệu suất tiêu hao (km/L). Bỏ qua nếu NaN/Inf/<=0. */
    public void setEcon(double econ) {
        if (Double.isNaN(econ) || Double.isInfinite(econ) || econ <= 0.0) return;
        this.econ = econ;
    }

    /** Alias của {@link #econ()} để tương thích lời gọi cũ. */
    public double kmPerL() {
        return econ;
    }

    /** Mức dự trữ đáy bình (lít), mặc định 2.5 L. */
    public double reserveL() {
        return reserveL;
    }

    /** Đặt mức dự trữ đáy bình (lít). Bỏ qua nếu NaN/Inf/âm. */
    public void setReserveL(double reserveL) {
        if (Double.isNaN(reserveL) || Double.isInfinite(reserveL) || reserveL < 0.0) return;
        this.reserveL = reserveL;
    }

    /**
     * Quãng đường còn lại ước tính (km) = max(0, (fuelEstL - reserveL) * econ).
     * Trả NaN nếu chưa có mức xăng hoặc fuelEstL <= reserveL (UI hiện "---").
     */
    public double dteKm() {
        double f = fuelEstL();
        if (Double.isNaN(f) || f <= reserveL) return Double.NaN;
        double d = (f - reserveL) * econ;
        return d > 0.0 ? d : 0.0;
    }

    public long lastFuelTsMs() {
        return lastFuelTsMs;
    }
}

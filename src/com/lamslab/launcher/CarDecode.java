package com.lamslab.launcher;

/** 2.2.0: Giải mã tín hiệu hộp số (7E1 2201A0) & góc đánh lái (7D4 220101), ước lượng số theo tỉ số vòng tua/tốc độ,
 *  và hiệu chỉnh hệ số km còn lại theo đồng hồ taplo. Thuần Java (không phụ thuộc Android) để test trên máy. */
public final class CarDecode {
    /** Giá trị dự phòng khi hồ sơ xe không khai car.dte_k (hồ sơ Seltos: 1.139). Dùng {@link #defaultDteK()} để lấy theo hồ sơ. */
    public static final double DEFAULT_DTE_K = 1.139;

    /** 2.3.23: hệ số km còn lại mặc định theo hồ sơ xe (car.dte_k). */
    public static double defaultDteK() { return CarProfile.get().car("dte_k", DEFAULT_DTE_K); }

    private CarDecode() {}

    /** 7E1 2201A0 → b13 − 40 (°C). Trả Integer.MIN_VALUE nếu thiếu/sai tiêu đề hoặc ngoài −40…160 °C. */
    public static int atfC(String pl) {
        double c = CarProfile.get().num("atf_temp", pl);   // hồ sơ tcu byte 13 − 40, −40..160, payload_prefix
        return Double.isNaN(c) ? Integer.MIN_VALUE : (int) c;
    }

    /** 7E1 2201A0 → b21 (0 = đứng/không số, 1..6); ngoài 0..6 hoặc thiếu → −1. */
    public static int tcuGear(String pl) {
        Integer g = CarProfile.get().raw("tcu_gear", pl);
        return g == null ? -1 : g;
    }

    /** 7E1 2201A0 → b20: 11 → P, 6/9 → N, 5/8 → D, 7/10 → R, khác (0 = khung chuyển) → "". Bảng giá trị nằm trong hồ sơ (signals.selector.values). */
    public static String selector(String pl) {
        return CarProfile.get().enumStr("selector", pl);
    }

    /** 7D4 220101 → int16 có dấu (b2<<8 | b3) × 0.1°; NaN nếu thiếu/sai tiêu đề. */
    public static double steerDeg(String pl) {
        return CarProfile.get().num("steer_deg", pl);
    }

    /** Ước lượng số đang chạy (1..6) từ vòng tua & tốc độ khi chờ 7E1; trả −1 nếu kmh < 8, rpm < 600, hoặc lệch > 25%. */
    public static int gearFromRatio(double rpm, double kmh) {
        if (Double.isNaN(rpm) || Double.isNaN(kmh) || Double.isInfinite(rpm) || Double.isInfinite(kmh)) return -1;
        if (kmh < 8.0 || rpm < 600.0) return -1;
        double r = rpm / kmh;
        if (r <= 0 || Double.isNaN(r) || Double.isInfinite(r)) return -1;
        int bestIdx = -1;
        double bestDist = Double.MAX_VALUE;
        final double[] GEAR_RATIOS = CarProfile.get().gearRatios();
        for (int i = 0; i < GEAR_RATIOS.length; i++) {
            double d = Math.abs(Math.log(r / GEAR_RATIOS[i]));
            if (d < bestDist) {
                bestDist = d;
                bestIdx = i;
            }
        }
        if (bestIdx < 0) return -1;
        double ref = GEAR_RATIOS[bestIdx];
        if (Math.abs(r - ref) / ref > 0.25) return -1;
        return bestIdx + 1;
    }

    /** Hệ số hiệu chỉnh km còn lại = clusterKm / computedKm, kẹp 0.6…1.6; tham số không hợp lệ → NaN. */
    public static double dteK(double clusterKm, double computedKm) {
        if (Double.isNaN(clusterKm) || Double.isNaN(computedKm)
                || Double.isInfinite(clusterKm) || Double.isInfinite(computedKm)
                || clusterKm <= 0 || computedKm <= 0) {
            return Double.NaN;
        }
        double k = clusterKm / computedKm;
        if (k < 0.6) return 0.6;
        if (k > 1.6) return 1.6;
        return k;
    }
}

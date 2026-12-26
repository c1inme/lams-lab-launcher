package com.lamslab.launcher;

/** Tính tiêu hao nhiên liệu. Java thuần, không ném lỗi. */
public final class Fuel {
    private Fuel() {}

    /** L/h: ưu tiên PID 5E (L/h); không có thì MAF (g/s) xăng: MAF*3600/(14.7*745). NaN nếu thiếu cả hai. */
    public static double lph(double pid5e, double maf) {
        if (!Double.isNaN(pid5e) && pid5e >= 0) return pid5e;
        if (!Double.isNaN(maf) && maf >= 0) return maf * 3600.0 / (14.7 * 745.0);
        return Double.NaN;
    }

    // ---- ước lượng speed-density (v2.1.17) cho xe không có PID 10 / 5E ----
    public static final double DEFAULT_DISP_L = 1.591;   // 1.6 (Seltos 1.6 AT, hút khí tự nhiên)
    public static final double DEFAULT_VE = 0.85;
    public static final String SRC_5E = "5E", SRC_MAF = "MAF", SRC_EST = "EST";

    /**
     * L/h ước lượng từ MAP (kPa), IAT (°C), RPM, dung tích (L), VE. NaN nếu thiếu MAP/IAT/RPM.
     * Cắt nhiên liệu: bướm ga ≤1 % && rpm>1200 && km/h>20 → 0.
     */
    public static double estimate(double mapKpa, double iatC, double rpm, double throttle, double kmh, double dispL, double ve) {
        if (Double.isNaN(mapKpa) || Double.isNaN(iatC) || Double.isNaN(rpm) || mapKpa <= 0 || rpm < 0) return Double.NaN;
        if (Double.isNaN(dispL) || dispL <= 0) dispL = DEFAULT_DISP_L;
        if (Double.isNaN(ve) || ve <= 0) ve = DEFAULT_VE;
        if (!Double.isNaN(throttle) && throttle <= 1 && rpm > 1200 && !Double.isNaN(kmh) && kmh > 20) return 0;
        double tK = iatC + 273.15;
        double rho = mapKpa * 1000.0 / (287.05 * tK);              // kg/m3
        double vdot = dispL / 1000.0 * rpm / 120.0 * ve;           // m3/s (4 thì)
        double mafGs = rho * vdot * 1000.0;                        // g/s
        return mafGs * 3600.0 / (14.7 * 745.0);
    }

    /** Nguồn lph theo thứ tự ưu tiên 5E > MAF(10) > EST; null nếu không có. */
    public static String source(double pid5e, double maf, double est) {
        if (!Double.isNaN(pid5e) && pid5e >= 0) return SRC_5E;
        if (!Double.isNaN(maf) && maf >= 0) return SRC_MAF;
        if (!Double.isNaN(est) && est >= 0) return SRC_EST;
        return null;
    }

    /** L/h theo ưu tiên 5E > 10 > ước lượng. */
    public static double lph(double pid5e, double maf, double est) {
        double r = lph(pid5e, maf);
        return Double.isNaN(r) ? (!Double.isNaN(est) && est >= 0 ? est : Double.NaN) : r;
    }

    /** L/100km; NaN khi tốc độ < 20 km/h (đi chậm L/100 vọt vô nghĩa) hoặc thiếu dữ liệu (khi đó UI hiện L/h). */
    public static double l100(double lph, double kmh) {
        if (Double.isNaN(lph) || Double.isNaN(kmh) || kmh < 20) return Double.NaN;
        return lph * 100.0 / kmh;
    }
}

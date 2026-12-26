package com.lamslab.launcher;

/** 2.3.7: chọn mức rút gọn hàng Trip A/B (thuần, test được). widths[i] = bề rộng hàng ở mức i (mức 0 đầy đủ → cuối gọn nhất). */
public final class TripFit {
    private TripFit() {}

    /** Mức đầu tiên vừa khung; không mức nào vừa → mức gọn nhất (cuối). */
    public static int pick(float[] widths, float avail) {
        if (widths == null || widths.length == 0) return 0;
        for (int i = 0; i < widths.length; i++) if (widths[i] <= avail) return i;
        return widths.length - 1;
    }
}

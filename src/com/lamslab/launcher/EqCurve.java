package com.lamslab.launcher;

/** EQ 2.1.27: kiểu sẵn + nội suy sang số band thật của máy. Java thuần, không phụ thuộc Android (có test). */
public final class EqCurve {
    private EqCurve() { }

    /** 10 tần số tham chiếu (Hz). */
    public static final double[] REF_HZ = {31, 62, 125, 250, 500, 1000, 2000, 4000, 8000, 16000};

    public static final String[] KEYS = {"flat", "rock", "pop", "ballad", "bolero", "jazz", "classic", "edm", "voice"};
    public static final String[] NAMES = {"Phẳng", "Rock", "Pop", "Ballad", "Bolero / Trữ tình", "Jazz", "Cổ điển", "EDM / Bass mạnh", "Giọng nói"};
    private static final float[][] DB = {
        {0, 0, 0, 0, 0, 0, 0, 0, 0, 0},
        {5, 4, 3, 1, -1, -1, 1, 3, 4, 5},
        {-1, 1, 3, 4, 3, 1, 0, -1, -1, -1},
        {3, 2, 1, 0, -1, 0, 1, 2, 3, 2},
        {2, 2, 1, 1, 2, 3, 3, 2, 1, 0},
        {3, 2, 1, 2, -1, -1, 0, 1, 2, 3},
        {4, 3, 2, 1, 0, 0, 0, 1, 2, 3},
        {6, 5, 4, 1, 0, -1, 0, 1, 2, 3},
        {-3, -2, -1, 1, 3, 4, 4, 3, 1, -1},
    };
    /** Bass mặc định (0–1000) theo kiểu. */
    private static final int[] BASS = {0, 300, 0, 0, 0, 0, 0, 600, 0};

    public static int indexOf(String key) {
        for (int i = 0; i < KEYS.length; i++) if (KEYS[i].equals(key)) return i;
        return -1;
    }

    /** dB tham chiếu của kiểu sẵn (bản sao); khoá lạ → phẳng. */
    public static float[] presetDb(String key) {
        int i = indexOf(key);
        return DB[i < 0 ? 0 : i].clone();
    }

    public static int presetBass(String key) {
        int i = indexOf(key);
        return i < 0 ? 0 : BASS[i];
    }

    /** CSV 10 số dB → mảng; sai định dạng → null. */
    public static float[] parseCsv(String s) {
        if (s == null || s.length() == 0) return null;
        String[] p = s.split(",");
        if (p.length != REF_HZ.length) return null;
        float[] r = new float[p.length];
        try { for (int i = 0; i < p.length; i++) r[i] = Float.parseFloat(p[i].trim()); }
        catch (NumberFormatException e) { return null; }
        return r;
    }

    public static String toCsv(float[] db) {
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < db.length; i++) { if (i > 0) b.append(','); b.append(Math.round(db[i] * 10f) / 10f); }
        return b.toString();
    }

    /** dB tại tần số hz: nội suy tuyến tính theo log2(Hz) giữa các điểm tham chiếu; ngoài biên giữ nguyên giá trị biên. */
    public static double dbAt(float[] refDb, double hz) {
        if (hz <= REF_HZ[0]) return refDb[0];
        int n = REF_HZ.length;
        if (hz >= REF_HZ[n - 1]) return refDb[n - 1];
        double x = log2(hz);
        for (int i = 0; i < n - 1; i++) {
            if (hz <= REF_HZ[i + 1]) {
                double x0 = log2(REF_HZ[i]), x1 = log2(REF_HZ[i + 1]);
                double t = (x - x0) / (x1 - x0);
                return refDb[i] + (refDb[i + 1] - refDb[i]) * t;
            }
        }
        return refDb[n - 1];
    }

    /** Mức từng band thật (mB) cho tần số tâm (mHz), kẹp trong [minMb, maxMb]. */
    public static short[] levelsFor(float[] refDb, int[] centerMilliHz, int minMb, int maxMb) {
        short[] out = new short[centerMilliHz.length];
        for (int b = 0; b < out.length; b++) {
            double hz = centerMilliHz[b] / 1000.0;
            long mb = Math.round(dbAt(refDb, hz) * 100.0);
            if (mb < minMb) mb = minMb;
            if (mb > maxMb) mb = maxMb;
            out[b] = (short) mb;
        }
        return out;
    }

    private static double log2(double v) { return Math.log(v) / Math.log(2); }
}

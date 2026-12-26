package com.lamslab.launcher;

/**
 * Bộ phân tích phổ âm thanh Java thuần (không phụ thuộc Android, test được trên Mac).
 *
 * Đầu vào: mảng byte[] FFT theo định dạng Android Visualizer.getFft():
 *   fft[0] = DC (bin 0, byte có dấu -128..127)
 *   fft[1] = Nyquist (bin N/2, byte có dấu -128..127)
 *   fft[2*k], fft[2*k + 1] = phần thực, phần ảo của bin k (1 <= k < N/2)
 *
 * Đầu ra (không cấp phát mỗi lần gọi process()):
 *   - 28 dải log ~40 Hz..14 kHz trong [0..1] (dải thấp nội suy tuyến tính khi hẹp hơn 1 bin)
 *   - Nén dB + tự cân biên độ (AGC) theo đỉnh trượt, chặn sàn nhiễu để im lặng/nhiễu ±1 -> 0
 *   - Năng lượng bass thô 40..150 Hz [0..1]
 *   - Năng lượng tổng [0..1]
 *   - Onset bass [0..1] dựa trên spectral flux dương so ngưỡng thích nghi (không phụ thuộc dải cao)
 */
public final class AudioSpectrum {
    public static final int BANDS = 28;

    private static final float MIN_FREQ_HZ = 40.0f;
    private static final float MAX_FREQ_HZ = 14000.0f;
    private static final float BASS_LO_HZ = 40.0f;
    private static final float BASS_HI_HZ = 150.0f;

    // Ngưỡng sàn nhiễu cho từng bin FFT: nhiễu byte ±1 có |re|,|im| <= 1 => mag <= sqrt(2) ~= 1.414
    private static final float BIN_NOISE_FLOOR = 1.6f;
    private static final float BIN_NOISE_FLOOR_SQ = BIN_NOISE_FLOOR * BIN_NOISE_FLOOR;
    private static final float SILENCE_PEAK_THRESH = 0.45f;

    // Tự cân biên độ (AGC) theo đỉnh trượt + nén dB
    private static final float AGC_MIN_PEAK = 6.0f;
    private static final float AGC_RELEASE_TAU_SEC = 1.8f;
    private static final float DB_RANGE = 32.0f;

    // Phát hiện onset bass bằng positive spectral flux
    private static final int FLUX_HIST = 16;
    private static final float FLUX_MIN_THRESH = 2.0f;
    private static final float FLUX_ADAPT_MULT = 1.65f;
    private static final float FLUX_ADAPT_BIAS = 0.8f;
    private static final long ONSET_REFRACTORY_MS = 220L;

    private final float[] bands = new float[BANDS];
    private final float[] rawBand = new float[BANDS];
    private final float[] bandLoBin = new float[BANDS];
    private final float[] bandHiBin = new float[BANDS];
    private final float[] bandCenterBin = new float[BANDS];

    private float[] binMag = new float[1025];
    private float[] prevBassMag = new float[64];

    private final float[] fluxHist = new float[FLUX_HIST];
    private int fluxHistPos = 0;
    private float fluxHistSum = 0f;

    private int cachedFftLen = -1;
    private int cachedSampleRateHz = -1;
    private int bassBinLo = 1;
    private int bassBinHi = 4;
    private float bassLoFrac = 0.9f;
    private float bassHiFrac = 3.5f;

    private float agcPeak = AGC_MIN_PEAK;
    private float bassAvgLin = 0f;
    private boolean hasPrevFrame = false;
    private long lastProcessMs = -1L;
    private long lastOnsetMs = -10000L;

    private float bassEnergy = 0f;
    private float totalEnergy = 0f;
    private float bassOnset = 0f;
    private boolean signalPresent = false;

    public AudioSpectrum() {
        reset();
    }

    /** Chuyển Visualizer.getSamplingRate() (milliHertz) về Hz an toàn. */
    public static int milliHzToHz(int samplingRateMilliHz) {
        if (samplingRateMilliHz >= 8000000) return samplingRateMilliHz / 1000;
        if (samplingRateMilliHz >= 8000 && samplingRateMilliHz <= 192000) return samplingRateMilliHz;
        return 44100;
    }

    /** Đưa toàn bộ trạng thái phân tích về mặc định (không cấp phát). */
    public void reset() {
        for (int i = 0; i < BANDS; i++) {
            bands[i] = 0f;
            rawBand[i] = 0f;
        }
        for (int i = 0; i < prevBassMag.length; i++) prevBassMag[i] = 0f;
        for (int i = 0; i < FLUX_HIST; i++) fluxHist[i] = 0f;
        fluxHistPos = 0;
        fluxHistSum = 0f;
        agcPeak = AGC_MIN_PEAK;
        bassAvgLin = 0f;
        hasPrevFrame = false;
        lastProcessMs = -1L;
        lastOnsetMs = -10000L;
        bassEnergy = 0f;
        totalEnergy = 0f;
        bassOnset = 0f;
        signalPresent = false;
    }

    /** Xử lý 1 khung FFT với dấu thời gian tăng đều 33 ms nếu không truyền nowMs. */
    public void process(byte[] fft, int sampleRateHz) {
        long nextMs = (lastProcessMs < 0L) ? 0L : (lastProcessMs + 33L);
        process(fft, sampleRateHz, nextMs);
    }

    /**
     * Xử lý 1 khung FFT từ Visualizer.getFft() (không cấp phát sau lần đầu khớp kích thước/tần số mẫu).
     */
    public void process(byte[] fft, int sampleRateHz, long nowMs) {
        if (fft == null || fft.length < 4) {
            zeroOutputs();
            return;
        }
        int sr = sampleRateHz > 0 ? sampleRateHz : 44100;
        int n = fft.length;
        int halfN = n >> 1;

        ensureTables(n, sr);

        float dt;
        if (lastProcessMs < 0L || nowMs <= lastProcessMs) {
            dt = 0.033f;
        } else {
            dt = (nowMs - lastProcessMs) / 1000f;
            if (dt < 0.005f) dt = 0.005f;
            else if (dt > 0.25f) dt = 0.25f;
        }
        lastProcessMs = nowMs;

        // 1. Tính biên độ từng bin 1..halfN và cắt sàn nhiễu ±1
        binMag[0] = 0f; // bỏ DC
        for (int k = 1; k < halfN; k++) {
            float re = fft[k << 1];
            float im = fft[(k << 1) + 1];
            float sq = re * re + im * im;
            if (sq <= BIN_NOISE_FLOOR_SQ) {
                binMag[k] = 0f;
            } else {
                binMag[k] = (float) Math.sqrt(sq) - BIN_NOISE_FLOOR;
            }
        }
        // Bin Nyquist tại fft[1]
        float nyq = Math.abs((float) fft[1]);
        binMag[halfN] = nyq <= BIN_NOISE_FLOOR ? 0f : (nyq - BIN_NOISE_FLOOR);

        // 2. Gom 28 dải log ~40 Hz..14 kHz (dải hẹp hơn 1 bin -> nội suy tuyến tính)
        float framePeak = 0f;
        for (int i = 0; i < BANDS; i++) {
            float bLo = bandLoBin[i];
            float bHi = bandHiBin[i];
            float bC = bandCenterBin[i];
            float e;
            if (bHi - bLo < 1.0f) {
                if (bC <= 1.0f) {
                    float w = bC < 0.55f ? 0.55f : bC;
                    e = binMag[1] * w;
                } else {
                    int k0 = (int) bC;
                    if (k0 >= halfN) {
                        e = binMag[halfN];
                    } else {
                        float frac = bC - k0;
                        e = binMag[k0] * (1f - frac) + binMag[k0 + 1] * frac;
                    }
                }
            } else {
                int kStart = (int) Math.floor(bLo);
                int kEnd = (int) Math.ceil(bHi);
                if (kStart < 1) kStart = 1;
                if (kEnd > halfN) kEnd = halfN;
                float sumSq = 0f;
                for (int k = kStart; k <= kEnd; k++) {
                    float ovLo = (k - 0.5f) > bLo ? (k - 0.5f) : bLo;
                    float ovHi = (k + 0.5f) < bHi ? (k + 0.5f) : bHi;
                    float w = ovHi - ovLo;
                    if (w > 0f) {
                        float m = binMag[k];
                        sumSq += w * m * m;
                    }
                }
                e = sumSq > 0f ? (float) Math.sqrt(sumSq) : 0f;
            }
            rawBand[i] = e;
            if (e > framePeak) framePeak = e;
        }

        // 3. Năng lượng bass thô 40..150 Hz + spectral flux dương trên đúng dải bass
        float bassSq = 0f;
        float flux = 0f;
        int bassSpan = bassBinHi - bassBinLo + 1;
        for (int idx = 0; idx < bassSpan; idx++) {
            int k = bassBinLo + idx;
            float ovLo = (k - 0.5f) > bassLoFrac ? (k - 0.5f) : bassLoFrac;
            float ovHi = (k + 0.5f) < bassHiFrac ? (k + 0.5f) : bassHiFrac;
            float w = ovHi - ovLo;
            if (w <= 0f) continue;
            float m = binMag[k];
            bassSq += w * m * m;
            if (hasPrevFrame) {
                float diff = m - prevBassMag[idx];
                if (diff > 0f) flux += w * diff;
            }
            prevBassMag[idx] = m;
        }
        float bassLin = bassSq > 0f ? (float) Math.sqrt(bassSq) : 0f;

        // 4. Kiểm tra im lặng trước khi chạy AGC để không khuếch đại nhiễu
        if (framePeak < SILENCE_PEAK_THRESH) {
            signalPresent = false;
            for (int i = 0; i < BANDS; i++) bands[i] = 0f;
            bassEnergy = 0f;
            totalEnergy = 0f;
            bassOnset = 0f;
            // Hạ chậm đỉnh AGC về tối thiểu AGC_MIN_PEAK (không bao giờ hạ xuống dưới sàn)
            float decay = (float) Math.exp(-dt / AGC_RELEASE_TAU_SEC);
            agcPeak = Math.max(AGC_MIN_PEAK, agcPeak * decay);
            bassAvgLin *= (float) Math.exp(-dt / 0.35f);
            pushFluxHistory(0f);
            hasPrevFrame = true;
            return;
        }

        signalPresent = true;

        // 5. Tự cân biên độ (AGC) theo đỉnh trượt: lên tức thì, hạ êm theo hằng số thời gian
        float decay = (float) Math.exp(-dt / AGC_RELEASE_TAU_SEC);
        float decayedPeak = Math.max(AGC_MIN_PEAK, agcPeak * decay);
        agcPeak = framePeak > decayedPeak ? framePeak : decayedPeak;
        float refPeak = agcPeak > AGC_MIN_PEAK ? agcPeak : AGC_MIN_PEAK;

        // 6. Nén dB cho 28 dải + năng lượng tổng & bass chuẩn hoá [0..1]
        float bandSqSum = 0f;
        float bandMax = 0f;
        for (int i = 0; i < BANDS; i++) {
            float v = compressDb(rawBand[i] / refPeak);
            bands[i] = v;
            bandSqSum += v * v;
            if (v > bandMax) bandMax = v;
        }
        float bandRms = (float) Math.sqrt(bandSqSum / BANDS);
        totalEnergy = clamp01(bandRms * 0.75f + bandMax * 0.25f);
        bassEnergy = compressDb(bassLin / refPeak);

        // 7. Onset bass: so spectral flux dương với ngưỡng thích nghi trước khi đẩy vào lịch sử
        float meanFlux = fluxHistSum / FLUX_HIST;
        float adaptThresh = meanFlux * FLUX_ADAPT_MULT + FLUX_ADAPT_BIAS;
        float relFloor = bassAvgLin * 0.22f;
        float thresh = FLUX_MIN_THRESH;
        if (adaptThresh > thresh) thresh = adaptThresh;
        if (relFloor > thresh) thresh = relFloor;

        boolean refractoryOk = (lastOnsetMs < 0L) || (nowMs - lastOnsetMs >= ONSET_REFRACTORY_MS);
        if (hasPrevFrame && flux > thresh && bassLin >= 1.5f && refractoryOk) {
            float excess = (flux - thresh) / (thresh > 1f ? thresh : 1f);
            bassOnset = clamp01(0.45f + 0.35f * excess);
            lastOnsetMs = nowMs;
        } else {
            bassOnset = 0f;
        }

        pushFluxHistory(flux);
        float bassEma = Math.min(1f, dt * 3.0f);
        bassAvgLin += (bassLin - bassAvgLin) * bassEma;
        hasPrevFrame = true;
    }

    private void ensureTables(int fftLen, int sampleRateHz) {
        int halfN = fftLen >> 1;
        if (binMag.length < halfN + 1) {
            binMag = new float[halfN + 1];
        }
        if (fftLen == cachedFftLen && sampleRateHz == cachedSampleRateHz) {
            return;
        }
        cachedFftLen = fftLen;
        cachedSampleRateHz = sampleRateHz;

        float df = sampleRateHz / (float) fftLen;
        float maxFreq = Math.min(MAX_FREQ_HZ, sampleRateHz * 0.48f);
        if (maxFreq <= MIN_FREQ_HZ * 2f) maxFreq = MIN_FREQ_HZ * 2f;
        double ratio = maxFreq / (double) MIN_FREQ_HZ;

        for (int i = 0; i < BANDS; i++) {
            double fLo = MIN_FREQ_HZ * Math.pow(ratio, i / (double) BANDS);
            double fHi = MIN_FREQ_HZ * Math.pow(ratio, (i + 1) / (double) BANDS);
            double fC = Math.sqrt(fLo * fHi);
            bandLoBin[i] = (float) (fLo / df);
            bandHiBin[i] = (float) (fHi / df);
            bandCenterBin[i] = (float) (fC / df);
        }

        bassLoFrac = BASS_LO_HZ / df;
        bassHiFrac = BASS_HI_HZ / df;
        bassBinLo = Math.max(1, (int) Math.floor(bassLoFrac));
        bassBinHi = Math.min(halfN, (int) Math.ceil(bassHiFrac));
        if (bassBinHi < bassBinLo) bassBinHi = bassBinLo;

        int span = bassBinHi - bassBinLo + 1;
        if (prevBassMag.length < span) {
            prevBassMag = new float[span];
        }
        for (int i = 0; i < prevBassMag.length; i++) prevBassMag[i] = 0f;
        hasPrevFrame = false;
    }

    private void pushFluxHistory(float flux) {
        fluxHistSum -= fluxHist[fluxHistPos];
        fluxHist[fluxHistPos] = flux;
        fluxHistSum += flux;
        if (fluxHistSum < 0f) fluxHistSum = 0f;
        fluxHistPos++;
        if (fluxHistPos >= FLUX_HIST) fluxHistPos = 0;
    }

    private void zeroOutputs() {
        for (int i = 0; i < BANDS; i++) bands[i] = 0f;
        bassEnergy = 0f;
        totalEnergy = 0f;
        bassOnset = 0f;
        signalPresent = false;
    }

    private static float compressDb(float linearRatio) {
        if (linearRatio <= 0.0001f) return 0f;
        if (linearRatio > 1.0f) linearRatio = 1.0f;
        float db = (float) (20.0 * Math.log10(linearRatio));
        float norm = (db + DB_RANGE) / DB_RANGE;
        if (norm <= 0f) return 0f;
        if (norm >= 1f) return 1f;
        // Cong nhẹ để tách nền nhỏ khỏi đỉnh nổi bật (vẫn giữ 1/8 biên độ sau AGC ở mức cao)
        return norm * (0.45f + 0.55f * norm);
    }

    private static float clamp01(float v) {
        return v < 0f ? 0f : (v > 1f ? 1f : v);
    }

    public void copyBands(float[] out28) {
        if (out28 == null) return;
        int len = Math.min(BANDS, out28.length);
        System.arraycopy(bands, 0, out28, 0, len);
    }

    public float[] bandsView() { return bands; }
    public float getBassEnergy() { return bassEnergy; }
    public float getTotalEnergy() { return totalEnergy; }
    public float getBassOnset() { return bassOnset; }
    public boolean isBassOnset() { return bassOnset > 0f; }
    public boolean hasSignal() { return signalPresent; }
}

import com.lamslab.launcher.AudioSpectrum;
import com.lamslab.launcher.MusicFxLogic;

import java.util.Random;

/**
 * Unit test Java thuần cho AudioSpectrum (2.3.63) – chạy trên Mac không cần Android SDK.
 * Dùng FFT 1024 điểm thật trên tín hiệu PCM tổng hợp, đóng gói đúng định dạng Android Visualizer.getFft():
 *   fft[0] = DC, fft[1] = Nyquist, fft[2*k] = re, fft[2*k+1] = im (byte có dấu -128..127).
 */
public final class AudioSpectrumTest {
    private static int pass = 0, fail = 0;

    private static void ok(String name, boolean cond) {
        if (cond) {
            pass++;
        } else {
            fail++;
            System.out.println("FAIL: " + name);
        }
    }

    /** Radix-2 FFT 1024 điểm in-place. */
    private static void fft(double[] re, double[] im) {
        int n = re.length;
        for (int i = 1, j = 0; i < n; i++) {
            int bit = n >> 1;
            for (; (j & bit) != 0; bit >>= 1) j ^= bit;
            j ^= bit;
            if (i < j) {
                double tr = re[i]; re[i] = re[j]; re[j] = tr;
                double ti = im[i]; im[i] = im[j]; im[j] = ti;
            }
        }
        for (int len = 2; len <= n; len <<= 1) {
            double ang = -2.0 * Math.PI / len;
            double wlenR = Math.cos(ang), wlenI = Math.sin(ang);
            for (int i = 0; i < n; i += len) {
                double wR = 1.0, wI = 0.0;
                int half = len >> 1;
                for (int j = 0; j < half; j++) {
                    int u = i + j, v = i + j + half;
                    double uR = re[u], uI = im[u];
                    double vR = re[v] * wR - im[v] * wI;
                    double vI = re[v] * wI + im[v] * wR;
                    re[u] = uR + vR; im[u] = uI + vI;
                    re[v] = uR - vR; im[v] = uI - vI;
                    double nR = wR * wlenR - wI * wlenI;
                    wI = wR * wlenI + wI * wlenR;
                    wR = nR;
                }
            }
        }
    }

    /**
     * Chuyển cửa sổ PCM [-1..1] dài N thành byte[] FFT theo định dạng Android Visualizer.getFft()
     * (cửa sổ Hann, chuẩn hoá biên độ tương đương SCALING_MODE_NORMALIZED: sin toàn thang -> ~100).
     */
    private static byte[] pcmToVisualizerFft(double[] pcm) {
        int n = pcm.length;
        double[] re = new double[n];
        double[] im = new double[n];
        for (int i = 0; i < n; i++) {
            double win = 0.5 - 0.5 * Math.cos((2.0 * Math.PI * i) / (n - 1));
            re[i] = pcm[i] * win;
        }
        fft(re, im);

        byte[] out = new byte[n];
        // Với cửa sổ Hann, biên độ sin toàn thang ở bin đỉnh là N/4; scale * (100 / (N/4)) = 400/N
        double scale = 400.0 / n;
        out[0] = clampByte(re[0] * scale);
        out[1] = clampByte(re[n / 2] * scale);
        for (int k = 1; k < n / 2; k++) {
            out[2 * k] = clampByte(re[k] * scale);
            out[2 * k + 1] = clampByte(im[k] * scale);
        }
        return out;
    }

    private static byte clampByte(double v) {
        int iv = (int) Math.round(v);
        if (iv > 127) iv = 127;
        else if (iv < -128) iv = -128;
        return (byte) iv;
    }

    private static double[] synthSine(int n, int sr, double freqHz, double amp, double phaseRad) {
        double[] pcm = new double[n];
        for (int i = 0; i < n; i++) {
            pcm[i] = amp * Math.sin(2.0 * Math.PI * freqHz * i / sr + phaseRad);
        }
        return pcm;
    }

    /** Tổng hợp 10 giây PCM: kick (65 Hz tắt dần nhanh) đúng BPM + hi-hat (7–11 kHz) vào phách nghịch. */
    private static int countKickOnsets(double bpm, int sr, int durationSec) {
        int totalSamples = sr * durationSec;
        double[] audio = new double[totalSamples];
        double beatSec = 60.0 / bpm;
        Random rng = new Random(12345L);

        // Bắt đầu nhịp đầu tiên tại t = 0.25 s để frame 0 khởi tạo nền im trước cú kick đầu
        for (double tBeat = 0.25; tBeat < durationSec - 0.05; tBeat += beatSec) {
            int start = (int) Math.round(tBeat * sr);
            int kickLen = (int) (0.14 * sr);
            for (int j = 0; j < kickLen && start + j < totalSamples; j++) {
                double t = j / (double) sr;
                // Kick trống: quét tần 115 Hz -> 55 Hz, bao biên độ tắt dần ~45 ms
                double env = Math.exp(-t / 0.045);
                double f = 55.0 + 60.0 * Math.exp(-t / 0.025);
                audio[start + j] += 0.85 * env * Math.sin(2.0 * Math.PI * f * t);
            }
            // Hi-hat dải cao (7..11 kHz) ở giữa 2 nhịp kick (phách nghịch) để kiểm không gây onset giả
            double tHat = tBeat + beatSec * 0.5;
            if (tHat < durationSec - 0.05) {
                int hStart = (int) Math.round(tHat * sr);
                int hatLen = (int) (0.045 * sr);
                for (int j = 0; j < hatLen && hStart + j < totalSamples; j++) {
                    double t = j / (double) sr;
                    double env = Math.exp(-t / 0.015);
                    double hi = Math.sin(2.0 * Math.PI * 8200.0 * t)
                            + 0.7 * Math.sin(2.0 * Math.PI * 10400.0 * t)
                            + 0.3 * (rng.nextDouble() * 2.0 - 1.0) * Math.sin(2.0 * Math.PI * 9100.0 * t);
                    audio[hStart + j] += 0.45 * env * hi;
                }
            }
        }

        AudioSpectrum spec = new AudioSpectrum();
        double[] win = new double[1024];
        int onsets = 0;
        long nowMs = 0L;
        int hop = (int) Math.round(sr * 0.033); // poll ~30 lần/giây
        for (int pos = 0; pos + 1024 <= totalSamples; pos += hop) {
            System.arraycopy(audio, pos, win, 0, 1024);
            byte[] fftBytes = pcmToVisualizerFft(win);
            spec.process(fftBytes, sr, nowMs);
            if (spec.isBassOnset()) onsets++;
            nowMs += 33L;
        }
        return onsets;
    }

    public static void main(String[] args) {
        final int SR = 44100;
        final int N = 1024;
        float[] bands = new float[AudioSpectrum.BANDS];

        // 1. Sin 60 Hz -> chỉ cột bass (0..5) cao, dải trung & cao gần 0, dải thấp không trùng/rỗng
        AudioSpectrum sp60 = new AudioSpectrum();
        byte[] fft60 = pcmToVisualizerFft(synthSine(N, SR, 60.0, 0.9, 0.0));
        for (int f = 0; f < 5; f++) sp60.process(fft60, SR, f * 33L);
        sp60.copyBands(bands);
        float maxBass60 = 0f, maxMidHigh60 = 0f;
        for (int i = 0; i < 6; i++) if (bands[i] > maxBass60) maxBass60 = bands[i];
        for (int i = 8; i < AudioSpectrum.BANDS; i++) if (bands[i] > maxMidHigh60) maxMidHigh60 = bands[i];
        boolean lowDistinct = (bands[0] > 0.1f && bands[1] > 0.1f && bands[2] > 0.1f)
                && (Math.abs(bands[0] - bands[2]) > 0.005f || Math.abs(bands[1] - bands[3]) > 0.005f);
        ok("Sin 60 Hz: chỉ cột bass cao (>0.75) và dải trung/cao ~0 (<0.08)",
                maxBass60 > 0.75f && maxMidHigh60 < 0.08f && sp60.getBassEnergy() > 0.7f);
        ok("Sin 60 Hz: dải thấp nội suy không rỗng & không trùng cứng", lowDistinct);

        // 2. Sin 5 kHz -> chỉ cột cao (20..26) cao, bass & trung thấp ~0
        AudioSpectrum sp5k = new AudioSpectrum();
        byte[] fft5k = pcmToVisualizerFft(synthSine(N, SR, 5000.0, 0.9, 0.0));
        for (int f = 0; f < 5; f++) sp5k.process(fft5k, SR, f * 33L);
        sp5k.copyBands(bands);
        float maxLowMid5k = 0f, maxHigh5k = 0f;
        for (int i = 0; i < 20; i++) if (bands[i] > maxLowMid5k) maxLowMid5k = bands[i];
        for (int i = 21; i <= 25; i++) if (bands[i] > maxHigh5k) maxHigh5k = bands[i];
        ok("Sin 5 kHz: chỉ cột cao (21..25) cao (>0.75), dải trầm/trung ~0 (<0.08), bass ~0",
                maxHigh5k > 0.75f && maxLowMid5k < 0.08f && sp5k.getBassEnergy() < 0.05f);

        // 3. Im lặng & nhiễu ±1 -> tất cả 28 cột = 0, không khuếch đại nhiễu, không phát onset
        AudioSpectrum spSil = new AudioSpectrum();
        byte[] zeros = new byte[N];
        for (int f = 0; f < 20; f++) spSil.process(zeros, SR, f * 33L);
        spSil.copyBands(bands);
        float maxZero = 0f;
        for (int i = 0; i < AudioSpectrum.BANDS; i++) if (bands[i] > maxZero) maxZero = bands[i];
        ok("Im lặng tuyệt đối -> 28 cột = 0, bass = 0, total = 0, hasSignal = false",
                maxZero == 0f && spSil.getBassEnergy() == 0f && spSil.getTotalEnergy() == 0f
                        && !spSil.isBassOnset() && !spSil.hasSignal());

        Random rng = new Random(42L);
        byte[] noise1 = new byte[N];
        float maxNoise = 0f;
        boolean anyNoiseOnset = false;
        for (int f = 0; f < 60; f++) {
            for (int k = 0; k < N; k++) noise1[k] = (byte) (rng.nextInt(3) - 1); // {-1, 0, +1}
            spSil.process(noise1, SR, (20 + f) * 33L);
            spSil.copyBands(bands);
            for (int i = 0; i < AudioSpectrum.BANDS; i++) if (bands[i] > maxNoise) maxNoise = bands[i];
            if (spSil.isBassOnset()) anyNoiseOnset = true;
        }
        ok("Nhiễu byte ±1 kéo dài -> 0 tuyệt đối (không khuếch đại nhiễu, không onset giả)",
                maxNoise == 0f && !anyNoiseOnset && spSil.getTotalEnergy() == 0f && !spSil.hasSignal());

        // 4. Kick tổng hợp 120 BPM có hi-hat -> đếm onset đúng nhịp trong 10 s (sai <= 1)
        // tBeat = 0.25, 0.75, ..., 9.75 -> đúng 20 nhịp kick trong 10 s
        int onsets120 = countKickOnsets(120.0, SR, 10);
        ok("Kick 120 BPM + hi-hat (10 s, kỳ vọng 20 nhịp, sai <= 1): thực tế=" + onsets120,
                Math.abs(onsets120 - 20) <= 1);

        // 5. Kick tổng hợp 90 BPM có hi-hat -> đếm onset đúng nhịp trong 10 s (sai <= 1)
        // tBeat = 0.25 + k*(2/3) < 9.95 -> k = 0..14 -> đúng 15 nhịp kick trong 10 s
        int onsets90 = countKickOnsets(90.0, SR, 10);
        ok("Kick 90 BPM + hi-hat (10 s, kỳ vọng 15 nhịp, sai <= 1): thực tế=" + onsets90,
                Math.abs(onsets90 - 15) <= 1);

        // 6. Nhạc nhỏ 1/8 biên độ vẫn ra >= 0.5 đỉnh (cả khi khởi động lẫn sau khi qua đoạn nhạc to)
        AudioSpectrum spQuiet = new AudioSpectrum();
        byte[] fftQuiet = pcmToVisualizerFft(synthSine(N, SR, 440.0, 0.125, 0.0));
        for (int f = 0; f < 10; f++) spQuiet.process(fftQuiet, SR, f * 33L);
        spQuiet.copyBands(bands);
        float peakQuietCold = 0f;
        for (int i = 0; i < AudioSpectrum.BANDS; i++) if (bands[i] > peakQuietCold) peakQuietCold = bands[i];
        ok("Nhạc nhỏ 1/8 biên độ (từ đầu) vẫn đạt đỉnh >= 0.5: " + peakQuietCold,
                peakQuietCold >= 0.5f && spQuiet.hasSignal());

        // Chuyển từ nhạc to (1.0) sang nhạc nhỏ (1/8) trong ~3 s -> AGC hạ đỉnh mượt, đỉnh vẫn >= 0.5
        byte[] fftLoud = pcmToVisualizerFft(synthSine(N, SR, 440.0, 1.0, 0.0));
        long tMs = 1000L;
        for (int f = 0; f < 10; f++) { spQuiet.process(fftLoud, SR, tMs); tMs += 33L; }
        for (int f = 0; f < 90; f++) { spQuiet.process(fftQuiet, SR, tMs); tMs += 33L; }
        spQuiet.copyBands(bands);
        float peakQuietAfterLoud = 0f;
        for (int i = 0; i < AudioSpectrum.BANDS; i++) if (bands[i] > peakQuietAfterLoud) peakQuietAfterLoud = bands[i];
        ok("Nhạc nhỏ 1/8 biên độ sau đoạn to (AGC trượt) vẫn đạt đỉnh >= 0.5: " + peakQuietAfterLoud,
                peakQuietAfterLoud >= 0.5f);

        // 7. Chuyển đổi mHz -> Hz + an toàn lái cho BeatTracker.updateFromOnset
        ok("milliHzToHz chuẩn cho 44100000 / 48000000 / fallback",
                AudioSpectrum.milliHzToHz(44100000) == 44100
                        && AudioSpectrum.milliHzToHz(48000000) == 48000
                        && AudioSpectrum.milliHzToHz(0) == 44100);

        MusicFxLogic.BeatTracker bt = new MusicFxLogic.BeatTracker();
        boolean first = bt.updateFromOnset(0.85f, 0.033f, 1000L, 0f, true);
        boolean tooSoon = bt.updateFromOnset(0.90f, 0.033f, 1200L, 0f, true); // cách 200 ms < 350 ms
        boolean okLater = bt.updateFromOnset(0.85f, 0.033f, 1360L, 0f, true); // cách 360 ms >= 350 ms
        ok("BeatTracker.updateFromOnset giữ khoảng cách beat >= 350 ms & flash >= 400 ms",
                first && !tooSoon && okLater && bt.getBeatCount() == 2 && bt.getFlashCount() == 1);

        bt.reset();
        boolean calm = bt.updateFromOnset(0.95f, 0.033f, 1000L, 60f, true);
        ok("BeatTracker.updateFromOnset ở 60 km/h biên độ <= 0.5 & không flash",
                calm && bt.getBeatPulse() <= 0.501f && bt.getFlashPulse() == 0f && bt.getFlashCount() == 0);

        bt.reset();
        boolean fast = bt.updateFromOnset(0.95f, 0.033f, 1000L, 85f, true);
        ok("BeatTracker.updateFromOnset ở >= 80 km/h tĩnh nhẹ, không beat/flash",
                !fast && bt.getBeatCount() == 0 && bt.getBeatPulse() == 0f);

        System.out.println("AudioSpectrumTest: " + pass + " pass, " + fail + " fail");
        if (fail > 0) System.exit(1);
    }
}

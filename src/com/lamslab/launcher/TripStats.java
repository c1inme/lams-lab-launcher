package com.lamslab.launcher;

/** Thống kê chuyến đi + bấm giờ 0–100 km/h. Java thuần; gọi từ 1 thread (ObdLink); copy() để gửi lên UI. */
public final class TripStats {
    public double maxKmh = 0, maxRpm = 0, km = 0, liters = 0;
    /** Lần 0–100 gần nhất / tốt nhất (giây); NaN nếu chưa có. */
    public double last0100 = Double.NaN, best0100 = Double.NaN;

    private long startMs = -1, prevMs = -1;
    private long zeroSince = -1;     // lúc bắt đầu đứng yên (<1 km/h)
    private boolean armed = false;   // đã đứng yên ≥1 s
    private boolean running = false; // đang bấm giờ
    private long runStart = 0;
    private double peak = 0;
    private double elapsedMs = 0;    // thời gian chuyến (chỉ cộng các khoảng đo liên tục)

    private static final long MAX_GAP_MS = 5000;

    public void update(long tMs, double kmh, double rpm, double lph) {
        if (startMs < 0) startMs = tMs;
        if (!Double.isNaN(rpm) && rpm > maxRpm) maxRpm = rpm;
        if (!Double.isNaN(kmh) && kmh > maxKmh) maxKmh = kmh;
        if (prevMs >= 0 && tMs > prevMs) {
            long dt = tMs - prevMs;
            if (dt <= MAX_GAP_MS) {
                elapsedMs += dt;
                if (!Double.isNaN(kmh) && kmh >= 0) km += kmh * dt / 3600000.0;
                if (!Double.isNaN(lph) && lph >= 0) liters += lph * dt / 3600000.0;
            }
        }
        prevMs = tMs;
        zero0100(tMs, kmh);
    }

    private void zero0100(long t, double kmh) {
        if (Double.isNaN(kmh)) return;
        if (kmh < 1) {
            running = false;
            if (zeroSince < 0) zeroSince = t;
            if (t - zeroSince >= 1000) armed = true;
            return;
        }
        zeroSince = -1;
        if (running) {
            if (kmh > peak) peak = kmh;
            if (kmh < peak - 2) { running = false; armed = false; return; } // giảm tốc → huỷ
            if (kmh >= 100) {
                double s = (t - runStart) / 1000.0;
                last0100 = s;
                if (Double.isNaN(best0100) || s < best0100) best0100 = s;
                running = false;
                armed = false;
            }
        } else if (armed) {
            running = true;
            armed = false;
            runStart = t;
            peak = kmh;
        }
    }

    public double seconds() { return elapsedMs / 1000.0; }

    /** Trung bình chuyến L/100km; NaN nếu quãng đường < 0.1 km. */
    public double avgL100() { return km < 0.1 ? Double.NaN : liters * 100.0 / km; }

    /** Xoá chuyến (giữ thành tích 0–100 tốt nhất). */
    public void reset() {
        double b = best0100;
        maxKmh = maxRpm = km = liters = 0;
        last0100 = Double.NaN;
        startMs = prevMs = zeroSince = -1;
        armed = running = false;
        elapsedMs = 0;
        peak = 0;
        best0100 = b;
    }

    /** Nạp thành tích tốt nhất đã lưu (prefs obd_best_0100); giá trị <=0/NaN bị bỏ qua. */
    public void setBest(double s) {
        if (!Double.isNaN(s) && s > 0) best0100 = s;
    }

    public TripStats copy() {
        TripStats c = new TripStats();
        c.maxKmh = maxKmh; c.maxRpm = maxRpm; c.km = km; c.liters = liters;
        c.last0100 = last0100; c.best0100 = best0100;
        c.elapsedMs = elapsedMs;
        return c;
    }
}

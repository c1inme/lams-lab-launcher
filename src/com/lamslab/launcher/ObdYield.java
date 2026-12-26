package com.lamslab.launcher;

import java.util.HashMap;
import java.util.Map;

/**
 * Chế độ "Nhường cổng OBD cho KiaConnect". Lớp thuần (không import Android) để test JVM.
 * Khi nhường: đọc riêng thưa theo bảng gap, tắt quét sâu; sau tắt máy thì nhả cổng (không gửi gì lên bus, chỉ ATRV).
 */
public final class ObdYield {
    /** Nghỉ giữa 2 lệnh PID chuẩn (mode 01) khi nhường. */
    public static final long STD_GAP_MS = 300;
    /** Nhả cổng muộn nhất 3 phút sau tắt máy dù ParkAlert chưa kiểm xong. */
    public static final long RELEASE_MAX_MS = 180000;
    /** Máy phát đang sạc (≥13,0 V) = máy nổ → thức lại. */
    public static final double WAKE_VOLT = 13.0;

    private final Map<String, Long> last = new HashMap<String, Long>();

    /** Khoảng tối thiểu (ms) giữa 2 lần đọc riêng theo header; 0 = TẮT hẳn. */
    public static long minGapMs(String hdr) {
        if (hdr == null) return 0;
        String h = hdr.trim().toUpperCase();
        if (h.equals("770")) return 5000;
        if (h.equals("7E1")) return 10000;
        if (h.equals("7A0")) return 5000;   // 2.3.35: cảm biến sáng B003 đủ nhanh để vào hầm chuyển giao diện đêm
        if (h.equals("7C6")) return 120000;
        if (h.equals("7D4")) return 1000;    // góc lái MDPS 220101 mỗi 1 s (CoPilot nhắc xi nhan + chấm điểm lái)
        if (h.equals("7B3")) return 10000;   // nhiệt độ trong/ngoài xe (OBDb 7B3 220100) mỗi 10 s
        return 0;   // mọi header khác (OBDb/DID…) tắt hẳn
    }

    public synchronized boolean allow(String hdr, long now) {
        long g = minGapMs(hdr);
        if (g <= 0) return false;
        Long t = last.get(norm(hdr));
        return t == null || now - t.longValue() >= g;
    }

    public synchronized void mark(String hdr, long now) { last.put(norm(hdr), Long.valueOf(now)); }

    public synchronized void reset() { last.clear(); }

    private static String norm(String h) { return h == null ? "" : h.trim().toUpperCase(); }

    /** Nhả cổng khi đã tắt máy và (ParkAlert kiểm xong hoặc quá 3 phút). */
    public static boolean shouldRelease(boolean ign, long offAt, boolean parkCheckDone, long now) {
        if (ign) return false;
        return parkCheckDone || now - offAt >= RELEASE_MAX_MS;
    }

    public static boolean wake(double volt) { return volt >= WAKE_VOLT; }
}

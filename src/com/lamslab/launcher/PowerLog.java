package com.lamslab.launcher;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/**
 * 2.3.15: nhật ký nguồn box. Java thuần (không import Android) để test trên Mac.
 * Nhịp tim 10 s ghi (wall, elapsedRealtime, ign, offAt, màn hình); lúc app khởi động so elapsedRealtime:
 * nhỏ hơn lần lưu = box đã khởi động lại (mất điện) → event "reboot"; ign tắt→bật mà không khởi động lại → event "continuous".
 */
public final class PowerLog {
    // ── trạng thái lưu bền (PowerBeat đọc/ghi SharedPreferences) ──
    public long wall, elapsed, offAt;
    public int ign = -1;          // -1 chưa biết, 0 tắt, 1 bật
    public boolean screen = true;
    // ── để hiển thị trong Cài đặt ──
    public long lossAt;           // lần mất điện gần nhất = nhịp tim cuối trước khi box tắt
    public long lossAfterOffS = -1;
    public long contAt;           // lần tắt máy gần nhất mà box KHÔNG mất điện (lúc bật lại)
    public long contOffS = -1;

    /** Kết quả phân tích. kind = "reboot" | "continuous". Giây; -1 = không biết. */
    public static final class Ev {
        public String kind;
        public long bootAt, lastBeat, offAt, onAt;
        public long aliveAfterOffS = -1, gapS = -1, offS = -1;
    }

    /** Ghi nhịp tim (chỉ cập nhật bộ nhớ; PowerBeat lo lưu). */
    public void beat(long nowWall, long nowElapsed, boolean screenOn) {
        wall = nowWall; elapsed = nowElapsed; screen = screenOn;
    }

    /** Lúc tiến trình khởi động. null = chưa từng ghi hoặc không khởi động lại (chỉ app chạy lại). */
    public Ev atStart(long nowWall, long nowElapsed) {
        if (wall <= 0) return null;
        if (nowElapsed >= elapsed) return null;   // cùng một lần bật máy (box không mất điện)
        Ev e = new Ev();
        e.kind = "reboot";
        e.bootAt = nowWall - nowElapsed;
        e.lastBeat = wall;
        e.offAt = (ign == 0 && offAt > 0 && offAt <= wall) ? offAt : 0;
        e.aliveAfterOffS = e.offAt > 0 ? (wall - e.offAt) / 1000 : -1;
        e.gapS = Math.max(0, (e.bootAt - wall) / 1000);
        lossAt = wall;
        lossAfterOffS = e.aliveAfterOffS;
        offAt = 0; ign = -1;
        return e;
    }

    /** Mỗi lượt đọc thân xe hợp lệ. Trả event "continuous" khi tắt máy rồi bật lại mà box vẫn sống. */
    public Ev onIgn(boolean on, long now) {
        if (!on) {
            if (ign != 0) offAt = now;
            ign = 0;
            return null;
        }
        Ev e = null;
        if (offAt > 0 && now >= offAt && now - offAt < 7L * 86400000L) {
            e = new Ev();
            e.kind = "continuous";
            e.offAt = offAt; e.onAt = now; e.offS = (now - offAt) / 1000;
            contAt = now; contOffS = e.offS;
        }
        offAt = 0; ign = 1;
        return e;
    }

    public static String dur(long s) {
        if (s < 0) return "?";
        long m = s / 60, r = s % 60;
        return m > 0 ? m + " phút " + r + " giây" : r + " giây";
    }

    /** Dòng trong Cài đặt. */
    public String describe() {
        if (lossAt <= 0 && contAt <= 0) return "Chưa ghi nhận lần tắt máy/mất điện nào";
        if (lossAt >= contAt) {
            String hm = new SimpleDateFormat("HH:mm dd/MM", Locale.US).format(new Date(lossAt));
            return "Lần mất điện gần nhất: " + hm + (lossAfterOffS >= 0 ? ", sau tắt máy " + dur(lossAfterOffS) : ", không rõ sau tắt máy bao lâu");
        }
        return "Không mất điện (tắt máy " + dur(contOffS) + ")";
    }
}

package com.lamslab.launcher;

/**
 * Neo số km theo PID 31 (km kể từ lúc xoá mã lỗi) – xe không có PID A6 (odometer). Java thuần, có test.
 * odo = odoAt + (pid31 - base). PID 31 giảm (ai đó xoá lỗi) → neo lại, không trừ km.
 */
public final class OdoAnchor {
    /** Chưa neo = base/odoAt vô nghĩa. */
    public boolean anchored;
    public long base, odoAt;
    /** PID 31 gần nhất đã thấy (-1 nếu chưa); giữ qua mất kết nối. */
    public long lastSeen = -1;

    public OdoAnchor() { }

    public OdoAnchor(boolean anchored, long base, long odoAt, long lastSeen) {
        this.anchored = anchored; this.base = base; this.odoAt = odoAt; this.lastSeen = lastSeen;
    }

    /**
     * Nhận PID 31 mới. Trả số km mới, hoặc -1 nếu không có odo để cập nhật (chưa nhập số km / giá trị lỗi).
     * curOdo: số km hiện tại (GPS + nhập tay) dùng khi neo lần đầu / neo lại.
     */
    public long onPid31(double v, boolean hasOdo, long curOdo) {
        if (Double.isNaN(v) || v < 0 || v > 9999999) return -1;
        long km = Math.round(v);
        lastSeen = km;
        if (!hasOdo) return -1;
        if (!anchored || km < base) {        // lần đầu, hoặc 31 giảm (xoá lỗi) → neo lại
            anchored = true;
            base = km;
            odoAt = curOdo;
            return curOdo;
        }
        return odoAt + (km - base);
    }

    /** Người dùng sửa số km tay: neo lại vào PID 31 đang thấy (nếu có). */
    public void reanchor(long odoKm) {
        if (lastSeen >= 0) { anchored = true; base = lastSeen; odoAt = odoKm; }
        else anchored = false;
    }
}

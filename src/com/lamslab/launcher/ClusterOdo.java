package com.lamslab.launcher;

/** Kiểm hợp lý số km đọc từ cụm đồng hồ (Java thuần, có test). */
public final class ClusterOdo {
    /** Một lần đọc 10 phút không thể nhảy quá ngưỡng này (km). */
    public static final long MAX_JUMP = 500;

    private ClusterOdo() { }

    /**
     * @param km         số km vừa đọc từ cụm
     * @param pid31Seen  PID 31 gần nhất đã thấy (-1 nếu chưa)
     * @param lastCluster odo cụm đã nhận trước đó (-1 nếu chưa)
     */
    public static boolean accept(long km, long pid31Seen, long lastCluster) {
        if (km < 1 || km > 2000000) return false;
        if (pid31Seen >= 0 && km < pid31Seen) return false;
        if (lastCluster >= 0 && (km < lastCluster || km - lastCluster > MAX_JUMP)) return false;
        return true;
    }
}

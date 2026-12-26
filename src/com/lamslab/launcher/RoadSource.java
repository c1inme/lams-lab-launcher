package com.lamslab.launcher;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Nguồn thông tin đoạn đường trung lập (tốc độ giới hạn, tên đường, cảnh báo sắp tới, biển đang hiệu lực).
 * HomeActivity chỉ đọc thông tin đường qua interface này; mặc định dùng {@link OsmRoadSource}.
 */
public interface RoadSource {

    /** Ảnh chụp trạng thái đoạn đường tại một thời điểm (bất biến). */
    final class Snapshot {
        public static final Snapshot EMPTY = new Snapshot(
                0, "", Collections.<RoadAlerts.Alert>emptyList(),
                Collections.<RoadAlerts.Alert>emptyList(), false, false, 0L);

        /** Tốc độ giới hạn (km/h); <= 0 nếu không có dữ liệu. */
        public final int speedLimit;
        /** Tên đường đang chạy; chuỗi rỗng nếu không rõ. */
        public final String roadName;
        /** Danh sách cảnh báo sắp tới (đã sắp từ gần tới xa). */
        public final List<RoadAlerts.Alert> upcoming;
        /** Danh sách biển đang hiệu lực. */
        public final List<RoadAlerts.Alert> sticky;
        /** Đang trong đoạn cấm vượt. */
        public final boolean noPass;
        /** Đang trong khu đông dân cư. */
        public final boolean resIn;
        /** Mốc thời gian cập nhật (elapsedRealtime ms, 0 nếu chưa có). */
        public final long updatedAtMs;

        public Snapshot(int speedLimit, String roadName,
                        List<RoadAlerts.Alert> upcoming, List<RoadAlerts.Alert> sticky,
                        boolean noPass, boolean resIn, long updatedAtMs) {
            this.speedLimit = Math.max(0, speedLimit);
            this.roadName = roadName == null ? "" : roadName;
            this.upcoming = upcoming == null || upcoming.isEmpty()
                    ? Collections.<RoadAlerts.Alert>emptyList()
                    : Collections.unmodifiableList(new ArrayList<RoadAlerts.Alert>(upcoming));
            this.sticky = sticky == null || sticky.isEmpty()
                    ? Collections.<RoadAlerts.Alert>emptyList()
                    : Collections.unmodifiableList(new ArrayList<RoadAlerts.Alert>(sticky));
            this.noPass = noPass;
            this.resIn = resIn;
            this.updatedAtMs = updatedAtMs;
        }
    }

    /** Tên ngắn hiển thị cho nguồn (vd "OSM"). */
    String name();

    /** Nguồn đang được bật trong Cài đặt hay không. */
    boolean isEnabled();

    /** Bật/tắt nguồn tra cứu. */
    void setEnabled(boolean enabled);

    /** Đang có dữ liệu còn hạn từ nguồn hay không. */
    boolean isActive(long nowMs);

    /** Trả về ảnh chụp hiện tại (không bao giờ null). */
    Snapshot current();

    /** Cập nhật vị trí GPS mới (bearing < 0 nếu chưa biết hướng). */
    void onLocation(double lat, double lon, float bearing, float speedKmh, long nowMs);

    /** Đăng ký callback khi ảnh chụp thay đổi (có thể gọi từ luồng nền). */
    void setListener(Runnable onChange);

    /** Mô tả ngắn tình trạng nguồn (hiện trong Cài đặt › Nâng cao). */
    String statusText(long nowMs);

    /** Giải phóng tài nguyên nền khi đóng ứng dụng. */
    void close();
}

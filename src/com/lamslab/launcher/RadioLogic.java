package com.lamslab.launcher;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;

/**
 * Lõi logic Radio thuần Java (không phụ thuộc android.*):
 * - Phân tích danh sách kênh từ assets/radio.json (qua MiniJson).
 * - Đổi kênh vòng tròn (next/prev).
 * - Lịch thử lại khi mất sóng: 2 s -> 5 s -> 10 s -> mỗi 15 s, tối đa 3 phút kể từ lúc rớt.
 * - Luân phiên URL chính/dự phòng theo lần thử; phát ổn định >= 10 s thì đặt lại bộ đếm.
 */
public final class RadioLogic {

    /** Lịch thử lại ban đầu (ms): 2 s, 5 s, 10 s. */
    public static final long[] RETRY_DELAYS_MS = {2000L, 5000L, 10000L};
    /** Khoảng thử lại lặp sau mốc 10 s (ms): 15 s. */
    public static final long RETRY_STEADY_MS = 15000L;
    /** Tổng thời gian tối đa thử nối lại kể từ lúc rớt đầu tiên (ms): 3 phút. */
    public static final long RETRY_MAX_WINDOW_MS = 180000L;
    /** Thời gian phát ổn định để đặt lại bộ đếm thử lại (ms): 10 s. */
    public static final long STABLE_RESET_MS = 10000L;
    /** Ngưỡng watchdog cho prepare/buffering (ms): 12 s. */
    public static final long WATCHDOG_TIMEOUT_MS = 12000L;   // đang phát mà nghẽn đệm
    /** Lúc nối mới: máy chủ dự phòng str.vov.gov.vn mất ~14 s mới có tiếng (đo 25/12) → chờ lâu hơn. */
    public static final long CONNECT_TIMEOUT_MS = 25000L;

    private RadioLogic() { }

    /** Thông tin một kênh radio. */
    public static final class Station {
        public final String id;
        public final String name;
        public final String shortLabel;
        public final String freq;
        public final String[] urls;

        public Station(String id, String name, String shortLabel, String freq, String[] urls) {
            this.id = id;
            this.name = name;
            this.shortLabel = shortLabel;
            this.freq = freq;
            this.urls = urls;
        }

        /** Trả về URL luân phiên theo chỉ số lần thử (0 = chính, 1 = dự phòng, ...). */
        public String urlForAttempt(int attempt) {
            return urls[urlIndexForAttempt(attempt, urls.length)];
        }
    }

    /** Phân tích JSON danh sách kênh. Hỗ trợ mảng gốc [...] hoặc object {"stations":[...]}. */
    @SuppressWarnings("unchecked")
    public static List<Station> parseStations(String json) {
        if (json == null || json.trim().length() == 0) {
            throw new IllegalArgumentException("radio.json rỗng");
        }
        Object root = MiniJson.parse(json);
        List<Object> arr;
        if (root instanceof List) {
            arr = (List<Object>) root;
        } else if (root instanceof Map) {
            Object s = ((Map<String, Object>) root).get("stations");
            if (!(s instanceof List)) {
                throw new IllegalArgumentException("Thiếu mảng stations");
            }
            arr = (List<Object>) s;
        } else {
            throw new IllegalArgumentException("Định dạng radio.json không hợp lệ");
        }

        ArrayList<Station> out = new ArrayList<Station>(arr.size());
        for (int i = 0; i < arr.size(); i++) {
            Object item = arr.get(i);
            if (!(item instanceof Map)) {
                throw new IllegalArgumentException("Phần tử kênh #" + i + " không phải object");
            }
            Map<String, Object> m = (Map<String, Object>) item;
            String id = reqString(m, "id", i);
            String name = reqString(m, "name", i);
            String shortLabel = optString(m, "short");
            String freq = optString(m, "freq");
            Object urlsObj = m.get("urls");
            if (!(urlsObj instanceof List)) {
                throw new IllegalArgumentException("Kênh " + id + " thiếu mảng urls");
            }
            List<Object> rawUrls = (List<Object>) urlsObj;
            ArrayList<String> urls = new ArrayList<String>(rawUrls.size());
            for (int u = 0; u < rawUrls.size(); u++) {
                Object uv = rawUrls.get(u);
                if (uv instanceof String) {
                    String s = ((String) uv).trim();
                    if (s.length() > 0) urls.add(s);
                }
            }
            if (urls.isEmpty()) {
                throw new IllegalArgumentException("Kênh " + id + " không có URL hợp lệ");
            }
            out.add(new Station(id, name, shortLabel, freq, urls.toArray(new String[urls.size()])));
        }
        if (out.isEmpty()) {
            throw new IllegalArgumentException("Danh sách kênh radio rỗng");
        }
        return Collections.unmodifiableList(out);
    }

    private static String reqString(Map<String, Object> m, String key, int idx) {
        Object v = m.get(key);
        if (!(v instanceof String)) {
            throw new IllegalArgumentException("Kênh #" + idx + " thiếu chuỗi " + key);
        }
        String s = ((String) v).trim();
        if (s.length() == 0) {
            throw new IllegalArgumentException("Kênh #" + idx + " có " + key + " rỗng");
        }
        return s;
    }

    private static String optString(Map<String, Object> m, String key) {
        Object v = m.get(key);
        return v instanceof String ? ((String) v).trim() : "";
    }

    /** Danh sách 6 kênh mặc định dự phòng nếu đọc assets/radio.json lỗi. */
    public static List<Station> defaultStations() {
        ArrayList<Station> list = new ArrayList<Station>(6);
        list.add(new Station("vov_gthcm", "Giao thông TP.HCM", "91", "FM 91", new String[] {
            "https://play.vovgiaothong.vn/live/gthcm/playlist.m3u8",
            "https://str.vov.gov.vn/vovlive/vovGTHCM.sdp_aac/playlist.m3u8"
        }));
        list.add(new Station("vov_gthn", "Giao thông Hà Nội", "91", "FM 91", new String[] {
            "https://play.vovgiaothong.vn/live/gthn/playlist.m3u8"
        }));
        list.add(new Station("vov_mekong", "Giao thông Mê Kông", "90", "FM 90", new String[] {
            "https://play.vovgiaothong.vn/live/mekong/playlist.m3u8",
            "https://str.vov.gov.vn/vovlive/vovgtMeKong.sdp_aac/playlist.m3u8"
        }));
        list.add(new Station("vov1", "VOV1", "V1", "Thời sự", new String[] {
            "https://audio-lss.vov.vn/live/vov1.m3u8"
        }));
        list.add(new Station("vov3", "VOV3", "V3", "Âm nhạc", new String[] {
            "https://audio-lss.vov.vn/live/vov3.m3u8"
        }));
        list.add(new Station("vov2", "VOV2", "V2", "Văn hoá", new String[] {
            "https://audio-lss.vov.vn/live/vov2.m3u8"
        }));
        return Collections.unmodifiableList(list);
    }

    /** Chuẩn hoá chỉ số kênh về [0..count-1], ngoài biên về 0. */
    public static int clampIndex(int idx, int count) {
        if (count <= 0) return 0;
        if (idx < 0 || idx >= count) return 0;
        return idx;
    }

    /** Kênh kế tiếp vòng tròn: (count - 1) -> 0. */
    public static int nextIndex(int cur, int count) {
        if (count <= 0) return 0;
        int n = cur % count;
        if (n < 0) n += count;
        return (n + 1) % count;
    }

    /** Kênh trước vòng tròn: 0 -> (count - 1). */
    public static int prevIndex(int cur, int count) {
        if (count <= 0) return 0;
        int n = cur % count;
        if (n < 0) n += count;
        return (n - 1 + count) % count;
    }

    /** Tìm chỉ số kênh theo id; không thấy trả -1. */
    public static int findIndexById(List<Station> stations, String id) {
        if (stations == null || id == null) return -1;
        for (int i = 0; i < stations.size(); i++) {
            if (id.equals(stations.get(i).id)) return i;
        }
        return -1;
    }

    /** Trễ (ms) cho lần thử lại thứ retryIndex (0 -> 2s, 1 -> 5s, 2 -> 10s, >=3 -> 15s). */
    public static long retryDelayMs(int retryIndex) {
        if (retryIndex < 0) return RETRY_DELAYS_MS[0];
        if (retryIndex < RETRY_DELAYS_MS.length) return RETRY_DELAYS_MS[retryIndex];
        return RETRY_STEADY_MS;
    }

    /** Chỉ số URL luân phiên theo lần thử. */
    public static int urlIndexForAttempt(int attempt, int urlCount) {
        if (urlCount <= 1) return 0;
        int m = attempt % urlCount;
        return m < 0 ? m + urlCount : m;
    }

    /**
     * Bộ đếm thử lại khi mất sóng:
     * - Ghi mốc rớt đầu tiên (firstDropAtMs).
     * - Mỗi lần rớt trả về khoảng chờ (ms) tiếp theo, hoặc -1 nếu đã vượt quá 3 phút kể từ lúc rớt.
     * - attemptCount tăng mỗi lần rớt để luân phiên URL chính/dự phòng.
     * - Khi phát ổn định >= 10 s thì đặt lại bộ đếm về 0.
     */
    public static final class RetryTracker {
        private long firstDropAtMs = -1L;
        private int attemptCount = 0;
        private long playingSinceMs = -1L;

        public void reset() {
            firstDropAtMs = -1L;
            attemptCount = 0;
            playingSinceMs = -1L;
        }

        /** Bắt đầu phát mới (bấm phát hoặc đổi kênh). */
        public void onPlayStart() {
            reset();
        }

        /** Bắt đầu phát ra tiếng thành công tại thời điểm nowMs. */
        public void onPlaying(long nowMs) {
            if (playingSinceMs < 0L) {
                playingSinceMs = nowMs;
            }
        }

        /** Kiểm tra đã phát ổn định >= 10 s chưa; nếu rồi thì đặt lại bộ đếm thử lại và trả true. */
        public boolean checkStable(long nowMs) {
            if (playingSinceMs >= 0L && (nowMs - playingSinceMs) >= STABLE_RESET_MS) {
                firstDropAtMs = -1L;
                attemptCount = 0;
                return true;
            }
            return false;
        }

        /**
         * Ghi nhận mất sóng tại nowMs.
         * @return số ms cần chờ trước lần nối lại kế tiếp, hoặc -1 nếu đã quá 3 phút (phải dừng hẳn).
         */
        public long onDrop(long nowMs) {
            if (playingSinceMs >= 0L && (nowMs - playingSinceMs) >= STABLE_RESET_MS) {
                firstDropAtMs = -1L;
                attemptCount = 0;
            }
            playingSinceMs = -1L;
            if (firstDropAtMs < 0L) {
                firstDropAtMs = nowMs;
            }
            long elapsed = nowMs - firstDropAtMs;
            if (elapsed >= RETRY_MAX_WINDOW_MS) {
                return -1L;
            }
            long delay = retryDelayMs(attemptCount);
            if (elapsed + delay > RETRY_MAX_WINDOW_MS) {
                return -1L;
            }
            attemptCount++;
            return delay;
        }

        /** Chỉ số URL cần dùng cho lần nối hiện tại (luân phiên theo attemptCount). */
        public int currentUrlIndex(int urlCount) {
            return urlIndexForAttempt(attemptCount, urlCount);
        }

        public int getAttemptCount() {
            return attemptCount;
        }

        public long getFirstDropAtMs() {
            return firstDropAtMs;
        }

        public boolean isRetrying() {
            return firstDropAtMs >= 0L;
        }
    }
}

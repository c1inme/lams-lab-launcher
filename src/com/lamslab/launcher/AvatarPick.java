package com.lamslab.launcher;

import java.util.HashMap;
import java.util.Map;
import java.util.Random;

/**
 * 2.3.64 (T10): Luật chọn avatar màn Home theo người trên xe – Java thuần (không import Android).
 * - Chọn nhóm + chuỗi dự phòng theo (người lái, có vợ, số bé, có khách, số chuyến).
 * - Trong nhóm nhiều ảnh: chọn ổn định suốt 1 chuyến, chuyến sau đổi tấm khác (không lặp liền trước).
 * - Chống nhấp nháy: chỉ đổi khi nhóm khác, tối đa 1 lần / 20 s trừ khi người dùng xác nhận tay.
 */
public final class AvatarPick {
    public static final String PREF_DYNAMIC = "avatar_by_rider";
    public static final String PREF_TRIP_SEQ = "av_trip_seq";
    public static final String PREF_LAST_PREFIX = "av_last_";

    public static final String DRIVER_UNKNOWN = "unknown";
    public static final String DRIVER_MAIN = "driver";
    public static final String DRIVER_WIFE = "wife";
    public static final String DRIVER_STRANGER = "stranger";

    public static final String GROUP_FAMILY = "family";
    public static final String GROUP_DADKIDS = "dadkids";
    public static final String GROUP_MOMKIDS = "momkids";
    public static final String GROUP_COUPLE = "couple";
    public static final String GROUP_DRIVER = "driver";
    public static final String GROUP_MOM = "mom";

    public static final String[] ALL_GROUPS = {
            GROUP_FAMILY, GROUP_DADKIDS, GROUP_MOMKIDS, GROUP_COUPLE, GROUP_DRIVER, GROUP_MOM
    };

    public static final int MAX_SLOTS = 6;
    public static final int CROSSFADE_MS = 400;
    public static final long MIN_SWITCH_INTERVAL_MS = 20_000L;

    private static final String[] EMPTY = new String[0];
    private static final String[] CHAIN_FAMILY = {GROUP_FAMILY};
    private static final String[] CHAIN_DADKIDS = {GROUP_DADKIDS, GROUP_FAMILY};
    private static final String[] CHAIN_MOMKIDS = {GROUP_MOMKIDS, GROUP_FAMILY};
    private static final String[] CHAIN_COUPLE = {GROUP_COUPLE, GROUP_FAMILY};
    private static final String[] CHAIN_DRIVER_EVEN = {GROUP_DRIVER, GROUP_COUPLE, GROUP_FAMILY};
    private static final String[] CHAIN_MOM = {GROUP_MOM, GROUP_COUPLE, GROUP_FAMILY};

    /** Kết quả chọn cuối cùng sau khi đi qua chuỗi dự phòng. group == null → dùng ảnh hiện tại (photo/family.jpg). */
    public static final class Pick {
        public final String group;
        public final int index; // 0-based trong danh sách ảnh có thật của nhóm; -1 nếu rơi về ảnh hiện tại

        public Pick(String group, int index) {
            this.group = group;
            this.index = index;
        }
    }

    /** Chuỗi nhóm ưu tiên → dự phòng. Mảng rỗng = rơi thẳng về ảnh hiện tại (không lộ ảnh riêng). */
    public static String[] fallbackChain(String driver, boolean hasWife, int kidCount, boolean hasGuest, long tripIndex) {
        if (hasGuest || DRIVER_STRANGER.equals(driver)) {
            return EMPTY;
        }
        boolean hasKids = kidCount > 0;
        if (DRIVER_WIFE.equals(driver)) {
            return hasKids ? CHAIN_MOMKIDS : CHAIN_MOM;
        }
        if (DRIVER_MAIN.equals(driver)) {
            if (hasWife && hasKids) return CHAIN_FAMILY;
            if (hasKids) return CHAIN_DADKIDS;
            if (hasWife) return CHAIN_COUPLE;
            return (tripIndex & 1L) == 0L ? CHAIN_DRIVER_EVEN : CHAIN_COUPLE;
        }
        // Chưa đoán được người lái → ưu tiên ảnh cả gia đình
        return CHAIN_FAMILY;
    }

    /** Nhóm ưu tiên đầu tiên (null = dùng ảnh hiện tại). Dùng tripIndex = 0. */
    public static String group(String driver, boolean hasWife, int kidCount, boolean hasGuest) {
        return group(driver, hasWife, kidCount, hasGuest, 0L);
    }

    /** Nhóm ưu tiên đầu tiên theo số chuyến (null = dùng ảnh hiện tại). */
    public static String group(String driver, boolean hasWife, int kidCount, boolean hasGuest, long tripIndex) {
        String[] chain = fallbackChain(driver, hasWife, kidCount, hasGuest, tripIndex);
        return chain.length > 0 ? chain[0] : null;
    }

    /** Tên tài nguyên drawable: av_<nhóm>_<n> (n từ 1..MAX_SLOTS). */
    public static String resourceName(String group, int slotOneBased) {
        return "av_" + group + "_" + slotOneBased;
    }

    /** Mặc định của công tắc "Ảnh đại diện theo người trên xe": luôn BẬT; tự chọn ảnh mới thì tắt. */
    public static boolean defaultEnabled(boolean hasCustomPhoto) {
        return true;
    }

    /** Số lựa chọn của nhóm: nhóm cả nhà có thêm 1 suất cuối = ảnh hiện tại (photo.jpg / family.jpg gốc, không vẽ lại). */
    public static int choiceCount(String group, int resCount) {
        return GROUP_FAMILY.equals(group) ? resCount + 1 : resCount;
    }

    // ---- Trạng thái chọn ổn định trong chuyến + chống nhấp nháy ----

    private long tripIndex;
    private final Map<String, Integer> tripChoice = new HashMap<String, Integer>();
    private final Map<String, Integer> prevChoice = new HashMap<String, Integer>();
    private boolean hasActive;
    private String activeGroup;
    private long lastSwitchAtMs = -1L;

    public AvatarPick(long tripIndex) {
        this.tripIndex = Math.max(0L, tripIndex);
    }

    public long tripIndex() {
        return tripIndex;
    }

    /** Nạp chỉ số ảnh lần trước đã dùng cho một nhóm (từ SharedPreferences). */
    public void setPrevIndex(String group, int index) {
        if (group != null && index >= 0) prevChoice.put(group, index);
    }

    public int prevIndex(String group) {
        Integer v = prevChoice.get(group);
        return v == null ? -1 : v.intValue();
    }

    /** Sang chuyến mới: tăng số chuyến, xoá khoá trong chuyến (nhưng giữ prevChoice để không lặp tấm liền trước). */
    public long newTrip() {
        tripIndex++;
        tripChoice.clear();
        return tripIndex;
    }

    /** Chọn chỉ số ảnh (0..count-1) ổn định suốt một chuyến; chuyến sau khác tấm liền trước nếu count > 1. */
    public int pickIndex(String group, int count, Random rnd) {
        if (group == null || count <= 0) return -1;
        if (count == 1) {
            tripChoice.put(group, 0);
            prevChoice.put(group, 0);
            return 0;
        }
        Integer locked = tripChoice.get(group);
        if (locked != null && locked.intValue() >= 0 && locked.intValue() < count) {
            return locked.intValue();
        }
        Integer prevObj = prevChoice.get(group);
        int prev = prevObj == null ? -1 : prevObj.intValue();
        int idx;
        if (rnd == null) {
            idx = (prev >= 0 && prev < count) ? (prev + 1) % count : 0;
        } else if (prev >= 0 && prev < count) {
            idx = rnd.nextInt(count - 1);
            if (idx >= prev) idx++;
        } else {
            idx = rnd.nextInt(count);
        }
        tripChoice.put(group, idx);
        prevChoice.put(group, idx);
        return idx;
    }

    /** Chọn nhóm + chỉ số ảnh theo chuỗi dự phòng dựa trên số lượng ảnh thực có của từng nhóm. */
    public Pick resolve(String driver, boolean hasWife, int kidCount, boolean hasGuest,
                        Map<String, Integer> availableCounts, Random rnd) {
        String[] chain = fallbackChain(driver, hasWife, kidCount, hasGuest, tripIndex);
        if (availableCounts == null || availableCounts.isEmpty()) {
            return new Pick(null, -1);
        }
        for (int i = 0; i < chain.length; i++) {
            String g = chain[i];
            Integer cnt = availableCounts.get(g);
            if (cnt != null && cnt.intValue() > 0) {
                int idx = pickIndex(g, cnt.intValue(), rnd);
                if (idx >= 0) return new Pick(g, idx);
            }
        }
        return new Pick(null, -1);
    }

    /** Kiểm tra có nên đổi avatar lúc này không (chỉ đổi khi nhóm khác, ≥ 20 s giữa 2 lần trừ xác nhận tay). */
    public boolean shouldSwitch(String targetGroup, long nowMs, boolean manualConfirm) {
        if (!hasActive) return true;
        if (eq(activeGroup, targetGroup)) return false;
        if (manualConfirm) return true;
        return lastSwitchAtMs < 0L || (nowMs - lastSwitchAtMs) >= MIN_SWITCH_INTERVAL_MS;
    }

    /** Thời gian chờ còn lại (ms) nếu bị chặn bởi giới hạn 20 s; 0 nếu đổi được ngay hoặc cùng nhóm. */
    public long remainingCooldownMs(String targetGroup, long nowMs) {
        if (!hasActive || eq(activeGroup, targetGroup) || lastSwitchAtMs < 0L) return 0L;
        long elapsed = nowMs - lastSwitchAtMs;
        return elapsed >= MIN_SWITCH_INTERVAL_MS ? 0L : (MIN_SWITCH_INTERVAL_MS - elapsed);
    }

    /** Ghi nhận đã đổi sang targetGroup tại thời điểm nowMs. */
    public void markSwitched(String targetGroup, long nowMs) {
        activeGroup = targetGroup;
        hasActive = true;
        lastSwitchAtMs = nowMs;
    }

    /** Đặt lại trạng thái hiển thị (vd khi người dùng tắt công tắc hoặc chọn ảnh tay). */
    public void resetActive() {
        hasActive = false;
        activeGroup = null;
        lastSwitchAtMs = -1L;
    }

    public String activeGroup() {
        return activeGroup;
    }

    private static boolean eq(String a, String b) {
        return a == null ? b == null : a.equals(b);
    }
}

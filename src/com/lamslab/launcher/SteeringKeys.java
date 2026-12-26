package com.lamslab.launcher;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 2.1.82: Dò nút vô lăng + phân loại kiểu bấm (Bấm / Giữ lâu / Bấm đúp) + gán hành động + lịch sử.
 * Java thuần, KHÔNG phụ thuộc android.* (có test chạy trên Mac).
 */
public final class SteeringKeys {
    private SteeringKeys() { }

    public static final int ACTION_DOWN = 0;
    public static final int ACTION_UP = 1;

    public static final long LONG_MS = 600L;
    public static final long LONG_NOREPEAT_MS = 900L;
    public static final long DOUBLE_MS = 350L;
    public static final int MAX_HISTORY = 30;
    public static final int MAX_KEY_LOG = 50;

    // Mã phím hệ thống Android (không bao giờ nuốt / khoá gán ở UI)
    public static final int KEYCODE_BACK = 4;
    public static final int KEYCODE_VOLUME_UP = 24;
    public static final int KEYCODE_VOLUME_DOWN = 25;
    public static final int KEYCODE_POWER = 26;
    public static final int KEYCODE_MUTE = 91;
    public static final int KEYCODE_VOLUME_MUTE = 164;

    public static final String ACT_SYSTEM = "system";
    public static final String ACT_PLAY_PAUSE = "play_pause";
    public static final String ACT_NEXT = "next";
    public static final String ACT_PREV = "prev";
    public static final String ACT_SEEK_FWD = "seek_fwd";
    public static final String ACT_SEEK_BACK = "seek_back";
    public static final String ACT_EQ_NEXT = "eq_next";
    public static final String ACT_AI = "ai";
    public static final String ACT_ROAD = "road";
    public static final String ACT_NAV_HOME = "nav_home";
    public static final String ACT_HOME_SCREEN = "home_screen";

    public static final String[] ACTIONS = {
        ACT_SYSTEM, ACT_PLAY_PAUSE, ACT_NEXT, ACT_PREV, ACT_SEEK_FWD, ACT_SEEK_BACK,
        ACT_EQ_NEXT, ACT_AI, ACT_ROAD, ACT_NAV_HOME, ACT_HOME_SCREEN
    };

    public static final String[] ACTION_LABELS = {
        "Hệ thống (mặc định)",
        "Phát / Tạm dừng",
        "Bài tiếp",
        "Bài trước",
        "Tua tới 10 s",
        "Tua lùi 10 s",
        "Đổi EQ kế tiếp",
        "Mở trợ lý AI",
        "Đọc tên đường",
        "Dẫn đường về nhà",
        "Về màn chính"
    };

    public static final String[] ACTION_SHORT = {
        "Hệ thống",
        "Phát / Dừng",
        "Bài tiếp",
        "Bài trước",
        "Tua +10 s",
        "Tua -10 s",
        "EQ kế tiếp",
        "Trợ lý AI",
        "Đọc đường",
        "Về nhà",
        "Màn chính"
    };

    public static boolean isSeekAction(String action) {
        return ACT_SEEK_FWD.equals(action) || ACT_SEEK_BACK.equals(action);
    }

    public static int seekDirection(String action) {
        if (ACT_SEEK_FWD.equals(action)) return 1;
        if (ACT_SEEK_BACK.equals(action)) return -1;
        return 0;
    }

    /** 2.1.83: Nhịp & bước tua tăng tốc khi giữ phím (5 nhịp đầu 10 s, sau đó 30 s; kẹp 0..duration-1000). */
    public static final class SeekRamp {
        private SeekRamp() { }

        public static final long TICK_MS = 400L;
        public static final long STEP_INITIAL_MS = 10000L;
        public static final long STEP_FAST_MS = 30000L;
        public static final int FAST_AFTER_TICKS = 5;
        public static final long END_MARGIN_MS = 1000L;

        public static long stepMs(int tickIndex) {
            return tickIndex < FAST_AFTER_TICKS ? STEP_INITIAL_MS : STEP_FAST_MS;
        }

        public static long clampPos(long pos, long step, long duration) {
            long target = pos + step;
            if (duration > 0L) {
                long maxPos = duration - END_MARGIN_MS;
                if (maxPos < 0L) maxPos = 0L;
                if (target > maxPos) target = maxPos;
            }
            return target < 0L ? 0L : target;
        }
    }

    public static boolean isLockedSystemKey(int keyCode) {
        return keyCode == KEYCODE_VOLUME_UP
                || keyCode == KEYCODE_VOLUME_DOWN
                || keyCode == KEYCODE_VOLUME_MUTE
                || keyCode == KEYCODE_MUTE
                || keyCode == KEYCODE_POWER;
    }

    public static boolean isValidAction(String action) {
        if (action == null) return false;
        for (String a : ACTIONS) if (a.equals(action)) return true;
        return false;
    }

    public static String actionLabel(String action) {
        if (action != null) {
            for (int i = 0; i < ACTIONS.length; i++) {
                if (ACTIONS[i].equals(action)) return ACTION_LABELS[i];
            }
        }
        return ACTION_LABELS[0];
    }

    public static String actionShortLabel(String action) {
        if (action != null) {
            for (int i = 0; i < ACTIONS.length; i++) {
                if (ACTIONS[i].equals(action)) return ACTION_SHORT[i];
            }
        }
        return ACTION_SHORT[0];
    }

    public enum Kind {
        SINGLE("S", "Bấm", 1),
        LONG("L", "Giữ lâu", 2),
        DOUBLE("D", "Bấm đúp", 4);

        public final String code;
        public final String label;
        public final int bit;

        Kind(String code, String label, int bit) {
            this.code = code;
            this.label = label;
            this.bit = bit;
        }

        public static Kind fromCode(String c) {
            if ("S".equals(c)) return SINGLE;
            if ("L".equals(c)) return LONG;
            if ("D".equals(c)) return DOUBLE;
            return null;
        }
    }

    public static final class Event {
        public final int keyCode;
        public final Kind kind;

        public Event(int keyCode, Kind kind) {
            this.keyCode = keyCode;
            this.kind = kind;
        }

        @Override
        public String toString() {
            return keyCode + ":" + (kind != null ? kind.code : "?");
        }
    }

    /**
     * Phân loại SINGLE / LONG / DOUBLE cho luồng sự kiện phím.
     * - LONG: giữ >= 600 ms (phát ngay khi repeatCount > 0 & >= 600 ms, hoặc lúc UP nếu >= 600 ms;
     *   qua poll(t) chỉ phát khi đã thấy >= 1 DOWN repeat ở >= 600 ms HOẶC không repeat thì giữ >= 900 ms;
     *   UP sau khi đã phát LONG không phát SINGLE).
     * - DOUBLE: 2 lần nhả cách <= 350 ms.
     * - Nếu phím KHÔNG có DOUBLE → SINGLE phát ngay lúc UP (0 trễ). Có DOUBLE → trễ 350 ms (dùng pendingSingleDue(t) để Activity hẹn giờ rồi gọi poll(t)).
     */
    public static final class Classifier {
        private int downKey;
        private long downAt;
        private boolean longFired;
        private boolean sawRepeat;

        private int pendingKey;
        private long pendingUpAt;

        public void reset() {
            downKey = 0;
            downAt = 0;
            longFired = false;
            sawRepeat = false;
            pendingKey = 0;
            pendingUpAt = 0;
        }

        public Event onKey(int keyCode, int action, int repeatCount, long tMillis, boolean hasDouble) {
            if (keyCode <= 0) return null;
            if (action == ACTION_DOWN) {
                if (repeatCount == 0 || downKey != keyCode) {
                    downKey = keyCode;
                    downAt = tMillis;
                    longFired = false;
                    sawRepeat = false;
                    return null;
                }
                sawRepeat = true;
                if (!longFired && (tMillis - downAt) >= LONG_MS) {
                    longFired = true;
                    return new Event(keyCode, Kind.LONG);
                }
                return null;
            }
            if (action == ACTION_UP) {
                if (downKey != keyCode) return null;
                long held = tMillis - downAt;
                boolean wasLong = longFired;
                downKey = 0;
                downAt = 0;
                longFired = false;
                sawRepeat = false;
                if (wasLong) return null;
                if (held >= LONG_MS) return new Event(keyCode, Kind.LONG);
                if (hasDouble) {
                    if (pendingKey == keyCode && (tMillis - pendingUpAt) <= DOUBLE_MS) {
                        pendingKey = 0;
                        pendingUpAt = 0;
                        return new Event(keyCode, Kind.DOUBLE);
                    }
                    pendingKey = keyCode;
                    pendingUpAt = tMillis;
                    return null;
                }
                if (pendingKey == keyCode) {
                    pendingKey = 0;
                    pendingUpAt = 0;
                }
                return new Event(keyCode, Kind.SINGLE);
            }
            return null;
        }

        /** Số ms còn lại đến khi SINGLE đang chờ được phát; -1 nếu không có SINGLE chờ. */
        public long pendingSingleDue(long now) {
            if (pendingKey == 0) return -1L;
            long rem = (pendingUpAt + DOUBLE_MS) - now;
            return rem > 0 ? rem : 0L;
        }

        /** Số ms còn lại đến khi phím đang giữ chạm ngưỡng LONG qua poll (600 ms nếu đã thấy repeat, 900 ms nếu chưa); -1 nếu không có. */
        public long pendingLongDue(long now) {
            if (downKey == 0 || longFired) return -1L;
            long threshold = sawRepeat ? LONG_MS : LONG_NOREPEAT_MS;
            long rem = (downAt + threshold) - now;
            return rem > 0 ? rem : 0L;
        }

        /** Thời điểm hẹn gần nhất (min của LONG và SINGLE chờ); -1 nếu không cần hẹn. */
        public long nextDue(long now) {
            long l = pendingLongDue(now);
            long s = pendingSingleDue(now);
            if (l < 0) return s;
            if (s < 0) return l;
            return Math.min(l, s);
        }

        /** Kiểm tra và phát sự kiện đến hạn tại thời điểm now (gọi khi hẹn giờ bắn). */
        public Event poll(long now) {
            if (downKey != 0 && !longFired) {
                long threshold = sawRepeat ? LONG_MS : LONG_NOREPEAT_MS;
                if ((now - downAt) >= threshold) {
                    longFired = true;
                    return new Event(downKey, Kind.LONG);
                }
            }
            if (pendingKey != 0 && (now - pendingUpAt) >= DOUBLE_MS) {
                int k = pendingKey;
                pendingKey = 0;
                pendingUpAt = 0;
                return new Event(k, Kind.SINGLE);
            }
            return null;
        }

        /** Xả ngay SINGLE đang chờ (nếu có) khi đóng panel. */
        public Event flushPendingSingle() {
            if (pendingKey == 0) return null;
            int k = pendingKey;
            pendingKey = 0;
            pendingUpAt = 0;
            return new Event(k, Kind.SINGLE);
        }

        /** Đang có phím giữ xuống (chưa nhận UP). */
        public boolean isHolding() {
            return downKey != 0;
        }

        /** Phím keyCode đang được giữ xuống (chưa nhận UP). */
        public boolean isHolding(int keyCode) {
            return keyCode > 0 && downKey == keyCode;
        }

        /** Đang giữ phím và đã vượt ngưỡng LONG_MS. */
        public boolean isHoldingLong() {
            return downKey != 0 && longFired;
        }

        /** Phím keyCode đang giữ và đã vượt ngưỡng LONG_MS. */
        public boolean isHoldingLong(int keyCode) {
            return keyCode > 0 && downKey == keyCode && longFired;
        }

        /** Mã phím đang giữ (0 nếu không giữ phím nào). */
        public int holdingKey() {
            return downKey;
        }

        /** Phím đang giữ đã thấy ít nhất 1 sự kiện DOWN repeat hay chưa. */
        public boolean sawRepeat() {
            return downKey != 0 && sawRepeat;
        }
    }

    /** Bản đồ "keyCode:kind" -> action; serialize/parse dạng "85:S=play_pause;87:L=eq_next". */
    public static final class Mapping {
        private final Map<String, String> map = new HashMap<String, String>();

        private static String k(int keyCode, Kind kind) {
            return keyCode + ":" + kind.code;
        }

        public String get(int keyCode, Kind kind) {
            if (keyCode <= 0 || kind == null || isLockedSystemKey(keyCode)) return ACT_SYSTEM;
            String v = map.get(k(keyCode, kind));
            return v != null ? v : ACT_SYSTEM;
        }

        public void set(int keyCode, Kind kind, String action) {
            if (keyCode <= 0 || kind == null || isLockedSystemKey(keyCode)) return;
            String key = k(keyCode, kind);
            if (action == null || ACT_SYSTEM.equals(action) || !isValidAction(action)) {
                map.remove(key);
            } else {
                map.put(key, action);
            }
        }

        public boolean hasAny(int keyCode) {
            if (keyCode <= 0 || isLockedSystemKey(keyCode)) return false;
            return map.containsKey(k(keyCode, Kind.SINGLE))
                    || map.containsKey(k(keyCode, Kind.LONG))
                    || map.containsKey(k(keyCode, Kind.DOUBLE));
        }

        public boolean hasDouble(int keyCode) {
            return !ACT_SYSTEM.equals(get(keyCode, Kind.DOUBLE));
        }

        /** 2.1.83: Hành động tua liên tục khi giữ phím vượt LONG_MS (LONG gán seek_*, hoặc SINGLE gán seek_* khi LONG chưa gán việc khác). */
        public String holdSeekAction(int keyCode) {
            String l = get(keyCode, Kind.LONG);
            if (isSeekAction(l)) return l;
            if (!ACT_SYSTEM.equals(l)) return null;
            String s = get(keyCode, Kind.SINGLE);
            return isSeekAction(s) ? s : null;
        }

        public int mappedKeyCount() {
            Set<Integer> keys = new HashSet<Integer>();
            for (String entryKey : map.keySet()) {
                int colon = entryKey.indexOf(':');
                if (colon > 0) {
                    try {
                        int kc = Integer.parseInt(entryKey.substring(0, colon));
                        if (!isLockedSystemKey(kc)) keys.add(kc);
                    } catch (NumberFormatException ignored) { }
                }
            }
            return keys.size();
        }

        public int size() {
            return map.size();
        }

        public void clear() {
            map.clear();
        }

        public String serialize() {
            if (map.isEmpty()) return "";
            List<String> keys = new ArrayList<String>(map.keySet());
            Collections.sort(keys, new Comparator<String>() {
                public int compare(String a, String b) {
                    int ca = a.indexOf(':'), cb = b.indexOf(':');
                    int ka = Integer.parseInt(a.substring(0, ca));
                    int kb = Integer.parseInt(b.substring(0, cb));
                    if (ka != kb) return ka < kb ? -1 : 1;
                    return kindOrder(a.substring(ca + 1)) - kindOrder(b.substring(cb + 1));
                }
            });
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < keys.size(); i++) {
                if (i > 0) sb.append(';');
                String key = keys.get(i);
                sb.append(key).append('=').append(map.get(key));
            }
            return sb.toString();
        }

        private static int kindOrder(String c) {
            if ("S".equals(c)) return 0;
            if ("L".equals(c)) return 1;
            if ("D".equals(c)) return 2;
            return 3;
        }

        public static Mapping parse(String s) {
            Mapping m = new Mapping();
            if (s == null || s.length() == 0) return m;
            String[] parts = s.split(";");
            for (String p : parts) {
                String t = p.trim();
                if (t.length() == 0) continue;
                int eq = t.indexOf('=');
                if (eq <= 0 || eq != t.lastIndexOf('=')) continue;
                String lhs = t.substring(0, eq).trim();
                String rhs = t.substring(eq + 1).trim();
                int colon = lhs.indexOf(':');
                if (colon <= 0 || colon != lhs.lastIndexOf(':')) continue;
                int kc;
                try { kc = Integer.parseInt(lhs.substring(0, colon).trim()); }
                catch (NumberFormatException e) { continue; }
                Kind kind = Kind.fromCode(lhs.substring(colon + 1).trim());
                if (kc <= 0 || kind == null || isLockedSystemKey(kc)) continue;
                if (!isValidAction(rhs) || ACT_SYSTEM.equals(rhs)) continue;
                m.set(kc, kind, rhs);
            }
            return m;
        }
    }

    /** Một phím đã thấy trong lịch sử dò. */
    public static final class HistoryEntry {
        public final int keyCode;
        public String name;
        public int scanCode;
        public String device;
        public int count;
        public int kindsMask;
        public long lastT;

        public HistoryEntry(int keyCode, String name, int scanCode, String device, int count, int kindsMask, long lastT) {
            this.keyCode = keyCode;
            this.name = name != null ? name : "";
            this.scanCode = scanCode;
            this.device = device != null ? device : "";
            this.count = Math.max(1, count);
            this.kindsMask = kindsMask & 7;
            this.lastT = lastT;
        }

        public boolean hasKind(Kind k) {
            return k != null && (kindsMask & k.bit) != 0;
        }

        public String kindsCode() {
            StringBuilder sb = new StringBuilder(3);
            if ((kindsMask & Kind.SINGLE.bit) != 0) sb.append('S');
            if ((kindsMask & Kind.LONG.bit) != 0) sb.append('L');
            if ((kindsMask & Kind.DOUBLE.bit) != 0) sb.append('D');
            return sb.toString();
        }

        public String kindsLabel() {
            StringBuilder sb = new StringBuilder();
            if ((kindsMask & Kind.SINGLE.bit) != 0) sb.append(Kind.SINGLE.label);
            if ((kindsMask & Kind.LONG.bit) != 0) {
                if (sb.length() > 0) sb.append(", ");
                sb.append(Kind.LONG.label);
            }
            if ((kindsMask & Kind.DOUBLE.bit) != 0) {
                if (sb.length() > 0) sb.append(", ");
                sb.append(Kind.DOUBLE.label);
            }
            return sb.toString();
        }

        static int maskFromCode(String code) {
            if (code == null) return 0;
            int mask = 0;
            if (code.indexOf('S') >= 0) mask |= Kind.SINGLE.bit;
            if (code.indexOf('L') >= 0) mask |= Kind.LONG.bit;
            if (code.indexOf('D') >= 0) mask |= Kind.DOUBLE.bit;
            return mask;
        }
    }

    /** Danh sách phím đã thấy (tối đa 30, mới nhất lên đầu), serialize JSON thuần không dùng org.json. */
    public static final class History {
        private final List<HistoryEntry> list = new ArrayList<HistoryEntry>();

        public List<HistoryEntry> entries() {
            return Collections.unmodifiableList(list);
        }

        public int size() {
            return list.size();
        }

        public void clear() {
            list.clear();
        }

        public HistoryEntry find(int keyCode) {
            for (HistoryEntry e : list) if (e.keyCode == keyCode) return e;
            return null;
        }

        public HistoryEntry record(int keyCode, String name, int scanCode, String device, Kind kind, long tMillis) {
            if (keyCode <= 0) return null;
            int bit = kind != null ? kind.bit : 0;
            HistoryEntry existing = null;
            for (int i = 0; i < list.size(); i++) {
                if (list.get(i).keyCode == keyCode) {
                    existing = list.remove(i);
                    break;
                }
            }
            if (existing != null) {
                if (name != null && name.length() > 0) existing.name = name;
                if (scanCode >= 0) existing.scanCode = scanCode;
                if (device != null && device.length() > 0) existing.device = device;
                existing.count++;
                existing.kindsMask |= bit;
                existing.lastT = tMillis;
                list.add(0, existing);
                return existing;
            }
            String nm = (name != null && name.length() > 0) ? name : ("KEY_" + keyCode);
            HistoryEntry ne = new HistoryEntry(keyCode, nm, Math.max(0, scanCode), device != null ? device : "", 1, bit, tMillis);
            list.add(0, ne);
            while (list.size() > MAX_HISTORY) list.remove(list.size() - 1);
            return ne;
        }

        public String serialize() {
            StringBuilder sb = new StringBuilder();
            sb.append('[');
            for (int i = 0; i < list.size(); i++) {
                if (i > 0) sb.append(',');
                HistoryEntry e = list.get(i);
                sb.append("{\"k\":").append(e.keyCode);
                sb.append(",\"n\":\"").append(escJson(e.name)).append('"');
                sb.append(",\"sc\":").append(e.scanCode);
                sb.append(",\"d\":\"").append(escJson(e.device)).append('"');
                sb.append(",\"c\":").append(e.count);
                sb.append(",\"kd\":\"").append(e.kindsCode()).append('"');
                sb.append(",\"t\":").append(e.lastT);
                sb.append('}');
            }
            sb.append(']');
            return sb.toString();
        }

        public static History parse(String s) {
            History h = new History();
            if (s == null) return h;
            String t = s.trim();
            if (t.length() < 2 || t.charAt(0) != '[') return h;
            JsonReader r = new JsonReader(t);
            if (!r.consume('[')) return h;
            Set<Integer> seen = new HashSet<Integer>();
            boolean closed = false;
            while (r.hasMore()) {
                r.skipWs();
                char ch = r.peek();
                if (ch == ']') { r.pos++; closed = true; break; }
                if (ch == ',') { r.pos++; continue; }
                if (ch != '{') return new History();
                HistoryEntry e = r.readEntry();
                if (e == null) return new History();
                if (h.list.size() < MAX_HISTORY && e.keyCode > 0 && seen.add(e.keyCode)) {
                    h.list.add(e);
                }
            }
            return closed ? h : new History();
        }

        private static String escJson(String s) {
            if (s == null || s.length() == 0) return "";
            StringBuilder sb = new StringBuilder(s.length());
            for (int i = 0; i < s.length(); i++) {
                char ch = s.charAt(i);
                if (ch == '\\') sb.append("\\\\");
                else if (ch == '"') sb.append("\\\"");
                else if (ch == '\n') sb.append("\\n");
                else if (ch == '\r') sb.append("\\r");
                else if (ch == '\t') sb.append("\\t");
                else if (ch >= 0x20) sb.append(ch);
            }
            return sb.toString();
        }

        private static final class JsonReader {
            final String s;
            int pos;

            JsonReader(String s) { this.s = s; }

            boolean hasMore() { return pos < s.length(); }

            void skipWs() {
                while (pos < s.length()) {
                    char c = s.charAt(pos);
                    if (c == ' ' || c == '\t' || c == '\n' || c == '\r') pos++;
                    else break;
                }
            }

            char peek() {
                skipWs();
                return pos < s.length() ? s.charAt(pos) : '\0';
            }

            boolean consume(char expected) {
                skipWs();
                if (pos < s.length() && s.charAt(pos) == expected) { pos++; return true; }
                return false;
            }

            String readString() {
                if (!consume('"')) return null;
                StringBuilder sb = new StringBuilder();
                while (pos < s.length()) {
                    char c = s.charAt(pos++);
                    if (c == '"') return sb.toString();
                    if (c == '\\') {
                        if (pos >= s.length()) return null;
                        char n = s.charAt(pos++);
                        if (n == '"' || n == '\\' || n == '/') sb.append(n);
                        else if (n == 'n') sb.append('\n');
                        else if (n == 'r') sb.append('\r');
                        else if (n == 't') sb.append('\t');
                        else if (n == 'u' && pos + 4 <= s.length()) {
                            try {
                                sb.append((char) Integer.parseInt(s.substring(pos, pos + 4), 16));
                                pos += 4;
                            } catch (NumberFormatException e) { return null; }
                        } else sb.append(n);
                    } else {
                        sb.append(c);
                    }
                }
                return null;
            }

            Long readLong() {
                skipWs();
                int start = pos;
                if (pos < s.length() && s.charAt(pos) == '-') pos++;
                while (pos < s.length() && s.charAt(pos) >= '0' && s.charAt(pos) <= '9') pos++;
                if (pos == start || (pos == start + 1 && s.charAt(start) == '-')) return null;
                try { return Long.parseLong(s.substring(start, pos)); }
                catch (NumberFormatException e) { return null; }
            }

            boolean skipValue() {
                char c = peek();
                if (c == '"') return readString() != null;
                if (c == '-' || (c >= '0' && c <= '9')) return readLong() != null;
                if (c == '{' || c == '[') {
                    char open = c, close = c == '{' ? '}' : ']';
                    pos++;
                    int depth = 1;
                    while (pos < s.length() && depth > 0) {
                        char ch = s.charAt(pos++);
                        if (ch == '"') {
                            while (pos < s.length()) {
                                char sc = s.charAt(pos++);
                                if (sc == '\\') { if (pos < s.length()) pos++; }
                                else if (sc == '"') break;
                            }
                        } else if (ch == open) depth++;
                        else if (ch == close) depth--;
                    }
                    return depth == 0;
                }
                int start = pos;
                while (pos < s.length()) {
                    char ch = s.charAt(pos);
                    if (ch == ',' || ch == '}' || ch == ']' || ch == ' ' || ch == '\n' || ch == '\r' || ch == '\t') break;
                    pos++;
                }
                return pos > start;
            }

            HistoryEntry readEntry() {
                if (!consume('{')) return null;
                int keyCode = 0, scanCode = 0, count = 1, kindsMask = 0;
                long lastT = 0;
                String name = "", device = "";
                boolean closed = false;
                while (hasMore()) {
                    char c = peek();
                    if (c == '}') { pos++; closed = true; break; }
                    if (c == ',') { pos++; continue; }
                    String key = readString();
                    if (key == null || !consume(':')) return null;
                    if ("k".equals(key)) {
                        Long v = readLong();
                        if (v == null) return null;
                        keyCode = v.intValue();
                    } else if ("sc".equals(key)) {
                        Long v = readLong();
                        if (v == null) return null;
                        scanCode = Math.max(0, v.intValue());
                    } else if ("c".equals(key)) {
                        Long v = readLong();
                        if (v == null) return null;
                        count = Math.max(1, v.intValue());
                    } else if ("t".equals(key)) {
                        Long v = readLong();
                        if (v == null) return null;
                        lastT = v;
                    } else if ("n".equals(key)) {
                        String v = readString();
                        if (v == null) return null;
                        name = v;
                    } else if ("d".equals(key)) {
                        String v = readString();
                        if (v == null) return null;
                        device = v;
                    } else if ("kd".equals(key)) {
                        String v = readString();
                        if (v == null) return null;
                        kindsMask = HistoryEntry.maskFromCode(v);
                    } else {
                        if (!skipValue()) return null;
                    }
                }
                if (!closed) return null;
                if (keyCode <= 0) return new HistoryEntry(0, "", 0, "", 1, 0, 0);
                if (name.length() == 0) name = "KEY_" + keyCode;
                return new HistoryEntry(keyCode, name, scanCode, device, count, kindsMask, lastT);
            }

            KeyLogEntry readKeyLogEntry() {
                if (!consume('{')) return null;
                long timeMs = 0L, holdMs = -1L;
                int keyCode = 0, scanCode = 0, deviceId = 0;
                boolean repeat = false;
                String name = "", kind = "", action = "", source = "";
                boolean closed = false;
                while (hasMore()) {
                    char c = peek();
                    if (c == '}') { pos++; closed = true; break; }
                    if (c == ',') { pos++; continue; }
                    String key = readString();
                    if (key == null || !consume(':')) return null;
                    if ("t".equals(key)) {
                        Long v = readLong();
                        if (v == null) return null;
                        timeMs = v;
                    } else if ("k".equals(key)) {
                        Long v = readLong();
                        if (v == null) return null;
                        keyCode = v.intValue();
                    } else if ("sc".equals(key)) {
                        Long v = readLong();
                        if (v == null) return null;
                        scanCode = Math.max(0, v.intValue());
                    } else if ("d".equals(key)) {
                        Long v = readLong();
                        if (v == null) return null;
                        deviceId = v.intValue();
                    } else if ("h".equals(key)) {
                        Long v = readLong();
                        if (v == null) return null;
                        holdMs = v;
                    } else if ("r".equals(key)) {
                        Long v = readLong();
                        if (v == null) return null;
                        repeat = v != 0L;
                    } else if ("n".equals(key)) {
                        String v = readString();
                        if (v == null) return null;
                        name = v;
                    } else if ("kd".equals(key)) {
                        String v = readString();
                        if (v == null) return null;
                        kind = v;
                    } else if ("a".equals(key)) {
                        String v = readString();
                        if (v == null) return null;
                        action = v;
                    } else if ("s".equals(key)) {
                        String v = readString();
                        if (v == null) return null;
                        source = v;
                    } else {
                        if (!skipValue()) return null;
                    }
                }
                if (!closed) return null;
                if (keyCode <= 0) return new KeyLogEntry(0L, 0, "", 0, 0, -1L, false, "", "", "");
                if (name.length() == 0) name = "KEY_" + keyCode;
                return new KeyLogEntry(timeMs, keyCode, name, scanCode, deviceId, holdMs, repeat, kind, action, source);
            }
        }
    }

    /** 2.1.84 / 2.1.85: Một dòng nhật ký phím vô lăng (giờ, nguồn A/W, keycode/tên, scancode, deviceId, giữ bao lâu, repeat, phân loại, hành động). */
    public static final class KeyLogEntry {
        public final long timeMs;
        public final int keyCode;
        public final String name;
        public final int scanCode;
        public final int deviceId;
        public final long holdMs;    // >= 0: ms DOWN->UP; < 0: "không có UP" (poll bắn LONG)
        public final boolean repeat;
        public final String kind;    // "S", "L", "D" hoặc ""
        public final String action;
        public final String source;  // "A" (accessibility), "W" (cửa sổ launcher) hoặc ""

        public KeyLogEntry(long timeMs, int keyCode, String name, int scanCode, int deviceId,
                           long holdMs, boolean repeat, String kind, String action) {
            this(timeMs, keyCode, name, scanCode, deviceId, holdMs, repeat, kind, action, "");
        }

        public KeyLogEntry(long timeMs, int keyCode, String name, int scanCode, int deviceId,
                           long holdMs, boolean repeat, String kind, String action, String source) {
            this.timeMs = timeMs;
            this.keyCode = keyCode;
            this.name = name != null ? name : "";
            this.scanCode = Math.max(0, scanCode);
            this.deviceId = deviceId;
            this.holdMs = holdMs;
            this.repeat = repeat;
            this.kind = kind != null ? kind : "";
            this.action = action != null ? action : "";
            this.source = source != null ? source : "";
        }

        public String holdLabel() {
            return holdMs >= 0L ? (holdMs + "ms") : "không có UP";
        }

        public String formatLine(String hhmmss) {
            StringBuilder sb = new StringBuilder();
            if (hhmmss != null && hhmmss.length() > 0) sb.append(hhmmss).append(' ');
            if (source.length() > 0) sb.append('[').append(source).append("] ");
            sb.append(name.length() > 0 ? name : ("KEY_" + keyCode))
              .append('(').append(keyCode).append(')')
              .append(" sc=").append(scanCode)
              .append(" dev=").append(deviceId)
              .append(' ').append(holdLabel())
              .append(repeat ? " rep=1" : " rep=0");
            if (kind.length() > 0) sb.append(" [").append(kind).append(']');
            if (action.length() > 0) sb.append(" → ").append(action);
            return sb.toString();
        }
    }

    /** 2.1.84: Nhật ký vòng 50 phím gần nhất (mới nhất lên đầu), serialize/parse JSON thuần. */
    public static final class KeyLog {
        private final List<KeyLogEntry> list = new ArrayList<KeyLogEntry>();

        public List<KeyLogEntry> entries() {
            return Collections.unmodifiableList(list);
        }

        public int size() {
            return list.size();
        }

        public void clear() {
            list.clear();
        }

        public KeyLogEntry record(long timeMs, int keyCode, String name, int scanCode, int deviceId,
                                  long holdMs, boolean repeat, String kind, String action) {
            return record(timeMs, keyCode, name, scanCode, deviceId, holdMs, repeat, kind, action, "");
        }

        public KeyLogEntry record(long timeMs, int keyCode, String name, int scanCode, int deviceId,
                                  long holdMs, boolean repeat, String kind, String action, String source) {
            if (keyCode <= 0) return null;
            String nm = (name != null && name.length() > 0) ? name : ("KEY_" + keyCode);
            KeyLogEntry e = new KeyLogEntry(timeMs, keyCode, nm, scanCode, deviceId, holdMs, repeat, kind, action, source);
            list.add(0, e);
            while (list.size() > MAX_KEY_LOG) list.remove(list.size() - 1);
            return e;
        }

        public String serialize() {
            StringBuilder sb = new StringBuilder();
            sb.append('[');
            for (int i = 0; i < list.size(); i++) {
                if (i > 0) sb.append(',');
                KeyLogEntry e = list.get(i);
                sb.append("{\"t\":").append(e.timeMs);
                sb.append(",\"k\":").append(e.keyCode);
                sb.append(",\"n\":\"").append(History.escJson(e.name)).append('"');
                sb.append(",\"sc\":").append(e.scanCode);
                sb.append(",\"d\":").append(e.deviceId);
                sb.append(",\"h\":").append(e.holdMs);
                sb.append(",\"r\":").append(e.repeat ? 1 : 0);
                sb.append(",\"kd\":\"").append(History.escJson(e.kind)).append('"');
                sb.append(",\"a\":\"").append(History.escJson(e.action)).append('"');
                if (e.source.length() > 0) sb.append(",\"s\":\"").append(History.escJson(e.source)).append('"');
                sb.append('}');
            }
            sb.append(']');
            return sb.toString();
        }

        public static KeyLog parse(String s) {
            KeyLog log = new KeyLog();
            if (s == null) return log;
            String t = s.trim();
            if (t.length() < 2 || t.charAt(0) != '[') return log;
            History.JsonReader r = new History.JsonReader(t);
            if (!r.consume('[')) return log;
            boolean closed = false;
            while (r.hasMore()) {
                r.skipWs();
                char ch = r.peek();
                if (ch == ']') { r.pos++; closed = true; break; }
                if (ch == ',') { r.pos++; continue; }
                if (ch != '{') return new KeyLog();
                KeyLogEntry e = r.readKeyLogEntry();
                if (e == null) return new KeyLog();
                if (log.list.size() < MAX_KEY_LOG && e.keyCode > 0) {
                    log.list.add(e);
                }
            }
            return closed ? log : new KeyLog();
        }
    }
}

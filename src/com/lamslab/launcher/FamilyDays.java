package com.lamslab.launcher;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;

/**
 * Ngày kỷ niệm & sinh nhật gia đình (Java 7 thuần, không phụ thuộc android.*).
 * Dữ liệu đọc từ assets/family_days.json thông qua {@link MiniJson}; KHÔNG viết cứng ngày hay tên
 * trong mã Java để bản public chỉ cần bỏ tệp JSON là tính năng tự tắt êm.
 * Mọi lỗi đọc/JSON hỏng đều trả về {@link #EMPTY} và không ném ngoại lệ.
 */
public final class FamilyDays {

    public static final String KIND_WEDDING = "wedding";
    public static final String KIND_BIRTHDAY = "birthday";

    public static final String WHO_WIFE = "wife";
    public static final String WHO_DRIVER = "driver";
    public static final String WHO_KID = "kid";
    public static final String WHO_COUPLE = "couple";

    public static final FamilyDays EMPTY = new FamilyDays(Collections.<Entry>emptyList());

    /** Một ngày gia đình (bất biến). */
    public static final class Entry {
        public final String id;
        public final int day;
        public final int month;
        public final int year;
        public final String kind;
        public final String who;
        public final String image;
        private final String[] wishes;
        private final int matchedYear;

        public Entry(String id, int day, int month, int year,
                     String kind, String who, String image, String[] wishes) {
            this(id, day, month, year, kind, who, image, wishes, 0);
        }

        private Entry(String id, int day, int month, int year,
                      String kind, String who, String image, String[] wishes, int matchedYear) {
            this.id = id == null ? "" : id;
            this.day = day;
            this.month = month;
            this.year = year;
            this.kind = kind == null ? "" : kind;
            this.who = who == null ? "" : who;
            this.image = image == null ? "" : image;
            if (wishes == null || wishes.length == 0) {
                this.wishes = new String[0];
            } else {
                this.wishes = new String[wishes.length];
                System.arraycopy(wishes, 0, this.wishes, 0, wishes.length);
            }
            this.matchedYear = matchedYear;
        }

        Entry withMatchedYear(int y) {
            return new Entry(id, day, month, year, kind, who, image, wishes, y);
        }

        /** ID giao diện tương ứng trong {@link HolidayTheme}. */
        public int themeId() {
            if (KIND_WEDDING.equals(kind)) return HolidayTheme.WEDDING;
            if (KIND_BIRTHDAY.equals(kind)) return HolidayTheme.BIRTHDAY;
            return HolidayTheme.NONE;
        }

        /** Số năm / số tuổi tính đến currentYear (không âm). */
        public int yearsOf(int currentYear) {
            if (year <= 0 || currentYear <= year) return 0;
            return currentYear - year;
        }

        /** Số năm / số tuổi theo năm đã khớp từ {@link FamilyDays#forDate(int, int, int)}. */
        public int yearsOf() {
            return matchedYear > 0 ? yearsOf(matchedYear) : 0;
        }

        /** Tên ảnh tài nguyên (không kèm phần mở rộng). */
        public String imageName() {
            return image;
        }

        /** Bản sao danh sách câu chúc gốc (chưa thay {n}). */
        public String[] rawWishes() {
            String[] copy = new String[wishes.length];
            System.arraycopy(wishes, 0, copy, 0, wishes.length);
            return copy;
        }

        /** Danh sách câu chúc đã thay {n} theo currentYear. */
        public String[] wishes(int currentYear) {
            String[] out = new String[wishes.length];
            for (int i = 0; i < wishes.length; i++) {
                out[i] = formatWish(wishes[i], currentYear);
            }
            return out;
        }

        /** Thay {n} bằng yearsOf(currentYear). */
        public String formatWish(String template, int currentYear) {
            if (template == null) return null;
            if (template.indexOf("{n}") < 0) return template;
            return template.replace("{n}", String.valueOf(yearsOf(currentYear)));
        }

        /** Chọn 1 câu chúc ổn định theo hạt giống và thay {n} bằng năm đã khớp (nếu có). */
        public String pickWish(int seed) {
            if (wishes.length == 0) return null;
            int idx = seed % wishes.length;
            if (idx < 0) idx += wishes.length;
            String raw = wishes[idx];
            return matchedYear > 0 ? formatWish(raw, matchedYear) : raw;
        }

        /** Chọn 1 câu chúc ổn định theo hạt giống và thay {n} theo currentYear. */
        public String pickWish(int seed, int currentYear) {
            if (wishes.length == 0) return null;
            int idx = seed % wishes.length;
            if (idx < 0) idx += wishes.length;
            return formatWish(wishes[idx], currentYear);
        }
    }

    private final List<Entry> entries;

    private FamilyDays(List<Entry> list) {
        if (list == null || list.isEmpty()) {
            this.entries = Collections.emptyList();
        } else {
            this.entries = Collections.unmodifiableList(new ArrayList<Entry>(list));
        }
    }

    /**
     * Phân tích JSON từ assets/family_days.json bằng {@link MiniJson}.
     * Hỗ trợ mảng gốc `[...]` hoặc object `{"days":[...]}`.
     * Mọi lỗi cú pháp, null, rỗng hoặc dữ liệu hỏng đều trả về {@link #EMPTY}, không ném lỗi.
     */
    @SuppressWarnings("unchecked")
    public static FamilyDays parse(String json) {
        if (json == null || json.trim().length() == 0) return EMPTY;
        try {
            Object root = MiniJson.parse(json);
            List<Object> arr = null;
            if (root instanceof List) {
                arr = (List<Object>) root;
            } else if (root instanceof Map) {
                Object d = ((Map<String, Object>) root).get("days");
                if (d instanceof List) {
                    arr = (List<Object>) d;
                }
            }
            if (arr == null || arr.isEmpty()) return EMPTY;

            List<Entry> out = new ArrayList<Entry>();
            for (int i = 0; i < arr.size(); i++) {
                Object item = arr.get(i);
                if (!(item instanceof Map)) continue;
                Entry e = parseEntry((Map<String, Object>) item);
                if (e != null) out.add(e);
            }
            return out.isEmpty() ? EMPTY : new FamilyDays(out);
        } catch (Throwable ignored) {
            return EMPTY;
        }
    }

    @SuppressWarnings("unchecked")
    private static Entry parseEntry(Map<String, Object> m) {
        int day = intVal(m.get("day"), -1);
        int month = intVal(m.get("month"), -1);
        int year = intVal(m.get("year"), 0);
        if (day < 1 || day > 31 || month < 1 || month > 12) return null;

        String kind = strVal(m.get("kind")).toLowerCase();
        if (!KIND_WEDDING.equals(kind) && !KIND_BIRTHDAY.equals(kind)) return null;

        String id = strVal(m.get("id"));
        String who = strVal(m.get("who")).toLowerCase();
        String image = strVal(m.get("image"));

        List<String> wishList = new ArrayList<String>();
        Object wo = m.get("wishes");
        if (wo instanceof List) {
            List<Object> rawWishes = (List<Object>) wo;
            for (int i = 0; i < rawWishes.size(); i++) {
                Object w = rawWishes.get(i);
                if (w instanceof String) {
                    String s = ((String) w).trim();
                    if (s.length() > 0) wishList.add(s);
                }
            }
        }
        String[] wishes = wishList.toArray(new String[wishList.size()]);
        return new Entry(id, day, month, year, kind, who, image, wishes);
    }

    public boolean isEmpty() {
        return entries.isEmpty();
    }

    public int size() {
        return entries.size();
    }

    public List<Entry> all() {
        return entries;
    }

    /** Tìm ngày gia đình khớp dương lịch (d, m, y). Trả null nếu không có hoặc y < năm gốc. */
    public Entry forDate(int d, int m, int y) {
        if (entries.isEmpty() || d < 1 || d > 31 || m < 1 || m > 12) return null;
        for (int i = 0; i < entries.size(); i++) {
            Entry e = entries.get(i);
            if (e.day == d && e.month == m) {
                if (y > 0 && e.year > 0 && y < e.year) continue;
                return y > 0 ? e.withMatchedYear(y) : e;
            }
        }
        return null;
    }

    /** Tìm mục theo id (không phân biệt hoa thường). */
    public Entry findById(String id) {
        if (id == null || entries.isEmpty()) return null;
        String needle = id.trim();
        for (int i = 0; i < entries.size(); i++) {
            Entry e = entries.get(i);
            if (e.id.equalsIgnoreCase(needle)) return e;
        }
        return null;
    }

    /** Trả ID giao diện (BIRTHDAY / WEDDING) cho ngày (d, m, y), hoặc NONE nếu không trùng. */
    public int themeIdForDate(int d, int m, int y) {
        Entry e = forDate(d, m, y);
        return e == null ? HolidayTheme.NONE : e.themeId();
    }

    /** Tính số năm / tuổi của một mục tại currentYear. */
    public static int yearsOf(Entry entry, int currentYear) {
        return entry == null ? 0 : entry.yearsOf(currentYear);
    }

    /** Tính số năm / tuổi cho ngày gia đình khớp (d, m, y); trả 0 nếu không khớp. */
    public int yearsOf(int d, int m, int y) {
        Entry e = forDate(d, m, y);
        return e == null ? 0 : e.yearsOf(y);
    }

    /** Chọn câu chúc cho một mục theo seed & năm. */
    public static String pickWish(Entry entry, int seed, int currentYear) {
        return entry == null ? null : entry.pickWish(seed, currentYear);
    }

    /** Chọn câu chúc cho ngày gia đình khớp (d, m, y) theo hạt giống; trả null nếu không khớp. */
    public String pickWish(int d, int m, int y, int seed) {
        Entry e = forDate(d, m, y);
        return e == null ? null : e.pickWish(seed, y);
    }

    /** Lấy tên ảnh tài nguyên của một mục; trả null nếu rỗng/null. */
    public static String imageName(Entry entry) {
        if (entry == null || entry.image.length() == 0) return null;
        return entry.image;
    }

    /** Lấy tên ảnh tài nguyên cho ngày gia đình khớp (d, m, y); trả null nếu không khớp. */
    public String imageName(int d, int m, int y) {
        return imageName(forDate(d, m, y));
    }

    private static int intVal(Object o, int def) {
        if (o instanceof Number) return ((Number) o).intValue();
        return def;
    }

    private static String strVal(Object o) {
        return o instanceof String ? ((String) o).trim() : "";
    }
}

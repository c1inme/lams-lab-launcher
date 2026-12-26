package com.lamslab.launcher;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Chụp trước/sau payload OBDb, so sánh từng byte/bit thay đổi và gợi ý ứng viên tín hiệu (bix, len).
 * Java thuần, không android.*.
 */
public final class ObdbDiff {
    private ObdbDiff() {}

    /** Ảnh chụp bản sao sâu các payload theo khoá lệnh (vd "770:22BC03"). */
    public static final class Snapshot {
        private final Map<String, byte[]> frames;

        Snapshot(Map<String, byte[]> frames) {
            this.frames = Collections.unmodifiableMap(frames);
        }

        public Map<String, byte[]> frames() {
            return frames;
        }

        public byte[] get(String cmdKey) {
            byte[] b = frames.get(cmdKey);
            return b == null ? null : Arrays.copyOf(b, b.length);
        }
    }

    /** Một byte thay đổi giữa ảnh chụp A và ảnh chụp B. */
    public static final class ByteDiff {
        public final String cmdKey;
        public final int byteIdx;
        public final int bitMask;
        public final int before;
        public final int after;

        public ByteDiff(String cmdKey, int byteIdx, int bitMask, int before, int after) {
            this.cmdKey = cmdKey;
            this.byteIdx = byteIdx;
            this.bitMask = bitMask & 0xFF;
            this.before = before & 0xFF;
            this.after = after & 0xFF;
        }

        @Override
        public String toString() {
            return String.format(Locale.ROOT, "%s[%d] 0x%02X->0x%02X mask=0x%02X",
                    cmdKey, byteIdx, before, after, bitMask);
        }
    }

    /** Ứng viên vị trí tín hiệu OBDb gợi ý từ danh sách ByteDiff (bix đếm từ MSB byte 0). */
    public static final class Candidate {
        public final String cmdKey;
        public final int bix;
        public final int len;
        public final long beforeRaw;
        public final long afterRaw;
        public final String kind;

        public Candidate(String cmdKey, int bix, int len, long beforeRaw, long afterRaw, String kind) {
            this.cmdKey = cmdKey;
            this.bix = bix;
            this.len = len;
            this.beforeRaw = beforeRaw;
            this.afterRaw = afterRaw;
            this.kind = kind;
        }

        @Override
        public String toString() {
            return cmdKey + " bix=" + bix + " len=" + len + " (" + beforeRaw + "->" + afterRaw + ", " + kind + ")";
        }
    }

    /** Tạo bản chụp độc lập (sao chép sâu byte[]) từ map payload hiện tại. */
    public static Snapshot snapshot(Map<String, byte[]> raw) {
        Map<String, byte[]> copy = new LinkedHashMap<String, byte[]>();
        if (raw != null) {
            for (Map.Entry<String, byte[]> e : raw.entrySet()) {
                if (e.getKey() == null || e.getValue() == null) continue;
                copy.put(e.getKey(), Arrays.copyOf(e.getValue(), e.getValue().length));
            }
        }
        return new Snapshot(copy);
    }

    /** So sánh hai ảnh chụp, trả về mọi byte có giá trị khác nhau kèm bitMask XOR. */
    public static List<ByteDiff> diff(Snapshot a, Snapshot b) {
        if (a == null || b == null) return Collections.emptyList();
        return diff(a.frames, b.frames);
    }

    /** So sánh trực tiếp hai map payload. */
    public static List<ByteDiff> diff(Map<String, byte[]> a, Map<String, byte[]> b) {
        if (a == null || b == null) return Collections.emptyList();
        List<ByteDiff> out = new ArrayList<ByteDiff>();
        for (Map.Entry<String, byte[]> e : a.entrySet()) {
            String key = e.getKey();
            byte[] ba = e.getValue();
            byte[] bb = b.get(key);
            if (ba == null || bb == null) continue;
            int n = Math.min(ba.length, bb.length);
            for (int i = 0; i < n; i++) {
                int va = ba[i] & 0xFF;
                int vb = bb[i] & 0xFF;
                if (va != vb) {
                    out.add(new ByteDiff(key, i, va ^ vb, va, vb));
                }
            }
        }
        return out;
    }

    /**
     * Gợi ý ứng viên {bix, len} từ kết quả diff:
     * - 1 bit đổi ⇒ gợi ý cờ 1-bit (bix đếm từ MSB của byte 0).
     * - Nhiều bit trong 1 byte ⇒ gợi ý 8-bit (và 4-bit nếu toàn bộ bit đổi nằm gọn trong nửa cao/thấp).
     * - Hai byte liền kề cùng đổi ⇒ gợi ý thêm ứng viên 16-bit.
     */
    public static List<Candidate> suggest(List<ByteDiff> diffs) {
        if (diffs == null || diffs.isEmpty()) return Collections.emptyList();

        Map<String, List<ByteDiff>> byKey = new LinkedHashMap<String, List<ByteDiff>>();
        for (ByteDiff d : diffs) {
            if (d == null) continue;
            List<ByteDiff> list = byKey.get(d.cmdKey);
            if (list == null) {
                list = new ArrayList<ByteDiff>();
                byKey.put(d.cmdKey, list);
            }
            list.add(d);
        }

        List<Candidate> out = new ArrayList<Candidate>();
        for (Map.Entry<String, List<ByteDiff>> e : byKey.entrySet()) {
            String key = e.getKey();
            List<ByteDiff> list = e.getValue();
            Collections.sort(list, new Comparator<ByteDiff>() {
                @Override
                public int compare(ByteDiff x, ByteDiff y) {
                    return Integer.compare(x.byteIdx, y.byteIdx);
                }
            });

            for (int i = 0; i < list.size(); i++) {
                ByteDiff d = list.get(i);
                int bits = Integer.bitCount(d.bitMask);
                if (bits == 1) {
                    int bitFromLsb = Integer.numberOfTrailingZeros(d.bitMask);
                    int bitFromMsb = 7 - bitFromLsb;
                    int bix = d.byteIdx * 8 + bitFromMsb;
                    int befBit = (d.before >>> bitFromLsb) & 1;
                    int aftBit = (d.after >>> bitFromLsb) & 1;
                    out.add(new Candidate(key, bix, 1, befBit, aftBit, "1-bit"));
                } else {
                    if ((d.bitMask & 0x0F) == 0) {
                        out.add(new Candidate(key, d.byteIdx * 8, 4,
                                (d.before >>> 4) & 0x0F, (d.after >>> 4) & 0x0F, "4-bit-hi"));
                    } else if ((d.bitMask & 0xF0) == 0) {
                        out.add(new Candidate(key, d.byteIdx * 8 + 4, 4,
                                d.before & 0x0F, d.after & 0x0F, "4-bit-lo"));
                    }
                    out.add(new Candidate(key, d.byteIdx * 8, 8, d.before, d.after, "8-bit"));
                }

                // Hai byte liền kề cùng đổi ⇒ gợi ý thêm ứng viên 16-bit big-endian
                if (i + 1 < list.size() && list.get(i + 1).byteIdx == d.byteIdx + 1) {
                    ByteDiff next = list.get(i + 1);
                    long bef16 = ((long) d.before << 8) | next.before;
                    long aft16 = ((long) d.after << 8) | next.after;
                    out.add(new Candidate(key, d.byteIdx * 8, 16, bef16, aft16, "16-bit"));
                }
            }
        }
        return out;
    }
}

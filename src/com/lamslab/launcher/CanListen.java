package com.lamslab.launcher;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * "Nghe CAN" – CHỈ NGHE. Gom các dòng ELM327 ATMA (đã bật ATH1) trong một cửa sổ thời gian:
 * mỗi CAN ID → số gói + các lần nội dung ĐỔI (thời điểm tương đối + byte). Dùng để tìm gói chỉ đường
 * đầu xe gửi lên taplo khi chạy NAV zin. Lớp thuần Java (test được), không gửi gì ra xe.
 */
public final class CanListen {
    public static final int MAX_IDS = 160;
    public static final int MAX_CHG = 12;

    static final class IdStat {
        int n;
        String last;
        final List<Object[]> chg = new ArrayList<Object[]>();   // {Long dtMs, String payload}
        int lost;   // số lần đổi bị bỏ vì quá MAX_CHG
    }

    private final long t0;
    private final Map<String, IdStat> ids = new LinkedHashMap<String, IdStat>();
    private int lines, frames, bufferFull, junk, dropIds;

    public CanListen(long t0) { this.t0 = t0; }

    /** Một dòng ELM: "1E5 00 11 22" / "1E5001122" (11 bit) hoặc "18 DA F1 10 …" (29 bit). Trả true nếu là gói CAN. */
    public boolean feed(String line, long t) {
        if (line == null) return false;
        String s = line.trim().toUpperCase(Locale.ROOT);
        if (s.length() == 0) return false;
        lines++;
        if (s.contains("BUFFER FULL")) { bufferFull++; return false; }
        if (s.startsWith("SEARCHING") || s.startsWith("STOPPED") || s.equals("OK") || s.startsWith("AT") || s.equals("?")
                || s.startsWith("CAN ERROR") || s.startsWith("NO DATA") || s.startsWith("<")) { junk++; return false; }
        String[] tok = s.split("\\s+");
        String id, data;
        if (tok.length >= 2 && tok[0].length() == 3 && hex(tok[0])) {               // 11 bit, có cách
            id = tok[0];
            data = join(tok, 1);
        } else if (tok.length >= 5 && tok[0].length() == 2 && hex(tok[0]) && hex(tok[1]) && hex(tok[2]) && hex(tok[3])
                && tok[1].length() == 2 && tok[2].length() == 2 && tok[3].length() == 2) {   // 29 bit "18 DA F1 10 …"
            id = tok[0] + tok[1] + tok[2] + tok[3];
            data = join(tok, 4);
        } else if (tok.length == 1 && s.length() >= 5 && s.length() <= 3 + 16 && s.length() % 2 == 1 && hex(s)) {   // 11 bit, ATS0
            id = s.substring(0, 3);
            StringBuilder b = new StringBuilder();
            for (int i = 3; i + 2 <= s.length(); i += 2) { if (b.length() > 0) b.append(' '); b.append(s, i, i + 2); }
            data = b.toString();
        } else { junk++; return false; }
        if (data.length() == 0 || !validData(data)) { junk++; return false; }
        frames++;
        IdStat st = ids.get(id);
        if (st == null) {
            if (ids.size() >= MAX_IDS) { dropIds++; return true; }
            st = new IdStat();
            ids.put(id, st);
        }
        st.n++;
        if (!data.equals(st.last)) {
            st.last = data;
            if (st.chg.size() < MAX_CHG) st.chg.add(new Object[]{Long.valueOf(Math.max(0, t - t0)), data});
            else st.lost++;
        }
        return true;
    }

    public int frames() { return frames; }
    public int idCount() { return ids.size(); }
    public int bufferFull() { return bufferFull; }

    /** JSON gọn để ghi sự kiện "can_listen": {dur, lines, frames, bf, junk, drop, ids:[{id,n,lost,chg:[[dt,"bytes"],…]}]}. */
    public String toJson(long tEnd) {
        StringBuilder b = new StringBuilder(256 + ids.size() * 80);
        b.append("{\"dur\":").append(Math.max(0, tEnd - t0))
                .append(",\"lines\":").append(lines).append(",\"frames\":").append(frames)
                .append(",\"bf\":").append(bufferFull).append(",\"junk\":").append(junk).append(",\"drop\":").append(dropIds)
                .append(",\"ids\":[");
        boolean first = true;
        for (Map.Entry<String, IdStat> e : ids.entrySet()) {
            IdStat st = e.getValue();
            if (!first) b.append(',');
            first = false;
            b.append("{\"id\":\"").append(e.getKey()).append("\",\"n\":").append(st.n);
            if (st.lost > 0) b.append(",\"lost\":").append(st.lost);
            b.append(",\"chg\":[");
            for (int i = 0; i < st.chg.size(); i++) {
                if (i > 0) b.append(',');
                b.append('[').append(st.chg.get(i)[0]).append(",\"").append(st.chg.get(i)[1]).append("\"]");
            }
            b.append("]}");
        }
        return b.append("]}").toString();
    }

    private static boolean hex(String s) {
        if (s.length() == 0) return false;
        for (int i = 0; i < s.length(); i++) if (Character.digit(s.charAt(i), 16) < 0) return false;
        return true;
    }

    private static boolean validData(String d) {
        String[] t = d.split(" ");
        if (t.length > 8) return false;
        for (String x : t) if (x.length() != 2 || !hex(x)) return false;
        return true;
    }

    private static String join(String[] t, int from) {
        StringBuilder b = new StringBuilder();
        for (int i = from; i < t.length; i++) { if (b.length() > 0) b.append(' '); b.append(t[i]); }
        return b.toString();
    }
}

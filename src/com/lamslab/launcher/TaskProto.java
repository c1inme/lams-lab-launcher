package com.lamslab.launcher;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Giao thức dòng văn bản giữa TaskViewHost (launcher) và TaskServer (root) + các hàm phân tích thuần Java
 * (không import android.* để test được trên Mac).
 *
 *   PING                                              -> PONG
 *   START d pkg                                       -> OK | ERR lý do
 *   KEY d code                                        -> OK | ERR lý do   (code chỉ được là 4 = BACK)
 *   TOUCH d action downTime eventTime n (id x y)*n    -> (không trả lời khi OK; lỗi chỉ ghi log phía server)
 *
 * Quy tắc cứng: d phải > 0 (không bao giờ là màn chính 0), pkg khớp ^[A-Za-z0-9_]+(\.[A-Za-z0-9_]+)+$.
 */
public final class TaskProto {
    private TaskProto() { }

    /** 2.1.50: tên socket kèm số phiên bản giao thức – TaskServer cũ (từ APK trước, vẫn chạy nền sau khi cập nhật) không nhận lệnh mới
     *  như VIEW → launcher mới phải chạy TaskServer mới. Tăng PROTO mỗi khi thêm/đổi lệnh. */
    public static final int PROTO = 5;
    public static final String SOCKET = "lams_taskview_p" + PROTO;
    public static final int KEY_BACK = 4;
    /** 2.1.51: phím F – YouTube bật/tắt video toàn màn hình (phím tắt bàn phím của app). */
    public static final int KEY_F = 34;
    public static final int MAX_POINTERS = 10;
    public static final int MAX_LINE = 2048;

    public static final String PING = "PING";
    public static final String PONG = "PONG";
    public static final String OK = "OK";

    private static final Pattern PKG = Pattern.compile("^[A-Za-z0-9_]+(\\.[A-Za-z0-9_]+)+$");
    private static final Pattern COMPONENT = Pattern.compile("^([A-Za-z0-9_]+(?:\\.[A-Za-z0-9_]+)+)/([A-Za-z0-9_.$]+)$");
    private static final Pattern STACK_HEAD = Pattern.compile("^\\s*(?:RootTask|Stack)\\s+id=(\\d+)\\b.*?\\bdisplayId=(\\d+)");
    private static final Pattern TASK_LINE = Pattern.compile("^\\s+taskId=(\\d+):\\s+([A-Za-z0-9_.]+)/");

    public static final int T_PING = 1, T_START = 2, T_KEY = 3, T_TOUCH = 4, T_CLOSE = 5, T_VIEW = 6, T_YTFULL = 7;

    /** Lệnh đã giải mã. error != null nghĩa là lệnh không hợp lệ (không được thực thi). */
    public static final class Cmd {
        public int type;
        public int display;
        public String pkg;
        public String uri;
        public int code;
        public int action;
        public long downTime, eventTime;
        public int n;
        public int[] ids;
        public float[] xs, ys;
        public String error;
    }

    // ───────────────────────── kiểm tra ─────────────────────────

    public static boolean validPkg(String p) {
        return p != null && p.length() <= 200 && PKG.matcher(p).matches();
    }

    /** d phải dương: từ chối 0 (màn chính) và số âm. */
    public static boolean validDisplay(int d) { return d > 0; }

    public static boolean validKey(int code) { return code == KEY_BACK || code == KEY_F; }

    public static boolean validCount(int n) { return n >= 1 && n <= MAX_POINTERS; }

    public static boolean finite(float v) { return !Float.isNaN(v) && !Float.isInfinite(v); }

    // ───────────────────────── mã hoá ─────────────────────────

    public static String encPing() { return PING; }

    public static String encStart(int d, String pkg) { return "START " + d + " " + pkg; }

    /** 2.1.44: đóng (xoá) mọi task đang ở màn ảo d – để app không bung ra màn chính khi màn ảo bị huỷ. */
    public static String encClose(int d) { return "CLOSE " + d; }

    /** 2.1.53: YTFULL d 1|0 – YouTube trong ô bật/tắt video toàn khung (bấm hộ nút phóng to của YouTube). */
    public static String encYtFull(int d, boolean on) { return "YTFULL " + d + " " + (on ? 1 : 0); }

    private static final Pattern VIEW_LINE = Pattern.compile("^(\\s*)\\S+\\{\\S+ (\\S)\\S{8} \\S{8} (-?\\d+),(-?\\d+)-(-?\\d+),(-?\\d+)(?: #\\S+ ([^\\s}]+))?");

    /**
     * Tìm view theo id (vd "app:id/fullscreen_button") trong `dumpsys activity top`, mục ACTIVITY của gói pkg.
     * Trả {trái, trên, phải, dưới} toạ độ tuyệt đối trong cửa sổ (cộng dồn cha; bỏ qua cuộn/dịch), hoặc null nếu
     * không có hoặc chính nó/cha nào không hiện (V).
     */
    public static int[] findView(String dump, String pkg, String id) {
        if (dump == null) return null;
        String[] lines = dump.split("\n");
        boolean in = false, tree = false;
        int[] lx = new int[256], ty = new int[256];
        boolean[] vis = new boolean[256];
        int baseIndent = -1;
        for (String ln : lines) {
            if (ln.startsWith("  ACTIVITY ")) { if (in) break; in = ln.startsWith("  ACTIVITY " + pkg + "/"); tree = false; continue; }
            if (!in) continue;
            if (ln.trim().equals("View Hierarchy:")) { tree = true; baseIndent = -1; continue; }
            if (!tree) continue;
            Matcher m = VIEW_LINE.matcher(ln);
            if (!m.find()) { if (ln.trim().length() > 0 && !ln.startsWith("      ")) tree = false; continue; }
            int ind = m.group(1).length();
            if (baseIndent < 0) baseIndent = ind;
            int depth = (ind - baseIndent) / 2;
            if (depth < 0 || depth >= 255) continue;
            int l = Integer.parseInt(m.group(3)), t = Integer.parseInt(m.group(4));
            int r = Integer.parseInt(m.group(5)), b = Integer.parseInt(m.group(6));
            int px = depth > 0 ? lx[depth - 1] : 0, py = depth > 0 ? ty[depth - 1] : 0;
            boolean pv = depth > 0 ? vis[depth - 1] : true;
            lx[depth] = px + l; ty[depth] = py + t;
            vis[depth] = pv && m.group(2).equals("V");
            if (id.equals(m.group(7))) {
                if (!vis[depth] || r <= l || b <= t) return null;
                return new int[]{px + l, py + t, px + r, py + b};
            }
        }
        return null;
    }

    /** 2.1.46: mở đường dẫn (chỉ google.navigation: / geo:) bằng app pkg TRÊN màn ảo d – để lệnh dẫn đường không bật Maps ra màn chính. */
    public static String encView(int d, String pkg, String uri) { return "VIEW " + d + " " + pkg + " " + uri; }

    private static final Pattern NAV_URI = Pattern.compile("^(google\\.navigation:|geo:)[A-Za-z0-9%._~!$&'()*+,;=:@/?#\\[\\]-]{0,1800}$");
    public static boolean validNavUri(String u) { return u != null && NAV_URI.matcher(u).matches(); }

    public static String encKey(int d, int code) { return "KEY " + d + " " + code; }

    public static String encTouch(int d, int action, long downTime, long eventTime, int n, int[] ids, float[] xs, float[] ys) {
        StringBuilder sb = new StringBuilder(48 + n * 24);
        sb.append("TOUCH ").append(d).append(' ').append(action).append(' ').append(downTime).append(' ')
                .append(eventTime).append(' ').append(n);
        for (int i = 0; i < n; i++) {
            sb.append(' ').append(ids[i]).append(' ').append(fmt(xs[i])).append(' ').append(fmt(ys[i]));
        }
        return sb.toString();
    }

    /** Số thực không dùng ký hiệu khoa học, tối đa 1 chữ số thập phân. */
    static String fmt(float v) {
        if (!finite(v)) return "NaN";
        return Float.toString(Math.round(v * 10f) / 10f);
    }

    // ───────────────────────── giải mã ─────────────────────────

    private static Cmd bad(String why) { Cmd c = new Cmd(); c.error = why; return c; }

    private static int pint(String s) throws NumberFormatException { return Integer.parseInt(s); }

    /** Giải mã + kiểm tra một dòng lệnh. Luôn trả về Cmd; kiểm tra c.error. */
    public static Cmd parse(String line) {
        if (line == null) return bad("rỗng");
        if (line.length() > MAX_LINE) return bad("dòng quá dài");
        String[] t = line.trim().split(" +");
        if (t.length == 0 || t[0].length() == 0) return bad("rỗng");
        try {
            Cmd c = new Cmd();
            if (t[0].equals("PING")) {
                if (t.length != 1) return bad("PING không có tham số");
                c.type = T_PING;
                return c;
            }
            if (t[0].equals("START")) {
                if (t.length != 3) return bad("START d pkg");
                c.type = T_START;
                c.display = pint(t[1]);
                c.pkg = t[2];
                if (!validDisplay(c.display)) return bad("display không hợp lệ");
                if (!validPkg(c.pkg)) return bad("tên gói không hợp lệ");
                return c;
            }
            if (t[0].equals("YTFULL")) {
                if (t.length != 3) return bad("YTFULL d 1|0");
                c.type = T_YTFULL;
                c.display = pint(t[1]);
                c.code = pint(t[2]);
                if (!validDisplay(c.display)) return bad("display không hợp lệ");
                if (c.code != 0 && c.code != 1) return bad("YTFULL 1|0");
                return c;
            }
            if (t[0].equals("VIEW")) {
                if (t.length != 4) return bad("VIEW d pkg uri");
                c.type = T_VIEW;
                c.display = pint(t[1]);
                c.pkg = t[2];
                c.uri = t[3];
                if (!validDisplay(c.display)) return bad("display không hợp lệ");
                if (!validPkg(c.pkg)) return bad("tên gói không hợp lệ");
                if (!validNavUri(c.uri)) return bad("đường dẫn không được phép");
                return c;
            }
            if (t[0].equals("CLOSE")) {
                if (t.length != 2) return bad("CLOSE d");
                c.type = T_CLOSE;
                c.display = pint(t[1]);
                if (!validDisplay(c.display)) return bad("display không hợp lệ");
                return c;
            }
            if (t[0].equals("KEY")) {
                if (t.length != 3) return bad("KEY d code");
                c.type = T_KEY;
                c.display = pint(t[1]);
                c.code = pint(t[2]);
                if (!validDisplay(c.display)) return bad("display không hợp lệ");
                if (!validKey(c.code)) return bad("phím không được phép");
                return c;
            }
            if (t[0].equals("TOUCH")) {
                if (t.length < 6) return bad("TOUCH thiếu tham số");
                c.type = T_TOUCH;
                c.display = pint(t[1]);
                c.action = pint(t[2]);
                c.downTime = Long.parseLong(t[3]);
                c.eventTime = Long.parseLong(t[4]);
                c.n = pint(t[5]);
                if (!validDisplay(c.display)) return bad("display không hợp lệ");
                if (!validCount(c.n)) return bad("số ngón không hợp lệ");
                if (t.length != 6 + c.n * 3) return bad("sai số tham số ngón");
                int am = c.action & 0xff;
                if (!(am == 0 || am == 1 || am == 2 || am == 3 || am == 5 || am == 6)) return bad("action không hợp lệ");
                if (c.action < 0 || (c.action >> 8) >= c.n) return bad("chỉ số ngón không hợp lệ");
                c.ids = new int[c.n];
                c.xs = new float[c.n];
                c.ys = new float[c.n];
                for (int i = 0; i < c.n; i++) {
                    c.ids[i] = pint(t[6 + i * 3]);
                    c.xs[i] = Float.parseFloat(t[7 + i * 3]);
                    c.ys[i] = Float.parseFloat(t[8 + i * 3]);
                    if (c.ids[i] < 0 || c.ids[i] > 31) return bad("id ngón không hợp lệ");
                    if (!finite(c.xs[i]) || !finite(c.ys[i])) return bad("toạ độ không hợp lệ");
                }
                return c;
            }
            return bad("lệnh lạ");
        } catch (NumberFormatException e) {
            return bad("số không hợp lệ");
        }
    }

    // ───────────────────────── toạ độ ─────────────────────────

    /** Đổi toạ độ từ khung nhìn (rộng fromSize) sang màn ảo (rộng toSize). */
    public static float scale(float v, int fromSize, int toSize) {
        if (fromSize <= 0 || toSize <= 0) return v;
        float r = v * toSize / fromSize;
        if (r < 0) r = 0;
        if (r > toSize - 1) r = toSize - 1;
        return r;
    }

    // ───────────────────────── đọc đầu ra của am / cmd ─────────────────────────

    /**
     * Đầu ra `am stack list` (Android 13):
     *   RootTask id=12 bounds=[0,0][1080,2400] displayId=0 userId=0
     *     taskId=12: com.pkg/.Act bounds=[..] userId=0 visible=true topActivity=ComponentInfo{..}
     * Trả về {rootTaskId, displayId} của task đầu tiên thuộc pkg, hoặc null.
     */
    public static int[] parseStackList(String out, String pkg) {
        if (out == null || pkg == null) return null;
        int rootId = -1, disp = -1;
        for (String ln : out.split("\n")) {
            Matcher h = STACK_HEAD.matcher(ln);
            if (h.find()) {
                try { rootId = Integer.parseInt(h.group(1)); disp = Integer.parseInt(h.group(2)); }
                catch (NumberFormatException e) { rootId = -1; disp = -1; }
                continue;
            }
            Matcher m = TASK_LINE.matcher(ln);
            if (m.find() && rootId >= 0 && pkg.equals(m.group(2))) return new int[]{rootId, disp};
        }
        return null;
    }

    /** Id các RootTask đang nằm trên display d (từ `am stack list`). d phải > 0. */
    public static java.util.List<Integer> rootTasksOnDisplay(String out, int d) {
        java.util.List<Integer> ids = new java.util.ArrayList<Integer>();
        if (out == null || !validDisplay(d)) return ids;
        for (String ln : out.split("\n")) {
            Matcher h = STACK_HEAD.matcher(ln);
            if (!h.find()) continue;
            try { if (Integer.parseInt(h.group(2)) == d) ids.add(Integer.parseInt(h.group(1))); } catch (NumberFormatException ignored) { }
        }
        return ids;
    }

    /** Dòng cuối dạng "pkg/.Activity" của `cmd package resolve-activity --brief`; pkg phải khớp. Trả null nếu không có. */
    public static String parseResolve(String out, String pkg) {
        if (out == null || pkg == null) return null;
        String[] lines = out.split("\n");
        for (int i = lines.length - 1; i >= 0; i--) {
            String s = lines[i].trim();
            if (s.length() == 0) continue;
            Matcher m = COMPONENT.matcher(s);
            if (m.matches() && m.group(1).equals(pkg)) return s;
            return null;   // dòng cuối cùng có chữ nhưng không phải component → coi như không phân giải được
        }
        return null;
    }
}

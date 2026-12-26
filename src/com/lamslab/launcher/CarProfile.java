package com.lamslab.launcher;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * 2.3.23: HỒ SƠ XE – mọi tín hiệu riêng xe (header/lệnh đọc, byte/mask/hệ số giải mã, tên tín hiệu OBDb, ngưỡng, kế hoạch đọc thô)
 * đọc từ JSON (assets/cars/kia-seltos-2021.json hoặc bản ghi đè từ server) thay vì viết cứng trong Java.
 * Thuần Java (không phụ thuộc Android) để test trên Mac. Phép so sánh (≥ / >) và luồng gửi vẫn ở code gọi.
 *
 * AN TOÀN: hồ sơ chỉ được chứa lệnh mode 01/03/09/19/21/22 (mỗi lệnh phải qua {@link ObdParse#isAllowedCommand}, không AT/10/3E),
 * header 3 ký tự hex. Sai → cả hồ sơ bị loại ({@link #parse} ném IllegalArgumentException với lý do tiếng Việt).
 *
 * Quy ước byte: chỉ số tính từ 0 NGAY SAU DID (sau "62xxxx"; với 21xx là sau "61xx") – giống ObdParse.byteAt / CarDecode.byteAfterHeader.
 */
public final class CarProfile {
    public static final String OVERRIDE_FILE = "car_profile.json", ASSET_PATH = "cars/kia-seltos-2021.json";
    private static final long MISSING = Long.MIN_VALUE;
    private static final int MAX_JSON_CHARS = 200000;

    private static volatile CarProfile cur;
    private static volatile String assetsJsonKept;

    // ---------------- dữ liệu ----------------
    private static final class Req {
        String name, hdr, cmd, did, pos;
        long periodMs = -1, periodMovingMs = -1, periodNoFixMs = -1;
        boolean strip, prefix, stopped;
    }

    private static final class Sig {
        String name, req, type = "raw", match = "any", padHex, obdb, def = "";
        int byteIdx, len = 1;
        long mask = -1;
        boolean signed;
        double scale = 1.0, div = 1.0, offset = 0.0, min = Double.NaN, max = Double.NaN;
        long[] invalidRaw = new long[0];
        int[] padBytes = new int[0];
        LinkedHashMap<String, String> values = new LinkedHashMap<String, String>();
    }

    private String id = "", version = "", name = "";
    private final LinkedHashMap<String, Req> reqs = new LinkedHashMap<String, Req>();
    private final LinkedHashMap<String, Sig> sigs = new LinkedHashMap<String, Sig>();
    private final LinkedHashMap<String, String[]> obdb = new LinkedHashMap<String, String[]>();
    private final LinkedHashMap<String, Double> carNum = new LinkedHashMap<String, Double>();
    private final LinkedHashMap<String, Double> thr = new LinkedHashMap<String, Double>();
    private double[] gear = new double[0];
    private final LinkedHashMap<String, String[][]> plans = new LinkedHashMap<String, String[][]>();
    private final LinkedHashMap<String, String[]> lists = new LinkedHashMap<String, String[]>();
    // 2.3.24 (T04): các mục tuỳ chọn mới (thiếu → thừa hưởng từ hồ sơ mặc định biên dịch sẵn, xem inheritFrom)
    private final java.util.HashSet<String> given = new java.util.HashSet<String>();
    private final LinkedHashMap<String, int[][]> ranges = new LinkedHashMap<String, int[][]>();
    private String[][] wizScan = new String[0][];
    /** 2.3.43: trạng thái từng bước "Thử tín hiệu xe": ok = đã dò chắc, todo = chưa/cần dò lại. */
    private final LinkedHashMap<String, String> stepStatus = new LinkedHashMap<String, String>();
    private String[] engNames = new String[0];
    private double[] engL = new double[0];
    private final ArrayList<ObGroup> obGroups = new ArrayList<ObGroup>();

    /** Một nhóm màn OBDb: khớp theo header, theo (header + tiền tố DID) hoặc theo chuỗi con của id tín hiệu; nhóm đứng trước thắng. */
    private static final class ObGroup {
        int group;
        String[] hdr = new String[0], idContains = new String[0];
        String[][] hdrDid = new String[0][];
    }

    private CarProfile() {}

    // ---------------- hồ sơ hiện hành ----------------
    /** Hồ sơ hiện hành. Chưa nạp → nạp mặc định lười (CarProfileDefault do build.sh sinh, hoặc assets/ trong thư mục hiện hành khi test). */
    public static CarProfile get() {
        CarProfile c = cur;
        if (c != null) return c;
        c = loadDefault();
        synchronized (CarProfile.class) {
            if (cur == null) cur = c;   // không đè hồ sơ load()/installOverride vừa đặt ở luồng khác
            return cur;
        }
    }

    public static void setCurrent(CarProfile p) { if (p != null) synchronized (CarProfile.class) { cur = p; } }

    private static String defaultJson() {
        try {
            Object o = Class.forName("com.lamslab.launcher.CarProfileDefault").getField("JSON").get(null);
            if (o instanceof String && ((String) o).length() > 0) return (String) o;
        } catch (Throwable ignore) { }
        String[] paths = {"assets/" + ASSET_PATH, "../assets/" + ASSET_PATH};
        for (String path : paths) {
            File f = new File(path);
            if (!f.isFile()) continue;
            try { return readAll(new FileInputStream(f)); } catch (Throwable ignore) { }
        }
        return null;
    }

    private static CarProfile loadDefault() {
        String j = defaultJson();
        if (j == null) throw new IllegalStateException("Không tìm thấy hồ sơ xe mặc định (CarProfileDefault / " + ASSET_PATH + ")");
        return parse(j);
    }

    private static String readAll(InputStream in) throws java.io.IOException {
        try {
            java.io.ByteArrayOutputStream bo = new java.io.ByteArrayOutputStream();
            byte[] buf = new byte[4096];
            int n;
            while ((n = in.read(buf)) > 0) bo.write(buf, 0, n);
            return new String(bo.toByteArray(), "UTF-8");
        } finally { try { in.close(); } catch (Throwable ignore) { } }
    }

    /**
     * Nạp: override hợp lệ thì dùng override, không thì assets. Trả lý do nếu override bị loại (để log), null nếu OK/không có override.
     * assetsJson hỏng → dùng bản mặc định biên dịch sẵn (nếu có).
     */
    public static String load(String assetsJson, String overrideJson) {
        String reason = null;
        if (assetsJson != null && assetsJson.length() > 0) assetsJsonKept = assetsJson;
        CarProfile p = null;
        if (overrideJson != null && overrideJson.trim().length() > 0) {
            try { p = parse(overrideJson); } catch (IllegalArgumentException e) { reason = e.getMessage(); }
            // 2.3.40: bản đẩy từ server cũ hơn bản đi kèm APK (cùng dạng ngày yyyy.MM.dd-n) → dùng bản APK.
            if (p != null && assetsJson != null && assetsJson.trim().length() > 0) {
                try {
                    CarProfile a = parse(assetsJson);
                    String ov = p.version(), av = a.version();
                    if (ov != null && av != null && ov.matches("\\d{4}\\.\\d{2}\\.\\d{2}-\\d+") && av.matches("\\d{4}\\.\\d{2}\\.\\d{2}-\\d+")
                            && verKey(ov) < verKey(av)) { p = a; reason = "override " + ov + " cũ hơn assets " + av; }
                } catch (IllegalArgumentException ignore) { }
            }
        }
        if (p == null) {
            try {
                if (assetsJson != null && assetsJson.trim().length() > 0) p = parse(assetsJson);
            } catch (IllegalArgumentException e) {
                reason = (reason == null ? "" : reason + " | ") + "assets: " + e.getMessage();
            }
        }
        if (p == null) {
            try { p = loadDefault(); } catch (RuntimeException e) { if (reason == null) reason = e.getMessage(); }
        }
        if (p != null) setCurrent(p);
        return reason;
    }

    private static long verKey(String v) {
        String[] a = v.split("-");
        return Long.parseLong(a[0].replace(".", "")) * 1000L + Math.min(999L, Long.parseLong(a[1]));
    }

    /** Ghi đè từ server: validate → ghi nguyên tử dir/car_profile.json (tmp + rename) → setCurrent. null nếu OK, ngược lại lý do (không ghi gì). */
    public static String installOverride(File dir, String json) {
        String why = validate(json);
        if (why != null) return why;
        if (dir == null) return "Thiếu thư mục lưu";
        File tmp = new File(dir, OVERRIDE_FILE + ".tmp"), dst = new File(dir, OVERRIDE_FILE);
        OutputStream o = null;
        try {
            if (!dir.isDirectory() && !dir.mkdirs()) return "Không tạo được thư mục lưu";
            o = new FileOutputStream(tmp);
            o.write(json.getBytes("UTF-8"));
            o.flush();
            o.close();
            o = null;
            if (!tmp.renameTo(dst)) {
                if (dst.exists() && !dst.delete()) { tmp.delete(); return "Không thay được tệp hồ sơ cũ"; }
                if (!tmp.renameTo(dst)) { tmp.delete(); return "Không đổi tên được tệp hồ sơ"; }
            }
        } catch (Throwable e) {
            if (o != null) try { o.close(); } catch (Throwable ignore) { }
            tmp.delete();
            return "Không ghi được hồ sơ: " + e;
        }
        setCurrent(parse(json));
        return null;
    }

    /** Xoá bản ghi đè, quay về assets (nếu đã nạp assets) hoặc bản mặc định biên dịch sẵn. */
    public static void clearOverride(File dir) {
        if (dir != null) new File(dir, OVERRIDE_FILE).delete();
        String a = assetsJsonKept;
        try {
            if (a != null) { setCurrent(parse(a)); return; }
        } catch (IllegalArgumentException ignore) { }
        try { setCurrent(loadDefault()); } catch (RuntimeException ignore) { }
    }

    /** build.sh: kiểm một tệp hồ sơ; sai → in lý do, thoát mã 1. */
    public static void main(String[] args) throws Exception {
        String why = args.length < 1 ? "Thiếu đường dẫn hồ sơ" : validate(readAll(new FileInputStream(args[0])));
        if (why != null) { System.err.println("Hồ sơ xe lỗi: " + why); System.exit(1); }
        CarProfile p = parse(readAll(new FileInputStream(args[0])));
        System.out.println("Hồ sơ xe OK: " + p.id() + " " + p.version() + " (" + p.sigs.size() + " tín hiệu, " + p.reqs.size() + " lệnh)");
    }

    /** null = hợp lệ, ngược lại lý do (tiếng Việt). */
    public static String validate(String json) {
        try { parse(json); return null; } catch (IllegalArgumentException e) { return e.getMessage(); }
    }

    // ---------------- phân tích + kiểm hợp lệ ----------------
    private static IllegalArgumentException bad(String m) { return new IllegalArgumentException(m); }

    private static volatile CarProfile inheritBase;

    /** Hồ sơ mặc định (không thừa hưởng) để các mục tuỳ chọn mới thiếu thì lấy từ đó; null nếu không nạp được. */
    private static CarProfile inheritBase() {
        CarProfile b = inheritBase;
        if (b != null) return b;
        try {
            String j = defaultJson();
            if (j != null) { b = parse(j, false); inheritBase = b; }
        } catch (Throwable ignore) { b = null; }
        return b;
    }

    public static CarProfile parse(String json) { return parse(json, true); }

    @SuppressWarnings("unchecked")
    private static CarProfile parse(String json, boolean inherit) {
        if (json == null || json.trim().length() == 0) throw bad("Hồ sơ rỗng");
        if (json.length() > MAX_JSON_CHARS) throw bad("Hồ sơ quá lớn");
        Object root;
        try { root = MiniJson.parse(json); }
        catch (IllegalArgumentException e) { throw bad("Hồ sơ không phải JSON hợp lệ: " + e.getMessage()); }
        catch (RuntimeException e) { throw bad("Hồ sơ không phải JSON hợp lệ: " + e); }
        if (!(root instanceof Map)) throw bad("Gốc hồ sơ phải là object");
        Map<String, Object> r = (Map<String, Object>) root;
        CarProfile p = new CarProfile();
        Object sc = r.get("schema");
        if (!(sc instanceof Double) || ((Double) sc).doubleValue() != 1.0) throw bad("schema phải là 1");
        p.id = str(r, "id", true, "");
        p.version = str(r, "version", true, "");
        p.name = str(r, "name", false, "");

        Object rq = r.get("requests");
        if (!(rq instanceof Map) || ((Map<String, Object>) rq).isEmpty()) throw bad("Thiếu mục requests");
        for (Map.Entry<String, Object> e : ((Map<String, Object>) rq).entrySet()) {
            if (e.getKey().startsWith("_")) continue;
            if (!(e.getValue() instanceof Map)) throw bad("requests." + e.getKey() + " phải là object");
            p.reqs.put(e.getKey(), parseReq(e.getKey(), (Map<String, Object>) e.getValue()));
        }
        if (p.reqs.isEmpty()) throw bad("requests rỗng");

        Object sg = r.get("signals");
        if (!(sg instanceof Map)) throw bad("Thiếu mục signals");
        for (Map.Entry<String, Object> e : ((Map<String, Object>) sg).entrySet()) {
            if (e.getKey().startsWith("_")) continue;
            if (!(e.getValue() instanceof Map)) throw bad("signals." + e.getKey() + " phải là object");
            p.sigs.put(e.getKey(), parseSig(e.getKey(), (Map<String, Object>) e.getValue(), p.reqs));
        }

        Object ob = r.get("obdb");
        if (ob != null) {
            if (!(ob instanceof Map)) throw bad("obdb phải là object");
            for (Map.Entry<String, Object> e : ((Map<String, Object>) ob).entrySet()) {
                if (e.getKey().startsWith("_")) continue;
                List<String> ids = new ArrayList<String>();
                Object v = e.getValue();
                if (v instanceof String) ids.add((String) v);
                else if (v instanceof List) { for (Object o : (List<Object>) v) { if (!(o instanceof String)) throw bad("obdb." + e.getKey() + " phải là chuỗi"); ids.add((String) o); } }
                else throw bad("obdb." + e.getKey() + " phải là chuỗi hoặc mảng chuỗi");
                if (ids.isEmpty()) throw bad("obdb." + e.getKey() + " rỗng");
                for (String s : ids) if (!s.matches("[A-Za-z0-9_]{1,80}")) throw bad("obdb." + e.getKey() + ": tên tín hiệu sai '" + s + "'");
                p.obdb.put(e.getKey(), ids.toArray(new String[0]));
            }
        }

        Object car = r.get("car");
        if (car != null) {
            if (!(car instanceof Map)) throw bad("car phải là object");
            for (Map.Entry<String, Object> e : ((Map<String, Object>) car).entrySet()) {
                if (e.getKey().startsWith("_")) continue;
                Object v = e.getValue();
                if (e.getKey().equals("gear_ratios")) {
                    if (!(v instanceof List) || ((List<Object>) v).isEmpty()) throw bad("car.gear_ratios phải là mảng số");
                    List<Object> gl = (List<Object>) v;
                    double[] g = new double[gl.size()];
                    for (int i = 0; i < g.length; i++) {
                        if (!(gl.get(i) instanceof Double) || !(((Double) gl.get(i)) > 0.0) || Double.isInfinite((Double) gl.get(i))) throw bad("car.gear_ratios có phần tử sai");
                        g[i] = (Double) gl.get(i);
                    }
                    p.gear = g;
                } else {
                    if (!(v instanceof Double) || ((Double) v).isNaN() || ((Double) v).isInfinite()) throw bad("car." + e.getKey() + " phải là số");
                    p.carNum.put(e.getKey(), (Double) v);
                }
            }
        }

        Object th = r.get("thresholds");
        if (th != null) {
            if (!(th instanceof Map)) throw bad("thresholds phải là object");
            for (Map.Entry<String, Object> e : ((Map<String, Object>) th).entrySet()) {
                if (e.getKey().startsWith("_")) continue;
                Object v = e.getValue();
                if (!(v instanceof Double) || ((Double) v).isNaN() || ((Double) v).isInfinite()) throw bad("thresholds." + e.getKey() + " phải là số");
                p.thr.put(e.getKey(), (Double) v);
            }
        }

        String[] planKeys = {"raw_plan", "probe_plan", "journey_plan", "wizard_fast", "wizard_m22"};
        for (String k : planKeys) {
            Object v = r.get(k);
            if (v == null) continue;
            if (k.startsWith("wizard_")) p.given.add(k);
            if (!(v instanceof List)) throw bad(k + " phải là mảng");
            List<String[]> groups = new ArrayList<String[]>();
            for (Object g : (List<Object>) v) {
                if (!(g instanceof List) || ((List<Object>) g).size() < 2) throw bad(k + ": mỗi nhóm cần header + ít nhất 1 lệnh");
                List<Object> gl = (List<Object>) g;
                String[] row = new String[gl.size()];
                for (int i = 0; i < row.length; i++) {
                    if (!(gl.get(i) instanceof String)) throw bad(k + ": phần tử phải là chuỗi");
                    String s = ((String) gl.get(i)).toUpperCase(Locale.ROOT);
                    String why = i == 0 ? checkHdr(s) : checkCmd(s, false);
                    if (why == null && i > 0 && k.startsWith("wizard_") && !s.startsWith("22")) why = "danh sách dò chỉ nhận lệnh 22xxxx";
                    if (why != null) throw bad(k + ": " + why + " ('" + gl.get(i) + "')");
                    row[i] = s;
                }
                groups.add(row);
            }
            p.plans.put(k, groups.toArray(new String[0][]));
        }
        Object so = r.get("raw_stopped_only");
        if (so != null) {
            if (!(so instanceof List)) throw bad("raw_stopped_only phải là mảng");
            List<Object> l = (List<Object>) so;
            String[] a = new String[l.size()];
            for (int i = 0; i < a.length; i++) {
                if (!(l.get(i) instanceof String)) throw bad("raw_stopped_only: phần tử phải là chuỗi");
                a[i] = ((String) l.get(i)).toUpperCase(Locale.ROOT);
                String why = checkHdr(a[i]);
                if (why != null) throw bad("raw_stopped_only: " + why);
            }
            p.lists.put("raw_stopped_only", a);
        }
        Object hv = r.get("hvac_cmds");
        if (hv != null) {
            if (!(hv instanceof List)) throw bad("hvac_cmds phải là mảng");
            List<Object> l = (List<Object>) hv;
            String[] a = new String[l.size()];
            for (int i = 0; i < a.length; i++) {
                if (!(l.get(i) instanceof String)) throw bad("hvac_cmds: phần tử phải là chuỗi");
                a[i] = ((String) l.get(i)).toUpperCase(Locale.ROOT);
                String why = checkCmd(a[i], false);
                if (why != null) throw bad("hvac_cmds: " + why);
            }
            p.lists.put("hvac_cmds", a);
        }
        parseExtras(p, r);
        checkRequired(p);
        if (inherit) {
            CarProfile d = inheritBase();
            if (d != null) p.inheritFrom(d);
        }
        return p;
    }


    /** period_* tuỳ chọn: 500..3 600 000 ms; thiếu → -1. */
    private static long optPeriod(Map<String, Object> m, String key, String name) {
        Object v = m.get(key);
        if (v == null) return -1;
        if (!(v instanceof Double) || ((Double) v) < 500.0 || ((Double) v) > 3600000.0) throw bad("requests." + name + ": " + key + " sai");
        return ((Double) v).longValue();
    }

    /** Hộp KHÔNG được vào danh sách quét chậm khi xe chạy: ABS/ESC/MDPS/SRS (7D*), động cơ/hộp số (7E*), 7F*, và 7B* trừ 7B3 (điều hoà). Rào an toàn nằm ở code, hồ sơ không nới được. */
    static boolean unsafeWhileDriving(String h) {
        return h.startsWith("7D") || h.startsWith("7E") || h.startsWith("7F") || (h.startsWith("7B") && !h.equals("7B3"));
    }

    private static int[][] parseRanges(Object v, String where, int maxEach, int maxCount) {
        if (!(v instanceof List) || ((List<?>) v).isEmpty() || ((List<?>) v).size() > maxCount) throw bad(where + " phải là mảng 1.." + maxCount + " khoảng [đầu, cuối]");
        List<?> l = (List<?>) v;
        int[][] out = new int[l.size()][];
        for (int i = 0; i < out.length; i++) {
            Object e = l.get(i);
            if (!(e instanceof List) || ((List<?>) e).size() != 2) throw bad(where + ": mỗi khoảng là [đầu, cuối]");
            Long lo = parseNum(((List<?>) e).get(0)), hi = parseNum(((List<?>) e).get(1));
            if (lo == null || hi == null || lo < 0 || hi > 0xFFFF || lo > hi) throw bad(where + ": khoảng DID sai (0..0xFFFF, đầu ≤ cuối)");
            if (hi - lo + 1 > maxEach) throw bad(where + ": khoảng quá dài (tối đa " + maxEach + " DID)");
            out[i] = new int[]{(int) (long) lo, (int) (long) hi};
        }
        return out;
    }

    private static String[] parseStrList(Object v, String where, boolean hdr, int max) {
        if (!(v instanceof List) || ((List<?>) v).size() > max) throw bad(where + " phải là mảng chuỗi (tối đa " + max + ")");
        List<?> l = (List<?>) v;
        String[] a = new String[l.size()];
        for (int i = 0; i < a.length; i++) {
            if (!(l.get(i) instanceof String)) throw bad(where + ": phần tử phải là chuỗi");
            a[i] = ((String) l.get(i)).toUpperCase(Locale.ROOT);
            if (hdr) { String why = checkHdr(a[i]); if (why != null) throw bad(where + ": " + why); }
        }
        return a;
    }

    private static void numRange(CarProfile p, String key, double lo, double hi) {
        Double v = p.carNum.get(key);
        if (v != null && (v < lo || v > hi)) throw bad("car." + key + " phải trong " + lo + ".." + hi);
    }

    private static void thrRange(CarProfile p, String key, double lo, double hi) {
        Double v = p.thr.get(key);
        if (v != null && (v < lo || v > hi)) throw bad("thresholds." + key + " phải trong " + lo + ".." + hi);
    }

    /** 2.3.24 (T04): mục tuỳ chọn mới – có mặt thì phải hợp lệ, thiếu thì không sao (thừa hưởng/mặc định ở nơi gọi). */
    @SuppressWarnings("unchecked")
    private static void parseExtras(CarProfile p, Map<String, Object> r) {
        numRange(p, "rpm_max", 3000, 15000);
        numRange(p, "rpm_warn", 1000, 15000);
        numRange(p, "redline_rpm", 3000, 12000);
        numRange(p, "engine_l", 0.5, 8.0);
        numRange(p, "ve", 0.4, 1.5);
        Double rm = p.carNum.get("rpm_max"), rw = p.carNum.get("rpm_warn"), rl = p.carNum.get("redline_rpm");
        if (rm != null && rw != null && rw > rm) throw bad("car.rpm_warn không được lớn hơn rpm_max");
        if (rw != null && rl != null && rw > rl) throw bad("car.rpm_warn không được lớn hơn redline_rpm");
        if (rm != null && rl != null && rl > rm) throw bad("car.redline_rpm không được lớn hơn rpm_max");
        for (String k : new String[]{"coolant_warn_c", "coolant_crit_c", "coolant_view_danger_c", "coolant_view_warn_c", "coolant_view_cold_c",
                "atf_min_c", "cold_c"}) thrRange(p, k, -40, 250);
        for (String k : new String[]{"rpm_hi", "rpm_hi_cold", "cold_rpm"}) thrRange(p, k, 500, 15000);
        thrRange(p, "cold_load", 1, 100);
        Double cw = p.thr.get("coolant_warn_c"), cc = p.thr.get("coolant_crit_c");
        if (cw != null && cc != null && cw > cc) throw bad("thresholds.coolant_warn_c không được lớn hơn coolant_crit_c");
        Double vw = p.thr.get("coolant_view_warn_c"), vd = p.thr.get("coolant_view_danger_c");
        if (vw != null && vd != null && vw > vd) throw bad("thresholds.coolant_view_warn_c không được lớn hơn coolant_view_danger_c");

        Object en = r.get("engines");
        if (en != null) {
            p.given.add("engines");
            if (!(en instanceof List) || ((List<Object>) en).size() > 8) throw bad("engines phải là mảng tối đa 8 phần tử");
            List<Object> l = (List<Object>) en;
            p.engNames = new String[l.size()];
            p.engL = new double[l.size()];
            for (int i = 0; i < l.size(); i++) {
                if (!(l.get(i) instanceof Map)) throw bad("engines: mỗi phần tử là object {name, l}");
                Map<String, Object> m = (Map<String, Object>) l.get(i);
                Object nm = m.get("name"), lv = m.get("l");
                if (!(nm instanceof String) || ((String) nm).trim().length() == 0 || ((String) nm).length() > 24) throw bad("engines.name sai");
                if (!(lv instanceof Double) || ((Double) lv) < 0.5 || ((Double) lv) > 8.0) throw bad("engines.l phải trong 0.5..8.0");
                p.engNames[i] = (String) nm;
                p.engL[i] = (Double) lv;
            }
        }

        Object ob = r.get("obdb_groups");
        if (ob != null) {
            p.given.add("obdb_groups");
            if (!(ob instanceof List) || ((List<Object>) ob).size() > 16) throw bad("obdb_groups phải là mảng tối đa 16 phần tử");
            for (Object o : (List<Object>) ob) {
                if (!(o instanceof Map)) throw bad("obdb_groups: mỗi phần tử là object");
                Map<String, Object> m = (Map<String, Object>) o;
                ObGroup g = new ObGroup();
                Long gi = parseNum(m.get("group"));
                if (gi == null || gi < 0 || gi > 9) throw bad("obdb_groups.group phải 0..9");
                g.group = (int) (long) gi;
                if (m.get("hdr") != null) g.hdr = parseStrList(m.get("hdr"), "obdb_groups.hdr", true, 16);
                if (m.get("id_contains") != null) {
                    g.idContains = parseStrList(m.get("id_contains"), "obdb_groups.id_contains", false, 40);
                    for (String s : g.idContains) if (!s.matches("[A-Z0-9_]{1,40}")) throw bad("obdb_groups.id_contains sai '" + s + "'");
                }
                if (m.get("hdr_did") != null) {
                    Object hd = m.get("hdr_did");
                    if (!(hd instanceof List) || ((List<?>) hd).size() > 8) throw bad("obdb_groups.hdr_did phải là mảng [hdr, tiền tố DID]");
                    List<?> hl = (List<?>) hd;
                    g.hdrDid = new String[hl.size()][];
                    for (int i = 0; i < hl.size(); i++) {
                        if (!(hl.get(i) instanceof List) || ((List<?>) hl.get(i)).size() != 2
                                || !(((List<?>) hl.get(i)).get(0) instanceof String) || !(((List<?>) hl.get(i)).get(1) instanceof String)) throw bad("obdb_groups.hdr_did: mỗi phần tử là [hdr, tiền tố DID]");
                        String h = ((String) ((List<?>) hl.get(i)).get(0)).toUpperCase(Locale.ROOT), d = ((String) ((List<?>) hl.get(i)).get(1)).toUpperCase(Locale.ROOT);
                        String why = checkHdr(h);
                        if (why != null) throw bad("obdb_groups.hdr_did: " + why);
                        if (!d.matches("[0-9A-F]{1,4}")) throw bad("obdb_groups.hdr_did: tiền tố DID phải 1..4 ký tự hex");
                        g.hdrDid[i] = new String[]{h, d};
                    }
                }
                p.obGroups.add(g);
            }
        }

        for (String k : new String[]{"safe_while_driving", "didscan_kwp_hdrs"}) {
            Object v = r.get(k);
            if (v == null) continue;
            p.given.add(k);
            String[] a = parseStrList(v, k, true, 8);
            if (k.equals("safe_while_driving")) {
                for (String h : a) if (unsafeWhileDriving(h)) throw bad("safe_while_driving: header " + h + " thuộc hộp an toàn lái xe (ABS/ESC/MDPS/SRS/động cơ/hộp số) – không được quét khi chạy");
            }
            p.lists.put(k, a);
        }
        Object dr = r.get("didscan_ranges");
        if (dr != null) { p.given.add("didscan_ranges"); p.ranges.put("didscan_ranges", parseRanges(dr, "didscan_ranges", 256, 8)); }
        Object ce = r.get("cluster_ext_dids");
        if (ce != null) {
            p.given.add("cluster_ext_dids");
            int[][] rr = parseRanges(ce, "cluster_ext_dids", 512, 1);
            p.ranges.put("cluster_ext_dids", rr);
        }
        Object ss = r.get("signal_status");
        if (ss != null) {
            p.given.add("signal_status");
            if (!(ss instanceof Map)) throw bad("signal_status phải là object {bước: ok|todo}");
            for (Map.Entry<String, Object> e : ((Map<String, Object>) ss).entrySet()) {
                if (e.getKey().startsWith("_")) continue;
                Object v = e.getValue();
                if (!"ok".equals(v) && !"todo".equals(v)) throw bad("signal_status." + e.getKey() + " chỉ nhận ok hoặc todo");
                if (!e.getKey().matches("[a-z0-9_]{1,24}")) throw bad("signal_status: tên bước lạ '" + e.getKey() + "'");
                p.stepStatus.put(e.getKey(), (String) v);
            }
        }
        Object ws = r.get("wizard_scan");
        if (ws != null) {
            p.given.add("wizard_scan");
            if (!(ws instanceof List) || ((List<Object>) ws).size() > 6) throw bad("wizard_scan phải là mảng tối đa 6 hộp");
            List<String[]> rows = new ArrayList<String[]>();
            int total = 0;
            for (Object o : (List<Object>) ws) {
                if (!(o instanceof Map)) throw bad("wizard_scan: mỗi phần tử là object {hdr, ranges}");
                Map<String, Object> m = (Map<String, Object>) o;
                if (!(m.get("hdr") instanceof String)) throw bad("wizard_scan: thiếu hdr");
                String h = ((String) m.get("hdr")).toUpperCase(Locale.ROOT);
                String why = checkHdr(h);
                if (why != null) throw bad("wizard_scan: " + why);
                int[][] rr = parseRanges(m.get("ranges"), "wizard_scan.ranges", 64, 4);
                List<String> row = new ArrayList<String>();
                row.add(h);
                for (int[] x : rr) for (int d = x[0]; d <= x[1]; d++) { row.add(String.format(Locale.ROOT, "%04X", d)); total++; }
                rows.add(row.toArray(new String[0]));
            }
            if (total > 400) throw bad("wizard_scan: tổng số DID vượt 400");
            p.wizScan = rows.toArray(new String[0][]);
        }
    }

    /** Mục tuỳ chọn mới mà hồ sơ này không khai → lấy từ hồ sơ mặc định (giữ hành vi cũ cho bản ghi đè cũ). Hồ sơ khai mảng rỗng = tắt. */
    private void inheritFrom(CarProfile d) {
        if (!given.contains("engines")) { engNames = d.engNames.clone(); engL = d.engL.clone(); }
        if (!given.contains("obdb_groups")) { obGroups.clear(); obGroups.addAll(d.obGroups); }
        if (!given.contains("wizard_scan")) wizScan = d.wizScan;
        if (!given.contains("signal_status")) { stepStatus.clear(); stepStatus.putAll(d.stepStatus); }
        for (String k : new String[]{"wizard_fast", "wizard_m22"}) if (!given.contains(k) && d.plans.containsKey(k)) plans.put(k, d.plans.get(k));
        for (String k : new String[]{"safe_while_driving", "didscan_kwp_hdrs"}) if (!given.contains(k) && d.lists.containsKey(k)) lists.put(k, d.lists.get(k));
        for (String k : new String[]{"didscan_ranges", "cluster_ext_dids"}) if (!given.contains(k) && d.ranges.containsKey(k)) ranges.put(k, d.ranges.get(k));
        if (!reqs.containsKey("hvac") && d.reqs.containsKey("hvac")) reqs.put("hvac", d.reqs.get("hvac"));
    }

    /** 2.3.23 (review): các request/tín hiệu/số liệu mà code dùng – hồ sơ thiếu thì loại cả tệp (tránh mất OBD hay báo sai im lặng). */
    static final String[] REQUIRED_REQS = {"body", "body_bc06", "body_bc05", "lock", "lights_bc09", "sunroof", "lights", "mirror",
            "wiper", "lux", "washer", "cluster", "cluster_b001", "cluster_b003", "engine_e001", "tcu", "mdps"};
    static final String[] REQUIRED_SIGS = {"door_fl", "door_fr", "door_rr", "door_rl", "trunk", "handbrake", "doors_raw",
            "belt_driver", "belt_pass", "hood", "ignition", "brake", "turn_left", "turn_right", "hazard", "pass_occupied", "locked",
            "sunroof", "head_low", "head_high", "head_park", "lights_fb_on", "lights_fb_high", "mirror_motion", "lux", "wiper_front",
            "washer", "fuel_l", "odo_km", "oil_temp", "batt_v", "batt_ign_v", "batt_soc", "intake_temp", "atf_temp", "tcu_gear",
            "selector", "steer_deg"};
    static final String[] REQUIRED_MASKS = {"door_fl", "door_fr", "door_rr", "door_rl", "trunk", "handbrake", "belt_driver",
            "belt_pass", "hood", "ignition", "turn_left", "turn_right", "hazard", "pass_occupied", "locked", "sunroof", "head_low",
            "head_high", "head_park", "lights_fb_on", "lights_fb_high", "wiper_front", "washer"};
    static final String[] REQUIRED_TH = {"oil_warn_c", "oil_crit_c", "oil_sport_hot_c", "oil_moving_warm_c", "oil_moving_hot_c",
            "atf_warn_c", "atf_crit_c", "atf_hot_c", "ltft_warn_pct", "ltft_crit_pct", "lux_dark", "lux_bright", "lux_dark_sustain_ms"};

    private static void checkRequired(CarProfile p) {
        for (String k : REQUIRED_REQS) if (!p.reqs.containsKey(k)) throw bad("Thiếu requests." + k);
        for (String k : REQUIRED_SIGS) if (!p.sigs.containsKey(k)) throw bad("Thiếu signals." + k);
        for (String k : REQUIRED_MASKS) if (p.mask(k) <= 0) throw bad("signals." + k + " thiếu mask");
        if (p.valueMask("mirror_motion", "folding") <= 0 || p.valueMask("mirror_motion", "opening") <= 0)
            throw bad("signals.mirror_motion thiếu values folding/opening");
        for (String k : REQUIRED_TH) if (!p.thr.containsKey(k)) throw bad("Thiếu thresholds." + k);
        double lo = p.thr.get("lux_dark"), hi = p.thr.get("lux_bright");
        if (lo < 0 || lo > 255 || hi < 0 || hi > 255 || lo > hi) throw bad("thresholds lux_dark/lux_bright phải trong 0..255 và dark ≤ bright");
        Double tank = p.carNum.get("tank_l"), k = p.carNum.get("dte_k");
        if (tank == null || tank < 10 || tank > 200) throw bad("car.tank_l phải trong 10..200");
        if (k == null || k < 0.6 || k > 1.6) throw bad("car.dte_k phải trong 0.6..1.6");
        if (p.gear.length == 0) throw bad("Thiếu car.gear_ratios");
        for (String pk : new String[]{"raw_plan", "probe_plan", "journey_plan"}) if (!p.plans.containsKey(pk)) throw bad("Thiếu " + pk);
        for (String lk : new String[]{"raw_stopped_only", "hvac_cmds"}) if (!p.lists.containsKey(lk)) throw bad("Thiếu " + lk);
    }

    private static String str(Map<String, Object> m, String k, boolean required, String def) {
        Object v = m.get(k);
        if (v == null) { if (required) throw bad("Thiếu " + k); return def; }
        if (!(v instanceof String) || (required && ((String) v).trim().length() == 0)) throw bad(k + " phải là chuỗi" + (required ? " không rỗng" : ""));
        return (String) v;
    }

    private static String checkHdr(String h) {
        if (h == null || h.length() != 3) return "header phải đúng 3 ký tự hex";
        for (int i = 0; i < 3; i++) if (Character.digit(h.charAt(i), 16) < 0 || h.charAt(i) > 0x7E) return "header phải là hex";
        return null;
    }

    /** null = hợp lệ. Lệnh: chỉ hex, qua isAllowedCommand, mode 01/03/09/19/21/22 (không AT, không 10, không 3E). needDid → phải là 22xxxx (6) hoặc 21xx (4). */
    private static String checkCmd(String c, boolean needDid) {
        if (c == null || c.length() < 4 || c.length() > 24 || (c.length() % 2) != 0) return "lệnh sai độ dài";
        for (int i = 0; i < c.length(); i++) {
            char ch = c.charAt(i);
            if (ch > 0x7E || Character.digit(ch, 16) < 0) return "lệnh phải là hex (không AT/ký tự lạ)";
        }
        if (!ObdParse.isAllowedCommand(c)) return "lệnh không nằm trong danh sách trắng";
        String mode = c.substring(0, 2).toUpperCase(Locale.ROOT);
        if (!(mode.equals("01") || mode.equals("03") || mode.equals("09") || mode.equals("19") || mode.equals("21") || mode.equals("22"))) return "chỉ cho phép lệnh đọc mode 01/03/09/19/21/22";
        if (needDid && !((mode.equals("22") && c.length() == 6) || (mode.equals("21") && c.length() == 4))) return "lệnh của yêu cầu phải là 22xxxx hoặc 21xx";
        return null;
    }

    @SuppressWarnings("unchecked")
    private static Req parseReq(String name, Map<String, Object> m) {
        Req q = new Req();
        q.name = name;
        Object h = m.get("hdr"), c = m.get("cmd");
        if (!(h instanceof String) || !(c instanceof String)) throw bad("requests." + name + ": thiếu hdr/cmd");
        q.hdr = ((String) h).toUpperCase(Locale.ROOT);
        q.cmd = ((String) c).toUpperCase(Locale.ROOT);
        String why = checkHdr(q.hdr);
        if (why != null) throw bad("requests." + name + ": " + why);
        why = checkCmd(q.cmd, true);
        if (why != null) throw bad("requests." + name + ": " + why);
        q.pos = q.cmd.startsWith("21") ? "61" : "62";
        q.did = q.cmd.substring(2);
        Object pm = m.get("period_ms");
        if (pm != null) {
            if (!(pm instanceof Double) || ((Double) pm) < 500.0 || ((Double) pm) > 3600000.0) throw bad("requests." + name + ": period_ms sai");
            q.periodMs = ((Double) pm).longValue();
        }
        q.periodMovingMs = optPeriod(m, "period_moving_ms", name);
        q.periodNoFixMs = optPeriod(m, "period_nofix_ms", name);
        q.strip = flag(m, "strip_nonhex", name);
        q.prefix = flag(m, "payload_prefix", name);
        q.stopped = flag(m, "stopped_only", name);
        if (q.prefix && !q.pos.equals("62")) throw bad("requests." + name + ": payload_prefix chỉ dùng với lệnh 22");
        return q;
    }

    private static boolean flag(Map<String, Object> m, String k, String where) {
        Object v = m.get(k);
        if (v == null) return false;
        if (!(v instanceof Boolean)) throw bad("requests." + where + "." + k + " phải là true/false");
        return ((Boolean) v).booleanValue();
    }

    /** "0x20" / "20" (thập phân) / số → long; null nếu sai. */
    private static Long parseNum(Object o) {
        if (o instanceof Double) {
            double d = (Double) o;
            if (d != Math.floor(d) || Double.isInfinite(d) || Math.abs(d) > 4294967295.0) return null;
            return Long.valueOf((long) d);
        }
        if (o instanceof String) {
            String s = ((String) o).trim();
            try {
                if (s.startsWith("0x") || s.startsWith("0X")) return Long.valueOf(Long.parseLong(s.substring(2), 16));
                return Long.valueOf(Long.parseLong(s));
            } catch (NumberFormatException e) { return null; }
        }
        return null;
    }

    private static double dbl(Map<String, Object> m, String k, double def, String where) {
        Object v = m.get(k);
        if (v == null) return def;
        if (!(v instanceof Double) || ((Double) v).isNaN() || ((Double) v).isInfinite()) throw bad(where + "." + k + " phải là số");
        return (Double) v;
    }

    @SuppressWarnings("unchecked")
    private static Sig parseSig(String name, Map<String, Object> m, Map<String, Req> reqs) {
        String w = "signals." + name;
        Sig s = new Sig();
        s.name = name;
        Object rq = m.get("req");
        if (!(rq instanceof String) || !reqs.containsKey(rq)) throw bad(w + ": req không tồn tại");
        s.req = (String) rq;
        Long bi = parseNum(m.get("byte"));
        if (bi == null || bi < 0 || bi > 239) throw bad(w + ": byte phải 0..239");
        s.byteIdx = (int) (long) bi;
        Object ln = m.get("len");
        if (ln != null) {
            Long l = parseNum(ln);
            if (l == null || l < 1 || l > 4) throw bad(w + ": len phải 1..4");
            s.len = (int) (long) l;
        }
        if (m.get("mask") != null) {
            Long mk = parseNum(m.get("mask"));
            if (mk == null || mk < 0 || mk > 0xFFFFFFFFL) throw bad(w + ": mask sai");
            s.mask = mk;
        }
        Object ty = m.get("type");
        if (ty != null) {
            if (!(ty instanceof String)) throw bad(w + ": type sai");
            s.type = (String) ty;
        }
        if (!(s.type.equals("bool") || s.type.equals("raw") || s.type.equals("nonzero") || s.type.equals("num") || s.type.equals("enum"))) throw bad(w + ": type không hỗ trợ '" + s.type + "'");
        Object mt = m.get("match");
        if (mt != null) {
            if (!(mt instanceof String) || !(mt.equals("any") || mt.equals("all") || mt.equals("none"))) throw bad(w + ": match phải any/all/none");
            s.match = (String) mt;
        }
        Object sg = m.get("signed");
        if (sg != null) { if (!(sg instanceof Boolean)) throw bad(w + ": signed phải true/false"); s.signed = (Boolean) sg; }
        s.scale = dbl(m, "scale", 1.0, w);
        s.div = dbl(m, "div", 1.0, w);
        if (s.div == 0.0) throw bad(w + ": div không được 0");
        s.offset = dbl(m, "offset", 0.0, w);
        s.min = dbl(m, "min", Double.NaN, w);
        s.max = dbl(m, "max", Double.NaN, w);
        Object ir = m.get("invalid_raw");
        if (ir != null) {
            if (!(ir instanceof List)) throw bad(w + ": invalid_raw phải là mảng");
            List<Object> l = (List<Object>) ir;
            s.invalidRaw = new long[l.size()];
            for (int i = 0; i < s.invalidRaw.length; i++) {
                Long v = parseNum(l.get(i));
                if (v == null) throw bad(w + ": invalid_raw sai");
                s.invalidRaw[i] = v;
            }
        }
        Object ph = m.get("pad_hex");
        if (ph != null) {
            if (!(ph instanceof String) || !((String) ph).matches("[0-9A-Fa-f]{2}")) throw bad(w + ": pad_hex phải 2 ký tự hex");
            s.padHex = ((String) ph).toUpperCase(Locale.ROOT);
            Object pb = m.get("pad_bytes");
            if (!(pb instanceof List) || ((List<Object>) pb).isEmpty()) throw bad(w + ": pad_hex cần pad_bytes");
            List<Object> l = (List<Object>) pb;
            s.padBytes = new int[l.size()];
            for (int i = 0; i < s.padBytes.length; i++) {
                Long v = parseNum(l.get(i));
                if (v == null || v < 0 || v > 239) throw bad(w + ": pad_bytes sai");
                s.padBytes[i] = (int) (long) v;
            }
        }
        Object vs = m.get("values");
        if (vs != null) {
            if (!(vs instanceof Map)) throw bad(w + ": values phải là object");
            for (Map.Entry<String, Object> e : ((Map<String, Object>) vs).entrySet()) {
                if (s.type.equals("enum")) {
                    if (!(e.getValue() instanceof String)) throw bad(w + ": values phải là chuỗi");
                    try { Long.parseLong(e.getKey()); } catch (NumberFormatException x) { throw bad(w + ": khoá values phải là số thập phân"); }
                    s.values.put(e.getKey(), (String) e.getValue());
                } else {
                    Long v = parseNum(e.getValue());
                    if (v == null || v < 0) throw bad(w + ": values." + e.getKey() + " sai");
                    s.values.put(e.getKey(), String.valueOf(v));
                }
            }
        }
        Object df = m.get("default");
        if (df != null) { if (!(df instanceof String)) throw bad(w + ": default phải là chuỗi"); s.def = (String) df; }
        Object ob = m.get("obdb");
        if (ob != null) { if (!(ob instanceof String)) throw bad(w + ": obdb phải là chuỗi"); s.obdb = (String) ob; }
        return s;
    }

    // ---------------- thông tin ----------------
    public String id() { return id; }
    public String version() { return version; }
    public String name() { return name; }

    // ---------------- yêu cầu ----------------
    /** Header ("770"…) hoặc "" nếu hồ sơ không có yêu cầu này. */
    public String hdr(String req) { Req q = reqs.get(req); return q == null ? "" : q.hdr; }
    public String cmd(String req) { Req q = reqs.get(req); return q == null ? "" : q.cmd; }
    /** DID = cmd.substring(2). */
    public String did(String req) { Req q = reqs.get(req); return q == null ? "" : q.did; }
    public long periodMs(String req, long def) { Req q = reqs.get(req); return q == null || q.periodMs < 0 ? def : q.periodMs; }

    /** Nhịp theo trạng thái: kind = "moving" (period_moving_ms) | "nofix" (period_nofix_ms); thiếu → def. */
    public long periodMs(String req, String kind, long def) {
        Req q = reqs.get(req);
        if (q == null) return def;
        long v = "moving".equals(kind) ? q.periodMovingMs : "nofix".equals(kind) ? q.periodNoFixMs : -1;
        return v < 0 ? def : v;
    }
    /** Tên + dung tích (L) các tuỳ chọn động cơ; chỉ mục 0 là mặc định. Rỗng nếu hồ sơ không khai. */
    public String[] engineNames() { return engNames.clone(); }
    public double[] engineL() { return engL.clone(); }
    /** Khoảng DID [[đầu, cuối]…] ("didscan_ranges" | "cluster_ext_dids"); không có → mảng rỗng. */
    public int[][] ranges(String key) {
        int[][] r = ranges.get(key);
        if (r == null) return new int[0][];
        int[][] c = new int[r.length][];
        for (int i = 0; i < r.length; i++) c[i] = r[i].clone();
        return c;
    }
    /** wizard_scan: mỗi hàng {header, DID 4 hex…}. */
    public String[][] wizardScan() {
        String[][] c = new String[wizScan.length][];
        for (int i = 0; i < c.length; i++) c[i] = wizScan[i].clone();
        return c;
    }
    /**
     * Nhóm màn OBDb của một tín hiệu theo "obdb_groups" (nhóm khai trước thắng). idU/hdrU/didU đã in hoa.
     * Không nhóm nào khớp (hoặc hồ sơ không khai) → def.
     */
    public int obdbGroup(String idU, String hdrU, String didU, int def) {
        String id = idU == null ? "" : idU, hdr = hdrU == null ? "" : hdrU, did = didU == null ? "" : didU;
        for (ObGroup g : obGroups) {
            for (String h : g.hdr) if (h.equals(hdr)) return g.group;
            for (String[] hd : g.hdrDid) if (hd[0].equals(hdr) && did.startsWith(hd[1])) return g.group;
            for (String c : g.idContains) if (id.contains(c)) return g.group;
        }
        return def;
    }
    /** Header nằm trong raw_stopped_only (không phân biệt hoa/thường). */
    public boolean stoppedOnlyHdr(String hdr) {
        if (hdr == null) return false;
        String[] a = lists.get("raw_stopped_only");
        if (a == null) return false;
        for (String h : a) if (h.equalsIgnoreCase(hdr)) return true;
        return false;
    }
    public String reqOf(String sig) { Sig s = sigs.get(sig); return s == null ? "" : s.req; }

    // ---------------- giải mã ----------------
    private static int hexAscii(char c) {
        if (c >= '0' && c <= '9') return c - '0';
        if (c >= 'A' && c <= 'F') return c - 'A' + 10;
        if (c >= 'a' && c <= 'f') return c - 'a' + 10;
        return -1;
    }

    /** Payload (sau pos+DID, đã strip nếu yêu cầu) ở chế độ thường; null nếu thiếu. */
    private static String payloadOf(Req q, String resp) {
        if (resp == null) return null;
        String n = ObdParse.normalizeResp(resp);
        int i = n.indexOf(q.pos + q.did);
        if (i < 0) return null;
        String pl = n.substring(i + q.pos.length() + q.did.length());
        if (q.strip) pl = pl.replaceAll("[^0-9A-Fa-f]", "");
        return pl;
    }

    /** Đọc giá trị gốc (len byte big-endian); MISSING nếu thiếu. Chế độ legacy có thể trả số âm (như Integer.parseInt("-5")). */
    private long rd(Sig s, String resp) {
        Req q = reqs.get(s.req);
        if (q == null || resp == null) return MISSING;
        long v;
        if (q.prefix) {
            String header = q.pos + q.did;
            long acc = 0;
            for (int k = 0; k < s.len; k++) {
                int pos = 6 + (s.byteIdx + k) * 2;
                if (resp.length() < pos + 2) return MISSING;
                if (!resp.regionMatches(true, 0, header, 0, 6)) return MISSING;
                int hi = hexAscii(resp.charAt(pos)), lo = hexAscii(resp.charAt(pos + 1));
                if (hi < 0 || lo < 0) return MISSING;
                acc = (acc << 8) | ((hi << 4) | lo);
            }
            v = acc;
        } else {
            String pl = payloadOf(q, resp);
            if (pl == null) return MISSING;
            int a = s.byteIdx * 2, b = (s.byteIdx + s.len) * 2;
            if (pl.length() < b) return MISSING;
            if (s.padHex != null) {     // đọc chặt theo Character.digit (như parseClusterFuelL cũ)
                long acc = 0;
                for (int k = 0; k < s.len; k++) {
                    int hi = Character.digit(pl.charAt(a + k * 2), 16), lo = Character.digit(pl.charAt(a + k * 2 + 1), 16);
                    if (hi < 0 || lo < 0) return MISSING;
                    acc = (acc << 8) | ((hi << 4) | lo);
                }
                v = acc;
            } else {
                try { v = Long.parseLong(pl.substring(a, b), 16); } catch (NumberFormatException e) { return MISSING; }
            }
        }
        if (s.signed) {
            int bits = s.len * 8;
            v = (v << (64 - bits)) >> (64 - bits);
        }
        return v;
    }

    /** Phản hồi có chứa DID và đủ dài tới hết byte cuối của tín hiệu (không kiểm hex) – dùng cho điều kiện độ dài như code cũ. */
    public boolean present(String sig, String resp) {
        Sig s = sigs.get(sig);
        if (s == null || resp == null) return false;
        Req q = reqs.get(s.req);
        if (q == null) return false;
        if (q.prefix) return resp.length() >= 6 + (s.byteIdx + s.len) * 2;
        String pl = payloadOf(q, resp);
        return pl != null && pl.length() >= (s.byteIdx + s.len) * 2;
    }

    /** Byte/word thô; null = thiếu / âm / ngoài min..max. */
    public Integer raw(String sig, String resp) {
        Sig s = sigs.get(sig);
        if (s == null) return null;
        long v = rd(s, resp);
        if (v == MISSING || (v < 0 && !s.signed)) return null;
        if (!Double.isNaN(s.min) && v < s.min) return null;
        if (!Double.isNaN(s.max) && v > s.max) return null;
        return Integer.valueOf((int) v);
    }

    /** Như raw nhưng trả đúng giá trị legacy của ObdParse.byteAt: −1 khi thiếu, giữ nguyên số âm do parseInt("-X") và KHÔNG kiểm min/max. */
    public int rawLegacy(String sig, String resp) {
        Sig s = sigs.get(sig);
        if (s == null) return -1;
        long v = rd(s, resp);
        return v == MISSING ? -1 : (int) v;
    }

    /** bool: thiếu → null. */
    public Boolean bool(String sig, String resp) {
        Sig s = sigs.get(sig);
        if (s == null) return null;
        long v = rd(s, resp);
        if (v == MISSING || (v < 0 && !s.signed)) return null;
        if (s.type.equals("nonzero")) return v > 0;
        if (s.mask < 0) return v != 0;
        long x = v & s.mask;
        if (s.match.equals("all")) return x == s.mask;
        if (s.match.equals("none")) return x == 0;
        return x != 0;
    }

    /** v = raw * scale / div + offset; NaN = thiếu / invalid_raw / đệm / ngoài min..max. */
    public double num(String sig, String resp) {
        Sig s = sigs.get(sig);
        if (s == null) return Double.NaN;
        long v = rd(s, resp);
        if (v == MISSING || (v < 0 && !s.signed)) return Double.NaN;
        for (long ir : s.invalidRaw) if (ir == v) return Double.NaN;
        if (s.padHex != null) {
            String pl = payloadOf(reqs.get(s.req), resp);
            if (pl != null && padBad(s, pl, v)) return Double.NaN;
        }
        double d = (double) v * s.scale / s.div + s.offset;
        if (!Double.isNaN(s.min) && d < s.min) return Double.NaN;
        if (!Double.isNaN(s.max) && d > s.max) return Double.NaN;
        return d;
    }

    private static boolean padBad(Sig s, String pl, long raw) {
        char c0 = s.padHex.charAt(0), c1 = s.padHex.charAt(1);
        int present = 0;
        boolean allEq = true;
        for (int k : s.padBytes) {
            if (pl.length() >= (k + 1) * 2) {
                present++;
                if (pl.charAt(k * 2) != c0 || pl.charAt(k * 2 + 1) != c1) allEq = false;
            }
        }
        if (present == s.padBytes.length && allEq) return true;                       // (a) mọi byte đệm có mặt và đều = pad
        if (raw == 0 && pl.length() >= (s.padBytes[0] + 1) * 2 && allEq) return true;   // (b) raw 0, mọi byte đệm CÓ MẶT đều = pad
        return false;
    }

    /** enum: khoá = số thập phân của raw; không khớp/thiếu → "default". */
    public String enumStr(String sig, String resp) {
        Sig s = sigs.get(sig);
        if (s == null) return "";
        long v = rd(s, resp);
        if (v == MISSING) return s.def;
        String r = s.values.get(Long.toString(v));
        return r == null ? s.def : r;
    }

    public int byteIdx(String sig) { Sig s = sigs.get(sig); return s == null ? -1 : s.byteIdx; }
    /** Số byte của tín hiệu (len), 0 nếu không có. */
    public int len(String sig) { Sig s = sigs.get(sig); return s == null ? 0 : s.len; }
    /** Mask của tín hiệu (0 nếu không có / không khai mask). */
    public int mask(String sig) { Sig s = sigs.get(sig); return s == null || s.mask < 0 ? 0 : (int) s.mask; }
    /** Mask giá trị có tên (vd mirror_motion "folding" = 0x40); 0 nếu không có. */
    public int valueMask(String sig, String name) {
        Sig s = sigs.get(sig);
        if (s == null) return 0;
        String v = s.values.get(name);
        if (v == null) return 0;
        try { return (int) Long.parseLong(v); } catch (NumberFormatException e) { return 0; }
    }

    // ---------------- OBDb ----------------
    /** Id tín hiệu OBDb đầu tiên của tên chung; không có → "" (map.get("") = null, an toàn). */
    public String ob(String generic) { String[] a = obdb.get(generic); return a == null || a.length == 0 ? "" : a[0]; }
    public String[] obAll(String generic) { String[] a = obdb.get(generic); return a == null ? new String[0] : a.clone(); }

    // ---------------- số liệu xe & ngưỡng ----------------
    public double car(String key, double def) { Double d = carNum.get(key); return d == null ? def : d; }
    public double[] gearRatios() { return gear.clone(); }
    public double th(String key, double def) { Double d = thr.get(key); return d == null ? def : d; }

    // ---------------- kế hoạch đọc thô ----------------
    /** "raw_plan" | "probe_plan" | "journey_plan" (bản sao); không có → mảng rỗng. */
    public String[][] plan(String key) {
        String[][] p = plans.get(key);
        if (p == null) return new String[0][];
        String[][] c = new String[p.length][];
        for (int i = 0; i < p.length; i++) c[i] = p[i].clone();
        return c;
    }
    /** "raw_stopped_only" | "hvac_cmds" | "safe_while_driving" | "didscan_kwp_hdrs" (bản sao); không có → mảng rỗng. */
    /** 2.3.43: "ok" / "todo" / "" (hồ sơ không khai bước này). */
    public String stepStatus(String step) { String v = stepStatus.get(step); return v == null ? "" : v; }
    public String[] list(String key) { String[] a = lists.get(key); return a == null ? new String[0] : a.clone(); }

    @Override public String toString() { return "CarProfile[" + id + " v" + version + "]"; }
}

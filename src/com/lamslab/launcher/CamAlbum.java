package com.lamslab.launcher;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Chế độ Album của cam 70mai để xem lại / tải video khi xe đỗ. Java thuần, test được.
 * - enter(): kiểm getworkstate trước → gửi setaccessalbum (ưu tiên giá trị đã nhớ cam_album_on, mặc định 1) → kiểm sau;
 *   nếu running vẫn "1" và HTTP vẫn 403 thì thử giá trị ngược lại (0), lưu giá trị vào được vào prefs "cam_album_on".
 * - list(): trong Album, thử (a) getfilecount + getfilelist phân trang (≤50/trang, tối đa ~500 mới nhất, type 0,1,8,6),
 *   (b) dự phòng HTTP thư mục như CamFiles.list(). Mọi đường dẫn lọc qua CamFiles.allowed().
 * - exit(): gửi giá trị ngược lại → chờ 2 s → kiểm getworkstate running=="1"; chưa thì thử lại 2 lần cách 3 s;
 *   vẫn chưa → trả lỗi "Cam chưa ghi lại – kiểm cam".
 */
public final class CamAlbum {
    private CamAlbum() {}

    static final String PREF_ALBUM_ON = "cam_album_on";
    static final double SPEED_LIMIT_KMH = 3.0;
    static final long IDLE_MS = 5 * 60 * 1000L;
    static final long MAX_MS = 15 * 60 * 1000L;
    static final long SETTLE_MS = 400L;
    static final long EXIT_WAIT_MS = 2000L;
    static final long EXIT_RETRY_WAIT_MS = 3000L;
    static final int EXIT_RETRIES = 2;
    static final int PAGE_SIZE = 50;
    static final int MAX_FILES = 500;
    static final int[] VIDEO_TYPES = {0, 1, 8, 6};

    static final String MSG_PARK_ONLY = "Chỉ xem lại khi xe đỗ";
    static final String MSG_BANNER = "● Cam đang tạm ngừng ghi – thoát để ghi lại";
    static final String MSG_NOT_RECORDING = "Cam chưa ghi lại – kiểm cam";

    private static final Pattern SD_PARTS = Pattern.compile("^/{1,3}mnt/sd/(Normal|Event|Parking)/(Front|Back|Rear)/([^/]+)$");

    public interface Sleeper {
        void sleep(long ms) throws InterruptedException;
    }

    public interface PrefStore {
        String get();
        void set(String value);
    }

    static final Sleeper REAL_SLEEPER = new Sleeper() {
        public void sleep(long ms) throws InterruptedException { Thread.sleep(ms); }
    };

    public static final class WorkState {
        public final String resultCode;
        public final String workmode;
        public final String running;
        public final int httpCode;

        public WorkState(int httpCode, String resultCode, String workmode, String running) {
            this.httpCode = httpCode;
            this.resultCode = resultCode == null ? "" : resultCode;
            this.workmode = workmode == null ? "" : workmode;
            this.running = running == null ? "" : running;
        }

        public boolean known() { return running.length() > 0 || workmode.length() > 0; }
        public boolean isRecording() { return isResumed(this); }

        public Map<String, Object> toMap() {
            Map<String, Object> m = new LinkedHashMap<String, Object>();
            m.put("workmode", workmode);
            m.put("running", running);
            return m;
        }
    }

    public static final class EnterResult {
        public boolean entered;
        public int enableUsed = 1;
        public WorkState before = new WorkState(0, "", "", "");
        public WorkState after = new WorkState(0, "", "", "");
        public int httpCode;
        public long ms;
        public String result = "";
        public String error = "";

        public Map<String, Object> toEvent() {
            Map<String, Object> m = new LinkedHashMap<String, Object>();
            m.put("step", "enter");
            m.put("enable_used", enableUsed);
            m.put("before", before.toMap());
            m.put("after", after.toMap());
            m.put("http_code", httpCode);
            m.put("ms", ms);
            m.put("result", result);
            return m;
        }
    }

    public static final class ListResult {
        public final CamFiles.Listing listing = new CamFiles.Listing();
        public String listVia = "none";   // api | http | none
        public final Map<Integer, Integer> counts = new LinkedHashMap<Integer, Integer>();
        public int httpCode;
        public long ms;
        public String result = "";

        public Map<String, Object> toEvent() {
            Map<String, Object> m = new LinkedHashMap<String, Object>();
            m.put("step", "list");
            m.put("http_code", httpCode);
            m.put("list_via", listVia);
            Map<String, Object> cm = new LinkedHashMap<String, Object>();
            for (Map.Entry<Integer, Integer> e : counts.entrySet()) cm.put(String.valueOf(e.getKey()), e.getValue());
            m.put("counts", cm);
            m.put("found", listing.clips.size());
            m.put("ms", ms);
            m.put("result", result);
            return m;
        }
    }

    public static final class ExitResult {
        public boolean resumed;
        public int enableUsed;
        public int tries;
        public WorkState before = new WorkState(0, "", "", "");
        public WorkState after = new WorkState(0, "", "", "");
        public int httpCode;
        public long ms;
        public String reason = "";
        public String result = "";
        public String error = "";

        public Map<String, Object> toEvent() {
            Map<String, Object> m = new LinkedHashMap<String, Object>();
            m.put("step", "exit");
            m.put("enable_used", enableUsed);
            m.put("before", before.toMap());
            m.put("after", after.toMap());
            m.put("http_code", httpCode);
            m.put("tries", tries);
            if (reason != null && reason.length() > 0) m.put("reason", reason);
            m.put("ms", ms);
            m.put("result", result);
            return m;
        }
    }

    // ---------------- hàm thuần (dễ kiểm thử) ----------------

    /** Phân tích JSON trả về từ getworkstate.cgi. */
    public static WorkState parseWorkState(int httpCode, String body) {
        if (body == null) return new WorkState(httpCode, "", "", "");
        return new WorkState(httpCode, CamApi.field(body, "ResultCode"), CamApi.field(body, "workmode"), CamApi.field(body, "running"));
    }

    /** Quyết định cam đã ghi hình lại hay chưa từ getworkstate. */
    public static boolean isResumed(WorkState ws) {
        if (ws == null) return false;
        if (ws.resultCode.length() > 0 && !"0".equals(ws.resultCode)) return false;
        return "1".equals(ws.running);
    }

    /** Giá trị enable ưu tiên để vào Album: dùng lại prefs "cam_album_on" nếu là "0", mặc định 1. */
    public static int preferredEnable(String savedPref) {
        return "0".equals(savedPref) ? 0 : 1;
    }

    /** Giá trị enable ngược lại để thoát Album (hoặc thử chiều còn lại). */
    public static int oppositeEnable(int enable) {
        return enable == 1 ? 0 : 1;
    }

    /** Quyết định có cần thử giá trị enable ngược lại hay không sau lần gửi đầu tiên. */
    public static boolean shouldTryAlternate(WorkState after, int probeHttpCode, String setResultCode) {
        if ("-6677".equals(setResultCode) || "-4444".equals(setResultCode)) return false;   // lỗi ghép đôi/ký: đổi 0↔1 không giải quyết
        if (after != null && "0".equals(after.running)) return false;                      // cam đã ngừng ghi = đã vào Album
        if (probeHttpCode == 200) return false;                                            // HTTP thư mục đã mở = đã vào Album
        return probeHttpCode == 403 && (after == null || !after.known() || "1".equals(after.running));
    }

    /** Kiểm tốc độ xe: ≥3 km/h thì không được vào/ở trong Album. */
    public static boolean isBlockedBySpeed(double speedKmh) {
        return !Double.isNaN(speedKmh) && speedKmh >= SPEED_LIMIT_KMH;
    }

    /**
     * Quyết định tự thoát Album theo trạng thái hiện tại.
     * Trả lý do ("speed" | "max_timeout" | "idle_timeout") hoặc null nếu vẫn ở lại Album.
     */
    public static String autoExitReason(boolean inAlbum, double speedKmh, long nowMs, long enteredAtMs, long lastTouchMs, boolean downloading) {
        if (!inAlbum) return null;
        if (isBlockedBySpeed(speedKmh)) return "speed";
        if (enteredAtMs > 0 && nowMs - enteredAtMs >= MAX_MS) return "max_timeout";
        if (!downloading && lastTouchMs > 0 && nowMs - lastTouchMs >= IDLE_MS) return "idle_timeout";
        return null;
    }

    /** Phân tích JSON của getfilecount.cgi → bản đồ {type -> count}. */
    @SuppressWarnings("unchecked")
    public static Map<Integer, Integer> parseFileCount(String body) {
        Map<Integer, Integer> out = new LinkedHashMap<Integer, Integer>();
        Object root = safeJson(body);
        if (root == null) return out;
        List<Object> arr = findArray(root, "Result", "filecount", "list");
        if (arr == null) return out;
        for (Object item : arr) {
            if (!(item instanceof Map)) continue;
            Map<String, Object> m = (Map<String, Object>) item;
            Integer t = toInt(m.get("type"));
            Integer c = toInt(m.get("count"));
            if (t != null && c != null && c >= 0) out.put(t, c);
        }
        return out;
    }

    /** Đếm số mục thô trong 1 trang getfilelist.cgi (để biết còn trang tiếp hay không). */
    public static int countRawItems(String body) {
        Object root = safeJson(body);
        if (root == null) return 0;
        List<Object> arr = findArray(root, "Result", "filelist", "list", "files");
        return arr == null ? 0 : arr.size();
    }

    /**
     * Phân tích JSON của getfilelist.cgi → danh sách CamFiles.Clip hợp lệ.
     * Mọi đường dẫn đều phải vượt qua CamFiles.allowed() (chỉ /mnt/sd/Normal|Event|Parking/Front|Back|Rear/...MP4).
     */
    @SuppressWarnings("unchecked")
    public static List<CamFiles.Clip> parseFileList(String body, int fallbackType) {
        List<CamFiles.Clip> out = new ArrayList<CamFiles.Clip>();
        Object root = safeJson(body);
        if (root == null) return out;
        List<Object> arr = findArray(root, "Result", "filelist", "list", "files");
        if (arr == null) return out;
        Set<String> seen = new HashSet<String>();
        for (Object item : arr) {
            if (!(item instanceof Map)) continue;
            Map<String, Object> m = (Map<String, Object>) item;
            String path = toStr(m.get("path"));
            String name = toStr(m.get("name"));
            if (name.length() == 0) name = toStr(m.get("file"));
            Integer typeObj = toInt(m.get("type"));
            int type = typeObj != null ? typeObj : fallbackType;
            CamFiles.Clip c = toClip(path, name, type);
            if (c != null && seen.add(c.path())) out.add(c);
        }
        return out;
    }

    /** Chia hạn mức tổng maxTotal (vd 500) cho các loại video để không bị 1 loại chiếm hết. */
    public static Map<Integer, Integer> allocateLimits(Map<Integer, Integer> counts, int[] types, int maxTotal) {
        Map<Integer, Integer> alloc = new LinkedHashMap<Integer, Integer>();
        if (maxTotal <= 0 || types == null) return alloc;
        int remain = maxTotal;
        List<Integer> active = new ArrayList<Integer>();
        for (int t : types) {
            Integer c = counts == null ? null : counts.get(t);
            if (c != null && c > 0) {
                alloc.put(t, 0);
                active.add(t);
            }
        }
        while (remain > 0 && !active.isEmpty()) {
            int share = Math.max(1, remain / active.size());
            List<Integer> next = new ArrayList<Integer>();
            for (int t : active) {
                if (remain <= 0) break;
                int have = alloc.get(t);
                int need = counts.get(t) - have;
                int give = Math.min(remain, Math.min(share, need));
                alloc.put(t, have + give);
                remain -= give;
                if (have + give < counts.get(t)) next.add(t);
            }
            active = next;
        }
        return alloc;
    }

    static CamFiles.Clip toClip(String rawPath, String rawName, int type) {
        String p = rawPath == null ? "" : rawPath.trim();
        String n = rawName == null ? "" : rawName.trim();
        String full = "";
        if (p.length() > 0) {
            String lo = p.toLowerCase(Locale.US);
            if (lo.endsWith(".mp4")) full = p;
            else if (n.length() > 0) full = (p.endsWith("/") ? p : p + "/") + n;
        } else if (n.length() > 0) {
            String kind = kindFor(type, n);
            String side = sideFor(type, n);
            full = CamFiles.SD + kind + "/" + side + "/" + n;
        }
        if (full.length() == 0 || !CamFiles.allowed(full)) return null;
        Matcher m = SD_PARTS.matcher(full);
        if (!m.matches()) return null;
        return CamFiles.clip(m.group(1), m.group(2), m.group(3));
    }

    private static String kindFor(int type, String name) {
        if (type == 1 || type == 6) return "Event";
        if (name.startsWith("EV")) return "Event";
        if (name.startsWith("PA")) return "Parking";
        return "Normal";
    }

    private static String sideFor(int type, String name) {
        if (type == 6 || type == 8) return "Back";
        if (type == 0 || type == 1) return "Front";
        String up = name.toUpperCase(Locale.US);
        if (up.endsWith("B.MP4")) return "Back";
        if (up.endsWith("R.MP4")) return "Rear";
        return "Front";
    }

    private static Object safeJson(String body) {
        if (body == null) return null;
        String s = body.replace("\0", "").trim();
        if (s.length() == 0) return null;
        try { return MiniJson.parse(s); } catch (RuntimeException ignored) { }
        int a = s.indexOf('{'), b = s.lastIndexOf('}');
        if (a >= 0 && b > a) {
            try { return MiniJson.parse(s.substring(a, b + 1)); } catch (RuntimeException ignored) { }
        }
        return null;
    }

    @SuppressWarnings("unchecked")
    private static List<Object> findArray(Object root, String... keys) {
        if (root instanceof List) return (List<Object>) root;
        if (!(root instanceof Map)) return null;
        Map<String, Object> m = (Map<String, Object>) root;
        for (String k : keys) {
            Object v = m.get(k);
            if (v instanceof List) return (List<Object>) v;
            if (v instanceof Map) {
                List<Object> nested = findArray(v, keys);
                if (nested != null) return nested;
            }
        }
        return null;
    }

    private static Integer toInt(Object v) {
        if (v instanceof Number) return ((Number) v).intValue();
        if (v instanceof String) {
            try { return Integer.parseInt(((String) v).trim()); } catch (NumberFormatException ignored) { }
        }
        return null;
    }

    private static String toStr(Object v) {
        return v == null ? "" : String.valueOf(v).trim();
    }

    // ---------------- gọi mạng tới camera ----------------

    static WorkState readWorkState(CamRtsp.Net net, String host) {
        try {
            CamApi.HttpRes r = CamApi.getRes(net, host, CamApi.WORKSTATE, true);
            return parseWorkState(r.code, r.body);
        } catch (IOException e) {
            return new WorkState(0, "", "", "");
        }
    }

    private static int probeHttpDir(CamRtsp.Net net, String host) {
        try {
            CamFiles.Res r = CamFiles.open(net, host, "GET", CamFiles.SD + "Normal/Front/", 0, -1);
            try { return r.code; } finally { r.close(); }
        } catch (IOException e) {
            return 0;
        }
    }

    private static String albumCmd(int enable) {
        return enable == 1 ? CamApi.ALBUM_ON : CamApi.ALBUM_OFF;
    }

    public static EnterResult enter(CamRtsp.Net net, String host, String savedPref, PrefStore store) {
        return enter(net, host, savedPref, store, REAL_SLEEPER);
    }

    public static EnterResult enter(CamRtsp.Net net, String host, String savedPref, PrefStore store, Sleeper sleeper) {
        Sleeper sl = sleeper != null ? sleeper : REAL_SLEEPER;
        EnterResult er = new EnterResult();
        long t0 = System.currentTimeMillis();
        try {
            er.before = readWorkState(net, host);
            int first = preferredEnable(savedPref);
            er.enableUsed = first;
            CamApi.HttpRes r1 = CamApi.getRes(net, host, albumCmd(first), true);
            er.httpCode = r1.code;
            String code1 = CamApi.field(r1.body, "ResultCode");
            try { sl.sleep(SETTLE_MS); } catch (InterruptedException ignored) { }
            er.after = readWorkState(net, host);

            int probe = 0;
            if (!"0".equals(er.after.running)) probe = probeHttpDir(net, host);

            if (shouldTryAlternate(er.after, probe, code1)) {
                int alt = oppositeEnable(first);
                er.enableUsed = alt;
                CamApi.HttpRes r2 = CamApi.getRes(net, host, albumCmd(alt), true);
                er.httpCode = r2.code;
                String code2 = CamApi.field(r2.body, "ResultCode");
                try { sl.sleep(SETTLE_MS); } catch (InterruptedException ignored) { }
                er.after = readWorkState(net, host);
                int probe2 = "0".equals(er.after.running) ? 200 : probeHttpDir(net, host);
                if ("0".equals(er.after.running) || probe2 == 200 || ("0".equals(code2) && !er.after.known() && probe2 != 403)) {
                    er.entered = true;
                    er.result = "ok_alt";
                } else {
                    er.httpCode = probe2 > 0 ? probe2 : r2.code;
                    er.result = probe2 == 403 ? "err_403" : "err_enter";
                    er.error = "Cam không vào được chế độ Album (" + er.result + ")";
                }
            } else if ("-6677".equals(code1) || "-4444".equals(code1)) {
                er.result = "err_auth_" + code1;
                er.error = "Cam đòi ghép đôi (" + code1 + ")";
            } else if ("0".equals(er.after.running) || probe == 200 || ("0".equals(code1) && !er.after.known() && probe != 403)) {
                er.entered = true;
                er.result = "ok";
            } else {
                er.httpCode = probe > 0 ? probe : r1.code;
                er.result = probe == 403 ? "err_403" : "err_enter";
                er.error = "Cam không vào được chế độ Album";
            }
            if (er.entered && store != null) store.set(String.valueOf(er.enableUsed));
        } catch (IOException e) {
            er.result = "err_io";
            er.error = e.getMessage() == null ? "lỗi mạng" : e.getMessage();
        } finally {
            er.ms = Math.max(0, System.currentTimeMillis() - t0);
        }
        return er;
    }

    /**
     * Liệt kê video trong Album:
     * (a) getfilecount + getfilelist phân trang (≤50/trang, tối đa ~500 file mới nhất, type 0,1,8,6)
     * (b) dự phòng HTTP thư mục như CamFiles.list().
     */
    public static ListResult list(CamRtsp.Net net, String host) {
        ListResult lr = new ListResult();
        long t0 = System.currentTimeMillis();
        try {
            // (a) API getfilecount + getfilelist
            Map<Integer, Integer> rawCounts = new LinkedHashMap<Integer, Integer>();
            try {
                CamApi.HttpRes rc = CamApi.getRes(net, host, CamApi.FILE_COUNT, true);
                lr.httpCode = rc.code;
                rawCounts = parseFileCount(rc.body);
                lr.counts.putAll(rawCounts);
            } catch (IOException ignored) { }

            Map<Integer, Integer> limits;
            if (!rawCounts.isEmpty()) {
                limits = allocateLimits(rawCounts, VIDEO_TYPES, MAX_FILES);
            } else {
                limits = new LinkedHashMap<Integer, Integer>();
                for (int t : VIDEO_TYPES) limits.put(t, PAGE_SIZE);
            }

            Set<String> seen = new HashSet<String>();
            int totalAdded = 0;
            for (Map.Entry<Integer, Integer> entry : limits.entrySet()) {
                int type = entry.getKey();
                int limit = entry.getValue();
                if (limit <= 0 || totalAdded >= MAX_FILES) continue;
                int start = 0;
                int typeAdded = 0;
                while (start < limit && totalAdded < MAX_FILES) {
                    int pageLen = Math.min(PAGE_SIZE, Math.min(limit - start, MAX_FILES - totalAdded));
                    int end = start + pageLen - 1;
                    String path = CamApi.FILE_LIST + start + "&-end=" + end + "&-type=" + type;
                    CamApi.HttpRes rf;
                    try {
                        rf = CamApi.getRes(net, host, path, true);
                    } catch (IOException e) {
                        break;
                    }
                    if (rf.code != 0) lr.httpCode = rf.code;
                    if (rf.code == 403) break;
                    int rawN = countRawItems(rf.body);
                    List<CamFiles.Clip> page = parseFileList(rf.body, type);
                    for (CamFiles.Clip c : page) {
                        if (seen.add(c.path())) {
                            lr.listing.clips.add(c);
                            totalAdded++;
                            typeAdded++;
                        }
                    }
                    if (rawN <= 0) break;
                    start += rawN;
                    if (rawN < pageLen - 1) break;   // đã tới trang cuối
                }
                if (rawCounts.isEmpty() && typeAdded > 0) lr.counts.put(type, typeAdded);
            }

            if (!lr.listing.clips.isEmpty()) {
                Collections.sort(lr.listing.clips, CamFiles.NEWEST);
                lr.listing.how = "api";
                lr.listVia = "api";
                lr.result = "ok";
                return lr;
            }

            // (b) Dự phòng HTTP thư mục (CamFiles.list)
            CamFiles.Listing httpL = CamFiles.list(net, host);
            lr.listing.clips.addAll(httpL.clips);
            lr.listing.how = httpL.how;
            lr.listing.log = httpL.log;
            lr.listing.prefix = httpL.prefix;
            if (!lr.listing.clips.isEmpty()) {
                lr.listVia = "http".equals(httpL.how) ? "http" : httpL.how;
                lr.httpCode = 200;
                lr.result = "ok";
            } else {
                lr.listVia = "none";
                lr.result = "empty";
            }
        } finally {
            lr.ms = Math.max(0, System.currentTimeMillis() - t0);
        }
        return lr;
    }

    public static ExitResult exit(CamRtsp.Net net, String host, int enterEnable, String reason) {
        return exit(net, host, enterEnable, reason, REAL_SLEEPER);
    }

    /**
     * Thoát Album: gửi giá trị ngược lại → chờ 2 s → kiểm getworkstate running=="1";
     * chưa thì thử lại 2 lần (cách 3 s); vẫn chưa → trả lỗi để UI báo to "Cam chưa ghi lại – kiểm cam".
     */
    public static ExitResult exit(CamRtsp.Net net, String host, int enterEnable, String reason, Sleeper sleeper) {
        Sleeper sl = sleeper != null ? sleeper : REAL_SLEEPER;
        ExitResult ex = new ExitResult();
        ex.enableUsed = oppositeEnable(enterEnable);
        ex.reason = reason == null ? "" : reason;
        long t0 = System.currentTimeMillis();
        try {
            ex.before = readWorkState(net, host);
            int maxTries = 1 + EXIT_RETRIES;
            for (int attempt = 0; attempt < maxTries; attempt++) {
                ex.tries = attempt + 1;
                try {
                    CamApi.HttpRes r = CamApi.getRes(net, host, albumCmd(ex.enableUsed), true);
                    ex.httpCode = r.code;
                } catch (IOException ignored) { }
                try {
                    sl.sleep(attempt == 0 ? EXIT_WAIT_MS : EXIT_RETRY_WAIT_MS);
                } catch (InterruptedException ignored) { }
                ex.after = readWorkState(net, host);
                if (isResumed(ex.after)) {
                    ex.resumed = true;
                    ex.result = "ok";
                    return ex;
                }
            }
            ex.resumed = false;
            ex.result = "not_recording";
            ex.error = MSG_NOT_RECORDING;
        } finally {
            ex.ms = Math.max(0, System.currentTimeMillis() - t0);
        }
        return ex;
    }
}

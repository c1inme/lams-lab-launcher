package com.lamslab.launcher;

import android.content.Context;
import android.content.SharedPreferences;
import android.media.MediaScannerConnection;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.NetworkRequest;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Log;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * "Lưu chứng cứ" – chép video GỐC mấy phút cuối (trước + sau) từ thẻ cam về bộ nhớ máy.
 * Chạy nền, rời màn Camera vẫn tiếp tục. 2.3.62: nếu cam trả 403 (A500S khoá mục lục khi đang ghi) và xe đang đỗ (<3 km/h),
 * tự bọc trong vào/thoát chế độ Album (CamAlbum) và luôn thoát trong finally. Không bao giờ tự xoá chứng cứ.
 */
final class CamEvidence {
    interface Listener { void onEvidence(); }
    interface Report { void send(String type, JSONObject data); }
    interface SpeedProvider { double speedKmh(); }
    interface AlertListener { void onSpeak(String text); void onFlashRed(String text); }


    private static final String TAG = "LamsCam", TMP = "dangtai-", STATE = "evidence_state";
    private static final long MIN_FREE = 250L << 20;   // khẩn cấp: còn chỗ là còn lưu, chỉ chừa lại để Box không treo
    private static CamEvidence I;

    static synchronized CamEvidence get(Context c) { if (I == null) I = new CamEvidence(c.getApplicationContext()); return I; }

    private final Context ctx;
    private final ConnectivityManager cm;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private volatile Listener listener;
    private volatile Report reporter;
    private volatile SpeedProvider speedProvider;
    private volatile AlertListener alertListener;
    private volatile boolean saving, uploading, cancel, inAlbum;
    private volatile String albumExitReason = "evidence_done";
    private volatile String text = "", upText = "";
    private volatile int pct = -1;
    private volatile boolean bad;
    private long lastResume;

    private CamEvidence(Context c) { ctx = c; cm = (ConnectivityManager) c.getSystemService(Context.CONNECTIVITY_SERVICE); }

    void setListener(Listener l) { listener = l; }
    void setReporter(Report r) { reporter = r; }
    void setSpeedProvider(SpeedProvider p) { speedProvider = p; }
    void setAlertListener(AlertListener a) { alertListener = a; }
    boolean saving() { return saving; }
    boolean inAlbum() { return inAlbum; }
    boolean bad() { return bad; }
    int pct() { return pct; }
    String text() { String t = text, u = upText; return t.length() == 0 ? u : u.length() == 0 ? t : t + " · " + u; }
    void cancel() { cancel("user"); }
    void cancel(String reason) { albumExitReason = reason == null ? "user" : reason; cancel = true; }

    @SuppressWarnings("unchecked")
    static JSONObject toJson(Map<String, Object> m) {
        JSONObject o = new JSONObject();
        if (m == null) return o;
        for (Map.Entry<String, Object> e : m.entrySet()) {
            Object v = e.getValue();
            try {
                if (v instanceof Map) o.put(e.getKey(), toJson((Map<String, Object>) v));
                else o.put(e.getKey(), v == null ? JSONObject.NULL : v);
            } catch (Throwable ignored) { }
        }
        return o;
    }

    static CamAlbum.PrefStore albumPrefs(final SharedPreferences prefs) {
        return new CamAlbum.PrefStore() {
            public String get() { return prefs == null ? null : prefs.getString(CamAlbum.PREF_ALBUM_ON, null); }
            public void set(String v) { if (prefs != null) prefs.edit().putString(CamAlbum.PREF_ALBUM_ON, v).apply(); }
        };
    }

    private void reportAlbum(Map<String, Object> evMap) {
        final JSONObject o = toJson(evMap);
        Log.i(TAG, "album " + o);
        final Report r = reporter;
        if (r != null) ui.post(new Runnable() { public void run() { r.send("camera_album", o); } });
    }

    private void alertNotRecording() {
        final AlertListener al = alertListener;
        if (al != null) ui.post(new Runnable() { public void run() {
            al.onSpeak(CamAlbum.MSG_NOT_RECORDING);
            al.onFlashRed(CamAlbum.MSG_NOT_RECORDING);
        } });
    }

    private double liveSpeed(JSONObject fallbackWhere) {
        SpeedProvider sp = speedProvider;
        if (sp != null) {
            double v = sp.speedKmh();
            if (!Double.isNaN(v)) return v;
        }
        if (fallbackWhere != null && fallbackWhere.has("speed_kmh") && !fallbackWhere.isNull("speed_kmh")) {
            return fallbackWhere.optDouble("speed_kmh", 0);
        }
        return 0;
    }

    private void say(String s, int p, boolean isBad) { text = s; pct = p; bad = isBad; changed(); }
    private void changed() { ui.post(new Runnable() { public void run() { Listener l = listener; if (l != null) l.onEvidence(); } }); }

    static File root() { return new File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MOVIES), "LamsEvidence"); }

    private File newDir(String stamp) throws IOException {
        File d = new File(root(), stamp);
        if (d.isDirectory() || d.mkdirs()) return d;
        File e = new File(new File(ctx.getExternalFilesDir(Environment.DIRECTORY_MOVIES), "LamsEvidence"), stamp);
        if (e.isDirectory() || e.mkdirs()) return e;
        throw new IOException("Box không cho tạo thư mục lưu");
    }

    /** where: JSON giờ/vị trí/tốc độ lúc bấm (có thể thiếu). */
    void start(String host, int minutes, JSONObject where) { begin(host, minutes, 0, where, null, null); }
    /** 2.3.54: từ Nhật ký – lưu đoạn quanh một thời điểm (đoạn đó + đoạn liền trước và sau). */
    void startAround(String host, long moment, JSONObject where) { begin(host, 0, moment, where, null, null); }
    /** 2.3.62: từ Nhật ký đang mở Album – dùng lại danh sách đã lấy, không vào/thoát Album chồng chéo. */
    void startAround(String host, long moment, JSONObject where, CamFiles.Listing preListed) { begin(host, 0, moment, where, preListed, null); }
    /** 2.3.62: tải 1 đoạn video cụ thể từ danh sách Album. */
    void startClip(String host, CamFiles.Clip clip, CamFiles.Listing preListed, JSONObject where) { begin(host, 0, 0, where, preListed, clip); }

    private void begin(final String host, final int minutes, final long moment, final JSONObject where, final CamFiles.Listing preListed, final CamFiles.Clip singleClip) {
        synchronized (this) { if (saving) return; saving = true; }
        cancel = false;
        albumExitReason = "evidence_done";
        say("Đang tìm video trên cam…", -1, false);
        final long at = System.currentTimeMillis();
        Thread t = new Thread(new Runnable() { public void run() {
            JSONObject rep = new JSONObject();
            ConnectivityManager.NetworkCallback cb = null;
            try {
                SharedPreferences prefs = ctx.getSharedPreferences("launcher", Context.MODE_PRIVATE);
                if (CamApi.token == null) {
                    String tk = prefs.getString("cam_token", null);
                    if (tk != null && tk.matches("[0-9a-fA-F]{32}")) { CamApi.token = tk; CamApi.offset = prefs.getLong("cam_token_off", 0); }
                }
                cb = hold();
                save(host, minutes, moment, at, where, preListed, singleClip, prefs, rep);
            } catch (Throwable e) {
                Log.w(TAG, "evidence", e);
                put(rep, "err", String.valueOf(e.getMessage()));
                say("Chưa lưu được: " + (e.getMessage() == null ? "lỗi lạ" : e.getMessage()), -1, true);
            } finally {
                if (cb != null) try { cm.unregisterNetworkCallback(cb); } catch (Throwable ignored) { }
                saving = false;
                inAlbum = false;
                changed();
                Log.i(TAG, "evidence " + rep);
                final Report r = reporter; final JSONObject o = rep;
                if (r != null) ui.post(new Runnable() { public void run() { r.send("camera_evidence", o); } });
                lastResume = 0;
                resumeUploads();
            }
        } }, "lams-evidence");
        t.start();
    }

    private volatile Network wifi;
    private ConnectivityManager.NetworkCallback hold() {
        wifi = null;
        ConnectivityManager.NetworkCallback c = new ConnectivityManager.NetworkCallback() {
            @Override public void onAvailable(Network n) { wifi = n; }
            @Override public void onLost(Network n) { if (n.equals(wifi)) wifi = null; }
        };
        try {
            cm.requestNetwork(new NetworkRequest.Builder().addTransportType(NetworkCapabilities.TRANSPORT_WIFI).removeCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET).build(), c);
        } catch (Throwable t) { return null; }
        for (int i = 0; wifi == null && i < 40; i++) SystemClock.sleep(100);
        return c;
    }

    /** Luôn lấy Wi-Fi hiện tại: rớt rồi nối lại vẫn tải tiếp được. */
    private final CamRtsp.Net net = new CamRtsp.Net() {
        public java.net.Socket tcp() throws IOException { Network n = wifi; if (n == null) throw new IOException("mất Wi-Fi của cam"); return n.getSocketFactory().createSocket(); }
        public java.net.DatagramSocket udp() throws IOException { return new java.net.DatagramSocket(); }
    };

    private void save(String host, int minutes, long moment, long at, JSONObject where, CamFiles.Listing preListed, CamFiles.Clip singleClip, SharedPreferences prefs, JSONObject rep) throws Exception {
        put(rep, "minutes", minutes);
        if (wifi == null) throw new IOException("Box chưa nối Wi-Fi của cam");
        CamApi.State s0 = state(host);
        put(rep, "rec_before", s0.known ? (s0.recording ? 1 : 0) : -1);
        boolean enteredAlbum = false;
        int albumEnable = 1;
        long albumEnteredAt = 0;
        boolean exitFailed = false;
        try {
            CamFiles.Listing l;
            if (preListed != null && !preListed.clips.isEmpty()) {
                l = preListed;
            } else {
                l = CamFiles.list(net, host);
                if (l.clips.isEmpty() && l.log.contains("403")) {
                    if (CamAlbum.isBlockedBySpeed(liveSpeed(where))) throw new IOException(CamAlbum.MSG_PARK_ONLY);
                    say("Đang vào chế độ Album để lấy video…", -1, false);
                    CamAlbum.PrefStore ps = albumPrefs(prefs);
                    CamAlbum.EnterResult er = CamAlbum.enter(net, host, ps.get(), ps);
                    reportAlbum(er.toEvent());
                    if (!er.entered) throw new IOException(er.error.length() > 0 ? er.error : "Cam không vào được chế độ Album");
                    enteredAlbum = true;
                    albumEnable = er.enableUsed;
                    albumEnteredAt = SystemClock.elapsedRealtime();
                    inAlbum = true;
                    changed();
                    say("Đang lấy danh sách video từ Album…", -1, false);
                    CamAlbum.ListResult lr = CamAlbum.list(net, host);
                    reportAlbum(lr.toEvent());
                    l = lr.listing;
                }
            }
            put(rep, "how", l.how); put(rep, "log", l.log); put(rep, "found", l.clips.size());
            if (enteredAlbum) put(rep, "album", 1);
            if (l.clips.isEmpty()) throw new IOException("cam không cho đọc danh sách video. Dùng app 70mai hoặc rút thẻ nhớ cất đi");
            List<CamFiles.Clip> want;
            if (singleClip != null) {
                want = Collections.singletonList(singleClip);
            } else if (moment == 0) {
                want = CamFiles.select(l.clips, minutes);
            } else {
                want = new ArrayList<CamFiles.Clip>();
                for (boolean r : new boolean[]{false, true}) for (long d : new long[]{0, -60000L, 60000L}) {
                    CamFiles.Clip c = CamTrips.clipAt(l.clips, moment + d, r);
                    if (c != null && !want.contains(c)) want.add(c);
                }
            }
            if (want.isEmpty()) throw new IOException("video đoạn này không còn trên cam");
            long newest = CamFiles.newest(l.clips);
            boolean recNow = !enteredAlbum && preListed == null && (!s0.known || s0.recording);
            List<CamFiles.Clip> ready = new ArrayList<CamFiles.Clip>(), open = new ArrayList<CamFiles.Clip>();
            for (CamFiles.Clip c : want) (recNow && CamFiles.open_(c, newest) ? open : ready).add(c);
            File dir = newDir(new SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(new Date(at)));
            if (dir.getUsableSpace() < MIN_FREE) throw new IOException("Box hết chỗ trống, dọn bớt rồi bấm lại. Tạm thời rút thẻ nhớ cam cất đi");
            boolean full = false;
            put(rep, "first", want.get(0).name);

            JSONArray items = new JSONArray();
            Set<String> got = new HashSet<String>();
            int total = want.size(), ok = 0, fail = 0;
            long bytes = 0, t0 = SystemClock.elapsedRealtime();
            final boolean watchAlbum = enteredAlbum;
            final long watchStart = albumEnteredAt;
            for (int pass = 0; pass < 2 && !cancel && !full; pass++) {
                if (pass == 1 && !open.isEmpty()) waitClosed(host, newest, open, rep, ok, total);
                for (CamFiles.Clip c : pass == 0 ? ready : open) {
                    if (watchAlbum) {
                        String reason = CamAlbum.autoExitReason(true, liveSpeed(null), SystemClock.elapsedRealtime(), watchStart, watchStart, true);
                        if (reason != null) { albumExitReason = reason; cancel = true; }
                    }
                    if (cancel || full) break;
                    if (dir.getUsableSpace() < MIN_FREE) { full = true; break; }
                    if (!got.add(c.path())) continue;
                    try {
                        File f = one(host, l, c, dir, ok + fail + 1, total, watchAlbum, watchStart);
                        ok++; bytes += f.length();
                        JSONObject o = new JSONObject();
                        o.put("file", f.getName()).put("cam_path", c.path()).put("bytes", f.length()).put("sha256", CamFiles.sha256(f)).put("playable", CamFiles.playable(f));
                        items.put(o);
                    } catch (IOException e) {
                        fail++;
                        put(rep, "clip_err", c.name + ": " + e.getMessage());
                        items.put(new JSONObject().put("cam_path", c.path()).put("error", String.valueOf(e.getMessage())));
                    }
                    manifest(dir, at, minutes, where, items, l.how);   // ghi sau mỗi đoạn: mất điện giữa chừng vẫn còn
                }
            }
            try {
                String g = CamFiles.gpsTail(net, host, l.prefix, 256 << 10);
                if (g != null) write(dir, "gps-cam.txt", g);
            } catch (Throwable ignored) { }

            int recAfter = -1;
            if (enteredAlbum) {
                say("Đang thoát Album và kiểm tra cam ghi lại…", 99, false);
                CamAlbum.ExitResult ex = CamAlbum.exit(net, host, albumEnable, cancel ? albumExitReason : "evidence_done");
                enteredAlbum = false;
                inAlbum = false;
                changed();
                reportAlbum(ex.toEvent());
                recAfter = ex.resumed ? 1 : (ex.after.known() ? 0 : -1);
                if (!ex.resumed) {
                    exitFailed = true;
                    alertNotRecording();
                }
            } else {
                CamApi.State s1 = state(host);
                recAfter = s1.known ? (s1.recording ? 1 : 0) : -1;
            }
            put(rep, "rec_after", recAfter);
            put(rep, "full", full); put(rep, "ok", ok); put(rep, "fail", fail); put(rep, "mb", bytes >> 20); put(rep, "sec", (SystemClock.elapsedRealtime() - t0) / 1000);
            if (exitFailed) {
                say("⚠ " + CamAlbum.MSG_NOT_RECORDING + (ok > 0 ? " · đã lưu " + ok + "/" + total + " đoạn" : ""), -1, true);
                return;
            }
            if (ok == 0) throw new IOException(cancel ? ("speed".equals(albumExitReason) ? CamAlbum.MSG_PARK_ONLY : "đã dừng") : "không tải được đoạn nào");
            String rec = recAfter < 0 ? "" : recAfter == 1 ? " · cam vẫn đang ghi" : " · ⚠ cam KHÔNG ghi, kiểm tra cam";
            say("Đã lưu " + ok + "/" + total + " đoạn (" + (bytes >> 20) + " MB)" + (full ? " thì Box hết chỗ" : cancel ? " rồi dừng" : fail > 0 ? ", " + fail + " đoạn lỗi" : "") + rec, 100, full || fail > 0 || recAfter == 0);
        } finally {
            if (enteredAlbum) {
                CamAlbum.ExitResult ex = CamAlbum.exit(net, host, albumEnable, cancel ? albumExitReason : "error");
                inAlbum = false;
                changed();
                reportAlbum(ex.toEvent());
                if (!ex.resumed) {
                    alertNotRecording();
                    say("⚠ " + CamAlbum.MSG_NOT_RECORDING, -1, true);
                }
            }
        }
    }

    private CamApi.State state(String host) { try { return CamApi.state(net, host); } catch (Throwable e) { return new CamApi.State(); } }

    /** Đoạn cuối (thường chứa đúng lúc va chạm) còn đang quay: đợi cam sang đoạn mới rồi mới tải, nếu không tệp sẽ không xem được. */
    private void waitClosed(String host, long newest, List<CamFiles.Clip> open, JSONObject rep, int ok, int total) {
        long t0 = SystemClock.elapsedRealtime();
        while (!cancel && SystemClock.elapsedRealtime() - t0 < 330000L) {
            say("Đã lưu " + ok + "/" + total + " · đợi cam đóng đoạn cuối, đừng tắt máy (" + (SystemClock.elapsedRealtime() - t0) / 1000 + "s)", -1, false);
            SystemClock.sleep(5000);
            CamFiles.Listing l = CamFiles.list(net, host);
            if (!l.clips.isEmpty() && CamFiles.newest(l.clips) > newest + 3000L) {
                for (CamFiles.Clip c : l.clips) if ("Normal".equals(c.kind) && Math.abs(c.start - newest) <= 3000L) {   // cam sau có thể hiện tên muộn
                    boolean dup = false;
                    for (CamFiles.Clip o : open) dup |= o.path().equals(c.path());
                    if (!dup) open.add(c);
                }
                SystemClock.sleep(2000);
                put(rep, "wait_s", (SystemClock.elapsedRealtime() - t0) / 1000);
                return;
            }
        }
        put(rep, "wait_s", -1);
    }

    private File one(String host, CamFiles.Listing l, final CamFiles.Clip c, File dir, final int no, final int total, final boolean watchAlbum, final long watchStart) throws IOException {
        String ext = c.name.substring(c.name.lastIndexOf('.')).toLowerCase(Locale.US);
        String base = c.name.substring(0, c.name.lastIndexOf('.')) + (c.rear() ? "-sau" : "-truoc") + ("Event".equals(c.kind) ? "-khancap" : "") + ext;
        File tmp = new File(dir, TMP + base), dst = new File(dir, base);
        CamFiles.download(net, host, l, c, tmp, new CamFiles.Progress() {
            long last;
            public void bytes(long d, long t) {
                long now = SystemClock.elapsedRealtime();
                if (now - last < 400) return;
                last = now;
                int p = t > 0 ? (int) (d * 100 / t) : 0;
                say("Đang chép " + Math.min(no, total) + "/" + total + (c.rear() ? " (sau) " : " (trước) ") + p + "%", total > 0 ? ((no - 1) * 100 + p) / total : p, false);
            }
            public boolean alive() {
                if (cancel) return false;
                if (watchAlbum) {
                    String reason = CamAlbum.autoExitReason(true, liveSpeed(null), SystemClock.elapsedRealtime(), watchStart, watchStart, true);
                    if (reason != null) { albumExitReason = reason; cancel = true; return false; }
                }
                return true;
            }
        });
        if (cancel) throw new IOException("đã dừng");
        if (!tmp.renameTo(dst)) throw new IOException("không đổi tên được tệp");
        MediaScannerConnection.scanFile(ctx, new String[]{dst.getAbsolutePath()}, null, null);
        return dst;
    }

    private void manifest(File dir, long at, int minutes, JSONObject where, JSONArray items, String how) {
        try {
            JSONObject o = new JSONObject();
            o.put("saved_at", new SimpleDateFormat("yyyy-MM-dd HH:mm:ss Z", Locale.US).format(new Date(at)));
            o.put("minutes", minutes).put("source", "70mai · " + how).put("where", where == null ? JSONObject.NULL : where).put("files", items);
            write(dir, "thong-tin.txt", o.toString(2));
        } catch (Throwable t) { Log.w(TAG, "manifest", t); }
    }

    /** Android chỉ cho để ảnh/video trong Movies → tệp chữ để ở Documents nếu bị từ chối. */
    private void write(File dir, String name, String s) throws IOException {
        IOException last = null;
        for (File d : new File[]{dir, new File(new File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOCUMENTS), "LamsEvidence"), dir.getName()),
                new File(new File(ctx.getFilesDir(), "evidence"), dir.getName())}) {
            try {
                if (!d.isDirectory() && !d.mkdirs()) continue;
                FileOutputStream o = new FileOutputStream(new File(d, name));
                try { o.write(s.getBytes("UTF-8")); } finally { o.close(); }
                return;
            } catch (IOException e) { last = e; }
        }
        if (last != null) throw last;
    }

    // ---------------- gửi bản sao lên máy chủ (tuỳ chọn khi có CloudClient) ----------------

    /** Gọi khi mở launcher, mở màn Camera và sau khi lưu xong. */
    void resumeUploads() {
        long now = SystemClock.elapsedRealtime();
        synchronized (this) {
            if (uploading || saving || !CloudClient.connected() || lastResume != 0 && now - lastResume < 300000L) return;
            uploading = true; lastResume = now;
        }
        Thread t = new Thread(new Runnable() { public void run() {
            try { uploadAll(); } catch (Throwable e) { Log.w(TAG, "evidence upload", e); }
            finally { uploading = false; changed(); }
        } }, "lams-evidence-up");
        t.setPriority(Thread.MIN_PRIORITY);
        t.start();
    }

    private void uploadAll() {
        CaptureUpload.FileStateStore st = new CaptureUpload.FileStateStore(new File(ctx.getFilesDir(), STATE));
        List<File> todo = new ArrayList<File>();
        int all = 0;
        for (File r : new File[]{root(), new File(ctx.getExternalFilesDir(Environment.DIRECTORY_MOVIES), "LamsEvidence")}) {
            File[] ds = r.listFiles();
            if (ds != null) for (File d : ds) {
                File[] fs = d.listFiles();
                if (fs != null) for (File f : fs) {
                    if (!f.getName().toLowerCase(Locale.US).endsWith(".mp4") || f.getName().startsWith(TMP)) continue;
                    all++;
                    CaptureUpload.State s = st.load(f.getName());
                    if (s == null || !s.done) todo.add(f);
                }
            }
        }
        if (todo.isEmpty()) return;
        java.util.Collections.sort(todo, new java.util.Comparator<File>() { public int compare(File a, File b) { return b.getName().compareTo(a.getName()); } });
        int ok = 0, n = todo.size();
        String err = "";
        for (File f : todo) {
            if (saving) { upText = ""; return; }   // nhường băng thông cho lần lưu mới, xong sẽ gửi tiếp
            upText = "đang gửi lên máy chủ " + (ok + 1) + "/" + n; changed();
            CaptureUpload.Meta m = new CaptureUpload.Meta("video", "video/mp4", 0, 0, 0, "Chứng cứ camera " + f.getParentFile().getName() + " · " + f.getName());
            CaptureUpload.UploadResult r = CaptureUpload.uploadFile(f, m, CloudClient.captureTransport(), st, null);
            if (r.ok) ok++; else { err = r.error; if (!err.contains("giới hạn")) break; }
        }
        upText = ok == n ? "đã gửi " + ok + " đoạn lên máy chủ" : "gửi máy chủ " + ok + "/" + n + " (" + (err.length() > 60 ? err.substring(0, 60) : err) + "), bản trên máy vẫn còn";
        changed();
    }

    private static void put(JSONObject o, String k, Object v) { try { o.put(k, v); } catch (Throwable ignored) { } }
}

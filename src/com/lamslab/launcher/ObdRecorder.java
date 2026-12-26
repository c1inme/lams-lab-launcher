package com.lamslab.launcher;

import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Thu thập số liệu OBD (mẫu 1 Hz kèm GPS) lưu tệp cục bộ (và tải lên khi có cloud).
 * onData/onState/onDtcs gọi từ luồng chính; ghi tệp + gửi mạng chạy ở luồng nền riêng.
 * Hàng đợi bền: filesDir/obdq/*.json (≤20 MB, xoá gói cũ nhất khi vượt).
 * QA_DEMO bật → không ghi, không gửi gì cả.
 */
final class ObdRecorder {
    private static final long SAMPLE_MS = 1000;
    private static final long BATCH_MS = 60000;
    private static final int BATCH_MAX = 300;
    private static final long QUEUE_MAX = 20L * 1024 * 1024;
    private static final long TRIP_GAP_MS = 5 * 60 * 1000L;
    private static final long OBDB_EVENT_MS = 30000L;
    private static final long RETRY_MIN = 60000, RETRY_MAX = 5 * 60000;

    private final File dir;
    private final int versionCode;
    private final ScheduledExecutorService ex;
    private volatile boolean enabled = false;

    // chỉ luồng chính
    private final Handler main = new Handler(Looper.getMainLooper());
    private final DidScan.FlushThrottle flushThrottle = new DidScan.FlushThrottle(DidScan.FLUSH_SOON_MS);
    private final Runnable flushSoonTask = new Runnable() {
        @Override public void run() {
            if (flushThrottle.onScheduledFire(SystemClock.elapsedRealtime())) flushInternal();
        }
    };
    private JSONArray samples = new JSONArray();
    private JSONArray events = new JSONArray();
    private long batchStart = 0, lastSample = 0, lastDataAt = 0;
    private Set<Integer> supported = new TreeSet<Integer>();
    private String lastEcus;
    private boolean lastMil = false, milKnown = false;
    private TripStats lastTrip = null;
    private boolean tripOpen = false;
    private String gpsJson = null;          // trạng thái GPS mới nhất, gắn vào mỗi gói
    private boolean permEventSent = false;  // gps_perm_missing: 1 lần/phiên

    // luồng nền
    private long retryMs = RETRY_MIN;
    private volatile boolean draining = false;
    private final AtomicInteger pendingBatches = new AtomicInteger(0);

    ObdRecorder(File filesDir, int versionCode) {
        this.dir = new File(filesDir, "obdq");
        this.versionCode = versionCode;
        this.ex = Executors.newSingleThreadScheduledExecutor(new ThreadFactory() {
            @Override public Thread newThread(Runnable r) {
                Thread t = new Thread(r, "obd-rec");
                t.setDaemon(true);
                return t;
            }
        });
    }

    /** Bật/tắt theo công tắc obd_upload; tắt → đẩy nốt gói đang gom vào hàng đợi (không gửi). */
    void setEnabled(boolean on) {
        if (on == enabled) return;
        if (!on) flush();
        enabled = on;
        if (on) kick();
    }

    private boolean active() {
        return enabled && !ObdLink.QA_DEMO;
    }

    // ---------------- sự kiện từ ObdLink / HomeActivity (luồng chính) ----------------

    void onState(int state) {
        if (ObdLink.QA_DEMO || !enabled) return;
        long now = System.currentTimeMillis();
        if (state == ObdLink.CONNECTED) {
            addEvent(now, "connect", null);
        } else if (state == ObdLink.ERROR || state == ObdLink.WAITING || state == ObdLink.IDLE) {
            if (lastDataAt > 0 && now - lastDataAt < 15000) addEvent(now, "disconnect", null);
            flush();
        }
    }

    void onDtcs(List<String> codes) {
        if (ObdLink.QA_DEMO || !enabled || codes == null) return;
        JSONArray a = new JSONArray();
        for (String c : codes) a.put(c);
        addEvent(System.currentTimeMillis(), "dtc", a);
    }

    /** Người dùng bấm Reset chuyến. */
    void onTripReset(TripStats t) {
        if (ObdLink.QA_DEMO || !enabled || t == null) return;
        endTrip(System.currentTimeMillis(), t);
    }

    /** Dừng (onPause): đẩy gói đang gom vào hàng đợi. */
    void flush() {
        main.removeCallbacks(flushSoonTask);
        flushThrottle.cancelScheduled();
        flushInternal();
    }

    /** 2.1.96 (A2): flush() + drain() ngay, nhưng tối đa 1 lần / 10 s (gọi trong cửa sổ 10 s thì hẹn 1 lần cuối cửa sổ). */
    void flushSoon() {
        if (ObdLink.QA_DEMO || samples.length() + events.length() == 0) return;
        long delay = flushThrottle.request(SystemClock.elapsedRealtime());
        if (delay == 0L) {
            main.removeCallbacks(flushSoonTask);
            flushInternal();
        } else if (delay > 0L) {
            main.removeCallbacks(flushSoonTask);
            main.postDelayed(flushSoonTask, delay);
        }
    }

    private void flushInternal() {
        if (ObdLink.QA_DEMO || samples.length() + events.length() == 0) { resetBatch(); return; }
        final JSONArray s = samples, e = events;
        final Set<Integer> sup = new TreeSet<Integer>(supported);
        resetBatch();
        final long devT = System.currentTimeMillis();
        final String gj = gpsJson;
        pendingBatches.incrementAndGet();
        try {
            ex.execute(new Runnable() {
                @Override public void run() {
                    try {
                        writeBatch(s, e, sup, devT, gj);
                        drain();
                    } finally {
                        pendingBatches.decrementAndGet();
                    }
                }
            });
        } catch (Throwable t) {
            pendingBatches.decrementAndGet();
        }
    }

    /** 2.1.96 (A3): còn sự kiện chưa flush / hẹn flushSoon / gói đang ghi-gửi / tệp trên hàng đợi đĩa không. */
    boolean hasPendingUpload() {
        if (events.length() > 0 || flushThrottle.isScheduled() || pendingBatches.get() > 0 || draining) return true;
        return queue().length > 0;
    }

    /** 2.1.90: đẩy hết hàng đợi lên server rồi báo kết quả (ok = hàng đợi rỗng). Thử tối đa 3 lần, cách 20 s. Chạy sau flush() (cùng luồng). */
    interface SentCb { void done(boolean ok); }
    void sendAllThen(final SentCb cb) { sendTry(cb, 0); }
    private void sendTry(final SentCb cb, final int n) {
        ex.schedule(new Runnable() { @Override public void run() {
            drain();
            File[] q = queue();
            boolean ok = q == null || q.length == 0;
            if (ok || n >= 2) cb.done(ok); else sendTry(cb, n + 1);
        } }, n == 0 ? 0 : 20000, TimeUnit.MILLISECONDS);
    }

    /** Kết quả dò Mode 22 (chỉ đọc): rows = {hdr, cmd, resp, ms}. Lưu thô thành event "probe". */
    void onProbe(List<String[]> rows, ObdParse.Listen listen) {
        if (ObdLink.QA_DEMO || !enabled || rows == null) return;
        try {
            JSONArray a = new JSONArray();
            for (String[] r : rows) {
                JSONObject o = new JSONObject();
                o.put("hdr", r[0]);
                o.put("cmd", r[1]);
                o.put("resp", r[2]);
                o.put("ms", Long.parseLong(r[3]));
                a.put(o);
            }
            JSONObject ev = new JSONObject();
            ev.put("t", System.currentTimeMillis());
            ev.put("type", "probe");
            ev.put("data", a);
            if (listen == null || listen.frames() == 0) {
                ev.put("listen", "none");
                if (listen != null && !listen.notes.isEmpty()) ev.put("listen_notes", new JSONArray(listen.notes));
            } else {
                JSONObject l = new JSONObject();
                JSONObject ids = new JSONObject(), sm = new JSONObject();
                for (java.util.Map.Entry<String, Integer> en : listen.counts.entrySet()) ids.put(en.getKey(), en.getValue());
                for (java.util.Map.Entry<String, List<String>> en : listen.samples.entrySet()) sm.put(en.getKey(), new JSONArray(en.getValue()));
                l.put("ids", ids);
                l.put("samples", sm);
                if (!listen.notes.isEmpty()) l.put("notes", new JSONArray(listen.notes));
                ev.put("listen", l);
            }
            events.put(ev);
            if (batchStart == 0) batchStart = System.currentTimeMillis();
            flushSoon();
        } catch (Throwable ignored) { }
    }

    /** Kết quả "Thử tín hiệu xe": 1 event signal_wizard (≤1 MB, cắt bớt khung nếu vượt → truncated:true). Trả true nếu đã xếp hàng gửi. */
    boolean onSignalWizard(List<SignalWizard.Step> steps, List<SignalWizard.ScanRow> scan, boolean fast) {
        if (ObdLink.QA_DEMO || !enabled || steps == null) return false;
        try {
            int[] caps = {SignalWizard.MAX_FRAMES_PER_ID, 20, 10, 5, 2, 1};
            JSONObject ev = null;
            for (int c = 0; c < caps.length; c++) {
                ev = wizardJson(steps, scan, caps[c], fast ? SignalWizard.MAX_READS_FAST : SignalWizard.MAX_READS, fast);
                if (c > 0) ev.put("truncated", true);
                if (ev.toString().getBytes("UTF-8").length <= SignalWizard.MAX_EVENT_BYTES) break;
            }
            if (ev.toString().getBytes("UTF-8").length > SignalWizard.MAX_EVENT_BYTES) {   // vẫn quá 1 MB → cắt reads
                int[] rc = {10, 3, 1, 0};
                for (int c = 0; c < rc.length; c++) {
                    ev = wizardJson(steps, scan, 1, rc[c], fast);
                    ev.put("truncated", true);
                    if (ev.toString().getBytes("UTF-8").length <= SignalWizard.MAX_EVENT_BYTES) break;
                }
            }
            events.put(ev);
            if (batchStart == 0) batchStart = System.currentTimeMillis();
            flushSoon();
            return true;
        } catch (Throwable e) {
            return false;
        }
    }

    private JSONObject wizardJson(List<SignalWizard.Step> steps, List<SignalWizard.ScanRow> scan, int cap, int readCap, boolean fast) throws Exception {
        JSONObject ev = new JSONObject();
        ev.put("t", System.currentTimeMillis());
        ev.put("type", "signal_wizard");
        ev.put("v", fast ? 4 : 3);
        if (fast) ev.put("paced", "user");
        ev.put("mode", fast ? "fast" : "full");
        JSONArray sc = new JSONArray();
        int neg = 0;
        if (scan != null) for (SignalWizard.ScanRow r : scan) {
            if (!r.pos && ++neg > 20) continue;   // chỉ dương tính + 20 phản hồi âm đầu (để biết mã lỗi)
            JSONObject x = new JSONObject();
            x.put("h", r.hdr); x.put("did", r.did); x.put("r", r.resp);
            sc.put(x);
        }
        ev.put("scan", sc);
        JSONArray sa = new JSONArray();
        for (SignalWizard.Step st : steps) {
            JSONObject o = new JSONObject();
            o.put("step", st.id);
            o.put("t0", st.t0);
            o.put("t1", st.t1);
            if (st.skipped) o.put("skipped", true);
            if (st.timeout) o.put("timeout", true);
            JSONArray m = new JSONArray();
            for (String[] r : st.m22) {
                JSONObject x = new JSONObject();
                x.put("phase", r[0]); x.put("hdr", r[1]); x.put("cmd", r[2]); x.put("resp", r[3]);
                m.put(x);
            }
            o.put("m22", m);
            JSONObject rd = new JSONObject();
            for (java.util.Map.Entry<String, List<String[]>> en : st.reads.entrySet()) {
                JSONArray ra = new JSONArray();
                List<String[]> v = en.getValue();
                for (int q = 0; q < Math.min(readCap, v.size()); q++) {
                    JSONArray pr = new JSONArray();
                    pr.put(Long.parseLong(v.get(q)[0])); pr.put(v.get(q)[1]);
                    ra.put(pr);
                }
                if (ra.length() > 0) rd.put(en.getKey(), ra);
            }
            o.put("reads", rd);
            ObdParse.Listen l = st.listen;
            if (l == null || l.frames() == 0) {
                o.put("listen", "none");
                if (l != null && !l.notes.isEmpty()) o.put("listen_notes", new JSONArray(l.notes));
            } else {
                JSONObject lo = new JSONObject(), ids = new JSONObject(), fr = new JSONObject();
                for (java.util.Map.Entry<String, Integer> en : l.counts.entrySet()) ids.put(en.getKey(), en.getValue());
                for (java.util.Map.Entry<String, List<String>> en : l.distinct.entrySet()) {
                    List<String> v = en.getValue();
                    fr.put(en.getKey(), new JSONArray(v.subList(0, Math.min(cap, v.size()))));
                }
                lo.put("ids", ids);
                lo.put("frames", fr);
                if (!l.notes.isEmpty()) lo.put("notes", new JSONArray(l.notes));
                o.put("listen", lo);
            }
            sa.put(o);
        }
        ev.put("steps", sa);
        return ev;
    }

    /** Odo hợp lệ từ cụm đồng hồ (đã qua kiểm hợp lý): ghi sự kiện, nhớ để gắn odo_end cho chuyến. */
    /** 2.1.39: dữ liệu thô hộp điều hoà (chỉ khi đổi). Event {"type":"hvac","data":{"hdr":"7B3","cmd","resp","kmh","amb"}}. */
    void onHvac(String hdr, String cmd, String resp, double kmh, double amb, double ect) {
        if (ObdLink.QA_DEMO || !active()) return;
        try {
            JSONObject o = new JSONObject();
            o.put("hdr", hdr).put("cmd", cmd).put("resp", resp);
            if (!Double.isNaN(ect)) o.put("ect", Math.round(ect));
            if (!Double.isNaN(kmh)) o.put("kmh", Math.round(kmh));
            if (!Double.isNaN(amb)) o.put("amb", Math.round(amb));
            addEvent(System.currentTimeMillis(), CarProfile.get().hdr("hvac").equals(hdr) ? "hvac" : "raw", o);   // 2.1.41: hộp số 7E1 / lốp 7A0 → "raw"
        } catch (Throwable ignored) { }
    }

    /** 2.1.60: một cửa sổ "Nghe CAN" (chỉ nghe). Event {"type":"can_listen","data":{dur,frames,ids:[…]}} – bỏ nếu quá 120 KB. */
    void onCan(String json) {
        if (ObdLink.QA_DEMO || !active() || json == null || json.length() > 120000) return;
        try { addEvent(System.currentTimeMillis(), "can_listen", new JSONObject(json)); } catch (Throwable ignored) { }
    }

    /**
     * 2.1.91: kết quả "Quét mã sâu" (DID scan, CHỈ ĐỌC):
     * - Pha 1: event {"type":"did_scan_ecus","data":{present:[…],absent:n}}
     * - Pha 2: event {"type":"did_scan","data":{hdr,n,pos:[[cmd,resp]…],neg:{nrc:count},ms}}
     * Quá 120 KB → cắt pos giữ 400 mục đầu; vẫn vượt 120 KB → bỏ. Ghi đĩa ngay sau mỗi hộp.
     */
    void onDidScan(String json) {
        if (ObdLink.QA_DEMO || !active() || json == null) return;
        try {
            JSONObject o = new JSONObject(json);
            String type;
            JSONObject data;
            if (o.has("type") && o.has("data")) {
                type = o.getString("type");
                data = o.getJSONObject("data");
            } else if (o.has("present") && !o.has("hdr")) {
                type = "did_scan_ecus";
                data = o;
            } else {
                type = "did_scan";
                data = o;
            }
            if (data.toString().getBytes("UTF-8").length > DidScan.MAX_BYTES) {
                JSONArray pos = data.optJSONArray("pos");
                if (pos != null && pos.length() > DidScan.MAX_POS) {
                    JSONArray cut = new JSONArray();
                    for (int i = 0; i < DidScan.MAX_POS; i++) cut.put(pos.get(i));
                    data.put("pos", cut);
                }
                if (data.toString().getBytes("UTF-8").length > DidScan.MAX_BYTES) return;
            }
            addEvent(System.currentTimeMillis(), type, data);
            flushSoon();
        } catch (Throwable ignored) { }
    }

    /** 2.1.88 (A6): đổi độ sáng màn hình / uiMode đêm / broadcast nghi vấn ILL. Event {"type":"ill","data":{"b":int,"night":bool,"act":str?}}. */
    void onIll(int brightness, Boolean night, String action) {
        if (ObdLink.QA_DEMO || !active()) return;
        try {
            JSONObject o = new JSONObject();
            if (brightness >= 0) o.put("b", brightness);
            if (night != null) o.put("night", night.booleanValue());
            if (action != null && action.length() > 0) o.put("act", action.length() > 160 ? action.substring(0, 160) : action);
            addEvent(System.currentTimeMillis(), "ill", o);
        } catch (Throwable ignored) { }
    }

    /** 2.3.18: nhắc lúc lái đã kích hoạt (Vợ Ngồi Cạnh). Event {"type":"remind","data":{"k":id,"mir":s,"dark":s,"wip":s,"hi":s,"wash":n,"v":km/h}}. */
    void onRemind(String id, int mirSec, int darkSec, int wiperSec, int highSec, int washes, double kmh) {
        if (ObdLink.QA_DEMO || !active()) return;
        try {
            JSONObject o = new JSONObject();
            o.put("k", id).put("mir", mirSec).put("dark", darkSec).put("wip", wiperSec).put("hi", highSec).put("wash", washes);
            if (!Double.isNaN(kmh)) o.put("v", Math.round(kmh));
            addEvent(System.currentTimeMillis(), "remind", o);
        } catch (Throwable ignored) { }
    }

    void onOdo(long km) {
        if (ObdLink.QA_DEMO || !active()) return;
        clusterOdo = km;
        try {
            JSONObject o = new JSONObject();
            o.put("km", km);
            o.put("src", "cluster");
            addEvent(System.currentTimeMillis(), "odo", o);
        } catch (Throwable ignored) { }
    }

    /** 2.1.26: xe vừa tắt máy → ghi vị trí đỗ. Event {"t":ms,"type":"park","data":{"lat","lng","t","odo"}} (odo bỏ nếu chưa biết). Chỉ gửi qua kênh upload OBD sẵn có. */
    void onPark(double lat, double lng, long odoKm) {
        if (ObdLink.QA_DEMO || !active() || !CarInsights.parkValid(lat, lng)) return;
        try {
            long now = System.currentTimeMillis();
            JSONObject o = new JSONObject();
            o.put("lat", Math.round(lat * 1e6) / 1e6);
            o.put("lng", Math.round(lng * 1e6) / 1e6);
            o.put("t", now);
            if (odoKm > 0) o.put("odo", odoKm);
            addEvent(now, "park", o);
            flush();   // sau tắt máy box có thể mất điện ngay: đẩy vào hàng đợi đĩa luôn
        } catch (Throwable ignored) { }
    }

    /** 2.3.15: event nguồn box ("power") / quét sau tắt máy ("park_scan"). Không cần mạng lúc ghi (vào hàng đợi đĩa, gửi khi có mạng); flush ngay vì box có thể mất điện. */
    void onPowerEvent(String type, org.json.JSONObject data) {
        if (ObdLink.QA_DEMO || !enabled || data == null) return;
        addEvent(System.currentTimeMillis(), type, data);
        flush();
    }

    private long clusterOdo = -1;
    private String lastBodyKey;
    private long lastObdbAt = 0;

    /** 2.2.3: kiểm tra đã đến chu kỳ ≥30 s để ghi sự kiện OBDb chưa (tránh sao chép map thừa). */
    boolean wantObdb(long now) {
        return !ObdLink.QA_DEMO && active() && (lastObdbAt == 0 || now - lastObdbAt >= OBDB_EVENT_MS);
    }

    /** 2.2.3: ghi ảnh chụp tín hiệu OBDb đã đọc được (≤ mỗi 30 s). Event {"type":"obdb","data":{id:val,…}}. */
    void onObdb(java.util.Map<String, ObdLink.ObdbValue> latest) {
        if (ObdLink.QA_DEMO || !active() || latest == null || latest.isEmpty()) return;
        long now = System.currentTimeMillis();
        if (lastObdbAt > 0 && now - lastObdbAt < OBDB_EVENT_MS) return;
        try {
            JSONObject o = new JSONObject();
            for (java.util.Map.Entry<String, ObdLink.ObdbValue> e : latest.entrySet()) {
                String id = e.getKey();
                ObdLink.ObdbValue v = e.getValue();
                if (id == null || v == null) continue;
                if (v.label != null && v.label.length() > 0) {
                    o.put(id, v.label);
                } else if (!Double.isNaN(v.value) && !Double.isInfinite(v.value)) {
                    put(o, id, v.value);
                }
            }
            if (o.length() > 0) {
                addEvent(now, "obdb", o);
                lastObdbAt = now;
            }
        } catch (Throwable ignored) { }
    }

    /** Chưa cấp quyền vị trí: ghi 1 event/phiên để phân biệt với "không có fix". */
    void onGpsPermMissing() {
        if (ObdLink.QA_DEMO || !enabled || permEventSent) return;
        permEventSent = true;
        addEvent(System.currentTimeMillis(), "gps_perm_missing", null);
    }

    /** fix = "none" | "fresh" | "stale"; sats < 0 = không biết; provider: "gps" | "noperm" | "nochip" | … */
    void onData(ObdData d, double lat, double lon, double acc, String fix, int sats, String provider) {
        if (d == null || ObdLink.QA_DEMO || !active()) return;
        long now = System.currentTimeMillis();
        try {
            JSONObject gj = new JSONObject();
            gj.put("fix", fix == null ? "none" : fix);
            if (sats >= 0) gj.put("sats", sats);
            gj.put("provider", provider == null ? "gps" : provider);
            gpsJson = gj.toString();
        } catch (Throwable ignored) { }
        if (lastDataAt > 0 && now - lastDataAt > TRIP_GAP_MS && lastTrip != null && tripOpen) endTrip(lastDataAt, lastTrip);
        lastDataAt = now;
        lastTrip = d.trip;
        tripOpen = d.trip != null && (d.trip.km > 0.05 || d.trip.seconds() > 30);
        if (!d.supported.isEmpty() && !d.supported.equals(supported)) {
            supported = new TreeSet<Integer>(d.supported);
            JSONArray a = new JSONArray();
            for (int p : supported) a.put(hex(p));
            addEvent(now, "supported", a);
        }
        String ek = d.ecus == null ? null : d.ecus.toString() + "@" + d.engineHdr;
        if (ek != null && !ek.equals(lastEcus)) {   // 2.1.19: xe có mấy hộp trả lời, đang hỏi riêng hộp nào
            lastEcus = ek;
            try {
                JSONObject o = new JSONObject();
                o.put("engine", d.engineHdr == null ? JSONObject.NULL : d.engineHdr);
                JSONArray list = new JSONArray();
                for (java.util.Map.Entry<String, Set<Integer>> e : d.ecus.entrySet()) {
                    JSONObject x = new JSONObject();
                    x.put("h", e.getKey());
                    StringBuilder p = new StringBuilder();   // chuỗi gọn để trang Chuyến đi hiện được (≤300 ký tự)
                    for (int pid : e.getValue()) { if (p.length() > 0) p.append(','); p.append(hex(pid)); }
                    x.put("pids", p.toString());
                    list.put(x);
                }
                o.put("list", list);
                addEvent(now, "ecus", o);
            } catch (Throwable ignored) { }
        }
        if (d.body != null && d.body.valid && !d.body.key().equals(lastBodyKey)) {   // 2.1.24: cửa/cốp/dây/xi nhan đổi (không ghi phanh)
            lastBodyKey = d.body.key();
            try {
                JSONObject o = new JSONObject();
                o.put("d", Integer.toHexString(d.body.rawDoors));
                o.put("belt", d.body.belt);
                o.put("tl", d.body.turnL);
                o.put("tr", d.body.turnR);
                o.put("hz", d.body.hazard);
                if (d.body.raw05 != null) o.put("raw5", d.body.raw05);
                if (d.body.raw03 != null) o.put("raw", d.body.raw03);
                addEvent(now, "body", o);
            } catch (Throwable ignored) { }
        }
        if (!milKnown || d.mil != lastMil) {
            if (milKnown) addEvent(now, "mil", d.mil);
            lastMil = d.mil;
            milKnown = true;
        }
        if (now - lastSample < SAMPLE_MS) return;
        lastSample = now;
        if (batchStart == 0) batchStart = now;
        try {
            JSONObject o = new JSONObject();
            o.put("t", now);
            if (!Double.isNaN(lat) && !Double.isNaN(lon)) {
                o.put("lat", Math.round(lat * 1e6) / 1e6);
                o.put("lon", Math.round(lon * 1e6) / 1e6);
                if (!Double.isNaN(acc)) o.put("acc", Math.round(acc));
            }
            put(o, "kmh", d.get(0x0D));
            put(o, "rpm", d.get(0x0C));
            put(o, "lph", d.fuelLph);
            if (d.fuelSrc != null && !Double.isNaN(d.fuelLph)) o.put("fsrc", d.fuelSrc);
            put(o, "av", d.adapterVolt);
            JSONObject p = new JSONObject();
            for (int i = 0; i < 256; i++) if (d.has(i)) put(p, hex(i), d.get(i));
            o.put("pids", p);
            samples.put(o);
        } catch (Throwable ignored) { }
        if (samples.length() >= BATCH_MAX || now - batchStart >= BATCH_MS) flush();
    }

    // ---------------- nội bộ ----------------

    private int dsScore = -1, dsHarshAcc = 0, dsHarshBrk = 0, dsOverSec = 0, dsRpmHiSec = 0;
    private String dsDriver = null;

    /** 2.1.80 (T02): cập nhật tóm tắt điểm lái cho chuyến đang chạy (luồng chính). */
    void setDriveSummary(int score, int harshAcc, int harshBrk, int overSec, int rpmHiSec, String driver) {
        dsScore = score;
        dsHarshAcc = Math.max(0, harshAcc);
        dsHarshBrk = Math.max(0, harshBrk);
        dsOverSec = Math.max(0, overSec);
        dsRpmHiSec = Math.max(0, rpmHiSec);
        dsDriver = driver;
    }

    /** 2.1.80 (T02): đóng & đẩy sự kiện trip_end khi tắt máy (tránh mất summary nếu box mất nguồn). */
    void onTripStop(TripStats ts) {
        if (ObdLink.QA_DEMO || !active()) return;
        TripStats use = ts != null ? ts : lastTrip;
        if (use != null && (tripOpen || use.km > 0.05 || use.seconds() > 30)) {
            endTrip(System.currentTimeMillis(), use);
            flush();
        }
    }

    private void endTrip(long t, TripStats ts) {
        try {
            JSONObject o = new JSONObject();
            put(o, "max_kmh", ts.maxKmh);
            put(o, "max_rpm", ts.maxRpm);
            put(o, "km", ts.km);
            put(o, "liters", ts.liters);
            put(o, "sec", ts.seconds());
            put(o, "avg_l100", ts.avgL100());
            put(o, "best_0100", ts.best0100);
            put(o, "last_0100", ts.last0100);
            if (clusterOdo > 0) o.put("odo_end", clusterOdo);
            o.put("harsh_acc", dsHarshAcc);
            o.put("harsh_brk", dsHarshBrk);
            o.put("over_sec", dsOverSec);
            o.put("rpm_hi_sec", dsRpmHiSec);
            if (dsScore >= 0) o.put("score", dsScore);
            if (dsDriver != null && dsDriver.length() > 0) o.put("driver", dsDriver);
            addEvent(t, "trip_end", o);
        } catch (Throwable ignored) { }
        tripOpen = false;
        lastObdbAt = 0;
        dsScore = -1; dsHarshAcc = 0; dsHarshBrk = 0; dsOverSec = 0; dsRpmHiSec = 0; dsDriver = null;
    }

    private void addEvent(long t, String type, Object data) {
        try {
            JSONObject e = new JSONObject();
            e.put("t", t);
            e.put("type", type);
            if (data != null) e.put("data", data);
            events.put(e);
            if (batchStart == 0) batchStart = t;
        } catch (Throwable ignored) { }
    }

    private void resetBatch() {
        samples = new JSONArray();
        events = new JSONArray();
        batchStart = 0;
    }

    private static void put(JSONObject o, String k, double v) {
        if (Double.isNaN(v) || Double.isInfinite(v)) return;
        try { o.put(k, Math.round(v * 1000.0) / 1000.0); } catch (Throwable ignored) { }
    }

    private static String hex(int p) { return String.format(Locale.US, "%02X", p); }

    private void kick() {
        ex.execute(new Runnable() { @Override public void run() { drain(); } });
    }

    // ---- luồng nền ----

    private void writeBatch(JSONArray s, JSONArray e, Set<Integer> sup, long devT, String gpsJ) {
        try {
            JSONObject b = new JSONObject();
            if (gpsJ != null) b.put("gps", new JSONObject(gpsJ));
            b.put("batch_id", UUID.randomUUID().toString());
            b.put("vc", versionCode);
            b.put("device_time", devT);
            JSONArray sa = new JSONArray();
            for (int p : sup) sa.put(hex(p));
            b.put("supported", sa);
            b.put("samples", s);
            b.put("events", e);
            byte[] bytes = b.toString().getBytes("UTF-8");
            if (!dir.exists()) dir.mkdirs();
            trimQueue(bytes.length);
            File f = new File(dir, String.format(Locale.US, "%013d-%s.json", devT, UUID.randomUUID().toString().substring(0, 8)));
            FileOutputStream o = new FileOutputStream(f);
            try { o.write(bytes); } finally { o.close(); }
        } catch (Throwable ignored) { }
    }

    private File[] queue() {
        File[] fs = dir.listFiles();
        if (fs == null) return new File[0];
        List<File> l = new ArrayList<File>();
        for (File f : fs) if (f.getName().endsWith(".json")) l.add(f);
        File[] a = l.toArray(new File[0]);
        Arrays.sort(a, new Comparator<File>() {
            @Override public int compare(File x, File y) { return x.getName().compareTo(y.getName()); }
        });
        return a;
    }

    private void trimQueue(long incoming) {
        File[] q = queue();
        long total = incoming;
        for (File f : q) total += f.length();
        for (int i = 0; i < q.length && total > QUEUE_MAX; i++) {
            total -= q[i].length();
            q[i].delete();
        }
    }

    private void drain() {
        if (draining || !CloudClient.connected()) return;
        draining = true;
        try {
            for (File f : queue()) {
                if (!active() || !CloudClient.connected()) return;
                String json = read(f);
                if (json == null) { f.delete(); continue; }
                int code = CloudClient.uploadObd(json);
                if (code >= 200 && code < 300) { f.delete(); retryMs = RETRY_MIN; continue; }
                if (code == 401 || code == 413 || (code >= 400 && code < 500 && code != 429)) { f.delete(); continue; }
                // lỗi mạng / 5xx / 429 / 503 → giữ, thử lại sau 1–5 phút
                final long wait = retryMs;
                retryMs = Math.min(RETRY_MAX, retryMs * 2);
                ex.schedule(new Runnable() { @Override public void run() { drain(); } }, wait, TimeUnit.MILLISECONDS);
                return;
            }
        } finally {
            draining = false;
        }
    }

    private static String read(File f) {
        try {
            FileInputStream in = new FileInputStream(f);
            try {
                ByteArrayOutputStream bo = new ByteArrayOutputStream();
                byte[] buf = new byte[8192];
                int n;
                while ((n = in.read(buf)) > 0) bo.write(buf, 0, n);
                return bo.toString("UTF-8");
            } finally { in.close(); }
        } catch (Throwable t) {
            return null;
        }
    }
}

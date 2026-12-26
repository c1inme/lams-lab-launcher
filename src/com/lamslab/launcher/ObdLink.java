package com.lamslab.launcher;

import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothSocket;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Kết nối cục OBD2 ELM327 qua Bluetooth Classic (SPP). CHỈ ĐỌC xe: lệnh AT khởi tạo,
 * PID mode 01 và mode 03 (đọc mã lỗi). Không mạng. Mọi I/O ở 1 thread nền;
 * kết quả trả về luồng chính qua Handler (≤10 lần/s).
 * v2: Listener2 (ObdData). Listener (v1) vẫn được gọi nếu có, để build cũ không gãy.
 */
public final class ObdLink {
    public static final int IDLE = 0, CONNECTING = 1, CONNECTED = 2, ERROR = 3, WAITING = 4;
    public static final int MODE_PANEL = 0, MODE_HOME = 1;

    /** Chỉ bật tạm để chụp ảnh QA; PHẢI = false khi phát hành. */
    public static boolean QA_DEMO = false;

    /** API v1 (giữ để tương thích). */
    public interface Listener {
        void onState(int state, String msg);
        void onData(int kmh, int rpm, int coolant, double volt, boolean mil, int dtcCount);
        /** codes = null nếu không đọc được. */
        void onDtcs(List<String> codes);
    }

    /** Kết quả dò Mode 22 (chỉ đọc): mỗi dòng {hdr, cmd, resp, ms}. Gọi ở luồng chính, chỉ khi dò xong trọn vẹn. */
    public interface ProbeListener {
        void onProbe(List<String[]> rows, ObdParse.Listen listen);
    }

    /** API v2. */
    public interface Listener2 {
        void onState(int state, String msg);
        void onData(ObdData d);
        /** codes = null nếu không đọc được. */
        void onDtcs(List<String> codes);
    }

    private static final UUID SPP = UUID.fromString("00001101-0000-1000-8000-00805F9B34FB");
    private static final int MAX_TRIES = 3;
    private static final long RETRY_MS = 5000;
    private static final long[] BACKOFF_MS = {5000, 15000, 30000, 60000};
    private static final long EMIT_MS = 100;

    private final Listener l1;
    private final Listener2 l2;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Object lock = new Object();

    private Thread thread;
    private java.io.Closeable socket;   // BluetoothSocket (RFCOMM) hoặc BleObdTransport (2.1.26)
    private volatile android.content.Context bleCtx;
    private volatile String transportPref = "";
    private volatile Runnable bleOkCb;
    private int rfFails = 0;
    private volatile int gen = 0;           // đổi mỗi lần start/stop → bỏ qua callback cũ
    private volatile boolean wantDtcs = false;
    // 2.1.65: yêu cầu xoá mã lỗi (04) – chỉ chạy trong vòng lặp, qua clearDtcGuarded()
    private volatile boolean wantClear = false;
    /** 2.1.65 (QA): thời điểm bấm xoá – quá CLEAR_TTL_MS thì bỏ, không để yêu cầu treo sang phiên sau. */
    private volatile long clearAt = 0;
    private static final long CLEAR_TTL_MS = 10000;
    public static final int CLR_OK = 0, CLR_LEFT = 1, CLR_MOVING = 2, CLR_NORESP = 3;
    public interface ClearListener { void onClear(int result, List<String> after); }
    private volatile ClearListener clearListener;
    public void setClearListener(ClearListener c) { clearListener = c; }
    private volatile boolean autoDtcDone = false;
    private volatile boolean wantReset = false;
    private volatile boolean sessionOk = false;
    private volatile boolean bleBusy = false;   // 2.1.78
    /** 2.1.78: true khi đang nối GATT với cục OBD BLE (không quét BLE lúc này). */
    public boolean isBleBusy() { return bleBusy; }
    private volatile double pendingBest = Double.NaN;
    private volatile double dispL = CarProfile.get().car("engine_l", Fuel.DEFAULT_DISP_L), ve = CarProfile.get().car("ve", Fuel.DEFAULT_VE);   // 2.3.24: mặc định theo hồ sơ xe
    private volatile boolean wantProbe = false;
    private volatile ProbeListener probeListener;
    private int mode = MODE_PANEL;

    private final TripStats trip = new TripStats(); // chỉ thread nền đụng vào

    public ObdLink(Listener l) { this(l, null); }
    public ObdLink(Listener2 l) { this(null, l); }
    public ObdLink(Listener l1, Listener2 l2) {
        this.l1 = l1;
        this.l2 = l2;
    }

    /** Tương thích v1 = MODE_PANEL. */
    public void start(String mac) { start(mac, MODE_PANEL); }

    public void start(String mac, int mode) {
        stop();
        final int g;
        final Thread t;
        synchronized (lock) {
            g = ++gen;
            this.mode = mode;
            final String m = mac;
            final int md = mode;
            t = new Thread(new Runnable() {
                @Override public void run() {
                    if (QA_DEMO) demoLoop(g); else runLoop(g, m, md);
                }
            }, "obd-link");
            t.setDaemon(true);
            thread = t;
        }
        t.start();
    }

    /** Idempotent: đóng socket, dừng thread. */
    public void stop() {
        Thread t;
        java.io.Closeable s;
        synchronized (lock) {
            gen++;
            t = thread;
            s = socket;
            thread = null;
            socket = null;
        }
        wantDtcs = false;
        wantClear = false;   // 2.1.65 (QA): ngắt kết nối thì huỷ yêu cầu xoá mã lỗi
        wantDidScan = false;
        didScanCancel = true;
        wantClusterExt = false;
        clusterExtActive = false;
        clusterExtCancel = true;
        autoDtcDone = false;
        if (s != null) {
            try { s.close(); } catch (Throwable ignore) {}
        }
        if (t != null) t.interrupt();
    }

    public void requestDtcs() { wantDtcs = true; }

    /** 2.1.65: xin xoá mã lỗi. Chỉ đặt cờ; việc gửi "04" chỉ xảy ra trong clearDtcGuarded() khi xe đỗ. */
    public void requestClearDtcs() { clearAt = System.currentTimeMillis(); wantClear = true; }

    /** Xoá thống kê chuyến (giữ best 0–100). */
    public void resetTrip() { wantReset = true; }

    /** Nạp best 0–100 đã lưu (prefs obd_best_0100). */
    public void setBest0100(double s) { pendingBest = s; }

    /** Dung tích động cơ (L) và VE cho ước lượng tiêu hao khi xe không có PID 10/5E. */
    public void setEngine(double dispLiters, double volumetricEff) {
        dispL = dispLiters > 0 ? dispLiters : CarProfile.get().car("engine_l", Fuel.DEFAULT_DISP_L);
        ve = volumetricEff > 0 ? volumetricEff : CarProfile.get().car("ve", Fuel.DEFAULT_VE);
    }

    /** Bật cờ dò Mode 22 (chỉ đọc, 1 lần/ngày – HomeActivity quyết định). Chỉ chạy khi xe đứng yên, không chạy ở QA_DEMO. */
    public void setWantProbe(boolean on) { wantProbe = on && !yieldOn; }   // 2.3.35: nhường cổng → không dò

    /** 2.1.24: bật/tắt đọc thân xe (770 BC03/BC06, chỉ đọc). Mặc định bật. */
    /** 2.1.39/2.1.41: ghi thô các hộp riêng hãng (ObdParse.RAW_PLAN) xoay vòng ~10 s/hộp, chỉ báo khi chuỗi đổi;
     *  hộp nào 3 lượt liền không trả lời → bỏ hộp đó tới hết phiên. CHỈ ĐỌC (mode 22). */
    public interface HvacListener { void onHvac(String hdr, String cmd, String payload); }

    /** 2.1.60: "Nghe CAN" – CHỈ NGHE (ELM ATMA, chế độ im lặng). json = CanListen.toJson; done = hết giờ nghe. */
    public interface CanListener { void onCan(String json, int frames, int ids, boolean done); }
    private volatile CanListener canListener;
    private volatile long canUntil;
    public void setCanListener(CanListener l) { canListener = l; }
    public void listenCan(long ms) { if (yieldOn && ms > 0) return; canUntil = ms > 0 ? System.currentTimeMillis() + ms : 0; if (ms <= 0) journey = false; }
    /** 2.1.89/2.1.90: "Dò cả chuyến" = nghe CAN cửa sổ 5 s + mỗi 4 phút một lượt hỏi CHỈ ĐỌC (JOURNEY_PLAN), kể cả khi xe chạy. */
    private volatile boolean journey;
    private volatile long nextSweep;
    public int sweeps;
    public void listenJourney(long ms) { if (yieldOn) return; sweeps = 0; journey = true; nextSweep = System.currentTimeMillis() + 60000; canUntil = System.currentTimeMillis() + ms; }
    public boolean journeyOn() { return journey && canListening(); }
    public boolean canListening() { return canUntil > System.currentTimeMillis(); }

    /** 2.1.91: "Quét mã sâu" (DID scan, CHỈ ĐỌC) khi xe đỗ yên & A6 "Quét chậm khi chạy" (4 hộp không an toàn). */
    public interface DidScanListener {
        void onProgress(String hdr, int done, int total, int found);
        void onChunk(String json);
        void onDone(int ecus, int found, boolean aborted);
        void onCursor(DidScan.Cursor cursor);
        void onDriveDone(int found);
    }
    private volatile DidScanListener didScanListener;
    private volatile boolean wantDidScan;
    private volatile boolean didScanActive;
    private volatile boolean didScanCancel;
    private volatile boolean driveScanOn;
    private volatile DidScan.Cursor driveCursor;
    private volatile boolean driveTouched;
    private long lastDriveStep;
    private final Object driveChunkLock = new Object();
    private final DidScan.DriveChunkBuf driveChunk = new DidScan.DriveChunkBuf();
    public void setDidScanListener(DidScanListener l) { didScanListener = l; }
    public void startDidScan() { if (yieldOn) return; didScanCancel = false; wantDidScan = true; }
    public void stopDidScan() {
        didScanCancel = true;
        if (wantDidScan && !didScanActive) {
            wantDidScan = false;
            postDidDone(gen, 0, 0, true);
        }
    }
    public boolean didScanning() { return wantDidScan || didScanActive; }
    /** A6: bật/tắt quét chậm khi chạy (chỉ 4 hộp không an toàn) kèm con trỏ khôi phục từ prefs didscan_cursor. */
    public void setDriveDidScan(boolean on, DidScan.Cursor cur) {
        synchronized (driveChunkLock) {
            if (cur != null) driveCursor = cur;
            driveScanOn = on && !yieldOn && (driveCursor == null || !driveCursor.done());
        }
    }
    public boolean driveDidScanning() { return driveScanOn; }

    /** 2.2.4: Dò phiên mở rộng 7C6 (cụm đồng hồ, chỉ khi xe đỗ) theo khuôn đường 04 có rào. */
    public static final int CLU_EXT_OK = 0, CLU_EXT_MOVING = 1, CLU_EXT_DENIED = 2, CLU_EXT_ABORTED = 3;
    public interface ClusterExtListener {
        void onProgress(int done, int total, int found);
        void onDone(int status, String detail, Map<String, String> pos, Map<String, Integer> neg,
                    List<ClusterExt.Match> matches, String eventJson);
    }
    private static final long CLU_EXT_TTL_MS = 15000L;
    private volatile ClusterExtListener clusterExtListener;
    private volatile boolean wantClusterExt;
    private volatile boolean clusterExtActive;
    private volatile boolean clusterExtCancel;
    private volatile double clusterExtAvg = Double.NaN;
    private volatile double clusterExtDte = Double.NaN;
    private volatile long clusterExtAt = 0L;
    public void setClusterExtListener(ClusterExtListener l) { clusterExtListener = l; }
    /** Xin dò phiên mở rộng 7C6. Chỉ đặt cờ; việc gửi lệnh chỉ xảy ra trong runClusterExt() khi tốc độ = 0. */
    public void requestClusterExt(double avgL100, double dteKm) {
        if (yieldOn) return;   // 2.3.35: nhường cổng
        clusterExtAvg = avgL100;
        clusterExtDte = dteKm;
        clusterExtCancel = false;
        clusterExtAt = System.currentTimeMillis();
        wantClusterExt = true;
    }
    public void cancelClusterExt() {
        clusterExtCancel = true;
        if (wantClusterExt && !clusterExtActive) {
            wantClusterExt = false;
            postClusterExtDone(gen, CLU_EXT_ABORTED, "Đã huỷ", null, null, null, null);
        }
    }
    public boolean clusterExtRunning() { return wantClusterExt || clusterExtActive; }
    public boolean driveDidScanTouched() { return driveTouched; }
    public void clearDriveDidScanTouched() { driveTouched = false; }
    public DidScan.Cursor driveDidScanCursor() {
        synchronized (driveChunkLock) {
            return driveCursor;
        }
    }
    /** A6 / 2.1.96 (A1): rút & xoá phần đoạn CHƯA phát của hộp hiện tại (an toàn gọi từ luồng chính khi tắt khoá/tắt công tắc). */
    public String flushDriveDidScan() {
        synchronized (driveChunkLock) {
            return driveChunk.flush(System.currentTimeMillis());
        }
    }
    private volatile HvacListener hvacListener;
    public void setHvacListener(HvacListener l) { hvacListener = l; }
    private volatile boolean hvacOn = true;
    public void setHvacOn(boolean on) { hvacOn = on; }
    private boolean hvacOff;
    private int hvacIdx;
    private int[] rawFails = new int[0];   // 2.3.23: kích thước theo raw_plan của hồ sơ hiện hành (đổi hồ sơ → đặt lại)
    /** 2.3.24 (T04): nhịp vòng đọc thô (raw_plan) theo hồ sơ xe – requests.hvac.period_ms (Seltos 5000). */
    private static final long RAW_INTERVAL_MS_DEFAULT = 5000;
    private static long rawIntervalMs() { return CarProfile.get().periodMs("hvac", RAW_INTERVAL_MS_DEFAULT); }
    private long lastHvac;
    private final java.util.Map<String, String> hvacLast = new java.util.HashMap<String, String>();

    private void readHvac(InputStream in, OutputStream out, int g, boolean stopped) throws Exception {
        lastHvac = System.currentTimeMillis();
        if (QA_DEMO || !hvacOn || hvacOff || ecus == null || !alive(g)) return;
        String[][] rawPlan = CarProfile.get().plan("raw_plan");   // 2.3.23: hồ sơ hiện hành (máy chủ đẩy thì áp dụng ngay)
        if (rawFails.length != rawPlan.length) { rawFails = new int[rawPlan.length]; hvacIdx = 0; }
        int n = rawPlan.length, k = -1;
        boolean anyAlive = false;
        for (int t = 0; t < n; t++) {
            int j = (hvacIdx + t) % n;
            if (rawFails[j] >= 3) continue;
            anyAlive = true;
            if (!stopped && ObdParse.rawStoppedOnly(rawPlan[j][0])) continue;
            k = j;
            break;
        }
        if (k < 0) { if (!anyAlive) hvacOff = true; return; }
        hvacIdx = (k + 1) % n;
        String[] plan = rawPlan[k];
        String back = engineHdr != null ? engineHdr : (bcastHdr != null ? bcastHdr : "7DF");
        try {
            send(in, out, "ATSH " + plan[0], 1500, g);
            boolean any = false;
            for (int i = 1; i < plan.length; i++) {
                String c = plan[i];
                String pl = ObdParse.hvacPayload(send(in, out, c, 1500, g), c);
                if (pl == null) continue;
                any = true;
                String key = plan[0] + c;
                if (!pl.equals(hvacLast.get(key))) {
                    hvacLast.put(key, pl);
                    HvacListener l = hvacListener;
                    if (l != null) l.onHvac(plan[0], c, pl);
                }
            }
            if (any) rawFails[k] = 0; else rawFails[k]++;
        } finally {
            try { send(in, out, "ATSH " + back, 1500, g); } catch (InterruptedException ie) { throw ie; } catch (Throwable ignore) { }
        }
    }

    // ===== Chế độ "Nhường cổng OBD cho KiaConnect" – mặc định TẮT =====
    private volatile boolean yieldOn;
    private volatile boolean released;
    private final ObdYield yieldGate = new ObdYield();
    private static final long YIELD_ATRV_MS = 30000L;

    public boolean isYield() { return yieldOn; }
    public boolean isReleased() { return yieldOn && released; }

    /** Bật/tắt nhường cổng: bật → huỷ mọi yêu cầu quét sâu đang chờ; tắt → bỏ trạng thái nhả. */
    public void setYield(boolean on) {
        yieldOn = on;
        yieldGate.reset();
        if (!on) { released = false; return; }
        wantProbe = false;
        canUntil = 0; journey = false;
        driveScanOn = false;
        if (wantDidScan && !didScanActive) { wantDidScan = false; postDidDone(gen, 0, 0, true); }
        didScanCancel = true;
        cancelClusterExt();
        WizardListener wl = wizPending;
        if (wl != null) { wizPending = null; postWizDone(gen, wl, new ArrayList<SignalWizard.Step>(), new ArrayList<SignalWizard.ScanRow>(), WIZ_MOVING); }
    }

    /** HomeActivity điều khiển: true = nhả cổng (không gửi lệnh nào lên bus, chỉ ATRV mỗi 30 s). */
    public void setReleased(boolean r) { released = yieldOn && r; }

    /** Đọc riêng theo bảng gap (ObdYield): cho phép thì đánh dấu luôn. Không nhường → luôn true. */
    private boolean yieldPass(String hdr) {
        if (!yieldOn) return true;
        long now = System.currentTimeMillis();
        if (!yieldGate.allow(hdr, now)) return false;
        yieldGate.mark(hdr, now);
        return true;
    }

    /** Khi nhường chỉ còn 2 lệnh riêng từ raw_plan – TCU (7E1, số P/N/D + ATF) và MDPS (7D4 220101, góc lái) – theo bảng gap; điều hoà/7E0/7D1 tắt. Luôn báo listener (không lọc trùng) để HomeActivity giữ dữ liệu tươi. */
    private void readYieldRaw(InputStream in, OutputStream out, int g) throws Exception {
        if (QA_DEMO || !alive(g)) return;
        String[] keys = {"mdps", "tcu"};
        String back = engineHdr != null ? engineHdr : (bcastHdr != null ? bcastHdr : "7DF");
        boolean touched = false;
        try {
            for (String k : keys) {
                CarProfile cp = CarProfile.get();
                String h = cp.hdr(k), c = cp.cmd(k);
                if (h.length() != 3 || c.length() == 0 || !yieldPass(h)) continue;
                touched = true;
                send(in, out, "ATSH " + h, 1500, g);
                String pl = ObdParse.hvacPayload(send(in, out, c, 1500, g), c);
                if (pl == null) continue;
                HvacListener l = hvacListener;
                if (l != null) l.onHvac(h, c, pl);
            }
        } finally {
            if (touched) { try { send(in, out, "ATSH " + back, 1500, g); } catch (InterruptedException ie) { throw ie; } catch (Throwable ignore) { } }
        }
    }

    /** Trạng thái NHẢ: chỉ ATRV (đọc chân 16 nội bộ ELM, không lên bus) mỗi 30 s; máy nổ (≥13,0 V) hoặc HomeActivity bỏ nhả → thoát. */
    private void yieldIdle(InputStream in, OutputStream out, int g) throws Exception {
        postState(g, WAITING, "Nhường KiaConnect");
        long last = 0;
        while (alive(g) && yieldOn && released) {
            long now = System.currentTimeMillis();
            if (last == 0 || now - last >= YIELD_ATRV_MS) {
                last = now;
                double v = ObdParse.voltage(send(in, out, "ATRV", 3000, g));
                if (v >= 0 && ObdYield.wake(v)) { released = false; break; }
            }
            Thread.sleep(500);
        }
        if (alive(g) && yieldOn) postState(g, CONNECTED, "Đã kết nối");
    }

    // ===== 2.3.15: quét cửa sau tắt máy – kết nối lại mỗi ~5 s, CHỈ đọc khối thân xe (không PID, không odo/OBDb) =====
    public interface ParkListener { void onParkBody(BodyState b); }
    private volatile boolean parkScan;
    private volatile int parkTries, parkOk;
    private volatile long parkLastOkAt;
    private volatile ParkListener parkL;
    public void setParkListener(ParkListener l) { parkL = l; }
    /** Bật/tắt quét sau tắt máy (HomeActivity bật khi ParkAlert.scanActive, tắt khi ign bật hoặc quá 15 phút). Bật mới → đặt lại bộ đếm. */
    public void setParkScan(boolean on) {
        if (on && !parkScan) { parkTries = 0; parkOk = 0; parkLastOkAt = 0; }
        parkScan = on;
    }
    public boolean parkScan() { return parkScan; }
    public int parkTries() { return parkTries; }
    public int parkOk() { return parkOk; }
    public long parkLastOkAt() { return parkLastOkAt; }

    private void postPark(final int g, final BodyState b) {
        main.post(new Runnable() { @Override public void run() {
            ParkListener l = parkL;
            if (g == gen && l != null) l.onParkBody(b);
        } });
    }

    /** Phiên quét sau tắt máy: ATSP6 (CAN 11-bit 500k) rồi đọc thân xe ~3 s/lần; 3 lượt liền không trả lời → thoát để kết nối lại. */
    private void parkSession(InputStream in, OutputStream out, int g) throws Exception {
        send(in, out, "ATSP6", 3000, g);
        engineHdr = null; bcastHdr = null; ecus = null;
        bodyGate.reset(); lastBodyRead = 0;
        hazLatch.reset(); seatLatch.reset(); sunFails = 0; sunLast = false; lockFails = 0; curLocked = null; resetLamps();
        int miss = 0;
        while (alive(g) && parkScan) {
            if (yieldOn && released) { yieldIdle(in, out, g); break; }   // 2.3.35: nhả cổng
            bodyGate.reset(); bodyCur = null;
            readBody(in, out, g);
            if (bodyCur == null && yieldOn) { Thread.sleep(500); continue; }   // 2.3.35: nhường – lượt này bị gap chặn (chưa đọc)
            BodyState b = bodyCur;
            if (b != null && b.valid) {
                miss = 0;
                parkOk++; parkLastOkAt = System.currentTimeMillis();
                sessionOk = true;
                postPark(g, b);
            } else if (++miss >= 3) throw new IOException("quét sau tắt máy: xe không trả lời");
            for (int i = 0; i < 6 && alive(g) && parkScan; i++) Thread.sleep(500);
        }
        if (alive(g) && yieldOn && released) yieldIdle(in, out, g);   // 2.3.35: HomeActivity vừa nhả cổng → ở yên, không kết nối lại (ATZ/ATSP0 lên bus)
        if (alive(g)) throw new IOException("kết thúc quét sau tắt máy");   // về vòng kết nối thường
    }

    private volatile boolean bodyOn = true;
    public void setBodyOn(boolean on) { bodyOn = on; if (!on) bodyCur = null; }

    // ===== 2.2.3: OBDb Seltos (chỉ đọc, ghép khe ≤300 ms/vòng, overlay lưu ở files/obdb_overlay.json) =====
    public static final int OBDB_MODEL_YEAR = 2023;
    public static final String OBDB_OVERLAY_FILE = "obdb_overlay.json";
    private static final long OBDB_SLOT_BUDGET_MS = 300L;
    public static final long OBDB_MIN_MAX_AGE_MS = 30_000L;

    /** Hạn tuổi tối đa (ms) cho 1 tín hiệu OBDb: max(3 * freq, 30 s). */
    public static long obdbMaxAgeMs(double freqSec) {
        long byFreq = (freqSec > 0.0 && !Double.isNaN(freqSec) && !Double.isInfinite(freqSec))
                ? Math.round(freqSec * 3.0 * 1000.0) : 0L;
        return Math.max(byFreq, OBDB_MIN_MAX_AGE_MS);
    }

    /** Giá trị giải mã gần nhất của 1 tín hiệu OBDb (kèm thời điểm và hạn tuổi). */
    public static final class ObdbValue {
        public final double value;
        public final String label;
        public final long ts;
        public final long maxAgeMs;

        public ObdbValue(double value, String label, long ts) {
            this(value, label, ts, OBDB_MIN_MAX_AGE_MS);
        }

        public ObdbValue(double value, String label, long ts, long maxAgeMs) {
            this.value = value;
            this.label = label;
            this.ts = ts;
            this.maxAgeMs = maxAgeMs >= OBDB_MIN_MAX_AGE_MS ? maxAgeMs : OBDB_MIN_MAX_AGE_MS;
        }

        public boolean isFresh(long nowMs) {
            return ts > 0L && (nowMs - ts) <= maxAgeMs;
        }
    }

    private volatile boolean obdbOn = true;
    private final Object obdbLock = new Object();
    private volatile ObdbGlossary obdbGlossary;
    private volatile ObdbPoller obdbPoller;
    private volatile boolean obdbBleMode = false;
    private final ConcurrentHashMap<String, ObdbValue> obdbValues = new ConcurrentHashMap<String, ObdbValue>();
    /** Số lần hỏi liên tiếp không ra giá trị, theo id tín hiệu (0 = lần hỏi gần nhất có giá trị). */
    private final ConcurrentHashMap<String, Integer> obdbMiss = new ConcurrentHashMap<String, Integer>();
    public int obdbMiss(String id) { Integer n = id == null ? null : obdbMiss.get(id); return n == null ? 0 : n; }
    private void obdbMissAll(ObdbGlossary.ObdbCommand c) {
        if (c == null) return;
        for (int i = 0; i < c.signals.size(); i++) { String id = c.signals.get(i).id; obdbMiss.put(id, obdbMiss(id) + 1); }
    }
    private final ConcurrentHashMap<String, byte[]> obdbFrames = new ConcurrentHashMap<String, byte[]>();
    private final ConcurrentHashMap<String, Long> obdbCmdOkAt = new ConcurrentHashMap<String, Long>();
    private String obdbCursorKey = null;

    /** Bật/tắt khe poll OBDb (mặc định bật cho Seltos). */
    public void setObdbOn(boolean on) { obdbOn = on; }
    public boolean isObdbOn() { return obdbOn; }

    /** Danh mục OBDb đã nạp (tự nạp từ assets/obdb + files/obdb_overlay.json khi có Context). */
    public ObdbGlossary obdbGlossary() {
        return ensureObdbLoaded(bleCtx);
    }

    /** Nạp lại glossary + overlay (gọi sau khi lưu files/obdb_overlay.json). */
    public ObdbGlossary reloadObdbGlossary() {
        android.content.Context ctx = bleCtx;
        if (ctx == null) return obdbGlossary;
        ObdbGlossary g = loadObdbGlossaryFromContext(ctx);
        if (g != null) {
            synchronized (obdbLock) {
                obdbGlossary = g;
                obdbPoller = new ObdbPoller(g, obdbBleMode);
            }
        }
        return obdbGlossary;
    }

    /** 2.3.4: yêu cầu đọc lại NGAY các tín hiệu OBDb (vòng poll kế tiếp sẽ gửi lệnh chứa chúng). Trả số nhóm lệnh được đánh dấu. */
    public int requestObdbRefresh(String... signalIds) {
        ObdbPoller p = obdbPoller;
        return p == null ? 0 : p.forceDue(signalIds);
    }

    /** Bản sao các tín hiệu OBDb còn tươi (bỏ giá trị cũ hơn max(3*freq, 30 s)). */
    public Map<String, ObdbValue> obdbLatest() {
        return obdbLatest(System.currentTimeMillis());
    }

    /** Bản sao các tín hiệu OBDb còn tươi tại thời điểm nowMs (bỏ giá trị cũ hơn max(3*freq, 30 s)). */
    public Map<String, ObdbValue> obdbLatest(long nowMs) {
        Map<String, ObdbValue> out = new LinkedHashMap<String, ObdbValue>();
        for (Map.Entry<String, ObdbValue> e : obdbValues.entrySet()) {
            ObdbValue v = e.getValue();
            if (v != null && v.isFresh(nowMs)) {
                out.put(e.getKey(), v);
            }
        }
        return out;
    }

    /** Bản chụp sâu payload thô OBDb (cmdKey -> byte[]) phục vụ ObdbDiff. */
    public Map<String, byte[]> obdbSnapshot() {
        Map<String, byte[]> out = new LinkedHashMap<String, byte[]>();
        for (Map.Entry<String, byte[]> e : obdbFrames.entrySet()) {
            byte[] b = e.getValue();
            if (e.getKey() != null && b != null) {
                out.put(e.getKey(), Arrays.copyOf(b, b.length));
            }
        }
        return out;
    }

    /** Kiểm tra 1 nhóm lệnh OBDb đã từng phản hồi dương trong phiên hiện tại chưa. */
    public boolean obdbCmdResponded(String cmdKey) {
        return cmdKey != null && obdbCmdOkAt.containsKey(cmdKey);
    }

    private ObdbGlossary ensureObdbLoaded(android.content.Context ctx) {
        ObdbGlossary cur = obdbGlossary;
        if (cur != null || ctx == null) return cur;
        ObdbGlossary loaded = loadObdbGlossaryFromContext(ctx);
        if (loaded == null) return null;
        synchronized (obdbLock) {
            if (obdbGlossary == null) {
                obdbGlossary = loaded;
                if (obdbPoller == null) obdbPoller = new ObdbPoller(loaded, obdbBleMode);
            }
            return obdbGlossary;
        }
    }

    private static ObdbGlossary loadObdbGlossaryFromContext(android.content.Context ctx) {
        try {
            String json = readAssetUtf8(ctx, "obdb/kia_seltos.json");
            if (json == null || json.isEmpty()) return null;
            String csv = readAssetUtf8(ctx, "obdb/kia_seltos_glossary.csv");
            String overlay = readFileUtf8(new File(ctx.getFilesDir(), OBDB_OVERLAY_FILE));
            return ObdbGlossary.load(json, csv, overlay, OBDB_MODEL_YEAR);
        } catch (Throwable t) {
            Log.w("ObdLink", "Không nạp được glossary OBDb: " + t.getMessage());
            return null;
        }
    }

    private static String readAssetUtf8(android.content.Context ctx, String path) {
        InputStream in = null;
        try {
            in = ctx.getAssets().open(path);
            return readStreamUtf8(in);
        } catch (Throwable t) {
            return null;
        } finally {
            if (in != null) try { in.close(); } catch (Throwable ignore) { }
        }
    }

    private static String readFileUtf8(File f) {
        if (f == null || !f.isFile()) return null;
        InputStream in = null;
        try {
            in = new FileInputStream(f);
            return readStreamUtf8(in);
        } catch (Throwable t) {
            return null;
        } finally {
            if (in != null) try { in.close(); } catch (Throwable ignore) { }
        }
    }

    private static String readStreamUtf8(InputStream in) throws IOException {
        ByteArrayOutputStream bo = new ByteArrayOutputStream();
        byte[] buf = new byte[4096];
        int n;
        while ((n = in.read(buf)) > 0) bo.write(buf, 0, n);
        return new String(bo.toByteArray(), "UTF-8");
    }

    /** 2.2.3: khe poll OBDb trong vòng đọc chính (giới hạn ≤300 ms/vòng, kiểm whitelist trước send, trả header như readClusterOdo). */
    private void readObdbSlot(InputStream in, OutputStream out, int g) throws Exception {
        if ((!obdbOn && !yieldOn) || QA_DEMO || !alive(g)) return;   // 2.3.35: nhường vẫn chạy đúng lệnh nhiệt độ 7B3
        ObdbPoller poller;
        synchronized (obdbLock) {
            if (obdbPoller == null && bleCtx != null) {
                ObdbGlossary gl = ensureObdbLoaded(bleCtx);
                if (gl != null) obdbPoller = new ObdbPoller(gl, obdbBleMode);
            }
            poller = obdbPoller;
        }
        if (poller == null) return;
        long t0 = System.currentTimeMillis();
        List<ObdbPoller.PollItem> items = poller.dueItems(t0);
        if (yieldOn) {   // chế độ nhường – chỉ 7B3 220100 (SELTOS_TEMP_INT/EXT) mỗi 10 s, mọi lệnh OBDb khác tắt
            List<ObdbPoller.PollItem> only = new ArrayList<ObdbPoller.PollItem>();
            for (ObdbPoller.PollItem it : items) if ("7B3".equalsIgnoreCase(it.command.hdr) && "220100".equals(it.command.requestHex())) only.add(it);
            items = only;
            if (items.isEmpty() || !yieldPass("7B3")) return;
        }
        if (items.isEmpty()) return;

        int startIdx = 0;
        if (obdbCursorKey != null) {
            for (int i = 0; i < items.size(); i++) {
                if (items.get(i).command.key().compareTo(obdbCursorKey) > 0) {
                    startIdx = i;
                    break;
                }
            }
        }

        String back = engineHdr != null ? engineHdr : (bcastHdr != null ? bcastHdr : "7DF");
        ObdbGlossary.ObdbCommand prevCmd = null;
        boolean touchedHeader = false;
        boolean usedFcm1 = false;
        int ran = 0;
        try {
            for (int k = 0; k < items.size(); k++) {
                if (!alive(g)) break;
                long now = System.currentTimeMillis();
                long elapsed = now - t0;
                if (ran > 0 && elapsed >= OBDB_SLOT_BUDGET_MS) break;

                ObdbGlossary.ObdbCommand c = items.get((startIdx + k) % items.size()).command;
                String req = c.requestHex();
                if (!ObdParse.isAllowedCommand(req)) {
                    Log.w("ObdLink", "OBDb bỏ lệnh bị chặn: " + req);
                    poller.markDone(c, false, now);
                    continue;
                }

                List<String> atSetup = ObdbHeader.setup(prevCmd, c);
                boolean blockedAt = false;
                for (int i = 0; i < atSetup.size(); i++) {
                    String at = atSetup.get(i);
                    if (!ObdParse.isAllowedCommand(at)) {
                        Log.w("ObdLink", "OBDb bỏ lệnh AT bị chặn: " + at);
                        blockedAt = true;
                        break;
                    }
                }
                if (blockedAt) {
                    poller.markDone(c, false, now);
                    continue;
                }

                for (int i = 0; i < atSetup.size(); i++) {
                    if (!alive(g)) break;
                    send(in, out, atSetup.get(i), 300, g);
                    touchedHeader = true;
                }
                if (!alive(g)) break;
                if (c.fcm1) usedFcm1 = true;

                long left = OBDB_SLOT_BUDGET_MS - (System.currentTimeMillis() - t0);
                int reqTimeout = ran == 0 ? 300 : (int) Math.max(120L, Math.min(300L, left));
                String resp = send(in, out, req, reqTimeout, g);
                prevCmd = c;
                obdbCursorKey = c.key();
                ran++;

                long doneAt = System.currentTimeMillis();
                boolean ok = !ObdbPoller.isErrorResponse(resp);
                byte[] payload = ok ? ObdbSignal.extractPayload(resp, c.svc, c.did) : null;
                if (payload != null) {
                    poller.markDone(c, true, doneAt);
                    obdbFrames.put(c.key(), payload);
                    obdbCmdOkAt.put(c.key(), doneAt);
                    decodeObdbCommand(c, payload, resp, doneAt);
                } else {
                    poller.markDone(c, false, doneAt);
                    obdbMissAll(c);   // 2.3.28
                }
            }
        } finally {
            poller.resetHeader();
            if (touchedHeader) {
                if (usedFcm1 && ObdParse.isAllowedCommand("ATFCSM0")) {
                    try { send(in, out, "ATFCSM0", 1500, g); } catch (InterruptedException ie) { throw ie; } catch (Throwable ignore) { }
                }
                if (ObdParse.isAllowedCommand("ATAR")) {
                    try { send(in, out, "ATAR", 1500, g); } catch (InterruptedException ie) { throw ie; } catch (Throwable ignore) { }
                }
                String backCmd = "ATSH " + back;
                if (ObdParse.isAllowedCommand(backCmd)) {
                    try { send(in, out, backCmd, 1500, g); } catch (InterruptedException ie) { throw ie; } catch (Throwable ignore) { }
                }
            }
        }
    }

    private void decodeObdbCommand(ObdbGlossary.ObdbCommand c, byte[] payload, String rawResp, long now) {
        if (c == null || payload == null) return;
        long maxAgeMs = obdbMaxAgeMs(c.freq);
        for (int i = 0; i < c.signals.size(); i++) {
            ObdbSignal sig = c.signals.get(i);
            double v = sig.decode(payload);
            String lbl = sig.decodeLabel(payload);
            if (!Double.isNaN(v) || lbl != null) {
                obdbValues.put(sig.id, new ObdbValue(v, lbl, now, maxAgeMs));
                obdbMiss.put(sig.id, 0);   // 2.3.28
            } else obdbMiss.put(sig.id, obdbMiss(sig.id) + 1);
        }
        // Đồng bộ mức xăng (lít) từ 7C6 22B002 sang clusterFuelL khi OBDb đọc được
        if (CarProfile.get().hdr("cluster").equals(c.hdr) && CarProfile.get().cmd("cluster").equals(c.svc + c.did) && rawResp != null) {   // 2.3.23: 7C6 22B002 theo hồ sơ
            double fL = ObdParse.parseClusterFuelL(rawResp);
            if (!Double.isNaN(fL)) {
                clusterFuelL = fL;
                clusterFuelAt = now;
            }
        }
    }

    /** 2.2.3: danh sách lệnh ưu tiên từ glossary cho "Quét mã sâu" (đang suspected hoặc chưa từng phản hồi, chỉ 22/21). */
    private List<ObdbGlossary.ObdbCommand> obdbPriorityFor(String hdr) {
        List<ObdbGlossary.ObdbCommand> out = new ArrayList<ObdbGlossary.ObdbCommand>();
        ObdbGlossary gl = ensureObdbLoaded(bleCtx);
        if (gl == null || hdr == null) return out;
        String h = hdr.trim().toUpperCase(Locale.ROOT);
        Set<String> seenReq = new HashSet<String>();
        for (ObdbGlossary.ObdbCommand c : gl.activeCommands()) {
            if (!h.equals(c.hdr)) continue;
            if (!"22".equals(c.svc) && !"21".equals(c.svc)) continue;
            boolean suspected = ObdbGlossary.STATUS_SUSPECTED.equals(c.status);
            boolean unseen = !obdbCmdOkAt.containsKey(c.key());
            if (!suspected && !unseen) continue;
            String req = c.requestHex();
            if (!ObdParse.isAllowedCommand(req)) continue;
            if (seenReq.add(req)) out.add(c);
        }
        return out;
    }

    public void setProbeListener(ProbeListener pl) { probeListener = pl; }

    // ---- "Thử tín hiệu xe" (SignalWizard): Pha 0 dò mã + 14 bước × 6 s, CHỈ ĐỌC ----
    public static final int WIZ_OK = 0, WIZ_CANCELLED = 1, WIZ_MOVING = 2, WIZ_ERROR = 3;

    public interface WizardListener {
        /** endAtMs: System.currentTimeMillis() lúc bước kết thúc (để đếm ngược). Luồng chính. */
        void onStep(int idx, int total, String id, String label, String hint, long endAtMs);
        /** Pha 0 dò mã: đã gửi done/total lệnh. Luồng chính. */
        void onScan(int done, int total);
        void onDone(List<SignalWizard.Step> steps, List<SignalWizard.ScanRow> scan, int status);
    }

    private volatile WizardListener wizPending;
    private volatile boolean wizCancel = false, wizSkip = false, wizFast = false, wizNext = false;

    /** Xếp yêu cầu chạy; vòng chính của ObdLink sẽ chạy khi xe đứng yên (0D = 0). */
    public void startWizard(WizardListener l) { startWizard(l, false); }
    /** fast=true: chế độ NHANH (6 DID xoay vòng, bước 8 s, không pha dò); false: dò đầy đủ (v2). */
    public void startWizard(WizardListener l, boolean fast) { if (yieldOn) return; wizCancel = false; wizSkip = false; wizNext = false; wizFast = fast; wizPending = l; }
    public void cancelWizard() { wizCancel = true; }
    public void skipWizardStep() { wizSkip = true; }
    /** Chế độ nhanh: người dùng bấm "Xong" → kết thúc bước hiện tại, sang bước kế. */
    public void nextWizardStep() { wizNext = true; }

    // ---------------- nội bộ ----------------

    private boolean alive(int g) {
        return g == gen && !Thread.currentThread().isInterrupted();
    }

    private void postState(final int g, final int st, final String msg) {
        main.post(new Runnable() {
            @Override public void run() {
                if (g != gen) return;
                if (l1 != null) l1.onState(st, msg);
                if (l2 != null) l2.onState(st, msg);
            }
        });
    }

    private void postDtcs(final int g, final List<String> codes) {
        main.post(new Runnable() {
            @Override public void run() {
                if (g != gen) return;
                if (l1 != null) l1.onDtcs(codes);
                if (l2 != null) l2.onDtcs(codes);
            }
        });
    }

    private void postData(final int g, final ObdData d) {
        main.post(new Runnable() {
            @Override public void run() {
                if (g != gen) return;
                if (l2 != null) l2.onData(d);
                if (l1 != null) {
                    double volt = !Double.isNaN(d.adapterVolt) ? d.adapterVolt : d.get(0x42);
                    l1.onData(iv(d.get(0x0D)), iv(d.get(0x0C)), iv(Math.max(0, d.get(0x05))),
                            Double.isNaN(volt) ? -1 : volt, d.mil, d.dtcCount);
                }
            }
        });
    }

    private static int iv(double x) { return Double.isNaN(x) ? -1 : (int) Math.round(x); }

    private void applyPending() {
        if (wantReset) { wantReset = false; trip.reset(); }
        double b = pendingBest;
        if (!Double.isNaN(b)) { pendingBest = Double.NaN; trip.setBest(b); }
    }

    private ObdData snapshot(double[] val, Set<Integer> sup, boolean mil, int cnt, double atrv) {
        double est = estimate(val);
        double lph = Fuel.lph(val[0x5E], val[0x10], est);
        double l100 = Fuel.l100(lph, val[0x0D]);
        long odo = odoOnce;
        odoOnce = -1;
        ObdData d = new ObdData(val, sup, mil, cnt, atrv, lph, l100, trip, Fuel.source(val[0x5E], val[0x10], est), ecus, engineHdr, odo, bodyOn ? bodyCur : null);
        double cf = clusterFuel();
        if (!Double.isNaN(cf)) {
            double p2f = d.get(0x2F);
            if (Double.isNaN(p2f) || p2f <= 0) d.set(0x2F, cf);
        }
        return d;
    }

    /** Ước lượng speed-density từ 0B/0F/0C (+11, 0D cho cắt nhiên liệu). */
    private double estimate(double[] val) {
        return Fuel.estimate(val[0x0B], val[0x0F], val[0x0C], val[0x11], val[0x0D], dispL, ve);
    }

    private double lphOf(double[] val) {
        return Fuel.lph(val[0x5E], val[0x10], estimate(val));
    }

    private static double[] nanArray() {
        double[] a = new double[256];
        Arrays.fill(a, Double.NaN);
        return a;
    }

    private void runLoop(int g, String mac, int md) {
        boolean home = md == MODE_HOME;
        int tries = 0;     // PANEL: số lần thất bại liên tiếp
        int fails = 0;     // HOME: chỉ số backoff
        while (alive(g)) {
            if (!home && tries >= MAX_TRIES) return;
            if (parkScan) parkTries++;
            postState(g, home && fails > 0 ? WAITING : CONNECTING,
                    home && fails > 0 ? "Chờ xe nổ máy…" : "Đang kết nối…");
            sessionOk = false;
            String why = null;
            try {
                session(g, mac);
            } catch (InterruptedException ie) {
                return;
            } catch (Throwable e) {
                if (!alive(g)) return;
                why = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
            } finally {
                clusterExtActive = false;
                wantClusterExt = false;
                flushDriveChunk(g);
                closeSocket();
            }
            if (!alive(g)) return;
            if (sessionOk) { tries = 0; fails = 0; }
            tries++;
            fails++;
            long delay;
            if (home) {
                postState(g, WAITING, "Chờ xe nổ máy…");
                delay = BACKOFF_MS[Math.min(fails - 1, BACKOFF_MS.length - 1)];
            } else {
                if (tries < MAX_TRIES) {
                    postState(g, ERROR, "Mất kết nối (" + why + ") – thử lại sau 5 giây…");
                } else {
                    postState(g, ERROR, "Không kết nối được – kiểm tra cục OBD đã cắm và xe đã bật khoá");
                    return;
                }
                delay = RETRY_MS;
            }
            try {
                long end = System.currentTimeMillis() + delay;   // 2.3.15: ngủ từng 0,5 s để bật quét sau tắt máy thì rút ngắn còn 5 s
                while (alive(g)) {
                    long now = System.currentTimeMillis();
                    if (parkScan && end - now > RETRY_MS) end = now + RETRY_MS;
                    if (now >= end) break;
                    Thread.sleep(Math.min(500, end - now));
                }
            } catch (InterruptedException ie) { return; }
        }
    }

    /** 2.1.26: cấu hình đường BLE – ctx để mở GATT, pref = "ble" nếu đã nhớ cục này dùng BLE, onOk chạy (luồng chính) khi BLE nối được sau khi RFCOMM hỏng. */
    public void setBle(android.content.Context ctx, String pref, Runnable onOk) {
        bleCtx = ctx == null ? null : ctx.getApplicationContext();
        transportPref = pref == null ? "" : pref;
        bleOkCb = onOk;
    }

    private void closeSocket() {
        java.io.Closeable s;
        synchronized (lock) {
            s = socket;
            socket = null;
        }
        if (s != null) {
            try { s.close(); } catch (Throwable ignore) {}
        }
    }

    private static String cmd(int pid) {
        return String.format(Locale.ROOT, "01%02X", pid);
    }

    private void session(final int g, String mac) throws Exception {
        odoFails = 0;   // mỗi phiên kết nối hỏi lại cụm đồng hồ
        lastOdoEmitAt = 0;
        lastOdoKm = -1;
        clusterFuelAt = 0;
        clusterFuelL = Double.NaN;
        obdbValues.clear();
        obdbFrames.clear();
        obdbCmdOkAt.clear();
        obdbCursorKey = null;
        InputStream in;
        OutputStream out;
        in = null; out = null;
        boolean wifi = ObdWifi.isWifi(mac);   // 2.1.75: ELM327 Wi-Fi (TCP) – cùng whitelist/parser với Bluetooth
        BluetoothAdapter ad = null;
        BluetoothDevice dev = null;
        int devType = BluetoothDevice.DEVICE_TYPE_UNKNOWN;
        boolean viaBle = false;
        boolean fellBack = false;
        if (wifi) {
            String[] hp = ObdWifi.parse(mac);
            java.net.Socket ws = newWifiSocket();
            register(ws, g);
            ws.connect(new java.net.InetSocketAddress(hp[0], Integer.parseInt(hp[1])), 8000);
            ws.setTcpNoDelay(true);
            in = ws.getInputStream();
            out = ws.getOutputStream();
        } else {
            ad = BluetoothAdapter.getDefaultAdapter();
            if (ad == null || !ad.isEnabled()) throw new IOException("Bluetooth đang tắt");
            dev = ad.getRemoteDevice(mac);
            try { ad.cancelDiscovery(); } catch (SecurityException ignore) {}
            try { devType = dev.getType(); } catch (Throwable ignore) { }
            viaBle = BlePick.useBle(devType, transportPref);
        }
        if (!wifi && !viaBle) {
            try {
                BluetoothSocket s;
                try {
                    s = dev.createInsecureRfcommSocketToServiceRecord(SPP);
                    register(s, g);
                    s.connect();
                } catch (IOException first) {
                    closeSocket();
                    if (!alive(g)) throw new InterruptedException();
                    s = (BluetoothSocket) dev.getClass().getMethod("createRfcommSocket", int.class).invoke(dev, 1);
                    register(s, g);
                    s.connect();
                }
                rfFails = 0;
                in = s.getInputStream();
                out = s.getOutputStream();
            } catch (IOException e) {
                rfFails++;
                closeSocket();
                if (BlePick.fallbackToBle(devType, rfFails) && bleCtx != null && alive(g)) { viaBle = true; fellBack = true; }
                else throw e;
            }
        }
        if (!wifi && viaBle) {
            if (bleCtx == null) throw new IOException("BLE chưa sẵn sàng");
            BleObdTransport bt = new BleObdTransport(bleCtx, dev);
            register(bt, g);
            bleBusy = true;   // 2.1.78: đang dựng GATT → launcher không quét BLE chen vào
            try { bt.connect(15000); } finally { bleBusy = false; }
            if (!alive(g)) throw new InterruptedException();
            in = bt.getInputStream();
            out = bt.getOutputStream();
            if (fellBack) { rfFails = 0; final Runnable cb = bleOkCb; if (cb != null) main.post(cb); }
        }
        if (!alive(g)) throw new InterruptedException();

        send(in, out, "ATZ", 5000, g);
        send(in, out, "ATE0", 3000, g);
        send(in, out, "ATL0", 3000, g);
        send(in, out, "ATS0", 3000, g);
        send(in, out, "ATH0", 3000, g);
        send(in, out, "ATAT1", 3000, g);   // adaptive timing (lỗi cũng bỏ qua)
        if (yieldOn && released) { yieldIdle(in, out, g); if (!alive(g)) throw new InterruptedException(); }   // 2.3.35: đã nhả cổng → không ATSP0/0100 lên bus tới khi máy nổ
        if (parkScan) { parkSession(in, out, g); return; }   // 2.3.15: sau tắt máy chỉ đọc thân xe
        send(in, out, "ATSP0", 3000, g);
        String r = send(in, out, "0100", 10000, g);
        String rc = ObdParse.clean(r);
        if (rc == null || !rc.contains("4100")) throw new IOException("xe chưa trả lời");

        // 2.1.19: quét có header xem xe có bao nhiêu hộp trả lời, rồi chỉ hỏi riêng hộp động cơ.
        // Lỗi gì cũng quay về cách cũ (hỏi chung 7DF, gộp mọi dòng).
        engineHdr = null; bcastHdr = null; ecus = null;
        bodyCur = null; bodyGate.reset(); lastBodyRead = 0; hazLatch.reset(); seatLatch.reset(); sunFails = 0; sunLast = false; lockFails = 0; curLocked = null; resetLamps(); hvacOff = false; hvacIdx = 0; java.util.Arrays.fill(rawFails, 0); lastHvac = 0; hvacLast.clear();
        Set<Integer> sup = null;
        try { sup = scanEcus(in, out, g); } catch (InterruptedException ie) { throw ie; } catch (Throwable ignore) { sup = null; }
        if (sup == null) {
            send(in, out, "ATH0", 3000, g);
            if (bcastHdr != null) send(in, out, "ATSH " + bcastHdr, 3000, g);
            engineHdr = null;
            sup = scanBroadcast(in, out, g, r);
        }
        readClusterOdo(in, out, g);
        obdbBleMode = viaBle;
        ObdbGlossary gl = ensureObdbLoaded(bleCtx);
        synchronized (obdbLock) {
            obdbPoller = gl == null ? null : new ObdbPoller(gl, viaBle);
        }
        startLoop(in, out, g, sup);
    }

    /** Odo đọc được, chờ gửi kèm lần postData kế tiếp (-1 = không có). */
    private volatile long odoOnce = -1;
    private int odoFails;
    private long lastOdoRead;
    private long lastOilRead;          // 2.3.9: 7E0 22E001 nhiệt dầu máy
    private int oilFails;
    private long lastOdoEmitAt;
    private long lastOdoKm = -1;
    /** 2.2.3: mức xăng (lít) đọc cùng lệnh 7C6 22B002 với odo (NaN = chưa có). */
    private volatile double clusterFuelL = Double.NaN;
    private volatile long clusterFuelAt;

    /** 2.2.3: mức xăng (lít) cụm đồng hồ 7C6 22B002 nếu đọc trong 120 s gần đây; ngược lại NaN. */
    public double clusterFuelL() {
        long at = clusterFuelAt;
        double cf = clusterFuelL;
        return (at > 0 && !Double.isNaN(cf) && System.currentTimeMillis() - at <= 120000L) ? cf : Double.NaN;
    }

    /** Mốc thời gian (ms) lần đọc 7C6 22B002 gần nhất (0 = chưa có). */
    public long clusterFuelAt() {
        return clusterFuelAt;
    }

    /** 2.1.95: mức xăng (%) cụm đồng hồ 7C6 22B002 (tính từ lít / 50 * 100) nếu đọc trong 120 s gần đây; ngược lại NaN. */
    public double clusterFuel() {
        double cfL = clusterFuelL();
        double tank = CarProfile.get().car("tank_l", 50.0);   // 2.3.23: dung tích bình theo hồ sơ xe (Seltos 50 L)
        if (Double.isNaN(cfL) || cfL < 0.0 || cfL > tank) return Double.NaN;
        return cfL / tank * 100.0;
    }

    /**
     * 2.1.21 / 2.1.95 / 2.2.3: đọc odo + mức xăng (lít) thật từ cụm đồng hồ (ATSH 7C6 + 22B002, chỉ đọc), rồi trả header về như trước.
     * Chỉ khi đã quét được hộp (CAN 11-bit). Không trả lời 3 lần liên tiếp → thôi hỏi tới hết phiên.
     */
    private void readClusterOdo(InputStream in, OutputStream out, int g) throws Exception {
        lastOdoRead = System.currentTimeMillis();
        if (QA_DEMO || ecus == null || odoFails >= 3 || !alive(g)) return;
        if (yieldOn && !yieldPass("7C6")) return;   // 2.3.35: nhường – cụm đồng hồ 2 phút/lần
        String back = engineHdr != null ? engineHdr : (bcastHdr != null ? bcastHdr : "7DF");
        try {
            CarProfile cp = CarProfile.get();   // 2.3.23: header/lệnh cụm đồng hồ theo hồ sơ xe
            send(in, out, "ATSH " + cp.hdr("cluster"), 1500, g);
            String resp = send(in, out, cp.cmd("cluster"), 1500, g);
            // Ghi thô B001/B002/B003 của cụm đồng hồ khi đổi – hỗ trợ tìm "km còn lại" (DTE) theo đồng hồ.
            clusterRaw(cp.cmd("cluster"), resp);
            clusterRaw(cp.cmd("cluster_b001"), send(in, out, cp.cmd("cluster_b001"), 1500, g));
            clusterRaw(cp.cmd("cluster_b003"), send(in, out, cp.cmd("cluster_b003"), 1500, g));
            long km = ObdParse.parseClusterOdo(resp);
            double fuelL = ObdParse.parseClusterFuelL(resp);
            long now = System.currentTimeMillis();
            if (!Double.isNaN(fuelL)) {
                clusterFuelL = fuelL;
                clusterFuelAt = now;
            }
            if (km > 0) {
                odoFails = 0;
                if (lastOdoEmitAt == 0 || km != lastOdoKm || now - lastOdoEmitAt >= 600000L) {
                    odoOnce = km;
                    lastOdoKm = km;
                    lastOdoEmitAt = now;
                }
            } else if (!Double.isNaN(fuelL)) {
                odoFails = 0;
            } else {
                odoFails++;
            }
        } finally {
            try { send(in, out, "ATSH " + back, 1500, g); } catch (InterruptedException ie) { throw ie; } catch (Throwable ignore) { }
        }
    }

    /** 2.3.9: đọc nhiệt dầu máy từ hộp động cơ (ATSH 7E0 + 22E001, chỉ đọc), trả header về như readClusterOdo. 3 lần không trả lời → thôi cả phiên. */
    private double readOilTemp(InputStream in, OutputStream out, int g) throws Exception {
        lastOilRead = System.currentTimeMillis();
        if (!alive(g)) return Double.NaN;
        String back = engineHdr != null ? engineHdr : (bcastHdr != null ? bcastHdr : "7DF");
        try {
            send(in, out, "ATSH " + CarProfile.get().hdr("engine_e001"), 1500, g);   // 2.3.23: theo hồ sơ xe
            String r1 = send(in, out, CarProfile.get().cmd("engine_e001"), 1500, g);
            e001Decode(r1);
            double t = ObdParse.parseOilTempE001(r1);
            if (Double.isNaN(t)) oilFails++; else oilFails = 0;
            return t;
        } finally {
            try { send(in, out, "ATSH " + back, 1500, g); } catch (InterruptedException ie) { throw ie; } catch (Throwable ignore) { }
        }
    }

    /** Giải mã 22E001 tại chỗ cho màn Xe (OBDb kia_seltos: bit 32/40/48/264/272). */
    public volatile double e001BattV = Double.NaN, e001BattIgnV = Double.NaN, e001Soc = Double.NaN, e001IatC = Double.NaN;
    public volatile long e001At = 0L;

    private void e001Decode(String resp) {
        double[] v = ObdParse.parseE001(resp);
        if (v == null) return;
        e001BattV = v[0]; e001BattIgnV = v[1]; e001Soc = v[2]; e001IatC = v[3];
        e001At = System.currentTimeMillis();
    }

    private void clusterRaw(String c, String resp) {
        String pl = ObdParse.hvacPayload(resp, c);
        if (pl == null) return;
        String cHdr = CarProfile.get().hdr("cluster");
        String key = cHdr + c;
        if (pl.equals(hvacLast.get(key))) return;
        hvacLast.put(key, pl);
        HvacListener l = hvacListener;
        if (l != null) l.onHvac(cHdr, c, pl);
    }

    /** Thân xe đọc gần nhất (null = chưa/không có). */
    private volatile BodyState bodyCur;
    private final RetryGate bodyGate = new RetryGate();   // 2.3.54: hết "tắt hẳn tới hết phiên"
    private long lastSoften;

    /** 2.3.54: mỗi phút cho các lệnh đã bị ngưng (khoá cửa, cửa sổ trời, hộp số, điều hoà…) thử lại 1 lần. */
    private void softenOff() {
        long now = System.currentTimeMillis();
        if (now - lastSoften < 60000L) return;
        lastSoften = now;
        if (sunFails >= 3) sunFails = 2;
        if (lockFails >= 3) lockFails = 2;
        for (int i = 0; i < rawFails.length; i++) if (rawFails[i] >= 3) rawFails[i] = 2;
        hvacOff = false;
    }
    private long lastBodyRead;
    private final BodyState.HazardLatch hazLatch = new BodyState.HazardLatch();
    private final BodyState.SeatLatch seatLatch = new BodyState.SeatLatch();
    /** 7A0 B008 không trả lời 3 lần liên tiếp → thôi đọc cửa sổ trời cho phiên. */
    private int sunFails = 0; private boolean sunLast = false;

    /**
     * 2.1.24: đọc thân xe (ATSH 770 + 22BC03 + 22BC06 + 22BC05, chỉ đọc) rồi trả header về như readClusterOdo.
     * 3 lần liên tiếp không trả lời → ẩn (bodyCur = null) nhưng vẫn hỏi lại theo RetryGate (2.3.54).
     */
    private void readBody(InputStream in, OutputStream out, int g) throws Exception {
        lastBodyRead = System.currentTimeMillis();
        if (QA_DEMO || !bodyOn || !bodyGate.ready(System.currentTimeMillis()) || (ecus == null && !parkScan) || !alive(g)) return;
        if (yieldOn && !yieldPass("770")) return;   // 2.3.35: nhường – thân xe 5 s/lần
        String back = engineHdr != null ? engineHdr : (bcastHdr != null ? bcastHdr : "7DF");
        try {
            CarProfile cp = CarProfile.get();   // 2.3.23: header/lệnh thân xe theo hồ sơ xe (thứ tự gửi giữ nguyên)
            send(in, out, "ATSH " + cp.hdr("body"), 1500, g);
            String r3 = send(in, out, cp.cmd("body"), 500, g);
            if (r3 != null && !r3.equals(lastBodyRaw)) { lastBodyRaw = r3; Log.i("LamsBody", "BC03 " + r3.replace('\r', ' ').replace('\n', ' ')); }   // 2.3.27: dò phanh tay
            BodyState b = ObdParse.parseBody(r3, null);
            if (b.valid) {
                String r6 = send(in, out, cp.cmd("body_bc06"), 500, g);
                String r5 = send(in, out, cp.cmd("body_bc05"), 500, g);   // 2.1.25: đèn khẩn cấp (chỉ đọc)
                if (lockFails < 3) {   // 2.3.19: khoá cửa BC04 b4 0x0C (OBDb SELTOS_LOCK_FL/FR, wizard 19/12 15:37) – chỉ đọc
                    Boolean lk = ObdParse.parseLocked(send(in, out, cp.cmd("lock"), 500, g));
                    if (lk == null) lockFails++; else { lockFails = 0; }
                    curLocked = lk;
                }
                b = ObdParse.parseBody(r3, r6, r5);
                b = b.withHazard(hazLatch.update(b.hazardRaw, System.currentTimeMillis()));
                boolean a0 = !yieldOn || yieldPass("7A0");   // 2.3.35: nhường – BCM 7A0 (đèn/gương/cửa sổ trời) 15 s/lần
                boolean lampsDue = a0 && (parkScan || System.currentTimeMillis() - lastLampRead >= lampGapMs());   // 2.3.18: đèn/gương/gạt mưa mỗi ~2 s (không nhanh hơn đọc thân xe 1 s)
                if (a0 && (sunFails < 3 || lampsDue)) send(in, out, "ATSH " + cp.hdr("sunroof"), 1500, g);
                if (a0 && sunFails < 3) {   // 2.1.34: cửa sổ trời ở BCM 7A0 (chỉ đọc)
                    Boolean sun = ObdParse.parseSunroof(send(in, out, cp.cmd("sunroof"), 500, g));
                    if (sun == null) sunFails++; else { sunFails = 0; sunLast = sun; }
                }
                if (lampsDue) readLamps(in, out, g);
                b = b.withExtra(seatLatch.update(b.passOccupied, System.currentTimeMillis()), sunFails < 3 && sunLast);
                b = applyLamps(b);
                if (bodyGate.lost()) { Log.i("LamsBody", "thân xe trả lời lại"); sunFails = 0; lockFails = 0; }
                bodyGate.ok(); bodyCur = b;
            } else {
                bodyGate.fail(System.currentTimeMillis());
                if (bodyGate.lost()) { bodyCur = null; Log.i("LamsBody", "thân xe chưa trả lời, sẽ hỏi lại: " + r3); }
            }
        } finally {
            try { send(in, out, "ATSH " + back, 1500, g); } catch (InterruptedException ie) { throw ie; } catch (Throwable ignore) { }
        }
    }

    // ===== 2.3.18: đèn (7A0 B00D), gương (7A0 B00C), cảm biến sáng (B003), gạt mưa (B007), nước rửa kính (B004) – chỉ đọc =====
    static final long LAMP_GAP_MS = 2000L;   // mặc định; 2.3.23: nhịp thật lấy từ hồ sơ hiện hành (lampGapMs)
    static long lampGapMs() { return CarProfile.get().periodMs("lights", LAMP_GAP_MS); }
    private long lastLampRead;
    private int lampFails;
    private volatile Boolean[] curLights;     // {cos, pha, demi}
    private volatile int curMirrorMotion = -1, curLux = -1;
    private volatile Boolean curWiper, curWasher;
    private final BodyState.MirrorLatch mirrorLatch = new BodyState.MirrorLatch(0);
    private volatile int mirrorLast;

    /** Nạp trạng thái gương đã lưu (SharedPreferences ở HomeActivity) trước khi đọc. */
    public void setMirrorSaved(int saved) {
        // Không nạp lại trạng thái "gập" từ lần đỗ trước – gương tự mở lúc mở khoá/nổ máy khi box chưa đọc OBD
        // → báo nhầm "chưa mở gương". Chỉ báo gập khi thấy motor gập trong chuyến này.
        if (saved != BodyState.MIRROR_OPEN) return;
        synchronized (mirrorLatch) { mirrorLatch.restore(saved); mirrorLast = mirrorLatch.last(); }
    }
    /** Trạng thái gương nhớ lần chuyển động cuối (MIRROR_UNKNOWN/OPEN/FOLDED) – HomeActivity lưu khi đổi. */
    public int mirrorLast() { return mirrorLast; }

    private volatile Boolean curLocked; private int lockFails;
    private String lastLampRaw, lastBodyRaw;
    private void resetLamps() {
        lastLampRead = 0; lampFails = 0; curLights = null; curMirrorMotion = -1; curLux = -1; curWiper = null; curWasher = null;
    }

    /** Đang ở header 7A0. Phiên quét sau tắt máy chỉ đọc B00D/B00C/B007 (đủ cho ParkAlert). */
    private void readLamps(InputStream in, OutputStream out, int g) throws Exception {
        lastLampRead = System.currentTimeMillis();
        CarProfile cp = CarProfile.get();   // 2.3.23: lệnh đèn/gương/gạt mưa/lux/rửa kính theo hồ sơ xe
        String r0d = send(in, out, cp.cmd("lights"), 500, g);
        if (r0d != null && !r0d.equals(lastLampRaw)) { lastLampRaw = r0d; Log.i("LamsLamp", "B00D " + r0d.replace('\r', ' ').replace('\n', ' ')); }   // 2.3.26: dò bit pha/cos/demi
        Boolean[] hl = ObdParse.parseLights(r0d, null);
        // 2.3.26 (dò trên xe 19/12): B00D chỉ báo pha lúc gạt (~2 s); pha GIỮ nằm ở 770 BC09 → đèn đang bật thì đọc thêm, OR vào pha
        if (!parkScan && hl != null && (Boolean.TRUE.equals(hl[0]) || Boolean.TRUE.equals(hl[2])) && cp.hdr("lights_bc09").length() == 3) {
            send(in, out, "ATSH " + cp.hdr("lights_bc09"), 1500, g);
            Boolean[] fb = ObdParse.parseLights(null, send(in, out, cp.cmd("lights_bc09"), 500, g));
            send(in, out, "ATSH " + cp.hdr("lights"), 1500, g);
            if (fb != null && Boolean.TRUE.equals(fb[1])) hl = new Boolean[]{hl[0], Boolean.TRUE, hl[2]};
        }
        int mm = ObdParse.parseMirrorMotion(send(in, out, cp.cmd("mirror"), 500, g));
        Boolean wp = ObdParse.parseWiper(send(in, out, cp.cmd("wiper"), 500, g));
        if (!parkScan) {
            curLux = ObdParse.parseLux(send(in, out, cp.cmd("lux"), 500, g));
            curWasher = ObdParse.parseWasher(send(in, out, cp.cmd("washer"), 500, g));
        } else { curLux = -1; curWasher = null; }
        curWiper = wp;
        curMirrorMotion = mm;
        if (hl == null) {
            lampFails++;
            if (lampFails >= 2) {   // B00D không trả lời → dự phòng 770 BC09 (chỉ đọc)
                send(in, out, "ATSH " + cp.hdr("lights_bc09"), 1500, g);
                hl = ObdParse.parseLights(null, send(in, out, cp.cmd("lights_bc09"), 500, g));
                send(in, out, "ATSH " + cp.hdr("lights"), 1500, g);
            }
            if (hl == null && lampFails >= 2) curLights = null; else if (hl != null) curLights = hl;
        } else { lampFails = 0; curLights = hl; }
    }

    private BodyState applyLamps(BodyState b) {
        Boolean[] hl = curLights;
        if (hl != null) b = b.withHeadlights(hl[0], hl[1], hl[2]);
        int ms;
        synchronized (mirrorLatch) { ms = mirrorLatch.update(curMirrorMotion); mirrorLast = mirrorLatch.last(); }
        if (ms == BodyState.MIRROR_MOVING || ms == BodyState.MIRROR_OPEN || ms == BodyState.MIRROR_FOLDED) b = b.withMirror(ms);
        b = b.withAux(new BodyState.Aux(curLux, Boolean.TRUE.equals(curWiper), Boolean.TRUE.equals(curWasher), curWiper != null || curLux >= 0, curLocked));
        return b;
    }

    /** Hộp đang hỏi riêng (null = hỏi chung) và header hỏi chung tương ứng. */
    private volatile String engineHdr, bcastHdr;
    /** Kết quả quét: header → PID hỗ trợ (để ghi sự kiện "ecus"). */
    private volatile java.util.Map<String, Set<Integer>> ecus;

    private Set<Integer> scanEcus(InputStream in, OutputStream out, int g) throws Exception {
        send(in, out, "ATH1", 3000, g);
        java.util.Map<String, Set<Integer>> m = new java.util.LinkedHashMap<String, Set<Integer>>();
        for (int k = 0; k < 3 && alive(g); k++) {
            if (k > 0) Thread.sleep(400);
            mergeEcus(m, ObdParse.parseEcus(0, send(in, out, "0100", 5000, g)));
            String e = ObdParse.pickEngine(m);
            if (e != null && m.get(e).contains(0x0C) && m.get(e).contains(0x0B)) break;   // đã có hộp động cơ đủ
        }
        if (m.isEmpty()) return null;
        for (int base = 0x20; base <= 0xA0; base += 0x20) {
            boolean any = false;
            for (Set<Integer> s : m.values()) if (s.contains(base)) any = true;
            if (!any) break;
            java.util.Map<String, Set<Integer>> part = ObdParse.parseEcus(base, send(in, out, cmd(base), 3000, g));
            for (java.util.Map.Entry<String, Set<Integer>> e : part.entrySet()) {
                Set<Integer> cur = m.get(e.getKey());
                if (cur != null && cur.contains(base)) cur.addAll(e.getValue());
            }
        }
        send(in, out, "ATH0", 3000, g);
        ecus = m;
        String eng = ObdParse.pickEngine(m), req = ObdParse.requestHeader(eng);
        Set<Integer> es = eng == null ? null : m.get(eng);
        // chỉ khoá vào một hộp khi chắc là hộp động cơ (có vòng tua + nguồn tính xăng); chưa chắc → hỏi chung, gộp
        boolean sure = es != null && es.contains(0x0C) && (es.contains(0x0B) || es.contains(0x10) || es.contains(0x5E));
        if (req != null && sure) {
            bcastHdr = req.length() == 3 ? "7DF" : "18DB33F1";
            send(in, out, "ATSH " + req, 3000, g);
            double rpm = ObdParse.decode(0x0C, send(in, out, "010C", 3000, g));
            if (Double.isNaN(rpm)) send(in, out, "ATSH " + bcastHdr, 3000, g);   // hộp không trả lời riêng → hỏi chung
            else engineHdr = req;
        }
        Set<Integer> sup = new TreeSet<Integer>();
        Set<Integer> src = engineHdr != null ? m.get(eng) : unionOf(m);
        for (ObdParse.PidInfo p : ObdParse.TABLE) if (src.contains(p.pid)) sup.add(p.pid);
        return sup.isEmpty() ? null : sup;
    }

    private static void mergeEcus(java.util.Map<String, Set<Integer>> m, java.util.Map<String, Set<Integer>> add) {
        for (java.util.Map.Entry<String, Set<Integer>> e : add.entrySet()) {
            Set<Integer> cur = m.get(e.getKey());
            if (cur == null) m.put(e.getKey(), new TreeSet<Integer>(e.getValue())); else cur.addAll(e.getValue());
        }
    }

    private static Set<Integer> unionOf(java.util.Map<String, Set<Integer>> m) {
        Set<Integer> u = new TreeSet<Integer>();
        for (Set<Integer> s : m.values()) u.addAll(s);
        return u;
    }

    /** Hỏi lại hộp động cơ sau khi một lượt dò/thử tín hiệu đã đặt lại header chung. */
    /** Nghe thụ động 1 cửa sổ: ATH1 + ATCAF0 + ATCSM1 (im lặng, không ACK) + ATMA; dừng bằng 1 dấu cách
     *  (không dùng CR – CR trống làm ELM lặp lại lệnh trước). Không gửi khung CAN nào. */
    private void listenCanWindow(InputStream in, OutputStream out, int g, long ms) throws Exception {
        send(in, out, "ATH1", 1500, g);
        send(in, out, "ATCAF0", 1500, g);
        send(in, out, "ATCSM1", 1500, g);
        send(in, out, "ATAL", 1500, g);
        if (!ObdParse.isAllowedCommand("ATMA")) return;
        while (in.available() > 0) in.read();
        out.write("ATMA\r".getBytes("US-ASCII"));
        out.flush();
        long t0 = System.currentTimeMillis(), end = t0 + ms;
        CanListen cl = new CanListen(t0);
        StringBuilder line = new StringBuilder();
        boolean prompt = false;
        try {
            while (System.currentTimeMillis() < end && alive(g)) {
                if (in.available() > 0) {
                    int ch = in.read();
                    if (ch < 0) throw new IOException("ngắt kết nối");
                    if (ch == '>') { prompt = true; break; }   // ELM tự dừng (đầy bộ đệm / không hỗ trợ)
                    if (ch == '\r' || ch == '\n') { if (line.length() > 0) { cl.feed(line.toString(), System.currentTimeMillis()); line.setLength(0); } }
                    else if (line.length() < 96) line.append((char) ch);
                } else Thread.sleep(2);
            }
        } finally {
            if (!prompt) {
                out.write(" ".getBytes("US-ASCII"));   // ký tự bất kỳ dừng ATMA
                out.flush();
                long e2 = System.currentTimeMillis() + 2000;
                while (System.currentTimeMillis() < e2) {
                    if (in.available() > 0) {
                        int ch = in.read();
                        if (ch < 0 || ch == '>') break;
                        if (ch == '\r' || ch == '\n') { if (line.length() > 0) { cl.feed(line.toString(), System.currentTimeMillis()); line.setLength(0); } }
                        else if (line.length() < 96) line.append((char) ch);
                    } else Thread.sleep(5);
                }
            }
            send(in, out, "ATCAF1", 1500, g);
            send(in, out, "ATH0", 1500, g);
            reaimEngine(in, out, g);
        }
        postCan(g, cl.toJson(System.currentTimeMillis()), cl.frames(), cl.idCount(), false);
    }

    private void postCan(final int g, final String json, final int frames, final int ids, final boolean done) {
        main.post(new Runnable() {
            @Override public void run() {
                CanListener l = canListener;
                if (g == gen && l != null) l.onCan(json, frames, ids, done);
            }
        });
    }

    private void reaimEngine(InputStream in, OutputStream out, int g) throws Exception {
        if (engineHdr != null) send(in, out, "ATSH " + engineHdr, 1500, g);
    }

    /** Cách cũ (≤2.1.18): hỏi chung, gộp mọi dòng trả lời. */
    private Set<Integer> scanBroadcast(InputStream in, OutputStream out, int g, String r) throws Exception {
        // dò PID hỗ trợ: 0100 → 0120 → … chỉ hỏi tiếp khi bit "PID tiếp theo" bật
        Set<Integer> all = new TreeSet<Integer>(ObdParse.parseSupported(0, r));
        // Vừa nổ máy hộp động cơ có thể chưa kịp trả lời (13/12: chỉ 9 PID, thiếu 0B/0F) → hỏi lại tối đa 2 lần, gộp.
        for (int k = 0; k < 2 && !(all.contains(0x0B) && all.contains(0x0F)) && alive(g); k++) {
            all.addAll(ObdParse.parseSupported(0, send(in, out, "0100", 5000, g)));
        }
        for (int base = 0x20; base <= 0xA0 && all.contains(base); base += 0x20) {
            String rr = send(in, out, cmd(base), 3000, g);
            all.addAll(ObdParse.parseSupported(base, rr));
        }
        Set<Integer> sup = new TreeSet<Integer>();
        for (ObdParse.PidInfo p : ObdParse.TABLE) if (all.contains(p.pid)) sup.add(p.pid);
        if (sup.isEmpty()) { sup.add(0x0C); sup.add(0x0D); sup.add(0x05); }
        return sup;
    }

    private void startLoop(InputStream in, OutputStream out, int g, Set<Integer> sup) throws Exception {
        List<Integer> fast = new ArrayList<Integer>();
        fast.add(0x0C);
        fast.add(0x0D);
        if (sup.contains(0x11)) fast.add(0x11);
        if (sup.contains(0x04)) fast.add(0x04);   // 2.1.63: thanh tải máy nháy theo chân ga
        // xe không có 10/5E: ước lượng tiêu hao cần MAP (0B) mới → hỏi nhanh; 0F (khí nạp) đổi chậm → hỏi vòng chậm
        if (!sup.contains(0x5E) && !sup.contains(0x10) && sup.contains(0x0B)) fast.add(0x0B);
        List<Integer> slow = new ArrayList<Integer>();
        for (int pid : sup) if (!fast.contains(pid)) slow.add(pid);

        sessionOk = true;
        postState(g, CONNECTED, "Đã kết nối");

        double[] val = nanArray();
        double atrv = Double.NaN;
        boolean mil = false;
        int cnt = -1;
        long lastMil = 0, lastRv = 0, lastEmit = 0;
        int slowIdx = 0, bad = 0;
        while (alive(g)) {
            if (yieldOn && released) { yieldIdle(in, out, g); continue; }   // 2.3.35: nhả cổng – chỉ ATRV 30 s/lần, máy nổ thì chạy lại
            applyPending();
            boolean any = false;
            for (int pid : fast) {
                double d = ObdParse.decode(pid, send(in, out, cmd(pid), 3000, g));
                if (!Double.isNaN(d)) { val[pid] = d; any = true; }
                if (yieldOn) Thread.sleep(ObdYield.STD_GAP_MS);   // 2.3.35: nhường – nghỉ giữa 2 lệnh PID
            }
            if (!slow.isEmpty()) {
                int pid = slow.get(slowIdx++ % slow.size());
                double d = ObdParse.decode(pid, send(in, out, cmd(pid), 3000, g));
                if (!Double.isNaN(d)) { val[pid] = d; any = true; }
                if (yieldOn) Thread.sleep(ObdYield.STD_GAP_MS);
            }
            if (any) bad = 0; else bad++;
            if (bad >= 3) throw new IOException("không có dữ liệu");

            long now = System.currentTimeMillis();
            if (lastRv == 0 || now - lastRv >= 5000) {
                double v = ObdParse.voltage(send(in, out, "ATRV", 3000, g));
                atrv = v < 0 ? Double.NaN : v;
                lastRv = now;
            }
            if (lastMil == 0 || now - lastMil >= 10000) {
                String m = send(in, out, "0101", 3000, g);
                cnt = ObdParse.dtcCount(m);
                if (cnt > 0 && !autoDtcDone) { autoDtcDone = true; wantDtcs = true; }   // có mã lỗi → tự đọc mã 1 lần/phiên (bắt P0455/P0457 nắp xăng, 2.1.39)
                mil = ObdParse.milOn(m);
                lastMil = now;
            }
            now = System.currentTimeMillis();
            trip.update(now, val[0x0D], val[0x0C], lphOf(val));

            if (now - lastEmit >= EMIT_MS) {
                lastEmit = now;
                postData(g, snapshot(val, sup, mil, cnt, atrv));
            }

            WizardListener wl = wizPending;
            if (wl != null && !QA_DEMO && !yieldOn) {
                wizPending = null;
                if (!Double.isNaN(val[0x0D]) && val[0x0D] == 0) { runWizard(in, out, g, wl); reaimEngine(in, out, g); }
                else postWizDone(g, wl, new ArrayList<SignalWizard.Step>(), new ArrayList<SignalWizard.ScanRow>(), WIZ_MOVING);
            }

            // dò Mode 22 (chỉ đọc) 1 lần/ngày: chỉ khi biết chắc xe đứng yên (0D = 0)
            if (wantProbe && !QA_DEMO && !yieldOn && !Double.isNaN(val[0x0D]) && val[0x0D] == 0) {
                wantProbe = false;
                runProbe(in, out, g, CarProfile.get().plan("probe_plan"));
                reaimEngine(in, out, g);
            }

            // 2.1.91: "Quét mã sâu" (DID scan, CHỈ ĐỌC) – chỉ chạy khi xe đứng yên (0D = 0)
            if (wantDidScan && !QA_DEMO && !yieldOn) {
                if (didScanCancel) {
                    wantDidScan = false;
                    postDidDone(g, 0, 0, true);
                } else if (!Double.isNaN(val[0x0D])) {
                    wantDidScan = false;
                    if (val[0x0D] == 0) {
                        flushDriveChunk(g);
                        runDidScan(in, out, g);
                    } else postDidDone(g, 0, 0, true);
                }
            }

            long odoGap = clusterFuelAt > 0 ? CarProfile.get().periodMs("cluster", 20000L) : CarProfile.get().periodMs("cluster", "nofix", 600000L);   // 2.3.24: nhịp theo hồ sơ xe
            if (System.currentTimeMillis() - lastOdoRead >= odoGap) readClusterOdo(in, out, g);
            // Nhiệt dầu máy 22E001 (chỉ đọc) – chu kỳ theo hồ sơ xe
            long oilGap = (!Double.isNaN(val[0x0D]) && val[0x0D] == 0) ? CarProfile.get().periodMs("engine_e001", 60000L) : CarProfile.get().periodMs("engine_e001", "moving", 90000L);
            if (!sup.contains(0x5C) && !QA_DEMO && !yieldOn && !didScanning() && oilFails < 3
                    && System.currentTimeMillis() - lastOilRead >= oilGap) {
                double ot = readOilTemp(in, out, g);
                if (!Double.isNaN(ot)) val[0x5C] = ot;
            }
            if (yieldOn && ecus != null) readYieldRaw(in, out, g);   // 2.3.35: TCU 7E1 10 s + góc lái 7D4 1 s
            if ((obdbOn || yieldOn) && !QA_DEMO && !didScanning()) readObdbSlot(in, out, g);

            softenOff();
            if (bodyOn && ecus != null) {
                double kv = val[0x0D];
                // Xi nhan nhấp nháy ~1.5 Hz, đọc 2 s/lần hay rơi nhịp tắt → đọc 1 s/lần cả lúc chạy
                long gap = CarProfile.get().periodMs("body", 1000L);   // 2.3.24: nhịp theo hồ sơ xe
                if (lastBodyRead == 0 || System.currentTimeMillis() - lastBodyRead >= gap) readBody(in, out, g);
            }
            if (hvacOn && !yieldOn && !hvacOff && ecus != null && System.currentTimeMillis() - lastHvac >= rawIntervalMs()) readHvac(in, out, g, !Double.isNaN(val[0x0D]) && val[0x0D] == 0);
            boolean journeySwept = false;
            if (canUntil != 0 && !QA_DEMO && !yieldOn && !didScanning()) {
                if (System.currentTimeMillis() < canUntil) {
                    if (journey && System.currentTimeMillis() >= nextSweep) {
                        nextSweep = System.currentTimeMillis() + 4 * 60000L;
                        sweeps++;
                        journeySwept = true;
                        runProbe(in, out, g, CarProfile.get().plan("journey_plan"));
                        reaimEngine(in, out, g);
                    }
                    // Gateway CAN không phát thụ động khung thân xe (chỉ trả lời theo lệnh hỏi)
                    // khi hỏi) mà mỗi cửa sổ chặn vòng đọc 5 s → xi nhan/phanh tay/góc lái trễ. "Dò cả chuyến" bỏ nghe
                    // khi xe chạy ≥5 km/h (vẫn giữ lượt hỏi JOURNEY_PLAN 4 phút/lần).
                    boolean movingNow = !Double.isNaN(val[0x0D]) && val[0x0D] >= 5;
                    if (!(journey && movingNow)) listenCanWindow(in, out, g, journey ? 5000 : 8000);
                } else { canUntil = 0; journey = false; postCan(g, null, 0, 0, true); }
            }

            // 2.1.91 (A6): "Quét chậm khi chạy" – chỉ 4 hộp không an toàn, chỉ lệnh 22xxxx, ≤4 lệnh/vòng;
            // tạm nghỉ trong lượt hỏi 4 phút của "Dò cả chuyến" (journey sweep ưu tiên).
            boolean journeyDueSoon = journey && canListening() && System.currentTimeMillis() + 2000L >= nextSweep;
            if (driveScanOn && !QA_DEMO && !yieldOn && !didScanning() && !journeySwept && !journeyDueSoon) {
                stepDriveDidScan(in, out, g);
            }

            // 2.2.4: Dò phiên mở rộng 7C6 (có rào như đường 04 – kiểm tốc độ = 0 ngay trong runClusterExt)
            if (wantClusterExt && !QA_DEMO && !yieldOn) {
                wantClusterExt = false;
                if (clusterExtCancel) {
                    postClusterExtDone(g, CLU_EXT_ABORTED, "Đã huỷ", null, null, null, null);
                } else if (System.currentTimeMillis() - clusterExtAt > CLU_EXT_TTL_MS) {
                    postClusterExtDone(g, CLU_EXT_MOVING, "Yêu cầu quá hạn", null, null, null, null);
                } else {
                    runClusterExt(in, out, g, clusterExtAvg, clusterExtDte);
                }
            }

            if (wantClear) {
                wantClear = false;
                // 2.1.65 (QA): yêu cầu quá hạn (vd bấm lúc đang dò CAN/probe lâu) → bỏ, báo không gửi
                if (System.currentTimeMillis() - clearAt > CLEAR_TTL_MS) postClear(g, CLR_MOVING, null);
                else clearDtcGuarded(in, out, g);
            }
            if (wantDtcs) {
                wantDtcs = false;
                // mã lỗi: hỏi chung để mọi hộp (cả hộp số) cùng báo
                if (engineHdr != null && bcastHdr != null) send(in, out, "ATSH " + bcastHdr, 1500, g);
                postDtcs(g, ObdParse.dtcs(send(in, out, "03", 5000, g)));
                reaimEngine(in, out, g);
            }
            Thread.sleep(30);
        }
    }

    // ---------------- QA_DEMO ----------------

    private void demoLoop(int g) {
        postState(g, CONNECTED, "Demo");
        Set<Integer> sup = new TreeSet<Integer>();
        for (ObdParse.PidInfo p : ObdParse.TABLE) sup.add(p.pid);
        sup.remove(0x10); sup.remove(0x5E);   // giả lập xe không có MAF/fuel rate → hiện "≈ ước lượng"
        long t0 = System.currentTimeMillis();
        long lastEmit = 0;
        while (alive(g)) {
            applyPending();
            WizardListener wl = wizPending;
            if (wl != null) { wizPending = null; demoWizard(g, wl); }
            long now = System.currentTimeMillis();
            double t = (now - t0) / 1000.0;
            double rpm = 800 + 6000 * (0.5 + 0.5 * Math.sin(2 * Math.PI * t / 8.0 - Math.PI / 2));
            double kmh = 120.0 * ((t % 60.0) / 60.0);
            double[] val = nanArray();
            for (int pid : sup) val[pid] = demoValue(pid, t, rpm, kmh);
            if (bodyOn) {   // cửa phụ mở 5 s mỗi 20 s, xi nhan trái 35 s đầu mỗi 60 s
                boolean door = (t % 20.0) < 5.0, tl = (t % 60.0) < 35.0;
                boolean hz = (t % 60.0) >= 40.0 && (t % 60.0) < 50.0;   // khẩn cấp bật 10 s mỗi 60 s (kèm xi nhan để có cảnh báo giọng)
                boolean ex = (t % 60.0) >= 50.0;   // 2.1.34: 10 s cuối mỗi phút: ghế phụ có người chưa cài dây + cửa sổ trời mở
                bodyCur = new BodyState(true, false, door, false, false, door ? 0x10 : 0, true, tl || hz, false, false,
                        ex, false, ex, null, false, hz, hz, null);
            }
            trip.update(now, kmh, rpm, lphOf(val));
            if (now - lastEmit >= 700) {   // demo chỉ để chụp QA: phát thưa cho giả lập chậm khỏi ANR
                lastEmit = now;
                postData(g, snapshot(val, sup, false, 0, 14.1));
            }
            try { Thread.sleep(40); } catch (InterruptedException e) { return; }
        }
    }

    private static double demoValue(int pid, double t, double rpm, double kmh) {
        double load = Math.min(100, 20 + 70 * (rpm - 800) / 6000.0);
        switch (pid) {
            case 0x04: return load;
            case 0x05: return 88 + 8 * (0.5 + 0.5 * Math.sin(t / 10.0));
            case 0x06: return 2.5 * Math.sin(t / 3.0);
            case 0x07: return 1.5 * Math.cos(t / 5.0);
            case 0x0A: return 300;
            case 0x0B: return 30 + 0.6 * load;
            case 0x0C: return rpm;
            case 0x0D: return kmh;
            case 0x0E: return 12 + 20 * (rpm - 800) / 6000.0;
            case 0x0F: return 34;
            case 0x10: return 3 + 45 * (rpm - 800) / 6000.0;
            case 0x11: return Math.min(100, 12 + 80 * (rpm - 800) / 6000.0);
            case 0x1F: return 600 + t;
            case 0x21: return 0;
            case 0x2F: return 62;
            case 0x31: return 1240;
            case 0x33: return 101;
            case 0x3C: return 420 + 300 * (rpm - 800) / 6000.0;
            case 0x42: return 14.1;
            case 0x43: return load * 1.1;
            case 0x44: return 1.0;
            case 0x46: return 31;
            case 0x5C: return 90 + 6 * (0.5 + 0.5 * Math.sin(t / 12.0));
            case 0x5E: return 1.0 + 24 * (rpm - 800) / 6000.0;
            case 0xA6: return 45210.0;
            default:
                if (pid >= 0x14 && pid <= 0x1B) return 0.1 + 0.8 * (0.5 + 0.5 * Math.sin(t * 2 + pid));
                return 0;
        }
    }

    private void register(java.io.Closeable s, int g) {
        synchronized (lock) {
            if (g != gen) {
                try { s.close(); } catch (Throwable ignore) {}
                return;
            }
            socket = s;
        }
    }

    // ---------------- dò Mode 22 – CHỈ ĐỌC ----------------

    private static final int PROBE_TIMEOUT_MS = 1500;

    private void runProbe(InputStream in, OutputStream out, int g, String[][] plan) throws Exception {
        List<String[]> rows = new ArrayList<String[]>();
        ObdParse.Listen listen = null;
        boolean complete = false, monitoring = false;
        try {
            for (String[] grp : plan) {
                send(in, out, "ATSH " + grp[0], 1500, g);
                for (int i = 1; i < grp.length; i++) {
                    long t0 = System.currentTimeMillis();
                    String r = send(in, out, grp[i], PROBE_TIMEOUT_MS, g);
                    long ms = System.currentTimeMillis() - t0;
                    rows.add(new String[]{grp[0], grp[i], r == null ? "" : r.replace('\r', ' ').replace('\n', ' ').trim(), String.valueOf(ms)});
                }
            }
            // nghe thụ động 2 s (ATMA chỉ NGHE bus, không phát khung nào)
            for (String c : ObdParse.LISTEN_PRE) send(in, out, c, 1500, g);
            monitoring = true;
            String raw = listen(in, out, g, ObdParse.LISTEN_MS, false);
            monitoring = false;
            listen = ObdParse.parseListen(raw);
            complete = true;
        } finally {
            // BẮT BUỘC khôi phục kể cả lỗi/timeout/ngắt. Đang nghe dở → gửi 1 ký tự để dừng trước.
            if (monitoring) {
                try { out.write('\r'); out.flush(); drainUntilPrompt(in, 1500); } catch (Throwable ignore) { }
            }
            for (String c : ObdParse.LISTEN_POST) {
                try { send(in, out, c, 1500, g); } catch (Throwable ignore) { }
            }
        }
        if (complete) postProbe(g, rows, listen);
    }

    /** 2.1.91: Quét mã sâu (DID scan, CHỈ ĐỌC): Pha 1 tìm hộp có mặt, Pha 2 quét DID từng hộp (nối tiếp con trỏ A6 nếu có). */
    private void runDidScan(InputStream in, OutputStream out, int g) throws Exception {
        didScanActive = true;
        List<String> present = new ArrayList<String>();
        Set<String> parkedDoneSafe = new java.util.HashSet<String>();
        DidScan.Cursor cur = driveCursor;
        int absent = 0, totalFound = 0, scannedEcus = 0, cmdCount = 0;
        boolean aborted = false, ecusSent = false;
        String curHdr = null;
        int curDone = 0, curStart = 0, curTotal = 0, curEcuFound = 0;
        List<String[]> curPos = null;
        java.util.LinkedHashMap<String, Integer> curNeg = null;
        long curT0 = 0L;
        Throwable err = null;
        try {
            for (String c : DidScan.PRE_CMDS) send(in, out, c, 1500, g);

            // Pha 1: tìm hộp có mặt
            List<String> cands = DidScan.candidateHeaders();
            long lastProg = 0L;
            postDidProgress(g, "Tìm hộp", 0, cands.size(), 0);
            for (int i = 0; i < cands.size(); i++) {
                if (!alive(g) || didScanCancel) { aborted = true; break; }
                if (cmdCount > 0 && cmdCount % DidScan.SPEED_CHECK_EVERY == 0) {
                    if (didScanMoving(in, out, g, null)) { aborted = true; break; }
                }
                if (cmdCount > 0 && cmdCount % DidScan.PAUSE_EVERY == 0) Thread.sleep(DidScan.PAUSE_MS);
                String hdr = cands.get(i);
                send(in, out, "ATSH " + hdr, 1500, g);
                boolean hit = false;
                for (int p = 0; p < DidScan.PROBE_CMDS.length; p++) {
                    if (!alive(g) || didScanCancel) { aborted = true; break; }
                    String r = send(in, out, DidScan.PROBE_CMDS[p], PROBE_TIMEOUT_MS, g);
                    cmdCount++;
                    if (DidScan.present(r)) { hit = true; break; }
                }
                if (aborted) break;
                if (hit) present.add(hdr); else absent++;
                long now = System.currentTimeMillis();
                if (now - lastProg >= 500 || i + 1 == cands.size()) {
                    lastProg = now;
                    postDidProgress(g, "Tìm hộp", i + 1, cands.size(), present.size());
                }
            }
            if (!present.isEmpty() || absent > 0) {
                postDidChunk(g, DidScan.ecusJson(present, absent));
                ecusSent = true;
            }
            if (!aborted && cur != null && !cur.done()) {
                DidScan.Cursor adv = cur;
                while (!adv.done() && !present.contains(adv.hdr())) {
                    adv = new DidScan.Cursor(adv.ecuIdx + 1, 0, adv.found);
                }
                if (adv != cur) {
                    cur = adv;
                    driveCursor = cur;
                    postDidCursor(g, cur);
                }
            }

            // Pha 2: quét DID cho từng hộp có mặt (hộp thuộc SAFE_WHILE_DRIVING nối tiếp từ con trỏ didscan_cursor)
            for (int e = 0; e < present.size() && !aborted; e++) {
                if (!alive(g) || didScanCancel) { aborted = true; break; }
                curHdr = present.get(e);
                List<String> dids = DidScan.didsFor(curHdr);
                curStart = DidScan.startDidFor(cur, curHdr);
                curTotal = dids.size();
                if (curStart >= curTotal) {
                    if (DidScan.isSafeWhileDriving(curHdr)) parkedDoneSafe.add(curHdr);
                    curHdr = null;
                    continue;
                }
                if (!DidScan.isSafeWhileDriving(curHdr) && didScanMoving(in, out, g, null)) {
                    aborted = true;
                    curHdr = null;
                    break;
                }
                curPos = new ArrayList<String[]>();
                curNeg = new java.util.LinkedHashMap<String, Integer>();
                curDone = 0;
                curEcuFound = 0;
                curT0 = System.currentTimeMillis();
                send(in, out, "ATSH " + curHdr, 1500, g);
                // 2.2.3: ưu tiên quét trước các lệnh OBDb glossary đang suspected hoặc chưa có phản hồi (chỉ 22/21)
                Set<String> prioScanned = new HashSet<String>();
                List<ObdbGlossary.ObdbCommand> prioCmds = obdbPriorityFor(curHdr);
                if (!prioCmds.isEmpty()) {
                    ObdbGlossary.ObdbCommand prioPrev = null;
                    boolean prioUsedFcm1 = false;
                    boolean prioChangedCra = false;
                    for (int p = 0; p < prioCmds.size(); p++) {
                        if (!alive(g) || didScanCancel) { aborted = true; break; }
                        if (cmdCount > 0 && cmdCount % DidScan.SPEED_CHECK_EVERY == 0) {
                            if (didScanMoving(in, out, g, curHdr)) { aborted = true; break; }
                        }
                        if (cmdCount > 0 && cmdCount % DidScan.PAUSE_EVERY == 0) Thread.sleep(DidScan.PAUSE_MS);
                        ObdbGlossary.ObdbCommand pc = prioCmds.get(p);
                        String req = pc.requestHex();
                        if (!ObdParse.isAllowedCommand(req)) {
                            Log.w("ObdLink", "DidScan OBDb bỏ lệnh bị chặn: " + req);
                            continue;
                        }
                        List<String> atSetup = ObdbHeader.setup(prioPrev, pc);
                        boolean atBlocked = false;
                        for (int a = 0; a < atSetup.size(); a++) {
                            if (!ObdParse.isAllowedCommand(atSetup.get(a))) { atBlocked = true; break; }
                        }
                        if (atBlocked) continue;
                        for (int a = 0; a < atSetup.size(); a++) {
                            String at = atSetup.get(a);
                            send(in, out, at, 1500, g);
                            if (at.startsWith("ATCRA")) prioChangedCra = true;
                        }
                        if (pc.fcm1) prioUsedFcm1 = true;
                        String raw = send(in, out, req, PROBE_TIMEOUT_MS, g);
                        prioPrev = pc;
                        prioScanned.add(req);
                        cmdCount++;
                        String clean = raw == null ? "" : raw.replace('\r', ' ').replace('\n', ' ').trim();
                        if (DidScan.positive(req, raw)) {
                            curPos.add(new String[]{req, clean});
                            curEcuFound++;
                            totalFound++;
                            byte[] pl = ObdbSignal.extractPayload(raw, pc.svc, pc.did);
                            if (pl != null) {
                                long nowTs = System.currentTimeMillis();
                                obdbFrames.put(pc.key(), pl);
                                obdbCmdOkAt.put(pc.key(), nowTs);
                                decodeObdbCommand(pc, pl, raw, nowTs);
                            }
                        } else {
                            String code = DidScan.nrc(raw);
                            if (code != null) {
                                Integer prev = curNeg.get(code);
                                curNeg.put(code, prev == null ? 1 : prev + 1);
                            }
                        }
                    }
                    if (prioUsedFcm1) send(in, out, "ATFCSM0", 1500, g);
                    if (prioChangedCra) send(in, out, "ATAR", 1500, g);
                    send(in, out, "ATSH " + curHdr, 1500, g);
                }
                if (aborted) break;
                postDidProgress(g, curHdr, curStart, curTotal, totalFound);
                lastProg = System.currentTimeMillis();
                for (int i = curStart; i < curTotal; i++) {
                    if (!alive(g) || didScanCancel) { aborted = true; break; }
                    String c = dids.get(i);
                    if (prioScanned.contains(c)) {
                        curDone++;
                        continue;
                    }
                    if (cmdCount > 0 && cmdCount % DidScan.SPEED_CHECK_EVERY == 0) {
                        if (didScanMoving(in, out, g, curHdr)) { aborted = true; break; }
                    }
                    if (cmdCount > 0 && cmdCount % DidScan.PAUSE_EVERY == 0) Thread.sleep(DidScan.PAUSE_MS);
                    String raw = send(in, out, c, PROBE_TIMEOUT_MS, g);
                    cmdCount++;
                    curDone++;
                    String clean = raw == null ? "" : raw.replace('\r', ' ').replace('\n', ' ').trim();
                    if (DidScan.positive(c, raw)) {
                        curPos.add(new String[]{c, clean});
                        curEcuFound++;
                        totalFound++;
                    } else {
                        String code = DidScan.nrc(raw);
                        if (code != null) {
                            Integer prev = curNeg.get(code);
                            curNeg.put(code, prev == null ? 1 : prev + 1);
                        }
                    }
                    long now = System.currentTimeMillis();
                    if (now - lastProg >= 500 || i + 1 == curTotal) {
                        lastProg = now;
                        postDidProgress(g, curHdr, curStart + curDone, curTotal, totalFound);
                    }
                }
                if (curDone > 0) {
                    scannedEcus++;
                    postDidChunk(g, DidScan.chunkJson(curHdr, curDone, curPos, curNeg, System.currentTimeMillis() - curT0));
                    cur = syncParkedCursor(g, cur, curHdr, curStart + curDone, curTotal, curEcuFound, parkedDoneSafe);
                }
                curHdr = null;
                curDone = 0;
                curStart = 0;
                curTotal = 0;
                curEcuFound = 0;
                curPos = null;
                curNeg = null;
            }
        } catch (Throwable t) {
            aborted = true;
            err = t;
        } finally {
            if (!ecusSent && (!present.isEmpty() || absent > 0)) {
                postDidChunk(g, DidScan.ecusJson(present, absent));
            }
            if (curHdr != null && curDone > 0) {
                scannedEcus++;
                postDidChunk(g, DidScan.chunkJson(curHdr, curDone, curPos, curNeg, System.currentTimeMillis() - curT0));
                cur = syncParkedCursor(g, cur, curHdr, curStart + curDone, curTotal, curEcuFound, parkedDoneSafe);
            }
            didScanActive = false;
            try { send(in, out, "ATFCSM0", 1500, g); } catch (Throwable ignore) { }
            try { send(in, out, DidScan.RESTORE_ST, 1500, g); } catch (Throwable ignore) { }
            for (String c : ObdParse.LISTEN_POST) {
                try { send(in, out, c, 1500, g); } catch (Throwable ignore) { }
            }
            try { reaimEngine(in, out, g); } catch (Throwable ignore) { }
            postDidDone(g, scannedEcus, totalFound, aborted);
        }
        if (err instanceof Exception) throw (Exception) err;
        if (err instanceof Error) throw (Error) err;
        if (err != null) throw new IOException(err);
    }

    /** A6: đồng bộ con trỏ didscan_cursor sau khi quét sâu lúc đỗ đi qua 1 hộp thuộc SAFE_WHILE_DRIVING. */
    private DidScan.Cursor syncParkedCursor(int g, DidScan.Cursor cur, String hdr, int reached, int total, int ecuFound, Set<String> doneSafe) {
        if (!DidScan.isSafeWhileDriving(hdr)) return cur;
        if (reached >= total) doneSafe.add(hdr);
        DidScan.Cursor base = cur == null ? new DidScan.Cursor(0, 0, 0) : cur;
        DidScan.Cursor updated = DidScan.advanceParkedCursor(base, hdr, reached, ecuFound);
        while (updated != null && !updated.done() && doneSafe.contains(updated.hdr())) {
            updated = new DidScan.Cursor(updated.ecuIdx + 1, 0, updated.found);
        }
        if (updated != null && updated != cur) {
            driveCursor = updated;
            postDidCursor(g, updated);
            return updated;
        }
        return cur;
    }

    /**
     * 2.1.91 (A6) / 2.1.96 (A1): 1 bước "Quét chậm khi chạy":
     * - Chỉ 4 hộp cố định DidScan.SAFE_WHILE_DRIVING (7A0, 770, 7B3, 7C6); tuyệt đối không 7D* / 7E*.
     * - Chỉ lệnh 22xxxx, tối đa DidScan.DRIVE_BATCH (4) lệnh / vòng, nhịp ≤ ~5 lệnh/giây.
     * - Phát chunk từng đoạn (kèm "mode":"drive","from","to") mỗi ≥50 DID hoặc ≥120 s (có ≥1 lệnh) và lưu cursor sau mỗi lần phát;
     *   xong 1 hộp → phát đoạn cuối; xong cả 4 hộp → tự tắt + postDriveDone.
     */
    private void stepDriveDidScan(InputStream in, OutputStream out, int g) throws Exception {
        if (!driveScanOn || QA_DEMO || didScanning() || !alive(g)) return;
        long now = System.currentTimeMillis();
        if (lastDriveStep != 0L && now - lastDriveStep < DidScan.DRIVE_MIN_INTERVAL_MS) return;

        DidScan.Cursor cur;
        synchronized (driveChunkLock) {
            cur = driveCursor;
        }
        if (cur == null) cur = new DidScan.Cursor(0, 0, 0);
        if (cur.done()) {
            flushDriveChunk(g);
            driveScanOn = false;
            postDriveDone(g, cur.found);
            return;
        }

        String hdr = cur.hdr();
        if (!DidScan.isSafeWhileDriving(hdr)) {
            driveScanOn = false;
            return;
        }

        List<String> dids = DidScan.driveDidsFor(hdr);
        if (dids.isEmpty() || cur.didIdx >= dids.size()) {
            DidScan.Cursor next = DidScan.nextCursor(cur, 0, 0);
            synchronized (driveChunkLock) { driveCursor = next; }
            postDidCursor(g, next);
            if (next.done()) {
                flushDriveChunk(g);
                driveScanOn = false;
                postDriveDone(g, next.found);
            }
            return;
        }

        String oldChunk;
        synchronized (driveChunkLock) {
            oldChunk = driveChunk.flushIfMismatch(hdr, cur.didIdx, now);
        }
        if (oldChunk != null) {
            postDidChunk(g, oldChunk);
            postDidCursor(g, cur);
        }

        int count = Math.min(DidScan.DRIVE_BATCH, dids.size() - cur.didIdx);
        String back = engineHdr != null ? engineHdr : (bcastHdr != null ? bcastHdr : "7DF");
        int sent = 0;
        DidScan.Cursor stepCur = cur;
        try {
            send(in, out, DidScan.PRE_CMDS[0], 1500, g);
            send(in, out, "ATSH " + hdr, 1500, g);
            for (int k = 0; k < count; k++) {
                if (!alive(g) || !driveScanOn || wantDidScan) break;
                int didIdx = cur.didIdx + k;
                String c = dids.get(didIdx);
                if (!DidScan.isDriveCommand(c) || !ObdParse.isAllowedCommand(c)) continue;
                String raw = send(in, out, c, PROBE_TIMEOUT_MS, g);
                sent++;
                driveTouched = true;
                String clean = raw == null ? "" : raw.replace('\r', ' ').replace('\n', ' ').trim();
                boolean isPos = DidScan.positive(c, raw);
                String nrcCode = isPos ? null : DidScan.nrc(raw);
                long cmdNow = System.currentTimeMillis();
                String emitted;
                DidScan.Cursor emittedCur = null;
                synchronized (driveChunkLock) {
                    stepCur = DidScan.nextCursor(stepCur, 1, isPos ? 1 : 0);
                    driveCursor = stepCur;
                    emitted = driveChunk.record(hdr, didIdx, c, clean, isPos, nrcCode, cmdNow);
                    if (emitted != null) emittedCur = stepCur;
                }
                if (emitted != null) {
                    postDidChunk(g, emitted);
                    postDidCursor(g, emittedCur);
                }
            }
        } finally {
            lastDriveStep = System.currentTimeMillis();
            try { send(in, out, DidScan.RESTORE_ST, 1500, g); } catch (InterruptedException ie) { throw ie; } catch (Throwable ignore) { }
            try { send(in, out, "ATSH " + back, 1500, g); } catch (InterruptedException ie) { throw ie; } catch (Throwable ignore) { }
        }

        if (sent > 0) {
            boolean ecuFinished = stepCur.done() || stepCur.ecuIdx != cur.ecuIdx;
            if (ecuFinished) {
                if (!flushDriveChunk(g)) postDidCursor(g, stepCur);
            }
            if (stepCur.done()) {
                driveScanOn = false;
                postDriveDone(g, stepCur.found);
            }
        }
    }

    private boolean flushDriveChunk(int g) {
        String json;
        DidScan.Cursor cur;
        synchronized (driveChunkLock) {
            json = driveChunk.flush(System.currentTimeMillis());
            cur = driveCursor;
        }
        if (json != null) {
            postDidChunk(g, json);
            if (cur != null) postDidCursor(g, cur);
            return true;
        }
        return false;
    }

    /** Kiểm tốc độ 010D từ hộp động cơ giữa lúc quét DID; xong trả ATSH về restoreHdr (nếu khác null). */
    private boolean didScanMoving(InputStream in, OutputStream out, int g, String restoreHdr) throws Exception {
        String eng = engineHdr != null ? engineHdr : (bcastHdr != null ? bcastHdr : "7DF");
        send(in, out, "ATSH " + eng, 1500, g);
        double spd = ObdParse.decode(0x0D, send(in, out, "010D", 1500, g));
        if (!Double.isNaN(spd) && spd > 0) return true;
        if (restoreHdr != null) send(in, out, "ATSH " + restoreHdr, 1500, g);
        return false;
    }

    private void postDidProgress(final int g, final String hdr, final int done, final int total, final int found) {
        main.post(new Runnable() {
            @Override public void run() {
                DidScanListener l = didScanListener;
                if (g == gen && l != null) l.onProgress(hdr, done, total, found);
            }
        });
    }

    private void postDidChunk(final int g, final String json) {
        main.post(new Runnable() {
            @Override public void run() {
                DidScanListener l = didScanListener;
                if (g == gen && l != null) l.onChunk(json);
            }
        });
    }

    private void postDidDone(final int g, final int ecus, final int found, final boolean aborted) {
        main.post(new Runnable() {
            @Override public void run() {
                DidScanListener l = didScanListener;
                if (g == gen && l != null) l.onDone(ecus, found, aborted);
            }
        });
    }

    private void postDidCursor(final int g, final DidScan.Cursor cursor) {
        main.post(new Runnable() {
            @Override public void run() {
                DidScanListener l = didScanListener;
                if (g == gen && l != null) l.onCursor(cursor);
            }
        });
    }

    private void postDriveDone(final int g, final int found) {
        main.post(new Runnable() {
            @Override public void run() {
                DidScanListener l = didScanListener;
                if (g == gen && l != null) l.onDriveDone(found);
            }
        });
    }

    /** Gửi ATMA, đọc có giới hạn thời gian (2 s) + bộ đệm (64 KB) rồi gửi 1 ký tự để dừng và đọc tới '>'. */
    private String listen(InputStream in, OutputStream out, int g, int ms, boolean abortable) throws Exception {
        if (!ObdParse.isAllowedCommand(ObdParse.LISTEN_CMD)) throw new SecurityException("ATMA bị chặn");
        while (in.available() > 0) in.read();
        out.write((ObdParse.LISTEN_CMD + "\r").getBytes("US-ASCII"));
        out.flush();
        StringBuilder sb = new StringBuilder();
        long end = System.currentTimeMillis() + ms;
        while (System.currentTimeMillis() < end) {
            if (!alive(g)) throw new InterruptedException();
            if (abortable && (wizCancel || wizSkip)) break;
            int n = in.available();
            if (n > 0) {
                int ch = in.read();
                if (ch < 0) throw new IOException("ngắt kết nối");
                if (sb.length() < ObdParse.LISTEN_MAX_CHARS) sb.append((char) ch);
                if (ch == '>') return sb.toString();   // ELM tự dừng (vd BUFFER FULL)
            } else {
                Thread.sleep(2);
            }
        }
        out.write('\r');    // 1 ký tự bất kỳ → ELM ngừng nghe
        out.flush();
        long end2 = System.currentTimeMillis() + 1500;
        while (System.currentTimeMillis() < end2) {
            int n = in.available();
            if (n > 0) {
                int ch = in.read();
                if (ch < 0) throw new IOException("ngắt kết nối");
                if (sb.length() < ObdParse.LISTEN_MAX_CHARS) sb.append((char) ch);
                if (ch == '>') break;
            } else {
                Thread.sleep(2);
            }
        }
        return sb.toString();
    }

    private static void drainUntilPrompt(InputStream in, long ms) throws Exception {
        long end = System.currentTimeMillis() + ms;
        int cap = ObdParse.LISTEN_MAX_CHARS * 4;
        while (System.currentTimeMillis() < end && cap > 0) {
            int n = in.available();
            if (n > 0) { cap--; if (in.read() == '>') return; } else Thread.sleep(2);
        }
    }

    private void postWizStep(final int g, final WizardListener wl, final String[][] steps, final int i, final long endAt) {
        final String[] st = steps[i];
        main.post(new Runnable() {
            @Override public void run() { if (g == gen) wl.onStep(i, steps.length, st[0], st[1], st[2], endAt); }
        });
    }

    private void postWizDone(final int g, final WizardListener wl, final List<SignalWizard.Step> steps, final List<SignalWizard.ScanRow> scan, final int status) {
        main.post(new Runnable() {
            @Override public void run() { if (g == gen) wl.onDone(steps, scan, status); }
        });
    }

    private void postWizScan(final int g, final WizardListener wl, final int done, final int total) {
        main.post(new Runnable() {
            @Override public void run() { if (g == gen) wl.onScan(done, total); }
        });
    }

    private static String clean(String r) {
        return r == null ? "" : r.replace('\r', ' ').replace('\n', ' ').trim();
    }

    private void m22Round(InputStream in, OutputStream out, int g, SignalWizard.Step st, String phase) throws Exception {
        for (String[] grp : SignalWizard.m22()) {
            send(in, out, "ATSH " + grp[0], 1500, g);
            for (int i = 1; i < grp.length; i++) {
                String r = send(in, out, grp[i], 1200, g);
                st.m22.add(new String[]{phase, grp[0], grp[i], clean(r)});
            }
        }
        send(in, out, "ATSH 7DF", 1500, g);
    }

    /** Hộp không có / không trả lời: rỗng, NO DATA, CAN ERROR, ?, STOPPED, UNABLE TO CONNECT. */
    private static boolean scanDead(String r) {
        String u = clean(r).toUpperCase(java.util.Locale.ROOT);
        return u.isEmpty() || u.contains("NO DATA") || u.contains("CAN ERROR") || u.equals("?") || u.contains("STOPPED") || u.contains("UNABLE");
    }

    /** Pha 0: dò DID mode 22. Trả null nếu bị huỷ giữa chừng (kết quả đã có thì nằm trong rows). */
    private void scanPhase(InputStream in, OutputStream out, int g, WizardListener wl, List<SignalWizard.ScanRow> rows) throws Exception {
        int total = SignalWizard.scanTotal(), done = 0, sent = 0;
        postWizScan(g, wl, 0, total);
        for (String[] grp : SignalWizard.scan()) {
            if (wizCancel) return;
            send(in, out, "ATSH " + grp[0], 1500, g);
            int deadRun = 0;
            boolean skipHdr = false;
            for (int i = 1; i < grp.length; i++) {
                if (wizCancel) return;
                done++;
                if (skipHdr || sent >= SignalWizard.SCAN_MAX_CMDS) { if (done % 4 == 0 || i == grp.length - 1) postWizScan(g, wl, done, total); continue; }
                String r = clean(send(in, out, "22" + grp[i], SignalWizard.SCAN_TIMEOUT_MS, g));
                sent++;
                boolean pos = ObdParse.isPositive22(r, grp[i]);
                rows.add(new SignalWizard.ScanRow(grp[0], grp[i], r, pos));
                if (deadRun >= 0) {
                    if (!pos && scanDead(r)) { if (++deadRun >= SignalWizard.SCAN_DEAD_AFTER) skipHdr = true; }
                    else deadRun = -1;   // đã có trả lời (dương hoặc mã lỗi) → hộp có thật, không bỏ header
                }
                if (done % 2 == 0) postWizScan(g, wl, done, total);
            }
            postWizScan(g, wl, done, total);
        }
        send(in, out, "ATSH 7DF", 1500, g);
    }

    private void runWizard(InputStream in, OutputStream out, int g, WizardListener wl) throws Exception {
        List<SignalWizard.Step> res = new ArrayList<SignalWizard.Step>();
        List<SignalWizard.ScanRow> scan = new ArrayList<SignalWizard.ScanRow>();
        int status = WIZ_OK;
        final boolean fast = wizFast;
        final String[][] steps = fast ? SignalWizard.fastSteps() : SignalWizard.STEPS;
        final long stepMs = fast ? SignalWizard.STEP_MAX_MS_FAST : SignalWizard.STEP_MS;
        final int readTimeout = fast ? SignalWizard.FAST_TIMEOUT_MS : SignalWizard.READ_TIMEOUT_MS;
        final int maxReads = fast ? SignalWizard.MAX_READS_FAST : SignalWizard.MAX_READS;
        try {
            // an toàn: xe phải đứng yên trước khi quét (010D ở header chuẩn 7DF)
            send(in, out, "ATSH 7DF", 1500, g);
            double kmh0 = ObdParse.decode(0x0D, send(in, out, "010D", 1500, g));
            if (!Double.isNaN(kmh0) && kmh0 > 0) status = WIZ_MOVING;
            List<String[]> hits = new ArrayList<String[]>();
            if (fast) {
                for (String[] grp : SignalWizard.fast()) for (int q = 1; q < grp.length; q++) hits.add(new String[]{grp[0], grp[q]});
            } else {
                if (status == WIZ_OK) scanPhase(in, out, g, wl, scan);
                for (SignalWizard.ScanRow r : scan) if (r.pos) hits.add(new String[]{r.hdr, r.did});
            }
            for (int i = 0; status == WIZ_OK && i < steps.length; i++) {
                if (wizCancel) { status = WIZ_CANCELLED; break; }
                wizSkip = false;
                wizNext = false;
                double kmh = ObdParse.decode(0x0D, send(in, out, "010D", 1500, g));
                if (!Double.isNaN(kmh) && kmh > 0) { status = WIZ_MOVING; break; }
                SignalWizard.Step st = new SignalWizard.Step(steps[i][0]);
                st.t0 = System.currentTimeMillis();
                long endAt = st.t0 + stepMs;
                postWizStep(g, wl, steps, i, endAt);
                if (hits.isEmpty()) {
                    m22Round(in, out, g, st, "start");
                    while (System.currentTimeMillis() < endAt - 1500 && !wizCancel && !wizSkip) Thread.sleep(50);
                    m22Round(in, out, g, st, "end");
                } else {
                    String curHdr = null;
                    int k = 0;
                    long lastSpd = System.currentTimeMillis();
                    while (System.currentTimeMillis() < endAt && !wizCancel && !wizSkip && !(fast && wizNext)) {
                        if (fast && System.currentTimeMillis() - lastSpd >= SignalWizard.SPEED_CHECK_MS) {
                            send(in, out, "ATSH 7DF", 1500, g);
                            double kv = ObdParse.decode(0x0D, send(in, out, "010D", 1500, g));
                            lastSpd = System.currentTimeMillis();
                            curHdr = null;   // lần đọc kế tự đặt lại header nhóm
                            if (!Double.isNaN(kv) && kv > 0) { status = WIZ_MOVING; break; }
                        }
                        String[] h = hits.get(k++ % hits.size());
                        if (!h[0].equals(curHdr)) { send(in, out, "ATSH " + h[0], 1500, g); curHdr = h[0]; }
                        long now = System.currentTimeMillis();
                        String r = clean(send(in, out, "22" + h[1], readTimeout, g));
                        String key = h[0] + ":" + h[1];
                        List<String[]> lst = st.reads.get(key);
                        if (lst == null) { lst = new ArrayList<String[]>(); st.reads.put(key, lst); }
                        if (lst.size() < maxReads && (lst.isEmpty() || !lst.get(lst.size() - 1)[1].equals(r))) {
                            lst.add(new String[]{String.valueOf(now - st.t0), r});
                        }
                    }
                    send(in, out, "ATSH 7DF", 1500, g);
                }
                st.t1 = System.currentTimeMillis();
                if (fast) {
                    if (wizSkip) st.skipped = true;
                    else if (status == WIZ_OK && !wizCancel && !wizNext) st.timeout = true;
                }
                res.add(st);
                if (status != WIZ_OK) break;
                if (!fast) while (System.currentTimeMillis() < endAt && !wizCancel && !wizSkip) Thread.sleep(50);
            }
            if (wizCancel && status == WIZ_OK) status = WIZ_CANCELLED;
        } catch (InterruptedException ie) {
            throw ie;
        } catch (Throwable e) {
            Log.w("ObdLink", "wizard lỗi: " + e);
            status = WIZ_ERROR;
        } finally {
            // luôn khôi phục (kể cả huỷ giữa chừng): ATSH 7DF nằm trong LISTEN_POST
            for (String c : ObdParse.LISTEN_POST) {
                try { send(in, out, c, 1500, g); } catch (Throwable ignore) { }
            }
            wizCancel = false;
            wizSkip = false;
            wizNext = false;
        }
        postWizDone(g, wl, res, scan, status);
    }

    /** QA_DEMO: chạy giả (không I/O) để chụp ảnh màn hình. */
    private void demoWizard(int g, WizardListener wl) {
        List<SignalWizard.Step> res = new ArrayList<SignalWizard.Step>();
        List<SignalWizard.ScanRow> scan = new ArrayList<SignalWizard.ScanRow>();
        int status = WIZ_OK;
        final boolean fast = wizFast;
        final String[][] steps = fast ? SignalWizard.fastSteps() : SignalWizard.STEPS;
        final long stepMs = fast ? SignalWizard.STEP_MAX_MS_FAST : SignalWizard.STEP_MS;
        int total = fast ? 0 : SignalWizard.scanTotal();
        try {
            for (int d = 0; !fast && d <= total && !wizCancel && alive(g); d += Math.max(1, total / 12)) {
                postWizScan(g, wl, Math.min(d, total), total);
                Thread.sleep(120);
            }
        } catch (InterruptedException e) { return; }
        if (!fast) postWizScan(g, wl, total, total);
        if (!fast) scan.add(new SignalWizard.ScanRow("7A0", "B001", "00F 0:62B001E00000 1:00000000", true));
        if (!fast) scan.add(new SignalWizard.ScanRow("7A0", "B002", "62B00201", true));
        if (!fast) scan.add(new SignalWizard.ScanRow("7A0", "B003", "7F2231", false));
        if (!fast) scan.add(new SignalWizard.ScanRow("770", "BC01", "NO DATA", false));
        for (int i = 0; i < steps.length; i++) {
            if (wizCancel) { status = WIZ_CANCELLED; break; }
            wizSkip = false;
            wizNext = false;
            SignalWizard.Step st = new SignalWizard.Step(steps[i][0]);
            st.t0 = System.currentTimeMillis();
            long endAt = st.t0 + stepMs;
            postWizStep(g, wl, steps, i, fast ? st.t0 + SignalWizard.STEP_MAX_MS_FAST : endAt);
            List<String[]> a = new ArrayList<String[]>();
            a.add(new String[]{"0", "62B00100"});
            a.add(new String[]{"2500", "62B00101"});
            st.reads.put("7A0:B001", a);
            st.listen = ObdParse.parseListen("");
            while (System.currentTimeMillis() < endAt && !wizCancel && !wizSkip && !wizNext && alive(g)) {
                try { Thread.sleep(50); } catch (InterruptedException e) { return; }
            }
            st.t1 = System.currentTimeMillis();
            res.add(st);
        }
        if (wizCancel && status == WIZ_OK) status = WIZ_CANCELLED;
        wizCancel = false;
        wizNext = false;
        postWizDone(g, wl, res, scan, status);
    }

    private void postClear(final int g, final int res, final List<String> after) {
        main.post(new Runnable() {
            @Override public void run() {
                ClearListener c = clearListener;
                if (g == gen && c != null) c.onClear(res, after);
            }
        });
    }

    /**
     * 2.1.65: ĐƯỜNG DUY NHẤT gửi lệnh "04" (xoá mã lỗi + tắt đèn check, mất freeze frame).
     * Rào: (1) chỉ khi biết chắc tốc độ = 0 và vòng tua không cao (&lt;1500, tức nổ không tải hoặc tắt máy);
     * (2) lệnh là hằng "04", không nhận chuỗi từ ngoài; (3) whitelist chung isAllowedCommand KHÔNG đổi;
     * (4) xong đọc lại "03" và báo kết quả. UI đã xác nhận 2 bước trước khi đặt cờ.
     */
    private void clearDtcGuarded(InputStream in, OutputStream out, int g) throws Exception {
        // 2.1.65 (QA): đọc MỚI tốc độ + vòng tua ngay trước khi gửi – không dùng số đã lưu (có thể cũ).
        double spd = ObdParse.decode(0x0D, send(in, out, cmd(0x0D), 3000, g));
        double rpm = ObdParse.decode(0x0C, send(in, out, cmd(0x0C), 3000, g));
        if (Double.isNaN(spd) || spd != 0 || (!Double.isNaN(rpm) && rpm >= 1500)) {
            postClear(g, CLR_MOVING, null);
            return;
        }
        if (engineHdr != null && bcastHdr != null) send(in, out, "ATSH " + bcastHdr, 1500, g);
        String r = sendRaw(in, out, "04", 5000, g);
        boolean pos = false;   // 2.1.65 (QA): phản hồi dương = khung bắt đầu bằng 44 (bỏ qua header 7Ex nếu bật)
        if (r != null) for (String line : r.toUpperCase(Locale.ROOT).split("[\\r\\n>]+")) {
            String h = line.trim().replace(" ", "");   // ATS0: không khoảng trắng; ATH1: 7Ex + byte độ dài + 44
            if (h.startsWith("44") || h.matches("7E[8-F][0-9A-F]{2}44.*") || h.matches("18DAF1[0-9A-F]{2}[0-9A-F]{2}44.*")) { pos = true; break; }
        }
        try { Thread.sleep(800); } catch (InterruptedException e) { throw e; }
        List<String> after = ObdParse.dtcs(send(in, out, "03", 5000, g));
        reaimEngine(in, out, g);
        if (after != null) postDtcs(g, after);
        postClear(g, !pos ? CLR_NORESP : (after != null && after.isEmpty() ? CLR_OK : CLR_LEFT), after);
    }

    private void postClusterExtProgress(final int g, final int done, final int total, final int found) {
        main.post(new Runnable() {
            @Override public void run() {
                ClusterExtListener l = clusterExtListener;
                if (g == gen && l != null) l.onProgress(done, total, found);
            }
        });
    }

    private void postClusterExtDone(final int g, final int status, final String detail,
                                    final Map<String, String> pos, final Map<String, Integer> neg,
                                    final List<ClusterExt.Match> matches, final String eventJson) {
        main.post(new Runnable() {
            @Override public void run() {
                ClusterExtListener l = clusterExtListener;
                if (g == gen && l != null) l.onDone(status, detail, pos, neg, matches, eventJson);
            }
        });
    }

    /**
     * 2.2.4: ĐƯỜNG DUY NHẤT gửi phiên mở rộng 10 03 – CHỈ trên cụm đồng hồ 7C6, theo khuôn clearDtcGuarded ("04").
     * Rào:
     * (1) tốc độ biết chắc = 0 (đọc MỚI 010D ngay trước khi gửi);
     * (2) lệnh chỉ lấy từ hằng số ClusterExt (không nhận chuỗi từ ngoài), kiểm qua ClusterExt.isClusterExtCommand;
     * (3) KHÔNG đổi whitelist chung ObdParse.isAllowedCommand ("1003" vẫn bị chặn ở đó);
     * (4) phản hồi khác 50 03 ⇒ dừng; 7F xx 7F/11/12/33 ⇒ dừng; luôn gửi 1001 + ATAR + trả header trong finally;
     * (5) xe chạy (>0 km/h) giữa chừng ⇒ dừng ngay.
     */
    private void runClusterExt(InputStream in, OutputStream out, int g, double avgL100, double dteKm) throws Exception {
        clusterExtActive = true;
        String back = engineHdr != null ? engineHdr : (bcastHdr != null ? bcastHdr : "7DF");
        Map<String, String> pos = new LinkedHashMap<String, String>();
        Map<String, Integer> neg = new LinkedHashMap<String, Integer>();
        int status = CLU_EXT_OK;
        String detail = "";
        boolean touched7c6 = false;
        final String cxAtsh = ClusterExt.cmdAtsh(), cxAtcra = ClusterExt.cmdAtcra();   // 2.3.24: chụp một lần cho cả phiên
        try {
            // Rào (1): đọc MỚI tốc độ từ hộp động cơ ngay trước khi mở phiên – biết chắc = 0
            send(in, out, "ATAR", 1500, g);
            send(in, out, "ATSH " + back, 1500, g);
            double spd0 = ObdParse.decode(0x0D, send(in, out, cmd(0x0D), 3000, g));
            if (Double.isNaN(spd0) || spd0 != 0.0) {
                status = CLU_EXT_MOVING;
                detail = "Xe không đứng yên (tốc độ chưa biết hoặc > 0 km/h)";
                return;
            }

            // 2.3.24: chụp header/RAX một lần cho cả phiên (hồ sơ đổi giữa chừng không đổi đích); header không hợp lệ → từ chối, không gửi gì
            if (cxAtsh.length() != 8 || cxAtcra.length() != 9) {
                status = CLU_EXT_DENIED;
                detail = "Hồ sơ xe không có header cụm đồng hồ hợp lệ (7C0–7C7)";
                return;
            }
            List<String> dids = ClusterExt.didCommands();
            postClusterExtProgress(g, 0, dids.size(), 0);

            // Rào (2): chỉ gửi hằng số thuộc ClusterExt tới 7C6 / 7CE
            touched7c6 = true;
            sendClusterExt(in, out, cxAtsh, 1500, g);
            sendClusterExt(in, out, cxAtcra, 1500, g);
            String extResp = sendClusterExt(in, out, ClusterExt.CMD_EXT_SESSION, 2000, g);

            // Rào (4): phản hồi khác 50 03 ⇒ dừng ngay
            if (!ClusterExt.isPositiveExtSession(extResp)) {
                String nrc = ClusterExt.extractNrc(extResp);
                if (nrc != null) {
                    Integer curN = neg.get(nrc);
                    neg.put(nrc, curN == null ? 1 : curN + 1);
                }
                status = CLU_EXT_DENIED;
                String shortR = extResp == null ? "NO DATA" : extResp.replace('\r', ' ').replace('\n', ' ').trim();
                if (shortR.length() > 40) shortR = shortR.substring(0, 40);
                detail = "Cụm không cho phiên mở rộng" + (nrc != null ? (" (7F 10 " + nrc + ")") : (" (" + shortR + ")"));
                return;
            }

            long lastTpAt = System.currentTimeMillis();
            long lastProgAt = 0L;
            for (int i = 0; i < dids.size(); i++) {
                if (!alive(g) || clusterExtCancel) {
                    status = CLU_EXT_ABORTED;
                    detail = "Đã huỷ";
                    break;
                }
                // Rào (5): kiểm lại tốc độ định kỳ; xe chạy (>0 km/h) giữa chừng ⇒ dừng ngay
                if (i > 0 && i % ClusterExt.SPEED_CHECK_EVERY == 0) {
                    send(in, out, "ATAR", 1500, g);
                    send(in, out, "ATSH " + back, 1500, g);
                    double curSpd = ObdParse.decode(0x0D, send(in, out, cmd(0x0D), 1500, g));
                    if (Double.isNaN(curSpd) || curSpd > 0.0) {
                        status = CLU_EXT_MOVING;
                        detail = "Xe bắt đầu chạy – đã dừng dò ngay";
                        break;
                    }
                    sendClusterExt(in, out, cxAtsh, 1500, g);
                    sendClusterExt(in, out, cxAtcra, 1500, g);
                    sendClusterExt(in, out, ClusterExt.CMD_TESTER_PRESENT, 1000, g);
                    lastTpAt = System.currentTimeMillis();
                }

                // Giữ phiên mở rộng bằng 3E80 mỗi ≤ 2 s
                long now = System.currentTimeMillis();
                if (now - lastTpAt >= ClusterExt.TESTER_PRESENT_MS) {
                    sendClusterExt(in, out, ClusterExt.CMD_TESTER_PRESENT, 1000, g);
                    lastTpAt = System.currentTimeMillis();
                }

                String didCmd = dids.get(i);
                String raw = sendClusterExt(in, out, didCmd, PROBE_TIMEOUT_MS, g);
                String payloadHex = ClusterExt.extractDidPayloadHex(didCmd, raw);
                if (payloadHex != null) {
                    pos.put(didCmd.substring(2), payloadHex);
                } else {
                    String nrc = ClusterExt.extractNrc(raw);
                    if (nrc != null) {
                        Integer curN = neg.get(nrc);
                        neg.put(nrc, curN == null ? 1 : curN + 1);
                        // Rào (4): 7F xx 7F/11/12/33 ⇒ dừng ngay
                        if (ClusterExt.isStopNrc(nrc)) {
                            status = CLU_EXT_DENIED;
                            detail = "Cụm từ chối (NRC " + nrc + ") tại " + didCmd;
                            break;
                        }
                    }
                }

                long pNow = System.currentTimeMillis();
                if (pNow - lastProgAt >= 500L || i + 1 == dids.size()) {
                    lastProgAt = pNow;
                    postClusterExtProgress(g, i + 1, dids.size(), pos.size());
                }
            }
        } finally {
            try {
                // Rào (4): luôn gửi 1001 (về phiên mặc định trên 7C6) + ATAR + trả header trong finally
                if (touched7c6) {
                    try { sendClusterExt(in, out, cxAtsh, 1500, g); } catch (InterruptedException ie) { throw ie; } catch (Throwable ignore) { }
                    try { sendClusterExt(in, out, cxAtcra, 1500, g); } catch (InterruptedException ie) { throw ie; } catch (Throwable ignore) { }
                    try { sendClusterExt(in, out, ClusterExt.CMD_DEFAULT_SESSION, 1500, g); } catch (InterruptedException ie) { throw ie; } catch (Throwable ignore) { }
                }
                try { send(in, out, "ATAR", 1500, g); } catch (InterruptedException ie) { throw ie; } catch (Throwable ignore) { }
                try { send(in, out, "ATSH " + back, 1500, g); } catch (InterruptedException ie) { throw ie; } catch (Throwable ignore) { }
            } finally {
                clusterExtActive = false;
            }
        }

        List<ClusterExt.Match> matches = ClusterExt.findMatches(pos, avgL100, dteKm);
        String statusName = status == CLU_EXT_OK ? "ok"
                : status == CLU_EXT_MOVING ? "moving"
                : status == CLU_EXT_DENIED ? "denied" : "aborted";
        if (status == CLU_EXT_OK) {
            detail = "Quét xong 7C6: " + pos.size() + " DID dương, " + matches.size() + " ứng viên";
        }
        String eventJson = ClusterExt.toEventJson(avgL100, dteKm, pos, neg, matches, statusName);
        postClusterExtDone(g, status, detail, pos, neg, matches, eventJson);
    }

    /** 2.2.4: gửi lệnh phiên mở rộng 7C6 – CHỈ chấp nhận hằng số từ ClusterExt.isClusterExtCommand. */
    private String sendClusterExt(InputStream in, OutputStream out, String cmd, int timeoutMs, int g) throws Exception {
        if (!ClusterExt.isClusterExtCommand(cmd)) {
            Log.w("ObdLink", "TỪ CHỐI lệnh ngoài kế hoạch ClusterExt: " + cmd);
            throw new SecurityException("lệnh bị chặn (ngoài ClusterExt): " + cmd);
        }
        if (ClusterExt.CMD_EXT_SESSION.equals(cmd)) {
            return sendRaw(in, out, ClusterExt.CMD_EXT_SESSION, timeoutMs, g);
        }
        return send(in, out, cmd, timeoutMs, g);
    }

    private void postProbe(final int g, final List<String[]> rows, final ObdParse.Listen listen) {
        main.post(new Runnable() {
            @Override public void run() {
                ProbeListener pl = probeListener;
                if (g == gen && pl != null) pl.onProbe(rows, listen);
            }
        });
    }

    /** Gửi 1 lệnh, đọc đến dấu '>' hoặc hết timeout. Có DANH SÁCH TRẮNG CỨNG: chỉ AT*, 01, 03, 09, 22. */
    private String send(InputStream in, OutputStream out, String cmd, int timeoutMs, int g) throws Exception {
        if (!ObdParse.isAllowedCommand(cmd)) {
            Log.w("ObdLink", "TỪ CHỐI lệnh ngoài danh sách trắng: " + cmd);
            throw new SecurityException("lệnh bị chặn (chỉ đọc): " + cmd);
        }
        return sendRaw(in, out, cmd, timeoutMs, g);
    }

    /** 2.1.65 / 2.2.4: gửi không kiểm whitelist – CHỈ gọi từ send(), clearDtcGuarded("04") và sendClusterExt("1003"). */
    private String sendRaw(InputStream in, OutputStream out, String cmd, int timeoutMs, final int g) throws Exception {
        while (in.available() > 0) in.read(); // xả rác còn lại
        out.write((cmd + "\r").getBytes("US-ASCII"));
        out.flush();
        return ObdWifi.readToPrompt(in, timeoutMs, new ObdWifi.Alive() { public boolean ok() { return alive(g); } });
    }

    /** 2.1.75: socket TCP tới ELM327 Wi-Fi; ưu tiên đi qua mạng Wi-Fi (box có thể đang ưu tiên 4G/LAN khác). */
    private java.net.Socket newWifiSocket() {
        try {
            if (bleCtx != null) {
                android.net.ConnectivityManager cm = (android.net.ConnectivityManager) bleCtx.getSystemService(android.content.Context.CONNECTIVITY_SERVICE);
                if (cm != null) for (android.net.Network n : cm.getAllNetworks()) {
                    android.net.NetworkCapabilities nc = cm.getNetworkCapabilities(n);
                    if (nc != null && nc.hasTransport(android.net.NetworkCapabilities.TRANSPORT_WIFI))
                        return n.getSocketFactory().createSocket();
                }
            }
        } catch (Throwable ignore) { }
        return new java.net.Socket();
    }
}


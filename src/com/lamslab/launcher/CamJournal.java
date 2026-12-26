package com.lamslab.launcher;

import android.annotation.TargetApi;
import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.SurfaceTexture;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.media.MediaDataSource;
import android.media.MediaPlayer;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.text.TextUtils;
import android.util.Log;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.Surface;
import android.view.TextureView;
import android.view.View;
import android.view.ViewGroup;
import android.webkit.JavascriptInterface;
import android.webkit.WebResourceError;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.TextView;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Collections;
import java.util.Comparator;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * "Nhật ký" – chuyến đi theo GPS của cam + bản đồ OpenStreetMap + video đúng chỗ đang chạm.
 * 2.3.62: hỗ trợ chế độ Album (CamAlbum) CHỈ khi xe đỗ (<3 km/h), thanh cảnh báo dính trên cùng + nút Thoát,
 * tự thoát khi xe chạy ≥3 km/h / 5 phút không thao tác (tối đa 15 phút khi đang tải) / rời màn / onPause-onDestroy.
 */
public class CamJournal extends LinearLayout {
    public interface Callback {
        void onBack();
        JSONObject whereNow();
        void onReport(String type, JSONObject d);
        void onSpeak(String text);
    }
    private static final String TAG = "LamsCam", DIR = "camtrips";
    private static final int KEEP = 200, TAIL = 4 << 20;   // 4 MB nhật ký ≈ 14 giờ chạy

    private final Handler ui = new Handler(Looper.getMainLooper());
    private final ExecutorService io = Executors.newSingleThreadExecutor();
    private final Palette pal; private final SharedPreferences prefs; private final Callback cb;
    private final Typeface bold, regular;
    private final CamNet net;
    private final File dir;

    private final LinearLayout albumBar;
    private final TextView albumExitBtn, alertBar;
    private final TextView statusTv, timeTv, playBtn, saveBtn, msgTv, tabTrips, tabVideos;
    private final TextView[] side = new TextView[2];
    private final LinearLayout listBox;
    private final FrameLayout mapBox, videoBox;
    private final TextureView tex;
    private final SeekBar bar;
    private final RouteView route;
    private WebView web;
    private boolean webOk, webPlain, closed, dragging, rear, showVideos;

    private final Object albumLock = new Object();
    private volatile boolean albumActive, albumExiting, videoLoading;
    private volatile int albumEnable = 1;
    private volatile long albumEnteredAt, lastTouchMs;

    private volatile CamFiles.Listing clips = new CamFiles.Listing();
    private volatile String host = "";
    private List<CamTrips.Info> infos = new ArrayList<CamTrips.Info>();
    private CamTrips.Trip trip;
    private String tripFile = "";
    private long now;
    private CamFiles.Clip clip, selectedClip;
    private MediaPlayer mp;
    private boolean ready, wantPlay;
    private int playGen;
    private Surface surface;

    public CamJournal(Context c, Palette pal, SharedPreferences prefs, Typeface bold, Typeface regular, Callback cb) {
        super(c);
        this.pal = pal; this.prefs = prefs; this.cb = cb;
        this.bold = bold != null ? bold : Typeface.DEFAULT_BOLD; this.regular = regular != null ? regular : Typeface.DEFAULT;
        net = new CamNet(c);
        dir = new File(c.getFilesDir(), DIR);
        setOrientation(VERTICAL);
        setBackgroundColor(pal.bg);

        // 2.3.62: thanh cảnh báo dính trên cùng khi đang mở Album (cam tạm ngừng ghi)
        albumBar = new LinearLayout(c);
        albumBar.setOrientation(HORIZONTAL);
        albumBar.setGravity(Gravity.CENTER_VERTICAL);
        albumBar.setBackgroundColor(0xFFC8343A);
        albumBar.setPadding(dp(16), dp(8), dp(16), dp(8));
        albumBar.setVisibility(GONE);
        TextView albumTxt = text(CamAlbum.MSG_BANNER, 19, 0xFFFFFFFF, true);
        albumTxt.setSingleLine(true);
        albumTxt.setEllipsize(TextUtils.TruncateAt.END);
        albumBar.addView(albumTxt, new LayoutParams(0, -2, 1f));
        albumExitBtn = text("Thoát", 18, 0xFFFFFFFF, true);
        albumExitBtn.setGravity(Gravity.CENTER);
        albumExitBtn.setMinWidth(dp(96));
        albumExitBtn.setMinHeight(dp(48));
        albumExitBtn.setPadding(dp(16), dp(6), dp(16), dp(6));
        albumExitBtn.setBackground(round(0xFF8F1D22, 0xFFFFFFFF));
        albumExitBtn.setOnClickListener(new OnClickListener() { public void onClick(View v) { exitAlbumAsync("user"); } });
        albumBar.addView(albumExitBtn, lp(-2, -2, 12, 0));
        addView(albumBar, new LayoutParams(-1, -2));

        // Cảnh báo đỏ lớn nếu thoát Album mà cam vẫn chưa ghi lại
        alertBar = text("", 20, 0xFFFFFFFF, true);
        alertBar.setGravity(Gravity.CENTER);
        alertBar.setBackgroundColor(0xFFB91C1C);
        alertBar.setPadding(dp(16), dp(10), dp(16), dp(10));
        alertBar.setVisibility(GONE);
        alertBar.setOnClickListener(new OnClickListener() { public void onClick(View v) { alertBar.setVisibility(GONE); } });
        addView(alertBar, new LayoutParams(-1, -2));

        LinearLayout content = new LinearLayout(c);
        content.setOrientation(VERTICAL);
        content.setPadding(dp(14), dp(10), dp(14), dp(10));
        addView(content, new LayoutParams(-1, 0, 1f));

        LinearLayout head = new LinearLayout(c);
        head.setGravity(Gravity.CENTER_VERTICAL);
        TextView back = btn("←", 22);
        back.setContentDescription("Quay lại");
        back.setOnClickListener(new OnClickListener() { public void onClick(View v) { CamJournal.this.cb.onBack(); } });
        head.addView(back, lp(-2, -2, 0, 12));
        head.addView(text("Nhật ký chuyến đi", 22, pal.text, true), lp(-2, -2, 0, 16));
        statusTv = text("", 16, pal.muted, false);
        statusTv.setSingleLine(true); statusTv.setEllipsize(TextUtils.TruncateAt.END);
        head.addView(statusTv, new LayoutParams(0, -2, 1f));
        TextView re = btn("Lấy từ cam", 18);
        re.setOnClickListener(new OnClickListener() { public void onClick(View v) { sync(true); } });
        head.addView(re, lp(-2, -2, 8, 0));
        LayoutParams hl = new LayoutParams(-1, -2); hl.bottomMargin = dp(10);
        content.addView(head, hl);

        LinearLayout body = new LinearLayout(c);
        LinearLayout leftCol = new LinearLayout(c);
        leftCol.setOrientation(VERTICAL);
        LinearLayout tabs = new LinearLayout(c);
        tabs.setOrientation(HORIZONTAL);
        tabTrips = btn("Chuyến đi", 16);
        tabVideos = btn("Video cam", 16);
        tabTrips.setOnClickListener(new OnClickListener() { public void onClick(View v) { showVideos = false; paintTabs(); paintList(); } });
        tabVideos.setOnClickListener(new OnClickListener() { public void onClick(View v) {
            showVideos = true; paintTabs(); paintList();
            if (clips.clips.isEmpty() && !albumActive) sync(true);
        } });
        LayoutParams tl1 = new LayoutParams(0, -2, 1f); tl1.rightMargin = dp(6);
        tabs.addView(tabTrips, tl1);
        tabs.addView(tabVideos, new LayoutParams(0, -2, 1f));
        LayoutParams tbl = new LayoutParams(-1, -2); tbl.bottomMargin = dp(8);
        leftCol.addView(tabs, tbl);
        ScrollView sv = new ScrollView(c);
        listBox = new LinearLayout(c);
        listBox.setOrientation(VERTICAL);
        sv.addView(listBox);
        leftCol.addView(sv, new LayoutParams(-1, 0, 1f));
        body.addView(leftCol, new LayoutParams(dp(330), -1));
        mapBox = new FrameLayout(c);
        mapBox.setBackground(round(pal.btn, pal.border));
        route = new RouteView(c);
        mapBox.addView(route, new FrameLayout.LayoutParams(-1, -1));
        LayoutParams ml = new LayoutParams(0, -1, 1f); ml.leftMargin = dp(12);
        body.addView(mapBox, ml);

        LinearLayout right = new LinearLayout(c);
        right.setOrientation(VERTICAL);
        videoBox = new FrameLayout(c);
        videoBox.setBackground(round(0xFF000000, 0));
        tex = new TextureView(c);
        tex.setSurfaceTextureListener(new TextureView.SurfaceTextureListener() {
            public void onSurfaceTextureAvailable(SurfaceTexture st, int w, int h) { surface = new Surface(st); if (mp != null) try { mp.setSurface(surface); } catch (Throwable ignored) { } }
            public void onSurfaceTextureSizeChanged(SurfaceTexture st, int w, int h) { }
            public boolean onSurfaceTextureDestroyed(SurfaceTexture st) { stopVideo(); if (surface != null) surface.release(); surface = null; return true; }
            public void onSurfaceTextureUpdated(SurfaceTexture st) { }
        });
        videoBox.addView(tex, new FrameLayout.LayoutParams(-1, -1, Gravity.CENTER));
        msgTv = text("Chạm vào đường đi để xem video chỗ đó", 18, 0xFFFFFFFF, true);
        msgTv.setGravity(Gravity.CENTER);
        msgTv.setPadding(dp(16), dp(10), dp(16), dp(10));
        videoBox.addView(msgTv, new FrameLayout.LayoutParams(-2, -2, Gravity.CENTER));
        right.addView(videoBox, new LayoutParams(-1, 0, 1f));
        LinearLayout ctl = new LinearLayout(c);
        ctl.setGravity(Gravity.CENTER_VERTICAL);
        playBtn = btn("▶", 20);
        playBtn.setContentDescription("Phát / Tạm dừng");
        playBtn.setOnClickListener(new OnClickListener() { public void onClick(View v) { toggle(); } });
        ctl.addView(playBtn, lp(-2, -2, 0, 8));
        for (int i = 0; i < 2; i++) {
            final boolean r = i == 1;
            side[i] = btn(r ? "Sau" : "Trước", 18);
            side[i].setOnClickListener(new OnClickListener() { public void onClick(View v) { if (rear != r) { rear = r; paintSide(); if (trip != null) playAt(now, true); } } });
            ctl.addView(side[i], lp(-2, -2, 0, 8));
        }
        ctl.addView(new View(c), new LayoutParams(0, 1, 1f));
        saveBtn = btn("Lưu đoạn này", 18);
        saveBtn.setOnClickListener(new OnClickListener() { public void onClick(View v) { save(); } });
        ctl.addView(saveBtn, lp(-2, -2, 0, 0));
        LayoutParams cl = new LayoutParams(-1, -2); cl.topMargin = dp(8);
        right.addView(ctl, cl);
        LayoutParams rl = new LayoutParams(dp(620), -1); rl.leftMargin = dp(12);
        body.addView(right, rl);
        content.addView(body, new LayoutParams(-1, 0, 1f));

        LinearLayout foot = new LinearLayout(c);
        foot.setGravity(Gravity.CENTER_VERTICAL);
        timeTv = text("", 18, pal.text, true);
        timeTv.setSingleLine(true);
        foot.addView(timeTv, new LayoutParams(dp(330), -2));
        bar = new SeekBar(c);
        bar.setMax(1000);
        bar.setPadding(dp(20), dp(14), dp(20), dp(14));
        bar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            public void onProgressChanged(SeekBar b, int p, boolean user) { if (user && trip != null) { now = timeOf(p); paintNow(); } }
            public void onStartTrackingTouch(SeekBar b) { dragging = true; }
            public void onStopTrackingTouch(SeekBar b) { dragging = false; if (trip != null) playAt(now, true); }
        });
        foot.addView(bar, new LayoutParams(0, -2, 1f));
        LayoutParams fl = new LayoutParams(-1, -2); fl.topMargin = dp(8);
        content.addView(foot, fl);
        paintSide();
        paintTabs();
    }

    @Override
    public boolean dispatchTouchEvent(MotionEvent ev) {
        lastTouchMs = SystemClock.elapsedRealtime();
        return super.dispatchTouchEvent(ev);
    }

    // ---------------- vòng đời ----------------

    public void start() {
        String tk = prefs.getString("cam_token", null);
        if (CamApi.token == null && tk != null && tk.matches("[0-9a-fA-F]{32}")) { CamApi.token = tk; CamApi.offset = prefs.getLong("cam_token_off", 0); }
        net.open();
        initWeb();
        loadList(true);
        sync(false);
        ui.post(tick);
    }

    public void close() {
        if (closed) return;
        closed = true;
        ui.removeCallbacksAndMessages(null);
        stopVideo();
        CamEvidence ev = CamEvidence.get(getContext());
        if (ev.saving()) ev.cancel("close");
        boolean needExit;
        final int en;
        final String h = host.length() > 0 ? host : prefs.getString(CamScreen.P_HOST, "192.168.0.1");
        synchronized (albumLock) {
            needExit = albumActive && !albumExiting;
            if (needExit) { albumExiting = true; albumActive = false; }
            en = albumEnable;
        }
        if (needExit) {
            final CamNet.Handle handle = net.detach();
            new Thread(new Runnable() { public void run() {
                try {
                    CamAlbum.ExitResult ex = CamAlbum.exit(handle, h, en, "close");
                    reportAlbum(ex.toEvent());
                    if (!ex.resumed) alertNotRecording();
                } finally {
                    handle.close();
                    synchronized (albumLock) { albumExiting = false; }
                }
            } }, "lams-album-exit").start();
        } else {
            net.close();
        }
        io.shutdown();
        if (web != null) { try { mapBox.removeView(web); web.removeJavascriptInterface("LamsJ"); web.destroy(); } catch (Throwable ignored) { } web = null; }
    }

    @Override protected void onDetachedFromWindow() { if (!closed) close(); super.onDetachedFromWindow(); }

    public void pause() {
        wantPlay = false;
        if (mp != null && ready) try { mp.pause(); } catch (Throwable ignored) { }
        paintPlay();
        if (albumActive) exitAlbumAsync("pause");
    }

    private void bg(final Runnable r) { try { io.execute(new Runnable() { public void run() { try { r.run(); } catch (Throwable t) { Log.w(TAG, "journal", t); } } }); } catch (Throwable ignored) { } }
    private void status(final String s) { ui.post(new Runnable() { public void run() { if (!closed) statusTv.setText(s); } }); }

    private void reportAlbum(java.util.Map<String, Object> evMap) {
        final JSONObject o = CamEvidence.toJson(evMap);
        Log.i(TAG, "album " + o);
        ui.post(new Runnable() { public void run() { cb.onReport("camera_album", o); } });
    }

    private void alertNotRecording() {
        ui.post(new Runnable() { public void run() {
            cb.onSpeak(CamAlbum.MSG_NOT_RECORDING);
            if (!closed) {
                alertBar.setText("⚠ " + CamAlbum.MSG_NOT_RECORDING);
                alertBar.setVisibility(VISIBLE);
                statusTv.setText("⚠ " + CamAlbum.MSG_NOT_RECORDING);
            }
        } });
    }

    private void paintAlbumBar() {
        ui.post(new Runnable() { public void run() {
            if (closed) return;
            albumBar.setVisibility(albumActive ? VISIBLE : GONE);
            albumExitBtn.setEnabled(!albumExiting);
            albumExitBtn.setText(albumExiting ? "Đang thoát…" : "Thoát");
            paintTabs();
        } });
    }

    private void exitAlbumAsync(final String reason) {
        final int en;
        final String h = host.length() > 0 ? host : prefs.getString(CamScreen.P_HOST, "192.168.0.1");
        synchronized (albumLock) {
            if (!albumActive || albumExiting) return;
            albumExiting = true;
            en = albumEnable;
        }
        ui.post(new Runnable() { public void run() {
            if (!closed) {
                stopVideo();
                CamEvidence ev = CamEvidence.get(getContext());
                if (ev.saving()) ev.cancel(reason);
                statusTv.setText("Đang thoát Album và kiểm tra cam ghi lại…");
                paintAlbumBar();
            }
        } });
        new Thread(new Runnable() { public void run() {
            try {
                CamAlbum.ExitResult ex = CamAlbum.exit(net, h, en, reason);
                reportAlbum(ex.toEvent());
                if (!ex.resumed) {
                    alertNotRecording();
                } else {
                    String note = "speed".equals(reason) ? CamAlbum.MSG_PARK_ONLY + " · cam đã ghi lại"
                            : "idle_timeout".equals(reason) ? "Đã tự thoát Album sau 5 phút · cam đã ghi lại"
                            : "max_timeout".equals(reason) ? "Đã tự thoát Album (tối đa 15 phút) · cam đã ghi lại"
                            : "Đã thoát Album · cam đã ghi hình lại";
                    status(note);
                }
            } finally {
                synchronized (albumLock) { albumActive = false; albumExiting = false; }
                paintAlbumBar();
            }
        } }, "lams-album-exit").start();
    }

    // ---------------- lấy chuyến & video từ cam ----------------

    private void sync(final boolean allowAlbum) {
        if (allowAlbum && CamAlbum.isBlockedBySpeed(speedKmh())) {
            status(CamAlbum.MSG_PARK_ONLY);
            message(CamAlbum.MSG_PARK_ONLY);
            return;
        }
        status(allowAlbum ? "Đang nối cam…" : "Đang kiểm tra cam…");
        bg(new Runnable() { public void run() {
            JSONObject rep = new JSONObject();
            try {
                if (!net.waitUp(4000)) { status("Chưa nối Wi-Fi của cam · xem được bản đồ các chuyến đã lưu"); return; }
                host = net.host(prefs.getString(CamScreen.P_HOST, ""));
                CamFiles.Listing l;
                if (albumActive) {
                    status("Đang lấy danh sách video từ Album…");
                    CamAlbum.ListResult lr = CamAlbum.list(net, host);
                    reportAlbum(lr.toEvent());
                    l = lr.listing;
                } else {
                    l = CamFiles.list(net, host);
                    if (l.clips.isEmpty() && allowAlbum) {
                        if (CamAlbum.isBlockedBySpeed(speedKmh())) {
                            status(CamAlbum.MSG_PARK_ONLY);
                            ui.post(new Runnable() { public void run() { if (!closed) message(CamAlbum.MSG_PARK_ONLY); } });
                            return;
                        }
                        status("Đang vào chế độ Album…");
                        CamAlbum.PrefStore ps = CamEvidence.albumPrefs(prefs);
                        CamAlbum.EnterResult er = CamAlbum.enter(net, host, ps.get(), ps);
                        reportAlbum(er.toEvent());
                        if (!er.entered) {
                            status(er.error.length() > 0 ? er.error : "Cam không vào được chế độ Album");
                            return;
                        }
                        if (closed) {
                            CamAlbum.ExitResult ex = CamAlbum.exit(net, host, er.enableUsed, "close");
                            reportAlbum(ex.toEvent());
                            if (!ex.resumed) alertNotRecording();
                            return;
                        }
                        synchronized (albumLock) {
                            albumActive = true;
                            albumEnable = er.enableUsed;
                            albumEnteredAt = SystemClock.elapsedRealtime();
                            lastTouchMs = albumEnteredAt;
                        }
                        ui.post(new Runnable() { public void run() { if (!closed) alertBar.setVisibility(GONE); } });
                        paintAlbumBar();
                        status("Đang lấy danh sách video từ Album…");
                        CamAlbum.ListResult lr = CamAlbum.list(net, host);
                        reportAlbum(lr.toEvent());
                        l = lr.listing;
                    } else if (l.clips.isEmpty() && l.log.contains("403")) {
                        status("Bấm \"Lấy từ cam\" khi xe đỗ để mở Album xem lại");
                        return;
                    }
                }
                clips = l;
                rep.put("how", l.how).put("clips", l.clips.size()).put("log", l.log);
                status("Đang đọc hành trình từ cam…");
                String g = CamFiles.gpsTail(net, host, l.prefix, TAIL);
                if (g == null) g = CamFiles.gpsTail(net, host, l.prefix.length() == 0 ? "//" : "", TAIL);
                if (g == null) g = CamFtp.tail(net, host, CamFiles.SD + CamFiles.GPS, TAIL, new File(getContext().getCacheDir(), "camgps.txt"));
                rep.put("gps_kb", g == null ? -1 : g.length() >> 10);
                if (g != null) rep.put("gps_line", sample(g));
                List<CamTrips.Trip> ts = g == null ? new ArrayList<CamTrips.Trip>() : CamTrips.parse(g);
                rep.put("trips", ts.size());
                if (g != null) rep.put("off_h", CamTrips.offsetMs(g) / 3600000.0);
                for (CamTrips.Trip t : ts) store(t);
                if (g == null && !l.clips.isEmpty()) {
                    status("Đã lấy " + l.clips.size() + " video trên cam (chọn tab Video cam để xem/tải)");
                } else {
                    status(g == null ? "Cam không cho đọc nhật ký GPS" : ts.isEmpty() ? "Cam chưa có GPS cho chuyến nào · " + l.clips.size() + " video" : "Đã lấy " + ts.size() + " chuyến · " + l.clips.size() + " video còn trên cam");
                }
            } catch (Throwable t) {
                Log.w(TAG, "journal sync", t);
                status("Chưa lấy được từ cam: " + t.getMessage());
                try { rep.put("err", String.valueOf(t.getMessage())); } catch (Throwable ignored) { }
            } finally {
                Log.i(TAG, "journal " + rep);
                final JSONObject o = rep;
                ui.post(new Runnable() { public void run() {
                    if (!closed) {
                        if (o.length() > 0) cb.onReport("camera_journal", o);
                        if (infos.isEmpty() && !clips.clips.isEmpty()) showVideos = true;
                        paintTabs();
                        loadList(trip == null);
                    }
                } });
            }
        } });
    }

    /** 1 dòng mẫu để kiểm định dạng, đã che toạ độ. */
    private static String sample(String g) {
        int i = g.lastIndexOf("\n", g.length() - 2);
        String l = g.substring(i + 1).trim();
        l = l.replaceAll("(-?\\d{1,3}\\.)\\d{3,}", "$1xxx");
        return l.length() > 160 ? l.substring(0, 160) : l;
    }

    private void store(CamTrips.Trip t) throws IOException {
        if (!dir.isDirectory() && !dir.mkdirs()) throw new IOException("không tạo được thư mục");
        for (CamTrips.Info i : listFiles()) if (CamTrips.same(i, t)) {
            CamTrips.Trip old = CamTrips.fromCsv(readFile(new File(dir, i.file)));
            if (old != null) t = CamTrips.merge(old, t);
            if (!t.fileName().equals(i.file)) new File(dir, i.file).delete();
        }
        File tmp = new File(dir, "tmp"), f = new File(dir, t.fileName());
        FileOutputStream o = new FileOutputStream(tmp);
        try { o.write(t.csv().getBytes("UTF-8")); } finally { o.close(); }
        tmp.renameTo(f);
        List<CamTrips.Info> all = listFiles();
        for (int i = KEEP; i < all.size(); i++) new File(dir, all.get(i).file).delete();
    }

    private List<CamTrips.Info> listFiles() {
        List<CamTrips.Info> l = new ArrayList<CamTrips.Info>();
        String[] n = dir.list();
        if (n != null) for (String s : n) { CamTrips.Info i = CamTrips.Info.of(s); if (i != null) l.add(i); }
        Collections.sort(l, new Comparator<CamTrips.Info>() { public int compare(CamTrips.Info a, CamTrips.Info b) { return a.start < b.start ? 1 : a.start > b.start ? -1 : 0; } });
        return l;
    }

    private static String readFile(File f) throws IOException {
        FileInputStream in = new FileInputStream(f);
        try { ByteArrayOutputStream o = new ByteArrayOutputStream(); byte[] b = new byte[65536]; for (int n; (n = in.read(b)) > 0; ) o.write(b, 0, n); return o.toString("UTF-8"); } finally { in.close(); }
    }

    private void loadList(final boolean openFirst) {
        bg(new Runnable() { public void run() {
            final List<CamTrips.Info> l = listFiles();
            ui.post(new Runnable() { public void run() {
                if (closed) return;
                infos = l;
                boolean still = false;
                if (trip != null) for (CamTrips.Info i : l) if (CamTrips.same(i, trip)) { tripFile = i.file; still = true; }
                paintList();
                if (openFirst && !l.isEmpty() && !still) openTrip(l.get(0));
            } });
        } });
    }

    private void paintTabs() {
        tabTrips.setText("Chuyến đi" + (infos.isEmpty() ? "" : " (" + infos.size() + ")"));
        int nc = clips.clips.size();
        tabVideos.setText("Video cam" + (nc > 0 ? " (" + nc + ")" : ""));
        tabTrips.setBackground(round(!showVideos ? pal.accent : pal.btn, !showVideos ? pal.accent : pal.border));
        tabTrips.setTextColor(!showVideos ? pal.onAccent : pal.text);
        tabVideos.setBackground(round(showVideos ? pal.accent : pal.btn, showVideos ? pal.accent : pal.border));
        tabVideos.setTextColor(showVideos ? pal.onAccent : pal.text);
    }

    private void paintList() {
        listBox.removeAllViews();
        if (showVideos) {
            List<CamFiles.Clip> list = clips.clips;
            if (list.isEmpty()) {
                listBox.addView(text("Chưa có danh sách video.\nĐỗ xe rồi bấm \"Lấy từ cam\" để mở Album xem lại & tải về.", 17, pal.muted, false));
                return;
            }
            SimpleDateFormat hms = new SimpleDateFormat("HH:mm:ss", Locale.US);
            int maxShow = Math.min(list.size(), 150);
            for (int idx = 0; idx < maxShow; idx++) {
                final CamFiles.Clip c = list.get(idx);
                boolean on = selectedClip != null && selectedClip.path().equals(c.path());
                LinearLayout r = new LinearLayout(getContext());
                r.setOrientation(VERTICAL);
                r.setPadding(dp(14), dp(10), dp(14), dp(10));
                r.setBackground(round(on ? pal.accent : pal.card, on ? pal.accent : pal.border));
                int fg = on ? pal.onAccent : pal.text;
                String lbl = hms.format(new Date(c.start)) + " · " + (c.rear() ? "Sau" : "Trước") + ("Event".equals(c.kind) ? " · Sự kiện" : "");
                r.addView(text(lbl, 18, fg, true));
                r.addView(text(day(c.start) + " · " + c.name, 14, on ? pal.onAccent : pal.muted, false));
                r.setOnClickListener(new OnClickListener() { public void onClick(View v) { playClipDirect(c); } });
                LayoutParams p = new LayoutParams(-1, -2); p.bottomMargin = dp(8);
                listBox.addView(r, p);
            }
            return;
        }
        if (infos.isEmpty()) { listBox.addView(text("Chưa có chuyến nào.\nNối Wi-Fi của cam rồi bấm Lấy từ cam.", 18, pal.muted, false)); return; }
        SimpleDateFormat hm = new SimpleDateFormat("HH:mm", Locale.US);
        for (final CamTrips.Info i : infos) {
            boolean on = i.file.equals(tripFile);
            LinearLayout r = new LinearLayout(getContext());
            r.setOrientation(VERTICAL);
            r.setPadding(dp(14), dp(10), dp(14), dp(10));
            r.setBackground(round(on ? pal.accent : pal.card, on ? pal.accent : pal.border));
            int fg = on ? pal.onAccent : pal.text;
            r.addView(text(day(i.start) + " · " + hm.format(new Date(i.start)) + "–" + hm.format(new Date(i.end)), 18, fg, true));
            r.addView(text(String.format(new Locale("vi"), "%.1f km · cao nhất %d km/h", i.km, i.max), 16, on ? pal.onAccent : pal.muted, false));
            r.setOnClickListener(new OnClickListener() { public void onClick(View v) { openTrip(i); } });
            LayoutParams p = new LayoutParams(-1, -2); p.bottomMargin = dp(8);
            listBox.addView(r, p);
        }
    }

    private static String day(long t) {
        Calendar c = Calendar.getInstance(), n = Calendar.getInstance();
        c.setTimeInMillis(t);
        if (c.get(Calendar.YEAR) == n.get(Calendar.YEAR) && c.get(Calendar.DAY_OF_YEAR) == n.get(Calendar.DAY_OF_YEAR)) return "Hôm nay";
        int w = c.get(Calendar.DAY_OF_WEEK);
        return (w == 1 ? "CN" : "T" + w) + " " + c.get(Calendar.DAY_OF_MONTH) + "/" + (c.get(Calendar.MONTH) + 1);
    }

    private void openTrip(final CamTrips.Info i) {
        tripFile = i.file;
        paintList();
        bg(new Runnable() { public void run() {
            CamTrips.Trip t = null;
            try { t = CamTrips.fromCsv(readFile(new File(dir, i.file))); } catch (IOException ignored) { }
            final CamTrips.Trip x = t;
            ui.post(new Runnable() { public void run() {
                if (closed || x == null || !i.file.equals(tripFile)) return;
                stopVideo();
                trip = x; now = x.start();
                message("Chạm vào đường đi để xem video chỗ đó");
                route.invalidate();
                drawOnMap();
                paintNow();
            } });
        } });
    }

    // ---------------- bản đồ OpenStreetMap (cục bộ, có ghi công © OpenStreetMap contributors) ----------------

    private void initWeb() {
        try {
            web = new WebView(getContext());
            web.getSettings().setJavaScriptEnabled(true);
            web.getSettings().setDomStorageEnabled(true);
            web.getSettings().setUserAgentString(OsmRoadSource.USER_AGENT);
            web.setBackgroundColor(pal.btn);
            web.setVisibility(INVISIBLE);
            web.addJavascriptInterface(new Object() {
                @JavascriptInterface public void tap(final double la, final double lo) { ui.post(new Runnable() { public void run() { tapped(la, lo); } }); }
                @JavascriptInterface public void drawn() { ui.post(new Runnable() { public void run() { if (web != null && !closed) { webOk = true; web.setVisibility(VISIBLE); paintNow(); } } }); }
            }, "LamsJ");
            web.setWebViewClient(new WebViewClient() {
                @Override public boolean shouldOverrideUrlLoading(WebView v, String u) { return true; }
                @Override public void onPageFinished(WebView v, String u) { drawOnMap(); }
                @Override public void onReceivedHttpError(WebView v, WebResourceRequest q, WebResourceResponse r) { if (q.isForMainFrame()) mapFail(); }
                @Override public void onReceivedError(WebView v, WebResourceRequest q, WebResourceError e) { if (q.isForMainFrame()) mapFail(); }
            });
            mapBox.addView(web, new FrameLayout.LayoutParams(-1, -1));
            loadOsmMap();
        } catch (Throwable t) { Log.w(TAG, "map", t); web = null; }
    }

    /** Bản đồ nền OpenStreetMap tự vẽ trên Canvas + ghi công nguồn, không phụ thuộc máy chủ ngoài. */
    private void loadOsmMap() {
        webPlain = true;
        String bg = String.format("#%06X", pal.btn & 0xFFFFFF);
        String dark = pal.day ? "false" : "true";
        String html = "<!doctype html><html><head><meta charset='utf-8'>"
                + "<meta name='viewport' content='width=device-width,initial-scale=1,user-scalable=no'>"
                + "<style>html,body{margin:0;width:100%;height:100%;overflow:hidden;background:" + bg + ";touch-action:none}"
                + "canvas{display:block;width:100%;height:100%}"
                + ".attr{position:fixed;right:6px;bottom:4px;font:11px sans-serif;padding:2px 6px;border-radius:4px;"
                + "background:rgba(0,0,0,.55);color:#fff;pointer-events:none}</style></head><body>"
                + "<canvas id='m'></canvas><div class='attr'>© OpenStreetMap contributors</div>"
                + "<script>(function(){"
                + "var cv=document.getElementById('m'),ctx=cv.getContext('2d'),DARK=" + dark + ",BG='" + bg + "';"
                + "var W=1,H=1,Z=13,cx=0,cy=0,route=[],accent='#3DA9FC',marker=null,tiles={};"
                + "function lonX(lo,z){return (lo+180)/360*256*Math.pow(2,z);}"
                + "function latY(la,z){var s=Math.sin(la*Math.PI/180);return (0.5-Math.log((1+s)/(1-s))/(4*Math.PI))*256*Math.pow(2,z);}"
                + "function xLon(x,z){return x/(256*Math.pow(2,z))*360-180;}"
                + "function yLat(y,z){var n=Math.PI-2*Math.PI*y/(256*Math.pow(2,z));return 180/Math.PI*Math.atan(0.5*(Math.exp(n)-Math.exp(-n)));}"
                + "function resize(){var d=window.devicePixelRatio||1;W=cv.clientWidth||1;H=cv.clientHeight||1;cv.width=Math.round(W*d);cv.height=Math.round(H*d);ctx.setTransform(d,0,0,d,0,0);draw();}"
                + "function tile(z,x,y){var m=1<<z;x=((x%m)+m)%m;if(y<0||y>=m)return null;var k=z+'/'+x+'/'+y,t=tiles[k];"
                + "if(!t){t=new Image();t.crossOrigin='anonymous';t.onload=draw;t.src='https://tile.openstreetmap.org/'+k+'.png';tiles[k]=t;}return t;}"
                + "function draw(){ctx.fillStyle=BG;ctx.fillRect(0,0,W,H);var z=Math.round(Z),sx=cx-W/2,sy=cy-H/2;"
                + "var x0=Math.floor(sx/256),x1=Math.floor((sx+W)/256),y0=Math.floor(sy/256),y1=Math.floor((sy+H)/256);"
                + "ctx.save();if(DARK)ctx.filter='invert(90%) hue-rotate(180deg) brightness(0.85) contrast(0.92)';"
                + "for(var tx=x0;tx<=x1;tx++)for(var ty=y0;ty<=y1;ty++){var im=tile(z,tx,ty);if(im&&im.complete&&im.naturalWidth)ctx.drawImage(im,Math.round(tx*256-sx),Math.round(ty*256-sy),256,256);}"
                + "ctx.restore();"
                + "if(route.length>1){ctx.lineCap='round';ctx.lineJoin='round';"
                + "ctx.beginPath();for(var i=0;i<route.length;i++){var px=lonX(route[i][0],z)-sx,py=latY(route[i][1],z)-sy;if(i===0)ctx.moveTo(px,py);else ctx.lineTo(px,py);}"
                + "ctx.strokeStyle='#ffffff';ctx.lineWidth=10;ctx.stroke();ctx.strokeStyle=accent;ctx.lineWidth=6;ctx.stroke();}"
                + "if(marker){var mx=lonX(marker[0],z)-sx,my=latY(marker[1],z)-sy;"
                + "ctx.beginPath();ctx.arc(mx,my,10,0,Math.PI*2);ctx.fillStyle='#ffffff';ctx.fill();"
                + "ctx.beginPath();ctx.arc(mx,my,7,0,Math.PI*2);ctx.fillStyle=accent;ctx.fill();}}"
                + "window.lamsRoute=function(c,b,col){if(!c||!c.length)return false;route=c;accent=col||'#3DA9FC';marker=c[0];"
                + "var minLo=b[0][0],minLa=b[0][1],maxLo=b[1][0],maxLa=b[1][1];var best=16;"
                + "for(var z=16;z>=3;z--){var dx=Math.abs(lonX(maxLo,z)-lonX(minLo,z)),dy=Math.abs(latY(minLa,z)-latY(maxLa,z));"
                + "if(dx<=Math.max(40,W-80)&&dy<=Math.max(40,H-80)){best=z;break;}}"
                + "Z=best;cx=(lonX(minLo,Z)+lonX(maxLo,Z))/2;cy=(latY(minLa,Z)+latY(maxLa,Z))/2;draw();return true;};"
                + "window.mk=function(p){if(!p||p.length<2)return;marker=p;draw();};"
                + "var down=null,moved=false;cv.addEventListener('pointerdown',function(e){down={x:e.clientX,y:e.clientY,cx:cx,cy:cy};moved=false;});"
                + "cv.addEventListener('pointermove',function(e){if(!down)return;var dx=e.clientX-down.x,dy=e.clientY-down.y;if(Math.abs(dx)>6||Math.abs(dy)>6)moved=true;if(moved){cx=down.cx-dx;cy=down.cy-dy;draw();}});"
                + "cv.addEventListener('pointerup',function(e){if(down&&!moved){var r=cv.getBoundingClientRect(),sx=cx-W/2,sy=cy-H/2;var lo=xLon(sx+(e.clientX-r.left),Math.round(Z)),la=yLat(sy+(e.clientY-r.top),Math.round(Z));if(window.LamsJ)LamsJ.tap(la,lo);}down=null;});"
                + "window.addEventListener('resize',resize);resize();"
                + "})();</script></body></html>";
        web.loadDataWithBaseURL("https://localhost/", html, "text/html", "UTF-8", null);
    }

    /** Không có bản đồ nền: vẫn còn hình đường đi tự vẽ bên dưới. */
    private void mapFail() {
        webOk = false;
        if (web == null || closed) return;
        web.setVisibility(INVISIBLE);
    }

    private void drawOnMap() {
        if (web == null || trip == null) return;
        StringBuilder c = new StringBuilder("[");
        double a = 90, b = 180, d = -90, e = -180;
        int step = Math.max(1, trip.pts.size() / 3000);
        for (int i = 0; i < trip.pts.size(); i++) {
            CamTrips.Pt p = trip.pts.get(i);
            a = Math.min(a, p.lat); b = Math.min(b, p.lon); d = Math.max(d, p.lat); e = Math.max(e, p.lon);
            if (i % step == 0 || i == trip.pts.size() - 1) c.append(c.length() > 1 ? "," : "").append(String.format(Locale.US, "[%.6f,%.6f]", p.lon, p.lat));
        }
        c.append("]");
        String js = "(function(c,b){try{if(typeof lamsRoute==='function'&&lamsRoute(c,b,'"
                + String.format("#%06X", pal.accent & 0xFFFFFF) + "')){LamsJ.drawn();}}catch(x){}})("
                + c + String.format(Locale.US, ",[[%.6f,%.6f],[%.6f,%.6f]])", b, a, e, d);
        web.evaluateJavascript(js, null);
    }

    private void tapped(double la, double lo) {
        if (trip == null || closed) return;
        CamTrips.Pt p = trip.nearest(la, lo);
        if (p != null) { now = p.t; playAt(now, true); }
    }

    // ---------------- video ----------------

    private long timeOf(int p) { return trip.start() + (trip.end() - trip.start()) * p / 1000; }

    private double speedKmh() {
        JSONObject w = cb.whereNow();
        return w != null && w.has("speed_kmh") && !w.isNull("speed_kmh") ? w.optDouble("speed_kmh", 0) : 0;
    }

    private boolean driving() { return CamAlbum.isBlockedBySpeed(speedKmh()); }

    private void playClipDirect(CamFiles.Clip c) {
        if (driving()) { stopVideo(); message(CamAlbum.MSG_PARK_ONLY); return; }
        if (Build.VERSION.SDK_INT < 23) { message("Box đời cũ, chưa xem được video từ cam"); return; }
        selectedClip = c;
        paintList();
        wantPlay = true;
        load(c, 0);
    }

    private void toggle() {
        if (mp != null && ready && clip != null) {
            if (mp.isPlaying()) { pause(); return; }
            if (driving()) { message(CamAlbum.MSG_PARK_ONLY); return; }
            wantPlay = true; mp.start(); message(""); paintPlay();
        } else if (selectedClip != null && showVideos) {
            playClipDirect(selectedClip);
        } else if (trip != null) {
            playAt(now, true);
        }
    }

    private void playAt(long t, boolean play) {
        now = t;
        paintNow();
        if (driving()) { stopVideo(); message(CamAlbum.MSG_PARK_ONLY); return; }
        if (Build.VERSION.SDK_INT < 23) { message("Box đời cũ, chưa xem được video từ cam"); return; }
        CamFiles.Clip c = CamTrips.clipAt(clips.clips, t, rear);
        if (c == null) {
            stopVideo();
            message(clips.clips.isEmpty() ? "Đỗ xe và bấm \"Lấy từ cam\" để xem video" : "Video đoạn này không còn trên cam");
            return;
        }
        wantPlay = play;
        if (clip == c && mp != null && ready) { seek((int) Math.max(0, t - c.start)); if (play) mp.start(); message(""); paintPlay(); return; }
        load(c, (int) Math.max(0, t - c.start));
    }

    private void seek(int ms) {
        int d = mp.getDuration();
        if (d > 0) ms = Math.min(ms, Math.max(0, d - 500));
        if (Build.VERSION.SDK_INT >= 26) mp.seekTo(ms, MediaPlayer.SEEK_CLOSEST); else mp.seekTo(ms);
    }

    private void load(final CamFiles.Clip c, final int from) {
        stopVideo();
        clip = c;
        videoLoading = true;
        final int g = ++playGen;
        final CamFiles.Listing l = clips;
        message("Đang mở video…");
        bg(new Runnable() { public void run() {
            String err = null;
            CamBlocks b = null; File local = null;
            try {
                if ("ftp".equals(l.how)) {   // cam chỉ cho FTP: phải chép cả đoạn về rồi mới xem
                    local = new File(getContext().getCacheDir(), "camclip.mp4");
                    local.delete();
                    CamFiles.download(net, host, l, c, local, new CamFiles.Progress() {
                        public void bytes(long d, long t) { if (t > 0) { final int p = (int) (d * 100 / t); ui.post(new Runnable() { public void run() { if (g == playGen) message("Đang chép video " + p + "%"); } }); } }
                        public boolean alive() { return g == playGen && !closed; }
                    });
                } else b = new CamBlocks(net, host, l.prefix + c.path());
            } catch (Throwable t) { err = String.valueOf(t.getMessage()); }
            finally { videoLoading = false; }
            final CamBlocks bl = b; final File lf = local; final String er = err;
            ui.post(new Runnable() { public void run() {
                if (closed || g != playGen) { if (bl != null) bl.close(); return; }
                if (er != null) { message("Không mở được video: " + er); return; }
                open(g, c, from, bl, lf);
            } });
        } });
    }

    @TargetApi(23)
    private static final class Source extends MediaDataSource {
        final CamBlocks b;
        Source(CamBlocks b) { this.b = b; }
        @Override public int readAt(long pos, byte[] buf, int off, int size) throws IOException { return size == 0 ? 0 : b.read(pos, buf, off, size); }
        @Override public long getSize() { return b.size(); }
        @Override public void close() { b.close(); }
    }

    private void open(final int g, final CamFiles.Clip c, final int from, CamBlocks b, File f) {
        try {
            final MediaPlayer m = new MediaPlayer();
            mp = m; ready = false;
            if (surface != null) m.setSurface(surface);
            if (b != null) m.setDataSource(new Source(b)); else m.setDataSource(f.getAbsolutePath());
            m.setOnVideoSizeChangedListener(new MediaPlayer.OnVideoSizeChangedListener() { public void onVideoSizeChanged(MediaPlayer x, int w, int h) { fit(w, h); } });
            m.setOnErrorListener(new MediaPlayer.OnErrorListener() { public boolean onError(MediaPlayer x, int a, int e) {
                if (g == playGen) { stopVideo(); message(c == newest() ? "Đoạn này cam đang quay, đợi khoảng 1 phút" : "Không phát được đoạn này (" + a + "/" + e + ")"); }
                return true;
            } });
            m.setOnCompletionListener(new MediaPlayer.OnCompletionListener() { public void onCompletion(MediaPlayer x) {
                if (g != playGen || !ready) return;
                CamFiles.Clip n = CamTrips.next(clips.clips, c);
                if (wantPlay && n != null && trip != null && n.start <= trip.end()) load(n, 0); else { wantPlay = false; paintPlay(); }
            } });
            m.setOnPreparedListener(new MediaPlayer.OnPreparedListener() { public void onPrepared(MediaPlayer x) {
                if (g != playGen) return;
                ready = true;
                if (from > 0) seek(from);
                if (wantPlay) x.start();
                message(""); paintPlay();
            } });
            m.prepareAsync();
        } catch (Throwable t) { Log.w(TAG, "play", t); stopVideo(); message("Không mở được video"); }
    }

    private CamFiles.Clip newest() { return clips.clips.isEmpty() ? null : clips.clips.get(0).rear() == rear ? clips.clips.get(0) : clips.clips.size() > 1 ? clips.clips.get(1) : null; }

    private void stopVideo() {
        playGen++;
        final MediaPlayer m = mp;
        mp = null; ready = false; clip = null;
        if (m != null) { try { m.setSurface(null); } catch (Throwable ignored) { } new Thread(new Runnable() { public void run() { try { m.release(); } catch (Throwable ignored) { } } }).start(); }
        paintPlay();
    }

    private void fit(int w, int h) {
        int W = videoBox.getWidth(), H = videoBox.getHeight();
        if (w <= 0 || h <= 0 || W <= 0) return;
        float k = Math.min(W / (float) w, H / (float) h);
        tex.setLayoutParams(new FrameLayout.LayoutParams(Math.round(w * k), Math.round(h * k), Gravity.CENTER));
    }

    private void save() {
        if (clips.clips.isEmpty()) { message("Nối Wi-Fi của cam rồi mới lưu được"); return; }
        if (driving()) { message(CamAlbum.MSG_PARK_ONLY); return; }
        CamEvidence e = CamEvidence.get(getContext());
        if (e.saving()) { status(e.text()); return; }
        e.setReporter(new CamEvidence.Report() { public void send(String t, JSONObject d) { cb.onReport(t, d); } });
        e.setSpeedProvider(new CamEvidence.SpeedProvider() { public double speedKmh() { return CamJournal.this.speedKmh(); } });
        e.setAlertListener(new CamEvidence.AlertListener() {
            public void onSpeak(String t) { cb.onSpeak(t); }
            public void onFlashRed(String t) { if (!closed) { alertBar.setText("⚠ " + t); alertBar.setVisibility(VISIBLE); } }
        });
        e.setListener(new CamEvidence.Listener() { public void onEvidence() { if (!closed) statusTv.setText(CamEvidence.get(getContext()).text()); } });
        CamFiles.Listing pre = albumActive ? clips : null;
        if (showVideos && selectedClip != null) {
            e.startClip(host, selectedClip, pre, cb.whereNow());
            return;
        }
        if (trip == null) { message("Chọn chuyến hoặc video cần tải"); return; }
        CamTrips.Pt p = trip.at(now);
        JSONObject w = new JSONObject();
        try { w.put("lat", p.lat).put("lon", p.lon).put("speed_kmh", Float.isNaN(p.kmh) ? JSONObject.NULL : (Object) p.kmh).put("speed_from", "cam").put("moment", p.t); } catch (Throwable ignored) { }
        e.startAround(host, now, w, pre);
    }

    // ---------------- cập nhật màn ----------------

    private final Runnable tick = new Runnable() { public void run() {
        if (closed) return;
        ui.postDelayed(this, 500);
        if (albumActive) {
            boolean dl = videoLoading || CamEvidence.get(getContext()).saving();
            String reason = CamAlbum.autoExitReason(true, speedKmh(), SystemClock.elapsedRealtime(), albumEnteredAt, lastTouchMs, dl);
            if (reason != null) {
                if ("speed".equals(reason)) message(CamAlbum.MSG_PARK_ONLY);
                exitAlbumAsync(reason);
                return;
            }
        }
        if (mp == null || !ready || clip == null || dragging) return;
        try {
            if (!mp.isPlaying()) return;
            if (driving()) { pause(); message(CamAlbum.MSG_PARK_ONLY); return; }
            if (trip != null) {
                now = clip.start + mp.getCurrentPosition();
                paintNow();
            }
        } catch (Throwable ignored) { }
    } };

    private void paintNow() {
        if (trip == null) return;
        CamTrips.Pt p = trip.at(now);
        timeTv.setText(new SimpleDateFormat("HH:mm:ss", Locale.US).format(new Date(now)) + (Float.isNaN(p.kmh) ? "" : " · " + Math.round(p.kmh) + " km/h"));
        if (!dragging) bar.setProgress((int) Math.max(0, Math.min(1000, (now - trip.start()) * 1000 / Math.max(1, trip.end() - trip.start()))));
        if (web != null && webOk) web.evaluateJavascript(String.format(Locale.US, "try{mk([%.6f,%.6f])}catch(e){}", p.lon, p.lat), null);
        route.invalidate();
    }
    private void paintSide() { for (int i = 0; i < 2; i++) { boolean on = rear == (i == 1); side[i].setBackground(round(on ? pal.accent : pal.btn, on ? pal.accent : pal.border)); side[i].setTextColor(on ? pal.onAccent : pal.text); } }
    private void paintPlay() { boolean p = false; try { p = mp != null && ready && mp.isPlaying(); } catch (Throwable ignored) { } playBtn.setText(p ? "❚❚" : "▶"); }
    private void message(String s) { msgTv.setText(s); msgTv.setBackground(s.length() > 0 ? round(0xC0000000, 0) : null); msgTv.setVisibility(s.length() > 0 ? VISIBLE : GONE); }

    /** Vẽ đường đi không cần mạng. */
    private final class RouteView extends View {
        private final Paint pt = new Paint(Paint.ANTI_ALIAS_FLAG);
        private double a, b, k, ox, oy;
        RouteView(Context c) { super(c); setOnTouchListener(new OnTouchListener() { public boolean onTouch(View v, android.view.MotionEvent e) {
            if (e.getAction() == android.view.MotionEvent.ACTION_UP && trip != null && k > 0) tapped(a - (e.getY() - oy) / k, b + (e.getX() - ox) / (k * Math.cos(Math.toRadians(a))));
            return true; } }); }
        @Override protected void onDraw(Canvas cv) {
            if (trip == null) return;
            double la0 = 90, la1 = -90, lo0 = 180, lo1 = -180;
            for (CamTrips.Pt p : trip.pts) { la0 = Math.min(la0, p.lat); la1 = Math.max(la1, p.lat); lo0 = Math.min(lo0, p.lon); lo1 = Math.max(lo1, p.lon); }
            double cs = Math.cos(Math.toRadians(la1)), m = dp(40);
            k = Math.min((getWidth() - 2 * m) / Math.max(1e-6, (lo1 - lo0) * cs), (getHeight() - 2 * m) / Math.max(1e-6, la1 - la0));
            a = la1; b = lo0;
            ox = (getWidth() - (lo1 - lo0) * cs * k) / 2; oy = (getHeight() - (la1 - la0) * k) / 2;
            Path q = new Path();
            boolean f = true;
            for (CamTrips.Pt p : trip.pts) { float x = x(p), y = y(p); if (f) q.moveTo(x, y); else q.lineTo(x, y); f = false; }
            pt.setStyle(Paint.Style.STROKE); pt.setStrokeWidth(dp(6)); pt.setStrokeJoin(Paint.Join.ROUND); pt.setStrokeCap(Paint.Cap.ROUND); pt.setColor(pal.accent);
            cv.drawPath(q, pt);
            CamTrips.Pt n = trip.at(now);
            pt.setStyle(Paint.Style.FILL); pt.setColor(0xFFFFFFFF); cv.drawCircle(x(n), y(n), dp(11), pt);
            pt.setColor(0xFFC8343A); cv.drawCircle(x(n), y(n), dp(7), pt);
        }
        private float x(CamTrips.Pt p) { return (float) (ox + (p.lon - b) * Math.cos(Math.toRadians(a)) * k); }
        private float y(CamTrips.Pt p) { return (float) (oy + (a - p.lat) * k); }
    }

    private int dp(int v) { return Math.round(v * getResources().getDisplayMetrics().density); }
    private LayoutParams lp(int w, int h, int l, int r) { LayoutParams p = new LayoutParams(w, h); p.leftMargin = dp(l); p.rightMargin = dp(r); return p; }
    private GradientDrawable round(int fill, int stroke) { GradientDrawable d = new GradientDrawable(); d.setColor(fill); d.setCornerRadius(dp(12)); if (stroke != 0) d.setStroke(2, stroke); return d; }
    private TextView text(String s, int sp, int color, boolean b) { TextView t = new TextView(getContext()); t.setText(s); t.setTextColor(color); t.setTypeface(b ? bold : regular); t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp); return t; }
    private TextView btn(String s, int sp) { TextView t = text(s, sp, pal.text, true); t.setGravity(Gravity.CENTER); t.setSingleLine(true); t.setMinWidth(dp(56)); t.setMinHeight(dp(48)); t.setPadding(dp(12), dp(6), dp(12), dp(6)); t.setBackground(round(pal.btn, pal.border)); return t; }
}

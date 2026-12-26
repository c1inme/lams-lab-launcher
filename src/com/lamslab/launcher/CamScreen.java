package com.lamslab.launcher;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Outline;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.SurfaceTexture;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.media.MediaCodec;
import android.media.MediaFormat;
import android.net.ConnectivityManager;
import android.net.LinkProperties;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.NetworkRequest;
import android.net.RouteInfo;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.TextUtils;
import android.text.style.ForegroundColorSpan;
import android.util.DisplayMetrics;
import android.util.Log;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.Surface;
import android.view.TextureView;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewOutlineProvider;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.json.JSONObject;

import java.io.IOException;
import java.net.DatagramSocket;
import java.net.HttpURLConnection;
import java.net.Inet4Address;
import java.net.Socket;
import java.net.URL;
import java.nio.ByteBuffer;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Màn "Camera" – xem trực tiếp cam 70mai qua Wi-Fi của cam: Trước / Sau / Cả hai.
 * Giao diện Phương án B (3 cột cho màn 1920×720), chế độ "Cả hai" chia đôi 2 khung 4:3,
 * màn kiểm tra 4 bước khi chưa có hình, và lớp phủ ghép đôi đếm ngược 90 giây.
 * Socket của cam gắn riêng vào Wi-Fi; app khác vẫn đi 4G. Đóng màn là ngắt luồng và trả ống kính về Trước.
 */
public class CamScreen extends LinearLayout {
    public interface Callback {
        void onBack();
        void onEditHost(String current);
        void onWifiSettings();
        void onJournal();
        void onReport(String type, JSONObject data);
        JSONObject whereNow();
        /** 2.3.58: chụp màn hình bằng ScreenCapture của Launcher. */
        void onSnapshot();
        /** 2.3.62: đọc cảnh báo TTS khi thoát Album mà cam chưa ghi lại. */
        void onSpeak(String text);
    }

    static final int FRONT = 0, REAR = 1, BOTH = 2;
    static final String P_HOST = "cam_host", P_URL = "cam_url_ok", P_MODE = "cam_mode";
    private static final String P_EV_MIN = "cam_ev_min";
    private static final String TAG = "LamsCam", DEF_HOST = "192.168.0.1";
    private static final long SWAP_MS = 6000, SETTLE_MS = 1600, PAIR_MS = 90000;
    private static final int COL_EV = 0xFFC8343A, COL_OK = 0xFF22A06B, COL_ERR = 0xFFE5484D;
    private static final int[] EV_CHOICES = {3, 5, 10};

    private final Handler ui = new Handler(Looper.getMainLooper());
    private final SharedPreferences prefs;
    private final Palette pal;
    private final Callback cb;
    private final Typeface bold, regular;
    private final ConnectivityManager cm;
    private final float scale;
    private final SimpleDateFormat clockFmt = new SimpleDateFormat("HH:mm", Locale.US);

    private static final String P_TOKEN = "cam_token", P_OFFSET = "cam_token_off";
    private volatile boolean pairing;
    private boolean pairOverlayOpen, diagForced;
    private long pairStartedAt;
    private String pairLastMsg = "";

    /** Chỗ cắm cho luồng phát song song 2 ống kính (mặc định false – luân phiên 5 s). */
    boolean parallel = false;

    // Thành phần giao diện chính (Phương án B + Split)
    private final LinearLayout leftCol, rightColNormal, rightColSplit, splitBottomBar;
    private final FrameLayout video;
    private final TextureView tex;
    private final TextureView tex2;           // chỗ cắm luồng live thứ 2 khi parallel == true
    private final ImageView still;
    private final View frameLiveBorder, frameStillBorder;
    private final TextView camSubTv, flashTv, evBannerTv;
    private final TextView recWarnBar;
    private final LinearLayout albumBar;

    // Chọn ống kính: 3 nút dọc (Phương án B) + 3 nút ngang (Split)
    private final LinearLayout[] segRow = new LinearLayout[3];
    private final TextView[] segMainTv = new TextView[3];
    private final TextView[] segSubTv = new TextView[3];
    private final TextView[] segBadgeTv = new TextView[3];
    private final TextView[] splitSeg = new TextView[3];

    // Chứng cứ 1 chạm (đồng bộ giữa cột trái thường và cột phải Split)
    private final CamEvidence ev;
    private int evMin = 5;
    private final TextView[] evMinChip = new TextView[3];
    private final TextView[] splitEvMinChip = new TextView[3];
    private final LinearLayout evBtnBox, splitEvBtnBox;
    private final TextView evBtnTitle, evBtnSub, splitEvBtnTitle, splitEvBtnSub;

    // Nhãn & lớp phủ trên khung video
    private final LinearLayout livePillBox, splitCycleBox, stillTopLeftBox, switchPillBox;
    private final TextView livePillTv, nextPillTv, botLeftTv, botRightTv;
    private final TextView splitCycleTv, stillTopLeftTv, stillTopRightTv, stillBotRightTv, pauseCenterTv, switchPillTv;
    private final View splitProgTrack, splitProgFill;

    // Cột phải (Phương án B): 2×2 chip trạng thái + dải 4 bước + 2×2 nút to
    private final LinearLayout[] chipBox = new LinearLayout[4];
    private final TextView[] chipValTv = new TextView[4];
    private final TextView stepsStripTv;
    private final LinearLayout pairActionBox;
    private final TextView pairActionLabel;

    // Cột phải thu gọn (Split): 3 dòng trạng thái
    private final LinearLayout[] miniChipBox = new LinearLayout[3];
    private final TextView[] miniChipVal = new TextView[3];
    private final TextView[] miniChipMeta = new TextView[3];

    // Lớp phủ Lỗi / Kiểm tra 4 bước (error-night)
    private final LinearLayout errorOverlay, errBox;
    private final TextView errCamBadge, errNetBadge, errTitleTv, errDescTv;
    private final LinearLayout[] errStepRow = new LinearLayout[4];
    private final TextView[] errStepNum = new TextView[4];
    private final TextView[] errStepTitle = new TextView[4];
    private final TextView[] errStepDesc = new TextView[4];
    private final TextView[] errStepPill = new TextView[4];

    // Lớp phủ Ghép đôi 90s (pair-night)
    private final LinearLayout pairOverlay;
    private final TextView pairWifiBadge, pairNetBadge, pairClockTv, pairSecTv, pairStatusTv, pairHintTv, pairRetryBtn;
    private final LinearLayout[] pairStepCard = new LinearLayout[3];
    private final TextView[] pairStepTag = new TextView[3];
    private final TextView[] pairStepSub = new TextView[3];
    private final RingView pairRing;

    // Trạng thái logic camera (giữ nguyên hoàn toàn)
    private volatile int gen;                 // tăng mỗi lần chạy/dừng: luồng cũ tự thoát
    private volatile boolean running, live;
    private volatile Surface surface;
    private volatile CamRtsp rtsp;
    private volatile Network wifi;
    private volatile String host = DEF_HOST;
    private volatile int mode, wantLens, camLens = -1;
    private volatile boolean everRear;
    private volatile int vw = 640, vh = 480, frames;
    private ConnectivityManager.NetworkCallback netCb;
    private ExecutorService cmd;
    private long stillAt, nextSwapAt, recStartedAt;
    private int stillLens = -1;
    private boolean reported, switching;
    private final JSONObject rep = new JSONObject();

    // Trạng thái hiển thị UI đọc từ logic cũ
    private final int[] stepState = {0, 0, 0, 0};
    private final String[] stepName = {"Wi-Fi của camera", "Camera trả lời", "Hình trực tiếp", "Internet 4G trên box"};
    private final String[] stepDetail = {"Đang tìm…", "Chờ Wi-Fi", "Chờ camera", "Đang kiểm tra…"};
    private boolean stateKnown, stateRecording, rearKnown, rearConnected;
    private String inetVia = "4G";
    private String camModelName = "70mai A500S";
    private String lastMsg = "Đang tìm camera…";

    public CamScreen(Context c, Palette pal, SharedPreferences prefs, Typeface bold, Typeface regular, Callback cb) {
        super(c);
        this.pal = pal; this.prefs = prefs; this.cb = cb;
        this.bold = bold != null ? bold : Typeface.DEFAULT_BOLD;
        this.regular = regular != null ? regular : Typeface.DEFAULT;
        cm = (ConnectivityManager) c.getSystemService(Context.CONNECTIVITY_SERVICE);
        DisplayMetrics dm = c.getResources().getDisplayMetrics();
        float sc = Math.min(dm.widthPixels / 1920f, dm.heightPixels / 720f);
        this.scale = sc > 0.2f ? sc : 1f;

        mode = Math.max(0, Math.min(2, prefs.getInt(P_MODE, FRONT)));
        int savedMin = prefs.getInt(P_EV_MIN, 5);
        evMin = (savedMin == 3 || savedMin == 10) ? savedMin : 5;
        String tk = prefs.getString(P_TOKEN, null);   // 2.3.57: mã ghép đôi đã lưu
        if (tk != null && tk.matches("[0-9a-fA-F]{32}")) { CamApi.token = tk; CamApi.offset = prefs.getLong(P_OFFSET, 0); }
        ev = CamEvidence.get(c);

        setOrientation(VERTICAL);
        setBackgroundColor(pal.bg);

        // 2.3.62: thanh cảnh báo dính trên cùng khi Lưu chứng cứ đang mở chế độ Album (cam tạm ngừng ghi)
        albumBar = new LinearLayout(c);
        albumBar.setOrientation(HORIZONTAL);
        albumBar.setGravity(Gravity.CENTER_VERTICAL);
        albumBar.setBackgroundColor(COL_EV);
        albumBar.setPadding(px(20), px(10), px(20), px(10));
        albumBar.setVisibility(GONE);
        TextView albumTxt = text(CamAlbum.MSG_BANNER, 24, 0xFFFFFFFF, true);
        albumTxt.setSingleLine(true);
        albumTxt.setEllipsize(TextUtils.TruncateAt.END);
        albumBar.addView(albumTxt, new LayoutParams(0, -2, 1f));
        TextView albumExitBtn = text("Thoát", 22, 0xFFFFFFFF, true);
        albumExitBtn.setGravity(Gravity.CENTER);
        albumExitBtn.setMinWidth(px(120));
        albumExitBtn.setMinHeight(px(56));
        albumExitBtn.setPadding(px(20), px(8), px(20), px(8));
        albumExitBtn.setBackground(round(0xFF8F1D22, 0xFFFFFFFF, 14));
        albumExitBtn.setOnClickListener(new OnClickListener() { public void onClick(View v) { ev.cancel("user"); } });
        LayoutParams ael = new LayoutParams(-2, -2); ael.leftMargin = px(16);
        albumBar.addView(albumExitBtn, ael);
        addView(albumBar, new LayoutParams(-1, -2));

        FrameLayout stack = new FrameLayout(c);
        addView(stack, new LayoutParams(-1, 0, 1f));

        // ===================== 1. MÀN CHÍNH (PHƯƠNG ÁN B + SPLIT) =====================
        LinearLayout mainRow = new LinearLayout(c);
        mainRow.setOrientation(HORIZONTAL);
        mainRow.setPadding(px(20), px(20), px(20), px(20));
        stack.addView(mainRow, new FrameLayout.LayoutParams(-1, -1));

        // ---------- CỘT TRÁI (440 px) ----------
        leftCol = new LinearLayout(c);
        leftCol.setOrientation(VERTICAL);

        LinearLayout head = new LinearLayout(c);
        head.setOrientation(HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);
        TextView back = bigBtn("←", 32);
        back.setContentDescription("Quay lại");
        back.setOnClickListener(new OnClickListener() { public void onClick(View v) { CamScreen.this.cb.onBack(); } });
        head.addView(back, new LayoutParams(px(88), px(88)));

        LinearLayout titleBox = new LinearLayout(c);
        titleBox.setOrientation(VERTICAL);
        titleBox.addView(text("Camera", 32, pal.text, true), new LayoutParams(-1, -2));
        camSubTv = text(camModelName, 20, pal.muted, false);
        camSubTv.setSingleLine(true);
        camSubTv.setEllipsize(TextUtils.TruncateAt.END);
        titleBox.addView(camSubTv, new LayoutParams(-1, -2));
        LayoutParams tl = new LayoutParams(0, -2, 1f);
        tl.leftMargin = px(14);
        head.addView(titleBox, tl);
        LayoutParams hl = new LayoutParams(-1, px(88));
        hl.bottomMargin = px(14);
        leftCol.addView(head, hl);

        // Khối chọn ống kính dọc (Trước / Sau / Cả hai)
        LinearLayout lensCard = new LinearLayout(c);
        lensCard.setOrientation(VERTICAL);
        lensCard.setPadding(px(8), px(8), px(8), px(8));
        lensCard.setBackground(round(pal.card, pal.outline, 20));
        String[] lensLabels = {"↑  Trước", "↓  Sau", "⇅  Cả hai"};
        for (int i = 0; i < 3; i++) {
            final int m = i;
            LinearLayout row = new LinearLayout(c);
            row.setOrientation(HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(px(18), px(8), px(16), px(8));
            row.setMinimumHeight(px(88));
            row.setOnClickListener(new OnClickListener() { public void onClick(View v) { onLensTap(m); } });

            LinearLayout txtCol = new LinearLayout(c);
            txtCol.setOrientation(VERTICAL);
            TextView mainT = text(lensLabels[i], 28, pal.text, true);
            mainT.setSingleLine(true);
            txtCol.addView(mainT, new LayoutParams(-1, -2));
            TextView subT = text("", 17, pal.muted, false);
            subT.setSingleLine(true);
            subT.setVisibility(GONE);
            txtCol.addView(subT, new LayoutParams(-1, -2));
            row.addView(txtCol, new LayoutParams(0, -2, 1f));

            TextView badge = text(i == BOTH ? "5s" : "", 20, pal.onAccent, true);
            badge.setPadding(px(12), px(4), px(12), px(4));
            badge.setVisibility(GONE);
            row.addView(badge, new LayoutParams(-2, -2));

            segRow[i] = row; segMainTv[i] = mainT; segSubTv[i] = subT; segBadgeTv[i] = badge;
            LayoutParams rl = new LayoutParams(-1, 0, 1f);
            if (i > 0) rl.topMargin = px(6);
            lensCard.addView(row, rl);
        }
        LayoutParams lcl = new LayoutParams(-1, 0, 1f);
        lcl.bottomMargin = px(14);
        leftCol.addView(lensCard, lcl);

        // Khối Lưu chứng cứ 1 chạm (3p / 5p / 10p + nút đỏ lớn)
        LinearLayout evCard = new LinearLayout(c);
        evCard.setOrientation(VERTICAL);
        evCard.setPadding(px(12), px(12), px(12), px(12));
        evCard.setBackground(round(alpha(COL_EV, pal.day ? 0x16 : 0x26), alpha(COL_EV, 0x80), 20));
        LinearLayout durRow = new LinearLayout(c);
        durRow.setOrientation(HORIZONTAL);
        for (int i = 0; i < 3; i++) {
            final int mins = EV_CHOICES[i];
            TextView chip = text(mins + "p", 26, pal.text, true);
            chip.setGravity(Gravity.CENTER);
            chip.setSingleLine(true);
            chip.setMinHeight(px(88));
            chip.setOnClickListener(new OnClickListener() { public void onClick(View v) { setEvMin(mins); } });
            evMinChip[i] = chip;
            LayoutParams dl = new LayoutParams(0, px(88), 1f);
            if (i > 0) dl.leftMargin = px(10);
            durRow.addView(chip, dl);
        }
        LayoutParams drl = new LayoutParams(-1, -2);
        drl.bottomMargin = px(12);
        evCard.addView(durRow, drl);

        evBtnBox = new LinearLayout(c);
        evBtnBox.setOrientation(VERTICAL);
        evBtnBox.setGravity(Gravity.CENTER);
        evBtnBox.setPadding(px(14), px(14), px(14), px(14));
        evBtnBox.setMinimumHeight(px(116));
        evBtnBox.setBackground(round(COL_EV, COL_EV, 18));
        evBtnBox.setOnClickListener(new OnClickListener() { public void onClick(View v) { onEvidenceTap(); } });
        evBtnTitle = text("🛡 LƯU CHỨNG CỨ", 28, 0xFFFFFFFF, true);
        evBtnTitle.setGravity(Gravity.CENTER);
        evBtnTitle.setSingleLine(true);
        evBtnSub = text("1 chạm · lưu 5 phút gần nhất", 19, 0xEBFFFFFF, false);
        evBtnSub.setGravity(Gravity.CENTER);
        evBtnSub.setSingleLine(true);
        evBtnSub.setEllipsize(TextUtils.TruncateAt.END);
        evBtnBox.addView(evBtnTitle, new LayoutParams(-1, -2));
        LayoutParams esl = new LayoutParams(-1, -2);
        esl.topMargin = px(4);
        evBtnBox.addView(evBtnSub, esl);
        evCard.addView(evBtnBox, new LayoutParams(-1, px(116)));
        leftCol.addView(evCard, new LayoutParams(-1, -2));

        LayoutParams leftLp = new LayoutParams(px(440), -1);
        leftLp.rightMargin = px(20);
        mainRow.addView(leftCol, leftLp);

        // ---------- VÙNG GIỮA (VIDEO 4:3 + THANH DƯỚI KHI SPLIT) ----------
        LinearLayout centerWrap = new LinearLayout(c);
        centerWrap.setOrientation(VERTICAL);
        mainRow.addView(centerWrap, new LayoutParams(0, -1, 1f));

        video = new FrameLayout(c);
        video.setBackground(round(0xFF000000, pal.outline, 20));
        if (Build.VERSION.SDK_INT >= 21) {
            video.setClipToOutline(true);
            video.setOutlineProvider(new ViewOutlineProvider() {
                @Override public void getOutline(View view, Outline outline) {
                    outline.setRoundRect(0, 0, view.getWidth(), view.getHeight(), px(20));
                }
            });
        }
        tex = new TextureView(c);
        tex.setSurfaceTextureListener(new TextureView.SurfaceTextureListener() {
            public void onSurfaceTextureAvailable(SurfaceTexture st, int w, int h) { surface = new Surface(st); }
            public void onSurfaceTextureSizeChanged(SurfaceTexture st, int w, int h) { }
            public boolean onSurfaceTextureDestroyed(SurfaceTexture st) {
                Surface s = surface; surface = null;
                closeStream();
                if (s != null) s.release();
                return true;
            }
            public void onSurfaceTextureUpdated(SurfaceTexture st) { }
        });
        video.addView(tex, new FrameLayout.LayoutParams(1, 1));

        // Luồng live thứ 2 (chỉ bật khi parallel == true)
        tex2 = new TextureView(c);
        tex2.setVisibility(GONE);
        video.addView(tex2, new FrameLayout.LayoutParams(1, 1));

        still = new ImageView(c);
        still.setScaleType(ImageView.ScaleType.FIT_XY);
        still.setVisibility(GONE);
        video.addView(still, new FrameLayout.LayoutParams(1, 1));

        // Viền khung đang chạy (pal.accent) và khung đứng (nét đứt) trong chế độ Cả hai
        frameLiveBorder = new View(c);
        frameLiveBorder.setVisibility(GONE);
        video.addView(frameLiveBorder, new FrameLayout.LayoutParams(1, 1));
        frameStillBorder = new View(c);
        frameStillBorder.setVisibility(GONE);
        video.addView(frameStillBorder, new FrameLayout.LayoutParams(1, 1));

        // Dải cảnh báo đỏ trên cùng khi camera KHÔNG ghi hình (warn-night)
        recWarnBar = text("⛔ CAMERA KHÔNG GHI HÌNH · Kiểm tra thẻ nhớ hoặc khởi động lại camera", 22, 0xFFFFFFFF, true);
        recWarnBar.setGravity(Gravity.CENTER_VERTICAL);
        recWarnBar.setSingleLine(true);
        recWarnBar.setEllipsize(TextUtils.TruncateAt.END);
        recWarnBar.setPadding(px(18), px(10), px(18), px(10));
        recWarnBar.setBackgroundColor(COL_ERR);
        recWarnBar.setVisibility(GONE);
        video.addView(recWarnBar, new FrameLayout.LayoutParams(-1, -2, Gravity.TOP));

        // Nhãn trạng thái trên-trái của khung đang chạy
        livePillBox = new LinearLayout(c);
        livePillBox.setOrientation(VERTICAL);
        livePillBox.setPadding(px(16), px(10), px(18), px(10));
        livePillBox.setBackground(glass(0));
        livePillBox.setVisibility(GONE);
        livePillTv = text("", 26, 0xFFFFFFFF, true);
        livePillTv.setSingleLine(true);
        livePillBox.addView(livePillTv, new LayoutParams(-2, -2));
        video.addView(livePillBox, new FrameLayout.LayoutParams(-2, -2));

        // Chip "Kế tiếp: Sau" / "Luân phiên 5s · Đổi sau Ns" trên-phải khung đang chạy
        nextPillTv = text("", 22, 0xFFFFFFFF, true);
        nextPillTv.setPadding(px(16), px(10), px(16), px(10));
        nextPillTv.setBackground(glass(0));
        nextPillTv.setSingleLine(true);
        nextPillTv.setVisibility(GONE);
        video.addView(nextPillTv, new FrameLayout.LayoutParams(-2, -2));

        splitCycleBox = new LinearLayout(c);
        splitCycleBox.setOrientation(VERTICAL);
        splitCycleBox.setPadding(px(14), px(8), px(14), px(8));
        splitCycleBox.setBackground(glass(0));
        splitCycleBox.setVisibility(GONE);
        splitCycleTv = text("Luân phiên 5s", 20, 0xFFFFFFFF, true);
        splitCycleTv.setSingleLine(true);
        splitCycleBox.addView(splitCycleTv, new LayoutParams(-2, -2));
        FrameLayout spWrap = new FrameLayout(c);
        splitProgTrack = new View(c);
        splitProgTrack.setBackground(round(0x38FFFFFF, 0, 4));
        splitProgFill = new View(c);
        splitProgFill.setBackground(round(pal.accent, 0, 4));
        spWrap.addView(splitProgTrack, new FrameLayout.LayoutParams(-1, px(5)));
        spWrap.addView(splitProgFill, new FrameLayout.LayoutParams(1, px(5)));
        LayoutParams spl = new LayoutParams(-1, px(5));
        spl.topMargin = px(6);
        splitCycleBox.addView(spWrap, spl);
        video.addView(splitCycleBox, new FrameLayout.LayoutParams(-2, -2));

        // Nhãn dưới-trái & dưới-phải của khung đang chạy
        botLeftTv = text("", 22, 0xFFFFFFFF, true);
        botLeftTv.setPadding(px(14), px(8), px(14), px(8));
        botLeftTv.setBackground(glass(0));
        botLeftTv.setSingleLine(true);
        botLeftTv.setVisibility(GONE);
        video.addView(botLeftTv, new FrameLayout.LayoutParams(-2, -2));

        botRightTv = text("", 22, 0xFFFFFFFF, true);
        botRightTv.setPadding(px(14), px(8), px(14), px(8));
        botRightTv.setBackground(glass(0));
        botRightTv.setSingleLine(true);
        botRightTv.setVisibility(GONE);
        video.addView(botRightTv, new FrameLayout.LayoutParams(-2, -2));

        // Các nhãn của khung ảnh đứng (still) trong chế độ Cả hai
        stillTopLeftBox = new LinearLayout(c);
        stillTopLeftBox.setPadding(px(16), px(10), px(16), px(10));
        stillTopLeftBox.setBackground(glass(0));
        stillTopLeftBox.setVisibility(GONE);
        stillTopLeftTv = text("", 24, 0xFFFFFFFF, true);
        stillTopLeftTv.setSingleLine(true);
        stillTopLeftBox.addView(stillTopLeftTv, new LayoutParams(-2, -2));
        video.addView(stillTopLeftBox, new FrameLayout.LayoutParams(-2, -2));

        stillTopRightTv = text("⏸ Ảnh đứng", 20, 0xE6FFFFFF, true);
        stillTopRightTv.setPadding(px(14), px(8), px(14), px(8));
        stillTopRightTv.setBackground(glass(0));
        stillTopRightTv.setSingleLine(true);
        stillTopRightTv.setVisibility(GONE);
        video.addView(stillTopRightTv, new FrameLayout.LayoutParams(-2, -2));

        pauseCenterTv = text("⏸", 34, 0xFFFFFFFF, true);
        pauseCenterTv.setGravity(Gravity.CENTER);
        pauseCenterTv.setBackground(circle(0xB3080D17, 0x66FFFFFF));
        pauseCenterTv.setVisibility(GONE);
        video.addView(pauseCenterTv, new FrameLayout.LayoutParams(px(86), px(86)));

        switchPillBox = new LinearLayout(c);
        switchPillBox.setPadding(px(16), px(10), px(18), px(10));
        switchPillBox.setBackground(glass(pal.accent));
        switchPillBox.setVisibility(GONE);
        switchPillTv = text("↻ Đang chuyển… (1–2s)", 24, 0xFFFFFFFF, true);
        switchPillTv.setSingleLine(true);
        switchPillBox.addView(switchPillTv, new LayoutParams(-2, -2));
        video.addView(switchPillBox, new FrameLayout.LayoutParams(-2, -2));

        stillBotRightTv = text("Khung cuối", 20, 0xD9FFFFFF, false);
        stillBotRightTv.setPadding(px(14), px(8), px(14), px(8));
        stillBotRightTv.setBackground(glass(0));
        stillBotRightTv.setSingleLine(true);
        stillBotRightTv.setVisibility(GONE);
        video.addView(stillBotRightTv, new FrameLayout.LayoutParams(-2, -2));

        // Dải trạng thái chứng cứ (khi có báo tải/lỗi lúc không bấm dừng)
        evBannerTv = text("", 21, 0xFFFFFFFF, true);
        evBannerTv.setGravity(Gravity.CENTER);
        evBannerTv.setSingleLine(true);
        evBannerTv.setEllipsize(TextUtils.TruncateAt.END);
        evBannerTv.setPadding(px(18), px(8), px(18), px(8));
        evBannerTv.setVisibility(GONE);
        FrameLayout.LayoutParams ebl = new FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        ebl.bottomMargin = px(66);
        video.addView(evBannerTv, ebl);

        video.addOnLayoutChangeListener(new OnLayoutChangeListener() {
            public void onLayoutChange(View v, int l, int t, int r, int b, int ol, int ot, int or, int ob) {
                if (r - l != or - ol || b - t != ob - ot) post(new Runnable() { public void run() { place(); } });
            }
        });
        centerWrap.addView(video, new LayoutParams(-1, 0, 1f));

        // Thanh điều khiển dưới cùng (chỉ hiện trong chế độ Split / "Cả hai")
        splitBottomBar = new LinearLayout(c);
        splitBottomBar.setOrientation(HORIZONTAL);
        splitBottomBar.setGravity(Gravity.CENTER_VERTICAL);
        splitBottomBar.setVisibility(GONE);

        TextView splitBack = bigBtn("←", 32);
        splitBack.setContentDescription("Quay lại");
        splitBack.setOnClickListener(new OnClickListener() { public void onClick(View v) { CamScreen.this.cb.onBack(); } });
        LayoutParams sbl = new LayoutParams(px(94), px(94));
        sbl.rightMargin = px(12);
        splitBottomBar.addView(splitBack, sbl);

        LinearLayout splitSegWrap = new LinearLayout(c);
        splitSegWrap.setOrientation(HORIZONTAL);
        splitSegWrap.setPadding(px(6), px(6), px(6), px(6));
        splitSegWrap.setBackground(round(pal.card, pal.outline, 20));
        String[] splitNames = {"↑ Trước", "↓ Sau", "⇅ Cả hai · Chia đôi"};
        float[] splitWeights = {1f, 0.9f, 1.55f};
        for (int i = 0; i < 3; i++) {
            final int m = i;
            TextView b = text(splitNames[i], 26, pal.text, true);
            b.setGravity(Gravity.CENTER);
            b.setSingleLine(true);
            b.setMinHeight(px(82));
            b.setPadding(px(16), px(6), px(16), px(6));
            b.setOnClickListener(new OnClickListener() { public void onClick(View v) { onLensTap(m); } });
            splitSeg[i] = b;
            LayoutParams lp = new LayoutParams(0, -1, splitWeights[i]);
            if (i > 0) lp.leftMargin = px(6);
            splitSegWrap.addView(b, lp);
        }
        LayoutParams sswl = new LayoutParams(0, px(94), 1.45f);
        sswl.rightMargin = px(12);
        splitBottomBar.addView(splitSegWrap, sswl);

        TextView splitInfoPill = text("⏱ Mỗi 5s đổi vai · 1–2s chuyển", 22, pal.muted, true);
        splitInfoPill.setGravity(Gravity.CENTER);
        splitInfoPill.setSingleLine(true);
        splitInfoPill.setPadding(px(16), px(8), px(16), px(8));
        splitInfoPill.setBackground(round(pal.card, pal.outline, 20));
        LayoutParams sipl = new LayoutParams(0, px(94), 0.95f);
        sipl.rightMargin = px(12);
        splitBottomBar.addView(splitInfoPill, sipl);

        TextView splitCheckBtn = bigBtn("〰 Kiểm tra", 26);
        splitCheckBtn.setOnClickListener(new OnClickListener() { public void onClick(View v) { toggleDiag(); } });
        splitBottomBar.addView(splitCheckBtn, new LayoutParams(px(210), px(94)));

        LayoutParams sbBarLp = new LayoutParams(-1, px(94));
        sbBarLp.topMargin = px(14);
        centerWrap.addView(splitBottomBar, sbBarLp);

        // ---------- CỘT PHẢI THƯỜNG (494 px – PHƯƠNG ÁN B) ----------
        rightColNormal = new LinearLayout(c);
        rightColNormal.setOrientation(VERTICAL);
        LayoutParams rnLp = new LayoutParams(px(494), -1);
        rnLp.leftMargin = px(20);
        mainRow.addView(rightColNormal, rnLp);

        String[] chipTitles = {"Ghi hình", "Cam sau", "Ghép đôi", "Mạng box"};
        for (int r = 0; r < 2; r++) {
            LinearLayout row = new LinearLayout(c);
            row.setOrientation(HORIZONTAL);
            for (int col = 0; col < 2; col++) {
                final int idx = r * 2 + col;
                LinearLayout box = new LinearLayout(c);
                box.setOrientation(VERTICAL);
                box.setGravity(Gravity.CENTER_VERTICAL);
                box.setPadding(px(16), px(12), px(14), px(12));
                box.setMinimumHeight(px(108));
                box.setBackground(round(pal.card, pal.outline, 18));
                TextView lbl = text(chipTitles[idx], 19, pal.muted, false);
                lbl.setSingleLine(true);
                TextView val = text("…", 28, pal.text, true);
                val.setSingleLine(true);
                val.setEllipsize(TextUtils.TruncateAt.END);
                box.addView(lbl, new LayoutParams(-1, -2));
                LayoutParams vl = new LayoutParams(-1, -2);
                vl.topMargin = px(4);
                box.addView(val, vl);
                box.setOnClickListener(new OnClickListener() {
                    public void onClick(View v) {
                        if ((idx == 1 || idx == 2) && CamApi.token == null) pair();
                        else toggleDiag();
                    }
                });
                chipBox[idx] = box; chipValTv[idx] = val;
                LayoutParams cl = new LayoutParams(0, px(108), 1f);
                if (col > 0) cl.leftMargin = px(12);
                row.addView(box, cl);
            }
            LayoutParams rowLp = new LayoutParams(-1, -2);
            if (r > 0) rowLp.topMargin = px(12);
            rightColNormal.addView(row, rowLp);
        }

        // Dải tóm tắt 4 bước (chạm mở/đóng chi tiết 4 bước)
        stepsStripTv = text("… Wi-Fi → … Cam → … Hình → … 4G", 22, pal.text, true);
        stepsStripTv.setGravity(Gravity.CENTER);
        stepsStripTv.setSingleLine(true);
        stepsStripTv.setEllipsize(TextUtils.TruncateAt.END);
        stepsStripTv.setMinHeight(px(88));
        stepsStripTv.setPadding(px(14), px(10), px(14), px(10));
        stepsStripTv.setBackground(round(pal.card, pal.outline, 18));
        stepsStripTv.setOnClickListener(new OnClickListener() { public void onClick(View v) { toggleDiag(); } });
        LayoutParams stLp = new LayoutParams(-1, px(88));
        stLp.topMargin = px(12); stLp.bottomMargin = px(12);
        rightColNormal.addView(stepsStripTv, stLp);

        // Lưới 2×2 nút tiện ích lớn: Chụp ảnh / Nhật ký / Ghép đôi / Kiểm tra
        LinearLayout actRow1 = new LinearLayout(c);
        actRow1.setOrientation(HORIZONTAL);
        LinearLayout snapBox = actionTile("📷", "Chụp ảnh", new OnClickListener() { public void onClick(View v) { onSnapTap(); } });
        LinearLayout jourBox = actionTile("🗺", "Nhật ký", new OnClickListener() { public void onClick(View v) { CamScreen.this.cb.onJournal(); } });
        actRow1.addView(snapBox, new LayoutParams(0, -1, 1f));
        LayoutParams jlp = new LayoutParams(0, -1, 1f); jlp.leftMargin = px(12);
        actRow1.addView(jourBox, jlp);
        rightColNormal.addView(actRow1, new LayoutParams(-1, 0, 1f));

        LinearLayout actRow2 = new LinearLayout(c);
        actRow2.setOrientation(HORIZONTAL);
        pairActionBox = actionTile("🔗", CamApi.token != null ? "Đã ghép" : "Ghép đôi", new OnClickListener() { public void onClick(View v) { pair(); } });
        pairActionLabel = (TextView) pairActionBox.getChildAt(1);
        LinearLayout checkBox = actionTile("〰", "Kiểm tra", new OnClickListener() { public void onClick(View v) { toggleDiag(); } });
        actRow2.addView(pairActionBox, new LayoutParams(0, -1, 1f));
        LayoutParams klp = new LayoutParams(0, -1, 1f); klp.leftMargin = px(12);
        actRow2.addView(checkBox, klp);
        LayoutParams ar2 = new LayoutParams(-1, 0, 1f); ar2.topMargin = px(12);
        rightColNormal.addView(actRow2, ar2);

        // ---------- CỘT PHẢI THU GỌN (308 px – CHẾ ĐỘ SPLIT) ----------
        rightColSplit = new LinearLayout(c);
        rightColSplit.setOrientation(VERTICAL);
        rightColSplit.setVisibility(GONE);
        LayoutParams rsLp = new LayoutParams(px(308), -1);
        rsLp.leftMargin = px(16);
        mainRow.addView(rightColSplit, rsLp);

        // 3 dòng chip trạng thái thu gọn
        LinearLayout miniCard = new LinearLayout(c);
        miniCard.setOrientation(VERTICAL);
        miniCard.setPadding(px(8), px(8), px(8), px(8));
        miniCard.setBackground(round(pal.card, pal.outline, 18));
        for (int i = 0; i < 3; i++) {
            final int idx = i;
            LinearLayout r = new LinearLayout(c);
            r.setOrientation(HORIZONTAL);
            r.setGravity(Gravity.CENTER_VERTICAL);
            r.setPadding(px(12), px(8), px(12), px(8));
            r.setMinimumHeight(px(56));
            r.setOnClickListener(new OnClickListener() {
                public void onClick(View v) { if (idx == 1 && CamApi.token == null) pair(); else toggleDiag(); }
            });
            TextView vTv = text("…", 22, pal.text, true);
            vTv.setSingleLine(true);
            TextView mTv = text("", 17, pal.muted, false);
            mTv.setSingleLine(true);
            r.addView(vTv, new LayoutParams(0, -2, 1f));
            r.addView(mTv, new LayoutParams(-2, -2));
            miniChipBox[i] = r; miniChipVal[i] = vTv; miniChipMeta[i] = mTv;
            LayoutParams ml = new LayoutParams(-1, px(56));
            if (i > 0) ml.topMargin = px(6);
            miniCard.addView(r, ml);
        }
        LayoutParams mcl = new LayoutParams(-1, -2);
        mcl.bottomMargin = px(12);
        rightColSplit.addView(miniCard, mcl);

        // 2 nút nhỏ (≥ 88px): Chụp ảnh + Nhật ký
        LinearLayout miniAct = new LinearLayout(c);
        miniAct.setOrientation(HORIZONTAL);
        LinearLayout ms1 = compactTile("📷", "Chụp ảnh", new OnClickListener() { public void onClick(View v) { onSnapTap(); } });
        LinearLayout ms2 = compactTile("🗺", "Nhật ký", new OnClickListener() { public void onClick(View v) { CamScreen.this.cb.onJournal(); } });
        miniAct.addView(ms1, new LayoutParams(0, px(108), 1f));
        LayoutParams ms2l = new LayoutParams(0, px(108), 1f); ms2l.leftMargin = px(10);
        miniAct.addView(ms2, ms2l);
        LayoutParams mal = new LayoutParams(-1, -2);
        mal.bottomMargin = px(12);
        rightColSplit.addView(miniAct, mal);

        // Khối Lưu chứng cứ thu gọn bên phải Split
        LinearLayout splitEvCard = new LinearLayout(c);
        splitEvCard.setOrientation(VERTICAL);
        splitEvCard.setPadding(px(10), px(10), px(10), px(10));
        splitEvCard.setBackground(round(alpha(COL_EV, pal.day ? 0x16 : 0x26), alpha(COL_EV, 0x80), 18));
        TextView splitEvHdr = text("Lưu chứng cứ (1 chạm)", 20, pal.text, true);
        splitEvHdr.setGravity(Gravity.CENTER);
        splitEvHdr.setSingleLine(true);
        LayoutParams sehl = new LayoutParams(-1, -2); sehl.bottomMargin = px(8);
        splitEvCard.addView(splitEvHdr, sehl);

        LinearLayout splitDurRow = new LinearLayout(c);
        splitDurRow.setOrientation(HORIZONTAL);
        for (int i = 0; i < 3; i++) {
            final int mins = EV_CHOICES[i];
            TextView chip = text(mins + "p", 24, pal.text, true);
            chip.setGravity(Gravity.CENTER);
            chip.setSingleLine(true);
            chip.setMinHeight(px(88));
            chip.setOnClickListener(new OnClickListener() { public void onClick(View v) { setEvMin(mins); } });
            splitEvMinChip[i] = chip;
            LayoutParams dl = new LayoutParams(0, px(88), 1f);
            if (i > 0) dl.leftMargin = px(8);
            splitDurRow.addView(chip, dl);
        }
        LayoutParams sdrl = new LayoutParams(-1, -2); sdrl.bottomMargin = px(10);
        splitEvCard.addView(splitDurRow, sdrl);

        splitEvBtnBox = new LinearLayout(c);
        splitEvBtnBox.setOrientation(VERTICAL);
        splitEvBtnBox.setGravity(Gravity.CENTER);
        splitEvBtnBox.setPadding(px(10), px(12), px(10), px(12));
        splitEvBtnBox.setBackground(round(COL_EV, COL_EV, 16));
        splitEvBtnBox.setOnClickListener(new OnClickListener() { public void onClick(View v) { onEvidenceTap(); } });
        splitEvBtnTitle = text("🛡 LƯU CHỨNG CỨ", 24, 0xFFFFFFFF, true);
        splitEvBtnTitle.setGravity(Gravity.CENTER);
        splitEvBtnTitle.setSingleLine(true);
        splitEvBtnSub = text("5 phút gần nhất", 18, 0xEBFFFFFF, false);
        splitEvBtnSub.setGravity(Gravity.CENTER);
        splitEvBtnSub.setSingleLine(true);
        splitEvBtnBox.addView(splitEvBtnTitle, new LayoutParams(-1, -2));
        LayoutParams sesl = new LayoutParams(-1, -2); sesl.topMargin = px(4);
        splitEvBtnBox.addView(splitEvBtnSub, sesl);
        splitEvCard.addView(splitEvBtnBox, new LayoutParams(-1, 0, 1f));
        rightColSplit.addView(splitEvCard, new LayoutParams(-1, 0, 1f));

        // ===================== 2. LỚP PHỦ LỖI / KIỂM TRA 4 BƯỚC (error-night) =====================
        errorOverlay = new LinearLayout(c);
        errorOverlay.setOrientation(VERTICAL);
        errorOverlay.setBackgroundColor(pal.bg);
        errorOverlay.setPadding(px(20), px(20), px(20), px(20));
        errorOverlay.setClickable(true);
        stack.addView(errorOverlay, new FrameLayout.LayoutParams(-1, -1));

        LinearLayout errTop = new LinearLayout(c);
        errTop.setOrientation(HORIZONTAL);
        errTop.setGravity(Gravity.CENTER_VERTICAL);
        TextView errBack = bigBtn("←  Quay lại", 28);
        errBack.setOnClickListener(new OnClickListener() {
            public void onClick(View v) {
                if (live && diagForced) { diagForced = false; updateOverlays(); }
                else CamScreen.this.cb.onBack();
            }
        });
        LayoutParams eblp = new LayoutParams(px(210), px(88)); eblp.rightMargin = px(20);
        errTop.addView(errBack, eblp);

        TextView errHdrTitle = text("Camera 70mai A500S", 34, pal.text, true);
        errHdrTitle.setSingleLine(true);
        errTop.addView(errHdrTitle, new LayoutParams(0, -2, 1f));

        TextView hostBtn = bigBtn("Địa chỉ", 22);
        hostBtn.setOnClickListener(new OnClickListener() { public void onClick(View v) { CamScreen.this.cb.onEditHost(prefs().getString(P_HOST, "")); } });
        LayoutParams hblp = new LayoutParams(-2, px(88)); hblp.rightMargin = px(14);
        errTop.addView(hostBtn, hblp);

        errCamBadge = pill("⚠ Chưa thấy camera", 22, COL_ERR);
        LayoutParams ecbl = new LayoutParams(-2, px(64)); ecbl.rightMargin = px(12);
        errTop.addView(errCamBadge, ecbl);

        errNetBadge = pill("… Kiểm tra 4G", 22, pal.muted);
        errTop.addView(errNetBadge, new LayoutParams(-2, px(64)));

        LayoutParams etl = new LayoutParams(-1, px(88)); etl.bottomMargin = px(16);
        errorOverlay.addView(errTop, etl);

        LinearLayout errBody = new LinearLayout(c);
        errBody.setOrientation(HORIZONTAL);
        errorOverlay.addView(errBody, new LayoutParams(-1, 0, 1f));

        // Cột trái: 4 bước kiểm tra lớn
        LinearLayout stepsCard = new LinearLayout(c);
        stepsCard.setOrientation(VERTICAL);
        stepsCard.setPadding(px(20), px(18), px(20), px(18));
        stepsCard.setBackground(round(pal.card, pal.outline, 20));
        LinearLayout scHdr = new LinearLayout(c);
        scHdr.setOrientation(HORIZONTAL);
        scHdr.setGravity(Gravity.CENTER_VERTICAL);
        scHdr.addView(text("Kiểm tra kết nối 4 bước", 28, pal.text, true), new LayoutParams(0, -2, 1f));
        scHdr.addView(text("⏱ Tự quét lại", 20, pal.muted, false), new LayoutParams(-2, -2));
        LayoutParams schlp = new LayoutParams(-1, -2); schlp.bottomMargin = px(14);
        stepsCard.addView(scHdr, schlp);

        for (int i = 0; i < 4; i++) {
            LinearLayout row = new LinearLayout(c);
            row.setOrientation(HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(px(16), px(10), px(16), px(10));
            row.setBackground(round(pal.btn, pal.outline, 16));

            TextView num = text(String.valueOf(i + 1), 28, pal.text, true);
            num.setGravity(Gravity.CENTER);
            num.setBackground(round(pal.track, 0, 14));
            LayoutParams nlp = new LayoutParams(px(58), px(58)); nlp.rightMargin = px(16);
            row.addView(num, nlp);

            LinearLayout col = new LinearLayout(c);
            col.setOrientation(VERTICAL);
            TextView t = text(stepName[i], 28, pal.text, true);
            t.setSingleLine(true); t.setEllipsize(TextUtils.TruncateAt.END);
            TextView d = text(stepDetail[i], 20, pal.muted, false);
            d.setMaxLines(2); d.setEllipsize(TextUtils.TruncateAt.END);
            col.addView(t, new LayoutParams(-1, -2));
            LayoutParams dlp = new LayoutParams(-1, -2); dlp.topMargin = px(2);
            col.addView(d, dlp);
            row.addView(col, new LayoutParams(0, -2, 1f));

            TextView stPill = text("○ Chờ", 22, pal.muted, true);
            stPill.setGravity(Gravity.CENTER);
            stPill.setSingleLine(true);
            stPill.setPadding(px(18), px(8), px(18), px(8));
            stPill.setMinWidth(px(164));
            stPill.setBackground(round(pal.card, pal.outline, 14));
            LayoutParams plp = new LayoutParams(-2, px(58)); plp.leftMargin = px(12);
            row.addView(stPill, plp);

            errStepRow[i] = row; errStepNum[i] = num; errStepTitle[i] = t; errStepDesc[i] = d; errStepPill[i] = stPill;
            LayoutParams rlp = new LayoutParams(-1, 0, 1f);
            if (i > 0) rlp.topMargin = px(10);
            stepsCard.addView(row, rlp);
        }
        LayoutParams sclp = new LayoutParams(0, -1, 1.3f); sclp.rightMargin = px(20);
        errBody.addView(stepsCard, sclp);

        // Cột phải: khối lỗi + các nút khắc phục 1 chạm
        LinearLayout errRight = new LinearLayout(c);
        errRight.setOrientation(VERTICAL);
        errBody.addView(errRight, new LayoutParams(0, -1, 1f));

        errBox = new LinearLayout(c);
        errBox.setOrientation(VERTICAL);
        errBox.setGravity(Gravity.CENTER_VERTICAL);
        errBox.setPadding(px(24), px(20), px(24), px(20));
        errBox.setBackground(round(alpha(COL_ERR, pal.day ? 0x16 : 0x26), alpha(COL_ERR, 0x80), 20));
        errTitleTv = text("Đang tìm camera…", 32, pal.text, true);
        errTitleTv.setMaxLines(2);
        errDescTv = text("Bật Wi-Fi trên thân cam 70mai rồi chạm nút bên dưới để nối lại.", 22, pal.muted, false);
        errDescTv.setMaxLines(3);
        errBox.addView(errTitleTv, new LayoutParams(-1, -2));
        LayoutParams edlp = new LayoutParams(-1, -2); edlp.topMargin = px(10);
        errBox.addView(errDescTv, edlp);
        LayoutParams eboxLp = new LayoutParams(-1, 0, 1f); eboxLp.bottomMargin = px(14);
        errRight.addView(errBox, eboxLp);

        TextView retryCamBtn = accentBtn("↻  Tìm & kết nối lại cam", 28);
        retryCamBtn.setOnClickListener(new OnClickListener() { public void onClick(View v) { restart(); } });
        LayoutParams rcbLp = new LayoutParams(-1, px(96)); rcbLp.bottomMargin = px(12);
        errRight.addView(retryCamBtn, rcbLp);

        LinearLayout errMid = new LinearLayout(c);
        errMid.setOrientation(HORIZONTAL);
        TextView errPairBtn = bigBtn("🔗  Ghép đôi (90s)", 26);
        errPairBtn.setOnClickListener(new OnClickListener() { public void onClick(View v) { pair(); } });
        TextView errWifiBtn = bigBtn("📶  Cài đặt Wi-Fi", 26);
        errWifiBtn.setOnClickListener(new OnClickListener() { public void onClick(View v) { CamScreen.this.cb.onWifiSettings(); } });
        errMid.addView(errPairBtn, new LayoutParams(0, px(92), 1f));
        LayoutParams ewlp = new LayoutParams(0, px(92), 1f); ewlp.leftMargin = px(12);
        errMid.addView(errWifiBtn, ewlp);
        LayoutParams emlp = new LayoutParams(-1, -2); emlp.bottomMargin = px(12);
        errRight.addView(errMid, emlp);

        TextView errJourBtn = bigBtn("🗺  Mở Nhật ký chuyến đi (không cần cam)", 26);
        errJourBtn.setOnClickListener(new OnClickListener() { public void onClick(View v) { CamScreen.this.cb.onJournal(); } });
        errRight.addView(errJourBtn, new LayoutParams(-1, px(92)));

        // ===================== 3. LỚP PHỦ GHÉP ĐÔI 90 GIÂY (pair-night) =====================
        pairOverlay = new LinearLayout(c);
        pairOverlay.setOrientation(VERTICAL);
        pairOverlay.setBackgroundColor(pal.bg);
        pairOverlay.setPadding(px(20), px(20), px(20), px(20));
        pairOverlay.setClickable(true);
        pairOverlay.setVisibility(GONE);
        stack.addView(pairOverlay, new FrameLayout.LayoutParams(-1, -1));

        LinearLayout pairTop = new LinearLayout(c);
        pairTop.setOrientation(HORIZONTAL);
        pairTop.setGravity(Gravity.CENTER_VERTICAL);
        TextView pairBack = bigBtn("←  Quay lại", 28);
        pairBack.setOnClickListener(new OnClickListener() {
            public void onClick(View v) { pairOverlayOpen = false; updateOverlays(); }
        });
        LayoutParams pbackLp = new LayoutParams(px(210), px(88)); pbackLp.rightMargin = px(20);
        pairTop.addView(pairBack, pbackLp);
        pairTop.addView(text("Ghép đôi camera 70mai A500S", 34, pal.text, true), new LayoutParams(0, -2, 1f));

        pairWifiBadge = pill("✓ Wi-Fi cam: Đã nối", 22, COL_OK);
        LayoutParams pwbl = new LayoutParams(-2, px(64)); pwbl.rightMargin = px(12);
        pairTop.addView(pairWifiBadge, pwbl);
        pairNetBadge = pill("… 4G: Đang dò", 22, pal.muted);
        pairTop.addView(pairNetBadge, new LayoutParams(-2, px(64)));

        LayoutParams ptl = new LayoutParams(-1, px(88)); ptl.bottomMargin = px(16);
        pairOverlay.addView(pairTop, ptl);

        LinearLayout pairBody = new LinearLayout(c);
        pairBody.setOrientation(HORIZONTAL);
        pairOverlay.addView(pairBody, new LayoutParams(-1, 0, 1f));

        // Cột trái: sơ đồ thân cam + 3 thẻ bước
        LinearLayout pairLeft = new LinearLayout(c);
        pairLeft.setOrientation(VERTICAL);
        pairLeft.setPadding(px(20), px(18), px(20), px(18));
        pairLeft.setBackground(round(pal.card, pal.outline, 20));
        CamDiagramView diagram = new CamDiagramView(c);
        LayoutParams dglp = new LayoutParams(-1, 0, 1f); dglp.bottomMargin = px(16);
        pairLeft.addView(diagram, dglp);

        LinearLayout pairStepsRow = new LinearLayout(c);
        pairStepsRow.setOrientation(HORIZONTAL);
        String[] pStepTags = {"✓ Bước 1 · Xong", "⏱ Bước 2 · Đang chờ", "○ Bước 3 · Tự động"};
        String[] pStepHeads = {"Nối Wi-Fi cam", "Bấm nút trên cam", "Mở khóa cam sau"};
        String[] pStepSubs = {"Đã kết nối Wi-Fi 70mai", "Bấm 1 lần trong 90 giây", "Tự lưu, không cần làm lại"};
        for (int i = 0; i < 3; i++) {
            LinearLayout card = new LinearLayout(c);
            card.setOrientation(VERTICAL);
            card.setPadding(px(16), px(14), px(16), px(14));
            card.setBackground(round(pal.btn, pal.outline, 16));
            TextView tag = text(pStepTags[i], 20, pal.muted, true);
            tag.setSingleLine(true);
            TextView hd = text(pStepHeads[i], 26, pal.text, true);
            hd.setSingleLine(true);
            TextView sb = text(pStepSubs[i], 19, pal.muted, false);
            sb.setMaxLines(2);
            card.addView(tag, new LayoutParams(-1, -2));
            LayoutParams hlp = new LayoutParams(-1, -2); hlp.topMargin = px(6);
            card.addView(hd, hlp);
            LayoutParams sbl2 = new LayoutParams(-1, -2); sbl2.topMargin = px(4);
            card.addView(sb, sbl2);
            pairStepCard[i] = card; pairStepTag[i] = tag; pairStepSub[i] = sb;
            LayoutParams clp = new LayoutParams(0, px(146), 1f);
            if (i > 0) clp.leftMargin = px(12);
            pairStepsRow.addView(card, clp);
        }
        pairLeft.addView(pairStepsRow, new LayoutParams(-1, -2));
        LayoutParams pllp = new LayoutParams(0, -1, 1.32f); pllp.rightMargin = px(20);
        pairBody.addView(pairLeft, pllp);

        // Cột phải: vòng đếm ngược 90s + 2 nút
        LinearLayout pairRight = new LinearLayout(c);
        pairRight.setOrientation(VERTICAL);
        pairBody.addView(pairRight, new LayoutParams(0, -1, 1f));

        LinearLayout ringCard = new LinearLayout(c);
        ringCard.setOrientation(VERTICAL);
        ringCard.setGravity(Gravity.CENTER);
        ringCard.setPadding(px(24), px(20), px(24), px(20));
        ringCard.setBackground(round(pal.card, pal.outline, 20));

        FrameLayout ringWrap = new FrameLayout(c);
        pairRing = new RingView(c);
        ringWrap.addView(pairRing, new FrameLayout.LayoutParams(-1, -1));
        LinearLayout ringCenter = new LinearLayout(c);
        ringCenter.setOrientation(VERTICAL);
        ringCenter.setGravity(Gravity.CENTER);
        pairClockTv = text("01:30", 62, pal.text, true);
        pairClockTv.setGravity(Gravity.CENTER);
        pairSecTv = text("90 / 90 giây", 22, pal.muted, false);
        pairSecTv.setGravity(Gravity.CENTER);
        ringCenter.addView(pairClockTv, new LayoutParams(-2, -2));
        ringCenter.addView(pairSecTv, new LayoutParams(-2, -2));
        ringWrap.addView(ringCenter, new FrameLayout.LayoutParams(-2, -2, Gravity.CENTER));
        LayoutParams rwlp = new LayoutParams(px(250), px(250)); rwlp.bottomMargin = px(18);
        ringCard.addView(ringWrap, rwlp);

        pairStatusTv = text("Đang chờ bấm nút trên thân cam…", 28, pal.text, true);
        pairStatusTv.setGravity(Gravity.CENTER);
        pairStatusTv.setMaxLines(2);
        ringCard.addView(pairStatusTv, new LayoutParams(-1, -2));

        pairHintTv = text("Khi cam phát tiếng bíp, màn hình sẽ tự chuyển về Camera", 20, pal.muted, false);
        pairHintTv.setGravity(Gravity.CENTER);
        pairHintTv.setMaxLines(2);
        LayoutParams phlp = new LayoutParams(-1, -2); phlp.topMargin = px(8);
        ringCard.addView(pairHintTv, phlp);

        LayoutParams rclp = new LayoutParams(-1, 0, 1f); rclp.bottomMargin = px(14);
        pairRight.addView(ringCard, rclp);

        LinearLayout pairBtns = new LinearLayout(c);
        pairBtns.setOrientation(HORIZONTAL);
        pairRetryBtn = accentBtn("↻  Bắt đầu lại 90s", 26);
        pairRetryBtn.setOnClickListener(new OnClickListener() { public void onClick(View v) { if (!pairing) pair(); } });
        TextView pairDiagBtn = bigBtn("〰  Kiểm tra 4 bước", 26);
        pairDiagBtn.setOnClickListener(new OnClickListener() {
            public void onClick(View v) { pairOverlayOpen = false; diagForced = true; updateOverlays(); }
        });
        pairBtns.addView(pairRetryBtn, new LayoutParams(0, px(94), 1f));
        LayoutParams pdblp = new LayoutParams(0, px(94), 1f); pdblp.leftMargin = px(12);
        pairBtns.addView(pairDiagBtn, pdblp);
        pairRight.addView(pairBtns, new LayoutParams(-1, -2));

        // ===================== 4. BANNER FLASH NỔI TRÊN CÙNG =====================
        flashTv = text("", 26, 0xFFFFFFFF, true);
        flashTv.setGravity(Gravity.CENTER);
        flashTv.setPadding(px(28), px(16), px(28), px(16));
        flashTv.setBackground(round(0xEB080D17, alpha(pal.accent, 0xAA), 18));
        flashTv.setVisibility(GONE);
        if (Build.VERSION.SDK_INT >= 21) flashTv.setElevation(px(20));
        FrameLayout.LayoutParams flp = new FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        flp.bottomMargin = px(28);
        flp.leftMargin = px(40);
        flp.rightMargin = px(40);
        stack.addView(flashTv, flp);

        // Khởi tạo trạng thái hiển thị ban đầu
        paintEvChoices();
        paintEv();
        paintSeg();
        syncLayoutMode();
        resetSteps();
        refreshStatusChips();
        updateOverlays();
    }

    private SharedPreferences prefs() { return prefs; }

    // ---------------- vòng đời ----------------

    public void start() {
        if (running) return;
        running = true;
        final int g = ++gen;
        cmd = Executors.newSingleThreadExecutor();
        camLens = -1;
        wantLens = mode == REAR ? 1 : 0;
        recStartedAt = 0;
        stateKnown = false; rearKnown = false;
        joinTried = false;
        resetSteps();
        refreshStatusChips();
        message("Đang tìm camera…");
        requestWifi();
        Thread t = new Thread(new Runnable() { public void run() { work(g); } }, "lams-cam");
        t.setDaemon(true);
        t.start();
        checkInternet(g);
        ev.setReporter(new CamEvidence.Report() { public void send(String t, JSONObject d) { cb.onReport(t, d); } });
        ev.setSpeedProvider(new CamEvidence.SpeedProvider() { public double speedKmh() {
            JSONObject w = cb.whereNow();
            return w != null && w.has("speed_kmh") && !w.isNull("speed_kmh") ? w.optDouble("speed_kmh", 0) : 0;
        } });
        ev.setAlertListener(new CamEvidence.AlertListener() {
            public void onSpeak(String t) { cb.onSpeak(t); }
            public void onFlashRed(String t) { flashRed(t); }
        });
        ev.setListener(new CamEvidence.Listener() { public void onEvidence() { paintEv(); } });
        paintEv();
        ev.resumeUploads();
        ui.removeCallbacks(pollRun);
        ui.postDelayed(pollRun, 10000);
        ui.removeCallbacks(tickRun);
        ui.post(tickRun);
    }

    public void stop() {
        if (!running) return;
        running = false;
        if (ev.inAlbum()) ev.cancel("close");
        ev.setListener(null);
        ev.setSpeedProvider(null);
        gen++;
        live = false;
        ui.removeCallbacks(pollRun); ui.removeCallbacks(swapRun); ui.removeCallbacks(revealRun); ui.removeCallbacks(tickRun);
        closeStream();
        final Network n = wifi;
        final String h = host;
        final boolean restore = everRear;
        everRear = false;
        ExecutorService ex = cmd;
        cmd = null;
        if (ex != null) {
            if (restore) ex.execute(new Runnable() { public void run() { try { CamApi.lens(net(n), h, false); } catch (Throwable ignored) { } } });   // cam nhớ ống kính đã chọn
            ex.shutdown();
        }
        try { if (netCb != null) cm.unregisterNetworkCallback(netCb); } catch (Throwable ignored) { }
        netCb = null;
        wifi = null;
    }

    public void restart() { stop(); reported = false; diagForced = false; start(); }

    @Override protected void onDetachedFromWindow() { stop(); super.onDetachedFromWindow(); }

    private boolean ok(int g) { return running && g == gen; }
    private void closeStream() {
        final CamRtsp r = rtsp;
        if (r != null) new Thread(new Runnable() { public void run() { r.close(); } }).start();   // đóng socket không được chạy trên luồng chính
    }

    // ---------------- mạng (giữ nguyên) ----------------

    /** Xin Wi-Fi KHÔNG cần internet: Android giữ Wi-Fi của cam, mạng mặc định vẫn là 4G. */
    private void requestWifi() {
        try {
            NetworkRequest r = new NetworkRequest.Builder().addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
                    .removeCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET).build();
            netCb = new ConnectivityManager.NetworkCallback() {
                @Override public void onAvailable(Network n) { wifi = n; }
                @Override public void onLost(Network n) { if (n.equals(wifi)) { wifi = null; closeStream(); } }
            };
            cm.requestNetwork(r, netCb);
        } catch (Throwable t) { Log.w(TAG, "requestNetwork", t); netCb = null; }
    }

    /** 2.3.58: tự nối lại Wi-Fi cam đã lưu (root), 1 lần mỗi lần mở màn Camera. */
    private volatile boolean joinTried;
    private volatile String joinMsg = "Box chưa nối Wi-Fi. Bấm Cài đặt Wi-Fi, chọn mạng 70mai.";
    private void autoJoin() {
        if (joinTried) return;
        joinTried = true;
        Thread t = new Thread(new Runnable() { public void run() {
            JSONObject o = new JSONObject();
            try {
                Object[] r = RootWatch.run(new String[]{"su", "-c", CamWifi.READ}, 6000);
                if (((Integer) r[0]) != 0) { o.put("result", "no_root"); return; }
                String[] p = CamWifi.pick((String) r[1]);
                if (p == null) { o.put("result", "not_saved"); joinMsg = "Box chưa lưu Wi-Fi cam. Bấm Cài đặt Wi-Fi, chọn mạng 70mai 1 lần."; return; }
                o.put("ssid", p[0]); o.put("open", p[1].length() == 0);
                joinMsg = "Đang tự nối Wi-Fi " + p[0] + "…";
                message(joinMsg);
                Object[] c = RootWatch.run(new String[]{"su", "-c", CamWifi.connectCmd(p[0], p[1])}, 15000);
                o.put("rc", c[0]);
                String out = String.valueOf(c[1]).replaceAll("\\s+", " ").trim();
                o.put("out", out.length() > 120 ? out.substring(0, 120) : out);
                long t0 = SystemClock.elapsedRealtime();
                while (findWifi() == null && SystemClock.elapsedRealtime() - t0 < 15000) Thread.sleep(500);
                boolean up = findWifi() != null;
                o.put("result", up ? "ok" : "fail"); o.put("ms", SystemClock.elapsedRealtime() - t0);
                if (!up) joinMsg = "Không tự nối được Wi-Fi " + p[0] + ". Bật Wi-Fi trên cam hoặc bấm Cài đặt Wi-Fi.";
            } catch (Throwable e) {
                try { o.put("result", "err"); o.put("err", e.getClass().getSimpleName()); } catch (Throwable ignored) { }
            } finally {
                Log.i(TAG, "autojoin " + o.optString("result"));
                final JSONObject f = o;
                ui.post(new Runnable() { public void run() { cb.onReport("camera_wifi", f); } });
            }
        } }, "lams-cam-join");
        t.setDaemon(true);
        t.start();
    }

    private Network findWifi() {
        Network w = wifi;
        if (w != null) return w;
        try {
            for (Network n : cm.getAllNetworks()) {
                NetworkCapabilities nc = cm.getNetworkCapabilities(n);
                if (nc != null && nc.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)) return wifi = n;
            }
        } catch (Throwable ignored) { }
        return null;
    }

    private String gateway(Network n) {
        try {
            LinkProperties lp = cm.getLinkProperties(n);
            if (lp != null) for (RouteInfo r : lp.getRoutes())
                if (r.isDefaultRoute() && r.getGateway() instanceof Inet4Address && !r.getGateway().isAnyLocalAddress()) return r.getGateway().getHostAddress();
        } catch (Throwable ignored) { }
        return DEF_HOST;
    }

    private static CamRtsp.Net net(final Network n) {
        return new CamRtsp.Net() {
            public Socket tcp() throws IOException { return n == null ? new Socket() : n.getSocketFactory().createSocket(); }
            public DatagramSocket udp() throws IOException {
                DatagramSocket d = new DatagramSocket();
                if (n != null && Build.VERSION.SDK_INT >= 22) n.bindSocket(d);
                return d;
            }
        };
    }

    private void checkInternet(final int g) {
        Thread t = new Thread(new Runnable() { public void run() {
            keep4g();
            try { Thread.sleep(2500); } catch (InterruptedException ignored) { }
            if (!ok(g)) return;
            String via = "";
            boolean up = false;
            Network d = null;
            try {
                d = Build.VERSION.SDK_INT >= 23 ? cm.getActiveNetwork() : null;
                NetworkCapabilities nc = d == null ? null : cm.getNetworkCapabilities(d);
                if (nc != null) {
                    via = nc.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) ? "4G" : nc.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ? "Wi-Fi" : "mạng khác";
                    if (Build.VERSION.SDK_INT >= 23) put("def_validated", nc.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED));
                }
                up = ping204();
            } catch (Throwable e) { Log.i(TAG, "internet: " + e); }
            // 2.3.56: Wi-Fi cam đang là mạng mặc định mà không ra internet → báo Android kiểm lại để nhả về 4G (cần network_avoid_bad_wifi=1)
            if (!up && "Wi-Fi".equals(via) && d != null && Build.VERSION.SDK_INT >= 23) {
                try { cm.reportNetworkConnectivity(d, false); } catch (Throwable ignored) { }
                try { Thread.sleep(6000); } catch (InterruptedException ignored) { }
                try {
                    Network d2 = cm.getActiveNetwork();
                    NetworkCapabilities n2 = d2 == null ? null : cm.getNetworkCapabilities(d2);
                    String v2 = n2 == null ? "" : n2.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) ? "4G" : n2.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ? "Wi-Fi" : "mạng khác";
                    put("inet_via_before", via);
                    if (v2.length() > 0) via = v2;
                    up = ping204();
                } catch (Throwable e) { Log.i(TAG, "internet2: " + e); }
            }
            put("inet", up); put("inet_via", via);
            if (!ok(g)) return;
            final String fVia = via.length() > 0 ? via : "4G";
            ui.post(new Runnable() { public void run() { inetVia = fVia; } });
            step(3, up ? 1 : 2, "Internet 4G trên box", up ? "Có mạng" + (via.length() > 0 ? " qua " + via : "") + " · Vẫn xem được bản đồ & Nhật ký"
                    : "Mất mạng khi nối camera. Bật dữ liệu di động rồi bấm Tìm & kết nối lại.");
        } }, "lams-cam-net");
        t.setDaemon(true);
        t.start();
    }

    private static boolean ping204() throws IOException {
        HttpURLConnection c = (HttpURLConnection) new URL("https://www.gstatic.com/generate_204").openConnection();
        c.setConnectTimeout(5000); c.setReadTimeout(5000);
        try { return c.getResponseCode() == 204; } finally { c.disconnect(); }
    }

    private static volatile boolean netFixed;
    /**
     * Giữ dữ liệu di động luôn bật khi nối Wi-Fi cam không có internet (root),
     * bật lại kiểm tra internet nếu ROM đã tắt (tắt thì Wi-Fi nào cũng bị coi là có mạng → Wi-Fi cam chiếm mạng mặc định).
     * Chỉ đổi 3 khoá settings global này; giá trị cũ ghi vào camera_check (net_before) để lùi được.
     */
    private void keep4g() {
        if (netFixed) return;
        String q = "settings get global mobile_data_always_on; settings get global network_avoid_bad_wifi; settings get global captive_portal_mode";
        Object[] r = RootWatch.run(new String[]{"su", "-c", q}, 5000);
        if (((Integer) r[0]) != 0) { put("net_fix", "no_root"); return; }
        String before = ((String) r[1]).trim().replace('\n', ',');
        put("net_before", before);
        String[] v = before.split(",");
        String cp = v.length > 2 ? v[2].trim() : "";
        String set = "settings put global mobile_data_always_on 1; settings put global network_avoid_bad_wifi 1" + ("0".equals(cp) ? "; settings put global captive_portal_mode 1" : "");
        Object[] w = RootWatch.run(new String[]{"su", "-c", set}, 5000);
        put("net_fix", ((Integer) w[0]) == 0 ? "ok" : "fail");
        netFixed = ((Integer) w[0]) == 0;
        Log.i(TAG, "keep4g before=" + before + " rc=" + w[0]);
    }

    // ---------------- luồng chính của camera (giữ nguyên) ----------------

    private void work(int g) {
        long noWifi = SystemClock.elapsedRealtime();
        while (ok(g)) {
            try {
                Network n = findWifi();
                if (n == null) {
                    if (SystemClock.elapsedRealtime() - noWifi > 2500) {
                        autoJoin();
                        step(0, 2, "Wi-Fi của camera", joinMsg);
                        message("Chưa nối Wi-Fi của camera");
                        report("no_wifi");
                    }
                    nap(700);
                    continue;
                }
                step(0, 1, "Wi-Fi của camera", "Box đã nối Wi-Fi");
                String fixed = prefs.getString(P_HOST, "").trim();
                host = fixed.length() > 0 ? fixed : gateway(n);
                CamRtsp.Net net = net(n);
                boolean http = false;
                try {
                    String b = CamApi.info(net, host);
                    http = CamApi.isCamera(b);
                    final String nm = CamApi.field(b, "name");
                    put("http", http); put("name", nm); put("result", CamApi.field(b, "ResultCode"));
                    if (http) {
                        step(1, 1, "Camera trả lời", (nm.length() > 0 ? nm + " · " : "") + host);
                        if (nm.length() > 0) ui.post(new Runnable() { public void run() { camModelName = nm; camSubTv.setText(nm); } });
                    } else step(1, 2, "Camera trả lời", host + " trả lời nhưng không giống cam 70mai");
                } catch (Throwable e) {
                    put("http", false); put("http_err", short_(e));
                    step(1, 2, "Camera trả lời", host + " không trả lời. Kiểm tra Box đang nối đúng Wi-Fi 70mai.");
                }
                if (!ok(g)) return;
                if (http) { sendLens(net, wantLens, g); readState(net, g); }
                stream(net, g);
            } catch (Throwable t) {
                Log.w(TAG, "work", t);
                put("err", short_(t));
            }
            live = false;
            if (ok(g)) nap(2000);
        }
    }

    private void stream(CamRtsp.Net net, final int g) {
        String last = "";
        for (final String u : CamRtsp.candidates(host, prefs.getString(P_URL, ""))) {
            if (!ok(g)) return;
            for (int i = 0; surface == null && ok(g) && i < 50; i++) nap(100);
            if (surface == null) return;
            step(2, 0, "Hình trực tiếp", "Đang thử " + u.substring(u.indexOf(":554") + 4).replaceAll("^$", "địa chỉ gốc"));
            Decoder d = new Decoder(g, u);
            CamRtsp r = new CamRtsp(net, u);
            rtsp = r;
            try { r.play(d); }
            catch (Throwable e) { last = human(e); put("rtsp_err", short_(e)); Log.i(TAG, u + " → " + e); }
            finally { rtsp = null; d.release(); }
            if (!ok(g)) return;
            if (d.shown) {   // đã có hình rồi mới rớt: nối lại đúng địa chỉ này
                live = false;
                step(2, 0, "Hình trực tiếp", "Mất hình, đang nối lại…");
                message("Mất hình, đang nối lại…");
                return;
            }
            if (last == CLOSED) break;   // cổng đóng: thử địa chỉ khác cũng vậy
        }
        step(2, 2, "Hình trực tiếp", "Chưa lấy được hình (" + (last.length() > 0 ? last : "không rõ") + "). Tắt app 70mai trên điện thoại rồi bấm Tìm & kết nối lại.");
        message("Chưa lấy được hình từ camera");
        report("no_video");
    }

    /** Giải mã bằng chip của Box, vẽ thẳng lên màn, không giữ đệm để đỡ trễ. */
    private final class Decoder implements CamRtsp.Sink {
        final int g;
        final String url;
        final long t0 = SystemClock.elapsedRealtime();
        MediaCodec codec;
        CamRtsp.Track track;
        boolean shown, needKey;
        final MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();

        Decoder(int g, String url) { this.g = g; this.url = url; }
        public boolean alive() { return ok(g) && surface != null; }
        public void onTrack(CamRtsp.Track t) { track = t; put("codec", t.codec); }

        public void onFrame(byte[] au, boolean key, long ts) {
            try {
                if (codec == null) open();
                if (needKey && !key) { drain(); return; }
                int i = codec.dequeueInputBuffer(40000);
                if (i < 0) { needKey = true; drain(); return; }   // chip không kịp: bỏ tới khung khoá sau, không để dồn trễ
                needKey = false;
                ByteBuffer b = codec.getInputBuffer(i);
                b.clear();
                if (au.length > b.capacity()) { codec.queueInputBuffer(i, 0, 0, 0, 0); needKey = true; return; }
                b.put(au);
                codec.queueInputBuffer(i, 0, au.length, SystemClock.elapsedRealtimeNanos() / 1000, 0);
                drain();
            } catch (IOException e) { throw new RuntimeException(e); }
        }

        private void open() throws IOException {
            String mime = "H265".equals(track.codec) ? "video/hevc" : "video/avc";
            MediaFormat f = MediaFormat.createVideoFormat(mime, 640, 480);
            f.setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 1 << 20);
            if (track.csd.length > 0) f.setByteBuffer("csd-0", ByteBuffer.wrap(track.csd));
            if (Build.VERSION.SDK_INT >= 30) f.setInteger(MediaFormat.KEY_LOW_LATENCY, 1);
            codec = MediaCodec.createDecoderByType(mime);
            codec.configure(f, surface, null, 0);
            codec.start();
        }

        private void drain() {
            for (int o = codec.dequeueOutputBuffer(info, 0); o != MediaCodec.INFO_TRY_AGAIN_LATER; o = codec.dequeueOutputBuffer(info, 0)) {
                if (o == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    MediaFormat f = codec.getOutputFormat();
                    int w = f.getInteger(MediaFormat.KEY_WIDTH), h = f.getInteger(MediaFormat.KEY_HEIGHT);
                    if (f.containsKey("crop-right") && f.containsKey("crop-left")) w = f.getInteger("crop-right") - f.getInteger("crop-left") + 1;
                    if (f.containsKey("crop-bottom") && f.containsKey("crop-top")) h = f.getInteger("crop-bottom") - f.getInteger("crop-top") + 1;
                    if (w > 0 && h > 0) { vw = w; vh = h; }
                    ui.post(new Runnable() { public void run() { place(); } });
                } else if (o >= 0) {
                    codec.releaseOutputBuffer(o, info.size > 0);
                    if (info.size > 0) { frames++; if (!shown) first(); }
                }
            }
        }

        private void first() {
            shown = true; live = true;
            prefs.edit().putString(P_URL, url).apply();
            put("url", url); put("first_ms", SystemClock.elapsedRealtime() - t0); put("w", vw); put("h", vh);
            if (CamApi.token != null) { streamsSoon(wifi); wifiBootSoon(wifi); camInfoSoon(wifi); }
            step(2, 1, "Hình trực tiếp", vw + "×" + vh + " · " + track.codec);
            message("");
            final int f0 = frames;
            ui.post(new Runnable() { public void run() {
                if (!ok(g)) return;
                tex.setAlpha(1f);
                applyMode();
                updateOverlays();
                ui.postDelayed(new Runnable() { public void run() {
                    if (!ok(g)) return;
                    put("fps", (frames - f0) / 8.0);
                    report("ok");
                } }, 8000);
            } });
        }

        void release() {
            MediaCodec c = codec;
            codec = null;
            if (c == null) return;
            try { c.stop(); } catch (Throwable ignored) { }
            try { c.release(); } catch (Throwable ignored) { }
        }
    }

    // ---------------- ống kính trước / sau & ghép đôi (giữ nguyên logic) ----------------

    private boolean sendLens(CamRtsp.Net net, int lens, int g) {
        String code;
        if (CamApi.token != null) { String ip = myIp(); if (ip != null) try { put("reg", CamApi.register(net, host, ip)); } catch (Throwable e) { put("reg", short_(e)); } }
        try { code = CamApi.lens(net, host, lens == 1); }
        catch (Throwable e) { code = short_(e); }
        put("lens" + lens, code);
        boolean done = "0".equals(code);
        if (done) { camLens = lens; if (lens == 1) everRear = true; }
        else if (lens == 1 && ok(g)) {
            final String c = code;
            ui.post(new Runnable() { public void run() {
                mode = FRONT; wantLens = 0; switching = false;
                ui.removeCallbacks(swapRun);
                paintSeg(); syncLayoutMode(); applyMode();
                flash("-4444".equals(c) || "-6677".equals(c) ? (CamApi.token == null ? "Cam đòi ghép đôi: bấm Ghép đôi rồi bấm nút trên cam" : "Cam chưa nhận mã ghép đôi (" + c + ") – bấm Ghép đôi lại") : "Cam không nhận lệnh xem cam sau (" + (c.length() == 0 ? "không rõ" : c) + ")");
            } });
        }
        return done;
    }

    /** Địa chỉ của box trong mạng Wi-Fi cam (để đăng ký với cam). */
    private String myIp() {
        try {
            Network n = wifi;
            LinkProperties lp = n == null ? null : cm.getLinkProperties(n);
            if (lp != null) for (android.net.LinkAddress a : lp.getLinkAddresses())
                if (a.getAddress() instanceof Inet4Address) return a.getAddress().getHostAddress();
        } catch (Throwable ignored) { }
        return null;
    }

    /**
     * Ghép đôi với cam như app 70mai – xin mã (BindByBanya), chờ người dùng bấm nút trên cam (UserconfirmByBanya, tối đa 90 s),
     * lưu mã vào prefs. Từ đó mọi lệnh gửi kèm chữ ký. Ghép với box thì app 70mai trên điện thoại phải ghép lại.
     */
    private void pair() {
        if (pairing) { pairOverlayOpen = true; updateOverlays(); return; }
        final ExecutorService ex = cmd;
        final Network n = wifi;
        if (ex == null || n == null) { flash("Nối Wi-Fi của cam trước rồi bấm Ghép đôi"); return; }
        pairing = true;
        pairStartedAt = SystemClock.elapsedRealtime();
        pairLastMsg = "";
        pairOverlayOpen = true;
        refreshStatusChips();
        updatePairUi();
        updateOverlays();
        ex.execute(new Runnable() { public void run() {
            final JSONObject o = new JSONObject();
            long t0 = SystemClock.elapsedRealtime();
            String res = "fail", msg;
            try {
                CamRtsp.Net net = net(n);
                long usr = 1000000 + new java.util.Random().nextInt(8999999);
                String[] b = CamApi.bind(net, host, usr);
                long camTs = 0;
                try { camTs = Long.parseLong(b[1]); } catch (NumberFormatException ignored) { }
                o.put("bind", "0"); o.put("cam_ts", camTs > 0);
                ui.post(new Runnable() { public void run() { flash("Bấm nút trên cam để đồng ý (trong 90 giây)"); } });
                String c = "";
                for (int i = 0; i < 60; i++) {
                    c = CamApi.confirm(net, host, b[1]);
                    if (!"-6674".equals(c)) break;
                    Thread.sleep(1500);
                }
                o.put("confirm", c);
                if ("0".equals(c)) {
                    long off = camTs > 0 ? camTs - System.currentTimeMillis() / 1000 : 0;
                    CamApi.token = b[0]; CamApi.offset = off;
                    prefs.edit().putString(P_TOKEN, b[0]).putLong(P_OFFSET, off).apply();
                    String ip = myIp();
                    if (ip != null) o.put("reg", CamApi.register(net, host, ip));
                    String st = CamApi.get(net, host, CamApi.STATE);
                    o.put("state_code", CamApi.field(st, "ResultCode")); o.put("backcam", CamApi.field(st, "backcam"));
                    res = "ok"; msg = "Đã ghép đôi với cam. Bấm Sau để xem cam sau.";
                    streamsSoon(n);
                    wifiBootSoon(n);
                    camInfoSoon(n);
                } else msg = "-6674".equals(c) ? "Hết giờ chờ bấm nút trên cam" : "Cam từ chối ghép đôi (" + c + ")";
            } catch (Throwable e) {
                msg = "Ghép đôi lỗi: " + short_(e);
                try { o.put("err", short_(e)); } catch (Throwable ignored) { }
            }
            try { o.put("result", res); o.put("ms", SystemClock.elapsedRealtime() - t0); } catch (Throwable ignored) { }
            final String m = msg;
            final boolean isOk = "ok".equals(res);
            pairing = false;
            ui.post(new Runnable() { public void run() {
                pairLastMsg = m;
                if (isOk) pairOverlayOpen = false;
                paintSeg();
                refreshStatusChips();
                updatePairUi();
                updateOverlays();
                flash(m);
                cb.onReport("camera_pair", o);
            } });
        } });
    }

    /** 2.3.60: đọc thông tin cam (phiên bản firmware, ADAS, khả năng…) – 1 lần mỗi lần mở app khi đã ghép; gửi camera_info. */
    private static volatile boolean infoDone;
    private void camInfoSoon(final Network n) {
        if (infoDone || n == null) return;
        infoDone = true;
        Thread t = new Thread(new Runnable() { public void run() {
            final JSONObject o = new JSONObject();
            try { Thread.sleep(5000); } catch (InterruptedException ignored) { }
            CamRtsp.Net nt = net(n);
            for (String p : CamApi.READS) {
                String k = p.substring(p.lastIndexOf('/') + 1).replace(".cgi", "");
                try {
                    String b = CamApi.redact(CamApi.get(nt, host, p));
                    o.put(k, b == null ? "" : (b.length() > 1800 ? b.substring(0, 1800) : b));
                } catch (Throwable e) {
                    try { o.put(k, "ERR " + e.getClass().getSimpleName() + ": " + e.getMessage()); } catch (Throwable ignored) { }
                }
            }
            Log.i(TAG, "caminfo " + o.length());
            ui.post(new Runnable() { public void run() { cb.onReport("camera_info", o); } });
        } }, "lams-cam-info");
        t.setDaemon(true);
        t.start();
    }

    /** 2.3.59: bật Wi-Fi cam tự bật khi khởi động (setwifiboot -enable=1) – 1 lần khi đã ghép; xong thì nhớ, không gửi lại. */
    private static volatile boolean wifiBootBusy;
    private void wifiBootSoon(final Network n) {
        if (wifiBootBusy || n == null || prefs.getBoolean("cam_wifiboot_ok", false)) return;
        wifiBootBusy = true;
        Thread t = new Thread(new Runnable() { public void run() {
            JSONObject o = new JSONObject();
            try {
                Thread.sleep(2500);
                CamRtsp.Net nt = net(n);
                String before = CamApi.jsonStr(CamApi.get(nt, host, CamApi.MENU), "wifibootenable");
                o.put("before", before);
                if (!"1".equals(before)) {
                    o.put("set", CamApi.jsonStr(CamApi.get(nt, host, CamApi.WIFIBOOT_ON), "ResultCode"));
                    Thread.sleep(800);
                    String after = CamApi.jsonStr(CamApi.get(nt, host, CamApi.MENU), "wifibootenable");
                    o.put("after", after);
                    if ("1".equals(after)) { prefs.edit().putBoolean("cam_wifiboot_ok", true).apply(); ui.post(new Runnable() { public void run() { flash("Đã bật: cam tự mở Wi-Fi khi nổ máy"); } }); }
                } else prefs.edit().putBoolean("cam_wifiboot_ok", true).apply();
            } catch (Throwable e) {
                try { o.put("err", e.getClass().getSimpleName() + ": " + String.valueOf(e.getMessage())); } catch (Throwable ignored) { }
            } finally {
                wifiBootBusy = false;
                Log.i(TAG, "wifiboot " + o);
                final JSONObject f = o;
                ui.post(new Runnable() { public void run() { cb.onReport("camera_wifiboot", f); } });
            }
        } }, "lams-cam-wifiboot");
        t.setDaemon(true);
        t.start();
    }

    /** 2.3.57: dò đường phát song song – 1 lần sau khi ghép, và 1 lần mỗi lần mở app khi đã ghép (chạy nền, gửi camera_streams). */
    private static volatile boolean streamsDone;
    private void streamsSoon(final Network n) {
        if (streamsDone || n == null) return;
        streamsDone = true;
        Thread t = new Thread(new Runnable() { public void run() {
            try { Thread.sleep(4000); } catch (InterruptedException ignored) { }
            final JSONObject o = CamStreams.probe(net(n), host, 5000);
            try { o.put("paired", CamApi.token != null); o.put("lens", camLens); } catch (Throwable ignored) { }
            Log.i(TAG, "streams " + o.optInt("live") + " live, distinct " + o.optInt("distinct"));
            ui.post(new Runnable() { public void run() { cb.onReport("camera_streams", o); } });
        } }, "lams-cam-streams-run");
        t.setDaemon(true);
        t.start();
    }

    private void lensAsync(final int lens, final Runnable then) {
        wantLens = lens;
        final int g = gen;
        ExecutorService ex = cmd;
        final Network n = wifi;
        if (ex == null || n == null) return;
        ex.execute(new Runnable() { public void run() {
            if (ok(g) && sendLens(net(n), lens, g) && then != null) ui.post(new Runnable() { public void run() { if (ok(g)) then.run(); } });
        } });
    }

    private void onLensTap(int m) {
        setMode(m);
    }

    private void setMode(int m) {
        mode = m;
        prefs.edit().putInt(P_MODE, m).apply();
        paintSeg();
        syncLayoutMode();
        if (live) applyMode(); else wantLens = m == REAR ? 1 : 0;
    }

    /** Chuyển giữa bố cục 3 cột (Phương án B) và chế độ Chia đôi (Split) mà KHÔNG tháo TextureView. */
    private void syncLayoutMode() {
        boolean split = mode == BOTH;
        leftCol.setVisibility(split ? GONE : VISIBLE);
        rightColNormal.setVisibility(split ? GONE : VISIBLE);
        rightColSplit.setVisibility(split ? VISIBLE : GONE);
        splitBottomBar.setVisibility(split ? VISIBLE : GONE);
        video.post(new Runnable() { public void run() { place(); } });
    }

    /** Luồng chính: đưa màn về đúng kiểu xem đang chọn. */
    private void applyMode() {
        ui.removeCallbacks(swapRun); ui.removeCallbacks(revealRun);
        switching = false;
        still.setVisibility(GONE); still.setImageDrawable(null); stillLens = -1;
        tex2.setVisibility(mode == BOTH && parallel ? VISIBLE : GONE);
        if (mode != BOTH) {
            int l = mode == REAR ? 1 : 0;
            if (camLens != l) lensAsync(l, new Runnable() { public void run() { place(); } });
        } else if (camLens < 0) lensAsync(0, new Runnable() { public void run() { place(); } });
        place();
        if (mode == BOTH && !parallel) {
            nextSwapAt = SystemClock.elapsedRealtime() + 1500;
            ui.postDelayed(swapRun, 1500);
        }
    }

    /** "Cả hai": giữ ảnh cuối của ống kính đang phát, rồi đổi sang ống kính kia. */
    private final Runnable swapRun = new Runnable() { public void run() {
        if (!running || mode != BOTH || parallel) return;
        nextSwapAt = SystemClock.elapsedRealtime() + SWAP_MS;
        ui.postDelayed(this, SWAP_MS);
        if (!live || camLens < 0) return;
        Bitmap b = null;
        try { b = tex.getBitmap(Math.min(960, Math.max(2, vw)), Math.min(720, Math.max(2, vh))); } catch (Throwable ignored) { }
        final Bitmap shot = b;
        final int from = camLens;
        switching = true;
        place();
        lensAsync(1 - from, new Runnable() { public void run() {
            if (mode != BOTH) return;
            if (shot != null) { still.setImageBitmap(shot); still.setVisibility(VISIBLE); stillLens = from; stillAt = SystemClock.elapsedRealtime(); }
            tex.setAlpha(0f);   // ~0,4 s đầu vẫn còn khung của ống kính cũ: che để không hiện nhầm bên
            place();
            ui.removeCallbacks(revealRun);
            ui.postDelayed(revealRun, SETTLE_MS);
        } });
    } };
    private final Runnable revealRun = new Runnable() { public void run() {
        switching = false;
        if (live) tex.setAlpha(1f);
        place();
    } };

    /** Xếp hình đúng tỉ lệ; "Cả hai": Trước bên trái, Sau bên phải (split-night). */
    private void place() {
        int W = video.getWidth(), H = video.getHeight();
        if (W <= 0 || H <= 0) return;
        boolean both = mode == BOTH;
        int topInset = recWarnBar.getVisibility() == VISIBLE ? Math.max(px(56), recWarnBar.getHeight()) : 0;
        int availH = Math.max(2, H - topInset);
        int gap = both ? px(14) : 0, cw = both ? (W - gap) / 2 : W;
        float k = Math.min(cw / (float) vw, availH / (float) vh);
        int w = Math.max(2, Math.round(vw * k)), h = Math.max(2, Math.round(vh * k));
        int y = topInset + (availH - h) / 2;
        int lens = camLens == 1 ? 1 : 0;
        int x = (both && lens == 1 ? cw + gap : 0) + (cw - w) / 2;
        int otherX = (both && lens == 0 ? cw + gap : 0) + (cw - w) / 2;

        box(tex, x, y, w, h);
        if (!live) tex.setAlpha(0f); else if (!both) tex.setAlpha(1f);

        // Chỗ cắm luồng live thứ 2 khi parallel == true
        if (both && parallel) {
            tex2.setVisibility(VISIBLE);
            box(tex2, otherX, y, w, h);
        } else {
            tex2.setVisibility(GONE);
        }

        // Viền khung đang chạy (pal.accent) & khung đứng (nét đứt) trong chế độ Cả hai
        if (both && live) {
            box(frameLiveBorder, x, y, w, h);
            frameLiveBorder.setBackground(strokeOnly(pal.accent, px(3), 18, false));
            frameLiveBorder.setVisibility(VISIBLE);
            box(frameStillBorder, otherX, y, w, h);
            frameStillBorder.setBackground(strokeOnly(parallel ? pal.accent : pal.outline, px(2), 18, !parallel));
            frameStillBorder.setVisibility(VISIBLE);
        } else {
            frameLiveBorder.setVisibility(GONE);
            frameStillBorder.setVisibility(GONE);
        }

        boolean showStill = both && !parallel && stillLens >= 0 && live;
        if (showStill) {
            int sx = (stillLens == 1 ? cw + gap : 0) + (cw - w) / 2;
            box(still, sx, y, w, h);
            still.setVisibility(VISIBLE);
            still.setAlpha(0.55f);
        } else {
            still.setVisibility(GONE);
        }

        // Đặt các nhãn trên khung đang chạy
        int pad = px(16);
        int remSec = swapRemainSec();
        if (live) {
            String curName = lens == 1 ? "Sau" : "Trước";
            String nxtName = lens == 1 ? "Trước" : "Sau";
            livePillBox.setVisibility(VISIBLE);
            setDotText(livePillTv, COL_ERR, "● ", curName + (tex.getAlpha() < 0.5f ? " · đang chuyển…" : " · trực tiếp"));
            placeAt(livePillBox, x + pad, y + pad, Gravity.TOP | Gravity.LEFT);

            if (both && !parallel) {
                nextPillTv.setVisibility(GONE);
                splitCycleBox.setVisibility(VISIBLE);
                splitCycleTv.setText("Luân phiên 5s · Đổi sau " + remSec + "s");
                int progW = Math.max(px(160), splitCycleBox.getWidth() - px(28));
                setBarRatio(splitProgFill, progW, 1f - Math.min(1f, Math.max(0f, remSec / 6f)));
                placeAtRight(splitCycleBox, W - (x + w - pad), y + pad, Gravity.TOP | Gravity.RIGHT);
            } else {
                splitCycleBox.setVisibility(GONE);
                if (both && parallel) {
                    nextPillTv.setVisibility(VISIBLE);
                    nextPillTv.setText("● Song song 2 luồng");
                    placeAtRight(nextPillTv, W - (x + w - pad), y + pad, Gravity.TOP | Gravity.RIGHT);
                } else {
                    nextPillTv.setVisibility(GONE);
                }
            }

            // Dưới-trái & dưới-phải của khung đang chạy
            updateBottomVideoPills(W, H, x, y, w, h, pad);
        } else {
            livePillBox.setVisibility(GONE);
            nextPillTv.setVisibility(GONE);
            splitCycleBox.setVisibility(GONE);
            botLeftTv.setVisibility(GONE);
            botRightTv.setVisibility(GONE);
        }

        // Đặt các nhãn trên khung ảnh đứng (still) hoặc khung chờ trong chế độ Cả hai
        if (both && live && !parallel) {
            int sx = showStill ? ((stillLens == 1 ? cw + gap : 0) + (cw - w) / 2) : otherX;
            int stLens = showStill ? stillLens : (1 - lens);
            String stName = stLens == 1 ? "Sau" : "Trước";
            long ageSec = showStill ? Math.max(1, (SystemClock.elapsedRealtime() - stillAt) / 1000) : 0;

            stillTopLeftBox.setVisibility(VISIBLE);
            stillTopLeftTv.setText(showStill ? ("⏸ " + stName + " · " + ageSec + " giây trước") : ("⏸ " + stName + " · chờ khung đầu"));
            placeAt(stillTopLeftBox, sx + pad, y + pad, Gravity.TOP | Gravity.LEFT);

            stillTopRightTv.setVisibility(VISIBLE);
            placeAtRight(stillTopRightTv, W - (sx + w - pad), y + pad, Gravity.TOP | Gravity.RIGHT);

            pauseCenterTv.setVisibility(VISIBLE);
            int ps = px(86);
            box(pauseCenterTv, sx + (w - ps) / 2, y + (h - ps) / 2, ps, ps);

            stillBotRightTv.setVisibility(VISIBLE);
            stillBotRightTv.setText("Khung cuối cam " + (stLens == 1 ? "sau" : "trước"));
            placeAtBottomRight(stillBotRightTv, W - (sx + w - pad), H - (y + h - pad));

            boolean showSwitch = switching || tex.getAlpha() < 0.5f;
            switchPillBox.setVisibility(showSwitch ? VISIBLE : GONE);
            if (showSwitch) placeAtBottomLeft(switchPillBox, sx + pad, H - (y + h - pad));
        } else {
            stillTopLeftBox.setVisibility(GONE);
            stillTopRightTv.setVisibility(GONE);
            pauseCenterTv.setVisibility(GONE);
            stillBotRightTv.setVisibility(GONE);
            switchPillBox.setVisibility(GONE);
        }
    }

    private void updateBottomVideoPills(int W, int H, int x, int y, int w, int h, int pad) {
        if (!live) return;
        StringBuilder bl = new StringBuilder();
        if (stateKnown) {
            if (stateRecording) {
                long sec = recStartedAt > 0 ? Math.max(0, (SystemClock.elapsedRealtime() - recStartedAt) / 1000) : 0;
                bl.append("Đang ghi ").append(fmtHms(sec));
            } else {
                bl.append("⛔ KHÔNG ghi");
            }
        }
        JSONObject wh = cb.whereNow();
        if (wh != null && wh.has("speed_kmh")) {
            int spd = (int) Math.round(wh.optDouble("speed_kmh", 0));
            if (bl.length() > 0) bl.append("  |  ");
            bl.append(spd).append(" km/h");
        }
        if (bl.length() > 0) {
            botLeftTv.setText(bl.toString());
            botLeftTv.setBackground(glass(stateKnown && !stateRecording ? COL_ERR : 0));
            botLeftTv.setVisibility(VISIBLE);
            placeAtBottomLeft(botLeftTv, x + pad, H - (y + h - pad));
        } else {
            botLeftTv.setVisibility(GONE);
        }

        botRightTv.setText(vw + "×" + vh + " · " + clockFmt.format(new Date()));
        botRightTv.setVisibility(VISIBLE);
        placeAtBottomRight(botRightTv, W - (x + w - pad), H - (y + h - pad));
    }

    private int swapRemainSec() {
        long rem = nextSwapAt - SystemClock.elapsedRealtime();
        if (rem <= 0) return 0;
        return (int) Math.min(5, Math.max(1, (rem + 999) / 1000));
    }

    private static void box(View v, int x, int y, int w, int h) {
        FrameLayout.LayoutParams p = (FrameLayout.LayoutParams) v.getLayoutParams();
        if (p.width != w || p.height != h || p.leftMargin != x || p.topMargin != y || p.gravity != (Gravity.TOP | Gravity.LEFT)) {
            p.width = w; p.height = h; p.leftMargin = x; p.topMargin = y; p.rightMargin = 0; p.bottomMargin = 0;
            p.gravity = Gravity.TOP | Gravity.LEFT;
            v.setLayoutParams(p);
        }
    }

    private static void placeAt(View v, int left, int top, int grav) {
        FrameLayout.LayoutParams p = (FrameLayout.LayoutParams) v.getLayoutParams();
        if (p.leftMargin != left || p.topMargin != top || p.gravity != grav) {
            p.leftMargin = left; p.topMargin = top; p.rightMargin = 0; p.bottomMargin = 0; p.gravity = grav;
            v.setLayoutParams(p);
        }
    }

    private static void placeAtRight(View v, int right, int top, int grav) {
        FrameLayout.LayoutParams p = (FrameLayout.LayoutParams) v.getLayoutParams();
        if (p.rightMargin != right || p.topMargin != top || p.gravity != grav) {
            p.leftMargin = 0; p.rightMargin = right; p.topMargin = top; p.bottomMargin = 0; p.gravity = grav;
            v.setLayoutParams(p);
        }
    }

    private static void placeAtBottomLeft(View v, int left, int bottom) {
        FrameLayout.LayoutParams p = (FrameLayout.LayoutParams) v.getLayoutParams();
        int g = Gravity.BOTTOM | Gravity.LEFT;
        if (p.leftMargin != left || p.bottomMargin != bottom || p.gravity != g) {
            p.leftMargin = left; p.rightMargin = 0; p.topMargin = 0; p.bottomMargin = bottom; p.gravity = g;
            v.setLayoutParams(p);
        }
    }

    private static void placeAtBottomRight(View v, int right, int bottom) {
        FrameLayout.LayoutParams p = (FrameLayout.LayoutParams) v.getLayoutParams();
        int g = Gravity.BOTTOM | Gravity.RIGHT;
        if (p.rightMargin != right || p.bottomMargin != bottom || p.gravity != g) {
            p.leftMargin = 0; p.rightMargin = right; p.topMargin = 0; p.bottomMargin = bottom; p.gravity = g;
            v.setLayoutParams(p);
        }
    }

    private static void setBarRatio(View bar, int fullW, float ratio) {
        ViewGroup.LayoutParams p = bar.getLayoutParams();
        int w = Math.max(2, Math.round(fullW * Math.max(0f, Math.min(1f, ratio))));
        if (p.width != w) { p.width = w; bar.setLayoutParams(p); }
    }

    // ---------------- chứng cứ 1 chạm & dò cam ----------------

    private void setEvMin(int mins) {
        evMin = mins;
        prefs.edit().putInt(P_EV_MIN, mins).apply();
        paintEvChoices();
        paintEv();
    }

    private void onEvidenceTap() {
        if (ev.saving()) ev.cancel();
        else ev.start(host, evMin, cb.whereNow());
    }

    private void onSnapTap() {
        cb.onSnapshot();
    }

    private void paintEvChoices() {
        for (int i = 0; i < 3; i++) {
            boolean on = EV_CHOICES[i] == evMin;
            String lbl = (on ? "✓ " : "") + EV_CHOICES[i] + "p";
            TextView[] pair = {evMinChip[i], splitEvMinChip[i]};
            for (TextView tv : pair) {
                tv.setText(lbl);
                tv.setBackground(round(on ? pal.accent : pal.btn, on ? pal.accent : pal.outline, 16));
                tv.setTextColor(on ? pal.onAccent : pal.text);
            }
        }
    }

    private void paintEv() {
        boolean saving = ev.saving();
        String t = ev.text();
        boolean offline = stepState[3] == 2;
        String main = saving ? "✕ DỪNG LƯU" : "🛡 LƯU CHỨNG CỨ";
        String sub = saving ? (t.length() > 0 ? t : "Đang lưu " + evMin + " phút…")
                : (offline ? ("Lưu trên box · " + evMin + " phút (không cần 4G)") : ("1 chạm · lưu " + evMin + " phút gần nhất"));
        String subShort = saving ? (t.length() > 0 ? t : "Đang lưu…") : (evMin + " phút gần nhất");
        evBtnTitle.setText(main);
        evBtnSub.setText(sub);
        splitEvBtnTitle.setText(main);
        splitEvBtnSub.setText(subShort);
        albumBar.setVisibility(ev.inAlbum() ? VISIBLE : GONE);

        if (!saving && t.length() > 0) {
            evBannerTv.setText(t);
            evBannerTv.setTextColor(ev.bad() ? 0xFFFFFFFF : pal.text);
            evBannerTv.setBackground(round(ev.bad() ? COL_EV : pal.card, ev.bad() ? COL_EV : pal.outline, 14));
            evBannerTv.setVisibility(VISIBLE);
        } else {
            evBannerTv.setVisibility(GONE);
        }
    }

    // ---------------- trạng thái ghi & đồng hồ 1 giây ----------------

    private final Runnable pollRun = new Runnable() { public void run() {
        if (!running) return;
        ui.postDelayed(this, 10000);
        ExecutorService ex = cmd;
        final Network n = wifi;
        final int g = gen;
        if (live && ex != null && n != null) ex.execute(new Runnable() { public void run() { if (ok(g)) readState(net(n), g); } });
    } };

    private final Runnable tickRun = new Runnable() { public void run() {
        if (!running) return;
        ui.postDelayed(this, 1000);
        albumBar.setVisibility(ev.inAlbum() ? VISIBLE : GONE);
        if (pairOverlayOpen) updatePairUi();
        if (live) {
            if (mode == BOTH && !parallel) {
                int rem = swapRemainSec();
                segBadgeTv[BOTH].setText("5s · " + rem + "s");
            }
            place();
        }
    } };

    private void readState(CamRtsp.Net net, final int g) {
        CamApi.State s;
        try { s = CamApi.state(net, host); } catch (Throwable e) { s = new CamApi.State(); }
        put("rec", s.known ? (s.recording ? 1 : 0) : -1);
        put("backcam", s.rearKnown ? (s.rearConnected ? 1 : 0) : -1);
        final CamApi.State st = s;
        ui.post(new Runnable() { public void run() {
            if (!ok(g) || (!st.known && !live)) return;
            stateKnown = st.known;
            stateRecording = st.recording;
            rearKnown = st.rearKnown;
            rearConnected = st.rearConnected;
            if (st.known && st.recording && recStartedAt == 0) recStartedAt = SystemClock.elapsedRealtime();
            if (!st.recording) recStartedAt = 0;
            refreshStatusChips();
            place();
        } });
    }

    // ---------------- báo cáo & giao diện ----------------

    private void put(String k, Object v) { synchronized (rep) { try { rep.put(k, v); } catch (Throwable ignored) { } } }

    /** Mỗi lần mở gửi 1 kết quả; có hình thì gửi thêm bản "ok". Không chứa tên Wi-Fi hay mật khẩu. */
    private void report(final String outcome) {
        final boolean good = "ok".equals(outcome);
        if (reported && !good) return;
        reported = true;
        final JSONObject o;
        synchronized (rep) { try { rep.put("outcome", outcome); o = new JSONObject(rep.toString()); } catch (Throwable t) { return; } }
        Log.i(TAG, "report " + o);
        ui.post(new Runnable() { public void run() { cb.onReport("camera_check", o); } });
    }

    private void resetSteps() {
        step(0, 0, "Wi-Fi của camera", "Đang tìm…");
        step(1, 0, "Camera trả lời", "Chờ Wi-Fi");
        step(2, 0, "Hình trực tiếp", "Chờ camera");
        step(3, 0, "Internet 4G trên box", "Đang kiểm tra…");
    }

    /** st: 0 đang chờ, 1 được, 2 hỏng. */
    private void step(final int i, final int st, final String name, final String detail) {
        ui.post(new Runnable() { public void run() {
            if (i < 0 || i >= 4) return;
            stepState[i] = st;
            stepName[i] = name;
            stepDetail[i] = detail;
            paintStepRow(i);
            paintStepsStrip();
            refreshStatusChips();
            paintEv();
            updatePairUi();
            updateErrorSummary();
        } });
    }

    private void paintStepRow(int i) {
        int st = stepState[i];
        errStepTitle[i].setText(stepName[i]);
        errStepDesc[i].setText(stepDetail[i]);
        String[] okTags = {"✓ Đã nối", "✓ Trả lời", "✓ Có hình", "✓ Có " + inetVia};
        String[] errTags = {"✕ Chưa nối", "✕ Lỗi cam", "✕ Chưa có", "✕ Mất 4G"};
        if (st == 1) {
            errStepRow[i].setBackground(round(alpha(COL_OK, pal.day ? 0x16 : 0x24), alpha(COL_OK, 0x7A), 16));
            errStepNum[i].setBackground(round(COL_OK, 0, 14));
            errStepNum[i].setTextColor(0xFFFFFFFF);
            errStepPill[i].setText(okTags[i]);
            errStepPill[i].setBackground(round(COL_OK, 0, 14));
            errStepPill[i].setTextColor(0xFFFFFFFF);
        } else if (st == 2) {
            errStepRow[i].setBackground(round(alpha(COL_ERR, pal.day ? 0x16 : 0x24), alpha(COL_ERR, 0x88), 16));
            errStepNum[i].setBackground(round(COL_ERR, 0, 14));
            errStepNum[i].setTextColor(0xFFFFFFFF);
            errStepPill[i].setText(errTags[i]);
            errStepPill[i].setBackground(round(COL_ERR, 0, 14));
            errStepPill[i].setTextColor(0xFFFFFFFF);
        } else {
            errStepRow[i].setBackground(round(pal.btn, pal.outline, 16));
            errStepNum[i].setBackground(round(pal.track, 0, 14));
            errStepNum[i].setTextColor(pal.text);
            errStepPill[i].setText("○ Chờ");
            errStepPill[i].setBackground(round(pal.card, pal.outline, 14));
            errStepPill[i].setTextColor(pal.muted);
        }
    }

    private void paintStepsStrip() {
        String[] shortNames = {"Wi-Fi", "Cam", "Hình", "4G"};
        SpannableStringBuilder sb = new SpannableStringBuilder();
        for (int i = 0; i < 4; i++) {
            if (i > 0) {
                int s0 = sb.length();
                sb.append("  →  ");
                sb.setSpan(new ForegroundColorSpan(pal.muted), s0, sb.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            }
            int st = stepState[i];
            int start = sb.length();
            sb.append(st == 1 ? "✓ " : st == 2 ? "✕ " : "… ").append(shortNames[i]);
            int col = st == 1 ? COL_OK : st == 2 ? COL_ERR : pal.muted;
            sb.setSpan(new ForegroundColorSpan(col), start, sb.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        }
        stepsStripTv.setText(sb);
    }

    private void refreshStatusChips() {
        // 0: Ghi hình
        if (stateKnown && stateRecording) {
            styleChip(0, "● Đang ghi", COL_OK, true);
            styleMiniChip(0, "● Đang ghi", recStartedAt > 0 ? fmtMmSs((SystemClock.elapsedRealtime() - recStartedAt) / 1000) : "Đang ghi", COL_OK);
        } else if (stateKnown) {
            styleChip(0, "⛔ KHÔNG ghi", COL_ERR, true);
            styleMiniChip(0, "⛔ KHÔNG ghi", "Kiểm tra", COL_ERR);
        } else {
            styleChip(0, "○ Chưa rõ", pal.muted, false);
            styleMiniChip(0, "○ Chưa rõ", "Ghi hình", pal.muted);
        }
        recWarnBar.setVisibility(live && stateKnown && !stateRecording ? VISIBLE : GONE);

        // 1: Cam sau
        boolean paired = CamApi.token != null;
        if (rearKnown && rearConnected) styleChip(1, "✓ Đã nối", COL_OK, true);
        else if (rearKnown) styleChip(1, "✕ Chưa nối", COL_ERR, true);
        else if (!paired) styleChip(1, "⚠ Chưa ghép", pal.amber, true);
        else styleChip(1, "○ Chưa rõ", pal.muted, false);

        // 2: Ghép đôi
        if (pairing) {
            styleChip(2, "… Đang ghép", pal.accent, true);
            styleMiniChip(1, "… Đang ghép", "90s", pal.accent);
        } else if (paired) {
            styleChip(2, "✓ Đã ghép", COL_OK, true);
            styleMiniChip(1, "✓ Đã ghép", rearKnown && rearConnected ? "2 cam" : "70mai", COL_OK);
        } else {
            styleChip(2, "⚠ Chưa ghép", pal.amber, true);
            styleMiniChip(1, "⚠ Chưa ghép", "Chạm ghép", pal.amber);
        }
        pairActionLabel.setText(pairing ? "Đang ghép…" : paired ? "Đã ghép" : "Ghép đôi");
        pairActionBox.setBackground(round(paired ? pal.card : alpha(pal.amber, pal.day ? 0x16 : 0x24), paired ? pal.outline : alpha(pal.amber, 0x99), 18));

        // 3: Mạng box (4G)
        if (stepState[3] == 1) {
            styleChip(3, "✓ Có " + inetVia, COL_OK, true);
            styleMiniChip(2, "✓ Có " + inetVia, "Box", COL_OK);
            stylePill(errNetBadge, "✓ Box còn " + inetVia, COL_OK);
            stylePill(pairNetBadge, "✓ " + inetVia + ": Hoạt động", COL_OK);
        } else if (stepState[3] == 2) {
            styleChip(3, "✕ Mất 4G", COL_ERR, true);
            styleMiniChip(2, "✕ Mất 4G", "Ngoại tuyến", COL_ERR);
            stylePill(errNetBadge, "✕ Mất 4G", COL_ERR);
            stylePill(pairNetBadge, "✕ Mất 4G", COL_ERR);
        } else {
            styleChip(3, "… Đang dò", pal.muted, false);
            styleMiniChip(2, "… Kiểm tra 4G", "Box", pal.muted);
            stylePill(errNetBadge, "… Kiểm tra 4G", pal.muted);
            stylePill(pairNetBadge, "… 4G: Đang dò", pal.muted);
        }

        // Badge camera trên đầu lớp phủ lỗi
        if (live) stylePill(errCamBadge, "✓ Đang phát hình", COL_OK);
        else stylePill(errCamBadge, "⚠ Chưa thấy camera", COL_ERR);
    }

    private void styleChip(int idx, String val, int col, boolean tinted) {
        chipValTv[idx].setText(val);
        chipValTv[idx].setTextColor(col);
        chipBox[idx].setBackground(tinted
                ? round(alpha(col, pal.day ? 0x18 : 0x24), alpha(col, 0x7A), 18)
                : round(pal.card, pal.outline, 18));
    }

    private void styleMiniChip(int idx, String val, String meta, int col) {
        miniChipVal[idx].setText(val);
        miniChipVal[idx].setTextColor(col);
        miniChipMeta[idx].setText(meta);
        miniChipBox[idx].setBackground(col == pal.muted
                ? round(pal.btn, pal.outline, 12)
                : round(alpha(col, pal.day ? 0x16 : 0x24), alpha(col, 0x72), 12));
    }

    private void updateErrorSummary() {
        if (live) {
            errBox.setBackground(round(alpha(COL_OK, pal.day ? 0x16 : 0x24), alpha(COL_OK, 0x7A), 20));
            errTitleTv.setText("Camera đang hoạt động");
            errDescTv.setText(camModelName + " · " + vw + "×" + vh + " · Chạm Quay lại để xem hình trực tiếp.");
            return;
        }
        errTitleTv.setText(lastMsg.length() > 0 ? lastMsg : "Đang tìm camera…");
        String hint = "Bật Wi-Fi trên thân cam 70mai rồi chạm nút bên dưới để nối lại.";
        boolean hasErr = false;
        for (int i = 0; i < 3; i++) {
            if (stepState[i] == 2 && stepDetail[i].length() > 0) { hint = stepDetail[i]; hasErr = true; break; }
        }
        errBox.setBackground(hasErr
                ? round(alpha(COL_ERR, pal.day ? 0x16 : 0x26), alpha(COL_ERR, 0x80), 20)
                : round(pal.card, pal.outline, 20));
        errDescTv.setText(hint);
    }

    private void updatePairUi() {
        boolean hasWifi = wifi != null || stepState[0] == 1;
        stylePill(pairWifiBadge, hasWifi ? "✓ Wi-Fi cam: Đã nối" : "✕ Wi-Fi cam: Chưa nối", hasWifi ? COL_OK : COL_ERR);

        long elapsed = pairStartedAt > 0 ? Math.max(0, SystemClock.elapsedRealtime() - pairStartedAt) : 0;
        long remainMs = pairing ? Math.max(0, PAIR_MS - elapsed) : 0;
        int remainSec = (int) ((remainMs + 999) / 1000);
        if (remainSec > 90) remainSec = 90;

        pairClockTv.setText(String.format(Locale.US, "%02d:%02d", remainSec / 60, remainSec % 60));
        pairSecTv.setText(remainSec + " / 90 giây");
        pairRing.setProgress(pairing ? remainMs / (float) PAIR_MS : 0f, pairing ? pal.accent : COL_ERR);

        // Bước 1
        pairStepCard[0].setBackground(round(alpha(hasWifi ? COL_OK : COL_ERR, pal.day ? 0x16 : 0x24), alpha(hasWifi ? COL_OK : COL_ERR, 0x7A), 16));
        pairStepTag[0].setText(hasWifi ? "✓ Bước 1 · Xong" : "✕ Bước 1 · Chưa nối");
        pairStepTag[0].setTextColor(hasWifi ? COL_OK : COL_ERR);

        // Bước 2
        if (pairing) {
            pairStepCard[1].setBackground(round(alpha(pal.accent, pal.day ? 0x18 : 0x28), alpha(pal.accent, 0xAA), 16));
            pairStepTag[1].setText("⏱ Bước 2 · Đang chờ");
            pairStepTag[1].setTextColor(pal.accent);
            pairStatusTv.setText("Đang chờ bấm nút trên thân cam…");
            pairHintTv.setText("Khi cam phát tiếng bíp, màn hình sẽ tự chuyển về Camera");
            pairRetryBtn.setAlpha(0.5f);
            pairRetryBtn.setEnabled(false);
        } else {
            pairStepCard[1].setBackground(round(alpha(COL_ERR, pal.day ? 0x16 : 0x24), alpha(COL_ERR, 0x80), 16));
            pairStepTag[1].setText("✕ Bước 2 · Chưa xong");
            pairStepTag[1].setTextColor(COL_ERR);
            pairStatusTv.setText(pairLastMsg.length() > 0 ? pairLastMsg : "Hết giờ chờ bấm nút trên cam");
            pairHintTv.setText("Bấm \"Bắt đầu lại 90s\" để gửi lại yêu cầu ghép đôi");
            pairRetryBtn.setAlpha(1f);
            pairRetryBtn.setEnabled(true);
        }

        // Bước 3
        pairStepCard[2].setBackground(round(pal.btn, pal.outline, 16));
        pairStepTag[2].setText("○ Bước 3 · Tự động");
        pairStepTag[2].setTextColor(pal.muted);
    }

    private void toggleDiag() {
        diagForced = !diagForced;
        updateErrorSummary();
        updateOverlays();
    }

    private void updateOverlays() {
        pairOverlay.setVisibility(pairOverlayOpen ? VISIBLE : GONE);
        errorOverlay.setVisibility(!pairOverlayOpen && (!live || diagForced) ? VISIBLE : GONE);
        updateErrorSummary();
    }

    private void message(final String s) {
        ui.post(new Runnable() { public void run() {
            lastMsg = s;
            if (s.length() > 0 && !live) {   // mất tín hiệu: KHÔNG để hình cũ hay "đang ghi" cũ trên màn, dễ tưởng là trực tiếp
                ui.removeCallbacks(swapRun); ui.removeCallbacks(revealRun);
                switching = false;
                tex.setAlpha(0f); still.setVisibility(GONE); stillLens = -1;
                stateKnown = false; stateRecording = false; recStartedAt = 0;
                refreshStatusChips();
                place();
            }
            updateOverlays();
        } });
    }

    private void flash(final String s) {
        flashTv.setBackground(round(0xEB080D17, alpha(pal.accent, 0xAA), 18));
        flashTv.setText(s);
        flashTv.setVisibility(VISIBLE);
        ui.postDelayed(new Runnable() { public void run() { if (s.contentEquals(flashTv.getText())) flashTv.setVisibility(GONE); } }, 6000);
    }

    private void flashRed(final String s) {
        final String msg = "⚠ " + s;
        flashTv.setBackground(round(COL_ERR, 0xFFFFFFFF, 18));
        flashTv.setText(msg);
        flashTv.setVisibility(VISIBLE);
        ui.postDelayed(new Runnable() { public void run() { if (msg.contentEquals(flashTv.getText())) flashTv.setVisibility(GONE); } }, 10000);
    }

    private void paintSeg() {
        boolean paired = CamApi.token != null;
        for (int i = 0; i < 3; i++) {
            boolean on = i == mode;
            segRow[i].setBackground(round(on ? pal.accent : 0x00000000, on ? pal.accent : 0, 16));
            segMainTv[i].setTextColor(on ? pal.onAccent : pal.text);
            if (i == REAR && !paired) {
                segSubTv[i].setText("🔒 Chạm để ghép đôi");
                segSubTv[i].setTextColor(on ? pal.onAccent : pal.amber);
                segSubTv[i].setVisibility(VISIBLE);
            } else if (i == BOTH && !paired) {
                segSubTv[i].setText("🔒 Cần ghép cam sau");
                segSubTv[i].setTextColor(on ? pal.onAccent : pal.muted);
                segSubTv[i].setVisibility(VISIBLE);
            } else {
                segSubTv[i].setVisibility(GONE);
            }
            if (i == BOTH) {
                segBadgeTv[i].setVisibility(VISIBLE);
                segBadgeTv[i].setText(on && live ? ("5s · " + swapRemainSec() + "s") : "5s");
                segBadgeTv[i].setBackground(round(on ? alpha(pal.onAccent, 0x26) : pal.btn, 0, 12));
                segBadgeTv[i].setTextColor(on ? pal.onAccent : pal.muted);
            }

            splitSeg[i].setBackground(round(on ? pal.accent : 0x00000000, on ? pal.accent : 0, 14));
            splitSeg[i].setTextColor(on ? pal.onAccent : pal.text);
        }
    }

    // ---------------- tiện ích hiển thị & vẽ nhẹ ----------------

    private static final String CLOSED = "cổng xem hình của cam đang đóng";
    private static String human(Throwable e) {
        String m = String.valueOf(e);
        if (m.contains("ECONNREFUSED") || m.contains("refused")) return CLOSED;
        if (e instanceof java.net.SocketTimeoutException || m.contains("ETIMEDOUT") || m.contains("EHOSTUNREACH")) return "cam không gửi hình";
        if (e instanceof CamRtsp.RtspException) return "cam từ chối, mã " + ((CamRtsp.RtspException) e).code;
        return short_(e);
    }

    private static String short_(Throwable e) {
        String s = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
        return s.length() > 90 ? s.substring(0, 90) : s;
    }
    private static void nap(long ms) { try { Thread.sleep(ms); } catch (InterruptedException ignored) { } }

    private static String fmtHms(long sec) {
        return String.format(Locale.US, "%02d:%02d:%02d", sec / 3600, (sec % 3600) / 60, sec % 60);
    }
    private static String fmtMmSs(long sec) {
        return String.format(Locale.US, "%02d:%02d", sec / 60, sec % 60);
    }

    /** Quy đổi px thiết kế 1920×720 sang px thật theo kích thước màn hình (không lệ thuộc DPI). */
    private int px(int designPx) {
        if (designPx == 0) return 0;
        int v = Math.round(designPx * scale);
        return v == 0 ? (designPx > 0 ? 1 : -1) : v;
    }

    /** Quy đổi cỡ chữ px thiết kế sang sp cho TypedValue.COMPLEX_UNIT_SP. */
    private float sp(float designPx) {
        float sd = getResources().getDisplayMetrics().scaledDensity;
        if (sd <= 0f) sd = 1f;
        return (designPx * scale) / sd;
    }

    private static int alpha(int color, int a) { return (color & 0x00FFFFFF) | ((a & 0xFF) << 24); }

    private GradientDrawable round(int fill, int stroke, int radiusDesignPx) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(fill);
        d.setCornerRadius(px(radiusDesignPx));
        if (stroke != 0) d.setStroke(Math.max(2, px(2)), stroke);
        return d;
    }

    private GradientDrawable strokeOnly(int stroke, int widthPx, int radiusDesignPx, boolean dashed) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(0x00000000);
        d.setCornerRadius(px(radiusDesignPx));
        if (dashed) d.setStroke(widthPx, stroke, px(12), px(8));
        else d.setStroke(widthPx, stroke);
        return d;
    }

    private GradientDrawable glass(int stroke) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(0xC2080D17);
        d.setCornerRadius(px(14));
        d.setStroke(Math.max(2, px(2)), stroke != 0 ? stroke : 0x33FFFFFF);
        return d;
    }

    private GradientDrawable circle(int fill, int stroke) {
        GradientDrawable d = new GradientDrawable();
        d.setShape(GradientDrawable.OVAL);
        d.setColor(fill);
        if (stroke != 0) d.setStroke(Math.max(2, px(2)), stroke);
        return d;
    }

    private TextView text(String s, float designPx, int color, boolean b) {
        TextView t = new TextView(getContext());
        t.setText(s); t.setTextColor(color); t.setTypeface(b ? bold : regular);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp(designPx));
        return t;
    }

    private TextView bigBtn(String s, float designPx) {
        TextView t = text(s, designPx, pal.text, true);
        t.setGravity(Gravity.CENTER); t.setSingleLine(true);
        t.setMinWidth(px(88)); t.setMinHeight(px(88));
        t.setPadding(px(20), px(10), px(20), px(10));
        t.setBackground(round(pal.btn, pal.outline, 18));
        return t;
    }

    private TextView accentBtn(String s, float designPx) {
        TextView t = text(s, designPx, pal.onAccent, true);
        t.setGravity(Gravity.CENTER); t.setSingleLine(true);
        t.setMinWidth(px(88)); t.setMinHeight(px(88));
        t.setPadding(px(20), px(10), px(20), px(10));
        t.setBackground(round(pal.accent, pal.accent, 18));
        return t;
    }

    private TextView pill(String s, float designPx, int col) {
        TextView t = text(s, designPx, col, true);
        t.setGravity(Gravity.CENTER); t.setSingleLine(true);
        t.setPadding(px(18), px(8), px(18), px(8));
        stylePill(t, s, col);
        return t;
    }

    private void stylePill(TextView t, String s, int col) {
        t.setText(s);
        t.setTextColor(col);
        t.setBackground(col == pal.muted
                ? round(pal.card, pal.outline, 16)
                : round(alpha(col, pal.day ? 0x16 : 0x24), alpha(col, 0x7A), 16));
    }

    private LinearLayout actionTile(String icon, String label, OnClickListener click) {
        LinearLayout box = new LinearLayout(getContext());
        box.setOrientation(VERTICAL);
        box.setGravity(Gravity.CENTER);
        box.setMinimumHeight(px(108));
        box.setPadding(px(12), px(12), px(12), px(12));
        box.setBackground(round(pal.card, pal.outline, 18));
        TextView ic = text(icon, 30, pal.text, false);
        ic.setGravity(Gravity.CENTER);
        TextView lb = text(label, 28, pal.text, true);
        lb.setGravity(Gravity.CENTER);
        lb.setSingleLine(true);
        box.addView(ic, new LayoutParams(-2, -2));
        LayoutParams ll = new LayoutParams(-1, -2); ll.topMargin = px(6);
        box.addView(lb, ll);
        box.setOnClickListener(click);
        return box;
    }

    private LinearLayout compactTile(String icon, String label, OnClickListener click) {
        LinearLayout box = new LinearLayout(getContext());
        box.setOrientation(VERTICAL);
        box.setGravity(Gravity.CENTER);
        box.setMinimumHeight(px(96));
        box.setPadding(px(8), px(10), px(8), px(10));
        box.setBackground(round(pal.card, pal.outline, 16));
        TextView ic = text(icon, 28, pal.text, false);
        ic.setGravity(Gravity.CENTER);
        TextView lb = text(label, 22, pal.text, true);
        lb.setGravity(Gravity.CENTER);
        lb.setSingleLine(true);
        box.addView(ic, new LayoutParams(-2, -2));
        LayoutParams ll = new LayoutParams(-1, -2); ll.topMargin = px(6);
        box.addView(lb, ll);
        box.setOnClickListener(click);
        return box;
    }

    private static void setDotText(TextView tv, int dotColor, String dot, String rest) {
        SpannableStringBuilder sb = new SpannableStringBuilder(dot).append(rest);
        sb.setSpan(new ForegroundColorSpan(dotColor), 0, dot.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        tv.setText(sb);
    }

    /** Vòng tròn đếm ngược 90 giây cho lớp phủ Ghép đôi. */
    private final class RingView extends View {
        private final Paint trackP = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint arcP = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF oval = new RectF();
        private float progress = 1f;

        RingView(Context c) {
            super(c);
            float sw = px(18);
            trackP.setStyle(Paint.Style.STROKE); trackP.setStrokeWidth(sw); trackP.setColor(pal.track);
            arcP.setStyle(Paint.Style.STROKE); arcP.setStrokeWidth(sw); arcP.setStrokeCap(Paint.Cap.ROUND); arcP.setColor(pal.accent);
        }

        void setProgress(float p, int color) {
            progress = Math.max(0f, Math.min(1f, p));
            arcP.setColor(color);
            invalidate();
        }

        @Override protected void onDraw(Canvas cv) {
            float m = px(14);
            oval.set(m, m, getWidth() - m, getHeight() - m);
            cv.drawOval(oval, trackP);
            if (progress > 0.005f) cv.drawArc(oval, -90f, 360f * progress, false, arcP);
        }
    }

    /** Sơ đồ tối giản thân cam 70mai A500S chỉ đúng nút xác nhận cạnh dưới (pair-night). */
    private final class CamDiagramView extends View {
        private final Paint strokeP = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint fillP = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint txtP = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF r = new RectF();
        private final Path arrow = new Path();

        CamDiagramView(Context c) {
            super(c);
            strokeP.setStyle(Paint.Style.STROKE);
            fillP.setStyle(Paint.Style.FILL);
        }

        @Override protected void onDraw(Canvas cv) {
            int W = getWidth(), H = getHeight();
            if (W <= 0 || H <= 0) return;
            // Nền khung sơ đồ
            fillP.setColor(pal.btn);
            strokeP.setColor(pal.outline); strokeP.setStrokeWidth(px(2));
            r.set(px(2), px(2), W - px(2), H - px(2));
            cv.drawRoundRect(r, px(18), px(18), fillP);
            cv.drawRoundRect(r, px(18), px(18), strokeP);

            // Thân cam bên trái
            float bodyW = Math.min(W * 0.38f, px(340));
            float bodyH = Math.min(H * 0.62f, px(200));
            float bx = W * 0.08f, by = (H - bodyH) * 0.52f;

            // Chân đế phía trên thân cam
            fillP.setColor(pal.track);
            r.set(bx + bodyW * 0.25f, by - px(26), bx + bodyW * 0.75f, by + px(4));
            cv.drawRoundRect(r, px(8), px(8), fillP);

            // Thân máy
            fillP.setColor(pal.card);
            strokeP.setColor(pal.muted); strokeP.setStrokeWidth(px(3));
            r.set(bx, by, bx + bodyW, by + bodyH);
            cv.drawRoundRect(r, px(24), px(24), fillP);
            cv.drawRoundRect(r, px(24), px(24), strokeP);

            // Màn hình nhỏ bên trái trên thân cam
            fillP.setColor(pal.day ? 0xFF151E2E : 0xFF0A0F19);
            r.set(bx + px(22), by + px(24), bx + bodyW * 0.62f, by + bodyH - px(46));
            cv.drawRoundRect(r, px(12), px(12), fillP);
            txtP.setTypeface(bold); txtP.setTextAlign(Paint.Align.CENTER);
            txtP.setColor(pal.accent); txtP.setTextSize(px(24));
            cv.drawText("✓", r.centerX(), r.centerY() - px(4), txtP);
            txtP.setColor(0xFFFFFFFF); txtP.setTextSize(px(16));
            cv.drawText("Cho phép ghép đôi?", r.centerX(), r.bottom - px(16), txtP);

            // Ống kính bên phải thân cam
            float lx = bx + bodyW * 0.80f, ly = by + bodyH * 0.42f;
            strokeP.setColor(pal.muted); strokeP.setStrokeWidth(px(3));
            cv.drawCircle(lx, ly, px(28), strokeP);
            cv.drawCircle(lx, ly, px(14), strokeP);

            // 4 nút nhỏ cạnh dưới + nút xác nhận nổi bật bằng pal.accent
            float btnY = by + bodyH - px(16);
            fillP.setColor(pal.muted);
            for (int i = 0; i < 4; i++) {
                float sx = bx + px(28) + i * px(44);
                r.set(sx, btnY - px(5), sx + px(30), btnY + px(5));
                cv.drawRoundRect(r, px(5), px(5), fillP);
            }
            float okX = bx + bodyW * 0.78f;
            fillP.setColor(alpha(pal.accent, 0x38));
            cv.drawCircle(okX, btnY, px(36), fillP);
            fillP.setColor(pal.accent);
            r.set(okX - px(24), btnY - px(12), okX + px(24), btnY + px(12));
            cv.drawRoundRect(r, px(12), px(12), fillP);
            strokeP.setColor(0xFFFFFFFF); strokeP.setStrokeWidth(px(3));
            cv.drawRoundRect(r, px(12), px(12), strokeP);

            // Hộp chú thích bên phải + đường nối mũi tên
            float boxL = bx + bodyW + px(68);
            float boxR = W - W * 0.06f;
            float boxT = by + px(16), boxB = by + bodyH - px(16);
            fillP.setColor(alpha(pal.accent, pal.day ? 0x14 : 0x1F));
            strokeP.setColor(pal.accent); strokeP.setStrokeWidth(px(3));
            r.set(boxL, boxT, boxR, boxB);
            cv.drawRoundRect(r, px(18), px(18), fillP);
            cv.drawRoundRect(r, px(18), px(18), strokeP);

            arrow.reset();
            arrow.moveTo(boxL, r.centerY());
            arrow.lineTo(boxL - px(26), r.centerY());
            arrow.lineTo(boxL - px(26), btnY);
            arrow.lineTo(okX + px(36), btnY);
            strokeP.setColor(pal.accent); strokeP.setStrokeWidth(px(4));
            cv.drawPath(arrow, strokeP);
            arrow.reset();
            arrow.moveTo(okX + px(34), btnY);
            arrow.lineTo(okX + px(48), btnY - px(8));
            arrow.lineTo(okX + px(48), btnY + px(8));
            arrow.close();
            fillP.setColor(pal.accent);
            cv.drawPath(arrow, fillP);

            txtP.setTextAlign(Paint.Align.LEFT);
            txtP.setTypeface(bold);
            txtP.setColor(pal.accent); txtP.setTextSize(px(20));
            cv.drawText("VỊ TRÍ NÚT XÁC NHẬN", boxL + px(22), boxT + px(42), txtP);
            txtP.setColor(pal.text); txtP.setTextSize(px(28));
            cv.drawText("Bấm 1 lần trên cam", boxL + px(22), boxT + px(82), txtP);
            txtP.setTypeface(regular);
            txtP.setColor(pal.muted); txtP.setTextSize(px(20));
            cv.drawText("Nút nguồn cạnh dưới thân cam", boxL + px(22), boxT + px(116), txtP);
        }
    }
}

package com.lamslab.launcher;

import android.content.Context;
import android.content.res.Resources;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Outline;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.SweepGradient;
import android.graphics.Typeface;
import android.os.SystemClock;
import android.view.View;
import android.view.ViewOutlineProvider;

import java.util.Random;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Widget hiệu ứng nhạc Canvas 2D cho Lams Lab Launcher.
 * 16 hiệu ứng neon rực trên nền hình minh hoạ sống (fx_bg_1..24, luôn tối ngày & đêm):
 *   1 Tai mèo neon · 2 Vòng phổ cầu vồng · 3 Nhật thực · 4 Đĩa than neon
 *   5 Cánh sóng · 6 Cột EQ neon · 7 Pháo hoa · 8 Đèn sân khấu
 *   9 Tia laser · 10 Loa rung · 11 Confetti · 12 Sàn nhảy synthwave
 *   13 Vòng sóng âm · 14 Cực quang · 15 Trái tim · 16 Thiên hà
 *   -1 Tắt hiệu ứng (sóng cột tĩnh nhẹ).
 *
 * Bảo vệ vùng mặt: nửa phải (x > 45%, y 5–80%) chỉ ánh sáng loang alpha ≤ 25% và hạt lác đác.
 * Không ảnh bìa, không tên bài, không giờ. Zero-allocation trong onDraw, không BlurMaskFilter,
 * ≤ 30 fps, ≤ 60 hạt, gom drawLines, giữ tối đa 2 bitmap nền lúc chuyển mờ 500 ms.
 */
public class MusicFxView extends View {
    private static final int BINS = 28;
    private static final int RING_72 = 72;
    private static final int RING_120 = 120;
    private static final int VINYL_RAYS = 64;
    private static final int EQ_BARS = 24;
    private static final int WING_PTS = 20;
    private static final int AURORA_PTS = 28;
    private static final int PART_MAX = 56;       // ≤ 60 hạt cho mọi chế độ
    private static final int FW_BURST_SZ = 20;    // 3 cụm × 20 = 60 ≤ 60
    private static final int FW_MAX = 60;
    private static final int SONIC_MAX = 6;
    private static final int GALAXY_MAX = 60;     // ≤ 60 hạt
    private static final int SKY_STARS = 28;
    private static final int CITY_BLDGS = 22;
    private static final int LASER_COUNT = 14;
    private static final float RADIUS_PX = 22f;

    // Bảng màu neon rực cố định theo chuẩn ảnh mẫu
    private static final int[] PAL_CAT = {0xFF00F5FF, 0xFF8C52FF, 0xFFFF2EDB, 0xFF38CFFF};
    private static final int[] PAL_RAINBOW = {0xFF2176FF, 0xFF00F0D4, 0xFF38FF72, 0xFFFFE600, 0xFFFF42B8, 0xFF8E44FF};
    private static final int[] PAL_ECLIPSE = {0xFFFF2233, 0xFFFF7A00, 0xFFFFE600, 0xFF38FF72};
    private static final int[] PAL_FESTIVAL = {0xFF00F5FF, 0xFFFF2EDB, 0xFFFFE600, 0xFF38FF72, 0xFFFF6A00, 0xFF9B4DFF};
    private static final int[] PAL_HEART = {0xFFFF2A85, 0xFFFF2EDB, 0xFFFF5E7E, 0xFF00F5FF};
    private static final int[] PAL_STAGE = {0xFF00F2FF, 0xFFFF2EDB, 0xFF8C52FF, 0xFFFFD43B};
    private static final int[] PAL_SONIC = {0xFF00F5FF, 0xFF2979FF, 0xFF9B4DFF, 0xFFFF2EDB};
    private static final int[] WING_COLS = {0xFF00F5FF, 0xFF9B4DFF, 0xFFFF2EDB};
    private static final float[] WING_H_SCALE = {1.0f, 0.72f, 0.46f};
    private static final float[] WING_PHASE = {0f, 1.35f, 2.65f};
    private static final int[] EQ_CAP_COLS = {0xFF00F5FF, 0xFF38FF72, 0xFF9B4DFF, 0xFFFF2EDB};
    private static final float[] STAGE_ANCHORS_BG = {0.09f, 0.24f, 0.39f, 0.84f};
    private static final float[] STAGE_ANCHORS_FULL = {0.14f, 0.38f, 0.62f, 0.86f};
    private static final float[] STAGE_ANGLES_BG = {14f, 2f, -12f, 18f};
    private static final float[] STAGE_ANGLES_FULL = {22f, 8f, -8f, -22f};
    private static final float[] STAGE_SWEEP_BG = {16f, 18f, 14f, 16f};
    private static final float[] STAGE_SWEEP_FULL = {22f, 24f, 24f, 22f};
    private static final float[] SYNTH_SLICE_FRACS = {0.14f, 0.34f, 0.52f, 0.68f, 0.82f};
    private static final float[] SYNTH_SLICE_H = {2.4f, 3.6f, 4.8f, 6.2f, 7.6f};
    private static final int[] AURORA_COLS = {0xFF00FFA3, 0xFF00E5FF, 0xFFFF3EC9};
    private static final float[] AURORA_Y_FRACS = {0.50f, 0.36f, 0.24f};
    private static final float[] AURORA_PHASES = {0f, 1.9f, 3.7f};
    private static final int[] GALAXY_ARM_COLS = {0xFF00F5FF, 0xFFFF2EDB, 0xFF9B4DFF};

    // Vị trí nổ pháo hoa khi có nền hình minh hoạ (trời nửa trái & mép trên sát nóc, dàn đều cho 2–3 chùm chồng nhau)
    private static final float[] FW_LEFT_X = {0.14f, 0.30f, 0.21f, 0.37f, 0.58f, 0.78f};
    private static final float[] FW_LEFT_Y = {0.24f, 0.19f, 0.41f, 0.31f, 0.08f, 0.09f};
    // Vị trí nổ pháo hoa khi không có ảnh (cả trời đêm thành phố)
    private static final float[] FW_FULL_X = {0.22f, 0.48f, 0.76f, 0.34f, 0.64f, 0.50f};
    private static final float[] FW_FULL_Y = {0.28f, 0.22f, 0.30f, 0.40f, 0.34f, 0.26f};

    private static final ExecutorService SCENE_BG_EXEC = Executors.newSingleThreadExecutor(new ThreadFactory() {
        @Override
        public Thread newThread(Runnable r) {
            Thread t = new Thread(r, "MusicFxBgDecode");
            t.setDaemon(true);
            return t;
        }
    });

    // Trạng thái cấu hình
    private int mode = MusicFxLogic.MODE_NEON_CAT_EARS;
    private int accent = 0xFF00F5FF;
    private int amber = 0xFFF5A524;
    private boolean isNight = true;
    private boolean playing = false;
    private float speedKmh = 0f;
    private String safetyBadgeText = null;
    private final Random modeRng = new Random();

    // Nguồn phổ âm thật (AudioTap -> UI, zero-allocation)
    private final Object audioLock = new Object();
    private final float[] stagingLevels = new float[BINS];
    private float stagingBassEnergy = 0f;
    private float stagingTotalEnergy = 0f;
    private float stagingPendingOnset = 0f;
    private boolean stagingHasSignal = false;
    private boolean stagingHasAudioApi = false;
    private long stagingUpdatedMs = 0L;

    private final float[] extLevels = new float[BINS];
    private boolean hasExtLevels = false;
    private boolean hasAudioApi = false;
    private long extZeroSinceMs = 0L;
    private float liveBassEnergy = 0f;
    private float liveTotalEnergy = 0f;
    private float liveOnsetThisFrame = 0f;
    private float smoothTotalEnergy = 0f;
    private float smoothBass = 0f;
    private float motionScale = 0.18f;

    private final float[] curLevels = new float[BINS];
    private final float[] peakHold = new float[BINS];
    private final float[] idleSeed = new float[BINS];

    private final MusicFxLogic.BeatTracker beatTracker = new MusicFxLogic.BeatTracker();
    private boolean beatTriggeredThisFrame = false;
    private int beatSeq = 0;

    // Bảng lượng giác & hình học dựng sẵn (0 tính sin/cos lặp trong onDraw)
    private final float[] cos72 = new float[RING_72];
    private final float[] sin72 = new float[RING_72];
    private final float[] cos120 = new float[RING_120];
    private final float[] sin120 = new float[RING_120];
    private final int[] rayBucket120 = new int[RING_120];
    private final float[] rayScale120 = new float[RING_120];
    private final float[] heartBaseX = new float[RING_72];
    private final float[] heartBaseY = new float[RING_72];
    private final float[] heartNormX = new float[RING_72];
    private final float[] heartNormY = new float[RING_72];

    // Bộ đệm vẽ gom drawLines & đường cong kín
    private final float[] ringRaw = new float[RING_120];
    private final float[] ringVal = new float[RING_120];
    private final float[] ptX = new float[RING_72];
    private final float[] ptY = new float[RING_72];
    private final float[] linesAll = new float[RING_120 * 4];
    private final float[] linesThin = new float[RING_120 * 4];
    private final float[] linesMed = new float[RING_120 * 4];
    private final float[] linesThick = new float[RING_120 * 4];

    // Pool hạt dùng chung cho FX 1/2/3/4/15 (≤ 56 hạt)
    private final float[] npX = new float[PART_MAX];
    private final float[] npY = new float[PART_MAX];
    private final float[] npVx = new float[PART_MAX];
    private final float[] npVy = new float[PART_MAX];
    private final float[] npSz = new float[PART_MAX];
    private final float[] npAng = new float[PART_MAX];
    private final float[] npSpin = new float[PART_MAX];
    private final float[] npLife = new float[PART_MAX];
    private final float[] npMaxLife = new float[PART_MAX];
    private final int[] npCol = new int[PART_MAX];
    private int npCursor = 0;
    private int npOwnerMode = -1;
    private boolean neonParticlesAlive = false;

    // Pool pháo hoa FX 7 (54 tia = 3 cụm × 18)
    private final float[] fwX = new float[FW_MAX];
    private final float[] fwY = new float[FW_MAX];
    private final float[] fwPx = new float[FW_MAX];
    private final float[] fwPy = new float[FW_MAX];
    private final float[] fwVx = new float[FW_MAX];
    private final float[] fwVy = new float[FW_MAX];
    private final float[] fwLife = new float[FW_MAX];
    private final float[] fwMaxLife = new float[FW_MAX];
    private final int[] fwCol = new int[FW_MAX];
    private final float[] fwOriginX = new float[3];
    private final float[] fwOriginY = new float[3];
    private final float[] fwOriginFlash = new float[3];
    private final int[] fwOriginCol = new int[3];
    private int fwBurstCursor = 0;
    private boolean fwAlive = false;

    // Pool Confetti FX 11 (56 mảnh)
    private final float[] cfX = new float[PART_MAX];
    private final float[] cfY = new float[PART_MAX];
    private final float[] cfVx = new float[PART_MAX];
    private final float[] cfVy = new float[PART_MAX];
    private final float[] cfAng = new float[PART_MAX];
    private final float[] cfSpin = new float[PART_MAX];
    private final float[] cfW = new float[PART_MAX];
    private final float[] cfH = new float[PART_MAX];
    private final float[] cfLife = new float[PART_MAX];
    private final int[] cfCol = new int[PART_MAX];
    private int cfCursor = 0;
    private boolean cfAlive = false;

    // Pool Vòng sóng âm FX 13 & Loa rung FX 10
    private final float[] sonicProg = new float[SONIC_MAX];
    private final float[] sonicAmp = new float[SONIC_MAX];
    private final int[] sonicCol = new int[SONIC_MAX];
    private int sonicCursor = 0;
    private boolean sonicAlive = false;

    // Pool Thiên hà FX 16 (56 sao xoắn ốc)
    private final float[] galDist = new float[GALAXY_MAX];
    private final float[] galScatter = new float[GALAXY_MAX];
    private final float[] galSz = new float[GALAXY_MAX];
    private final float[] galPhase = new float[GALAXY_MAX];
    private final int[] galArm = new int[GALAXY_MAX];

    // Sao nền tĩnh lấp lánh nhẹ trên trời đêm (cho Pháo hoa / Cực quang / Thiên hà)
    private final float[] skyStarX = new float[SKY_STARS];
    private final float[] skyStarY = new float[SKY_STARS];
    private final float[] skyStarPhase = new float[SKY_STARS];
    private final float[] skyStarR = new float[SKY_STARS];

    // Cột EQ bounce & đỉnh (FX 6)
    private final float[] eqLevel = new float[EQ_BARS];
    private final float[] eqPeak = new float[EQ_BARS];

    // Sàn nhảy Synthwave FX 12
    private float gridScroll = 0f;

    // Thành phố neon vẽ tay dự phòng khi chưa có ảnh fx_bg_1..24
    private final float[] cityX = new float[CITY_BLDGS];
    private final float[] cityW = new float[CITY_BLDGS];
    private final float[] cityH = new float[CITY_BLDGS];
    private final int[] citySeed = new int[CITY_BLDGS];

    // Trình nạp nền hình minh hoạ fx_bg_1..24 (tối đa 2 bitmap RGB_565 lúc chuyển mờ 500 ms)
    private final int[] sceneBgResIds = new int[MusicFxLogic.MAX_SCENE_BGS];
    private int sceneBgAvailCount = 0;
    private final MusicFxLogic.BgShuffleBag bgShuffleBag = new MusicFxLogic.BgShuffleBag();
    private int sceneBgIndex = 0;
    private int sceneBgLoadedResId = 0;
    private int sceneBgLoadedW = 0;
    private int sceneBgLoadedH = 0;
    private Bitmap sceneBgBmp = null;
    private Bitmap prevSceneBgBmp = null;
    private final Rect sceneBgSrcRect = new Rect();
    private final Rect prevSceneBgSrcRect = new Rect();
    private final RectF bgDrawRect = new RectF();
    private long bgFadeStartMs = 0L;
    private boolean bgFading = false;
    private long lastBgChangeMs = 0L;
    private final AtomicInteger sceneBgGen = new AtomicInteger(0);
    private boolean viewAttached = false;

    // Nền sống: nhún bass (1.00..1.025, neo đáy), trôi ngang chậm (≤8 px), viền ánh neon theo beat
    private float bgScale = 1.0f;
    private float bgDriftSec = 0f;
    private float bgDriftPx = 0f;

    // Biến tích luỹ chuyển động
    private long lastDrawMs = 0L;
    private float animTimeSec = 0f;
    private float motionRotSec = 0f;
    private float playEnergy = 0f;
    private float vinylAngleDeg = 0f;
    private float vinylVelDeg = 0f;
    private long trackChangedAtMs = 0L;

    // Paint, Path, RectF dựng sẵn (0 allocation trong onDraw)
    private final Paint fillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint strokePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint bitmapPaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final Paint badgeBgPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint badgeTextPaint = new Paint(Paint.ANTI_ALIAS_FLAG);

    private final Path roundClipPath = new Path();
    private final Path outerPath = new Path();
    private final Path auxPath1 = new Path();
    private final Path auxPath2 = new Path();
    private final Path auxPath3 = new Path();
    private final Path triPath = new Path();

    private final RectF fullRect = new RectF();
    private final RectF tmpRect = new RectF();
    private final RectF badgeRect = new RectF();

    // Shaders dựng sẵn trong rebuildShaders()
    private Shader catSweepShader;
    private Shader rainbowSweepShader;
    private Shader eclipseSweepShader;
    private Shader vinylSweepShader;
    private Shader heartSweepShader;
    private Shader speakerConeShader;
    private Shader citySkyShader;
    private Shader cityHorizonShader;
    private Shader leftScrimShader;
    private Shader bottomScrimShader;
    private Shader synthFloorShader;
    private Shader synthSunShader;
    private final Shader[] wingShaders = new Shader[3];
    private final Shader[] eqBarShaders = new Shader[4];
    private final Shader[] eqRefShaders = new Shader[4];
    private final Shader[] stageBeamLeftShaders = new Shader[4];
    private final Shader[] stageBeamRightShaders = new Shader[4];
    private final Shader[] auroraShaders = new Shader[3];

    // Sprite hào quang 32x32 + đĩa than 220x220 dựng sẵn (không BlurMaskFilter)
    private Bitmap glowCyanBmp;
    private Bitmap glowPinkBmp;
    private Bitmap glowVioletBmp;
    private Bitmap glowFireBmp;
    private Bitmap glowGoldBmp;
    private Bitmap glowGreenBmp;
    private Bitmap vinylBmp;

    private int cachedW = 0, cachedH = 0;

    public MusicFxView(Context context) {
        super(context);
        initPools();
        initPaints();
        setOutlineProvider(new ViewOutlineProvider() {
            @Override
            public void getOutline(View view, Outline outline) {
                outline.setRoundRect(0, 0, view.getWidth(), view.getHeight(), RADIUS_PX);
            }
        });
        setClipToOutline(true);
        discoverSceneBgs(context);
        rebuildSprites();
        rebuildVinylBitmap();
    }

    private void initPools() {
        for (int i = 0; i < BINS; i++) {
            curLevels[i] = 0.04f;
            peakHold[i] = 0.04f;
            idleSeed[i] = 0.35f + ((i * 29) % 7) * 0.09f;
        }
        for (int i = 0; i < EQ_BARS; i++) {
            eqLevel[i] = 0.05f;
            eqPeak[i] = 0.06f;
        }
        for (int i = 0; i < RING_72; i++) {
            double ang = -Math.PI * 0.5 + (i * 2.0 * Math.PI) / RING_72;
            cos72[i] = (float) Math.cos(ang);
            sin72[i] = (float) Math.sin(ang);
        }
        for (int i = 0; i < RING_120; i++) {
            double ang = -Math.PI * 0.5 + (i * 2.0 * Math.PI) / RING_120;
            cos120[i] = (float) Math.cos(ang);
            sin120[i] = (float) Math.sin(ang);
            int m3 = i % 3;
            rayBucket120[i] = (m3 == 0) ? 2 : (m3 == 1 ? 1 : 0);
            rayScale120[i] = (m3 == 0) ? 1.0f : (m3 == 1 ? 0.78f : 0.56f);
        }
        // Tham số trái tim chuẩn hoá về [-1..1] + pháp tuyến hướng ra ngoài
        for (int i = 0; i < RING_72; i++) {
            double t = (i * 2.0 * Math.PI) / RING_72;
            double st = Math.sin(t);
            double ct = Math.cos(t);
            double hx = 16.0 * st * st * st;
            double hy = -(13.0 * ct - 5.0 * Math.cos(2.0 * t) - 2.0 * Math.cos(3.0 * t) - Math.cos(4.0 * t));
            heartBaseX[i] = (float) (hx / 17.5);
            heartBaseY[i] = (float) ((hy - 1.4) / 17.5);
        }
        for (int i = 0; i < RING_72; i++) {
            int prev = (i == 0) ? (RING_72 - 1) : (i - 1);
            int next = (i + 1 == RING_72) ? 0 : (i + 1);
            float tx = heartBaseX[next] - heartBaseX[prev];
            float ty = heartBaseY[next] - heartBaseY[prev];
            // Tiếp tuyến cùng chiều kim đồng hồ -> pháp tuyến ngoài (ty, -tx)
            float nx = ty;
            float ny = -tx;
            float len = (float) Math.hypot(nx, ny);
            if (len < 1e-4f) {
                nx = heartBaseX[i];
                ny = heartBaseY[i];
                len = Math.max(1e-4f, (float) Math.hypot(nx, ny));
            }
            // Đảm bảo hướng ra ngoài tâm
            if (nx * heartBaseX[i] + ny * heartBaseY[i] < 0f) {
                nx = -nx;
                ny = -ny;
            }
            heartNormX[i] = nx / len;
            heartNormY[i] = ny / len;
        }
        for (int i = 0; i < SONIC_MAX; i++) {
            sonicProg[i] = -1f;
            sonicAmp[i] = 0f;
            sonicCol[i] = PAL_SONIC[i % PAL_SONIC.length];
        }
        for (int i = 0; i < GALAXY_MAX; i++) {
            galArm[i] = i % 3;
            float u = (i / (float) GALAXY_MAX);
            galDist[i] = 0.12f + 0.86f * (float) Math.pow(u, 0.82);
            galScatter[i] = (((i * 37) % 23) / 23f - 0.5f) * 0.56f;
            galSz[i] = 2.4f + (i % 5) * 1.05f;
            galPhase[i] = ((i * 53) % 31) * 0.21f;
        }
        for (int i = 0; i < SKY_STARS; i++) {
            skyStarX[i] = ((i * 73 + 11) % 97) / 97f;
            skyStarY[i] = 0.04f + ((i * 41 + 7) % 62) / 100f;
            skyStarPhase[i] = (i * 0.77f);
            skyStarR[i] = 1.1f + (i % 3) * 0.75f;
        }
        float cxAcc = 0f;
        for (int i = 0; i < CITY_BLDGS; i++) {
            int seed = (i * 37 + 13) % 29;
            float bw = 0.036f + (seed % 5) * 0.0085f;
            cityX[i] = cxAcc;
            cityW[i] = bw;
            cityH[i] = 0.15f + ((seed * 7) % 11) * 0.025f;
            citySeed[i] = seed;
            cxAcc += bw * 0.86f;
        }
    }

    private void initPaints() {
        fillPaint.setStyle(Paint.Style.FILL);
        strokePaint.setStyle(Paint.Style.STROKE);
        strokePaint.setStrokeCap(Paint.Cap.ROUND);
        strokePaint.setStrokeJoin(Paint.Join.ROUND);

        badgeBgPaint.setStyle(Paint.Style.FILL);
        badgeTextPaint.setTextSize(17f);
        badgeTextPaint.setTypeface(Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD));
    }

    private int pAlpha(int alpha) {
        return MusicFxLogic.partyAlpha(alpha, isNight);
    }

    /** Bảo vệ vùng trung tâm phải (x > 45%, y 5–80%) khi đang hiện nền hình minh hoạ: giảm alpha về ≤ 25%. */
    private float faceZoneScale(float x, float y, int w, int h, boolean hasBg) {
        if (!hasBg) return 1f;
        float rightStart = w * 0.44f;
        if (x <= rightStart) return 1f;
        if (y < h * 0.05f || y > h * 0.80f) return 1f;
        float t = Math.min(1f, (x - rightStart) / Math.max(1f, w * 0.10f));
        return 1f - t * 0.78f; // rơi êm xuống 0.22 (≤ 25%)
    }

    // ───────────────────────────── Public API (tương thích HomeActivity & AudioTap) ─────────────────────────────

    public void setMode(int newMode) {
        int m = MusicFxLogic.clampMode(newMode);
        if (m == MusicFxLogic.MODE_RANDOM) {
            m = MusicFxLogic.pickRandomFx(this.mode, modeRng);
        }
        if (this.mode == m) return;
        this.mode = m;
        if (npOwnerMode != m) {
            clearTransientPools();
            npOwnerMode = m;
        }
        syncSceneBg(false, false);
        kickAnimation();
    }

    public void setColors(Palette pal) {
        if (pal == null) return;
        setColors(pal.accent, pal.amber, pal.card, pal.text, pal.muted, !pal.day);
    }

    public void setColors(int accent, int amber, int card, int text, boolean isNight) {
        setColors(accent, amber, card, text, 0xFFA9B4C2, isNight);
    }

    public void setColors(int accent, int amber, int card, int text, int muted, boolean isNight) {
        this.accent = accent;
        this.amber = amber;
        boolean nightChanged = (this.isNight != isNight);
        this.isNight = isNight;
        if (nightChanged || cachedW > 0) {
            rebuildShaders();
        }
        invalidate();
    }

    public void setPlaying(boolean pl) {
        if (this.playing != pl) {
            this.playing = pl;
            kickAnimation();
        }
    }

    /** Không vẽ ảnh bìa trong khung hiệu ứng (giữ chữ ký để tương thích HomeActivity). */
    public void setCover(Bitmap cover) { }

    /** Không vẽ tên bài trong khung hiệu ứng (giữ chữ ký để tương thích HomeActivity). */
    public void setTitle(String title, String artist) { }

    /** Không vẽ giờ / thanh tiến độ trong khung hiệu ứng (giữ chữ ký để tương thích HomeActivity). */
    public void setProgress(long posMs, long durMs) { }

    public void setSpeedKmh(float kmh) {
        float safe = Float.isNaN(kmh) || kmh < 0f ? 0f : kmh;
        int oldTier = MusicFxLogic.speedTier(this.speedKmh);
        this.speedKmh = safe;
        String lbl = MusicFxLogic.safetyBadgeLabel(safe);
        this.safetyBadgeText = lbl != null ? ("◈ " + lbl) : null;
        if (oldTier != MusicFxLogic.speedTier(safe)) {
            invalidate();
        }
    }

    /** Đổi bài: xáo trộn không lặp ảnh nền minh hoạ với chuyển mờ 500 ms + nháy vòng chuyển bài. */
    public void onTrackChanged() {
        long now = SystemClock.uptimeMillis();
        trackChangedAtMs = now;
        lastBgChangeMs = now;
        if (sceneBgAvailCount > 1) {
            int nextIdx = bgShuffleBag.next(modeRng);
            if (nextIdx >= 0) sceneBgIndex = nextIdx;
            syncSceneBg(true, true);
        } else {
            syncSceneBg(false, false);
        }
        kickAnimation();
    }

    public void setLevels(float[] levels) {
        if (levels == null || levels.length == 0) {
            clearLiveAudio();
            return;
        }
        boolean any = false;
        long now = SystemClock.uptimeMillis();
        synchronized (audioLock) {
            float sumSq = 0f;
            float maxV = 0f;
            for (int i = 0; i < BINS; i++) {
                int srcIdx = (i * levels.length) / BINS;
                float v = levels[Math.min(levels.length - 1, srcIdx)];
                if (v < 0f) v = 0f; else if (v > 1f) v = 1f;
                stagingLevels[i] = v;
                sumSq += v * v;
                if (v > maxV) maxV = v;
                if (v > 0.01f) any = true;
            }
            float rms = (float) Math.sqrt(sumSq / BINS);
            stagingBassEnergy = (stagingLevels[0] + stagingLevels[1] + stagingLevels[2] + stagingLevels[3] + stagingLevels[4]) / 5f;
            stagingTotalEnergy = Math.min(1f, rms * 0.75f + maxV * 0.25f);
            stagingHasSignal = any;
            stagingHasAudioApi = false;
            stagingUpdatedMs = now;
        }
    }

    public void setAudioFrame(float[] levels, float bassEnergy, float totalEnergy, float bassOnset, boolean hasSignal) {
        if (levels == null || levels.length == 0) return;
        long now = SystemClock.uptimeMillis();
        synchronized (audioLock) {
            int n = Math.min(BINS, levels.length);
            for (int i = 0; i < n; i++) {
                float v = levels[i];
                stagingLevels[i] = v < 0f ? 0f : (v > 1f ? 1f : v);
            }
            for (int i = n; i < BINS; i++) stagingLevels[i] = 0f;
            stagingBassEnergy = bassEnergy < 0f ? 0f : (bassEnergy > 1f ? 1f : bassEnergy);
            stagingTotalEnergy = totalEnergy < 0f ? 0f : (totalEnergy > 1f ? 1f : totalEnergy);
            float on = bassOnset < 0f ? 0f : (bassOnset > 1f ? 1f : bassOnset);
            if (on > stagingPendingOnset) stagingPendingOnset = on;
            stagingHasSignal = hasSignal;
            stagingHasAudioApi = true;
            stagingUpdatedMs = now;
        }
    }

    public void clearLiveAudio() {
        synchronized (audioLock) {
            for (int i = 0; i < BINS; i++) stagingLevels[i] = 0f;
            stagingBassEnergy = 0f;
            stagingTotalEnergy = 0f;
            stagingPendingOnset = 0f;
            stagingHasSignal = false;
            stagingHasAudioApi = false;
            stagingUpdatedMs = 0L;
        }
        hasExtLevels = false;
        hasAudioApi = false;
        extZeroSinceMs = 0L;
        liveBassEnergy = 0f;
        liveTotalEnergy = 0f;
        liveOnsetThisFrame = 0f;
    }

    private void pullAudioSnapshot(long now) {
        boolean sig;
        boolean api;
        long updatedMs;
        synchronized (audioLock) {
            updatedMs = stagingUpdatedMs;
            sig = stagingHasSignal;
            api = stagingHasAudioApi;
            if (updatedMs > 0L) {
                System.arraycopy(stagingLevels, 0, extLevels, 0, BINS);
                liveBassEnergy = stagingBassEnergy;
                liveTotalEnergy = stagingTotalEnergy;
                liveOnsetThisFrame = stagingPendingOnset;
                stagingPendingOnset = 0f;
            } else {
                liveBassEnergy = 0f;
                liveTotalEnergy = 0f;
                liveOnsetThisFrame = 0f;
            }
        }
        hasAudioApi = api;
        if (updatedMs == 0L || now - updatedMs > 1500L) {
            hasExtLevels = false;
            extZeroSinceMs = 0L;
            liveBassEnergy = 0f;
            liveTotalEnergy = 0f;
            liveOnsetThisFrame = 0f;
        } else if (sig) {
            hasExtLevels = true;
            extZeroSinceMs = 0L;
        } else {
            if (extZeroSinceMs == 0L) extZeroSinceMs = now;
            if (now - extZeroSinceMs > 1500L) {
                hasExtLevels = false;
            }
        }
    }

    // ───────────────────────────── Dựng sprite & shader sẵn (0 allocation trong onDraw) ─────────────────────────────

    private Bitmap buildGlowSprite(int color) {
        Bitmap b = Bitmap.createBitmap(32, 32, Bitmap.Config.ARGB_8888);
        Canvas cv = new Canvas(b);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setShader(new RadialGradient(16f, 16f, 16f,
                new int[]{
                        MusicFxLogic.withAlpha(color, 240),
                        MusicFxLogic.withAlpha(color, 118),
                        MusicFxLogic.withAlpha(color, 0)
                },
                new float[]{0f, 0.42f, 1f}, Shader.TileMode.CLAMP));
        cv.drawCircle(16f, 16f, 16f, p);
        return b;
    }

    private void rebuildSprites() {
        glowCyanBmp = buildGlowSprite(0xFF00F5FF);
        glowPinkBmp = buildGlowSprite(0xFFFF2EDB);
        glowVioletBmp = buildGlowSprite(0xFF8C52FF);
        glowFireBmp = buildGlowSprite(0xFFFF5514);
        glowGoldBmp = buildGlowSprite(0xFFFFE600);
        glowGreenBmp = buildGlowSprite(0xFF38FF72);
    }

    /** Đĩa than neon 220×220 (không ảnh bìa): mặt đĩa đen bóng, rãnh đồng tâm, cung phản quang neon quay thấy rõ. */
    private void rebuildVinylBitmap() {
        final int sz = 220;
        final float half = sz * 0.5f;
        final float discR = half - 3f;
        Bitmap b = Bitmap.createBitmap(sz, sz, Bitmap.Config.ARGB_8888);
        Canvas cv = new Canvas(b);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);

        p.setShader(new RadialGradient(half, half, discR,
                new int[]{0xFF14182B, 0xFF070912, 0xFF101528, 0xFF1A2242},
                new float[]{0.28f, 0.56f, 0.86f, 1.0f}, Shader.TileMode.CLAMP));
        cv.drawCircle(half, half, discR, p);
        p.setShader(null);

        RectF sheenRf = new RectF(half - discR * 0.67f, half - discR * 0.67f,
                half + discR * 0.67f, half + discR * 0.67f);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeCap(Paint.Cap.BUTT);
        p.setStrokeWidth(discR * 0.46f);
        p.setColor(0x28FFFFFF);
        cv.drawArc(sheenRf, -56f, 48f, false, p);
        cv.drawArc(sheenRf, 124f, 48f, false, p);

        p.setStrokeWidth(discR * 0.36f);
        p.setColor(0x4000F5FF);
        cv.drawArc(sheenRf, -42f, 24f, false, p);
        p.setColor(0x38FF2EDB);
        cv.drawArc(sheenRf, 138f, 24f, false, p);

        p.setStrokeWidth(1.25f);
        float[] grooves = {0.42f, 0.48f, 0.54f, 0.60f, 0.66f, 0.72f, 0.78f, 0.84f, 0.90f};
        for (int i = 0; i < grooves.length; i++) {
            p.setColor((i & 1) == 0 ? 0x30FFFFFF : 0x1600F5FF);
            cv.drawCircle(half, half, discR * grooves[i], p);
        }

        p.setStrokeCap(Paint.Cap.ROUND);
        p.setStrokeWidth(2.2f);
        float[] glints = {0.54f, 0.66f, 0.78f, 0.87f};
        for (int i = 0; i < glints.length; i++) {
            float gr = discR * glints[i];
            RectF grf = new RectF(half - gr, half - gr, half + gr, half + gr);
            p.setColor((i & 1) == 0 ? 0xB800F5FF : 0xB8FF42C8);
            cv.drawArc(grf, -44f + i * 3f, 28f, false, p);
            p.setColor(0x88FFE600);
            cv.drawArc(grf, 136f + i * 3f, 22f, false, p);
        }

        p.setStyle(Paint.Style.STROKE);
        p.setColor(0xEE00F5FF);
        p.setStrokeWidth(2.8f);
        cv.drawCircle(half, half, discR, p);

        float labelR = discR * 0.34f;
        p.setStyle(Paint.Style.FILL);
        p.setShader(new LinearGradient(half - labelR, half - labelR, half + labelR, half + labelR,
                new int[]{0xFF00F5FF, 0xFF8C52FF, 0xFFFF2EDB},
                new float[]{0f, 0.52f, 1f}, Shader.TileMode.CLAMP));
        cv.drawCircle(half, half, labelR, p);
        p.setShader(null);

        p.setColor(0xFF06070F);
        cv.drawCircle(half, half, labelR * 0.42f, p);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(1.8f);
        p.setColor(0xFFEAFBFF);
        cv.drawCircle(half, half, labelR * 0.42f, p);
        vinylBmp = b;
    }

    private void rebuildShaders() {
        int w = cachedW, h = cachedH;
        if (w <= 0 || h <= 0) return;

        catSweepShader = new SweepGradient(0f, 0f,
                new int[]{0xFFFF2EDB, 0xFFFF3A9A, 0xFF00E5FF, 0xFF00FAFF, 0xFF9B4DFF, 0xFFFF2EDB},
                new float[]{0f, 0.22f, 0.46f, 0.65f, 0.83f, 1f});
        rainbowSweepShader = new SweepGradient(0f, 0f,
                new int[]{0xFFFF42B8, 0xFF8A3FFC, 0xFF1D6BFF, 0xFF00F0D4, 0xFF38FF72, 0xFFFFE600, 0xFFFF6A00, 0xFFFF42B8},
                new float[]{0f, 0.15f, 0.30f, 0.46f, 0.60f, 0.74f, 0.88f, 1f});
        eclipseSweepShader = new SweepGradient(0f, 0f,
                new int[]{0xFFFF6A00, 0xFFFFE600, 0xFF32FF6A, 0xFFFFE033, 0xFFFF1E2D, 0xFFFF4800, 0xFFFF6A00},
                new float[]{0f, 0.18f, 0.36f, 0.54f, 0.74f, 0.88f, 1f});
        vinylSweepShader = new SweepGradient(0f, 0f,
                new int[]{0xFF00F5FF, 0xFF38FF72, 0xFFFFD43B, 0xFFFF2EDB, 0xFF8C52FF, 0xFF00F5FF},
                new float[]{0f, 0.20f, 0.42f, 0.64f, 0.84f, 1f});
        heartSweepShader = new SweepGradient(0f, 0f,
                new int[]{0xFFFF2A85, 0xFFFF5E7E, 0xFF00F5FF, 0xFF9B4DFF, 0xFFFF2EDB, 0xFFFF2A85},
                new float[]{0f, 0.22f, 0.48f, 0.68f, 0.86f, 1f});

        speakerConeShader = new RadialGradient(0f, 0f, 100f,
                new int[]{
                        MusicFxLogic.withAlpha(0xFFFF2EDB, pAlpha(isNight ? 180 : 215)),
                        MusicFxLogic.withAlpha(0xFF181030, pAlpha(isNight ? 204 : 240)),
                        MusicFxLogic.withAlpha(0xFF00F5FF, pAlpha(isNight ? 165 : 200)),
                        MusicFxLogic.withAlpha(0xFF0A0818, pAlpha(isNight ? 204 : 245))
                },
                new float[]{0f, 0.36f, 0.78f, 1f}, Shader.TileMode.CLAMP);

        // Nền thành phố neon dự phòng (luôn tối ngày & đêm)
        citySkyShader = new LinearGradient(0f, 0f, 0f, h,
                new int[]{
                        MusicFxLogic.withAlpha(0xFF060414, pAlpha(isNight ? 204 : 255)),
                        MusicFxLogic.withAlpha(0xFF140932, pAlpha(isNight ? 204 : 255)),
                        MusicFxLogic.withAlpha(0xFF260D42, pAlpha(isNight ? 204 : 252)),
                        MusicFxLogic.withAlpha(0xFF0A061A, pAlpha(isNight ? 204 : 255))
                },
                new float[]{0f, 0.46f, 0.74f, 1f}, Shader.TileMode.CLAMP);
        cityHorizonShader = new RadialGradient(w * 0.5f, h * 0.72f, Math.max(w * 0.55f, h * 0.65f),
                new int[]{
                        MusicFxLogic.withAlpha(0xFFFF2EDB, pAlpha(isNight ? 72 : 90)),
                        MusicFxLogic.withAlpha(0xFF00E5FF, pAlpha(isNight ? 38 : 48)),
                        0x00000000
                },
                new float[]{0f, 0.48f, 1f}, Shader.TileMode.CLAMP);

        // Lớp tối nhẹ nửa trái giúp hiệu ứng nổi bật, KHÔNG che mặt gia đình nửa phải
        leftScrimShader = new LinearGradient(0f, 0f, w, 0f,
                new int[]{
                        MusicFxLogic.withAlpha(0xFF050412, pAlpha(isNight ? 178 : 196)),
                        MusicFxLogic.withAlpha(0xFF070518, pAlpha(isNight ? 142 : 158)),
                        MusicFxLogic.withAlpha(0xFF070518, pAlpha(isNight ? 22 : 26)),
                        0x00000000
                },
                new float[]{0f, 0.34f, 0.52f, 0.62f}, Shader.TileMode.CLAMP);

        bottomScrimShader = new LinearGradient(0f, h * 0.66f, 0f, h,
                new int[]{
                        0x00000000,
                        MusicFxLogic.withAlpha(0xFF060414, pAlpha(isNight ? 132 : 162)),
                        MusicFxLogic.withAlpha(0xFF050410, pAlpha(isNight ? 196 : 230))
                },
                new float[]{0f, 0.48f, 1f}, Shader.TileMode.CLAMP);

        // FX 5 Cánh sóng 3 lớp
        int[] wingCols = {0xFF00F5FF, 0xFF9B4DFF, 0xFFFF2EDB};
        for (int l = 0; l < 3; l++) {
            wingShaders[l] = new LinearGradient(0f, h * 0.14f, 0f, h * 0.96f,
                    new int[]{
                            MusicFxLogic.withAlpha(wingCols[l], pAlpha(isNight ? 96 : 120)),
                            MusicFxLogic.withAlpha(wingCols[l], pAlpha(isNight ? 38 : 50)),
                            MusicFxLogic.withAlpha(wingCols[l], pAlpha(isNight ? 96 : 120))
                    },
                    new float[]{0f, 0.5f, 1f}, Shader.TileMode.CLAMP);
        }

        // FX 6 Cột EQ neon sát đáy + phản chiếu
        float eqFloorY = h * 0.875f;
        int[] eqCols = {0xFF00F5FF, 0xFF38FF72, 0xFF9B4DFF, 0xFFFF2EDB};
        for (int i = 0; i < 4; i++) {
            int col = eqCols[i];
            int topCol = MusicFxLogic.mixArgb(col, 0xFFFFFFFF, 0.34f);
            eqBarShaders[i] = new LinearGradient(0f, h * 0.66f, 0f, eqFloorY,
                    new int[]{
                            MusicFxLogic.withAlpha(topCol, pAlpha(isNight ? 204 : 250)),
                            MusicFxLogic.withAlpha(col, pAlpha(isNight ? 192 : 236)),
                            MusicFxLogic.withAlpha(col, pAlpha(isNight ? 132 : 168))
                    },
                    new float[]{0f, 0.52f, 1f}, Shader.TileMode.CLAMP);
            eqRefShaders[i] = new LinearGradient(0f, eqFloorY + 2f, 0f, h,
                    MusicFxLogic.withAlpha(col, pAlpha(isNight ? 116 : 142)),
                    MusicFxLogic.withAlpha(col, 0),
                    Shader.TileMode.CLAMP);
        }

        // FX 8 Đèn sân khấu: nửa trái đậm rực, nửa phải nhạt qua vùng mặt (≤ 22% alpha)
        float beamLen = Math.max(h * 1.45f, 340f);
        for (int i = 0; i < 4; i++) {
            int col = PAL_STAGE[i];
            stageBeamLeftShaders[i] = new LinearGradient(0f, 0f, 0f, beamLen,
                    new int[]{
                            MusicFxLogic.withAlpha(col, pAlpha(isNight ? 168 : 196)),
                            MusicFxLogic.withAlpha(col, pAlpha(isNight ? 88 : 108)),
                            MusicFxLogic.withAlpha(col, 0)
                    },
                    new float[]{0f, 0.48f, 1f}, Shader.TileMode.CLAMP);
            stageBeamRightShaders[i] = new LinearGradient(0f, 0f, 0f, beamLen,
                    new int[]{
                            MusicFxLogic.withAlpha(col, pAlpha(isNight ? 48 : 54)),
                            MusicFxLogic.withAlpha(col, pAlpha(isNight ? 24 : 30)),
                            MusicFxLogic.withAlpha(col, 0)
                    },
                    new float[]{0f, 0.45f, 1f}, Shader.TileMode.CLAMP);
        }

        // FX 12 Sàn nhảy Synthwave (lưới sát đáy ≤ 30% + mặt trời sọc bên trái)
        float synthHorizonY = h * 0.72f;
        synthFloorShader = new LinearGradient(0f, synthHorizonY, 0f, h,
                new int[]{
                        MusicFxLogic.withAlpha(0xFFFF2EDB, pAlpha(isNight ? 88 : 112)),
                        MusicFxLogic.withAlpha(0xFF14082E, pAlpha(isNight ? 165 : 205)),
                        MusicFxLogic.withAlpha(0xFF00F5FF, pAlpha(isNight ? 68 : 88))
                },
                new float[]{0f, 0.48f, 1f}, Shader.TileMode.CLAMP);
        float sunCy = h * 0.44f;
        float sunR = Math.min(w * 0.145f, h * 0.27f);
        synthSunShader = new LinearGradient(0f, sunCy - sunR, 0f, sunCy + sunR,
                new int[]{
                        MusicFxLogic.withAlpha(0xFFFFF04D, pAlpha(isNight ? 204 : 250)),
                        MusicFxLogic.withAlpha(0xFFFF6A00, pAlpha(isNight ? 200 : 244)),
                        MusicFxLogic.withAlpha(0xFFFF1E8E, pAlpha(isNight ? 192 : 236))
                },
                new float[]{0f, 0.52f, 1f}, Shader.TileMode.CLAMP);

        // FX 14 Cực quang (dải sáng cong mượt trên trời, tan dần xuống dưới)
        int[] aurCols = {0xFF00FFA3, 0xFF00E5FF, 0xFFFF3EC9};
        for (int l = 0; l < 3; l++) {
            auroraShaders[l] = new LinearGradient(0f, 0f, 0f, h * 0.62f,
                    new int[]{
                            MusicFxLogic.withAlpha(aurCols[l], pAlpha(isNight ? 30 : 42)),
                            MusicFxLogic.withAlpha(aurCols[l], pAlpha(isNight ? 136 : 170)),
                            MusicFxLogic.withAlpha(aurCols[l], pAlpha(isNight ? 56 : 72)),
                            MusicFxLogic.withAlpha(aurCols[l], 0)
                    },
                    new float[]{0f, 0.28f, 0.64f, 1f}, Shader.TileMode.CLAMP);
        }
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        cachedW = w;
        cachedH = h;
        fullRect.set(0f, 0f, w, h);
        roundClipPath.reset();
        roundClipPath.addRoundRect(fullRect, RADIUS_PX, RADIUS_PX, Path.Direction.CW);
        updateCropRect(sceneBgBmp, sceneBgSrcRect);
        updateCropRect(prevSceneBgBmp, prevSceneBgSrcRect);
        rebuildShaders();
        syncSceneBg(false, false);
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        viewAttached = true;
        if (lastBgChangeMs == 0L) lastBgChangeMs = SystemClock.uptimeMillis();
        syncSceneBg(false, false);
    }

    @Override
    protected void onVisibilityChanged(View changedView, int visibility) {
        super.onVisibilityChanged(changedView, visibility);
        if (visibility == VISIBLE && isShown()) {
            kickAnimation();
        } else {
            lastDrawMs = 0L;
        }
    }

    @Override
    protected void onDetachedFromWindow() {
        super.onDetachedFromWindow();
        viewAttached = false;
        lastDrawMs = 0L;
        releaseSceneBgs();
    }

    private void kickAnimation() {
        if (isShown()) invalidate();
    }

    private void clearTransientPools() {
        for (int i = 0; i < PART_MAX; i++) {
            npLife[i] = 0f;
            cfLife[i] = 0f;
        }
        for (int i = 0; i < FW_MAX; i++) fwLife[i] = 0f;
        for (int i = 0; i < 3; i++) fwOriginFlash[i] = 0f;
        for (int i = 0; i < SONIC_MAX; i++) sonicProg[i] = -1f;
        neonParticlesAlive = false;
        fwAlive = false;
        cfAlive = false;
        sonicAlive = false;
    }

    // ───────────────────────────── Nền hình minh hoạ fx_bg_1..24 (tối đa 2 bitmap khi crossfade 500 ms) ─────────────────────────────

    private void discoverSceneBgs(Context ctx) {
        sceneBgAvailCount = 0;
        if (ctx == null) return;
        Resources res = ctx.getResources();
        String pkg = ctx.getPackageName();
        for (int i = 1; i <= MusicFxLogic.MAX_SCENE_BGS; i++) {
            int id = res.getIdentifier("fx_bg_" + i, "drawable", pkg);
            if (id != 0 && sceneBgAvailCount < MusicFxLogic.MAX_SCENE_BGS) {
                sceneBgResIds[sceneBgAvailCount++] = id;
            }
        }
        bgShuffleBag.reset(sceneBgAvailCount, modeRng);
        if (sceneBgAvailCount > 0) {
            int first = bgShuffleBag.next(modeRng);
            sceneBgIndex = first >= 0 ? first : 0;
        }
    }

    private void releaseSceneBgs() {
        sceneBgGen.incrementAndGet();
        Bitmap cur = sceneBgBmp;
        Bitmap prev = prevSceneBgBmp;
        sceneBgBmp = null;
        prevSceneBgBmp = null;
        bgFading = false;
        sceneBgLoadedResId = 0;
        sceneBgLoadedW = 0;
        sceneBgLoadedH = 0;
        if (cur != null && !cur.isRecycled()) cur.recycle();
        if (prev != null && prev != cur && !prev.isRecycled()) prev.recycle();
    }

    private void updateCropRect(Bitmap bmp, Rect out) {
        if (bmp == null || bmp.isRecycled() || cachedW <= 0 || cachedH <= 0) {
            out.setEmpty();
            return;
        }
        int bw = bmp.getWidth();
        int bh = bmp.getHeight();
        if (bw <= 0 || bh <= 0) {
            out.setEmpty();
            return;
        }
        float bmpAspect = (float) bw / (float) bh;
        float viewAspect = (float) cachedW / (float) cachedH;
        if (bmpAspect > viewAspect) {
            int cropW = Math.max(1, Math.min(bw, Math.round(bh * viewAspect)));
            int left = (bw - cropW) / 2;
            out.set(left, 0, left + cropW, bh);
        } else {
            int cropH = Math.max(1, Math.min(bh, Math.round(bw / viewAspect)));
            int top = (bh - cropH) / 2;
            out.set(0, top, bw, top + cropH);
        }
    }

    private void syncSceneBg(boolean forceReload, final boolean crossfade) {
        if (!MusicFxLogic.usesSceneBg(mode) || sceneBgAvailCount <= 0) {
            if (sceneBgBmp != null || prevSceneBgBmp != null) releaseSceneBgs();
            return;
        }
        if (!viewAttached || cachedW <= 0 || cachedH <= 0) return;
        final int targetResId = sceneBgResIds[sceneBgIndex % sceneBgAvailCount];
        if (!forceReload && sceneBgBmp != null && !sceneBgBmp.isRecycled()
                && sceneBgLoadedResId == targetResId
                && Math.abs(sceneBgLoadedW - cachedW) < 48
                && Math.abs(sceneBgLoadedH - cachedH) < 48) {
            return;
        }
        final int gen = sceneBgGen.incrementAndGet();
        final int reqW = cachedW;
        final int reqH = cachedH;
        final Resources res = getResources();
        SCENE_BG_EXEC.execute(new Runnable() {
            @Override
            public void run() {
                if (sceneBgGen.get() != gen) return;
                Bitmap decoded = null;
                try {
                    BitmapFactory.Options opts = new BitmapFactory.Options();
                    opts.inJustDecodeBounds = true;
                    BitmapFactory.decodeResource(res, targetResId, opts);
                    int outW = opts.outWidth;
                    int outH = opts.outHeight;
                    if (outW <= 0 || outH <= 0 || sceneBgGen.get() != gen) return;

                    int inSample = 1;
                    while ((outW / (inSample * 2)) >= reqW && (outH / (inSample * 2)) >= reqH) {
                        inSample *= 2;
                    }
                    while ((outW / inSample) > 1600 || (outH / inSample) > 1600) {
                        inSample *= 2;
                    }
                    opts.inJustDecodeBounds = false;
                    opts.inSampleSize = inSample;
                    opts.inPreferredConfig = Bitmap.Config.RGB_565;
                    decoded = BitmapFactory.decodeResource(res, targetResId, opts);
                } catch (Throwable ignored) {
                    decoded = null;
                }
                if (decoded == null) return;
                if (sceneBgGen.get() != gen) {
                    decoded.recycle();
                    return;
                }
                final Bitmap ready = decoded;
                boolean posted = post(new Runnable() {
                    @Override
                    public void run() {
                        if (sceneBgGen.get() != gen || !viewAttached || !MusicFxLogic.usesSceneBg(mode)) {
                            if (!ready.isRecycled()) ready.recycle();
                            return;
                        }
                        if (crossfade && sceneBgBmp != null && !sceneBgBmp.isRecycled() && sceneBgBmp != ready) {
                            // Giữ tối đa 2 bitmap trong lúc chuyển mờ 500 ms
                            if (prevSceneBgBmp != null && prevSceneBgBmp != sceneBgBmp && !prevSceneBgBmp.isRecycled()) {
                                prevSceneBgBmp.recycle();
                            }
                            prevSceneBgBmp = sceneBgBmp;
                            prevSceneBgSrcRect.set(sceneBgSrcRect);
                            bgFadeStartMs = SystemClock.uptimeMillis();
                            bgFading = true;
                        } else {
                            if (prevSceneBgBmp != null && !prevSceneBgBmp.isRecycled()) {
                                prevSceneBgBmp.recycle();
                            }
                            prevSceneBgBmp = null;
                            bgFading = false;
                            if (sceneBgBmp != null && sceneBgBmp != ready && !sceneBgBmp.isRecycled()) {
                                sceneBgBmp.recycle();
                            }
                        }
                        sceneBgBmp = ready;
                        sceneBgLoadedResId = targetResId;
                        sceneBgLoadedW = reqW;
                        sceneBgLoadedH = reqH;
                        lastBgChangeMs = SystemClock.uptimeMillis();
                        updateCropRect(sceneBgBmp, sceneBgSrcRect);
                        invalidate();
                    }
                });
                if (!posted && !ready.isRecycled()) {
                    ready.recycle();
                }
            }
        });
    }

    /**
     * Vẽ nền sống (hình minh hoạ fx_bg + nhún bass 1.00..1.025 neo đáy + trôi ngang ≤ 8px + crossfade 500 ms),
     * hoặc thành phố neon vẽ tay nếu chưa có ảnh. Trả true khi đang có nền hình minh hoạ.
     */
    private boolean drawLivingBackground(Canvas c, int w, int h, long now, boolean needBottomScrim) {
        // Nền đen sâu luôn tối cả ban ngày lẫn ban đêm
        fillPaint.setShader(null);
        fillPaint.setColor(MusicFxLogic.withAlpha(0xFF060712, pAlpha(isNight ? 204 : 255)));
        c.drawRoundRect(fullRect, RADIUS_PX, RADIUS_PX, fillPaint);

        if (sceneBgBmp != null && !sceneBgBmp.isRecycled() && !sceneBgSrcRect.isEmpty()) {
            int bmpAlpha = pAlpha(isNight ? 200 : 250);
            float fadeT = 1f;
            if (bgFading) {
                long elapsed = now - bgFadeStartMs;
                if (elapsed >= MusicFxLogic.BG_CROSSFADE_MS || prevSceneBgBmp == null || prevSceneBgBmp.isRecycled()) {
                    if (prevSceneBgBmp != null && prevSceneBgBmp != sceneBgBmp && !prevSceneBgBmp.isRecycled()) {
                        prevSceneBgBmp.recycle();
                    }
                    prevSceneBgBmp = null;
                    bgFading = false;
                    fadeT = 1f;
                } else {
                    float u = Math.max(0f, elapsed / (float) MusicFxLogic.BG_CROSSFADE_MS);
                    fadeT = u * u * (3f - 2f * u); // smoothstep 500 ms
                }
            }

            c.save();
            c.clipPath(roundClipPath);
            // Nền sống: neo đáy giữa (w*0.5, h), nhún bass 1.00..1.025, trôi ngang chậm ≤ 8px
            c.scale(bgScale, bgScale, w * 0.5f, h);
            bgDrawRect.set(-8f + bgDriftPx, 0f, w + 8f + bgDriftPx, h);

            if (bgFading && prevSceneBgBmp != null && !prevSceneBgBmp.isRecycled() && !prevSceneBgSrcRect.isEmpty()) {
                bitmapPaint.setAlpha(bmpAlpha);
                c.drawBitmap(prevSceneBgBmp, prevSceneBgSrcRect, bgDrawRect, bitmapPaint);
                int curA = Math.max(0, Math.min(bmpAlpha, Math.round(bmpAlpha * fadeT)));
                bitmapPaint.setAlpha(curA);
                c.drawBitmap(sceneBgBmp, sceneBgSrcRect, bgDrawRect, bitmapPaint);
            } else {
                bitmapPaint.setAlpha(bmpAlpha);
                c.drawBitmap(sceneBgBmp, sceneBgSrcRect, bgDrawRect, bitmapPaint);
            }
            bitmapPaint.setAlpha(255);
            c.restore();

            // Lớp tối nhẹ bên trái giúp tia neon nổi bật, giữ nhóm người nửa phải rõ nét
            c.save();
            c.clipPath(roundClipPath);
            fillPaint.setShader(leftScrimShader);
            fillPaint.setAlpha(255);
            c.drawRect(fullRect, fillPaint);
            if (needBottomScrim) {
                fillPaint.setShader(bottomScrimShader);
                c.drawRect(fullRect, fillPaint);
            }
            fillPaint.setShader(null);
            c.restore();
            return true;
        }

        // Dự phòng: nền thành phố đêm neon vẽ tay (luôn tối ngày & đêm)
        drawNeonCityFallback(c, w, h);
        return false;
    }

    private void drawNeonCityFallback(Canvas c, int w, int h) {
        c.save();
        c.clipPath(roundClipPath);
        fillPaint.setShader(citySkyShader);
        fillPaint.setAlpha(255);
        c.drawRect(fullRect, fillPaint);
        fillPaint.setShader(cityHorizonShader);
        c.drawRect(fullRect, fillPaint);
        fillPaint.setShader(null);

        float horizonY = h * 0.78f;
        strokePaint.setShader(null);
        strokePaint.setStrokeWidth(1.6f);
        strokePaint.setColor(MusicFxLogic.withAlpha(0xFFFF2EDB, pAlpha(isNight ? 92 : 120)));
        c.drawLine(0f, horizonY, w, horizonY, strokePaint);

        int bldgCol = MusicFxLogic.withAlpha(0xFF0A061C, pAlpha(isNight ? 204 : 238));
        int rimCyan = MusicFxLogic.withAlpha(0xFF00E5FF, pAlpha(isNight ? 92 : 122));
        int rimPink = MusicFxLogic.withAlpha(0xFFFF2EDB, pAlpha(isNight ? 88 : 116));
        int winA = pAlpha(isNight ? 135 : 178);
        for (int i = 0; i < CITY_BLDGS; i++) {
            float bx = cityX[i] * w;
            float bw = cityW[i] * w;
            float bh = cityH[i] * h;
            float by = h - bh;
            fillPaint.setColor(bldgCol);
            c.drawRect(bx, by, bx + bw, h, fillPaint);

            strokePaint.setStrokeWidth(1.1f);
            strokePaint.setColor((i & 1) == 0 ? rimCyan : rimPink);
            c.drawLine(bx, by, bx + bw, by, strokePaint);

            int seed = citySeed[i];
            int cols = Math.max(1, Math.min(3, (int) (bw / 10f)));
            int rows = Math.max(1, Math.min(4, (int) (bh / 16f)));
            float stepX = bw / (cols + 1);
            float stepY = Math.max(10f, (bh - 10f) / (rows + 1));
            for (int r = 0; r < rows; r++) {
                for (int col = 0; col < cols; col++) {
                    if (((seed + r * 7 + col * 13) % 5) != 0) continue;
                    int wCol = ((seed + r + col) & 1) == 0 ? 0xFF00F5FF : 0xFFFF5CE1;
                    fillPaint.setColor(MusicFxLogic.withAlpha(wCol, winA));
                    float wx = bx + stepX * (col + 1) - 1.5f;
                    float wy = by + 6f + stepY * r;
                    c.drawRect(wx, wy, wx + 3f, wy + 4f, fillPaint);
                }
            }
        }
        c.restore();
    }

    /** Viền khung ánh neon phản hồi theo beat (đứng yên dịu khi ≥ 80 km/h hoặc im lặng). */
    private void drawNeonFrameBorder(Canvas c, int w, int h, int tier) {
        int rimCol = modeAccentColor(mode);
        float beat = (tier == MusicFxLogic.TIER_MINIMAL) ? 0f : beatTracker.getBeatPulse();
        float energy = (tier == MusicFxLogic.TIER_MINIMAL) ? 0f : (smoothTotalEnergy * playEnergy);

        strokePaint.setShader(null);
        // Ánh loang viền ngoài theo beat
        int glowA = pAlpha((int) ((isNight ? 28f : 38f) + 64f * beat + 28f * energy));
        if (glowA > 4) {
            strokePaint.setStrokeWidth(5.5f + 2.5f * beat);
            strokePaint.setColor(MusicFxLogic.withAlpha(rimCol, glowA));
            tmpRect.set(2.5f, 2.5f, w - 2.5f, h - 2.5f);
            c.drawRoundRect(tmpRect, RADIUS_PX - 1f, RADIUS_PX - 1f, strokePaint);
        }
        // Viền sắc nét bo khung
        int edgeA = pAlpha((int) ((isNight ? 88f : 112f) + 92f * beat + 36f * energy));
        strokePaint.setStrokeWidth(1.6f + 1.1f * beat);
        strokePaint.setColor(MusicFxLogic.withAlpha(rimCol, edgeA));
        tmpRect.set(1.0f, 1.0f, w - 1.0f, h - 1.0f);
        c.drawRoundRect(tmpRect, RADIUS_PX, RADIUS_PX, strokePaint);
    }

    private int modeAccentColor(int m) {
        switch (m) {
            case MusicFxLogic.MODE_NEON_CAT_EARS: return 0xFF00F5FF;
            case MusicFxLogic.MODE_RAINBOW_RING: return 0xFF00F0D4;
            case MusicFxLogic.MODE_ECLIPSE: return 0xFFFF7A00;
            case MusicFxLogic.MODE_VINYL: return 0xFF00E5FF;
            case MusicFxLogic.MODE_WAVE_WINGS: return 0xFFFF2EDB;
            case MusicFxLogic.MODE_NEON_EQ: return 0xFF38FF72;
            case MusicFxLogic.MODE_FIREWORKS: return 0xFFFFE600;
            case MusicFxLogic.MODE_STAGE_LIGHTS: return 0xFF8C52FF;
            case MusicFxLogic.MODE_LASER_FAN: return 0xFF38FF72;
            case MusicFxLogic.MODE_SPEAKER_BUMP: return 0xFFFF2EDB;
            case MusicFxLogic.MODE_CONFETTI: return 0xFFFFD43B;
            case MusicFxLogic.MODE_SYNTH_GRID: return 0xFFFF2EDB;
            case MusicFxLogic.MODE_SONIC_RINGS: return 0xFF00F5FF;
            case MusicFxLogic.MODE_AURORA: return 0xFF00FFA3;
            case MusicFxLogic.MODE_HEART_NEON: return 0xFFFF2A85;
            case MusicFxLogic.MODE_GALAXY: return 0xFF9B4DFF;
            default: return accent;
        }
    }

    // ───────────────────────────── Vòng vẽ chính (Zero-Allocation) ─────────────────────────────

    @Override
    protected void onDraw(Canvas c) {
        int w = getWidth(), h = getHeight();
        if (w <= 0 || h <= 0) return;

        long now = SystemClock.uptimeMillis();
        float dt = (lastDrawMs == 0L) ? 0.033f : Math.min(0.1f, Math.max(0.004f, (now - lastDrawMs) / 1000f));
        lastDrawMs = now;

        float ampScale = MusicFxLogic.amplitudeScale(speedKmh);
        int tier = MusicFxLogic.speedTier(speedKmh);

        // Nạp bản chụp phổ thật mới nhất (0 allocation)
        pullAudioSnapshot(now);

        // Bài dài: đổi ảnh nền minh hoạ mỗi 60 s khi xe < 40 km/h
        if (mode != MusicFxLogic.MODE_OFF && lastBgChangeMs > 0L
                && MusicFxLogic.shouldRotateBgOnLongTrack(now - lastBgChangeMs, speedKmh, playing, sceneBgAvailCount)) {
            lastBgChangeMs = now;
            int nextIdx = bgShuffleBag.next(modeRng);
            if (nextIdx >= 0) sceneBgIndex = nextIdx;
            syncSceneBg(true, true);
        }

        // Năng lượng bật/tắt phát mượt
        float targetEnergy = (playing && mode != MusicFxLogic.MODE_OFF) ? 1f : 0f;
        float rate = targetEnergy > playEnergy ? 5.5f : 2.9f;
        playEnergy += (targetEnergy - playEnergy) * Math.min(1f, dt * rate);
        if (Math.abs(targetEnergy - playEnergy) < 0.004f) playEnergy = targetEnergy;

        // Năng lượng âm tổng thật
        float tgtAudioE = (playing && hasExtLevels) ? liveTotalEnergy : 0f;
        float eRate = tgtAudioE > smoothTotalEnergy ? 6.5f : 2.8f;
        smoothTotalEnergy += (tgtAudioE - smoothTotalEnergy) * Math.min(1f, dt * eRate);
        if (Math.abs(tgtAudioE - smoothTotalEnergy) < 0.002f) smoothTotalEnergy = tgtAudioE;

        float targetMotion = hasExtLevels ? (0.06f + 1.59f * smoothTotalEnergy) : 0.16f;
        float mRate = targetMotion > motionScale ? 5.0f : 2.5f;
        motionScale += (targetMotion - motionScale) * Math.min(1f, dt * mRate);

        if (playEnergy > 0.004f) {
            animTimeSec += dt * (tier == MusicFxLogic.TIER_MINIMAL ? 0.30f : 1f) * motionScale;
            motionRotSec += dt * MusicFxLogic.partyMotionScale(speedKmh) * playEnergy * motionScale;
        }

        long sinceTrack = trackChangedAtMs > 0L ? (now - trackChangedAtMs) : 9999L;
        boolean inTransition = sinceTrack >= 0L && sinceTrack < 620L;

        // Cập nhật 28 dải phổ từ âm thanh thật
        boolean binsMoving = updateLevels(dt, ampScale, sinceTrack);

        // Beat từ onset bass thật (không fake beat khi im lặng)
        boolean fxActive = playing && mode != MusicFxLogic.MODE_OFF;
        if (fxActive && hasExtLevels) {
            if (hasAudioApi) {
                beatTriggeredThisFrame = beatTracker.updateFromOnset(liveOnsetThisFrame, dt, now, speedKmh, true);
            } else {
                beatTriggeredThisFrame = beatTracker.update(liveBassEnergy, dt, now, speedKmh, true);
            }
        } else {
            beatTriggeredThisFrame = beatTracker.updateFromOnset(0f, dt, now, speedKmh, false);
        }
        if (beatTriggeredThisFrame) beatSeq++;

        // Bass mượt phục vụ nhún nền sống & đập nhịp
        float rawBass = (curLevels[0] + curLevels[1] + curLevels[2] + curLevels[3] + curLevels[4]) * 0.2f;
        float bassNorm = Math.max(0f, Math.min(1f, (rawBass - 0.045f) * (1f / 0.955f)));
        float bRate = bassNorm > smoothBass ? 11.0f : 4.2f;
        smoothBass += (bassNorm - smoothBass) * Math.min(1f, dt * bRate);

        // Nền sống: scale 1.00..1.025 (neo đáy) & trôi ngang ≤ 8px; ≥ 80 km/h đứng yên
        if (tier == MusicFxLogic.TIER_MINIMAL || mode == MusicFxLogic.MODE_OFF) {
            bgScale += (1.0f - bgScale) * Math.min(1f, dt * 8f);
            if (Math.abs(bgScale - 1.0f) < 0.0004f) bgScale = 1.0f;
            bgDriftPx += (0f - bgDriftPx) * Math.min(1f, dt * 8f);
            if (Math.abs(bgDriftPx) < 0.05f) bgDriftPx = 0f;
        } else {
            float tierGain = (tier == MusicFxLogic.TIER_CALM) ? 0.5f : 1.0f;
            float kick = Math.min(1f, smoothBass * 0.72f + beatTracker.getBeatPulse() * 0.62f) * playEnergy * tierGain;
            float tgtScale = 1.0f + 0.025f * kick;
            float sRate = tgtScale > bgScale ? 11.5f : 4.8f;
            bgScale += (tgtScale - bgScale) * Math.min(1f, dt * sRate);
            if (bgScale < 1.0f) bgScale = 1.0f;
            if (bgScale > 1.025f) bgScale = 1.025f;

            if (playEnergy > 0.004f) {
                bgDriftSec += dt * MusicFxLogic.partyMotionScale(speedKmh) * (0.18f + 0.42f * smoothTotalEnergy);
            }
            float maxDrift = Math.min(8f, w * 0.012f) * tierGain;
            float tgtDrift = (float) Math.sin(bgDriftSec * 0.42f) * maxDrift * playEnergy;
            bgDriftPx += (tgtDrift - bgDriftPx) * Math.min(1f, dt * 3.5f);
        }

        // Vẽ theo 16 hiệu ứng neon + OFF
        switch (mode) {
            case MusicFxLogic.MODE_OFF:
                drawOffCalmBars(c, w, h);
                break;
            case MusicFxLogic.MODE_NEON_CAT_EARS:
                drawFx01CatEars(c, w, h, dt, now, ampScale, tier, sinceTrack);
                break;
            case MusicFxLogic.MODE_RAINBOW_RING:
                drawFx02RainbowRing(c, w, h, dt, now, ampScale, tier, sinceTrack);
                break;
            case MusicFxLogic.MODE_ECLIPSE:
                drawFx03Eclipse(c, w, h, dt, now, ampScale, tier, sinceTrack);
                break;
            case MusicFxLogic.MODE_VINYL:
                drawFx04VinylNeon(c, w, h, dt, now, ampScale, tier, sinceTrack);
                break;
            case MusicFxLogic.MODE_WAVE_WINGS:
                drawFx05WaveWings(c, w, h, now, ampScale, tier, sinceTrack);
                break;
            case MusicFxLogic.MODE_NEON_EQ:
                drawFx06NeonEq(c, w, h, dt, now, ampScale, tier);
                break;
            case MusicFxLogic.MODE_FIREWORKS:
                drawFx07Fireworks(c, w, h, dt, now, ampScale, tier);
                break;
            case MusicFxLogic.MODE_STAGE_LIGHTS:
                drawFx08StageLights(c, w, h, now, ampScale, tier);
                break;
            case MusicFxLogic.MODE_LASER_FAN:
                drawFx09LaserFan(c, w, h, now, ampScale, tier);
                break;
            case MusicFxLogic.MODE_SPEAKER_BUMP:
                drawFx10SpeakerBump(c, w, h, dt, now, ampScale, tier, sinceTrack);
                break;
            case MusicFxLogic.MODE_CONFETTI:
                drawFx11Confetti(c, w, h, dt, now, ampScale, tier);
                break;
            case MusicFxLogic.MODE_SYNTH_GRID:
                drawFx12SynthGrid(c, w, h, dt, now, ampScale, tier);
                break;
            case MusicFxLogic.MODE_SONIC_RINGS:
                drawFx13SonicRings(c, w, h, dt, now, ampScale, tier, sinceTrack);
                break;
            case MusicFxLogic.MODE_AURORA:
                drawFx14Aurora(c, w, h, now, ampScale, tier);
                break;
            case MusicFxLogic.MODE_HEART_NEON:
                drawFx15HeartNeon(c, w, h, dt, now, ampScale, tier, sinceTrack);
                break;
            case MusicFxLogic.MODE_GALAXY:
                drawFx16Galaxy(c, w, h, now, ampScale, tier, sinceTrack);
                break;
            default:
                drawFx01CatEars(c, w, h, dt, now, ampScale, tier, sinceTrack);
                break;
        }

        if (mode != MusicFxLogic.MODE_OFF) {
            drawNeonFrameBorder(c, w, h, tier);
        } else {
            strokePaint.setShader(null);
            strokePaint.setStrokeWidth(1.5f);
            strokePaint.setColor(MusicFxLogic.withAlpha(0xFFFFFFFF, isNight ? 24 : 36));
            tmpRect.set(0.75f, 0.75f, w - 0.75f, h - 0.75f);
            c.drawRoundRect(tmpRect, RADIUS_PX, RADIUS_PX, strokePaint);
        }

        drawTopBadges(c, w);

        boolean vinylMoving = (mode == MusicFxLogic.MODE_VINYL && Math.abs(vinylVelDeg) > 0.5f);
        boolean beatSettling = beatTracker.getBeatPulse() > 0.01f;
        boolean bgSettling = bgFading || Math.abs(bgScale - 1.0f) > 0.0008f;
        boolean poolsSettling = neonParticlesAlive || fwAlive || cfAlive || sonicAlive;
        boolean active = playing && mode != MusicFxLogic.MODE_OFF;
        boolean keepDrawing = (active || playEnergy > 0.004f || binsMoving || vinylMoving
                || beatSettling || bgSettling || poolsSettling || inTransition) && isShown();
        if (keepDrawing) {
            postInvalidateDelayed(MusicFxLogic.frameDelayMs(speedKmh));
        } else {
            lastDrawMs = 0L;
        }
    }

    private boolean updateLevels(float dt, float ampScale, long sinceTrack) {
        boolean moving = false;
        float sweepX = (sinceTrack >= 0L && sinceTrack < 380L) ? (sinceTrack / 380f) : -1f;
        float attackAlpha = hasExtLevels
                ? (1f - (float) Math.exp(-dt / 0.030f))
                : Math.min(1f, dt * 6.0f);
        float decayAlpha = hasExtLevels
                ? (1f - (float) Math.exp(-dt / 0.145f))
                : Math.min(1f, dt * 4.2f);
        for (int i = 0; i < BINS; i++) {
            float target;
            if (mode == MusicFxLogic.MODE_OFF) {
                target = 0.08f + 0.07f * idleSeed[i];
            } else if (playing) {
                if (hasExtLevels) {
                    target = extLevels[i] * ampScale;
                } else {
                    // Không tín hiệu thật: lặng xuống gọn gàng (biên độ ≤ 0.06), không fake nhịp
                    target = 0.04f;
                }
                if (sweepX >= 0f) {
                    float dist = Math.abs((i / (float) BINS) - sweepX);
                    if (dist < 0.16f) target = Math.min(1f, target + (0.16f - dist) * 1.9f * ampScale);
                }
            } else {
                target = 0.04f;
            }
            float cur = curLevels[i];
            float alpha = target > cur ? attackAlpha : decayAlpha;
            cur += (target - cur) * alpha;
            if (Math.abs(target - cur) > 0.004f) moving = true;
            curLevels[i] = cur;

            if (cur > peakHold[i]) peakHold[i] = cur;
            else {
                peakHold[i] = Math.max(cur, peakHold[i] - dt * 0.42f);
                if (peakHold[i] - cur > 0.006f) moving = true;
            }
        }
        return moving;
    }

    // ───────────────────────────── Helper đồ hoạ dùng chung ─────────────────────────────

    private float sampleRealBin(float fBin, float ampScale) {
        if (playEnergy <= 0.004f) return 0f;
        float clamped = fBin < 0f ? 0f : (fBin > (BINS - 1) ? (BINS - 1) : fBin);
        int i0 = (int) clamped;
        int i1 = Math.min(BINS - 1, i0 + 1);
        float frac = clamped - i0;
        float raw = curLevels[i0] + (curLevels[i1] - curLevels[i0]) * frac;
        float norm = (raw - 0.045f) * (1f / 0.955f);
        if (norm <= 0f) return 0f;
        if (norm > 1f) norm = 1f;
        return norm * playEnergy * ampScale;
    }

    private void fillSymSpectrum(int n, float ampScale, boolean catEar, float earStrength) {
        int half = n / 2;
        for (int i = 0; i < n; i++) {
            int dIdx = (i <= half) ? i : (n - i);
            float u = dIdx / (float) half;
            float fBin;
            float shapeBoost = 1f;
            if (catEar) {
                if (u <= 0.23f) {
                    fBin = 4.2f - 3.2f * (u / 0.23f);
                } else {
                    fBin = 1.0f + ((u - 0.23f) / 0.77f) * (BINS - 2.5f);
                }
                float du = (u - 0.23f) / 0.135f;
                shapeBoost = 1f + earStrength * (float) Math.exp(-du * du);
                float dv = u / 0.115f;
                shapeBoost *= 1f - 0.68f * (float) Math.exp(-dv * dv);
            } else {
                fBin = u * (BINS - 1.5f);
            }
            ringRaw[i] = Math.min(1.35f, sampleRealBin(fBin, ampScale) * shapeBoost);
        }
        for (int i = 0; i < n; i++) {
            int prev = (i == 0) ? (n - 1) : (i - 1);
            int next = (i + 1 == n) ? 0 : (i + 1);
            ringVal[i] = 0.22f * ringRaw[prev] + 0.56f * ringRaw[i] + 0.22f * ringRaw[next];
        }
        for (int i = 0; i < n; i++) {
            int prev = (i == 0) ? (n - 1) : (i - 1);
            int next = (i + 1 == n) ? 0 : (i + 1);
            ringRaw[i] = 0.20f * ringVal[prev] + 0.60f * ringVal[i] + 0.20f * ringVal[next];
        }
        System.arraycopy(ringRaw, 0, ringVal, 0, n);
    }

    private void buildClosedSmoothPath(Path out, float[] xs, float[] ys, int n) {
        out.reset();
        float sx = (xs[n - 1] + xs[0]) * 0.5f;
        float sy = (ys[n - 1] + ys[0]) * 0.5f;
        out.moveTo(sx, sy);
        for (int i = 0; i < n; i++) {
            int next = (i + 1 == n) ? 0 : (i + 1);
            float mx = (xs[i] + xs[next]) * 0.5f;
            float my = (ys[i] + ys[next]) * 0.5f;
            out.quadTo(xs[i], ys[i], mx, my);
        }
        out.close();
    }

    private void drawSprite(Canvas c, Bitmap bmp, float cx, float cy, float rad, int alpha) {
        if (bmp == null || bmp.isRecycled() || rad <= 0.5f || alpha <= 2) return;
        int a = pAlpha(alpha);
        if (a <= 2) return;
        bitmapPaint.setAlpha(a);
        tmpRect.set(cx - rad, cy - rad, cx + rad, cy + rad);
        c.drawBitmap(bmp, null, tmpRect, bitmapPaint);
        bitmapPaint.setAlpha(255);
    }

    private Bitmap glowForColor(int col) {
        if (col == 0xFFFF2233 || col == 0xFFFF7A00 || col == 0xFFFF6A00 || col == 0xFFFF5E7E) return glowFireBmp;
        if (col == 0xFFFFE600 || col == 0xFFFFD43B) return glowGoldBmp;
        if (col == 0xFF38FF72 || col == 0xFF00FFA3) return glowGreenBmp;
        if (col == 0xFF8C52FF || col == 0xFF9B4DFF || col == 0xFF8E44FF) return glowVioletBmp;
        if (col == 0xFFFF2EDB || col == 0xFFFF2A85 || col == 0xFFFF42B8) return glowPinkBmp;
        return glowCyanBmp;
    }

    private void drawTrackPulseRing(Canvas c, float cx, float cy, float maxR, long sinceTrack, int col, int w, boolean hasBg) {
        if (sinceTrack < 0L || sinceTrack >= 560L) return;
        float u = sinceTrack / 560f;
        float r = maxR * (0.28f + 0.72f * u);
        if (hasBg && cx + r > w * 0.46f) r = Math.max(8f, w * 0.46f - cx);
        int a = pAlpha((int) ((1f - u) * (isNight ? 130f : 168f)));
        if (a <= 4) return;
        strokePaint.setShader(null);
        strokePaint.setStrokeWidth(3.2f * (1f - u * 0.5f));
        strokePaint.setColor(MusicFxLogic.withAlpha(col, a));
        c.drawCircle(cx, cy, r, strokePaint);
    }

    private void spawnNeonBurst(float cx, float cy, float spawnR, int count, float minSpd, float maxSpd,
                                float minSz, float maxSz, float minLife, float maxLife, int[] palette) {
        int palLen = palette.length;
        for (int k = 0; k < count; k++) {
            int idx = npCursor;
            npCursor = (npCursor + 1) % PART_MAX;
            float ang = modeRng.nextFloat() * 6.2831853f;
            float ca = (float) Math.cos(ang);
            float sa = (float) Math.sin(ang);
            float spd = minSpd + modeRng.nextFloat() * (maxSpd - minSpd);
            float rOff = spawnR * (0.90f + modeRng.nextFloat() * 0.22f);
            npX[idx] = cx + ca * rOff;
            npY[idx] = cy + sa * rOff;
            npVx[idx] = ca * spd;
            npVy[idx] = sa * spd;
            npSz[idx] = minSz + modeRng.nextFloat() * (maxSz - minSz);
            npAng[idx] = modeRng.nextFloat() * 6.2831853f;
            npSpin[idx] = (modeRng.nextBoolean() ? 1f : -1f) * (1.8f + modeRng.nextFloat() * 3.4f);
            float life = minLife + modeRng.nextFloat() * (maxLife - minLife);
            npMaxLife[idx] = life;
            npLife[idx] = life;
            npCol[idx] = palette[modeRng.nextInt(palLen)];
        }
    }

    /** Cập nhật & vẽ hạt pool chung (shapeKind: 0=tam giác neon, 1=mảnh vỡ nhật thực, 2=chấm sáng). */
    private void updateAndDrawNeonParticles(Canvas c, int w, int h, float dt, int tier,
                                            int maxVisible, int shapeKind, boolean hasBg) {
        int lim = Math.min(PART_MAX, MusicFxLogic.particleCount(speedKmh, maxVisible));
        float stepScale = (tier == MusicFxLogic.TIER_MINIMAL) ? 0.20f
                : Math.max(0.18f, MusicFxLogic.partyMotionScale(speedKmh) * (0.35f + 0.95f * smoothTotalEnergy));
        boolean anyAlive = false;
        strokePaint.setShader(null);
        fillPaint.setShader(null);

        for (int i = 0; i < PART_MAX; i++) {
            float life = npLife[i];
            if (life <= 0f) continue;
            life -= dt * (playing ? 1f : 2.1f);
            if (life <= 0f) {
                npLife[i] = 0f;
                continue;
            }
            npLife[i] = life;
            anyAlive = true;
            if (tier != MusicFxLogic.TIER_MINIMAL) {
                npX[i] += npVx[i] * dt * stepScale;
                npY[i] += npVy[i] * dt * stepScale;
                npVx[i] *= (1f - Math.min(0.4f, dt * 1.15f));
                npVy[i] *= (1f - Math.min(0.4f, dt * 1.15f));
                npAng[i] += npSpin[i] * dt * stepScale;
            }
            if (i >= lim) continue;
            float px = npX[i], py = npY[i];
            if (px < -16f || px > w + 16f || py < -16f || py > h + 16f) {
                npLife[i] = 0f;
                continue;
            }
            float norm = life / Math.max(0.05f, npMaxLife[i]);
            float fade = norm < 0.7f ? (norm / 0.7f) : ((1f - norm) / 0.3f + 0.55f);
            if (fade > 1f) fade = 1f;
            fade *= faceZoneScale(px, py, w, h, hasBg);

            int col = npCol[i];
            int al = pAlpha((int) (fade * (isNight ? 204f : 240f)));
            if (al <= 4) continue;
            float sz = npSz[i] * (0.55f + 0.45f * norm);

            if (shapeKind == 0) {
                float a = npAng[i];
                triPath.reset();
                for (int v = 0; v < 3; v++) {
                    double va = a + v * 2.0943951;
                    float vx = px + (float) Math.cos(va) * sz;
                    float vy = py + (float) Math.sin(va) * sz;
                    if (v == 0) triPath.moveTo(vx, vy); else triPath.lineTo(vx, vy);
                }
                triPath.close();
                fillPaint.setColor(MusicFxLogic.withAlpha(col, (int) (al * 0.42f)));
                c.drawPath(triPath, fillPaint);
                strokePaint.setStrokeWidth(1.5f);
                strokePaint.setColor(MusicFxLogic.withAlpha(col, al));
                c.drawPath(triPath, strokePaint);
                drawSprite(c, glowForColor(col), px, py, sz * 1.65f, (int) (al * 0.46f));
            } else if (shapeKind == 1) {
                float vx = npVx[i], vy = npVy[i];
                float vLen = (float) Math.hypot(vx, vy);
                float dx = vLen > 0.1f ? (vx / vLen) : (float) Math.cos(npAng[i]);
                float dy = vLen > 0.1f ? (vy / vLen) : (float) Math.sin(npAng[i]);
                float nx = -dy, ny = dx;
                float len = sz * 2.0f;
                float wid = sz * 0.56f;
                triPath.reset();
                triPath.moveTo(px + dx * len, py + dy * len);
                triPath.lineTo(px + nx * wid, py + ny * wid);
                triPath.lineTo(px - dx * len * 0.7f, py - dy * len * 0.7f);
                triPath.lineTo(px - nx * wid, py - ny * wid);
                triPath.close();
                fillPaint.setColor(MusicFxLogic.withAlpha(col, al));
                c.drawPath(triPath, fillPaint);
                drawSprite(c, glowForColor(col), px, py, sz * 1.85f, (int) (al * 0.50f));
            } else {
                fillPaint.setColor(MusicFxLogic.withAlpha(col, al));
                c.drawCircle(px, py, Math.max(1.3f, sz * 0.46f), fillPaint);
                drawSprite(c, glowForColor(col), px, py, sz * 1.55f, (int) (al * 0.40f));
            }
        }
        neonParticlesAlive = anyAlive;
    }

    private void drawCenterDarkDisc(Canvas c, float discR, Shader rimShader, int fallbackRimCol, boolean withNote) {
        fillPaint.setShader(null);
        fillPaint.setColor(MusicFxLogic.withAlpha(0xFF05060C, pAlpha(isNight ? 204 : 252)));
        c.drawCircle(0f, 0f, discR, fillPaint);
        fillPaint.setColor(MusicFxLogic.withAlpha(0xFF0B0D18, pAlpha(isNight ? 185 : 225)));
        c.drawCircle(0f, 0f, discR * 0.84f, fillPaint);
        fillPaint.setColor(MusicFxLogic.withAlpha(0xFF04050A, pAlpha(isNight ? 204 : 250)));
        c.drawCircle(0f, 0f, discR * 0.78f, fillPaint);

        if (rimShader != null) {
            strokePaint.setShader(rimShader);
            strokePaint.setStrokeWidth(2.6f);
            strokePaint.setAlpha(pAlpha(isNight ? 204 : 244));
            c.drawCircle(0f, 0f, discR, strokePaint);
            strokePaint.setShader(null);
            strokePaint.setAlpha(255);
        } else {
            strokePaint.setShader(null);
            strokePaint.setStrokeWidth(2.2f);
            strokePaint.setColor(MusicFxLogic.withAlpha(fallbackRimCol, pAlpha(isNight ? 190 : 230)));
            c.drawCircle(0f, 0f, discR, strokePaint);
        }
        if (withNote && discR >= 16f) {
            drawCenterMusicNote(c, discR * 0.36f, pAlpha(isNight ? 198 : 236));
        }
    }

    private void drawCenterMusicNote(Canvas c, float s, int alpha) {
        int glowCol = MusicFxLogic.withAlpha(0xFF00F5FF, (int) (alpha * 0.46f));
        int coreCol = MusicFxLogic.withAlpha(0xFFEAFBFF, alpha);
        float lx = -s * 0.42f, ly = s * 0.50f;
        float rx = s * 0.44f, ry = s * 0.34f;
        float rxHead = s * 0.28f, ryHead = s * 0.21f;

        fillPaint.setShader(null);
        fillPaint.setColor(coreCol);
        tmpRect.set(lx - rxHead, ly - ryHead, lx + rxHead, ly + ryHead);
        c.drawOval(tmpRect, fillPaint);
        tmpRect.set(rx - rxHead, ry - ryHead, rx + rxHead, ry + ryHead);
        c.drawOval(tmpRect, fillPaint);

        float stemLTop = -s * 0.56f;
        float stemRTop = -s * 0.72f;
        float stemLX = lx + rxHead * 0.82f;
        float stemRX = rx + rxHead * 0.82f;

        strokePaint.setShader(null);
        strokePaint.setStrokeWidth(Math.max(2.6f, s * 0.24f));
        strokePaint.setColor(glowCol);
        c.drawLine(stemLX, ly, stemLX, stemLTop, strokePaint);
        c.drawLine(stemRX, ry, stemRX, stemRTop, strokePaint);
        c.drawLine(stemLX, stemLTop, stemRX, stemRTop, strokePaint);

        strokePaint.setStrokeWidth(Math.max(1.6f, s * 0.13f));
        strokePaint.setColor(coreCol);
        c.drawLine(stemLX, ly, stemLX, stemLTop, strokePaint);
        c.drawLine(stemRX, ry, stemRX, stemRTop, strokePaint);
        strokePaint.setStrokeWidth(Math.max(2.4f, s * 0.22f));
        c.drawLine(stemLX, stemLTop, stemRX, stemRTop, strokePaint);
    }

    /** Bán kính tối đa an toàn cho các hiệu ứng tâm trái (cx ≈ 27% w) để không chạm vùng mặt x > 45%. */
    private float leftAnchorMaxR(int w, int h, boolean hasBg) {
        return hasBg ? Math.min(w * 0.178f, h * 0.44f) : Math.min(w * 0.36f, h * 0.45f);
    }

    // ───────────────────────────── MODE_OFF (-1): Sóng cột tĩnh nhẹ ─────────────────────────────

    private void drawOffCalmBars(Canvas c, int w, int h) {
        fillPaint.setShader(null);
        fillPaint.setColor(MusicFxLogic.withAlpha(0xFF080B14, pAlpha(isNight ? 180 : 215)));
        c.drawRoundRect(fullRect, RADIUS_PX, RADIUS_PX, fillPaint);

        float padX = 22f;
        float availW = w - padX * 2f;
        float gap = 6f;
        float bw = Math.max(6f, (availW - gap * (BINS - 1)) / BINS);
        float baseY = h * 0.78f;
        float maxH = h * 0.30f;
        for (int i = 0; i < BINS; i++) {
            float bh = Math.max(bw, curLevels[i] * maxH);
            float x0 = padX + i * (bw + gap);
            tmpRect.set(x0, baseY - bh, x0 + bw, baseY);
            fillPaint.setColor(MusicFxLogic.withAlpha(i % 5 == 2 ? amber : accent, pAlpha(isNight ? 120 : 145)));
            c.drawRoundRect(tmpRect, bw * 0.5f, bw * 0.5f, fillPaint);
        }
    }

    // ───────────────────────────── FX 1: Tai mèo neon ─────────────────────────────

    private void drawFx01CatEars(Canvas c, int w, int h, float dt, long now, float ampScale, int tier, long sinceTrack) {
        boolean hasBg = drawLivingBackground(c, w, h, now, false);
        float cx = hasBg ? (w * 0.27f) : (w * 0.50f);
        float cy = h * 0.50f;
        float maxR = leftAnchorMaxR(w, h, hasBg);
        float beat = beatTracker.getBeatPulse();
        float flash = beatTracker.getFlashPulse();
        float baseR = maxR * (0.44f + 0.035f * beat * ampScale);
        float maxExc = maxR * 0.54f;

        fillSymSpectrum(RING_72, ampScale, true, 0.48f);

        if (beatTriggeredThisFrame && tier != MusicFxLogic.TIER_MINIMAL) {
            int burstN = (tier == MusicFxLogic.TIER_FULL) ? 7 : 4;
            spawnNeonBurst(cx, cy, baseR * 1.15f, burstN, 48f, 126f, 4.5f, 9.5f, 0.75f, 1.45f, PAL_CAT);
        }

        float auraR = baseR * (1.88f + 0.22f * beat + 0.14f * smoothTotalEnergy);
        drawSprite(c, glowVioletBmp, cx - baseR * 0.18f, cy - baseR * 0.12f, auraR,
                (int) ((isNight ? 84f : 104f) + 46f * beat + 22f * flash));
        drawSprite(c, glowCyanBmp, cx - baseR * 0.24f, cy + baseR * 0.14f, auraR * 0.85f,
                (int) ((isNight ? 66f : 82f) + 34f * beat));
        drawSprite(c, glowPinkBmp, cx + baseR * 0.20f, cy + baseR * 0.10f, auraR * 0.85f,
                (int) ((isNight ? 66f : 82f) + 34f * beat));

        c.save();
        c.translate(cx, cy);

        int ptr = 0;
        for (int i = 0; i < RING_72; i++) {
            float v = ringVal[i];
            float cos = cos72[i], sin = sin72[i];
            float r0 = baseR + 2f;
            float r1 = r0 + 2.8f + v * maxExc * 0.70f;
            linesAll[ptr++] = cos * r0;
            linesAll[ptr++] = sin * r0;
            linesAll[ptr++] = cos * r1;
            linesAll[ptr++] = sin * r1;

            float rOuter = baseR + 5.8f + v * maxExc;
            ptX[i] = cos * rOuter;
            ptY[i] = sin * rOuter;
        }
        buildClosedSmoothPath(outerPath, ptX, ptY, RING_72);

        fillPaint.setShader(catSweepShader);
        fillPaint.setAlpha(pAlpha((int) ((isNight ? 40f : 50f) + 28f * smoothTotalEnergy)));
        c.drawPath(outerPath, fillPaint);
        fillPaint.setShader(null);
        fillPaint.setAlpha(255);

        strokePaint.setShader(catSweepShader);
        strokePaint.setStrokeWidth(5.6f);
        strokePaint.setAlpha(pAlpha(isNight ? 70 : 86));
        c.drawLines(linesAll, 0, ptr, strokePaint);

        strokePaint.setStrokeWidth(2.4f);
        strokePaint.setAlpha(pAlpha(isNight ? 198 : 240));
        c.drawLines(linesAll, 0, ptr, strokePaint);

        strokePaint.setStrokeWidth(11.0f);
        strokePaint.setAlpha(pAlpha((int) ((isNight ? 66f : 82f) + 24f * beat)));
        c.drawPath(outerPath, strokePaint);

        strokePaint.setStrokeWidth(4.5f);
        strokePaint.setAlpha(pAlpha(isNight ? 198 : 242));
        c.drawPath(outerPath, strokePaint);

        strokePaint.setShader(null);
        strokePaint.setStrokeWidth(1.9f);
        strokePaint.setColor(MusicFxLogic.withAlpha(0xFFEAFBFF, pAlpha((int) ((isNight ? 188f : 230f) + 20f * flash))));
        c.drawPath(outerPath, strokePaint);

        drawCenterDarkDisc(c, baseR * 0.94f, catSweepShader, 0xFF00F5FF, true);
        c.restore();

        updateAndDrawNeonParticles(c, w, h, dt, tier, 36, 0, hasBg);
        drawTrackPulseRing(c, cx, cy, maxR * 1.05f, sinceTrack, 0xFF00F5FF, w, hasBg);
    }

    // ───────────────────────────── FX 2: Vòng phổ cầu vồng (120 tia) ─────────────────────────────

    private void drawFx02RainbowRing(Canvas c, int w, int h, float dt, long now, float ampScale, int tier, long sinceTrack) {
        boolean hasBg = drawLivingBackground(c, w, h, now, false);
        float cx = hasBg ? (w * 0.27f) : (w * 0.50f);
        float cy = h * 0.50f;
        float maxR = leftAnchorMaxR(w, h, hasBg);
        float beat = beatTracker.getBeatPulse();
        float flash = beatTracker.getFlashPulse();
        float baseR = maxR * (0.42f + 0.030f * beat * ampScale);
        float maxRay = maxR * 0.55f;

        fillSymSpectrum(RING_120, ampScale, false, 0f);

        if (beatTriggeredThisFrame && tier != MusicFxLogic.TIER_MINIMAL) {
            int burstN = (tier == MusicFxLogic.TIER_FULL) ? 7 : 4;
            spawnNeonBurst(cx, cy, baseR * 1.24f, burstN, 42f, 112f, 3.2f, 6.2f, 0.55f, 1.05f, PAL_RAINBOW);
        }

        float haloR = baseR * (1.82f + 0.20f * beat);
        drawSprite(c, glowCyanBmp, cx - baseR * 0.16f, cy - baseR * 0.14f, haloR,
                (int) ((isNight ? 68f : 86f) + 34f * beat));
        drawSprite(c, glowPinkBmp, cx + baseR * 0.18f, cy + baseR * 0.12f, haloR * 0.92f,
                (int) ((isNight ? 68f : 86f) + 34f * beat + 18f * flash));

        c.save();
        c.translate(cx, cy);

        int allPtr = 0, thinPtr = 0, medPtr = 0, thickPtr = 0;
        for (int i = 0; i < RING_120; i++) {
            float v = ringVal[i];
            float cos = cos120[i], sin = sin120[i];
            float r0 = baseR + 2.5f;
            float len = 3.2f + v * maxRay * rayScale120[i];
            if (len > maxRay) len = maxRay;
            float r1 = r0 + len;
            float x0 = cos * r0, y0 = sin * r0;
            float x1 = cos * r1, y1 = sin * r1;

            linesAll[allPtr++] = x0; linesAll[allPtr++] = y0;
            linesAll[allPtr++] = x1; linesAll[allPtr++] = y1;

            int bucket = rayBucket120[i];
            if (bucket == 0) {
                linesThin[thinPtr++] = x0; linesThin[thinPtr++] = y0;
                linesThin[thinPtr++] = x1; linesThin[thinPtr++] = y1;
            } else if (bucket == 1) {
                linesMed[medPtr++] = x0; linesMed[medPtr++] = y0;
                linesMed[medPtr++] = x1; linesMed[medPtr++] = y1;
            } else {
                linesThick[thickPtr++] = x0; linesThick[thickPtr++] = y0;
                linesThick[thickPtr++] = x1; linesThick[thickPtr++] = y1;
            }
        }

        strokePaint.setShader(rainbowSweepShader);
        strokePaint.setStrokeWidth(6.6f);
        strokePaint.setAlpha(pAlpha((int) ((isNight ? 60f : 78f) + 24f * beat)));
        c.drawLines(linesAll, 0, allPtr, strokePaint);

        if (thinPtr > 0) {
            strokePaint.setStrokeWidth(1.45f);
            strokePaint.setAlpha(pAlpha(isNight ? 180 : 220));
            c.drawLines(linesThin, 0, thinPtr, strokePaint);
        }
        if (medPtr > 0) {
            strokePaint.setStrokeWidth(2.6f);
            strokePaint.setAlpha(pAlpha(isNight ? 198 : 238));
            c.drawLines(linesMed, 0, medPtr, strokePaint);
        }
        if (thickPtr > 0) {
            strokePaint.setStrokeWidth(4.0f);
            strokePaint.setAlpha(pAlpha(isNight ? 204 : 252));
            c.drawLines(linesThick, 0, thickPtr, strokePaint);
        }

        // Chỉ nhấn trắng sắc nét ở đầu tia, giữ nguyên màu cầu vồng trên toàn vòng (kể cả đỉnh trên)
        int tipPtr = 0;
        for (int i = 0; i < RING_120; i++) {
            float v = ringVal[i];
            float len = 3.2f + v * maxRay * rayScale120[i];
            if (len > maxRay) len = maxRay;
            if (len <= 7.0f) continue;
            float cos = cos120[i], sin = sin120[i];
            float r1 = baseR + 2.5f + len;
            float tipLen = Math.min(5.5f, len * 0.28f);
            float rTip0 = r1 - tipLen;
            linesAll[tipPtr++] = cos * rTip0;
            linesAll[tipPtr++] = sin * rTip0;
            linesAll[tipPtr++] = cos * r1;
            linesAll[tipPtr++] = sin * r1;
        }
        if (tipPtr > 0) {
            strokePaint.setShader(null);
            strokePaint.setStrokeWidth(2.0f);
            strokePaint.setColor(MusicFxLogic.withAlpha(0xFFF6FCFF, pAlpha(isNight ? 185 : 235)));
            c.drawLines(linesAll, 0, tipPtr, strokePaint);
            strokePaint.setShader(rainbowSweepShader);
        }

        strokePaint.setStrokeWidth(2.0f);
        strokePaint.setAlpha(pAlpha(isNight ? 192 : 235));
        c.drawCircle(0f, 0f, baseR + 1.5f, strokePaint);
        strokePaint.setShader(null);
        strokePaint.setAlpha(255);

        drawCenterDarkDisc(c, baseR * 0.94f, rainbowSweepShader, 0xFF00F0D4, false);
        c.restore();

        updateAndDrawNeonParticles(c, w, h, dt, tier, 28, 2, hasBg);
        drawTrackPulseRing(c, cx, cy, maxR * 1.05f, sinceTrack, 0xFF00F0D4, w, hasBg);
    }

    // ───────────────────────────── FX 3: Nhật thực (quầng lửa cầu vồng + mảnh vỡ) ─────────────────────────────

    private void drawFx03Eclipse(Canvas c, int w, int h, float dt, long now, float ampScale, int tier, long sinceTrack) {
        boolean hasBg = drawLivingBackground(c, w, h, now, false);
        float cx = hasBg ? (w * 0.27f) : (w * 0.50f);
        float cy = h * 0.50f;
        float maxR = leftAnchorMaxR(w, h, hasBg);
        float beat = beatTracker.getBeatPulse();
        float flash = beatTracker.getFlashPulse();
        float discR = maxR * (0.45f + 0.028f * beat * ampScale);
        float maxFlame = maxR * 0.52f;

        fillSymSpectrum(RING_72, ampScale, false, 0f);

        if (beatTriggeredThisFrame && tier != MusicFxLogic.TIER_MINIMAL) {
            int burstN = (tier == MusicFxLogic.TIER_FULL) ? 10 : 5;
            spawnNeonBurst(cx, cy, discR * 1.08f, burstN, 62f, 158f, 4.0f, 8.5f, 0.55f, 1.15f, PAL_ECLIPSE);
        }

        float glowR = discR * (2.05f + 0.24f * beat + 0.16f * smoothTotalEnergy);
        drawSprite(c, glowFireBmp, cx, cy - discR * 0.20f, glowR,
                (int) ((isNight ? 96f : 118f) + 48f * beat + 20f * flash));
        drawSprite(c, glowGoldBmp, cx + discR * 0.22f, cy + discR * 0.08f, glowR * 0.88f,
                (int) ((isNight ? 76f : 96f) + 38f * beat));
        drawSprite(c, glowGreenBmp, cx - discR * 0.22f, cy + discR * 0.18f, glowR * 0.82f,
                (int) ((isNight ? 70f : 88f) + 34f * beat));

        c.save();
        c.translate(cx, cy);
        float rotDeg = (tier == MusicFxLogic.TIER_MINIMAL) ? 0f : ((motionRotSec * 16f) % 360f);
        c.rotate(rotDeg);

        for (int i = 0; i < RING_72; i++) {
            float r = discR + 4.8f + ringVal[i] * maxFlame;
            ptX[i] = cos72[i] * r;
            ptY[i] = sin72[i] * r;
        }
        buildClosedSmoothPath(outerPath, ptX, ptY, RING_72);

        fillPaint.setShader(eclipseSweepShader);
        fillPaint.setAlpha(pAlpha((int) ((isNight ? 62f : 80f) + 36f * smoothTotalEnergy + 22f * beat)));
        c.drawPath(outerPath, fillPaint);
        fillPaint.setShader(null);
        fillPaint.setAlpha(255);

        strokePaint.setShader(eclipseSweepShader);
        strokePaint.setStrokeWidth(13.5f);
        strokePaint.setAlpha(pAlpha((int) ((isNight ? 72f : 92f) + 30f * beat)));
        c.drawPath(outerPath, strokePaint);

        int ptr = 0;
        for (int i = 0; i < RING_72; i++) {
            float v = ringVal[i];
            float rMid = discR + 2.8f + v * maxFlame * 0.62f;
            ptX[i] = cos72[i] * rMid;
            ptY[i] = sin72[i] * rMid;

            float r0 = discR + 1.5f;
            float r1 = discR + 3.2f + v * maxFlame * 0.92f;
            linesAll[ptr++] = cos72[i] * r0;
            linesAll[ptr++] = sin72[i] * r0;
            linesAll[ptr++] = cos72[i] * r1;
            linesAll[ptr++] = sin72[i] * r1;
        }
        buildClosedSmoothPath(auxPath1, ptX, ptY, RING_72);

        strokePaint.setStrokeWidth(5.0f);
        strokePaint.setAlpha(pAlpha(isNight ? 88 : 110));
        c.drawLines(linesAll, 0, ptr, strokePaint);

        strokePaint.setStrokeWidth(2.1f);
        strokePaint.setAlpha(pAlpha(isNight ? 192 : 234));
        c.drawLines(linesAll, 0, ptr, strokePaint);

        strokePaint.setStrokeWidth(5.4f);
        strokePaint.setAlpha(pAlpha(isNight ? 198 : 242));
        c.drawPath(auxPath1, strokePaint);

        strokePaint.setStrokeWidth(3.0f + 1.0f * beat);
        strokePaint.setAlpha(pAlpha(isNight ? 204 : 252));
        c.drawCircle(0f, 0f, discR + 1.5f, strokePaint);

        strokePaint.setShader(null);
        strokePaint.setStrokeWidth(1.6f);
        strokePaint.setColor(MusicFxLogic.withAlpha(0xFFFFF8D6, pAlpha((int) ((isNight ? 180f : 232f) + 22f * flash))));
        c.drawCircle(0f, 0f, discR + 0.8f, strokePaint);

        fillPaint.setShader(null);
        fillPaint.setColor(MusicFxLogic.withAlpha(0xFF030306, pAlpha(isNight ? 204 : 255)));
        c.drawCircle(0f, 0f, discR, fillPaint);
        c.drawCircle(0f, 0f, discR * 0.94f, fillPaint);
        c.restore();

        updateAndDrawNeonParticles(c, w, h, dt, tier, 44, 1, hasBg);
        drawTrackPulseRing(c, cx, cy, maxR * 1.05f, sinceTrack, 0xFFFF7A00, w, hasBg);
    }

    // ───────────────────────────── FX 4: Đĩa than neon (đĩa quay + tia quanh) ─────────────────────────────

    private void drawFx04VinylNeon(Canvas c, int w, int h, float dt, long now, float ampScale, int tier, long sinceTrack) {
        boolean hasBg = drawLivingBackground(c, w, h, now, false);
        float cx = hasBg ? (w * 0.27f) : (w * 0.50f);
        float cy = h * 0.50f;
        float maxR = leftAnchorMaxR(w, h, hasBg);
        float beat = beatTracker.getBeatPulse();
        float flash = beatTracker.getFlashPulse();

        // Tốc độ xoay đĩa theo năng lượng thật & an toàn tốc độ (≥ 80 km/h đứng yên)
        float spinScale = MusicFxLogic.vinylSpinScale(speedKmh);
        float targetVel = (playing && spinScale > 0f) ? ((26f + 68f * smoothTotalEnergy) * spinScale) : 0f;
        vinylVelDeg += (targetVel - vinylVelDeg) * Math.min(1f, dt * 4.5f);
        if (Math.abs(vinylVelDeg) < 0.2f && targetVel == 0f) vinylVelDeg = 0f;
        vinylAngleDeg = (vinylAngleDeg + vinylVelDeg * dt) % 360f;

        float discR = maxR * (0.56f + 0.024f * beat * ampScale);
        float maxRay = maxR * 0.40f;

        if (beatTriggeredThisFrame && tier != MusicFxLogic.TIER_MINIMAL) {
            spawnNeonBurst(cx, cy, discR * 1.05f, tier == MusicFxLogic.TIER_FULL ? 6 : 3,
                    36f, 96f, 3.0f, 5.5f, 0.55f, 1.05f, PAL_CAT);
        }

        // Hào quang neon quanh đĩa
        drawSprite(c, glowCyanBmp, cx - discR * 0.20f, cy - discR * 0.12f, discR * (1.72f + 0.16f * beat),
                (int) ((isNight ? 72f : 92f) + 38f * beat));
        drawSprite(c, glowPinkBmp, cx + discR * 0.20f, cy + discR * 0.14f, discR * (1.62f + 0.16f * beat),
                (int) ((isNight ? 68f : 86f) + 36f * beat + 18f * flash));

        // 64 tia phổ dày quanh đĩa than (gom 2 lần drawLines)
        c.save();
        c.translate(cx, cy);
        int ptr = 0;
        for (int i = 0; i < VINYL_RAYS; i++) {
            float ang = -1.5707963f + (i * 6.2831853f) / VINYL_RAYS;
            float cos = (float) Math.cos(ang);
            float sin = (float) Math.sin(ang);
            int mirrorI = i < (VINYL_RAYS / 2) ? i : (VINYL_RAYS - 1 - i);
            float fBin = (mirrorI / (float) (VINYL_RAYS / 2)) * (BINS - 1.5f);
            float v = sampleRealBin(fBin, ampScale);
            float r0 = discR + 3.5f;
            float r1 = r0 + 3.5f + v * maxRay;
            linesAll[ptr++] = cos * r0;
            linesAll[ptr++] = sin * r0;
            linesAll[ptr++] = cos * r1;
            linesAll[ptr++] = sin * r1;
        }
        strokePaint.setShader(vinylSweepShader);
        strokePaint.setStrokeWidth(7.0f);
        strokePaint.setAlpha(pAlpha((int) ((isNight ? 64f : 82f) + 26f * beat)));
        c.drawLines(linesAll, 0, ptr, strokePaint);

        strokePaint.setStrokeWidth(2.8f);
        strokePaint.setAlpha(pAlpha(isNight ? 200 : 244));
        c.drawLines(linesAll, 0, ptr, strokePaint);

        // Vòng phát sáng ôm sát đĩa
        strokePaint.setStrokeWidth(3.0f + 1.2f * beat);
        strokePaint.setAlpha(pAlpha(isNight ? 204 : 248));
        c.drawCircle(0f, 0f, discR + 2f, strokePaint);
        strokePaint.setShader(null);
        strokePaint.setAlpha(255);

        // Đĩa than neon xoay mượt
        if (vinylBmp != null && !vinylBmp.isRecycled()) {
            c.save();
            c.rotate(vinylAngleDeg);
            bitmapPaint.setAlpha(pAlpha(isNight ? 204 : 252));
            tmpRect.set(-discR, -discR, discR, discR);
            c.drawBitmap(vinylBmp, null, tmpRect, bitmapPaint);
            bitmapPaint.setAlpha(255);
            c.restore();
        }

        // Cần kim đĩa than neon ở góc trên trái đĩa (rung nhẹ theo bass)
        float armPivotX = -discR * 0.96f;
        float armPivotY = -discR * 0.88f;
        float armTipX = -discR * 0.34f + smoothBass * 3.5f * ampScale;
        float armTipY = -discR * 0.08f + beat * 3.0f * ampScale;
        strokePaint.setShader(null);
        strokePaint.setStrokeWidth(6.5f);
        strokePaint.setColor(MusicFxLogic.withAlpha(0xFF00F5FF, pAlpha(isNight ? 72 : 95)));
        c.drawLine(armPivotX, armPivotY, armTipX, armTipY, strokePaint);
        strokePaint.setStrokeWidth(2.6f);
        strokePaint.setColor(MusicFxLogic.withAlpha(0xFFEAFBFF, pAlpha(isNight ? 196 : 240)));
        c.drawLine(armPivotX, armPivotY, armTipX, armTipY, strokePaint);

        fillPaint.setShader(null);
        fillPaint.setColor(MusicFxLogic.withAlpha(0xFFFF2EDB, pAlpha(isNight ? 200 : 245)));
        c.drawCircle(armPivotX, armPivotY, 6.0f, fillPaint);
        c.drawCircle(armTipX, armTipY, 4.2f, fillPaint);
        c.restore();

        updateAndDrawNeonParticles(c, w, h, dt, tier, 24, 2, hasBg);
        drawTrackPulseRing(c, cx, cy, maxR * 1.05f, sinceTrack, 0xFF00E5FF, w, hasBg);
    }

    // ───────────────────────────── FX 5: Cánh sóng (3 lớp nửa trái, cánh phải thấp sát đáy) ─────────────────────────────

    private void drawFx05WaveWings(Canvas c, int w, int h, long now, float ampScale, int tier, long sinceTrack) {
        boolean hasBg = drawLivingBackground(c, w, h, now, true);
        float cx = hasBg ? (w * 0.24f) : (w * 0.50f);
        float cy = hasBg ? (h * 0.54f) : (h * 0.50f);
        float beat = beatTracker.getBeatPulse();
        float flash = beatTracker.getFlashPulse();

        // Lõi phát sáng trung tâm cánh sóng
        float coreR = Math.min(w, h) * (0.10f + 0.032f * smoothBass * ampScale + 0.025f * beat);
        drawSprite(c, glowPinkBmp, cx, cy, coreR * 3.8f, (int) ((isNight ? 110f : 138f) + 52f * beat));
        drawSprite(c, glowCyanBmp, cx, cy, coreR * 2.4f, (int) ((isNight ? 128f : 162f) + 46f * flash));

        float maxHalfH = h * (hasBg ? 0.36f : 0.40f);
        float floorCenterY = h * 0.935f; // cánh phải sát đáy, không che mặt người
        float rightSpan = w - cx;
        int totalPts = WING_PTS * 2 + 1;

        // Nối liền 1 đường cong mượt liên tục từ mép trái -> tâm cx -> mép phải (không gãy bậc tại tâm)
        for (int l = 0; l < 3; l++) {
            float lScale = WING_H_SCALE[l];
            float ph = animTimeSec * (1.25f + l * 0.35f) + WING_PHASE[l];

            for (int j = 0; j < totalPts; j++) {
                float x;
                float u;
                float midY;
                float hh;
                if (j <= WING_PTS) {
                    // Cánh trái: u = 0 tại tâm cx, u = 1 tại x = 0
                    u = (WING_PTS - j) / (float) WING_PTS;
                    x = cx * (1f - u);
                    float fBin = u * (BINS - 2f);
                    float spec = sampleRealBin(fBin, ampScale);
                    float ripple = 1f + 0.14f * (float) Math.sin(u * 5.2f - ph) * playEnergy;
                    float env = (0.58f + 0.42f * (float) Math.sin(u * Math.PI)) * (1f - 0.72f * u * u);
                    midY = cy;
                    hh = (6f + (0.14f + 0.86f * spec) * maxHalfH * env * ripple) * lScale;
                } else {
                    // Cánh phải: u = 0 tại tâm cx, u = 1 tại x = w (khớp chính xác độ cao & độ dốc tại u = 0)
                    u = (j - WING_PTS) / (float) WING_PTS;
                    x = cx + rightSpan * u;
                    float fBin = u * (BINS - 2f);
                    float spec = sampleRealBin(fBin, ampScale);
                    float ripple = 1f + 0.14f * (float) Math.sin(u * 5.2f - ph) * playEnergy;
                    if (hasBg) {
                        float dropT = Math.min(1f, u / 0.30f);
                        float easeDrop = dropT * dropT * (3f - 2f * dropT);
                        midY = cy + (floorCenterY - cy) * easeDrop;
                        float localMax = maxHalfH * (1f - easeDrop) + (h * 0.055f) * easeDrop;
                        float env = (0.58f + 0.34f * (float) Math.sin(u * Math.PI * 0.90f)) * (1f - 0.38f * u * u);
                        float baseMin = 6f * (1f - easeDrop) + 4.5f * easeDrop;
                        hh = (baseMin + (0.14f + 0.86f * spec) * localMax * env * ripple) * lScale;
                        if (x > w * 0.44f && midY - hh < h * 0.86f) {
                            hh = Math.max(3f, midY - h * 0.86f);
                        }
                    } else {
                        midY = cy;
                        float env = (0.58f + 0.42f * (float) Math.sin(u * Math.PI)) * (1f - 0.72f * u * u);
                        hh = (6f + (0.14f + 0.86f * spec) * maxHalfH * env * ripple) * lScale;
                    }
                }
                ptX[j] = x;
                ptY[j] = Math.max(h * 0.08f, midY - hh);
                ringRaw[j] = Math.min(h * 0.97f, midY + hh);
            }

            // Dựng đường cong mượt quadTo qua trung điểm (mép trên trái→phải, mép dưới phải→trái)
            auxPath1.reset();
            auxPath2.reset();
            auxPath1.moveTo(ptX[0], ptY[0]);
            auxPath2.moveTo(ptX[0], ptY[0]);
            for (int j = 1; j < totalPts - 1; j++) {
                float mx = (ptX[j] + ptX[j + 1]) * 0.5f;
                float my = (ptY[j] + ptY[j + 1]) * 0.5f;
                auxPath1.quadTo(ptX[j], ptY[j], mx, my);
                auxPath2.quadTo(ptX[j], ptY[j], mx, my);
            }
            auxPath1.lineTo(ptX[totalPts - 1], ptY[totalPts - 1]);
            auxPath2.lineTo(ptX[totalPts - 1], ptY[totalPts - 1]);

            auxPath1.lineTo(ptX[totalPts - 1], ringRaw[totalPts - 1]);
            for (int j = totalPts - 2; j >= 1; j--) {
                float mx = (ptX[j] + ptX[j - 1]) * 0.5f;
                float my = (ringRaw[j] + ringRaw[j - 1]) * 0.5f;
                auxPath1.quadTo(ptX[j], ringRaw[j], mx, my);
            }
            auxPath1.lineTo(ptX[0], ringRaw[0]);
            auxPath1.close();

            // Vẽ fill + glow + lõi liền mạch xuyên qua tâm
            fillPaint.setShader(wingShaders[l]);
            fillPaint.setAlpha(pAlpha(isNight ? 150 : 185));
            c.drawPath(auxPath1, fillPaint);
            fillPaint.setShader(null);
            fillPaint.setAlpha(255);

            strokePaint.setShader(null);
            strokePaint.setStrokeWidth(7.5f - l * 1.4f);
            strokePaint.setColor(MusicFxLogic.withAlpha(WING_COLS[l], pAlpha(isNight ? 68 : 88)));
            c.drawPath(auxPath1, strokePaint);
            strokePaint.setStrokeWidth(2.6f - l * 0.35f);
            strokePaint.setColor(MusicFxLogic.withAlpha(WING_COLS[l], pAlpha(isNight ? 196 : 242)));
            c.drawPath(auxPath2, strokePaint);
        }

        // Lõi tròn trắng-neon sắc nét tại tâm cánh
        fillPaint.setShader(null);
        fillPaint.setColor(MusicFxLogic.withAlpha(0xFFEAFBFF, pAlpha(isNight ? 196 : 244)));
        c.drawCircle(cx, cy, coreR * 0.55f, fillPaint);
        strokePaint.setStrokeWidth(2.4f);
        strokePaint.setColor(MusicFxLogic.withAlpha(0xFF00F5FF, pAlpha(isNight ? 200 : 244)));
        c.drawCircle(cx, cy, coreR * 0.92f, strokePaint);

        drawTrackPulseRing(c, cx, cy, h * 0.42f, sinceTrack, 0xFFFF2EDB, w, hasBg);
    }

    // ───────────────────────────── FX 6: Cột EQ neon (sát đáy hết bề ngang, phản chiếu, nắp đỉnh) ─────────────────────────────

    private void drawFx06NeonEq(Canvas c, int w, int h, float dt, long now, float ampScale, int tier) {
        boolean hasBg = drawLivingBackground(c, w, h, now, true);
        float beat = beatTracker.getBeatPulse();
        float floorY = h * (hasBg ? 0.875f : 0.78f);
        // Sát đáy ≤ 30% chiều cao khi có nền hình minh hoạ (tối đa lên tới ~0.70h)
        float maxBarH = h * (hasBg ? 0.175f : 0.48f);
        float maxRefH = h - floorY - 3f;
        float padX = 14f;
        float gap = Math.max(4f, w * 0.006f);
        float bw = Math.max(6f, (w - padX * 2f - gap * (EQ_BARS - 1)) / EQ_BARS);

        // Đường sàn neon phát sáng
        strokePaint.setShader(null);
        strokePaint.setStrokeWidth(5.5f);
        strokePaint.setColor(MusicFxLogic.withAlpha(0xFF00F5FF, pAlpha((int) ((isNight ? 62f : 82f) + 40f * beat))));
        c.drawLine(padX, floorY, w - padX, floorY, strokePaint);
        strokePaint.setStrokeWidth(1.6f);
        strokePaint.setColor(MusicFxLogic.withAlpha(0xFFEAFBFF, pAlpha(isNight ? 185 : 230)));
        c.drawLine(padX, floorY, w - padX, floorY, strokePaint);

        for (int i = 0; i < EQ_BARS; i++) {
            float fBin = (i / (float) (EQ_BARS - 1)) * (BINS - 1.5f);
            float spec = sampleRealBin(fBin, ampScale);
            // Bass nằm đầu trái phồng thêm nhẹ khi có beat
            float bassBoost = (i < 6) ? (beat * 0.18f * ampScale) : (beat * 0.07f * ampScale);
            float tgt = Math.min(1f, Math.max(0.08f, spec * 0.94f + bassBoost));
            float aRate = tgt > eqLevel[i] ? 18f : 7.5f;
            eqLevel[i] += (tgt - eqLevel[i]) * Math.min(1f, dt * aRate);
            if (eqLevel[i] > eqPeak[i]) eqPeak[i] = eqLevel[i];
            else eqPeak[i] = Math.max(eqLevel[i], eqPeak[i] - dt * 0.48f);

            int palIdx = (i * 4) / EQ_BARS;
            if (palIdx > 3) palIdx = 3;
            int col = EQ_CAP_COLS[palIdx];

            float x0 = padX + i * (bw + gap);
            float x1 = x0 + bw;
            float bh = Math.max(5f, eqLevel[i] * maxBarH);
            float topY = floorY - bh;

            // Hào quang rộng sau cột
            fillPaint.setShader(null);
            fillPaint.setColor(MusicFxLogic.withAlpha(col, pAlpha((int) ((isNight ? 46f : 60f) + 28f * eqLevel[i]))));
            tmpRect.set(x0 - 2.5f, topY - 2.5f, x1 + 2.5f, floorY);
            c.drawRoundRect(tmpRect, 5f, 5f, fillPaint);

            // Thân cột gradient neon dày
            fillPaint.setShader(eqBarShaders[palIdx]);
            fillPaint.setAlpha(255);
            tmpRect.set(x0, topY, x1, floorY - 1.5f);
            c.drawRoundRect(tmpRect, 4f, 4f, fillPaint);
            fillPaint.setShader(null);

            // Vạch đốt LED tối mảnh cho cảm giác EQ chuyên nghiệp
            fillPaint.setColor(MusicFxLogic.withAlpha(0xFF050610, pAlpha(isNight ? 130 : 150)));
            float segStep = Math.max(5.5f, maxBarH / 9f);
            for (float sy = floorY - segStep; sy > topY + 2f; sy -= segStep) {
                c.drawRect(x0, sy - 1.2f, x1, sy, fillPaint);
            }

            // Nắp đỉnh phát sáng nổi riêng
            float capY = floorY - Math.max(bh + 3f, eqPeak[i] * maxBarH + 3.5f);
            fillPaint.setColor(MusicFxLogic.withAlpha(col, pAlpha(isNight ? 120 : 155)));
            tmpRect.set(x0 - 1.5f, capY - 4.5f, x1 + 1.5f, capY + 1.5f);
            c.drawRoundRect(tmpRect, 3f, 3f, fillPaint);
            fillPaint.setColor(MusicFxLogic.withAlpha(0xFFF4FDFF, pAlpha(isNight ? 204 : 250)));
            tmpRect.set(x0, capY - 3.2f, x1, capY);
            c.drawRoundRect(tmpRect, 2f, 2f, fillPaint);

            // Phản chiếu ngược dưới sàn
            float refH = Math.min(maxRefH, bh * 0.55f);
            if (refH > 2f) {
                fillPaint.setShader(eqRefShaders[palIdx]);
                tmpRect.set(x0, floorY + 2f, x1, floorY + 2f + refH);
                c.drawRoundRect(tmpRect, 3f, 3f, fillPaint);
                fillPaint.setShader(null);
            }
        }
    }

    // ───────────────────────────── FX 7: Pháo hoa (trời nửa trái & mép trên theo beat) ─────────────────────────────

    /** Hàng phổ neon thấp sát đáy (y ≥ 0.82h, tránh mặt) cho Pháo hoa & Confetti không trống giữa hai beat. */
    private void drawBottomMiniSpectrum(Canvas c, int w, int h, float dt, float ampScale, boolean hasBg) {
        float beat = beatTracker.getBeatPulse();
        float floorY = h * 0.955f;
        float maxBarH = h * (hasBg ? 0.115f : 0.145f);
        float padX = 16f;
        float gap = Math.max(4f, w * 0.006f);
        float bw = Math.max(6f, (w - padX * 2f - gap * (EQ_BARS - 1)) / EQ_BARS);

        // Đường nền neon mảnh sát đáy
        strokePaint.setShader(null);
        strokePaint.setStrokeWidth(4.5f);
        strokePaint.setColor(MusicFxLogic.withAlpha(0xFF00F5FF, pAlpha((int) ((isNight ? 52f : 70f) + 34f * beat))));
        c.drawLine(padX, floorY, w - padX, floorY, strokePaint);
        strokePaint.setStrokeWidth(1.4f);
        strokePaint.setColor(MusicFxLogic.withAlpha(0xFFEAFBFF, pAlpha(isNight ? 165 : 210)));
        c.drawLine(padX, floorY, w - padX, floorY, strokePaint);

        for (int i = 0; i < EQ_BARS; i++) {
            float fBin = (i / (float) (EQ_BARS - 1)) * (BINS - 1.5f);
            float spec = sampleRealBin(fBin, ampScale);
            float bassBoost = (i < 6) ? (beat * 0.22f * ampScale) : (beat * 0.08f * ampScale);
            float tgt = Math.min(1f, Math.max(0.10f, spec * 0.92f + bassBoost));
            float aRate = tgt > eqLevel[i] ? 18f : 7.0f;
            eqLevel[i] += (tgt - eqLevel[i]) * Math.min(1f, dt * aRate);
            if (eqLevel[i] > eqPeak[i]) eqPeak[i] = eqLevel[i];
            else eqPeak[i] = Math.max(eqLevel[i], eqPeak[i] - dt * 0.50f);

            int palIdx = (i * 4) / EQ_BARS;
            if (palIdx > 3) palIdx = 3;
            int col = EQ_CAP_COLS[palIdx];

            float x0 = padX + i * (bw + gap);
            float x1 = x0 + bw;
            float bh = Math.max(4.5f, eqLevel[i] * maxBarH);
            float topY = floorY - bh;

            fillPaint.setShader(null);
            fillPaint.setColor(MusicFxLogic.withAlpha(col, pAlpha((int) ((isNight ? 42f : 56f) + 28f * eqLevel[i]))));
            tmpRect.set(x0 - 2.5f, topY - 2.5f, x1 + 2.5f, floorY);
            c.drawRoundRect(tmpRect, 4f, 4f, fillPaint);

            fillPaint.setColor(MusicFxLogic.withAlpha(col, pAlpha(isNight ? 168 : 210)));
            tmpRect.set(x0, topY, x1, floorY - 1.5f);
            c.drawRoundRect(tmpRect, 3.5f, 3.5f, fillPaint);

            float capY = floorY - Math.max(bh + 2.5f, eqPeak[i] * maxBarH + 3f);
            fillPaint.setColor(MusicFxLogic.withAlpha(0xFFF4FDFF, pAlpha(isNight ? 185 : 230)));
            tmpRect.set(x0, capY - 2.6f, x1, capY);
            c.drawRoundRect(tmpRect, 2f, 2f, fillPaint);
        }
    }

    private void spawnFireworkBurst(int slot, int w, int h, float ampScale, boolean hasBg, float sizeScale, int spotOffset) {
        float[] sxArr = hasBg ? FW_LEFT_X : FW_FULL_X;
        float[] syArr = hasBg ? FW_LEFT_Y : FW_FULL_Y;
        int spotIdx = (beatSeq + slot * 2 + spotOffset) % sxArr.length;
        float ox = sxArr[spotIdx] * w + (modeRng.nextFloat() - 0.5f) * w * 0.045f;
        float oy = syArr[spotIdx] * h + (modeRng.nextFloat() - 0.5f) * h * 0.035f;
        int baseCol = PAL_FESTIVAL[(beatSeq + slot * 2 + spotOffset) % PAL_FESTIVAL.length];
        int secCol = PAL_FESTIVAL[(beatSeq + slot * 2 + spotOffset + 2) % PAL_FESTIVAL.length];

        fwOriginX[slot] = ox;
        fwOriginY[slot] = oy;
        fwOriginFlash[slot] = 1.0f;
        fwOriginCol[slot] = baseCol;

        int baseIdx = slot * FW_BURST_SZ;
        boolean topEdge = hasBg && (ox > w * 0.45f);
        float spdBase = Math.min(w, h) * (topEdge ? 0.36f : 0.56f) * sizeScale * (0.78f + 0.35f * ampScale);
        for (int k = 0; k < FW_BURST_SZ; k++) {
            int idx = baseIdx + k;
            float ang = (k * 6.2831853f) / FW_BURST_SZ + (modeRng.nextFloat() - 0.5f) * 0.16f;
            // Hai tầng bán kính (vòng ngoài lớn + vòng trong dày) cho chùm pháo đa kích cỡ
            float ringMul = ((k & 1) == 0) ? (0.82f + modeRng.nextFloat() * 0.34f) : (0.44f + modeRng.nextFloat() * 0.30f);
            float spd = spdBase * ringMul;
            fwX[idx] = ox;
            fwY[idx] = oy;
            fwPx[idx] = ox;
            fwPy[idx] = oy;
            fwVx[idx] = (float) Math.cos(ang) * spd;
            fwVy[idx] = (float) Math.sin(ang) * spd - (topEdge ? 0f : 22f * sizeScale);
            float life = (1.28f + modeRng.nextFloat() * 0.62f) * (0.85f + 0.25f * sizeScale);
            fwMaxLife[idx] = life;
            fwLife[idx] = life;
            fwCol[idx] = ((k & 1) == 0) ? baseCol : secCol;
        }
    }

    private boolean isFireworkSlotAlive(int slot) {
        int baseIdx = slot * FW_BURST_SZ;
        for (int k = 0; k < FW_BURST_SZ; k++) {
            if (fwLife[baseIdx + k] > 0.22f) return true;
        }
        return false;
    }

    private void drawFx07Fireworks(Canvas c, int w, int h, float dt, long now, float ampScale, int tier) {
        boolean hasBg = drawLivingBackground(c, w, h, now, true);

        // Sao lấp lánh dịu trên trời nửa trái và mép trên để khi im lặng vẫn đẹp
        drawSkyStars(c, w, h, hasBg, true);

        // Bắn 2–3 chùm pháo hoa nhiều kích cỡ chồng nhau trên beat thật
        if (beatTriggeredThisFrame && tier != MusicFxLogic.TIER_MINIMAL) {
            int aliveSlots = 0;
            for (int s = 0; s < 3; s++) {
                if (isFireworkSlotAlive(s)) aliveSlots++;
            }
            int slot = fwBurstCursor;
            fwBurstCursor = (fwBurstCursor + 1) % 3;
            float size1 = 0.78f + ((beatSeq + slot) % 3) * 0.24f; // 0.78, 1.02, 1.26
            spawnFireworkBurst(slot, w, h, ampScale, hasBg, size1, 0);

            // Nếu đang có < 2 chùm sống trên trời, bắn kèm chùm thứ 2 cỡ khác để luôn có 2–3 chùm chồng nhau
            if (aliveSlots < 2 && tier == MusicFxLogic.TIER_FULL) {
                int slot2 = fwBurstCursor;
                fwBurstCursor = (fwBurstCursor + 1) % 3;
                float size2 = (size1 > 1.0f) ? 0.72f : 1.16f;
                spawnFireworkBurst(slot2, w, h, ampScale, hasBg, size2, 1);
            }
        }

        // Quầng chớp gốc pháo hoa
        boolean anyAlive = false;
        for (int s = 0; s < 3; s++) {
            if (fwOriginFlash[s] > 0.01f) {
                anyAlive = true;
                float f = fwOriginFlash[s];
                float fMul = faceZoneScale(fwOriginX[s], fwOriginY[s], w, h, hasBg);
                drawSprite(c, glowForColor(fwOriginCol[s]), fwOriginX[s], fwOriginY[s],
                        h * (0.16f + 0.22f * (1f - f)), (int) (f * fMul * (isNight ? 195f : 240f)));
                fwOriginFlash[s] = Math.max(0f, f - dt * 2.2f);
            }
        }

        // Cập nhật và gom tia pháo hoa dài có đuôi nhiều lớp bằng drawLines
        int maxVis = MusicFxLogic.particleCount(speedKmh, FW_MAX);
        float gravity = h * 0.22f;
        float drag = 1f - Math.min(0.32f, dt * 1.15f);
        int glowPtr = 0;
        int midPtr = 0;
        int corePtr = 0;

        for (int i = 0; i < FW_MAX; i++) {
            float life = fwLife[i];
            if (life <= 0f) continue;
            life -= dt * (playing ? 1.0f : 2.0f);
            if (life <= 0f) {
                fwLife[i] = 0f;
                continue;
            }
            fwLife[i] = life;
            anyAlive = true;

            if (tier != MusicFxLogic.TIER_MINIMAL) {
                fwPx[i] = fwX[i];
                fwPy[i] = fwY[i];
                fwX[i] += fwVx[i] * dt;
                fwY[i] += fwVy[i] * dt;
                fwVx[i] *= drag;
                fwVy[i] = fwVy[i] * drag + gravity * dt;
            }
            if (i >= maxVis) continue;
            float x = fwX[i], y = fwY[i];
            if (x < -16f || x > w + 16f || y < -16f || y > h + 16f) {
                fwLife[i] = 0f;
                continue;
            }
            float norm = life / Math.max(0.05f, fwMaxLife[i]);
            float fMul = faceZoneScale(x, y, w, h, hasBg);
            int al = pAlpha((int) (Math.min(1f, norm * 1.25f) * fMul * (isNight ? 204f : 248f)));
            if (al <= 6) continue;

            // Đuôi sao chổi dài kéo mượt ngược chiều vận tốc
            float tailT = 0.145f + 0.065f * norm;
            float tx = x - fwVx[i] * tailT;
            float ty = y - fwVy[i] * tailT;
            if (glowPtr + 4 <= linesAll.length) {
                linesAll[glowPtr++] = tx;
                linesAll[glowPtr++] = ty;
                linesAll[glowPtr++] = x;
                linesAll[glowPtr++] = y;
            }
            if (norm > 0.20f && midPtr + 4 <= linesMed.length) {
                float mx = x - fwVx[i] * (tailT * 0.58f);
                float my = y - fwVy[i] * (tailT * 0.58f);
                linesMed[midPtr++] = mx;
                linesMed[midPtr++] = my;
                linesMed[midPtr++] = x;
                linesMed[midPtr++] = y;
            }
            if (norm > 0.30f && corePtr + 4 <= linesThin.length) {
                float cx0 = x - fwVx[i] * (tailT * 0.32f);
                float cy0 = y - fwVy[i] * (tailT * 0.32f);
                linesThin[corePtr++] = cx0;
                linesThin[corePtr++] = cy0;
                linesThin[corePtr++] = x;
                linesThin[corePtr++] = y;
            }

            // Hào quang rực màu riêng tại đầu tia pháo hoa
            drawSprite(c, glowForColor(fwCol[i]), x, y, 9.5f + 8.5f * norm, (int) (al * 0.78f));
            fillPaint.setShader(null);
            fillPaint.setColor(MusicFxLogic.withAlpha(fwCol[i], al));
            c.drawCircle(x, y, 2.2f + 2.2f * norm, fillPaint);
        }

        if (glowPtr > 0) {
            strokePaint.setShader(null);
            strokePaint.setStrokeWidth(6.2f);
            strokePaint.setColor(MusicFxLogic.withAlpha(0xFFFFD43B, pAlpha(isNight ? 74 : 98)));
            c.drawLines(linesAll, 0, glowPtr, strokePaint);
        }
        if (midPtr > 0) {
            strokePaint.setShader(null);
            strokePaint.setStrokeWidth(3.2f);
            strokePaint.setColor(MusicFxLogic.withAlpha(0xFFFF7AD9, pAlpha(isNight ? 132 : 172)));
            c.drawLines(linesMed, 0, midPtr, strokePaint);
        }
        if (corePtr > 0) {
            strokePaint.setShader(null);
            strokePaint.setStrokeWidth(1.9f);
            strokePaint.setColor(MusicFxLogic.withAlpha(0xFFFFF8E8, pAlpha(isNight ? 192 : 238)));
            c.drawLines(linesThin, 0, corePtr, strokePaint);
        }
        fwAlive = anyAlive;

        // Hàng phổ neon thấp sát đáy để lúc giữa hai beat không trống
        drawBottomMiniSpectrum(c, w, h, dt, ampScale, hasBg);
    }

    // ───────────────────────────── FX 8: Đèn sân khấu (từ trên quét, nhạt qua vùng mặt) ─────────────────────────────

    private void drawFx08StageLights(Canvas c, int w, int h, long now, float ampScale, int tier) {
        boolean hasBg = drawLivingBackground(c, w, h, now, true);
        float beat = beatTracker.getBeatPulse();
        float flash = beatTracker.getFlashPulse();
        float beamLen = Math.max(h * 1.45f, 340f);

        // 4 đèn gắn giàn trên: 3 đèn chính nửa trái đậm rực, 1 đèn phụ góc phải nhạt qua vùng mặt
        float[] anchors = hasBg ? STAGE_ANCHORS_BG : STAGE_ANCHORS_FULL;
        float[] baseAngles = hasBg ? STAGE_ANGLES_BG : STAGE_ANGLES_FULL;
        float[] sweepAmp = hasBg ? STAGE_SWEEP_BG : STAGE_SWEEP_FULL;

        c.save();
        c.clipPath(roundClipPath);
        for (int i = 0; i < 4; i++) {
            float ax = w * anchors[i];
            float ay = -4f;
            float spec = sampleRealBin(i * 6f + 1f, ampScale);
            float sweep = (tier == MusicFxLogic.TIER_MINIMAL)
                    ? 0f
                    : (float) Math.sin(motionRotSec * (0.95f + i * 0.22f) + i * 1.55f) * sweepAmp[i];
            float deg = baseAngles[i] + sweep;
            float halfW = w * (0.068f + 0.036f * spec + 0.022f * beat);

            // Kiểm tra chùm đèn có quét vào vùng mặt x > 45% hay không
            float bottomHitX = ax - (float) Math.tan(Math.toRadians(deg)) * h * 0.65f;
            boolean overFaces = hasBg && (ax > w * 0.44f || bottomHitX > w * 0.46f);

            c.save();
            c.translate(ax, ay);
            c.rotate(deg);

            auxPath1.reset();
            auxPath1.moveTo(-7f, 0f);
            auxPath1.lineTo(7f, 0f);
            auxPath1.lineTo(halfW, beamLen);
            auxPath1.lineTo(-halfW, beamLen);
            auxPath1.close();

            fillPaint.setShader(overFaces ? stageBeamRightShaders[i] : stageBeamLeftShaders[i]);
            int bAlpha = overFaces
                    ? pAlpha((int) (185f + 50f * beat))   // shader đã kẹp ≤ 54/255 (~21%)
                    : pAlpha((int) (180f + 55f * spec + 20f * flash));
            fillPaint.setAlpha(bAlpha);
            c.drawPath(auxPath1, fillPaint);
            fillPaint.setShader(null);
            fillPaint.setAlpha(255);

            // Lõi tia trung tâm sắc nét (cũng nhạt qua vùng mặt)
            strokePaint.setShader(null);
            strokePaint.setStrokeWidth(overFaces ? 1.8f : 3.2f);
            int coreA = overFaces
                    ? pAlpha((int) (28f + 16f * beat))
                    : pAlpha((int) ((isNight ? 120f : 150f) + 60f * spec + 30f * beat));
            strokePaint.setColor(MusicFxLogic.withAlpha(PAL_STAGE[i], coreA));
            c.drawLine(0f, 0f, 0f, beamLen * 0.92f, strokePaint);
            c.restore();

            // Đèn pha phát sáng trên giàn nóc
            drawSprite(c, glowForColor(PAL_STAGE[i]), ax, 6f, 24f + 14f * beat + 10f * spec,
                    overFaces ? 135 : 220);
            fillPaint.setShader(null);
            fillPaint.setColor(MusicFxLogic.withAlpha(0xFFFFFFFF, pAlpha(isNight ? 196 : 245)));
            c.drawCircle(ax, 5f, 4.5f, fillPaint);

            // Vệt sáng phản xuống mép sàn dưới (≤ 20% chiều cao dưới cùng)
            float floorX = Math.max(20f, Math.min(w - 20f, ax - (float) Math.tan(Math.toRadians(deg)) * h));
            drawSprite(c, glowForColor(PAL_STAGE[i]), floorX, h * 0.94f,
                    w * (0.10f + 0.04f * spec), (int) ((isNight ? 88f : 112f) + 46f * beat));
        }

        // Hạt bụi sân khấu lấp lánh nhẹ trong luồng đèn bên trái
        drawSkyStars(c, w, h, hasBg, false);
        c.restore();
    }

    // ───────────────────────────── FX 9: Tia laser (từ góc trái dưới quét quạt) ─────────────────────────────

    private void drawFx09LaserFan(Canvas c, int w, int h, long now, float ampScale, int tier) {
        boolean hasBg = drawLivingBackground(c, w, h, now, true);
        float beat = beatTracker.getBeatPulse();
        float flash = beatTracker.getFlashPulse();
        float ox = hasBg ? (w * 0.055f) : (w * 0.50f);
        float oy = h * 0.93f;
        float maxLen = (float) Math.hypot(w, h) * 1.05f;
        float sweep = (tier == MusicFxLogic.TIER_MINIMAL) ? 0f : (float) Math.sin(motionRotSec * 1.15f) * 0.14f;

        c.save();
        c.clipPath(roundClipPath);

        float highMaxAng = hasBg ? (float) Math.atan2(-oy, w * 0.44f - ox) : -0.49f;
        int strongPtr = 0;
        int softPtr = 0;
        for (int i = 0; i < LASER_COUNT; i++) {
            float u = i / (float) (LASER_COUNT - 1);
            float fBin = u * (BINS - 1.5f);
            float spec = sampleRealBin(fBin, ampScale);

            float angRad;
            if (hasBg) {
                // Tập trung quạt tia đậm ở góc cao bên trái (ra mép trên trước x=45%); chỉ 3 tia phụ góc cao bên phải
                if (i < LASER_COUNT - 3) {
                    float uHigh = i / (float) (LASER_COUNT - 4);
                    float baseAng = -1.53f + uHigh * (highMaxAng - 0.04f - (-1.53f));
                    angRad = baseAng + sweep * (0.45f + 0.35f * (i % 3));
                } else {
                    float uSoft = (i - (LASER_COUNT - 3)) / 2f;
                    float baseAng = highMaxAng + 0.03f + uSoft * 0.22f;
                    angRad = baseAng + sweep * 0.4f;
                }
            } else {
                float baseAng = -2.65f + u * 2.16f;
                angRad = baseAng + sweep;
            }
            float cos = (float) Math.cos(angRad);
            float sin = (float) Math.sin(angRad);

            float len = maxLen * (0.56f + 0.44f * Math.max(0.20f, spec + beat * 0.35f));
            float ex = ox + cos * len;
            float ey = oy + sin * len;

            // Mọi tia đi vào vùng x > 45% (khi còn trong khung hình) đều chuyển sang lớp mờ alpha ≤ 25%
            boolean entersRightZone = false;
            if (hasBg && cos > 0.001f) {
                float tCross = (w * 0.45f - ox) / cos;
                if (tCross > 0f && tCross <= len) {
                    float yCross = oy + sin * tCross;
                    if (yCross >= 0f && yCross <= h) {
                        entersRightZone = true;
                    }
                }
            }

            if (entersRightZone) {
                // Tia vào vùng x > 45%: tách riêng để vẽ mờ nhạt (tổng alpha ≤ 25%)
                if (softPtr + 4 <= linesThin.length) {
                    linesThin[softPtr++] = ox;
                    linesThin[softPtr++] = oy;
                    linesThin[softPtr++] = ex;
                    linesThin[softPtr++] = ey;
                }
            } else {
                // Tia chính rực rỡ góc cao bên trái
                if (strongPtr + 4 <= linesAll.length) {
                    linesAll[strongPtr++] = ox;
                    linesAll[strongPtr++] = oy;
                    linesAll[strongPtr++] = ex;
                    linesAll[strongPtr++] = ey;
                }
            }
        }

        // Vẽ tia phụ nhạt vào vùng x > 45% trước (tổng alpha ≤ 20% ≤ 25%)
        if (softPtr > 0) {
            strokePaint.setShader(null);
            strokePaint.setStrokeWidth(6.5f);
            strokePaint.setColor(MusicFxLogic.withAlpha(0xFF00F5FF, pAlpha(18)));
            c.drawLines(linesThin, 0, softPtr, strokePaint);
            strokePaint.setStrokeWidth(1.8f);
            strokePaint.setColor(MusicFxLogic.withAlpha(0xFF38FF72, pAlpha(34)));
            c.drawLines(linesThin, 0, softPtr, strokePaint);
        }

        // Vẽ quạt laser chính rực rỡ 3 lớp (gom drawLines)
        if (strongPtr > 0) {
            int mainCol = ((beatSeq & 1) == 0) ? 0xFF38FF72 : 0xFF00F5FF;
            int secCol = ((beatSeq & 1) == 0) ? 0xFF00F5FF : 0xFFFF2EDB;
            strokePaint.setShader(null);
            strokePaint.setStrokeWidth(12.0f + 4.0f * beat);
            strokePaint.setColor(MusicFxLogic.withAlpha(mainCol, pAlpha((int) ((isNight ? 52f : 68f) + 32f * beat))));
            c.drawLines(linesAll, 0, strongPtr, strokePaint);

            strokePaint.setStrokeWidth(4.2f);
            strokePaint.setColor(MusicFxLogic.withAlpha(secCol, pAlpha(isNight ? 186 : 232)));
            c.drawLines(linesAll, 0, strongPtr, strokePaint);

            strokePaint.setStrokeWidth(1.6f);
            strokePaint.setColor(MusicFxLogic.withAlpha(0xFFF2FFFF, pAlpha((int) ((isNight ? 196f : 246f) + 12f * flash))));
            c.drawLines(linesAll, 0, strongPtr, strokePaint);
        }

        // Đầu phát laser neon phát sáng tại góc trái dưới
        float coreR = 22f + 16f * beat + 12f * smoothBass;
        drawSprite(c, glowGreenBmp, ox, oy, coreR * 2.8f, (int) ((isNight ? 148f : 186f) + 50f * beat));
        drawSprite(c, glowCyanBmp, ox, oy, coreR * 1.6f, 220);
        fillPaint.setShader(null);
        fillPaint.setColor(MusicFxLogic.withAlpha(0xFFFFFFFF, pAlpha(isNight ? 204 : 255)));
        c.drawCircle(ox, oy, 6.5f + 3.5f * beat, fillPaint);
        c.restore();
    }

    // ───────────────────────────── FX 10: Loa rung (loa sub trái phồng theo bass + vòng âm) ─────────────────────────────

    private void drawFx10SpeakerBump(Canvas c, int w, int h, float dt, long now, float ampScale, int tier, long sinceTrack) {
        boolean hasBg = drawLivingBackground(c, w, h, now, false);
        float cx = hasBg ? (w * 0.27f) : (w * 0.50f);
        float cy = h * 0.50f;
        float maxR = leftAnchorMaxR(w, h, hasBg);
        float beat = beatTracker.getBeatPulse();
        float flash = beatTracker.getFlashPulse();
        float pump = 1.0f + (0.13f * smoothBass + 0.12f * beat) * ampScale * playEnergy;
        float subR = maxR * 0.66f * pump;

        // Kích vòng sóng âm lan ra từ loa khi có beat thật
        if (beatTriggeredThisFrame && tier != MusicFxLogic.TIER_MINIMAL) {
            sonicProg[sonicCursor] = 0.01f;
            sonicAmp[sonicCursor] = Math.max(0.45f, beat);
            sonicCol[sonicCursor] = PAL_SONIC[beatSeq % PAL_SONIC.length];
            sonicCursor = (sonicCursor + 1) % SONIC_MAX;
        }

        // Hào quang bass sau loa
        drawSprite(c, glowPinkBmp, cx, cy, subR * 1.95f, (int) ((isNight ? 88f : 112f) + 60f * beat + 26f * smoothBass));
        drawSprite(c, glowCyanBmp, cx, cy, subR * 1.45f, (int) ((isNight ? 72f : 92f) + 42f * flash));

        // Vòng âm lan từ loa (nhạt dần nếu vượt qua ranh vùng mặt x > 45%)
        boolean anyWave = false;
        strokePaint.setShader(null);
        for (int i = 0; i < SONIC_MAX; i++) {
            float p = sonicProg[i];
            if (p < 0f) continue;
            p += dt * (tier == MusicFxLogic.TIER_MINIMAL ? 0.25f : 1.05f);
            if (p >= 1f) {
                sonicProg[i] = -1f;
                continue;
            }
            sonicProg[i] = p;
            anyWave = true;
            float r = subR * (0.95f + p * 0.85f);
            float fMul = hasBg && (cx + r > w * 0.45f) ? 0.22f : 1f;
            int al = pAlpha((int) ((1f - p) * sonicAmp[i] * fMul * (isNight ? 190f : 235f)));
            if (al <= 4) continue;
            strokePaint.setStrokeWidth(7.0f * (1f - p * 0.4f));
            strokePaint.setColor(MusicFxLogic.withAlpha(sonicCol[i], (int) (al * 0.40f)));
            c.drawCircle(cx, cy, r, strokePaint);
            strokePaint.setStrokeWidth(2.6f * (1f - p * 0.35f));
            strokePaint.setColor(MusicFxLogic.withAlpha(sonicCol[i], al));
            c.drawCircle(cx, cy, r, strokePaint);
        }
        sonicAlive = anyWave;

        c.save();
        c.translate(cx, cy);

        // 48 vạch bass ngắn dày quanh vành loa (gom drawLines)
        int ptr = 0;
        for (int i = 0; i < 48; i++) {
            int idx72 = (i * RING_72) / 48;
            float cos = cos72[idx72], sin = sin72[idx72];
            float fBin = (i % 12) * 1.4f;
            float v = sampleRealBin(fBin, ampScale);
            float r0 = subR + 4f;
            float r1 = r0 + 3.5f + v * maxR * 0.26f;
            linesAll[ptr++] = cos * r0;
            linesAll[ptr++] = sin * r0;
            linesAll[ptr++] = cos * r1;
            linesAll[ptr++] = sin * r1;
        }
        strokePaint.setShader(catSweepShader);
        strokePaint.setStrokeWidth(5.8f);
        strokePaint.setAlpha(pAlpha(isNight ? 74 : 94));
        c.drawLines(linesAll, 0, ptr, strokePaint);
        strokePaint.setStrokeWidth(2.5f);
        strokePaint.setAlpha(pAlpha(isNight ? 196 : 240));
        c.drawLines(linesAll, 0, ptr, strokePaint);
        strokePaint.setShader(null);
        strokePaint.setAlpha(255);

        // Màng loa subwoofer dùng speakerConeShader (scale theo subR/100)
        c.save();
        float coneScale = subR / 100f;
        c.scale(coneScale, coneScale);
        fillPaint.setShader(speakerConeShader);
        fillPaint.setAlpha(255);
        c.drawCircle(0f, 0f, 100f, fillPaint);
        fillPaint.setShader(null);
        c.restore();

        // Gân nhún loa + viền vành neon
        strokePaint.setStrokeWidth(4.5f);
        strokePaint.setColor(MusicFxLogic.withAlpha(0xFF00F5FF, pAlpha(isNight ? 185 : 235)));
        c.drawCircle(0f, 0f, subR, strokePaint);
        strokePaint.setStrokeWidth(2.2f);
        strokePaint.setColor(MusicFxLogic.withAlpha(0xFFFF2EDB, pAlpha(isNight ? 165 : 210)));
        c.drawCircle(0f, 0f, subR * 0.82f, strokePaint);
        strokePaint.setStrokeWidth(1.6f);
        strokePaint.setColor(MusicFxLogic.withAlpha(0xFF8C52FF, pAlpha(isNight ? 145 : 185)));
        c.drawCircle(0f, 0f, subR * 0.62f, strokePaint);

        // 6 ốc bắt loa phát sáng quanh vành ngoài
        fillPaint.setShader(null);
        fillPaint.setColor(MusicFxLogic.withAlpha(0xFFEAFBFF, pAlpha(isNight ? 185 : 230)));
        for (int b = 0; b < 6; b++) {
            int idx = b * 12;
            c.drawCircle(cos72[idx] * subR * 0.91f, sin72[idx] * subR * 0.91f, 3.0f, fillPaint);
        }

        // Chụp bụi tâm loa phồng mạnh theo bass
        float capR = subR * (0.34f + 0.05f * smoothBass + 0.04f * beat);
        fillPaint.setColor(MusicFxLogic.withAlpha(0xFF0A0816, pAlpha(isNight ? 204 : 250)));
        c.drawCircle(0f, 0f, capR, fillPaint);
        strokePaint.setStrokeWidth(3.0f);
        strokePaint.setColor(MusicFxLogic.withAlpha(0xFFFF2EDB, pAlpha(isNight ? 200 : 248)));
        c.drawCircle(0f, 0f, capR, strokePaint);
        fillPaint.setColor(MusicFxLogic.withAlpha(0xFFFFFFFF, pAlpha(isNight ? 140 : 185)));
        c.drawCircle(-capR * 0.28f, -capR * 0.28f, capR * 0.18f, fillPaint);
        c.restore();

        drawTrackPulseRing(c, cx, cy, maxR * 1.05f, sinceTrack, 0xFFFF2EDB, w, hasBg);
    }

    // ───────────────────────────── FX 11: Confetti (bung từ hai góc dưới theo beat) ─────────────────────────────

    private void drawFx11Confetti(Canvas c, int w, int h, float dt, long now, float ampScale, int tier) {
        boolean hasBg = drawLivingBackground(c, w, h, now, true);
        float beat = beatTracker.getBeatPulse();

        // Chớp pháo giấy hai góc dưới
        float cornerGlowR = h * (0.20f + 0.14f * beat + 0.08f * smoothTotalEnergy);
        drawSprite(c, glowCyanBmp, w * 0.04f, h * 0.95f, cornerGlowR, (int) ((isNight ? 105f : 138f) + 60f * beat));
        drawSprite(c, glowPinkBmp, w * 0.96f, h * 0.95f, cornerGlowR, (int) ((isNight ? 105f : 138f) + 60f * beat));

        // Bung confetti dày từ cả hai góc dưới theo beat thật (tổng vẫn ≤ 56 ≤ 60 hạt)
        if (beatTriggeredThisFrame && tier != MusicFxLogic.TIER_MINIMAL) {
            int perSide = (tier == MusicFxLogic.TIER_FULL) ? 16 : 8;
            for (int side = 0; side < 2; side++) {
                float ox = (side == 0) ? (w * 0.04f) : (w * 0.96f);
                float oy = h * 0.95f;
                for (int k = 0; k < perSide; k++) {
                    int idx = cfCursor;
                    cfCursor = (cfCursor + 1) % PART_MAX;
                    cfX[idx] = ox;
                    cfY[idx] = oy;
                    if (side == 0) {
                        // Góc trái dưới: bung cao và rộng khắp bầu trời nửa trái
                        float ang = -1.42f + modeRng.nextFloat() * 0.90f;
                        float spd = Math.min(w, h) * (0.88f + modeRng.nextFloat() * 0.92f) * (0.78f + 0.35f * ampScale);
                        cfVx[idx] = (float) Math.cos(ang) * spd;
                        cfVy[idx] = (float) Math.sin(ang) * spd;
                    } else {
                        // Góc phải dưới: khi có nền hình minh hoạ bắn cung thấp sát đáy + mép ngoài phải để không che vùng chính
                        float ang = hasBg
                                ? (-2.96f + modeRng.nextFloat() * 0.42f)
                                : (-2.55f + modeRng.nextFloat() * 0.80f);
                        float spd = Math.min(w, h) * (0.80f + modeRng.nextFloat() * 0.78f) * (0.78f + 0.35f * ampScale);
                        cfVx[idx] = (float) Math.cos(ang) * spd;
                        cfVy[idx] = (float) Math.sin(ang) * spd;
                    }
                    cfAng[idx] = modeRng.nextFloat() * 6.2831853f;
                    cfSpin[idx] = (modeRng.nextBoolean() ? 1f : -1f) * (3.6f + modeRng.nextFloat() * 6.5f);
                    cfW[idx] = 15.0f + modeRng.nextFloat() * 13.0f;
                    cfH[idx] = 8.0f + modeRng.nextFloat() * 7.0f;
                    cfLife[idx] = 2.0f + modeRng.nextFloat() * 1.4f;
                    cfCol[idx] = PAL_FESTIVAL[modeRng.nextInt(PAL_FESTIVAL.length)];
                }
            }
        }

        // Luồng sáng ruy-băng nhẹ hai góc dưới để khi im lặng vẫn đẹp
        drawSkyStars(c, w, h, hasBg, true);

        int maxVis = MusicFxLogic.particleCount(speedKmh, PART_MAX);
        float gravity = h * 0.28f;
        float drag = 1f - Math.min(0.45f, dt * 1.25f);
        boolean anyAlive = false;

        for (int i = 0; i < PART_MAX; i++) {
            float life = cfLife[i];
            if (life <= 0f) continue;
            life -= dt * (playing ? 1.0f : 1.9f);
            if (life <= 0f) {
                cfLife[i] = 0f;
                continue;
            }
            cfLife[i] = life;
            anyAlive = true;

            if (tier != MusicFxLogic.TIER_MINIMAL) {
                cfX[i] += cfVx[i] * dt + (float) Math.sin(animTimeSec * 4.2f + cfAng[i]) * 26f * dt;
                cfY[i] += cfVy[i] * dt;
                cfVx[i] *= drag;
                cfVy[i] = cfVy[i] * drag + gravity * dt;
                cfAng[i] += cfSpin[i] * dt;
            }
            if (i >= maxVis) continue;
            float x = cfX[i], y = cfY[i];
            if (x < -28f || x > w + 28f || y > h + 28f) {
                cfLife[i] = 0f;
                continue;
            }
            float fade = Math.min(1f, life * 1.3f) * faceZoneScale(x, y, w, h, hasBg);
            int al = pAlpha((int) (fade * (isNight ? 204f : 248f)));
            if (al <= 6) continue;

            float flip = Math.max(0.28f, Math.abs((float) Math.cos(cfAng[i] * 1.7f)));
            float hw = cfW[i] * 0.5f;
            float hh = cfH[i] * 0.5f * flip;
            drawSprite(c, glowForColor(cfCol[i]), x, y, hw * 2.0f, (int) (al * 0.44f));

            c.save();
            c.translate(x, y);
            c.rotate((float) Math.toDegrees(cfAng[i]));
            fillPaint.setShader(null);
            fillPaint.setColor(MusicFxLogic.withAlpha(cfCol[i], al));
            tmpRect.set(-hw, -hh, hw, hh);
            c.drawRoundRect(tmpRect, 3f, 3f, fillPaint);
            // Viền sáng mảnh giúp mảnh confetti neon rực rõ
            strokePaint.setShader(null);
            strokePaint.setStrokeWidth(1.2f);
            strokePaint.setColor(MusicFxLogic.withAlpha(0xFFFFFFFF, (int) (al * 0.65f)));
            c.drawRoundRect(tmpRect, 3f, 3f, strokePaint);
            c.restore();
        }
        cfAlive = anyAlive;

        // Hàng phổ neon thấp sát đáy để giữa hai beat luôn sinh động
        drawBottomMiniSpectrum(c, w, h, dt, ampScale, hasBg);
    }

    // ───────────────────────────── FX 12: Sàn nhảy synthwave (lưới sàn sát đáy + mặt trời sọc bên trái) ─────────────────────────────

    private void drawFx12SynthGrid(Canvas c, int w, int h, float dt, long now, float ampScale, int tier) {
        boolean hasBg = drawLivingBackground(c, w, h, now, true);
        float beat = beatTracker.getBeatPulse();
        float horizonY = h * 0.72f; // lưới sàn sát đáy chiếm 28% ≤ 30% chiều cao
        float sunCx = hasBg ? (w * 0.27f) : (w * 0.50f);
        float sunCy = h * 0.44f;
        float sunR = Math.min(w * 0.145f, h * 0.27f) * (1f + 0.06f * smoothBass * ampScale + 0.05f * beat);

        if (tier != MusicFxLogic.TIER_MINIMAL && playEnergy > 0.004f) {
            gridScroll = (gridScroll + dt * (0.45f + 1.35f * smoothTotalEnergy) * MusicFxLogic.partyMotionScale(speedKmh)) % 1f;
        }

        c.save();
        c.clipPath(roundClipPath);

        // Mặt trời sọc retro synthwave ở nửa trái
        drawSprite(c, glowPinkBmp, sunCx, sunCy, sunR * 2.3f, (int) ((isNight ? 96f : 122f) + 52f * beat));
        drawSprite(c, glowGoldBmp, sunCx, sunCy - sunR * 0.15f, sunR * 1.65f, (int) ((isNight ? 88f : 112f) + 40f * smoothBass));

        fillPaint.setShader(synthSunShader);
        fillPaint.setAlpha(255);
        c.drawCircle(sunCx, sunCy, sunR, fillPaint);
        fillPaint.setShader(null);

        // Vạch cắt ngang mặt trời synthwave cổ điển (chỉ trong vùng tròn mặt trời)
        fillPaint.setColor(MusicFxLogic.withAlpha(0xFF0A051A, pAlpha(isNight ? 196 : 242)));
        for (int s = 0; s < SYNTH_SLICE_FRACS.length; s++) {
            float sy = sunCy + sunR * SYNTH_SLICE_FRACS[s];
            float dy = sy - sunCy;
            if (Math.abs(dy) < sunR) {
                float chordHalf = (float) Math.sqrt(Math.max(0f, sunR * sunR - dy * dy)) + 1f;
                c.drawRect(sunCx - chordHalf, sy, sunCx + chordHalf, sy + SYNTH_SLICE_H[s], fillPaint);
            }
        }
        strokePaint.setShader(null);
        strokePaint.setStrokeWidth(2.4f);
        strokePaint.setColor(MusicFxLogic.withAlpha(0xFFFFE600, pAlpha(isNight ? 185 : 230)));
        c.drawCircle(sunCx, sunCy, sunR, strokePaint);

        // Dải sóng núi phổ neon mảnh dọc chân trời bên trái
        float mountEndX = hasBg ? (w * 0.45f) : w;
        auxPath1.reset();
        auxPath1.moveTo(0f, horizonY);
        int mPts = 18;
        for (int i = 0; i <= mPts; i++) {
            float u = i / (float) mPts;
            float x = mountEndX * u;
            float env = (float) Math.sin(u * Math.PI);
            float v = sampleRealBin(u * (BINS - 2f), ampScale);
            float peakH = (4f + v * h * 0.14f) * env;
            auxPath1.lineTo(x, horizonY - peakH);
        }
        auxPath1.lineTo(mountEndX, horizonY);
        auxPath1.close();
        fillPaint.setColor(MusicFxLogic.withAlpha(0xFF1A0938, pAlpha(isNight ? 185 : 225)));
        c.drawPath(auxPath1, fillPaint);
        strokePaint.setStrokeWidth(2.2f);
        strokePaint.setColor(MusicFxLogic.withAlpha(0xFF00F5FF, pAlpha(isNight ? 190 : 235)));
        c.drawPath(auxPath1, strokePaint);

        // Có ảnh gia đình: sàn vát chéo xuống sát đáy ở nửa phải để không che người
        float edgeX0 = w * 0.44f, edgeX1 = w * 0.56f, edgeY = h * 0.90f;
        if (hasBg) {
            auxPath1.reset();
            auxPath1.moveTo(0f, 0f);
            auxPath1.lineTo(edgeX0, 0f);
            auxPath1.lineTo(edgeX0, horizonY);
            auxPath1.lineTo(edgeX1, edgeY);
            auxPath1.lineTo(w, edgeY);
            auxPath1.lineTo(w, h);
            auxPath1.lineTo(0f, h);
            auxPath1.close();
            c.clipPath(auxPath1);
        }

        // Nền sàn synthwave sát đáy
        fillPaint.setShader(synthFloorShader);
        fillPaint.setAlpha(pAlpha(isNight ? 175 : 215));
        c.drawRect(0f, horizonY, w, h, fillPaint);
        fillPaint.setShader(null);
        fillPaint.setAlpha(255);

        // Lưới phối cảnh sàn nhảy (gom drawLines: đường dọc hội tụ + đường ngang cuộn tới)
        float vanishX = sunCx;
        float floorH = h - horizonY;
        int ptr = 0;

        // 13 đường phối cảnh hội tụ về vanishX
        for (int i = -6; i <= 6; i++) {
            float topX = vanishX + i * (w * 0.085f);
            float botX = vanishX + i * (w * 0.24f);
            linesAll[ptr++] = topX;
            linesAll[ptr++] = horizonY;
            linesAll[ptr++] = botX;
            linesAll[ptr++] = h;
        }
        // 7 đường ngang cuộn theo phối cảnh bình phương
        for (int r = 0; r < 7; r++) {
            float u = (r + gridScroll) / 7f;
            float y = horizonY + floorH * (u * u);
            linesAll[ptr++] = 0f;
            linesAll[ptr++] = y;
            linesAll[ptr++] = w;
            linesAll[ptr++] = y;
        }

        strokePaint.setShader(null);
        strokePaint.setStrokeWidth(5.4f);
        strokePaint.setColor(MusicFxLogic.withAlpha(0xFFFF2EDB, pAlpha((int) ((isNight ? 66f : 86f) + 32f * beat))));
        c.drawLines(linesAll, 0, ptr, strokePaint);

        strokePaint.setStrokeWidth(1.9f);
        strokePaint.setColor(MusicFxLogic.withAlpha(0xFF00F5FF, pAlpha(isNight ? 196 : 242)));
        c.drawLines(linesAll, 0, ptr, strokePaint);

        // Đường chân trời laser rực sáng (vát theo mép sàn khi có ảnh)
        float hx = hasBg ? edgeX0 : w;
        strokePaint.setStrokeWidth(6.0f);
        strokePaint.setColor(MusicFxLogic.withAlpha(0xFFFF2EDB, pAlpha((int) ((isNight ? 105f : 138f) + 52f * beat))));
        c.drawLine(0f, horizonY, hx, horizonY, strokePaint);
        if (hasBg) {
            c.drawLine(edgeX0, horizonY, edgeX1, edgeY, strokePaint);
            c.drawLine(edgeX1, edgeY, w, edgeY, strokePaint);
        }
        strokePaint.setStrokeWidth(2.0f);
        strokePaint.setColor(MusicFxLogic.withAlpha(0xFFFFF4FF, pAlpha(isNight ? 200 : 248)));
        c.drawLine(0f, horizonY, hx, horizonY, strokePaint);
        if (hasBg) {
            c.drawLine(edgeX0, horizonY, edgeX1, edgeY, strokePaint);
            c.drawLine(edgeX1, edgeY, w, edgeY, strokePaint);
        }
        c.restore();
    }

    // ───────────────────────────── FX 13: Vòng sóng âm (vòng lan từ tâm trái) ─────────────────────────────

    private void drawFx13SonicRings(Canvas c, int w, int h, float dt, long now, float ampScale, int tier, long sinceTrack) {
        boolean hasBg = drawLivingBackground(c, w, h, now, false);
        float cx = hasBg ? (w * 0.27f) : (w * 0.50f);
        float cy = h * 0.50f;
        float maxR = leftAnchorMaxR(w, h, hasBg);
        float beat = beatTracker.getBeatPulse();
        float flash = beatTracker.getFlashPulse();

        if (beatTriggeredThisFrame && tier != MusicFxLogic.TIER_MINIMAL) {
            sonicProg[sonicCursor] = 0.01f;
            sonicAmp[sonicCursor] = Math.max(0.55f, beat);
            sonicCol[sonicCursor] = PAL_SONIC[beatSeq % PAL_SONIC.length];
            sonicCursor = (sonicCursor + 1) % SONIC_MAX;
        }

        // Hào quang lõi âm thanh
        float coreR = maxR * (0.26f + 0.06f * smoothBass * ampScale + 0.05f * beat);
        drawSprite(c, glowCyanBmp, cx, cy, coreR * 3.4f, (int) ((isNight ? 96f : 122f) + 58f * beat));
        drawSprite(c, glowVioletBmp, cx, cy, coreR * 2.3f, (int) ((isNight ? 82f : 104f) + 40f * flash));

        // 3 vòng sóng đồng tâm thường trực gợn theo phổ thật (để im lặng vẫn đẹp)
        for (int k = 0; k < 3; k++) {
            float spec = sampleRealBin(k * 7f + 2f, ampScale);
            float baseRingR = maxR * (0.34f + k * 0.22f) + spec * maxR * 0.14f;
            int col = PAL_SONIC[k % PAL_SONIC.length];
            int al = pAlpha((int) ((isNight ? (135 - k * 24) : (175 - k * 28)) + 52f * spec));
            strokePaint.setShader(null);
            strokePaint.setStrokeWidth(7.5f - k * 1.4f);
            strokePaint.setColor(MusicFxLogic.withAlpha(col, (int) (al * 0.36f)));
            c.drawCircle(cx, cy, baseRingR, strokePaint);
            strokePaint.setStrokeWidth(2.6f - k * 0.4f);
            strokePaint.setColor(MusicFxLogic.withAlpha(col, al));
            c.drawCircle(cx, cy, baseRingR, strokePaint);
        }

        // Các vòng xung kích lan rộng theo beat thật (uốn lượn nhẹ theo phổ, nhạt dần nếu lấn sang vùng mặt)
        boolean anyAlive = false;
        c.save();
        c.translate(cx, cy);
        for (int i = 0; i < SONIC_MAX; i++) {
            float p = sonicProg[i];
            if (p < 0f) continue;
            p += dt * (tier == MusicFxLogic.TIER_MINIMAL ? 0.22f : (0.72f + 0.45f * smoothTotalEnergy));
            if (p >= 1f) {
                sonicProg[i] = -1f;
                continue;
            }
            sonicProg[i] = p;
            anyAlive = true;

            float baseR = coreR * 0.8f + p * (hasBg ? (maxR * 1.45f) : (Math.min(w, h) * 0.56f));
            float fMul = (hasBg && cx + baseR > w * 0.45f) ? 0.22f : 1f;
            int al = pAlpha((int) ((1f - p) * sonicAmp[i] * fMul * (isNight ? 204f : 250f)));
            if (al <= 4) continue;

            // Vòng gợn hữu cơ 36 điểm theo phổ thật
            for (int j = 0; j < 36; j++) {
                int idx72 = j * 2;
                float v = sampleRealBin((j % 18) * 1.4f, ampScale);
                float r = baseR + v * 12f * (1f - p * 0.5f);
                ptX[j] = cos72[idx72] * r;
                ptY[j] = sin72[idx72] * r;
            }
            buildClosedSmoothPath(outerPath, ptX, ptY, 36);

            strokePaint.setShader(null);
            strokePaint.setStrokeWidth(10.0f * (1f - p * 0.45f));
            strokePaint.setColor(MusicFxLogic.withAlpha(sonicCol[i], (int) (al * 0.38f)));
            c.drawPath(outerPath, strokePaint);
            strokePaint.setStrokeWidth(3.4f * (1f - p * 0.35f));
            strokePaint.setColor(MusicFxLogic.withAlpha(sonicCol[i], al));
            c.drawPath(outerPath, strokePaint);
            strokePaint.setStrokeWidth(1.4f);
            strokePaint.setColor(MusicFxLogic.withAlpha(0xFFEAFBFF, (int) (al * 0.82f)));
            c.drawPath(outerPath, strokePaint);
        }
        sonicAlive = anyAlive;

        // Lõi phát sáng trung tâm
        fillPaint.setShader(null);
        fillPaint.setColor(MusicFxLogic.withAlpha(0xFF060916, pAlpha(isNight ? 204 : 250)));
        c.drawCircle(0f, 0f, coreR, fillPaint);
        strokePaint.setStrokeWidth(3.2f + 1.4f * beat);
        strokePaint.setColor(MusicFxLogic.withAlpha(0xFF00F5FF, pAlpha(isNight ? 204 : 250)));
        c.drawCircle(0f, 0f, coreR, strokePaint);
        fillPaint.setColor(MusicFxLogic.withAlpha(0xFFEAFBFF, pAlpha(isNight ? 196 : 244)));
        c.drawCircle(0f, 0f, coreR * 0.36f, fillPaint);
        c.restore();

        drawTrackPulseRing(c, cx, cy, maxR * 1.05f, sinceTrack, 0xFF00F5FF, w, hasBg);
    }

    // ───────────────────────────── FX 14: Cực quang (dải sáng trên trời theo phổ) ─────────────────────────────

    private void drawFx14Aurora(Canvas c, int w, int h, long now, float ampScale, int tier) {
        boolean hasBg = drawLivingBackground(c, w, h, now, false);
        float beat = beatTracker.getBeatPulse();
        drawSkyStars(c, w, h, hasBg, true);

        c.save();
        c.clipPath(roundClipPath);
        int pts = AURORA_PTS + 1;
        // Làm mượt phổ âm 2 lượt (tránh đường gấp khúc góc cạnh)
        for (int i = 0; i < pts; i++) {
            float u = i / (float) AURORA_PTS;
            ringRaw[i] = sampleRealBin(u * (BINS - 1.5f), ampScale);
        }
        for (int pass = 0; pass < 2; pass++) {
            for (int i = 0; i < pts; i++) {
                float p = (i > 0) ? ringRaw[i - 1] : ringRaw[i];
                float n = (i + 1 < pts) ? ringRaw[i + 1] : ringRaw[i];
                ringVal[i] = 0.25f * p + 0.50f * ringRaw[i] + 0.25f * n;
            }
            for (int i = 0; i < pts; i++) ringRaw[i] = ringVal[i];
        }

        for (int l = 0; l < 3; l++) {
            float ph = animTimeSec * (0.58f + l * 0.18f) + AURORA_PHASES[l];
            float yBaseLeft = h * (AURORA_Y_FRACS[l] - 0.06f);
            float yBaseRight = h * (0.045f + l * 0.022f); // nâng gọn sát mép trời trên vùng mặt

            for (int i = 0; i < pts; i++) {
                float u = i / (float) AURORA_PTS;
                float x = w * u;
                float spec = ringRaw[i];

                float liftT = 0f;
                if (hasBg && u > 0.28f) {
                    liftT = Math.min(1f, (u - 0.28f) / 0.16f);
                    liftT = liftT * liftT * (3f - 2f * liftT);
                }
                float baseY = yBaseLeft + (yBaseRight - yBaseLeft) * liftT;
                float waveAmp = h * (0.045f + 0.085f * (1f - liftT * 0.80f));
                float wave = ((float) Math.sin(u * 4.8f + ph) * 0.72f
                        + (float) Math.sin(u * 2.5f - ph * 0.7f) * 0.28f)
                        * waveAmp * (0.40f + 0.60f * playEnergy);
                float crestY = Math.max(h * 0.02f, baseY + wave - spec * h * (0.12f * (1f - liftT * 0.78f)));
                float dropH = h * (0.18f + 0.10f * spec + 0.04f * beat) * (1f - liftT * 0.82f);

                ptX[i] = x;
                ptY[i] = crestY;
                linesMed[i] = Math.min(h * 0.66f, crestY + dropH);
            }

            // Dải rèm cực quang cong mượt bằng quadTo, tan dần xuống dưới (không vạch dọc cứng)
            auxPath1.reset();
            auxPath2.reset();
            auxPath1.moveTo(ptX[0], ptY[0]);
            auxPath2.moveTo(ptX[0], ptY[0]);
            for (int i = 1; i < pts - 1; i++) {
                float mx = (ptX[i] + ptX[i + 1]) * 0.5f;
                float my = (ptY[i] + ptY[i + 1]) * 0.5f;
                auxPath1.quadTo(ptX[i], ptY[i], mx, my);
                auxPath2.quadTo(ptX[i], ptY[i], mx, my);
            }
            auxPath1.lineTo(ptX[pts - 1], ptY[pts - 1]);
            auxPath2.lineTo(ptX[pts - 1], ptY[pts - 1]);

            // Mép dưới cong mượt rộng xuống để gradient auroraShaders tan dần về 0
            auxPath1.lineTo(ptX[pts - 1], linesMed[pts - 1]);
            for (int i = pts - 2; i >= 1; i--) {
                float mx = (ptX[i] + ptX[i - 1]) * 0.5f;
                float my = (linesMed[i] + linesMed[i - 1]) * 0.5f;
                auxPath1.quadTo(ptX[i], linesMed[i], mx, my);
            }
            auxPath1.lineTo(ptX[0], linesMed[0]);
            auxPath1.close();

            // Lớp rèm mềm trên (từ mép trên xuống crest)
            auxPath3.reset();
            auxPath3.moveTo(0f, 0f);
            auxPath3.lineTo(w, 0f);
            auxPath3.lineTo(ptX[pts - 1], ptY[pts - 1]);
            for (int i = pts - 2; i >= 1; i--) {
                float mx = (ptX[i] + ptX[i - 1]) * 0.5f;
                float my = (ptY[i] + ptY[i - 1]) * 0.5f;
                auxPath3.quadTo(ptX[i], ptY[i], mx, my);
            }
            auxPath3.lineTo(ptX[0], ptY[0]);
            auxPath3.close();

            fillPaint.setShader(auroraShaders[l]);
            fillPaint.setAlpha(pAlpha((int) ((isNight ? 96f : 122f) + 38f * smoothTotalEnergy)));
            c.drawPath(auxPath3, fillPaint);
            fillPaint.setAlpha(pAlpha((int) ((isNight ? 132f : 168f) + 46f * smoothTotalEnergy)));
            c.drawPath(auxPath1, fillPaint);
            fillPaint.setShader(null);
            fillPaint.setAlpha(255);

            // Quầng sáng mềm dọc theo dải cực quang (thay cho vạch dọc cứng, tránh phủ mặt)
            Bitmap aurGlow = glowForColor(AURORA_COLS[l]);
            for (int i = 1; i < pts - 1; i += 3) {
                float gx = ptX[i];
                float gy = ptY[i];
                float fMul = faceZoneScale(gx, gy, w, h, hasBg);
                if (hasBg && gx > w * 0.44f) fMul *= 0.45f;
                float rad = h * (0.11f + 0.08f * ringRaw[i] + 0.03f * beat) * (hasBg && gx > w * 0.44f ? 0.45f : 1f);
                drawSprite(c, aurGlow, gx, gy, rad, (int) (fMul * ((isNight ? 52f : 68f) + 26f * ringRaw[i])));
            }

            // Viền mềm rực dọc sống cực quang (dịu, không nét trắng cứng)
            strokePaint.setShader(null);
            strokePaint.setStrokeWidth(16.0f);
            strokePaint.setColor(MusicFxLogic.withAlpha(AURORA_COLS[l], pAlpha((int) ((isNight ? 36f : 48f) + 18f * beat))));
            c.drawPath(auxPath2, strokePaint);
            strokePaint.setStrokeWidth(6.5f);
            strokePaint.setColor(MusicFxLogic.withAlpha(AURORA_COLS[l], pAlpha((int) ((isNight ? 78f : 102f) + 24f * beat))));
            c.drawPath(auxPath2, strokePaint);
            strokePaint.setStrokeWidth(2.2f);
            strokePaint.setColor(MusicFxLogic.withAlpha(AURORA_COLS[l], pAlpha(isNight ? 148 : 186)));
            c.drawPath(auxPath2, strokePaint);
        }
        c.restore();
    }

    // ───────────────────────────── FX 15: Trái tim (viền tim neon + tia phổ quanh tim, đập theo bass) ─────────────────────────────

    private void drawFx15HeartNeon(Canvas c, int w, int h, float dt, long now, float ampScale, int tier, long sinceTrack) {
        boolean hasBg = drawLivingBackground(c, w, h, now, false);
        float cx = hasBg ? (w * 0.27f) : (w * 0.50f);
        float cy = h * 0.51f;
        float maxR = leftAnchorMaxR(w, h, hasBg);
        float beat = beatTracker.getBeatPulse();
        float flash = beatTracker.getFlashPulse();
        float pulse = 1.0f + (0.09f * smoothBass + 0.13f * beat) * ampScale * playEnergy;
        float heartR = maxR * 0.54f * pulse;
        float maxRay = maxR * 0.42f;

        fillSymSpectrum(RING_72, ampScale, false, 0f);

        if (beatTriggeredThisFrame && tier != MusicFxLogic.TIER_MINIMAL) {
            int burstN = (tier == MusicFxLogic.TIER_FULL) ? 7 : 4;
            spawnNeonBurst(cx, cy, heartR * 1.05f, burstN, 42f, 114f, 4.0f, 8.2f, 0.70f, 1.35f, PAL_HEART);
        }

        // Hào quang hồng-đỏ rực sau trái tim
        drawSprite(c, glowPinkBmp, cx, cy, heartR * (2.25f + 0.28f * beat),
                (int) ((isNight ? 105f : 132f) + 56f * beat + 26f * flash));
        drawSprite(c, glowCyanBmp, cx - heartR * 0.24f, cy - heartR * 0.18f, heartR * 1.45f,
                (int) ((isNight ? 58f : 74f) + 32f * beat));

        c.save();
        c.translate(cx, cy);

        int ptr = 0;
        for (int i = 0; i < RING_72; i++) {
            float hx = heartBaseX[i] * heartR;
            float hy = heartBaseY[i] * heartR;
            ptX[i] = hx;
            ptY[i] = hy;

            float v = ringVal[i];
            float len = 3.5f + v * maxRay;
            float nx = heartNormX[i];
            float ny = heartNormY[i];
            linesAll[ptr++] = hx + nx * 2.5f;
            linesAll[ptr++] = hy + ny * 2.5f;
            linesAll[ptr++] = hx + nx * (2.5f + len);
            linesAll[ptr++] = hy + ny * (2.5f + len);
        }
        buildClosedSmoothPath(outerPath, ptX, ptY, RING_72);

        // 72 tia phổ vươn ra theo pháp tuyến viền tim (gom 2 lần drawLines)
        strokePaint.setShader(heartSweepShader);
        strokePaint.setStrokeWidth(6.0f);
        strokePaint.setAlpha(pAlpha((int) ((isNight ? 72f : 92f) + 26f * beat)));
        c.drawLines(linesAll, 0, ptr, strokePaint);

        strokePaint.setStrokeWidth(2.4f);
        strokePaint.setAlpha(pAlpha(isNight ? 198 : 244));
        c.drawLines(linesAll, 0, ptr, strokePaint);

        // Lòng tim tối phát sáng dịu
        fillPaint.setShader(heartSweepShader);
        fillPaint.setAlpha(pAlpha((int) ((isNight ? 46f : 62f) + 34f * smoothBass + 24f * beat)));
        c.drawPath(outerPath, fillPaint);
        fillPaint.setShader(null);
        fillPaint.setAlpha(255);

        // Viền tim neon 3 lớp (hào quang rộng -> neon rực -> ống trắng nóng)
        strokePaint.setShader(heartSweepShader);
        strokePaint.setStrokeWidth(12.5f + 3.0f * beat);
        strokePaint.setAlpha(pAlpha((int) ((isNight ? 74f : 96f) + 28f * beat)));
        c.drawPath(outerPath, strokePaint);

        strokePaint.setStrokeWidth(4.8f);
        strokePaint.setAlpha(pAlpha(isNight ? 204 : 250));
        c.drawPath(outerPath, strokePaint);

        strokePaint.setShader(null);
        strokePaint.setStrokeWidth(2.0f);
        strokePaint.setColor(MusicFxLogic.withAlpha(0xFFFFF0F8, pAlpha((int) ((isNight ? 196f : 245f) + 12f * flash))));
        c.drawPath(outerPath, strokePaint);

        // Tim vang trong lòng đập nhẹ theo bass
        c.save();
        float innerS = 0.62f + 0.08f * beat;
        c.scale(innerS, innerS);
        strokePaint.setStrokeWidth(2.0f);
        strokePaint.setColor(MusicFxLogic.withAlpha(0xFF00F5FF, pAlpha((int) ((isNight ? 115f : 150f) + 55f * beat))));
        c.drawPath(outerPath, strokePaint);
        c.restore();

        c.restore();

        updateAndDrawNeonParticles(c, w, h, dt, tier, 34, 0, hasBg);
        drawTrackPulseRing(c, cx, cy, maxR * 1.05f, sinceTrack, 0xFFFF2A85, w, hasBg);
    }

    // ───────────────────────────── FX 16: Thiên hà (xoắn ốc hạt sáng quay theo năng lượng) ─────────────────────────────

    private void drawFx16Galaxy(Canvas c, int w, int h, long now, float ampScale, int tier, long sinceTrack) {
        boolean hasBg = drawLivingBackground(c, w, h, now, false);
        float cx = hasBg ? (w * 0.27f) : (w * 0.50f);
        float cy = h * 0.50f;
        float maxR = leftAnchorMaxR(w, h, hasBg);
        float beat = beatTracker.getBeatPulse();
        float flash = beatTracker.getFlashPulse();
        float baseRot = motionRotSec * 0.85f;
        float tiltY = 0.76f;

        drawSkyStars(c, w, h, hasBg, true);

        // Quầng nhân thiên hà nhiều lớp
        float coreR = maxR * (0.28f + 0.06f * smoothTotalEnergy + 0.05f * beat);
        drawSprite(c, glowVioletBmp, cx, cy, maxR * 1.25f, (int) ((isNight ? 88f : 112f) + 40f * smoothTotalEnergy));
        drawSprite(c, glowCyanBmp, cx - coreR * 0.3f, cy, coreR * 2.5f, (int) ((isNight ? 96f : 122f) + 46f * beat));
        drawSprite(c, glowGoldBmp, cx, cy, coreR * 1.55f, (int) ((isNight ? 118f : 152f) + 50f * flash));

        // 3 nhánh xoắn ốc neon dày rực nhiều lớp + dải tinh vân phụ ôm theo nhánh
        c.save();
        c.translate(cx, cy);
        c.rotate(-14f);
        for (int a = 0; a < 3; a++) {
            float armBaseAng = baseRot + a * 2.0943951f;
            int armCol = GALAXY_ARM_COLS[a];
            Bitmap armGlow = glowForColor(armCol);
            auxPath1.reset();
            auxPath2.reset();
            int steps = 26;
            for (int s = 0; s <= steps; s++) {
                float u = s / (float) steps;
                float r = maxR * (0.09f + 0.87f * u);
                float spec = sampleRealBin(u * (BINS - 2f), ampScale);
                float swirl = armBaseAng + u * 3.85f;
                float rr = r + spec * maxR * 0.09f;
                float px = (float) Math.cos(swirl) * rr;
                float py = (float) Math.sin(swirl) * rr * tiltY;
                if (s == 0) auxPath1.moveTo(px, py); else auxPath1.lineTo(px, py);

                // Dải tinh vân phụ lệch pha nhẹ tạo độ dày khối cho nhánh xoắn
                float swirl2 = swirl + 0.28f;
                float px2 = (float) Math.cos(swirl2) * (rr * 0.94f);
                float py2 = (float) Math.sin(swirl2) * (rr * 0.94f) * tiltY;
                if (s == 0) auxPath2.moveTo(px2, py2); else auxPath2.lineTo(px2, py2);

                if (s > 1 && s % 5 == 0) {
                    drawSprite(c, armGlow, px, py, maxR * (0.14f + 0.08f * (1f - u) + 0.04f * spec),
                            (int) ((isNight ? 56f : 72f) + 28f * smoothTotalEnergy));
                }
            }
            strokePaint.setShader(null);
            // Dải tinh vân phụ rộng mềm
            strokePaint.setStrokeWidth(26.0f);
            strokePaint.setColor(MusicFxLogic.withAlpha(armCol, pAlpha((int) ((isNight ? 28f : 38f) + 18f * smoothTotalEnergy))));
            c.drawPath(auxPath2, strokePaint);
            strokePaint.setStrokeWidth(8.5f);
            strokePaint.setColor(MusicFxLogic.withAlpha(armCol, pAlpha((int) ((isNight ? 62f : 82f) + 24f * beat))));
            c.drawPath(auxPath2, strokePaint);

            // Nhánh chính 4 lớp dày rực
            strokePaint.setStrokeWidth(34.0f);
            strokePaint.setColor(MusicFxLogic.withAlpha(armCol, pAlpha((int) ((isNight ? 34f : 46f) + 20f * smoothTotalEnergy))));
            c.drawPath(auxPath1, strokePaint);
            strokePaint.setStrokeWidth(19.0f);
            strokePaint.setColor(MusicFxLogic.withAlpha(armCol, pAlpha((int) ((isNight ? 66f : 88f) + 28f * smoothTotalEnergy))));
            c.drawPath(auxPath1, strokePaint);
            strokePaint.setStrokeWidth(9.0f);
            strokePaint.setColor(MusicFxLogic.withAlpha(armCol, pAlpha(isNight ? 152 : 196)));
            c.drawPath(auxPath1, strokePaint);
            strokePaint.setStrokeWidth(3.4f);
            strokePaint.setColor(MusicFxLogic.withAlpha(0xFFEAFBFF, pAlpha((int) ((isNight ? 168f : 212f) + 26f * beat))));
            c.drawPath(auxPath1, strokePaint);
        }

        // 60 hạt sao sáng dày xoắn ốc quay theo năng lượng thật + tia lấp lánh chữ thập
        int starLim = MusicFxLogic.particleCount(speedKmh, GALAXY_MAX);
        int sparkPtr = 0;
        for (int i = 0; i < starLim; i++) {
            float d = galDist[i];
            int arm = galArm[i];
            float fBin = d * (BINS - 2f);
            float spec = sampleRealBin(fBin, ampScale);
            float ang = baseRot + arm * 2.0943951f + d * 3.85f + galScatter[i];
            float r = maxR * d * (0.94f + 0.14f * spec + 0.05f * beat);
            float px = (float) Math.cos(ang) * r;
            float py = (float) Math.sin(ang) * r * tiltY;

            float tw = 0.68f + 0.32f * (float) Math.sin(animTimeSec * 2.4f + galPhase[i]);
            int col = (i % 6 == 0) ? 0xFFFFE680 : GALAXY_ARM_COLS[arm];
            int al = pAlpha((int) (tw * (155f + 90f * spec + 35f * beat)));
            float sz = galSz[i] * (0.90f + 0.55f * spec + 0.25f * beat);

            drawSprite(c, glowForColor(col), px, py, sz * 4.0f, (int) (al * 0.72f));
            fillPaint.setShader(null);
            fillPaint.setColor(MusicFxLogic.withAlpha(col, al));
            c.drawCircle(px, py, Math.max(1.8f, sz * 0.82f), fillPaint);
            fillPaint.setColor(MusicFxLogic.withAlpha(0xFFFFFDFA, al));
            c.drawCircle(px, py, Math.max(1.1f, sz * 0.48f), fillPaint);

            if ((i & 3) == 0 && sparkPtr + 8 <= linesAll.length) {
                float armLen = sz * 2.2f;
                linesAll[sparkPtr++] = px - armLen; linesAll[sparkPtr++] = py;
                linesAll[sparkPtr++] = px + armLen; linesAll[sparkPtr++] = py;
                linesAll[sparkPtr++] = px; linesAll[sparkPtr++] = py - armLen;
                linesAll[sparkPtr++] = px; linesAll[sparkPtr++] = py + armLen;
            }
        }
        if (sparkPtr > 0) {
            strokePaint.setShader(null);
            strokePaint.setStrokeWidth(1.5f);
            strokePaint.setColor(MusicFxLogic.withAlpha(0xFFFFF8E8, pAlpha(isNight ? 170 : 216)));
            c.drawLines(linesAll, 0, sparkPtr, strokePaint);
        }

        // Nhân sao sáng trắng-vàng
        fillPaint.setShader(null);
        fillPaint.setColor(MusicFxLogic.withAlpha(0xFFFFFBF0, pAlpha(isNight ? 204 : 252)));
        c.drawCircle(0f, 0f, coreR * 0.42f, fillPaint);
        c.restore();

        drawTrackPulseRing(c, cx, cy, maxR * 1.05f, sinceTrack, 0xFF9B4DFF, w, hasBg);
    }

    /** Sao lấp lánh nhẹ trên trời đêm (tránh vẽ dày lên vùng chính khi có nền hình minh hoạ). */
    private void drawSkyStars(Canvas c, int w, int h, boolean hasBg, boolean upperOnly) {
        int lim = MusicFxLogic.particleCount(speedKmh, SKY_STARS);
        fillPaint.setShader(null);
        for (int i = 0; i < lim; i++) {
            float sx = skyStarX[i] * w;
            float sy = skyStarY[i] * (upperOnly ? h * 0.85f : h);
            float fMul = faceZoneScale(sx, sy, w, h, hasBg);
            if (hasBg && sx > w * 0.45f && sy > h * 0.14f && (i % 3 != 0)) continue;
            float tw = 0.45f + 0.55f * (float) Math.sin(animTimeSec * 1.6f + skyStarPhase[i]);
            int al = pAlpha((int) (tw * fMul * (isNight ? 135f : 175f)));
            if (al <= 6) continue;
            int col = (i % 3 == 0) ? 0xFF00F5FF : (i % 3 == 1 ? 0xFFFFE680 : 0xFFFF8CE8);
            fillPaint.setColor(MusicFxLogic.withAlpha(col, al));
            c.drawCircle(sx, sy, skyStarR[i], fillPaint);
        }
    }

    // ───────────────────────────── Huy hiệu an toàn tốc độ (góc trên trái) ─────────────────────────────

    private void drawTopBadges(Canvas c, int w) {
        if (w < 220 || safetyBadgeText == null) return;
        float left = 12f;
        float top = 10f;
        float pillH = 28f;
        float padH = 12f;
        float sw = badgeTextPaint.measureText(safetyBadgeText);
        float spw = sw + padH * 2f;
        if (left + spw < w - 92f) {
            badgeRect.set(left, top, left + spw, top + pillH);
            badgeBgPaint.setColor(MusicFxLogic.withAlpha(amber, pAlpha(isNight ? 204 : 235)));
            c.drawRoundRect(badgeRect, pillH * 0.5f, pillH * 0.5f, badgeBgPaint);
            badgeTextPaint.setColor(0xFF0A0C10);
            c.drawText(safetyBadgeText, badgeRect.left + padH, top + 19.5f, badgeTextPaint);
        }
    }
}

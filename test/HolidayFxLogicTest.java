import java.nio.FloatBuffer;
import java.nio.IntBuffer;
import java.nio.ReadOnlyBufferException;

import com.lamslab.launcher.HolidayFxLogic;
import com.lamslab.launcher.HolidayTheme;

/**
 * Unit test cho HolidayFxLogic (Java 7 thuần, lặp lại được theo hạt giống ngẫu nhiên).
 * Kiểm chứng: trần hạt FULL/CALM, giới hạn FPS, không NaN, kẹp dt <= 100 ms,
 * tái sử dụng hạt ra ngoài, đúng 25 s chuyển CALM, tâm pháo hoa không rơi vào vùng cấm hero,
 * trần alpha <= 45% qua hero và <= 30% qua right, chu kỳ pháo hoa CALM 20–40 s,
 * bộ đệm chỉ-đọc cho Java2D, và NONE/id không hợp lệ không sinh gì.
 */
public class HolidayFxLogicTest {
    private static int pass = 0;
    private static int fail = 0;

    private static void ok(boolean cond, String msg) {
        if (cond) {
            pass++;
        } else {
            fail++;
            System.out.println("FAIL: " + msg);
        }
    }

    private static boolean isFinite(float v) {
        return !Float.isNaN(v) && !Float.isInfinite(v);
    }

    private static void applyRealAnchors(HolidayFxLogic fx) {
        // Bố cục thực tế trên màn 1920x720 của HomeActivity
        fx.setViewport(1920f, 720f);
        fx.setAnchors(
                124f, 20f, 1170f, 374f,   // hero
                168f, 72f, 418f, 322f,    // avatar (bên trái hero)
                1186f, 20f, 1900f, 600f   // right (lịch/nhạc)
        );
    }

    private static void assertAllFiniteAndInAlphaBounds(HolidayFxLogic fx, String ctx) {
        int cap = fx.getCapacity();
        int counted = 0;
        boolean allFinite = true;
        boolean alphaBoundsOk = true;
        boolean heroAlphaOk = true;
        boolean rightAlphaOk = true;

        for (int i = 0; i < cap; i++) {
            if (!fx.isActive(i)) continue;
            counted++;
            float x = fx.getX(i);
            float y = fx.getY(i);
            float px = fx.getPrevX(i);
            float py = fx.getPrevY(i);
            float vx = fx.getVx(i);
            float vy = fx.getVy(i);
            float sz = fx.getSize(i);
            float ang = fx.getAngle(i);
            float a = fx.getAlpha(i);
            float fl = fx.getFlip(i);

            if (!isFinite(x) || !isFinite(y) || !isFinite(px) || !isFinite(py)
                    || !isFinite(vx) || !isFinite(vy) || !isFinite(sz)
                    || !isFinite(ang) || !isFinite(a) || !isFinite(fl)) {
                allFinite = false;
            }
            if (a < -1e-6f || a > 1.0f + 1e-6f) {
                alphaBoundsOk = false;
            }
            if (fx.isInHero(x, y) && a > HolidayFxLogic.HERO_ALPHA_CAP + 1e-5f) {
                heroAlphaOk = false;
            }
            if (fx.isInRight(x, y) && a > HolidayFxLogic.RIGHT_ALPHA_CAP + 1e-5f) {
                rightAlphaOk = false;
            }
        }
        ok(counted == fx.getActiveCount(), ctx + ": activeCount khớp số khe hoạt động");
        ok(allFinite, ctx + ": mọi thuộc tính hạt hữu hạn (không NaN/Inf)");
        ok(alphaBoundsOk, ctx + ": alpha trong [0, 1]");
        ok(heroAlphaOk, ctx + ": alpha qua vùng hero <= 45%");
        ok(rightAlphaOk, ctx + ": alpha qua vùng right <= 30%");
    }

    public static void main(String[] args) {
        // ===== 1. Giới hạn FPS & hằng số =====
        int delayFull = HolidayFxLogic.frameDelayMs(true);
        int delayCalm = HolidayFxLogic.frameDelayMs(false);
        ok(delayFull >= 42 && (1000.0 / delayFull) <= 24.0, "FULL <= 24 fps (delay=" + delayFull + "ms)");
        ok(delayCalm >= 67 && (1000.0 / delayCalm) <= 15.0, "CALM <= 15 fps (delay=" + delayCalm + "ms)");
        ok(HolidayFxLogic.maxParticlesForMode(true) == 140, "Trần hạt FULL = 140");
        ok(HolidayFxLogic.maxParticlesForMode(false) == 45, "Trần hạt CALM = 45");

        // ===== 2. ID không có lễ (NONE / -1 / 99) thì không sinh gì =====
        int[] invalidIds = {HolidayTheme.NONE, -1, 99};
        for (int idx = 0; idx < invalidIds.length; idx++) {
            int badId = invalidIds[idx];
            HolidayFxLogic fx = new HolidayFxLogic(101L);
            applyRealAnchors(fx);
            fx.setHoliday(badId, false);
            fx.start(true);
            fx.burst();
            for (int s = 0; s < 200; s++) {
                fx.step(0.05f);
            }
            ok(!fx.isRunning(), "id=" + badId + " không chạy");
            ok(fx.getActiveCount() == 0, "id=" + badId + " không sinh hạt nào");
            ok(fx.getTotalBursts() == 0, "id=" + badId + " không bắn pháo hoa");
        }

        // ===== 3. Đúng 25 s chuyển FULL -> CALM & kẹp dt <= 100 ms =====
        {
            HolidayFxLogic fx = new HolidayFxLogic(2026L);
            applyRealAnchors(fx);
            fx.setHoliday(HolidayTheme.TET, false);
            fx.start(true);
            ok(fx.isRunning() && fx.isFullMode(), "Bắt đầu ở chế độ FULL");
            ok(fx.currentFrameDelayMs() == delayFull, "Đang FULL dùng frame delay FULL");

            // 499 bước x 0.05 s = 24.95 s -> vẫn FULL
            boolean neverExceededFull = true;
            for (int s = 0; s < 499; s++) {
                fx.step(0.05f);
                if (fx.getActiveCount() > HolidayFxLogic.MAX_PARTICLES_FULL) {
                    neverExceededFull = false;
                }
            }
            ok(neverExceededFull, "Suốt 24.95 s FULL không vượt 140 hạt");
            ok(fx.isFullMode(), "Tại 24.95 s vẫn là FULL");

            // Thêm đúng 0.05 s -> chạm mốc 25.00 s -> chuyển CALM ngay
            fx.step(0.05f);
            ok(!fx.isFullMode(), "Tại đúng 25.00 s đã chuyển sang CALM");
            ok(fx.currentFrameDelayMs() == delayCalm, "Sau 25 s dùng frame delay CALM");
            ok(fx.getActiveCount() <= HolidayFxLogic.MAX_PARTICLES_CALM,
                    "Ngay khi chuyển CALM số hạt <= 45 (got=" + fx.getActiveCount() + ")");

            // Tiếp tục chạy CALM 30 s nữa: không bao giờ vượt 45 hạt
            boolean neverExceededCalm = true;
            for (int s = 0; s < 600; s++) {
                fx.step(0.05f);
                if (fx.getActiveCount() > HolidayFxLogic.MAX_PARTICLES_CALM) {
                    neverExceededCalm = false;
                }
            }
            ok(neverExceededCalm, "Trong CALM 30 s không vượt 45 hạt");

            // burst() phát lại FULL 25 s
            fx.burst();
            ok(fx.isFullMode(), "burst() chuyển lại về FULL");
            ok(fx.getFullElapsedSec() < 0.001f, "burst() đặt lại đồng hồ 25 s về 0");

            // Kiểm tra kẹp dt <= 100 ms: truyền dt=5.0 s chỉ cộng tối đa 0.10 s
            fx.step(5.0f);
            ok(fx.getFullElapsedSec() <= 0.101f, "dt=5.0 s bị kẹp tối đa 100 ms (got=" + fx.getFullElapsedSec() + ")");
            ok(fx.isFullMode(), "Sau 1 bước dt=5.0 s bị kẹp vẫn đang FULL");

            // Truyền NaN / Inf / âm không hỏng trạng thái
            fx.step(Float.NaN);
            fx.step(Float.POSITIVE_INFINITY);
            fx.step(Float.NEGATIVE_INFINITY);
            fx.step(-1.0f);
            fx.step(0f);
            assertAllFiniteAndInAlphaBounds(fx, "Sau đầu vào dt xấu");
        }

        // ===== 4. Trần hạt, tái sử dụng hạt, chủng loại & không NaN cho TẤT CẢ 14 dịp (đêm + ngày) =====
        int[] holidays = HolidayTheme.ALL;
        int sampleRose83Night = 0;
        int sampleRose2010Night = 0;
        for (int hIdx = 0; hIdx < holidays.length; hIdx++) {
            int hid = holidays[hIdx];
            for (int dMode = 0; dMode < 2; dMode++) {
                boolean isDay = (dMode == 1);
                String tag = HolidayTheme.key(hid) + (isDay ? "/day" : "/night");
                HolidayFxLogic fx = new HolidayFxLogic(7000L + hid * 100L + dMode);
                applyRealAnchors(fx);
                fx.setHoliday(hid, isDay);
                fx.start(true);

                boolean capOk = true;
                boolean boundsOk = true;
                boolean sawLayer0 = false, sawLayer1 = false, sawLayer2 = false;
                boolean sawMai = false, sawDao = false, sawRocket = false, sawSpark = false;
                boolean sawRound = false, sawWillow = false, sawDouble = false, sawHeartBurst = false;
                boolean sawLantern = false, sawFirefly = false, sawStar = false, sawMeteor = false;
                boolean sawGoldStar = false, sawConfetti = false, sawRosePetal = false;
                boolean sawLacBird = false, sawBalloon = false, sawBubble = false;
                boolean sawLotusLantern = false, sawLotusPetal = false;
                boolean sawPaperPlane = false, sawHeart = false;
                boolean sawBrightOutside = false;

                // Mô phỏng 32 s (25 s FULL + 7 s CALM) ở bước 0.05 s (640 bước)
                for (int s = 0; s < 640; s++) {
                    if (s == 100) fx.burst(); // thử gọi burst giữa chừng
                    fx.step(0.05f);
                    int capLimit = fx.isFullMode()
                            ? HolidayFxLogic.MAX_PARTICLES_FULL
                            : HolidayFxLogic.MAX_PARTICLES_CALM;
                    if (fx.getActiveCount() > capLimit) capOk = false;

                    for (int i = 0; i < fx.getCapacity(); i++) {
                        if (!fx.isActive(i)) continue;
                        float x = fx.getX(i);
                        float y = fx.getY(i);
                        if (x < -140f || x > 2060f || y < -140f || y > 860f) {
                            boundsOk = false;
                        }
                        if (!fx.isInHero(x, y) && !fx.isInRight(x, y) && fx.getAlpha(i) > 0.46f) {
                            sawBrightOutside = true;
                        }
                        int k = fx.getKind(i);
                        if (k == HolidayFxLogic.KIND_SNOW) {
                            int lyr = fx.getLayer(i);
                            if (lyr == 0) sawLayer0 = true;
                            else if (lyr == 1) sawLayer1 = true;
                            else if (lyr == 2) sawLayer2 = true;
                        } else if (k == HolidayFxLogic.KIND_MAI_PETAL) sawMai = true;
                        else if (k == HolidayFxLogic.KIND_DAO_PETAL) sawDao = true;
                        else if (k == HolidayFxLogic.KIND_ROCKET) sawRocket = true;
                        else if (k == HolidayFxLogic.KIND_SPARK) {
                            sawSpark = true;
                            int st = fx.getLayer(i);
                            if (st == HolidayFxLogic.BURST_ROUND) sawRound = true;
                            else if (st == HolidayFxLogic.BURST_WILLOW) sawWillow = true;
                            else if (st == HolidayFxLogic.BURST_DOUBLE) sawDouble = true;
                            else if (st == HolidayFxLogic.BURST_HEART) sawHeartBurst = true;
                        }
                        else if (k == HolidayFxLogic.KIND_LANTERN) sawLantern = true;
                        else if (k == HolidayFxLogic.KIND_FIREFLY) sawFirefly = true;
                        else if (k == HolidayFxLogic.KIND_STAR) sawStar = true;
                        else if (k == HolidayFxLogic.KIND_SHOOTING_STAR) sawMeteor = true;
                        else if (k == HolidayFxLogic.KIND_GOLD_STAR) sawGoldStar = true;
                        else if (k == HolidayFxLogic.KIND_CONFETTI) sawConfetti = true;
                        else if (k == HolidayFxLogic.KIND_ROSE_PETAL) {
                            sawRosePetal = true;
                            if (!isDay && hid == HolidayTheme.PHU_NU_83 && sampleRose83Night == 0) {
                                sampleRose83Night = fx.getColor(i);
                            } else if (!isDay && hid == HolidayTheme.PHU_NU_20_10 && sampleRose2010Night == 0) {
                                sampleRose2010Night = fx.getColor(i);
                            }
                        }
                        else if (k == HolidayFxLogic.KIND_LAC_BIRD) sawLacBird = true;
                        else if (k == HolidayFxLogic.KIND_BALLOON) sawBalloon = true;
                        else if (k == HolidayFxLogic.KIND_BUBBLE) sawBubble = true;
                        else if (k == HolidayFxLogic.KIND_LOTUS_LANTERN) sawLotusLantern = true;
                        else if (k == HolidayFxLogic.KIND_LOTUS_PETAL) sawLotusPetal = true;
                        else if (k == HolidayFxLogic.KIND_PAPER_PLANE) sawPaperPlane = true;
                        else if (k == HolidayFxLogic.KIND_HEART) sawHeart = true;
                    }
                }

                ok(capOk, tag + ": không bao giờ vượt trần hạt FULL/CALM");
                ok(boundsOk, tag + ": mọi hạt trong biên hợp lệ (không trôi vô hạn)");
                ok(fx.getRecycledCount() > 0, tag + ": hạt ra ngoài được tái sử dụng (recycled=" + fx.getRecycledCount() + ")");
                ok(sawBrightOutside, tag + ": ngoài vùng hero/right vẫn giữ độ nổi rõ (>46%)");
                assertAllFiniteAndInAlphaBounds(fx, tag);

                if (hid == HolidayTheme.NOEL) {
                    ok(sawLayer0 && sawLayer1 && sawLayer2, tag + ": đủ 3 lớp tuyết (xa/vừa/6 cánh gần)");
                } else if (hid == HolidayTheme.TET) {
                    ok(sawMai && sawDao && sawRocket && sawSpark, tag + ": đủ hoa mai, hoa đào, tên lửa & tia pháo hoa");
                    ok(sawRound && sawWillow && sawDouble, tag + ": đủ 3 kiểu nổ pháo hoa (tròn, liễu rủ, hai tầng)");
                } else if (hid == HolidayTheme.TRUNGTHU) {
                    ok(sawLantern && sawFirefly && sawStar && sawMeteor, tag + ": đủ đèn trời, đom đóm, sao & sao băng");
                } else if (hid == HolidayTheme.QUOCKHANH || hid == HolidayTheme.LE_30_4) {
                    ok(sawGoldStar && sawRocket && sawSpark, tag + ": đủ sao vàng & pháo hoa đỏ vàng");
                    ok(sawRound && sawWillow && sawDouble, tag + ": đủ 3 kiểu nổ pháo hoa đỏ/vàng");
                } else if (hid == HolidayTheme.TET_DUONG) {
                    ok(sawConfetti && sawRocket && sawSpark, tag + ": đủ kim tuyến & pháo hoa nhiều màu");
                    ok(sawRound && sawWillow && sawDouble, tag + ": đủ 3 kiểu nổ pháo hoa Tết Dương");
                } else if (hid == HolidayTheme.PHU_NU_83 || hid == HolidayTheme.PHU_NU_20_10) {
                    ok(sawRosePetal && !sawRocket && !sawSpark, tag + ": có cánh hồng rơi, không pháo hoa");
                } else if (hid == HolidayTheme.GIO_TO) {
                    ok(sawLacBird && !sawRocket && !sawSpark && fx.getTotalBursts() == 0,
                            tag + ": chim Lạc bay ngang, trang nghiêm KHÔNG pháo hoa");
                } else if (hid == HolidayTheme.THIEU_NHI) {
                    ok(sawBalloon && sawBubble && !sawRocket, tag + ": bóng bay & bong bóng xà phòng");
                } else if (hid == HolidayTheme.VU_LAN) {
                    ok(sawLotusLantern && sawLotusPetal && !sawRocket && !sawSpark && fx.getTotalBursts() == 0,
                            tag + ": hoa đăng trôi & cánh sen rơi, ấm áp KHÔNG pháo hoa");
                } else if (hid == HolidayTheme.NHA_GIAO) {
                    ok(sawPaperPlane && sawRosePetal && !sawRocket, tag + ": máy bay giấy bay ngang & hoa");
                } else if (hid == HolidayTheme.BIRTHDAY) {
                    ok(sawBalloon && sawConfetti && !sawRocket, tag + ": bóng bay bay lên, kim tuyến & pháo giấy");
                } else if (hid == HolidayTheme.WEDDING) {
                    ok(sawHeart && sawRosePetal && sawRocket && sawSpark && sawHeartBurst,
                            tag + ": tim bay lên, cánh hồng & pháo hoa hình trái tim ở FULL");
                }
            }
        }
        ok(sampleRose83Night != 0 && sampleRose2010Night != 0 && sampleRose83Night != sampleRose2010Night,
                "Cánh hồng 8/3 và 20/10 dùng bảng màu khác nhau");

        // Kiểm tra thêm: WEDDING ở mức CALM KHÔNG bắn pháo hoa
        {
            HolidayFxLogic fx = new HolidayFxLogic(1414L);
            applyRealAnchors(fx);
            fx.setHoliday(HolidayTheme.WEDDING, false);
            fx.start(false); // khởi chạy thẳng CALM
            for (int s = 0; s < 600; s++) fx.step(0.10f); // 60 s CALM
            ok(fx.getTotalBursts() == 0, "WEDDING ở CALM không bắn pháo hoa (chỉ ở FULL)");
            ok(fx.getActiveCount() <= HolidayFxLogic.MAX_PARTICLES_CALM, "WEDDING CALM <= 45 hạt");
        }

        // ===== 5. Tâm pháo hoa KHÔNG rơi vào vùng chữ cấm của hero (nhiều bố cục neo) =====
        int[] fwHolidays = {
            HolidayTheme.TET, HolidayTheme.QUOCKHANH,
            HolidayTheme.TET_DUONG, HolidayTheme.LE_30_4, HolidayTheme.WEDDING
        };
        for (int hIdx = 0; hIdx < fwHolidays.length; hIdx++) {
            int hid = fwHolidays[hIdx];
            for (int cfg = 0; cfg < 3; cfg++) {
                HolidayFxLogic fx = new HolidayFxLogic(9000L + hid * 10L + cfg);
                fx.setViewport(1920f, 720f);
                if (cfg == 0) {
                    // Bố cục HomeActivity: avatar bên trái hero -> vùng chữ nửa phải hero
                    fx.setAnchors(124f, 20f, 1170f, 374f, 168f, 72f, 418f, 322f, 1186f, 20f, 1900f, 600f);
                } else if (cfg == 1) {
                    // Không có avatar -> toàn bộ hero là vùng cấm
                    fx.setAnchors(280f, 40f, 1240f, 360f, 0f, 0f, 0f, 0f, 1260f, 40f, 1880f, 600f);
                } else {
                    // Avatar bên phải hero -> vùng chữ nửa trái hero
                    fx.setAnchors(124f, 20f, 1170f, 374f, 880f, 72f, 1130f, 322f, 1186f, 20f, 1900f, 600f);
                }
                fx.setHoliday(hid, false);
                fx.start(true);

                // Chạy 40 s (gọi burst tại t=20 s để gom thật nhiều tâm nổ)
                for (int s = 0; s < 800; s++) {
                    if (s == 400) fx.burst();
                    fx.step(0.05f);
                }

                int rec = fx.getBurstCenterRecordCount();
                ok(rec >= 12, HolidayTheme.key(hid) + "/cfg" + cfg + ": có đủ quả nổ để kiểm chứng (count=" + rec + ")");
                boolean allOutsideForbid = true;
                boolean allUpperHalf = true;
                for (int b = 0; b < rec; b++) {
                    float bx = fx.getRecordedBurstX(b);
                    float by = fx.getRecordedBurstY(b);
                    if (fx.isInHeroTextZone(bx, by)) {
                        allOutsideForbid = false;
                    }
                    if (by <= 0f || by > 720f * 0.55f) {
                        allUpperHalf = false;
                    }
                }
                ok(allOutsideForbid, HolidayTheme.key(hid) + "/cfg" + cfg + ": 100% tâm pháo hoa nằm ngoài vùng chữ cấm của hero");
                ok(allUpperHalf, HolidayTheme.key(hid) + "/cfg" + cfg + ": 100% tâm pháo hoa nổ ở nửa trên màn hình");
            }
        }

        // ===== 6. Pháo hoa CALM mỗi 20–40 s một quả nhỏ =====
        int[] calmFwHolidays = {
            HolidayTheme.TET, HolidayTheme.QUOCKHANH,
            HolidayTheme.TET_DUONG, HolidayTheme.LE_30_4
        };
        for (int hIdx = 0; hIdx < calmFwHolidays.length; hIdx++) {
            int hid = calmFwHolidays[hIdx];
            HolidayFxLogic fx = new HolidayFxLogic(5555L + hid);
            applyRealAnchors(fx);
            fx.setHoliday(hid, false);
            fx.start(false); // khởi chạy thẳng ở CALM

            float initInterval = fx.getLastScheduledCalmFwInterval();
            ok(initInterval >= 20.0f && initInterval <= 40.0f,
                    HolidayTheme.key(hid) + ": lịch pháo hoa CALM trong [20, 40] s (got=" + initInterval + ")");

            // Chạy 120 s CALM
            boolean capCalmOk = true;
            for (int s = 0; s < 1200; s++) {
                fx.step(0.10f);
                if (fx.getActiveCount() > HolidayFxLogic.MAX_PARTICLES_CALM) {
                    capCalmOk = false;
                }
            }
            int bursts = fx.getTotalBursts();
            ok(capCalmOk, HolidayTheme.key(hid) + " CALM 120 s không vượt 45 hạt");
            ok(bursts >= 2 && bursts <= 6,
                    HolidayTheme.key(hid) + " CALM 120 s nổ thưa đúng nhịp 20–40 s (bursts=" + bursts + ")");
        }

        // ===== 7. Tái lập theo hạt giống ngẫu nhiên (Determinism) =====
        {
            HolidayFxLogic a = new HolidayFxLogic(424242L);
            HolidayFxLogic b = new HolidayFxLogic(424242L);
            applyRealAnchors(a);
            applyRealAnchors(b);
            a.setHoliday(HolidayTheme.TET, false);
            b.setHoliday(HolidayTheme.TET, false);
            a.start(true);
            b.start(true);
            for (int s = 0; s < 300; s++) {
                a.step(0.05f);
                b.step(0.05f);
            }
            boolean exactMatch = (a.getActiveCount() == b.getActiveCount())
                    && (a.getTotalBursts() == b.getTotalBursts());
            for (int i = 0; i < a.getCapacity() && exactMatch; i++) {
                if (a.getKind(i) != b.getKind(i)
                        || Float.compare(a.getX(i), b.getX(i)) != 0
                        || Float.compare(a.getY(i), b.getY(i)) != 0
                        || Float.compare(a.getAlpha(i), b.getAlpha(i)) != 0
                        || a.getColor(i) != b.getColor(i)) {
                    exactMatch = false;
                }
            }
            ok(exactMatch, "Cùng hạt giống cho kết quả mô phỏng giống hệt nhau từng bit");
        }

        // ===== 8. Bộ đệm trạng thái chỉ-đọc cho Java2D =====
        {
            HolidayFxLogic fx = new HolidayFxLogic(888L);
            applyRealAnchors(fx);
            fx.setHoliday(HolidayTheme.NOEL, true);
            fx.start(true);
            fx.step(0.042f);

            FloatBuffer xb = fx.getXBuffer();
            FloatBuffer yb = fx.getYBuffer();
            FloatBuffer ab = fx.getAlphaBuffer();
            IntBuffer kb = fx.getKindBuffer();
            IntBuffer cb = fx.getColorBuffer();

            ok(xb.isReadOnly() && yb.isReadOnly() && ab.isReadOnly()
                    && kb.isReadOnly() && cb.isReadOnly(),
                    "Mọi buffer trạng thái đều chỉ-đọc (isReadOnly == true)");
            boolean threw = false;
            try {
                xb.put(0, 123f);
            } catch (ReadOnlyBufferException e) {
                threw = true;
            }
            ok(threw, "Ghi vào FloatBuffer chỉ-đọc ném ReadOnlyBufferException");

            boolean matchIdx = true;
            for (int i = 0; i < fx.getCapacity(); i++) {
                if (Float.compare(xb.get(i), fx.getX(i)) != 0
                        || Float.compare(yb.get(i), fx.getY(i)) != 0
                        || Float.compare(ab.get(i), fx.getAlpha(i)) != 0
                        || kb.get(i) != fx.getKind(i)
                        || cb.get(i) != fx.getColor(i)) {
                    matchIdx = false;
                    break;
                }
            }
            ok(matchIdx, "Dữ liệu trong buffer chỉ-đọc khớp 100% getter theo chỉ số");

            // Kiểm tra màu ngày khác màu đêm cho Noel (xanh băng vs trắng)
            int daySnowColor = 0;
            for (int i = 0; i < fx.getCapacity(); i++) {
                if (fx.getKind(i) == HolidayFxLogic.KIND_SNOW) {
                    daySnowColor = fx.getColor(i);
                    break;
                }
            }
            fx.setHoliday(HolidayTheme.NOEL, false);
            int nightSnowColor = 0;
            for (int i = 0; i < fx.getCapacity(); i++) {
                if (fx.getKind(i) == HolidayFxLogic.KIND_SNOW) {
                    nightSnowColor = fx.getColor(i);
                    break;
                }
            }
            ok(daySnowColor != 0 && nightSnowColor != 0 && daySnowColor != nightSnowColor,
                    "Màu tuyết ban ngày khác ban đêm để nổi trên thẻ trắng");
        }

        // ===== 9. Hiệu năng step() (không cấp phát, cực nhẹ cho chip yếu) =====
        {
            HolidayFxLogic fx = new HolidayFxLogic(999L);
            applyRealAnchors(fx);
            fx.setHoliday(HolidayTheme.TET, false);
            fx.start(true);
            // Làm nóng JIT
            for (int s = 0; s < 500; s++) fx.step(0.042f);
            fx.burst();
            long t0 = System.nanoTime();
            for (int s = 0; s < 1000; s++) {
                if (s % 400 == 0) fx.burst();
                fx.step(0.042f);
            }
            long elapsedNs = System.nanoTime() - t0;
            double avgMs = (elapsedNs / 1000.0) / 1000000.0;
            ok(avgMs < 1.0, "HolidayFxLogic.step() trung bình < 1.0 ms (avg=" + String.format("%.4f", avgMs) + " ms)");
        }

        System.out.println("HolidayFxLogicTest: " + pass + " pass, " + fail + " fail");
        if (fail > 0) System.exit(1);
    }
}

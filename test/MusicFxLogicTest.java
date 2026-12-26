import java.util.Random;
import com.lamslab.launcher.MusicFxLogic;

public class MusicFxLogicTest {
    static int fail = 0;

    static void ok(String name, boolean c) {
        System.out.println((c ? "PASS " : "FAIL ") + name);
        if (!c) fail++;
    }

    public static void main(String[] args) {
        // 1. 16 hiệu ứng neon + nền hình minh hoạ (đánh số lại 1..16)
        ok("mặc định là MODE_RANDOM (0)", MusicFxLogic.DEFAULT_MODE == MusicFxLogic.MODE_RANDOM);
        ok("hằng số chuẩn 16 FX: MODE_OFF=-1, MODE_RANDOM=0, FX_COUNT=16, MAX_FX_MODE=16",
                MusicFxLogic.MODE_OFF == -1 && MusicFxLogic.MODE_RANDOM == 0
                        && MusicFxLogic.MIN_FX_MODE == 1 && MusicFxLogic.MAX_FX_MODE == 16
                        && MusicFxLogic.FX_COUNT == 16
                        && MusicFxLogic.MODE_NEON_CAT_EARS == 1
                        && MusicFxLogic.MODE_RAINBOW_RING == 2
                        && MusicFxLogic.MODE_ECLIPSE == 3
                        && MusicFxLogic.MODE_VINYL == 4
                        && MusicFxLogic.MODE_WAVE_WINGS == 5
                        && MusicFxLogic.MODE_NEON_EQ == 6
                        && MusicFxLogic.MODE_FIREWORKS == 7
                        && MusicFxLogic.MODE_STAGE_LIGHTS == 8
                        && MusicFxLogic.MODE_LASER_FAN == 9
                        && MusicFxLogic.MODE_SPEAKER_BUMP == 10
                        && MusicFxLogic.MODE_CONFETTI == 11
                        && MusicFxLogic.MODE_SYNTH_GRID == 12
                        && MusicFxLogic.MODE_SONIC_RINGS == 13
                        && MusicFxLogic.MODE_AURORA == 14
                        && MusicFxLogic.MODE_HEART_NEON == 15
                        && MusicFxLogic.MODE_GALAXY == 16);

        boolean allBg = !MusicFxLogic.usesSceneBg(MusicFxLogic.MODE_OFF)
                && !MusicFxLogic.usesSceneBg(MusicFxLogic.MODE_RANDOM);
        for (int m = 1; m <= 16; m++) {
            if (!MusicFxLogic.isVisualFx(m) || !MusicFxLogic.usesSceneBg(m)) allBg = false;
        }
        ok("cả 16 hiệu ứng (1..16) đều dùng nền hình minh hoạ; OFF/RANDOM thì không", allBg);

        String[] expectedNames = {
            "Ngẫu nhiên",
            "Tai mèo neon",
            "Vòng phổ cầu vồng",
            "Nhật thực",
            "Đĩa than neon",
            "Cánh sóng",
            "Cột EQ neon",
            "Pháo hoa",
            "Đèn sân khấu",
            "Tia laser",
            "Loa rung",
            "Confetti",
            "Sàn nhảy synthwave",
            "Vòng sóng âm",
            "Cực quang",
            "Trái tim",
            "Thiên hà"
        };
        boolean namesOk = true;
        for (int m = 0; m <= 16; m++) {
            if (!expectedNames[m].equals(MusicFxLogic.modeName(m))) namesOk = false;
            if (m >= 1 && !(m + " · " + expectedNames[m]).equals(MusicFxLogic.modeLabel(m))) namesOk = false;
        }
        ok("đủ 16 tên & nhãn hiệu ứng khớp đề bài T09", namesOk);

        // 2. Chuyển đổi pref 1 lần từ thang cũ 1..30 sang 1..16 + khoá phiên bản không chuyển hai lần
        ok("migrateLegacyMode giữ nguyên MODE_OFF (-1) & MODE_RANDOM (0)",
                MusicFxLogic.migrateLegacyMode(MusicFxLogic.MODE_OFF) == MusicFxLogic.MODE_OFF
                        && MusicFxLogic.migrateLegacyMode(MusicFxLogic.MODE_RANDOM) == MusicFxLogic.MODE_RANDOM);
        ok("migrateLegacyMode khớp đủ 14 ánh xạ chỉ định",
                MusicFxLogic.migrateLegacyMode(27) == 1
                        && MusicFxLogic.migrateLegacyMode(29) == 2
                        && MusicFxLogic.migrateLegacyMode(28) == 3
                        && MusicFxLogic.migrateLegacyMode(2) == 4
                        && MusicFxLogic.migrateLegacyMode(5) == 5
                        && MusicFxLogic.migrateLegacyMode(20) == 6
                        && MusicFxLogic.migrateLegacyMode(19) == 7
                        && MusicFxLogic.migrateLegacyMode(17) == 8
                        && MusicFxLogic.migrateLegacyMode(23) == 9
                        && MusicFxLogic.migrateLegacyMode(18) == 10
                        && MusicFxLogic.migrateLegacyMode(25) == 11
                        && MusicFxLogic.migrateLegacyMode(22) == 12
                        && MusicFxLogic.migrateLegacyMode(26) == 13
                        && MusicFxLogic.migrateLegacyMode(1) == 14);
        int[] unmappedLegacy = {3, 4, 6, 7, 8, 9, 10, 11, 12, 13, 14, 15, 16, 21, 24, 30, 99, -5};
        boolean unmappedOk = true;
        for (int u : unmappedLegacy) {
            if (MusicFxLogic.migrateLegacyMode(u) != MusicFxLogic.MODE_RANDOM) unmappedOk = false;
        }
        ok("migrateLegacyMode đưa các mode cũ còn lại về MODE_RANDOM (0)", unmappedOk);

        // Kiểm khoá phiên bản: ver=1 chuyển 1 lần, ver=PREF_VERSION_NEON16 giữ nguyên không chuyển lần hai
        int afterFirstMig = MusicFxLogic.resolvePrefMode(27, true, 1); // 27 -> 1
        int afterSecondRead = MusicFxLogic.resolvePrefMode(afterFirstMig, true, MusicFxLogic.PREF_VERSION_NEON16); // giữ 1, KHÔNG chuyển thành 14!
        int afterSecondRead2 = MusicFxLogic.resolvePrefMode(2, true, MusicFxLogic.PREF_VERSION_NEON16); // giữ 2, KHÔNG chuyển thành 4!
        ok("resolvePrefMode có khoá phiên bản: chuyển 1 lần từ ver 1, đọc lại ở ver mới không chuyển hai lần",
                afterFirstMig == 1 && afterSecondRead == 1 && afterSecondRead2 == 2
                        && MusicFxLogic.resolvePrefMode(1, true, 1) == 14
                        && MusicFxLogic.resolvePrefMode(15, true, MusicFxLogic.PREF_VERSION_NEON16) == 15
                        && MusicFxLogic.resolvePrefMode(16, true, MusicFxLogic.PREF_VERSION_NEON16) == 16
                        && MusicFxLogic.resolvePrefMode(MusicFxLogic.MODE_OFF, true, 1) == MusicFxLogic.MODE_OFF
                        && MusicFxLogic.resolvePrefMode(27, false, 1) == MusicFxLogic.MODE_RANDOM
                        && MusicFxLogic.resolvePrefMode(5, false, MusicFxLogic.PREF_VERSION_NEON16) == MusicFxLogic.MODE_RANDOM);

        ok("clampMode hợp lệ -1..16 & ngoài biên -> mặc định 0",
                MusicFxLogic.clampMode(-1) == -1 && MusicFxLogic.clampMode(0) == 0
                        && MusicFxLogic.clampMode(1) == 1 && MusicFxLogic.clampMode(16) == 16
                        && MusicFxLogic.clampMode(-2) == 0 && MusicFxLogic.clampMode(17) == 0);

        // 3. Hộp chọn: 1 danh sách phẳng Ngẫu nhiên + 16 FX + Tắt = 18 mục
        ok("đủ 18 lựa chọn hộp thoại (Ngẫu nhiên + 16 FX + Tắt)",
                MusicFxLogic.DIALOG_MODES.length == 18 && MusicFxLogic.DIALOG_LABELS.length == 18
                        && MusicFxLogic.DIALOG_MODES[0] == MusicFxLogic.MODE_RANDOM
                        && MusicFxLogic.DIALOG_MODES[1] == 1
                        && MusicFxLogic.DIALOG_MODES[16] == 16
                        && MusicFxLogic.DIALOG_MODES[17] == MusicFxLogic.MODE_OFF);
        for (int m = MusicFxLogic.MODE_OFF; m <= MusicFxLogic.MAX_FX_MODE; m++) {
            int idx = MusicFxLogic.dialogIndexForMode(m);
            ok("round-trip dialog mode " + m + " (" + MusicFxLogic.modeName(m) + ")",
                    MusicFxLogic.modeForDialogIndex(idx) == m
                            && MusicFxLogic.modeName(m).length() > 0);
        }

        // 4. Vòng bấm tuần tự 1..16 -> Ngẫu nhiên (0) -> 1 (và Tắt -1 -> 1)
        boolean cycleOk = true;
        for (int m = 1; m < 16; m++) {
            if (MusicFxLogic.nextCycleMode(m) != m + 1) cycleOk = false;
        }
        cycleOk = cycleOk
                && MusicFxLogic.nextCycleMode(16) == MusicFxLogic.MODE_RANDOM
                && MusicFxLogic.nextCycleMode(MusicFxLogic.MODE_RANDOM) == 1
                && MusicFxLogic.nextCycleMode(MusicFxLogic.MODE_OFF) == 1;
        ok("vòng mode 1->2->...->16->Ngẫu nhiên(0)->1 và Tắt(-1)->1", cycleOk);

        // 5. Chọn ngẫu nhiên KHÁC hiệu ứng hiện tại & phủ đủ 16 FX
        boolean allDiffDet = true;
        boolean allInRangeDet = true;
        for (int cur = 1; cur <= 16; cur++) {
            boolean[] seen = new boolean[17];
            for (int raw = -16; raw <= 48; raw++) {
                int picked = MusicFxLogic.pickRandomFx(cur, raw);
                if (picked < 1 || picked > 16) allInRangeDet = false;
                if (picked == cur) allDiffDet = false;
                if (picked >= 1 && picked <= 16) seen[picked] = true;
            }
            int distinct = 0;
            for (int k = 1; k <= 16; k++) if (seen[k]) distinct++;
            if (distinct != 15) allDiffDet = false;
        }
        ok("pickRandomFx(cur, raw) luôn trong 1..16, luôn != cur, phủ đủ 15 FX còn lại", allInRangeDet && allDiffDet);

        Random rng = new Random(42L);
        int curFx = 1;
        boolean rngOk = true;
        boolean[] seenRng = new boolean[17];
        for (int step = 0; step < 600; step++) {
            int nextFx = MusicFxLogic.pickRandomFx(curFx, rng);
            if (nextFx < 1 || nextFx > 16 || nextFx == curFx) {
                rngOk = false;
                break;
            }
            seenRng[nextFx] = true;
            curFx = nextFx;
        }
        int covered = 0;
        for (int k = 1; k <= 16; k++) if (seenRng[k]) covered++;
        ok("pickRandomFx(cur, Random) 600 lượt không lặp liền kề & phủ đủ 16 FX", rngOk && covered == 16);

        boolean[] seenInit = new boolean[17];
        for (int raw = 0; raw < 16; raw++) {
            int p = MusicFxLogic.pickRandomFx(MusicFxLogic.MODE_OFF, raw);
            if (p >= 1 && p <= 16) seenInit[p] = true;
        }
        int initCov = 0;
        for (int k = 1; k <= 16; k++) if (seenInit[k]) initCov++;
        ok("pickRandomFx từ trạng thái Tắt phủ đủ 16 FX (1..16)", initCov == 16);

        // 6. Tránh lặp 3 bài gần nhất (pickRandomFxAvoiding + pushRecentFx)
        int[] recent = new int[MusicFxLogic.RECENT_HISTORY_LIMIT];
        int recentCnt = 0;
        boolean avoidOk = true;
        boolean[] seenAvoid = new boolean[17];
        Random rng2 = new Random(99L);
        for (int step = 0; step < 600; step++) {
            int picked = MusicFxLogic.pickRandomFxAvoiding(recent, recentCnt, rng2);
            if (picked < 1 || picked > 16) { avoidOk = false; break; }
            for (int r = 0; r < recentCnt; r++) {
                if (recent[r] == picked) { avoidOk = false; break; }
            }
            if (!avoidOk) break;
            seenAvoid[picked] = true;
            recentCnt = MusicFxLogic.pushRecentFx(recent, recentCnt, picked);
        }
        int avoidCov = 0;
        for (int k = 1; k <= 16; k++) if (seenAvoid[k]) avoidCov++;
        ok("pickRandomFxAvoiding 600 lượt không lặp 3 bài gần nhất & phủ đủ 16 FX", avoidOk && avoidCov == 16);

        int[] fixedRecent = {1, 15, 16};
        boolean[] seenFixed = new boolean[17];
        boolean fixedOk = true;
        for (int raw = 0; raw < 13; raw++) {
            int p = MusicFxLogic.pickRandomFxAvoiding(fixedRecent, 3, raw);
            if (p == 1 || p == 15 || p == 16 || p < 1 || p > 16) fixedOk = false;
            else seenFixed[p] = true;
        }
        int fixedCov = 0;
        for (int k = 1; k <= 16; k++) if (seenFixed[k]) fixedCov++;
        ok("pickRandomFxAvoiding tránh đúng [1,15,16] và phủ đều 13 FX còn lại", fixedOk && fixedCov == 13);

        // 7. Túi xáo trộn ảnh nền không lặp tới khi hết bộ (BgShuffleBag) + đổi ảnh 60 s bài dài
        MusicFxLogic.BgShuffleBag bag = new MusicFxLogic.BgShuffleBag();
        bag.reset(0, new Random(1L));
        ok("BgShuffleBag rỗng trả -1", bag.size() == 0 && bag.next(new Random(1L)) == -1);
        bag.reset(1, new Random(1L));
        ok("BgShuffleBag 1 ảnh luôn trả 0", bag.size() == 1 && bag.next(new Random(1L)) == 0 && bag.next(new Random(1L)) == 0);

        int[] testCounts = {3, 4, 24};
        boolean shuffleAllOk = true;
        for (int n : testCounts) {
            Random bRng = new Random(1234L + n);
            bag.reset(n, bRng);
            int prevLast = -1;
            for (int cycle = 0; cycle < 10; cycle++) {
                boolean[] seen = new boolean[n];
                int firstInCycle = -1;
                int lastInCycle = -1;
                for (int step = 0; step < n; step++) {
                    int idx = bag.next(bRng);
                    if (idx < 0 || idx >= n || seen[idx]) {
                        shuffleAllOk = false;
                        break;
                    }
                    seen[idx] = true;
                    if (step == 0) firstInCycle = idx;
                    if (step == n - 1) lastInCycle = idx;
                }
                if (prevLast >= 0 && firstInCycle == prevLast) {
                    shuffleAllOk = false;
                }
                prevLast = lastInCycle;
            }
        }
        ok("BgShuffleBag (3, 4, 24 ảnh) không lặp trong từng vòng & không trùng biên giữa hai vòng", shuffleAllOk);

        ok("shouldRotateBgOnLongTrack chỉ bật khi đang phát, >1 ảnh, <40 km/h và đủ 60 s",
                MusicFxLogic.BG_CROSSFADE_MS == 500L
                        && MusicFxLogic.BG_LONG_TRACK_ROTATE_MS == 60000L
                        && MusicFxLogic.MAX_SCENE_BGS == 24
                        && MusicFxLogic.shouldRotateBgOnLongTrack(60000L, 0f, true, 3)
                        && MusicFxLogic.shouldRotateBgOnLongTrack(65000L, 39.9f, true, 24)
                        && !MusicFxLogic.shouldRotateBgOnLongTrack(59999L, 0f, true, 3)
                        && !MusicFxLogic.shouldRotateBgOnLongTrack(60000L, 40f, true, 3)
                        && !MusicFxLogic.shouldRotateBgOnLongTrack(60000L, 85f, true, 3)
                        && !MusicFxLogic.shouldRotateBgOnLongTrack(60000L, 0f, false, 3)
                        && !MusicFxLogic.shouldRotateBgOnLongTrack(60000L, 0f, true, 1));

        // 8. Phát hiện đổi bài theo metadata title
        ok("isTrackTitleChanged phát hiện đúng khi đổi tên bài",
                MusicFxLogic.isTrackTitleChanged("Tìm Em", "Nàng Thơ")
                        && !MusicFxLogic.isTrackTitleChanged("Tìm Em", "Tìm Em")
                        && !MusicFxLogic.isTrackTitleChanged("Tìm Em", "  Tìm Em  ")
                        && !MusicFxLogic.isTrackTitleChanged("", "Nàng Thơ")
                        && !MusicFxLogic.isTrackTitleChanged("Tìm Em", null));

        // 9. Ngưỡng an toàn tốc độ (giữ nguyên hằng số)
        ok("0 km/h -> TIER_FULL, amp 1.0, 33ms", MusicFxLogic.speedTier(0f) == MusicFxLogic.TIER_FULL
                && MusicFxLogic.amplitudeScale(0f) == 1.0f && MusicFxLogic.frameDelayMs(0f) == 33L);
        ok("39.9 km/h -> TIER_FULL, spin 1.0, badge null", MusicFxLogic.speedTier(39.9f) == MusicFxLogic.TIER_FULL
                && MusicFxLogic.vinylSpinScale(39.9f) == 1.0f && MusicFxLogic.safetyBadgeLabel(39.9f) == null);
        ok("40 km/h -> TIER_CALM, amp 0.5, 42ms (~24fps), spin 0.5",
                MusicFxLogic.speedTier(40f) == MusicFxLogic.TIER_CALM
                        && MusicFxLogic.amplitudeScale(40f) == 0.5f
                        && MusicFxLogic.frameDelayMs(40f) == 42L
                        && MusicFxLogic.vinylSpinScale(40f) == 0.5f
                        && "Dịu nhẹ".equals(MusicFxLogic.safetyBadgeLabel(40f)));
        ok("79.9 km/h -> vẫn TIER_CALM", MusicFxLogic.speedTier(79.9f) == MusicFxLogic.TIER_CALM);
        ok("80 km/h -> TIER_MINIMAL, dừng xoay, badge Tối giản",
                MusicFxLogic.speedTier(80f) == MusicFxLogic.TIER_MINIMAL
                        && MusicFxLogic.amplitudeScale(80f) == 0.15f
                        && MusicFxLogic.vinylSpinScale(80f) == 0.0f
                        && "Tối giản".equals(MusicFxLogic.safetyBadgeLabel(80f)));
        ok("giảm số hạt theo tốc độ",
                MusicFxLogic.particleCount(20f, 56) == 56
                        && MusicFxLogic.particleCount(55f, 56) < 40
                        && MusicFxLogic.particleCount(85f, 56) <= 16);
        ok("NaN tốc độ -> an toàn ở TIER_FULL", MusicFxLogic.speedTier(Float.NaN) == MusicFxLogic.TIER_FULL);

        // 10. Hàng đợi bài kế tiếp
        long[] ids = {10L, 20L, 30L, 40L};
        String[] titles = {"Bài A", "Bài B", "Bài C", "Bài D"};
        ok("khớp activeId giữa hàng -> bài kế i+1",
                MusicFxLogic.findNextQueueIndex(ids, titles, 20L, "Bài B") == 2);
        ok("khớp activeId bài cuối -> -1",
                MusicFxLogic.findNextQueueIndex(ids, titles, 40L, "Bài D") == -1);
        ok("activeId không rõ (-1) -> fallback khớp tên bài hiện tại",
                MusicFxLogic.findNextQueueIndex(ids, titles, MusicFxLogic.UNKNOWN_QUEUE_ID, "Bài A") == 1);
        ok("activeId lạ & không trùng tên -> lấy index 0",
                MusicFxLogic.findNextQueueIndex(ids, titles, 999L, "Bài Đang Phát") == 0);
        ok("hàng đợi null/rỗng -> -1",
                MusicFxLogic.findNextQueueIndex(null, null, 10L, "A") == -1
                        && MusicFxLogic.findNextQueueIndex(new long[0], new String[0], 10L, "A") == -1);

        int[] up3 = MusicFxLogic.pickUpcomingIndices(ids, titles, 10L, "Bài A", 3);
        ok("pickUpcomingIndices lấy đúng 3 bài kế [1,2,3]",
                up3.length == 3 && up3[0] == 1 && up3[1] == 2 && up3[2] == 3);
        int[] upEnd = MusicFxLogic.pickUpcomingIndices(ids, titles, 30L, "Bài C", 3);
        ok("pickUpcomingIndices gần cuối chỉ lấy phần còn lại [3]",
                upEnd.length == 1 && upEnd[0] == 3);
        ok("skipToQueueItem khi id hợp lệ, fallback skipToNext khi UNKNOWN_ID",
                MusicFxLogic.shouldUseSkipToQueueItem(20L) && !MusicFxLogic.shouldUseSkipToQueueItem(MusicFxLogic.UNKNOWN_QUEUE_ID));

        // 11. Pha màu ARGB & an toàn lái (đêm ≤ 80% alpha, beat ≥ 350 ms, flash ≥ 400 ms)
        int mid = MusicFxLogic.mixArgb(0xFF000000, 0xFFFFFFFF, 0.5f);
        ok("mixArgb đen + trắng 0.5 ~ xám 0xFF808080",
                ((mid >> 24) & 0xFF) == 0xFF && ((mid >> 16) & 0xFF) >= 127 && ((mid >> 16) & 0xFF) <= 128);
        int al = MusicFxLogic.withAlpha(0xFF3DA9FC, 128);
        ok("withAlpha gắn đúng kênh alpha", ((al >> 24) & 0xFF) == 128 && (al & 0x00FFFFFF) == 0x3DA9FC);
        int shifted = MusicFxLogic.shiftHueArgb(0xFF3DA9FC, 118f, 1.15f, 1.0f);
        ok("shiftHueArgb sinh màu phụ hài hoà khác accent và opaque",
                ((shifted >> 24) & 0xFF) == 0xFF && shifted != 0xFF3DA9FC);

        ok("partyAlpha bản đêm hạ đỉnh ≤ 204 (80%), bản ngày giữ tới 255",
                MusicFxLogic.NIGHT_MAX_ALPHA == 204
                        && MusicFxLogic.partyAlpha(255, true) == 204
                        && MusicFxLogic.partyAlpha(180, true) == 180
                        && MusicFxLogic.partyAlpha(255, false) == 255);
        ok("flashAllowed chỉ cho phép < 40 km/h; 40..79 và >=80 bỏ flash",
                MusicFxLogic.flashAllowed(0f) && MusicFxLogic.flashAllowed(39.9f)
                        && !MusicFxLogic.flashAllowed(40f) && !MusicFxLogic.flashAllowed(80f));

        // 12. BeatTracker: giới hạn an toàn beat ≥ 350 ms & flash ≥ 400 ms
        MusicFxLogic.BeatTracker bt = new MusicFxLogic.BeatTracker();
        ok("BeatTracker mẫu đầu chỉ khởi tạo trung bình trượt, chưa kích beat",
                !bt.update(0.20f, 0.033f, 1000L, 0f, true));
        boolean b1 = bt.update(0.78f, 0.033f, 1033L, 0f, true);
        ok("BeatTracker kích beat & flash khi bass vượt trung bình trượt (<40 km/h)",
                b1 && bt.getBeatPulse() > 0.4f && bt.getFlashPulse() > 0.4f);

        bt.reset();
        bt.update(0.15f, 0.05f, 0L, 0f, true);
        long prevBeatAt = -1L;
        long prevFlashAt = -1L;
        boolean beatIntervalOk = true;
        boolean flashIntervalOk = true;
        int prevFlashes = 0;
        for (long t = 50L; t <= 2000L; t += 50L) {
            float lvl = ((t / 50L) % 2 == 0) ? 0.12f : 0.92f;
            boolean trig = bt.update(lvl, 0.05f, t, 0f, true);
            if (trig) {
                if (prevBeatAt >= 0L && (t - prevBeatAt) < MusicFxLogic.BEAT_MIN_INTERVAL_MS) {
                    beatIntervalOk = false;
                }
                prevBeatAt = t;
            }
            if (bt.getFlashCount() > prevFlashes) {
                if (prevFlashAt >= 0L && (t - prevFlashAt) < MusicFxLogic.FLASH_MIN_INTERVAL_MS) {
                    flashIntervalOk = false;
                }
                prevFlashAt = t;
                prevFlashes = bt.getFlashCount();
            }
        }
        ok("BeatTracker giữ giãn cách beat ≥ 350 ms (<3/s) & flash ≥ 400 ms (≤2.5/s)",
                beatIntervalOk && flashIntervalOk
                        && bt.getBeatCount() >= 2 && bt.getBeatCount() <= 6
                        && bt.getFlashCount() <= 5);

        bt.reset();
        bt.update(0.15f, 0.033f, 1000L, 55f, true);
        boolean bCalm = bt.update(0.90f, 0.033f, 1033L, 55f, true);
        ok("BeatTracker ở 55 km/h giảm biên độ 50% (≤0.5) & bỏ hẳn flash",
                bCalm && bt.getBeatPulse() > 0f && bt.getBeatPulse() <= 0.501f
                        && bt.getFlashPulse() == 0f && bt.getFlashCount() == 0);

        bt.reset();
        bt.update(0.15f, 0.033f, 1000L, 85f, true);
        boolean bMin = bt.update(0.95f, 0.033f, 1033L, 85f, true);
        ok("BeatTracker ở 85 km/h không kích beat & không flash",
                !bMin && bt.getBeatCount() == 0 && bt.getFlashCount() == 0 && bt.getBeatPulse() == 0f);

        if (fail > 0) {
            System.out.println(fail + " FAIL");
            System.exit(1);
        }
        System.out.println("MusicFxLogicTest OK");
    }
}

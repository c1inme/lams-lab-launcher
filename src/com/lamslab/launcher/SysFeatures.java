package com.lamslab.launcher;

import java.util.LinkedHashSet;
import java.util.Set;

/** Hàm thuần (không android.*) cho tính năng dùng quyền hệ thống 2.1.23: ẩn app, khoá game khi xe chạy, tự cập nhật. */
public final class SysFeatures {
    private SysFeatures() { }

    /** Ẩn icon khỏi "Tất cả app" (chỉ ẩn, không gỡ/vô hiệu hoá). */
    public static final class HiddenApps {
        public static final String DEFAULTS = "com.android.launcher3,com.sd.ball,com.android.stk,com.android.documentsui";

        /** csv null (prefs chưa có khoá) → mặc định. */
        public static Set<String> parse(String csv) {
            if (csv == null) csv = DEFAULTS;
            Set<String> out = new LinkedHashSet<String>();
            for (String p : csv.split(",")) {
                String t = p.trim();
                if (t.length() > 0) out.add(t);
            }
            return out;
        }

        public static String serialize(Set<String> set) {
            StringBuilder b = new StringBuilder();
            for (String p : set) {
                if (p == null || p.trim().length() == 0) continue;
                if (b.length() > 0) b.append(',');
                b.append(p.trim());
            }
            return b.toString();
        }

        public static boolean isHidden(Set<String> set, String pkg) { return pkg != null && set.contains(pkg); }

        public static Set<String> setHidden(Set<String> set, String pkg, boolean hidden) {
            Set<String> out = new LinkedHashSet<String>(set);
            if (hidden) out.add(pkg); else out.remove(pkg);
            return out;
        }
    }

    /** Khoá game khi xe chạy. */
    public static final class KidLock {
        public static final String DEFAULT_PKGS = "com.vng.playtogether";
        public static final float MIN_SPEED = 5f;
        public static final long RELEASE_MS = 10000L;

        public static Set<String> parsePkgs(String csv) {
            return HiddenApps.parse(csv == null ? DEFAULT_PKGS : csv);
        }

        /** Có nên đẩy lớp phủ lên không. fgPkg null/rỗng = không biết → không chặn. */
        public static boolean shouldBlock(boolean enabled, boolean hasUsageAccess, double speedKmh, String fgPkg, Set<String> locked) {
            if (!enabled || !hasUsageAccess) return false;
            if (!(speedKmh >= MIN_SPEED)) return false;   // NaN → false
            if (fgPkg == null || fgPkg.length() == 0) return false;
            return locked.contains(fgPkg);
        }

        /** Xe đã dừng (speed < 5) liên tục ≥ 10 s? stillSince = mốc bắt đầu dừng (ms), 0 = đang chạy. */
        public static boolean shouldRelease(long stillSince, long now) {
            return stillSince > 0 && now - stillSince >= RELEASE_MS;
        }

        /** Tốc độ dùng để quyết định: lấy max(GPS tươi, OBD tươi); NaN coi như 0. */
        public static double effectiveSpeed(double gps, double obd) {
            double g = Double.isNaN(gps) ? 0 : gps;
            double o = Double.isNaN(obd) ? 0 : obd;
            return Math.max(g, o);
        }
    }

    /** Tự cập nhật nền (cài khi đủ điều kiện; hoãn khi số R, cuộc gọi hoặc đang đọc lời nói). */
    public static final class AutoUpdate {
        public static final long RETRY_MS = 5 * 60000L;
        public static final long DEFER_MS = 10000L;
        public static final long MAX_SPEAK_DEFER_MS = 60000L;   // chờ đọc xong tối đa 60 s
        public static final long NET_RECHECK_MS = 2000L;
        public static final long PRE_COMMIT_BANNER_MS = 1500L;
        public static final long DONE_BANNER_MS = 6000L;
        public static final long RADIO_RESUME_WINDOW_MS = 2 * 60000L;
        public static final long MID_TRIP_RESUME_WINDOW_MS = 3 * 60000L;
        public static final int MAX_RETRIES = 20;
        public static final int MAX_INSTALL_FAILS = 3;
        private static final long[] RETRY_STEPS_MS = {5000L, 10000L, 20000L, 40000L, 60000L};

        /** Trễ thử lại (ms) theo số lần hụt (1-based): 5, 10, 20, 40, 60 s rồi 5 phút; quá 20 lần thì -1. */
        public static long retryDelayMs(int lanHut) {
            if (lanHut > MAX_RETRIES) return -1L;
            if (lanHut <= 1) return RETRY_STEPS_MS[0];
            if (lanHut <= RETRY_STEPS_MS.length) return RETRY_STEPS_MS[lanHut - 1];
            return RETRY_MS;
        }

        /**
         * Cài luôn kể cả khi xe đang chạy: chỉ cần quyền hệ thống, công tắc bật, có bản mới,
         * file APK đã tải & kiểm xong, và không vào số R / không có cuộc gọi / không đang đọc lời nói.
         */
        public static boolean canInstallNow(boolean hasSysInstall, boolean autoOn, boolean updateAvailable,
                                            boolean apkReady, boolean inReverse, boolean inCall, boolean speaking) {
            if (!hasSysInstall || !autoOn || !updateAvailable || !apkReady) return false;
            return deferReason(inReverse, inCall, speaking) == null;
        }

        /** Lý do hoãn cài (ghi log LamsUpdate); null = không hoãn. */
        public static String deferReason(boolean inReverse, boolean inCall, boolean speaking) {
            if (inReverse) return "số R";
            if (inCall) return "cuộc gọi";
            if (speaking) return "đang đọc lời nói";
            return null;
        }

        /** Có hiện nhãn "Đã cập nhật Launcher …" lúc mở lại? */
        public static boolean shouldShowUpdatedBanner(int installingVc, int myVc) {
            return installingVc > 0 && myVc >= installingVc;
        }

        /** APK lưu sẵn trong cache còn dùng được cho targetVc? */
        public static boolean isApkCacheValid(int cachedVc, int targetVc, int apkArchiveVc, boolean fileExists) {
            return fileExists && targetVc > 0 && cachedVc == targetVc && apkArchiveVc == targetVc;
        }

        /** Có tự phát tiếp Radio sau khi cập nhật? (chỉ có hiệu lực trong 2 phút). */
        public static boolean shouldResumeRadio(boolean wasPlaying, long savedAtMs, long nowMs) {
            return wasPlaying && savedAtMs > 0L && nowMs >= savedAtMs && (nowMs - savedAtMs) < RADIO_RESUME_WINDOW_MS;
        }

        /** Launcher mở lại ngay sau khi tự cập nhật (trong cửa sổ < 3 phút) để nối tiếp chuyến? */
        public static boolean isMidTripUpdateRestart(int installingVc, int myVc, long installingAtMs, long nowMs) {
            if (installingVc <= 0 || myVc < installingVc) return false;
            return isTripSnapshotFresh(installingAtMs, nowMs);
        }

        /** Mốc lưu trạng thái chuyến trước khi cài còn tươi (< 3 phút)? */
        public static boolean isTripSnapshotFresh(long savedAtMs, long nowMs) {
            return savedAtMs > 0L && nowMs >= savedAtMs && (nowMs - savedAtMs) < MID_TRIP_RESUME_WINDOW_MS;
        }

        /**
         * Quyết định có chào khi khởi động hay không:
         * - Nếu vừa mở lại sau cập nhật: đã chào trước khi cài → không chào lại; chưa chào → chào đúng 1 lần.
         * - Ngược lại: theo luật normalFresh cũ.
         */
        public static boolean shouldBootGreet(boolean recentUpdateRestart, boolean greetedBeforeUpdate, boolean normalFresh) {
            if (recentUpdateRestart) return !greetedBeforeUpdate;
            return normalFresh;
        }

        /**
         * Quyết định có tự bật nhạc khởi động hay không:
         * - Đang khôi phục phát Radio → không bật nhạc khác đè lên.
         * - Vừa mở lại sau cập nhật: đã bật nhạc trước khi cài → không bật lại; chưa bật → bật đúng 1 lần.
         * - Ngược lại: theo luật normalAllowed cũ.
         */
        public static boolean shouldBootMusic(boolean recentUpdateRestart, boolean musicDoneBeforeUpdate,
                                              boolean normalAllowed, boolean radioResuming) {
            if (radioResuming) return false;
            if (recentUpdateRestart) return !musicDoneBeforeUpdate;
            return normalAllowed;
        }

        /** Tính điểm lái gộp (trước + sau khi cài giữa chuyến), khớp công thức DriveScore.scoreForKm. */
        public static int combinedDriveScore(double totalKm, int harshAcc, int harshBrk, int coldRev,
                                             int overSec, int rpmHiSec) {
            if (Double.isNaN(totalKm) || Double.isInfinite(totalKm) || totalKm < 1.0) return -1;
            double rawPenalty = harshBrk * 6.0
                    + harshAcc * 4.0
                    + (overSec / 10.0) * 1.0
                    + (rpmHiSec / 10.0) * 1.0
                    + coldRev * 3.0;
            double normPenalty = rawPenalty * (10.0 / totalKm);
            int sc = (int) Math.round(100.0 - normPenalty);
            if (sc < 0) sc = 0;
            if (sc > 100) sc = 100;
            return sc;
        }

        /** Ảnh chụp trạng thái chuyến đang chạy lưu ngay trước khi commit cài (Java thuần, serialize JSON phẳng). */
        public static final class TripSnapshot {
            public long savedAtMs;
            public boolean tripActive;
            public long tripStartMs;
            public double tripKm;
            public double tripMaxKmh;
            public double tripLiters;
            public boolean tripHasFuel;
            public long tripMoveMs;
            public long tripIdleMs;
            public double gpsTripKm;

            public boolean dsHasData;
            public double dsKm;
            public int dsHarshAcc;
            public int dsHarshBrk;
            public int dsColdRev;
            public int dsOverSec;
            public int dsRpmHiSec;

            public long driveStartEpochMs;
            public double fuelL = Double.NaN;
            public double fuelBurnL = 0.0;

            public String crewManual;
            public String crewNow = "alone";
            public boolean crewChipShown;
            public boolean kidConfirmed;
            public boolean kidVeto;
            public int bleCrewLatch;
            public int rearDoors;
            public boolean sessKnownGreet;
            public String sessRidersCsv = "";
            public int avatarPartyCount;
            public String avatarPartyMembersCsv;
            public boolean arriveGreeted;
            public boolean stopGreeted;
            public boolean partyPromptShownTrip;
            public boolean partyLoggedTrip;
            public boolean partyGreetedKidsTrip;
            public long tripIgnOnEpochMs;

            public String toJson() {
                StringBuilder sb = new StringBuilder(512);
                sb.append('{');
                appendLong(sb, "savedAtMs", savedAtMs, true);
                appendBool(sb, "tripActive", tripActive);
                appendLong(sb, "tripStartMs", tripStartMs, false);
                appendDouble(sb, "tripKm", tripKm);
                appendDouble(sb, "tripMaxKmh", tripMaxKmh);
                appendDouble(sb, "tripLiters", tripLiters);
                appendBool(sb, "tripHasFuel", tripHasFuel);
                appendLong(sb, "tripMoveMs", tripMoveMs, false);
                appendLong(sb, "tripIdleMs", tripIdleMs, false);
                appendDouble(sb, "gpsTripKm", gpsTripKm);

                appendBool(sb, "dsHasData", dsHasData);
                appendDouble(sb, "dsKm", dsKm);
                appendInt(sb, "dsHarshAcc", dsHarshAcc);
                appendInt(sb, "dsHarshBrk", dsHarshBrk);
                appendInt(sb, "dsColdRev", dsColdRev);
                appendInt(sb, "dsOverSec", dsOverSec);
                appendInt(sb, "dsRpmHiSec", dsRpmHiSec);

                appendLong(sb, "driveStartEpochMs", driveStartEpochMs, false);
                appendDouble(sb, "fuelL", fuelL);
                appendDouble(sb, "fuelBurnL", fuelBurnL);

                appendStr(sb, "crewManual", crewManual);
                appendStr(sb, "crewNow", crewNow);
                appendBool(sb, "crewChipShown", crewChipShown);
                appendBool(sb, "kidConfirmed", kidConfirmed);
                appendBool(sb, "kidVeto", kidVeto);
                appendInt(sb, "bleCrewLatch", bleCrewLatch);
                appendInt(sb, "rearDoors", rearDoors);
                appendBool(sb, "sessKnownGreet", sessKnownGreet);
                appendStr(sb, "sessRidersCsv", sessRidersCsv);
                appendInt(sb, "avatarPartyCount", avatarPartyCount);
                appendStr(sb, "avatarPartyMembersCsv", avatarPartyMembersCsv);
                appendBool(sb, "arriveGreeted", arriveGreeted);
                appendBool(sb, "stopGreeted", stopGreeted);
                appendBool(sb, "partyPromptShownTrip", partyPromptShownTrip);
                appendBool(sb, "partyLoggedTrip", partyLoggedTrip);
                appendBool(sb, "partyGreetedKidsTrip", partyGreetedKidsTrip);
                appendLong(sb, "tripIgnOnEpochMs", tripIgnOnEpochMs, false);
                sb.append('}');
                return sb.toString();
            }

            public static TripSnapshot fromJson(String json) {
                if (json == null) return null;
                String s = json.trim();
                if (s.length() < 2 || s.charAt(0) != '{' || s.charAt(s.length() - 1) != '}') return null;
                TripSnapshot t = new TripSnapshot();
                String body = s.substring(1, s.length() - 1);
                int i = 0, n = body.length();
                while (i < n) {
                    while (i < n && (body.charAt(i) == ' ' || body.charAt(i) == ',' || body.charAt(i) == '\n' || body.charAt(i) == '\r' || body.charAt(i) == '\t')) i++;
                    if (i >= n || body.charAt(i) != '"') break;
                    int[] next = new int[1];
                    String k = readJsonStr(body, i, next);
                    if (k == null) return null;
                    i = next[0];
                    while (i < n && body.charAt(i) != ':') i++;
                    if (i >= n) break;
                    i++;
                    while (i < n && (body.charAt(i) == ' ' || body.charAt(i) == '\t')) i++;
                    if (i >= n) break;
                    String rawVal;
                    boolean isStr = false;
                    if (body.charAt(i) == '"') {
                        isStr = true;
                        rawVal = readJsonStr(body, i, next);
                        if (rawVal == null) return null;
                        i = next[0];
                    } else {
                        int start = i;
                        while (i < n && body.charAt(i) != ',') i++;
                        rawVal = body.substring(start, i).trim();
                    }
                    applyField(t, k, rawVal, isStr);
                }
                return t;
            }

            private static void applyField(TripSnapshot t, String k, String v, boolean isStr) {
                try {
                    if ("savedAtMs".equals(k)) t.savedAtMs = Long.parseLong(v);
                    else if ("tripActive".equals(k)) t.tripActive = "true".equals(v);
                    else if ("tripStartMs".equals(k)) t.tripStartMs = Long.parseLong(v);
                    else if ("tripKm".equals(k)) t.tripKm = parseDouble(v, 0.0);
                    else if ("tripMaxKmh".equals(k)) t.tripMaxKmh = parseDouble(v, 0.0);
                    else if ("tripLiters".equals(k)) t.tripLiters = parseDouble(v, 0.0);
                    else if ("tripHasFuel".equals(k)) t.tripHasFuel = "true".equals(v);
                    else if ("tripMoveMs".equals(k)) t.tripMoveMs = Long.parseLong(v);
                    else if ("tripIdleMs".equals(k)) t.tripIdleMs = Long.parseLong(v);
                    else if ("gpsTripKm".equals(k)) t.gpsTripKm = parseDouble(v, 0.0);
                    else if ("dsHasData".equals(k)) t.dsHasData = "true".equals(v);
                    else if ("dsKm".equals(k)) t.dsKm = parseDouble(v, 0.0);
                    else if ("dsHarshAcc".equals(k)) t.dsHarshAcc = Integer.parseInt(v);
                    else if ("dsHarshBrk".equals(k)) t.dsHarshBrk = Integer.parseInt(v);
                    else if ("dsColdRev".equals(k)) t.dsColdRev = Integer.parseInt(v);
                    else if ("dsOverSec".equals(k)) t.dsOverSec = Integer.parseInt(v);
                    else if ("dsRpmHiSec".equals(k)) t.dsRpmHiSec = Integer.parseInt(v);
                    else if ("driveStartEpochMs".equals(k)) t.driveStartEpochMs = Long.parseLong(v);
                    else if ("fuelL".equals(k)) t.fuelL = "null".equals(v) ? Double.NaN : parseDouble(v, Double.NaN);
                    else if ("fuelBurnL".equals(k)) t.fuelBurnL = parseDouble(v, 0.0);
                    else if ("crewManual".equals(k)) t.crewManual = isStr ? v : ("null".equals(v) ? null : v);
                    else if ("crewNow".equals(k)) t.crewNow = isStr ? v : ("null".equals(v) ? "alone" : v);
                    else if ("crewChipShown".equals(k)) t.crewChipShown = "true".equals(v);
                    else if ("kidConfirmed".equals(k)) t.kidConfirmed = "true".equals(v);
                    else if ("kidVeto".equals(k)) t.kidVeto = "true".equals(v);
                    else if ("bleCrewLatch".equals(k)) t.bleCrewLatch = Integer.parseInt(v);
                    else if ("rearDoors".equals(k)) t.rearDoors = Integer.parseInt(v);
                    else if ("sessKnownGreet".equals(k)) t.sessKnownGreet = "true".equals(v);
                    else if ("sessRidersCsv".equals(k)) t.sessRidersCsv = isStr ? v : "";
                    else if ("avatarPartyCount".equals(k)) t.avatarPartyCount = Integer.parseInt(v);
                    else if ("avatarPartyMembersCsv".equals(k)) t.avatarPartyMembersCsv = isStr ? v : ("null".equals(v) ? null : v);
                    else if ("arriveGreeted".equals(k)) t.arriveGreeted = "true".equals(v);
                    else if ("stopGreeted".equals(k)) t.stopGreeted = "true".equals(v);
                    else if ("partyPromptShownTrip".equals(k)) t.partyPromptShownTrip = "true".equals(v);
                    else if ("partyLoggedTrip".equals(k)) t.partyLoggedTrip = "true".equals(v);
                    else if ("partyGreetedKidsTrip".equals(k)) t.partyGreetedKidsTrip = "true".equals(v);
                    else if ("tripIgnOnEpochMs".equals(k)) t.tripIgnOnEpochMs = Long.parseLong(v);
                } catch (NumberFormatException ignored) { }
            }

            private static double parseDouble(String v, double def) {
                if (v == null || "null".equals(v)) return def;
                try {
                    double d = Double.parseDouble(v);
                    return Double.isNaN(d) || Double.isInfinite(d) ? def : d;
                } catch (NumberFormatException e) { return def; }
            }

            private static void appendLong(StringBuilder sb, String k, long v, boolean first) {
                if (!first) sb.append(',');
                sb.append('"').append(k).append("\":").append(v);
            }
            private static void appendInt(StringBuilder sb, String k, int v) {
                sb.append(",\"").append(k).append("\":").append(v);
            }
            private static void appendBool(StringBuilder sb, String k, boolean v) {
                sb.append(",\"").append(k).append("\":").append(v ? "true" : "false");
            }
            private static void appendDouble(StringBuilder sb, String k, double v) {
                sb.append(",\"").append(k).append("\":");
                if (Double.isNaN(v) || Double.isInfinite(v)) sb.append("null");
                else sb.append(String.format(java.util.Locale.US, "%.4f", v));
            }
            private static void appendStr(StringBuilder sb, String k, String v) {
                sb.append(",\"").append(k).append("\":");
                if (v == null) { sb.append("null"); return; }
                sb.append('"');
                for (int i = 0; i < v.length(); i++) {
                    char c = v.charAt(i);
                    if (c == '\\') sb.append("\\\\");
                    else if (c == '"') sb.append("\\\"");
                    else if (c == '\n') sb.append("\\n");
                    else if (c == '\r') sb.append("\\r");
                    else if (c == '\t') sb.append("\\t");
                    else sb.append(c);
                }
                sb.append('"');
            }
            private static String readJsonStr(String s, int from, int[] nextOut) {
                if (from >= s.length() || s.charAt(from) != '"') return null;
                StringBuilder out = new StringBuilder();
                int i = from + 1;
                while (i < s.length()) {
                    char c = s.charAt(i++);
                    if (c == '\\') {
                        if (i >= s.length()) return null;
                        char e = s.charAt(i++);
                        if (e == '"' || e == '\\' || e == '/') out.append(e);
                        else if (e == 'n') out.append('\n');
                        else if (e == 'r') out.append('\r');
                        else if (e == 't') out.append('\t');
                        else out.append(e);
                    } else if (c == '"') {
                        nextOut[0] = i;
                        return out.toString();
                    } else {
                        out.append(c);
                    }
                }
                return null;
            }
        }
    }
}

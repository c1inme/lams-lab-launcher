package com.lamslab.launcher;

import java.util.ArrayList;
import java.util.Calendar;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * 2.1.80 (T02): Chấm điểm người lái 1 Hz (Java thuần, không phụ thuộc android.*).
 *
 * Sự kiện:
 * - Tăng tốc gắt: a ≥ 2,5 m/s² trên cửa sổ 2 s, kmh > 5, giãn 5 s giữa 2 sự kiện (−4 / 10 km).
 * - Phanh gấp: a ≤ −3,0 m/s² trên cửa sổ 2 s, kmh > 5, giãn 5 s giữa 2 sự kiện (−6 / 10 km).
 * - Vượt tốc: kmh > limit + 5 liên tục ≥ 5 s (chỉ khi có giới hạn tốc độ > 0), mỗi 10 s −1 / 10 km.
 * - Vòng tua cao: rpm > 3500 (hoặc > 2500 khi nước làm mát < 60 °C), mỗi 10 s −1 / 10 km.
 * - Đạp ga máy nguội: nước làm mát < 60 °C và bướm ga ≥ 50% (giãn 10 s), −3 / 10 km.
 * - Không trừ điểm đứng chờ (kẹt xe). Chuyến < 1 km không chấm (score = -1). Điểm kẹp 0..100.
 */
public final class DriveScore {
    public static final double ACC_TH_MPS2 = 2.5;
    public static final double BRK_TH_MPS2 = -3.0;
    public static final double MIN_EVENT_KMH = 5.0;
    public static final long WIN_TARGET_MS = 2000L;
    public static final long WIN_MIN_MS = 1500L;
    public static final long WIN_MAX_MS = 2600L;
    public static final long EVENT_COOLDOWN_MS = 5000L;
    public static final double OVER_MARGIN_KMH = 5.0;
    public static final long OVER_HOLD_MS = 5000L;
    public static final double RPM_HI = 3500.0;
    public static final double RPM_HI_COLD = 2500.0;
    public static final double COLD_COOLANT_C = 60.0;
    public static final double COLD_THR_PCT = 50.0;
    public static final long COLD_COOLDOWN_MS = 10000L;
    public static final long MAX_GAP_MS = 5000L;
    public static final double MIN_TRIP_KM = 1.0;

    private static final int BUF_CAP = 16;
    private final long[] winMs = new long[BUF_CAP];
    private final double[] winKmh = new double[BUF_CAP];
    private int winLen = 0;

    private long prevMs = -1;
    private int ticks = 0;
    private double km = 0;
    private int harshAcc = 0;
    private int harshBrk = 0;
    private int coldRev = 0;
    private long overMs = 0;
    private long rpmHiMs = 0;

    private long lastAccMs = -1;
    private long lastBrkMs = -1;
    private long lastColdMs = -1;

    private long overStreakStartMs = -1;
    private boolean overStreakCredited = false;
    private long gearPrevMs = -1;
    private long gearMoveMs = 0;
    private long gearLowMs = 0;

    public void reset() {
        winLen = 0;
        prevMs = -1;
        ticks = 0;
        km = 0;
        harshAcc = 0;
        harshBrk = 0;
        coldRev = 0;
        overMs = 0;
        rpmHiMs = 0;
        lastAccMs = -1;
        lastBrkMs = -1;
        lastColdMs = -1;
        overStreakStartMs = -1;
        overStreakCredited = false;
        gearPrevMs = -1;
        gearMoveMs = 0;
        gearLowMs = 0;
    }

    public boolean hasData() { return ticks > 0; }
    public double km() { return km; }
    public int harshAcc() { return harshAcc; }
    public int harshBrk() { return harshBrk; }
    public int coldRev() { return coldRev; }
    public int overSec() { return (int) Math.round(overMs / 1000.0); }
    public int rpmHiSec() { return (int) Math.round(rpmHiMs / 1000.0); }

    /** 2.2.1 (T01): nạp số đang chạy (1..6, -1 = chưa biết) và tốc độ (km/h) để tính tỷ lệ chạy số 1–2. */
    public void onGear(long ms, int gear, double kmh) {
        if (gearPrevMs >= 0 && ms <= gearPrevMs) return;
        long dt = gearPrevMs >= 0 ? (ms - gearPrevMs) : 0;
        if (gearPrevMs >= 0 && dt > MAX_GAP_MS) dt = 0;
        gearPrevMs = ms;
        if (dt <= 0) return;
        boolean moving = !Double.isNaN(kmh) && !Double.isInfinite(kmh) && kmh > 3.0;
        if (!moving) return;
        gearMoveMs += dt;
        if (gear == 1 || gear == 2) gearLowMs += dt;
    }

    /** 2.2.1 (T01): % thời gian đang chạy (km/h > 3) ở số 1–2 (0..100). */
    public int lowGearPct() {
        if (gearMoveMs <= 0) return 0;
        int pct = (int) Math.round(gearLowMs * 100.0 / gearMoveMs);
        return pct < 0 ? 0 : (pct > 100 ? 100 : pct);
    }

    /**
     * Nạp mẫu 1 Hz.
     * @param ms      mốc thời gian (ms, tăng dần)
     * @param kmh     tốc độ OBD (km/h), NaN nếu không có
     * @param rpm     vòng tua máy (RPM), NaN nếu không có
     * @param thr     vị trí bướm ga (%), NaN nếu không có
     * @param limit   giới hạn tốc độ (km/h), <= 0 nếu không có biển
     * @param coolant nhiệt độ nước làm mát (°C), NaN nếu không có
     */
    public void onTick(long ms, double kmh, double rpm, double thr, int limit, double coolant) {
        if (prevMs >= 0 && ms <= prevMs) return;
        long dt = prevMs >= 0 ? (ms - prevMs) : 0;
        boolean gap = prevMs >= 0 && dt > MAX_GAP_MS;
        prevMs = ms;
        ticks++;

        if (gap) {
            winLen = 0;
            overStreakStartMs = -1;
            overStreakCredited = false;
            dt = 0;
        }

        // 1. Tích phân quãng đường
        boolean validKmh = !Double.isNaN(kmh) && !Double.isInfinite(kmh) && kmh >= 0;
        if (validKmh && dt > 0) {
            km += kmh * dt / 3600000.0;
        }

        // 2. Tăng tốc gắt / phanh gấp trên cửa sổ 2 s (kmh > 5, giãn 5 s)
        if (validKmh) {
            checkAccelBrake(ms, kmh);
            pushSpeed(ms, kmh);
        } else {
            winLen = 0;
        }

        // 3. Vượt tốc: kmh > limit + 5 liên tục >= 5 s (chỉ khi có giới hạn tốc độ > 0)
        if (validKmh && limit > 0 && kmh > limit + OVER_MARGIN_KMH) {
            if (overStreakStartMs < 0) {
                overStreakStartMs = ms;
                overStreakCredited = false;
            } else {
                long elapsed = ms - overStreakStartMs;
                if (!overStreakCredited && elapsed >= OVER_HOLD_MS) {
                    overMs += elapsed;
                    overStreakCredited = true;
                } else if (overStreakCredited && dt > 0) {
                    overMs += dt;
                }
            }
        } else {
            overStreakStartMs = -1;
            overStreakCredited = false;
        }

        // 4. Vòng tua cao (> 3500, hoặc > 2500 khi nước làm mát < 60 °C)
        boolean cold = !Double.isNaN(coolant) && !Double.isInfinite(coolant) && coolant < CarProfile.get().th("cold_c", COLD_COOLANT_C);   // 2.3.24: ngưỡng theo hồ sơ xe
        CarProfile cp = CarProfile.get();
        double rpmLim = cold ? cp.th("rpm_hi_cold", RPM_HI_COLD) : cp.th("rpm_hi", RPM_HI);
        if (!Double.isNaN(rpm) && !Double.isInfinite(rpm) && rpm > rpmLim && dt > 0) {
            rpmHiMs += dt;
        }

        // 5. Đạp ga máy nguội (nước < 60 °C và bướm ga >= 50%, giãn 10 s)
        if (cold && !Double.isNaN(thr) && !Double.isInfinite(thr) && thr >= COLD_THR_PCT) {
            if (lastColdMs < 0 || ms - lastColdMs >= COLD_COOLDOWN_MS) {
                coldRev++;
                lastColdMs = ms;
            }
        }
    }

    private void pushSpeed(long ms, double kmh) {
        if (winLen == BUF_CAP) {
            System.arraycopy(winMs, 1, winMs, 0, BUF_CAP - 1);
            System.arraycopy(winKmh, 1, winKmh, 0, BUF_CAP - 1);
            winLen = BUF_CAP - 1;
        }
        winMs[winLen] = ms;
        winKmh[winLen] = kmh;
        winLen++;
    }

    private void checkAccelBrake(long ms, double kmh) {
        int bestIdx = -1;
        long bestDiff = Long.MAX_VALUE;
        for (int i = winLen - 1; i >= 0; i--) {
            long span = ms - winMs[i];
            if (span > WIN_MAX_MS) break;
            if (span >= WIN_MIN_MS) {
                long diff = Math.abs(span - WIN_TARGET_MS);
                if (diff < bestDiff) {
                    bestDiff = diff;
                    bestIdx = i;
                }
            }
        }
        if (bestIdx < 0) return;
        double prevKmh = winKmh[bestIdx];
        // Không chấm sự kiện khi xe đứng chờ hoặc bò rất chậm (<= 5 km/h ở cả hai đầu)
        if (kmh <= MIN_EVENT_KMH && prevKmh <= MIN_EVENT_KMH) return;
        double spanSec = (ms - winMs[bestIdx]) / 1000.0;
        if (spanSec <= 0) return;
        double a = ((kmh - prevKmh) / 3.6) / spanSec;
        if (a >= ACC_TH_MPS2 && kmh > MIN_EVENT_KMH) {
            if (lastAccMs < 0 || ms - lastAccMs >= EVENT_COOLDOWN_MS) {
                harshAcc++;
                lastAccMs = ms;
            }
        } else if (a <= BRK_TH_MPS2 && prevKmh > MIN_EVENT_KMH) {
            if (lastBrkMs < 0 || ms - lastBrkMs >= EVENT_COOLDOWN_MS) {
                harshBrk++;
                lastBrkMs = ms;
            }
        }
    }

    /** Điểm 0..100 chuẩn hoá theo 10 km; trả -1 nếu chuyến < 1 km. */
    public int score() {
        return scoreForKm(km);
    }

    /** Tính điểm với quãng đường chỉ định (km); trả -1 nếu < 1 km. */
    public int scoreForKm(double tripKm) {
        if (Double.isNaN(tripKm) || Double.isInfinite(tripKm) || tripKm < MIN_TRIP_KM) return -1;
        double rawPenalty = harshBrk * 6.0
                + harshAcc * 4.0
                + (overMs / 10000.0) * 1.0
                + (rpmHiMs / 10000.0) * 1.0
                + coldRev * 3.0;
        double normPenalty = rawPenalty * (10.0 / tripKm);
        int sc = (int) Math.round(100.0 - normPenalty);
        if (sc < 0) sc = 0;
        if (sc > 100) sc = 100;
        return sc;
    }

    /** Xếp hạng theo điểm: ≥ 90 "Êm như ru", 80–89 "Tốt", 70–79 "Khá", < 70 "Cần êm hơn". */
    public static String rank(int score) {
        if (score < 0) return "";
        if (score >= 90) return "Êm như ru";
        if (score >= 80) return "Tốt";
        if (score >= 70) return "Khá";
        return "Cần êm hơn";
    }

    /** Câu ngắn nối sau lời chào tới nơi. Trả "" nếu chưa đủ điều kiện chấm (score < 0). */
    public static String arriveSpeech(int score, int yesterdayAvg, int harshBrk, int harshAcc, int overSec) {
        if (score < 0) return "";
        StringBuilder sb = new StringBuilder();
        sb.append("Điểm lái chuyến này ").append(score);
        if (yesterdayAvg >= 0) {
            int diff = score - yesterdayAvg;
            if (diff > 0) sb.append(", hơn hôm qua ").append(diff).append(" điểm");
            else if (diff < 0) sb.append(", thấp hơn hôm qua ").append(-diff).append(" điểm");
            else sb.append(", bằng hôm qua");
        } else {
            sb.append(", ").append(rank(score));
        }
        if (harshBrk > 0) sb.append(", phanh gấp ").append(harshBrk).append(" lần");
        else if (harshAcc > 0) sb.append(", tăng tốc gắt ").append(harshAcc).append(" lần");
        else if (overSec >= 10) sb.append(", vượt tốc ").append(overSec).append(" giây");
        sb.append('.');
        return sb.toString();
    }

    /** 2.1.87 (T01): câu tóm tắt cuối chuyến (chuyến ≥ 1 km). Trả "" nếu km < 1 hoặc không hợp lệ. */
    /** Tóm tắt gọn – chỉ điểm lái (+ so hôm qua); phanh gấp chỉ nhắc khi >= HARSH_BRK_SAY lần. */
    public static final int HARSH_BRK_SAY = 3;
    public static String tripSummarySpeech(int score, int yAvg, int brk) {
        if (score < 0) return "";
        StringBuilder sb = new StringBuilder("Chuyến này điểm lái ").append(score);
        if (yAvg >= 0) {
            int diff = score - yAvg;
            if (diff > 0) sb.append(", hơn hôm qua ").append(diff).append(" điểm");
            else if (diff < 0) sb.append(", thấp hơn hôm qua ").append(-diff).append(" điểm");
            else sb.append(", bằng hôm qua");
        } else sb.append(", ").append(rank(score));
        sb.append('.');
        if (brk >= HARSH_BRK_SAY) sb.append(" Phanh gấp ").append(brk).append(" lần đó, lần sau nhẹ chân hơn nha.");
        return sb.toString();
    }

    /** 2.2.1 (T01): mở rộng tóm tắt cuối chuyến – thêm câu kẹt xe số 1–2 khi km ≥ 3 và lowGearPct ≥ 60. */
    public static String tripSummarySpeech(int score, int yAvg, int brk, double km, int lowGearPct) {
        String base = tripSummarySpeech(score, yAvg, brk);
        if (base.length() == 0) return "";
        if (!Double.isNaN(km) && km >= 3.0 && lowGearPct >= 60) {
            return base + " Chuyến này " + lowGearPct + "% thời gian ở số 1, 2 vì kẹt xe nên hao xăng hơn thường.";
        }
        return base;
    }

    /** Thống kê tổng hợp điểm lái cho Panel Xe (hôm nay, hôm qua, TB 7 ngày, 3 lỗi hay gặp). */
    public static final class Summary {
        public int todayAvg = -1;
        public int yesterdayAvg = -1;
        public int avg7d = -1;
        public int latestScore = -1;
        public int todayCount = 0;
        public int count7d = 0;
        public String latestDriver = "";
        public final List<String> topIssues = new ArrayList<String>();
    }

    public static Summary summarize(List<TripLog.Trip> trips, long nowMs) {
        Summary s = new Summary();
        if (trips == null || trips.isEmpty()) return s;

        long todayStart = startOfDayMs(nowMs, 0);
        long yestStart = startOfDayMs(nowMs, -1);
        long weekStart = startOfDayMs(nowMs, -6);   // 7 ngày gồm hôm nay

        int todaySum = 0, yestSum = 0, yestCount = 0, weekSum = 0;
        int sumBrk = 0, sumAcc = 0, sumOver = 0, sumRpm = 0;

        for (TripLog.Trip t : trips) {
            if (t == null || t.score < 0) continue;
            long ts = t.endMs > 0 ? t.endMs : t.startMs;
            if (s.latestScore < 0) {
                s.latestScore = t.score;
                s.latestDriver = t.driver == null ? "" : t.driver;
            }
            if (ts >= todayStart) {
                todaySum += t.score;
                s.todayCount++;
            } else if (ts >= yestStart && ts < todayStart) {
                yestSum += t.score;
                yestCount++;
            }
            if (ts >= weekStart) {
                weekSum += t.score;
                s.count7d++;
                sumBrk += Math.max(0, t.harshBrk);
                sumAcc += Math.max(0, t.harshAcc);
                sumOver += Math.max(0, t.overSec);
                sumRpm += Math.max(0, t.rpmHiSec);
            }
        }
        if (s.todayCount > 0) s.todayAvg = Math.round(todaySum / (float) s.todayCount);
        if (yestCount > 0) s.yesterdayAvg = Math.round(yestSum / (float) yestCount);
        if (s.count7d > 0) s.avg7d = Math.round(weekSum / (float) s.count7d);

        // Xếp hạng tối đa 3 lỗi hay gặp trong 7 ngày theo mức phạt đóng góp
        final List<IssueItem> items = new ArrayList<IssueItem>();
        if (sumBrk > 0) items.add(new IssueItem("Phanh gấp " + sumBrk + " lần", sumBrk * 6.0));
        if (sumAcc > 0) items.add(new IssueItem("Tăng tốc gắt " + sumAcc + " lần", sumAcc * 4.0));
        if (sumOver > 0) items.add(new IssueItem("Vượt tốc " + sumOver + "s", sumOver / 10.0));
        if (sumRpm > 0) items.add(new IssueItem("Tua cao " + sumRpm + "s", sumRpm / 10.0));
        Collections.sort(items, new Comparator<IssueItem>() {
            public int compare(IssueItem a, IssueItem b) {
                return Double.compare(b.weight, a.weight);
            }
        });
        for (int i = 0; i < items.size() && i < 3; i++) s.topIssues.add(items.get(i).label);
        return s;
    }

    private static final class IssueItem {
        final String label;
        final double weight;
        IssueItem(String l, double w) { label = l; weight = w; }
    }

    private static long startOfDayMs(long nowMs, int deltaDays) {
        Calendar c = Calendar.getInstance();
        c.setTimeInMillis(nowMs);
        c.set(Calendar.HOUR_OF_DAY, 0);
        c.set(Calendar.MINUTE, 0);
        c.set(Calendar.SECOND, 0);
        c.set(Calendar.MILLISECOND, 0);
        if (deltaDays != 0) c.add(Calendar.DAY_OF_YEAR, deltaDays);
        return c.getTimeInMillis();
    }

    // ===== 2.1.80 (T03): tiến độ khoảng cách, nhãn biển phụ, xu hướng điểm lái theo ngày (60 ngày) =====

    public static final int MAX_DAYS = 60;
    public static final int STREAK_MIN_SCORE = 85;

    /** Tiến độ thanh 3px đầy dần khi tới gần biển (1000 m → 0 m trả 0.0 → 1.0). */
    public static float distProgress(int distM) {
        return distProgress(distM, 1000);
    }

    public static float distProgress(int distM, int maxDistM) {
        if (maxDistM <= 0) return 1f;
        if (distM <= 0) return 1f;
        if (distM >= maxDistM) return 0f;
        return (maxDistM - distM) / (float) maxDistM;
    }

    /** Nhãn tiếng Việt ngắn cho biển báo (hiện 3 s khi nhấn giữ biển phụ). */
    public static String signLabel(int type, int limit) {
        switch (type) {
            case RoadAlerts.SPEED: return limit > 0 ? ("Giới hạn " + limit + " km/h") : "Giới hạn tốc độ";
            case RoadAlerts.CHECKPOINT: return limit > 0 ? ("Kiểm tra tốc độ " + limit) : "Kiểm tra tốc độ";
            case RoadAlerts.CAM_SPEED: return limit > 0 ? ("Camera tốc độ " + limit) : "Camera tốc độ";
            case RoadAlerts.CAM_PENALTY: return "Camera phạt nguội";
            case RoadAlerts.CAM_AI: return "Camera AI";
            case RoadAlerts.CAM_TRAFFIC: return "Camera giao thông";
            case RoadAlerts.NO_PASS: return "Cấm vượt";
            case RoadAlerts.END_NO_PASS: return "Hết cấm vượt";
            case RoadAlerts.RES_IN: return "Khu đông dân cư";
            case RoadAlerts.RES_OUT: return "Hết khu đông dân cư";
            case RoadAlerts.NO_ENTRY: return "Cấm đi ngược chiều";
            case RoadAlerts.NO_LEFT: return "Cấm rẽ trái";
            case RoadAlerts.NO_RIGHT: return "Cấm rẽ phải";
            case RoadAlerts.NO_UTURN: return "Cấm quay đầu";
            case RoadAlerts.NO_LEFT_RIGHT: return "Cấm rẽ trái & phải";
            case RoadAlerts.ONLY_STRAIGHT: return "Chỉ đi thẳng";
            case RoadAlerts.ONLY_LEFT: return "Chỉ rẽ trái";
            case RoadAlerts.ONLY_RIGHT: return "Chỉ rẽ phải";
            case RoadAlerts.RAILWAY: return "Giao đường sắt";
            case RoadAlerts.TUNNEL: return "Đường hầm";
            case RoadAlerts.TOLL: return "Trạm thu phí";
            case RoadAlerts.SLOW: return "Đi chậm";
            case RoadAlerts.LIGHT: return "Đèn tín hiệu";
            case RoadAlerts.NO_PARK: return "Cấm đỗ";
            case RoadAlerts.NO_STOP_PARK: return "Cấm dừng và đỗ";
            case RoadAlerts.REST_AREA: return "Trạm dừng nghỉ";
            case RoadAlerts.NO_PARK_ODD: return "Cấm đỗ ngày lẻ";
            case RoadAlerts.NO_PARK_EVEN: return "Cấm đỗ ngày chẵn";
            default: return "Biển cảnh báo";
        }
    }

    /** Điểm trung bình theo ngày lưu trong prefs "drive_day" (định dạng YYYY-MM-DD:sum:count;..., tối đa 60 ngày). */
    public static final class DayEntry {
        public final String ymd;
        public int sum;
        public int count;

        public DayEntry(String ymd, int sum, int count) {
            this.ymd = ymd;
            this.sum = sum;
            this.count = count;
        }

        public int avg() {
            return count > 0 ? Math.round(sum / (float) count) : -1;
        }
    }

    /** Một cột trên biểu đồ 14 ngày ở Panel Xe. */
    public static final class DayBar {
        public final String ymd;
        public final String label;
        public final int score;
        public final boolean isToday;

        public DayBar(String ymd, String label, int score, boolean isToday) {
            this.ymd = ymd;
            this.label = label;
            this.score = score;
            this.isToday = isToday;
        }
    }

    public static String ymdOf(long ms) {
        Calendar c = Calendar.getInstance();
        c.setTimeInMillis(ms);
        return String.format(Locale.US, "%04d-%02d-%02d",
                c.get(Calendar.YEAR), c.get(Calendar.MONTH) + 1, c.get(Calendar.DAY_OF_MONTH));
    }

    public static String ymdOffset(long nowMs, int deltaDays) {
        Calendar c = Calendar.getInstance();
        c.setTimeInMillis(nowMs);
        if (deltaDays != 0) c.add(Calendar.DAY_OF_YEAR, deltaDays);
        return String.format(Locale.US, "%04d-%02d-%02d",
                c.get(Calendar.YEAR), c.get(Calendar.MONTH) + 1, c.get(Calendar.DAY_OF_MONTH));
    }

    public static List<DayEntry> parseDays(String raw) {
        List<DayEntry> out = new ArrayList<DayEntry>();
        if (raw == null || raw.trim().length() == 0) return out;
        Map<String, DayEntry> byDay = new HashMap<String, DayEntry>();
        String[] parts = raw.split(";");
        for (String p : parts) {
            String s = p.trim();
            if (s.length() == 0) continue;
            String[] f = s.split(":");
            if (f.length < 2) continue;
            String ymd = f[0].trim();
            if (ymd.length() != 10) continue;
            try {
                int sum = Integer.parseInt(f[1].trim());
                int cnt = f.length >= 3 ? Integer.parseInt(f[2].trim()) : 1;
                if (cnt <= 0 || sum < 0) continue;
                int avg = Math.round(sum / (float) cnt);
                if (avg < 0 || avg > 100) continue;
                DayEntry prev = byDay.get(ymd);
                if (prev == null) byDay.put(ymd, new DayEntry(ymd, sum, cnt));
                else { prev.sum += sum; prev.count += cnt; }
            } catch (NumberFormatException ignored) { }
        }
        out.addAll(byDay.values());
        sortAndTrimDays(out);
        return out;
    }

    public static String formatDays(List<DayEntry> days) {
        if (days == null || days.isEmpty()) return "";
        List<DayEntry> copy = new ArrayList<DayEntry>();
        for (DayEntry e : days) {
            if (e != null && e.ymd != null && e.ymd.length() == 10 && e.count > 0 && e.sum >= 0) {
                copy.add(new DayEntry(e.ymd, e.sum, e.count));
            }
        }
        sortAndTrimDays(copy);
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < copy.size(); i++) {
            DayEntry e = copy.get(i);
            if (i > 0) sb.append(';');
            sb.append(e.ymd).append(':').append(e.sum).append(':').append(e.count);
        }
        return sb.toString();
    }

    public static List<DayEntry> recordDayScore(List<DayEntry> days, String ymd, int score) {
        List<DayEntry> out = new ArrayList<DayEntry>();
        if (days != null) {
            for (DayEntry e : days) {
                if (e != null && e.ymd != null && e.count > 0) {
                    out.add(new DayEntry(e.ymd, e.sum, e.count));
                }
            }
        }
        if (ymd != null && ymd.length() == 10 && score >= 0 && score <= 100) {
            boolean found = false;
            for (DayEntry e : out) {
                if (ymd.equals(e.ymd)) {
                    e.sum += score;
                    e.count += 1;
                    found = true;
                    break;
                }
            }
            if (!found) out.add(new DayEntry(ymd, score, 1));
        }
        sortAndTrimDays(out);
        return out;
    }

    /** Khởi tạo lịch sử ngày từ TripLog nếu prefs "drive_day" chưa có dữ liệu. */
    public static List<DayEntry> seedFromTrips(List<DayEntry> existing, List<TripLog.Trip> trips) {
        List<DayEntry> out = new ArrayList<DayEntry>();
        if (existing != null && !existing.isEmpty()) {
            for (DayEntry e : existing) out.add(new DayEntry(e.ymd, e.sum, e.count));
            return out;
        }
        if (trips == null || trips.isEmpty()) return out;
        for (TripLog.Trip t : trips) {
            if (t == null || t.score < 0 || t.score > 100) continue;
            long ts = t.endMs > 0 ? t.endMs : t.startMs;
            if (ts <= 0) continue;
            out = recordDayScore(out, ymdOf(ts), t.score);
        }
        return out;
    }

    private static void sortAndTrimDays(List<DayEntry> list) {
        Collections.sort(list, new Comparator<DayEntry>() {
            public int compare(DayEntry a, DayEntry b) {
                return a.ymd.compareTo(b.ymd);
            }
        });
        while (list.size() > MAX_DAYS) list.remove(0);
    }

    public static int scoreOn(List<DayEntry> days, String ymd) {
        if (days == null || ymd == null) return -1;
        for (DayEntry e : days) {
            if (e != null && ymd.equals(e.ymd)) return e.avg();
        }
        return -1;
    }

    public static int avgDays(List<DayEntry> days, long nowMs, int fromDelta, int toDelta) {
        if (days == null || days.isEmpty() || fromDelta > toDelta) return -1;
        int sum = 0, cnt = 0;
        for (int d = fromDelta; d <= toDelta; d++) {
            int sc = scoreOn(days, ymdOffset(nowMs, d));
            if (sc >= 0) { sum += sc; cnt++; }
        }
        return cnt > 0 ? Math.round(sum / (float) cnt) : -1;
    }

    public static int countDays(List<DayEntry> days, long nowMs, int fromDelta, int toDelta) {
        if (days == null || days.isEmpty() || fromDelta > toDelta) return 0;
        int cnt = 0;
        for (int d = fromDelta; d <= toDelta; d++) {
            if (scoreOn(days, ymdOffset(nowMs, d)) >= 0) cnt++;
        }
        return cnt;
    }

    /** 14 cột gần nhất (delta -13..0) cho biểu đồ cột Panel Xe. */
    public static List<DayBar> last14Days(List<DayEntry> days, long nowMs) {
        List<DayBar> out = new ArrayList<DayBar>(14);
        Calendar c = Calendar.getInstance();
        for (int d = -13; d <= 0; d++) {
            c.setTimeInMillis(nowMs);
            if (d != 0) c.add(Calendar.DAY_OF_YEAR, d);
            String ymd = String.format(Locale.US, "%04d-%02d-%02d",
                    c.get(Calendar.YEAR), c.get(Calendar.MONTH) + 1, c.get(Calendar.DAY_OF_MONTH));
            boolean isToday = d == 0;
            String lbl = isToday ? "H.nay" : String.valueOf(c.get(Calendar.DAY_OF_MONTH));
            out.add(new DayBar(ymd, lbl, scoreOn(days, ymd), isToday));
        }
        return out;
    }

    /**
     * Chuỗi ngày liên tiếp có điểm TB ≥ 85.
     * Nếu hôm nay đã có điểm: tính ngược từ hôm nay (hôm nay < 85 → 0).
     * Nếu hôm nay chưa có chuyến nào: tính ngược từ hôm qua (để buổi sáng vẫn giữ chuỗi).
     */
    public static int smoothStreak(List<DayEntry> days, long nowMs) {
        if (days == null || days.isEmpty()) return 0;
        int todaySc = scoreOn(days, ymdOffset(nowMs, 0));
        int startDelta;
        if (todaySc >= 0) {
            if (todaySc < STREAK_MIN_SCORE) return 0;
            startDelta = 0;
        } else {
            startDelta = -1;
        }
        int streak = 0;
        for (int d = startDelta; d >= startDelta - MAX_DAYS; d--) {
            int sc = scoreOn(days, ymdOffset(nowMs, d));
            if (sc >= STREAK_MIN_SCORE) streak++;
            else break;
        }
        return streak;
    }

    public static String streakLabel(int streak) {
        if (streak >= 2) return streak + " ngày liền êm";
        if (streak == 1) return "1 ngày êm";
        return "";
    }

    /**
     * Câu đọc xu hướng điểm lái chuyến đầu buổi sáng sau lời chào.
     * Ví dụ: "Hôm qua điểm 86, cao hơn trung bình tuần 3 điểm."
     */
    public static String morningSpeech(List<DayEntry> days, long nowMs) {
        if (days == null || days.isEmpty()) return "";
        int yest = scoreOn(days, ymdOffset(nowMs, -1));
        if (yest < 0) return "";
        int wkCnt = countDays(days, nowMs, -7, -1);
        int wkAvg = avgDays(days, nowMs, -7, -1);
        if (wkCnt >= 2 && wkAvg >= 0) {
            int diff = yest - wkAvg;
            if (diff > 0) return "Hôm qua điểm " + yest + ", cao hơn trung bình tuần " + diff + " điểm.";
            if (diff < 0) return "Hôm qua điểm " + yest + ", thấp hơn trung bình tuần " + (-diff) + " điểm.";
            return "Hôm qua điểm " + yest + ", bằng trung bình tuần.";
        }
        return "Hôm qua điểm " + yest + ", " + rank(yest) + ".";
    }
}

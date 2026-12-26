package com.lamslab.launcher;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 2.3.54: nhật ký chuyến đi từ GPSData000001.txt của cam 70mai (Java thuần).
 * Dòng: epoch,A|V,lat,lon,hướng×100,tốc độ cm/s,…,tên video,… ; "$V02" = lần khởi động mới.
 * Giờ epoch của cam lệch (thường −8 h do múi giờ Trung Quốc) → tự tính độ lệch theo tên video, không có tên thì +8 h.
 */
final class CamTrips {
    private CamTrips() {}
    static final long GAP_MS = 300000L;
    static final double MIN_KM = 0.3;
    private static final Pattern CLIP = Pattern.compile("(?:NO|EV|PA)(\\d{8}-\\d{6})-\\d{6}[A-Z]?\\.MP4", Pattern.CASE_INSENSITIVE);

    static final class Pt {
        final long t; final double lat, lon; final float kmh;
        Pt(long t, double lat, double lon, float kmh) { this.t = t; this.lat = lat; this.lon = lon; this.kmh = kmh; }
    }

    static final class Trip {
        final List<Pt> pts;
        final double km; final float max;
        Trip(List<Pt> p) {
            pts = p;
            double d = 0; float m = 0;
            for (int i = 0; i < p.size(); i++) {
                Pt b = p.get(i);
                if (!Float.isNaN(b.kmh)) m = Math.max(m, b.kmh);
                if (i == 0) continue;
                Pt a = p.get(i - 1);
                double s = dist(a.lat, a.lon, b.lat, b.lon);
                if (s < (b.t - a.t) / 1000.0 * 70) d += s;   // bỏ cú nhảy GPS > 250 km/h
            }
            km = d / 1000; max = m;
        }
        long start() { return pts.get(0).t; }
        long end() { return pts.get(pts.size() - 1).t; }
        /** Tên tệp mang sẵn tóm tắt để liệt kê không phải mở từng tệp. */
        String fileName() { return start() + "_" + end() + "_" + Math.round(km * 100) + "_" + Math.round(max) + ".csv"; }

        Pt at(long t) {
            int lo = 0, hi = pts.size() - 1;
            while (lo < hi) { int m = (lo + hi + 1) / 2; if (pts.get(m).t <= t) lo = m; else hi = m - 1; }
            return pts.get(lo);
        }
        Pt nearest(double lat, double lon) {
            Pt b = null; double best = 1e18;
            for (Pt p : pts) { double d = dist(lat, lon, p.lat, p.lon); if (d < best) { best = d; b = p; } }
            return b;
        }
        String csv() {
            StringBuilder s = new StringBuilder(pts.size() * 40);
            for (Pt p : pts) s.append(p.t).append(',').append(String.format(Locale.US, "%.6f,%.6f,%.1f", p.lat, p.lon, p.kmh)).append('\n');
            return s.toString();
        }
    }

    static final class Info {
        final String file; final long start, end; final double km; final int max;
        Info(String f, long s, long e, double k, int m) { file = f; start = s; end = e; km = k; max = m; }
        static Info of(String f) {
            String[] p = f.replace(".csv", "").split("_");
            if (!f.endsWith(".csv") || p.length != 4) return null;
            try { return new Info(f, Long.parseLong(p[0]), Long.parseLong(p[1]), Long.parseLong(p[2]) / 100.0, Integer.parseInt(p[3])); } catch (NumberFormatException e) { return null; }
        }
    }

    static Trip fromCsv(String s) {
        List<Pt> l = new ArrayList<Pt>();
        for (String r : s.split("\n")) {
            String[] f = r.split(",");
            if (f.length == 4) try { l.add(new Pt(Long.parseLong(f[0]), Double.parseDouble(f[1]), Double.parseDouble(f[2]), Float.parseFloat(f[3]))); } catch (NumberFormatException ignored) { }
        }
        return l.size() < 2 ? null : new Trip(l);
    }

    /** Độ lệch (ms) cần cộng vào epoch của cam. */
    static long offsetMs(String text) {
        long best = Long.MIN_VALUE;
        java.text.SimpleDateFormat df = new java.text.SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US);
        for (String l : text.split("\n")) {
            int c = l.indexOf(',');
            if (c < 6) continue;
            Matcher m = CLIP.matcher(l);
            if (!m.find()) continue;
            try { best = Math.max(best, df.parse(m.group(1)).getTime() - Long.parseLong(l.substring(0, c).trim()) * 1000L); } catch (Exception ignored) { }
        }
        if (best == Long.MIN_VALUE) return 8 * 3600000L;
        return Math.round(best / 900000.0) * 900000L;   // múi giờ luôn là bội số 15 phút
    }

    static List<Trip> parse(String text) {
        List<Trip> out = new ArrayList<Trip>();
        long off = offsetMs(text);
        List<Pt> cur = new ArrayList<Pt>();
        long prev = 0;
        for (String l : text.split("\n")) {
            String[] f = l.trim().split(",");
            if (f.length < 4 || !"A".equals(f[1].trim())) continue;
            try {
                long t = Long.parseLong(f[0].trim()) * 1000L + off;
                double la = Double.parseDouble(f[2]), lo = Double.parseDouble(f[3]);
                if (f[0].trim().length() != 10 || Math.abs(la) > 90 || Math.abs(lo) > 180 || Math.abs(la) < 1e-5 && Math.abs(lo) < 1e-5) continue;
                float k = Float.NaN;
                if (f.length > 5) { double ms = Double.parseDouble(f[5]) / 100.0; if (ms >= 0 && ms < 85) k = (float) (ms * 3.6); }
                if (t == prev) continue;
                if (!cur.isEmpty() && (t < prev || t - prev > GAP_MS)) { add(out, cur); cur = new ArrayList<Pt>(); }
                cur.add(new Pt(t, la, lo, k));
                prev = t;
            } catch (NumberFormatException ignored) { }   // dòng đầu bị cắt nửa
        }
        add(out, cur);
        return out;
    }

    private static void add(List<Trip> out, List<Pt> p) {
        if (p.size() < 20) return;
        Trip t = new Trip(p);
        if (t.km >= MIN_KM) out.add(t);
    }

    /** Gộp 2 bản của cùng một chuyến (lần trước chưa đi xong, hoặc phần đầu đã bị cắt). */
    static Trip merge(Trip a, Trip b) {
        Map<Long, Pt> m = new TreeMap<Long, Pt>();
        for (Pt p : a.pts) m.put(p.t, p);
        for (Pt p : b.pts) m.put(p.t, p);
        return new Trip(new ArrayList<Pt>(m.values()));
    }
    static boolean same(Info a, Trip b) { return a.start <= b.end() + GAP_MS && b.start() <= a.end + GAP_MS; }

    /** Đoạn video phủ thời điểm t; null nếu cam đã ghi đè. */
    static CamFiles.Clip clipAt(List<CamFiles.Clip> all, long t, boolean rear) {
        CamFiles.Clip best = null;
        for (CamFiles.Clip c : all)
            if (c.rear() == rear && c.start <= t + 2000L && t - c.start < 330000L
                    && (best == null || c.start > best.start || c.start == best.start && "Normal".equals(c.kind))) best = c;
        if (best == null) return null;
        long len = 0;   // độ dài thật của đoạn = khoảng cách tới đoạn kế: tránh lấy đoạn cũ khi giữa chừng bị xoá
        java.util.Set<Long> st = new HashSet<Long>();
        for (CamFiles.Clip c : all) if (c.rear() == rear && "Normal".equals(c.kind)) st.add(c.start);
        List<Long> s = new ArrayList<Long>(st);
        java.util.Collections.sort(s);
        List<Long> gaps = new ArrayList<Long>();
        for (int i = 1; i < s.size(); i++) gaps.add(s.get(i) - s.get(i - 1));
        java.util.Collections.sort(gaps);
        if (!gaps.isEmpty()) len = gaps.get(gaps.size() / 2);
        return len > 0 && t - best.start > len + 15000L ? null : best;
    }
    static CamFiles.Clip next(List<CamFiles.Clip> all, CamFiles.Clip cur) {
        CamFiles.Clip b = null;
        for (CamFiles.Clip c : all) if (c.rear() == cur.rear() && "Normal".equals(c.kind) && c.start > cur.start && (b == null || c.start < b.start)) b = c;
        return b != null && b.start - cur.start < 330000L ? b : null;
    }

    static double dist(double a, double b, double c, double d) {
        double x = Math.toRadians(d - b) * Math.cos(Math.toRadians((a + c) / 2)), y = Math.toRadians(c - a);
        return Math.sqrt(x * x + y * y) * 6371000;
    }
}

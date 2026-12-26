package com.lamslab.launcher;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ThreadFactory;

/**
 * Nguồn thông tin đường mặc định dựa trên OpenStreetMap (Overpass API).
 * - Chỉ hỏi khi xe di chuyển > 400 m hoặc > 50 m sau >= 60 s (xe đỗ không gọi lặp).
 * - Có cache ô lưới ~220 m (hạn 10 phút) và giãn cách lũy thừa 60 s..15 phút khi lỗi.
 * - Dùng User-Agent chung "LamsLabLauncher". Thuần Java để test ngoài Android.
 */
public final class OsmRoadSource implements RoadSource {
    public static final String USER_AGENT = "LamsLabLauncher";
    public static final String DEFAULT_OVERPASS_URL = "https://overpass-api.de/api/interpreter";
    public static final String DEFAULT_NOMINATIM_URL = "https://nominatim.openstreetmap.org/search";

    static final double MOVE_M = 400.0;
    static final double PARKED_M = 50.0;
    static final long MIN_INTERVAL_MS = 60_000L;
    static final long BACKOFF_BASE_MS = 60_000L;
    static final long BACKOFF_MAX_MS = 15L * 60_000L;
    static final long CACHE_TTL_MS = 10L * 60_000L;
    static final long DATA_FRESH_MS = 10L * 60_000L;
    static final int CACHE_MAX = 64;
    static final int AHEAD_RADIUS_M = 600;
    static final double AHEAD_CONE_DEG = 60.0;

    /** Cổng HTTP tối giản để dễ kiểm thử không cần mạng. */
    public interface Fetcher {
        String get(String url, String userAgent) throws IOException;
    }

    static final class HazardPoint {
        final int type, limit;
        final double lat, lon;
        HazardPoint(int type, int limit, double lat, double lon) {
            this.type = type;
            this.limit = limit;
            this.lat = lat;
            this.lon = lon;
        }
    }

    static final class Parsed {
        final String roadName;
        final int speedLimit;
        final List<HazardPoint> hazards;
        Parsed(String roadName, int speedLimit, List<HazardPoint> hazards) {
            this.roadName = roadName == null ? "" : roadName;
            this.speedLimit = Math.max(0, speedLimit);
            this.hazards = hazards == null ? Collections.<HazardPoint>emptyList() : hazards;
        }
    }

    private static final class CacheEntry {
        final Parsed parsed;
        final long storedAtMs;
        CacheEntry(Parsed parsed, long storedAtMs) {
            this.parsed = parsed;
            this.storedAtMs = storedAtMs;
        }
    }

    private final Fetcher fetcher;
    private final String overpassUrl;
    private volatile boolean enabled;
    private volatile Runnable listener;
    private volatile Snapshot currentSnap = Snapshot.EMPTY;

    private ExecutorService exec;
    private boolean closed;
    private boolean inflight;
    private double lastAskLat = Double.NaN, lastAskLon = Double.NaN;
    private long lastAskMs = Long.MIN_VALUE / 2;
    private int failures;
    private long blockedUntilMs;
    private String lastError = "";
    private Parsed activeParsed;
    private long activeParsedAtMs;

    private final LinkedHashMap<String, CacheEntry> cache = new LinkedHashMap<String, CacheEntry>(32, 0.75f, true) {
        @Override protected boolean removeEldestEntry(Map.Entry<String, CacheEntry> eldest) {
            return size() > CACHE_MAX;
        }
    };

    public OsmRoadSource(boolean enabled) {
        this(DEFAULT_FETCHER, DEFAULT_OVERPASS_URL, enabled);
    }

    public OsmRoadSource(Fetcher fetcher, String overpassUrl, boolean enabled) {
        this.fetcher = fetcher == null ? DEFAULT_FETCHER : fetcher;
        this.overpassUrl = overpassUrl == null || overpassUrl.trim().length() == 0
                ? DEFAULT_OVERPASS_URL : overpassUrl.trim();
        this.enabled = enabled;
    }

    @Override public String name() { return "OSM"; }

    @Override public boolean isEnabled() { return enabled; }

    @Override public void setEnabled(boolean on) {
        enabled = on;
        if (!on) {
            synchronized (this) {
                activeParsed = null;
                activeParsedAtMs = 0L;
                currentSnap = Snapshot.EMPTY;
            }
            notifyListener();
        }
    }

    @Override public boolean isActive(long nowMs) {
        Snapshot s = currentSnap;
        return enabled && s.updatedAtMs > 0L && (nowMs - s.updatedAtMs) < DATA_FRESH_MS;
    }

    @Override public Snapshot current() { return currentSnap; }

    @Override public void setListener(Runnable onChange) { this.listener = onChange; }

    @Override public String statusText(long nowMs) {
        if (!enabled) return "Đang tắt trong Cài đặt";
        Snapshot s = currentSnap;
        StringBuilder b = new StringBuilder("OpenStreetMap (Overpass)");
        if (s.updatedAtMs > 0L) {
            long ageS = Math.max(0L, (nowMs - s.updatedAtMs) / 1000L);
            b.append("\nCập nhật: ").append(ageS).append(" giây trước");
            if (s.roadName.length() > 0) b.append("\nTên đường: ").append(s.roadName);
            if (s.speedLimit > 0) b.append("\nGiới hạn tốc độ: ").append(s.speedLimit).append(" km/h");
            if (!s.upcoming.isEmpty()) b.append("\nCảnh báo sắp tới: ").append(s.upcoming.size());
        } else {
            b.append("\nChưa có dữ liệu (cần GPS và kết nối mạng)");
        }
        synchronized (this) {
            b.append("\nÔ đã lưu đệm: ").append(cache.size());
            if (failures > 0 && nowMs < blockedUntilMs) {
                b.append("\nTạm giãn cách sau lỗi: còn ").append((blockedUntilMs - nowMs) / 1000L).append(" giây");
            }
            if (lastError.length() > 0) b.append("\nGhi chú gần nhất: ").append(lastError);
        }
        return b.toString();
    }

    @Override public void close() {
        ExecutorService toStop;
        synchronized (this) {
            closed = true;
            toStop = exec;
            exec = null;
        }
        if (toStop != null) toStop.shutdownNow();
    }

    @Override public void onLocation(final double lat, final double lon, final float bearing, float speedKmh, final long nowMs) {
        if (!enabled || Double.isNaN(lat) || Double.isNaN(lon)) return;
        boolean updated = false;
        boolean triggerFetch = false;
        synchronized (this) {
            if (closed) return;
            String cell = cellKey(lat, lon);
            CacheEntry ce = cache.get(cell);
            if (ce != null && (nowMs - ce.storedAtMs) < CACHE_TTL_MS) {
                activeParsed = ce.parsed;
                activeParsedAtMs = ce.storedAtMs;
                currentSnap = buildSnapshot(ce.parsed, lat, lon, bearing, nowMs);
                updated = true;
            } else {
                if (activeParsed != null && (nowMs - activeParsedAtMs) < DATA_FRESH_MS) {
                    currentSnap = buildSnapshot(activeParsed, lat, lon, bearing, nowMs);
                    updated = true;
                }
                if (!inflight && shouldQueryLocked(lat, lon, nowMs)) {
                    inflight = true;
                    lastAskMs = nowMs;
                    lastAskLat = lat;
                    lastAskLon = lon;
                    triggerFetch = true;
                }
            }
        }
        if (updated) notifyListener();
        if (triggerFetch) {
            ExecutorService ex = ensureExec();
            if (ex == null) {
                synchronized (this) { inflight = false; }
                return;
            }
            ex.execute(new Runnable() {
                @Override public void run() {
                    queryBlocking(lat, lon, bearing, nowMs);
                }
            });
        }
    }

    /** Kiểm tra có đến lượt hỏi Overpass tại vị trí/thời điểm này hay chưa. */
    public synchronized boolean shouldQuery(double lat, double lon, long nowMs) {
        return shouldQueryLocked(lat, lon, nowMs);
    }

    private boolean shouldQueryLocked(double lat, double lon, long nowMs) {
        if (!enabled || nowMs < blockedUntilMs) return false;
        if (Double.isNaN(lastAskLat)) return true;
        double moved = distanceM(lastAskLat, lastAskLon, lat, lon);
        return moved > MOVE_M || (moved > PARKED_M && (nowMs - lastAskMs) >= MIN_INTERVAL_MS);
    }

    /** Chạy 1 lượt tra cứu Overpass đồng bộ (luồng nền hoặc kiểm thử). */
    public Snapshot queryBlocking(double lat, double lon, float bearing, long nowMs) {
        String cell = cellKey(lat, lon);
        synchronized (this) {
            lastAskMs = nowMs;
            lastAskLat = lat;
            lastAskLon = lon;
        }
        try {
            String raw = fetcher.get(buildUrl(overpassUrl, lat, lon), USER_AGENT);
            Parsed parsed = parseOverpass(raw);
            Snapshot snap = buildSnapshot(parsed, lat, lon, bearing, nowMs);
            synchronized (this) {
                inflight = false;
                failures = 0;
                blockedUntilMs = 0L;
                lastError = "";
                cache.put(cell, new CacheEntry(parsed, nowMs));
                activeParsed = parsed;
                activeParsedAtMs = nowMs;
                if (enabled) currentSnap = snap;
            }
            if (enabled) notifyListener();
            return snap;
        } catch (Throwable e) {
            synchronized (this) {
                inflight = false;
                failures = Math.min(failures + 1, 10);
                blockedUntilMs = nowMs + backoffMs(failures);
                lastError = e.getClass().getSimpleName() + (e.getMessage() != null ? ": " + e.getMessage() : "");
            }
            return currentSnap;
        }
    }

    private ExecutorService ensureExec() {
        synchronized (this) {
            if (closed) return null;
            if (exec == null) {
                exec = Executors.newSingleThreadExecutor(new ThreadFactory() {
                    @Override public Thread newThread(Runnable r) {
                        Thread t = new Thread(r, "osm-road");
                        t.setDaemon(true);
                        return t;
                    }
                });
            }
            return exec;
        }
    }

    private void notifyListener() {
        Runnable r = listener;
        if (r != null) {
            try { r.run(); } catch (Throwable ignored) { }
        }
    }

    /** Khoảng giãn cách lũy thừa sau n lỗi liên tiếp: 60 s nhân đôi tối đa 15 phút. */
    public static long backoffMs(int failures) {
        long v = BACKOFF_BASE_MS << Math.max(0, Math.min(failures - 1, 10));
        return Math.min(v, BACKOFF_MAX_MS);
    }

    static String cellKey(double lat, double lon) {
        long a = Math.round(lat * 500.0);
        long b = Math.round(lon * 500.0);
        return a + "," + b;
    }

    public static String buildQuery(double lat, double lon) {
        return String.format(Locale.US,
                "[out:json][timeout:10];"
                        + "way(around:30,%1$.6f,%2$.6f)[highway];out tags 6;"
                        + "(node(around:%3$d,%1$.6f,%2$.6f)[highway=speed_camera];"
                        + "node(around:%3$d,%1$.6f,%2$.6f)[barrier=toll_booth];"
                        + "node(around:%3$d,%1$.6f,%2$.6f)[railway=level_crossing];);out body;",
                lat, lon, AHEAD_RADIUS_M);
    }

    public static String buildUrl(String base, double lat, double lon) {
        try {
            return base + (base.contains("?") ? "&" : "?") + "data=" + URLEncoder.encode(buildQuery(lat, lon), "UTF-8");
        } catch (java.io.UnsupportedEncodingException e) {
            throw new IllegalStateException(e);
        }
    }

    static Parsed parseOverpass(String json) {
        Object root = MiniJson.parse(json);
        if (!(root instanceof Map)) throw new IllegalArgumentException("object expected");
        Object els = ((Map<?, ?>) root).get("elements");
        if (!(els instanceof List)) return new Parsed("", 0, Collections.<HazardPoint>emptyList());
        String name = "";
        int speed = 0;
        boolean haveSpeedWay = false;
        List<HazardPoint> hz = new ArrayList<HazardPoint>();
        for (Object o : (List<?>) els) {
            if (!(o instanceof Map)) continue;
            Map<?, ?> e = (Map<?, ?>) o;
            Object tagsO = e.get("tags");
            Map<?, ?> tags = tagsO instanceof Map ? (Map<?, ?>) tagsO : null;
            if (tags == null) continue;
            Object type = e.get("type");
            if ("way".equals(type)) {
                int ms = parseMaxspeed(tags.get("maxspeed"));
                Object nm = tags.get("name");
                String n = nm instanceof String ? ((String) nm).trim() : "";
                if (!haveSpeedWay) {
                    if (ms > 0) {
                        speed = ms;
                        haveSpeedWay = true;
                        if (n.length() > 0) name = n;
                    } else if (name.length() == 0 && n.length() > 0) {
                        name = n;
                    }
                }
            } else if ("node".equals(type)) {
                int kind = hazardType(tags);
                Object la = e.get("lat"), lo = e.get("lon");
                if (kind == RoadAlerts.UNKNOWN || !(la instanceof Number) || !(lo instanceof Number)) continue;
                int lim = parseMaxspeed(tags.get("maxspeed"));
                hz.add(new HazardPoint(kind, lim, ((Number) la).doubleValue(), ((Number) lo).doubleValue()));
            }
        }
        return new Parsed(name, speed, hz);
    }

    static Snapshot buildSnapshot(Parsed p, double lat, double lon, double bearing, long nowMs) {
        if (p == null) return Snapshot.EMPTY;
        List<RoadAlerts.Alert> up = new ArrayList<RoadAlerts.Alert>();
        for (HazardPoint h : p.hazards) {
            double d = distanceM(lat, lon, h.lat, h.lon);
            if (d > AHEAD_RADIUS_M + 100) continue;
            if (bearing >= 0 && d > 15.0
                    && angleDiffDeg(bearing, bearingDeg(lat, lon, h.lat, h.lon)) > AHEAD_CONE_DEG) {
                continue;
            }
            up.add(new RoadAlerts.Alert(h.type, (int) Math.round(d), h.limit));
        }
        Collections.sort(up, new Comparator<RoadAlerts.Alert>() {
            @Override public int compare(RoadAlerts.Alert a, RoadAlerts.Alert b) {
                return a.dist - b.dist;
            }
        });
        return new Snapshot(p.speedLimit, p.roadName, up, Collections.<RoadAlerts.Alert>emptyList(), false, false, nowMs);
    }

    private static int hazardType(Map<?, ?> tags) {
        if ("speed_camera".equals(tags.get("highway"))) return RoadAlerts.CAM_SPEED;
        if ("toll_booth".equals(tags.get("barrier"))) return RoadAlerts.TOLL;
        if ("level_crossing".equals(tags.get("railway"))) return RoadAlerts.RAILWAY;
        return RoadAlerts.UNKNOWN;
    }

    /** "50" -> 50, "50 km/h" -> 50, "30 mph" -> 48, chuỗi khác ("none", "signals", "VN:urban") -> 0. */
    public static int parseMaxspeed(Object o) {
        if (!(o instanceof String)) return 0;
        String s = ((String) o).trim().toLowerCase(Locale.US);
        boolean mph = s.endsWith("mph");
        if (mph) s = s.substring(0, s.length() - 3).trim();
        else if (s.endsWith("km/h")) s = s.substring(0, s.length() - 4).trim();
        else if (s.endsWith("kph")) s = s.substring(0, s.length() - 3).trim();
        if (s.isEmpty() || s.length() > 3) return 0;
        for (int i = 0; i < s.length(); i++) if (!Character.isDigit(s.charAt(i))) return 0;
        int v = Integer.parseInt(s);
        if (mph) v = (int) Math.round(v * 1.609344);
        return v > 0 && v <= 200 ? v : 0;
    }

    /** Tra tọa độ từ địa chỉ bằng OpenStreetMap Nominatim (chỉ gọi khi người dùng nhập địa chỉ). */
    public static double[] geocode(String query) {
        return geocode(query, DEFAULT_FETCHER, DEFAULT_NOMINATIM_URL);
    }

    static double[] geocode(String query, Fetcher fetcher, String baseUrl) {
        if (query == null || query.trim().length() == 0) return null;
        try {
            String u = baseUrl + "?format=json&limit=1&q=" + URLEncoder.encode(query.trim(), "UTF-8");
            String body = fetcher.get(u, USER_AGENT);
            Object root = MiniJson.parse(body);
            if (!(root instanceof List)) return null;
            List<?> arr = (List<?>) root;
            if (arr.isEmpty() || !(arr.get(0) instanceof Map)) return null;
            Map<?, ?> first = (Map<?, ?>) arr.get(0);
            double lat = parseDouble(first.get("lat"));
            double lon = parseDouble(first.get("lon"));
            if (Double.isNaN(lat) || Double.isNaN(lon)) return null;
            return new double[]{lat, lon};
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static double parseDouble(Object o) {
        if (o instanceof Number) return ((Number) o).doubleValue();
        if (o instanceof String) {
            try { return Double.parseDouble(((String) o).trim()); } catch (NumberFormatException ignored) { }
        }
        return Double.NaN;
    }

    /** Khoảng cách haversine (mét). */
    static double distanceM(double lat1, double lon1, double lat2, double lon2) {
        double r = 6371000.0;
        double dLat = Math.toRadians(lat2 - lat1);
        double dLon = Math.toRadians(lon2 - lon1);
        double a = Math.sin(dLat / 2.0) * Math.sin(dLat / 2.0)
                + Math.cos(Math.toRadians(lat1)) * Math.cos(Math.toRadians(lat2))
                * Math.sin(dLon / 2.0) * Math.sin(dLon / 2.0);
        return 2.0 * r * Math.atan2(Math.sqrt(a), Math.sqrt(Math.max(0.0, 1.0 - a)));
    }

    /** Góc phương vị (0..360 độ) từ điểm 1 tới điểm 2. */
    static double bearingDeg(double lat1, double lon1, double lat2, double lon2) {
        double p1 = Math.toRadians(lat1), p2 = Math.toRadians(lat2);
        double dl = Math.toRadians(lon2 - lon1);
        double y = Math.sin(dl) * Math.cos(p2);
        double x = Math.cos(p1) * Math.sin(p2) - Math.sin(p1) * Math.cos(p2) * Math.cos(dl);
        return (Math.toDegrees(Math.atan2(y, x)) + 360.0) % 360.0;
    }

    /** Độ lệch góc nhỏ nhất (0..180 độ). */
    static double angleDiffDeg(double a, double b) {
        double d = Math.abs(a - b) % 360.0;
        return d > 180.0 ? 360.0 - d : d;
    }

    private static final Fetcher DEFAULT_FETCHER = new Fetcher() {
        @Override public String get(String urlStr, String userAgent) throws IOException {
            HttpURLConnection c = null;
            try {
                c = (HttpURLConnection) new URL(urlStr).openConnection();
                c.setRequestMethod("GET");
                c.setConnectTimeout(8000);
                c.setReadTimeout(12000);
                c.setRequestProperty("User-Agent", userAgent);
                c.setRequestProperty("Accept", "application/json");
                int code = c.getResponseCode();
                if (code < 200 || code >= 300) throw new IOException("HTTP " + code);
                InputStream in = c.getInputStream();
                BufferedReader br = new BufferedReader(new InputStreamReader(in, "UTF-8"));
                StringBuilder sb = new StringBuilder();
                char[] buf = new char[4096];
                int n;
                while ((n = br.read(buf)) > 0) sb.append(buf, 0, n);
                br.close();
                return sb.toString();
            } finally {
                if (c != null) try { c.disconnect(); } catch (Throwable ignored) { }
            }
        }
    };
}

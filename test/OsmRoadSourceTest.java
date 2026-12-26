import com.lamslab.launcher.OsmRoadSource;
import com.lamslab.launcher.RoadSource;

import java.io.IOException;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

public class OsmRoadSourceTest {
    static int fail = 0;
    static void eq(Object a, Object b, String m) {
        if (!String.valueOf(a).equals(String.valueOf(b))) {
            fail++;
            System.out.println("FAIL " + m + ": " + a + " != " + b);
        }
    }
    static void ok(boolean c, String m) {
        if (!c) { fail++; System.out.println("FAIL " + m); }
    }

    public static void main(String[] args) throws Exception {
        // parseMaxspeed
        eq(OsmRoadSource.parseMaxspeed("50"), 50, "50");
        eq(OsmRoadSource.parseMaxspeed("60 km/h"), 60, "60 km/h");
        eq(OsmRoadSource.parseMaxspeed("30 mph"), 48, "30 mph");
        eq(OsmRoadSource.parseMaxspeed("none"), 0, "none");
        eq(OsmRoadSource.parseMaxspeed("VN:urban"), 0, "VN:urban");
        eq(OsmRoadSource.parseMaxspeed(null), 0, "null");

        // backoffMs
        eq(OsmRoadSource.backoffMs(1), 60_000L, "backoff 1");
        eq(OsmRoadSource.backoffMs(2), 120_000L, "backoff 2");
        eq(OsmRoadSource.backoffMs(10), 15 * 60_000L, "backoff cap");

        // Overpass parse + ahead cone + User-Agent + cache + throttling
        final String sampleJson = "{\"elements\":["
                + "{\"type\":\"way\",\"tags\":{\"highway\":\"primary\",\"name\":\"Đường Trần Hưng Đạo\",\"maxspeed\":\"50\"}},"
                + "{\"type\":\"node\",\"lat\":16.0550,\"lon\":108.2000,\"tags\":{\"highway\":\"speed_camera\",\"maxspeed\":\"50\"}},"
                + "{\"type\":\"node\",\"lat\":16.0510,\"lon\":108.2000,\"tags\":{\"barrier\":\"toll_booth\"}},"
                + "{\"type\":\"node\",\"lat\":16.0480,\"lon\":108.2000,\"tags\":{\"railway\":\"level_crossing\"}}"
                + "]}";
        final AtomicInteger calls = new AtomicInteger();
        final AtomicReference<String> seenUa = new AtomicReference<String>("");
        OsmRoadSource.Fetcher mock = new OsmRoadSource.Fetcher() {
            @Override public String get(String url, String ua) throws IOException {
                calls.incrementAndGet();
                seenUa.set(ua);
                return sampleJson;
            }
        };

        OsmRoadSource src = new OsmRoadSource(mock, "https://example.test/api", true);
        ok(src.shouldQuery(16.0520, 108.2000, 1000L), "first query due");
        // Heading north (0 deg): speed_camera (16.0550, ~334m north) is ahead; toll_booth (16.0510, south) and railway (16.0480, south) are behind!
        RoadSource.Snapshot snap = src.queryBlocking(16.0520, 108.2000, 0f, 1000L);
        eq(seenUa.get(), OsmRoadSource.USER_AGENT, "User-Agent LamsLabLauncher");
        eq(snap.speedLimit, 50, "speed limit");
        eq(snap.roadName, "Đường Trần Hưng Đạo", "road name");
        eq(snap.upcoming.size(), 1, "only ahead camera kept when heading north");
        ok(src.isActive(2000L), "active after fetch");

        // Parked car: same location after 120s should NOT query again
        ok(!src.shouldQuery(16.0520, 108.2000, 121_000L), "parked car does not poll");

        // Disable clears snapshot
        src.setEnabled(false);
        eq(src.current().speedLimit, 0, "disabled clears speedLimit");
        ok(!src.isActive(2000L), "disabled not active");

        // Error backoff
        OsmRoadSource failSrc = new OsmRoadSource(new OsmRoadSource.Fetcher() {
            @Override public String get(String url, String ua) throws IOException { throw new IOException("net"); }
        }, "https://example.test/api", true);
        failSrc.queryBlocking(16.0520, 108.2000, 0f, 5000L);
        ok(!failSrc.shouldQuery(16.0900, 108.2000, 10_000L), "blocked during backoff");
        ok(failSrc.shouldQuery(16.0900, 108.2000, 70_000L), "unblocked after 60s backoff");

        src.close();
        failSrc.close();
        System.out.println(fail == 0 ? "OsmRoadSourceTest OK" : "OsmRoadSourceTest FAIL " + fail);
        if (fail > 0) System.exit(1);
    }
}

import java.io.File;
import java.io.FileInputStream;
import java.util.List;
import com.lamslab.launcher.RadioLogic;

public class RadioLogicTest {
    static int pass = 0;
    static int fail = 0;

    static void ok(String name, boolean cond) {
        System.out.println((cond ? "PASS " : "FAIL ") + name);
        if (cond) pass++; else fail++;
    }

    static String readUtf8(String path) throws Exception {
        File f = new File(path);
        byte[] buf = new byte[(int) f.length()];
        FileInputStream fis = new FileInputStream(f);
        try {
            int off = 0;
            while (off < buf.length) {
                int n = fis.read(buf, off, buf.length - off);
                if (n <= 0) break;
                off += n;
            }
        } finally {
            fis.close();
        }
        return new String(buf, "UTF-8");
    }

    public static void main(String[] args) throws Exception {
        // 1. Parse assets/radio.json thật
        String rawJson = readUtf8("assets/radio.json");
        List<RadioLogic.Station> stations = RadioLogic.parseStations(rawJson);
        ok("assets/radio.json có đúng 6 kênh", stations.size() == 6);

        ok("kênh 0 là Giao thông TP.HCM với 2 URL https chính + dự phòng",
                "vov_gthcm".equals(stations.get(0).id)
                        && "Giao thông TP.HCM".equals(stations.get(0).name)
                        && "91".equals(stations.get(0).shortLabel)
                        && "FM 91".equals(stations.get(0).freq)
                        && stations.get(0).urls.length == 2
                        && "https://play.vovgiaothong.vn/live/gthcm/playlist.m3u8".equals(stations.get(0).urls[0])
                        && "https://str.vov.gov.vn/vovlive/vovGTHCM.sdp_aac/playlist.m3u8".equals(stations.get(0).urls[1]));

        ok("kênh 1 là Giao thông Hà Nội",
                "vov_gthn".equals(stations.get(1).id)
                        && "Giao thông Hà Nội".equals(stations.get(1).name)
                        && "91".equals(stations.get(1).shortLabel)
                        && "FM 91".equals(stations.get(1).freq)
                        && stations.get(1).urls.length == 1
                        && "https://play.vovgiaothong.vn/live/gthn/playlist.m3u8".equals(stations.get(1).urls[0]));

        ok("kênh 2 là Giao thông Mê Kông",
                "vov_mekong".equals(stations.get(2).id)
                        && "Giao thông Mê Kông".equals(stations.get(2).name)
                        && "90".equals(stations.get(2).shortLabel)
                        && "FM 90".equals(stations.get(2).freq)
                        && stations.get(2).urls.length == 2
                        && "https://play.vovgiaothong.vn/live/mekong/playlist.m3u8".equals(stations.get(2).urls[0]) && "https://str.vov.gov.vn/vovlive/vovgtMeKong.sdp_aac/playlist.m3u8".equals(stations.get(2).urls[1]));

        ok("kênh 3 là VOV1 và kênh 4 là VOV3",
                "vov1".equals(stations.get(3).id)
                        && "VOV1".equals(stations.get(3).name)
                        && "V1".equals(stations.get(3).shortLabel)
                        && "Thời sự".equals(stations.get(3).freq)
                        && "https://audio-lss.vov.vn/live/vov1.m3u8".equals(stations.get(3).urls[0])
                        && "vov3".equals(stations.get(4).id)
                        && "VOV3".equals(stations.get(4).name)
                        && "V3".equals(stations.get(4).shortLabel)
                        && "Âm nhạc".equals(stations.get(4).freq)
                        && "https://audio-lss.vov.vn/live/vov3.m3u8".equals(stations.get(4).urls[0]));

        ok("kênh 5 là VOV2 đủ trường",
                "vov2".equals(stations.get(5).id)
                        && "VOV2".equals(stations.get(5).name)
                        && "V2".equals(stations.get(5).shortLabel)
                        && "Văn hoá".equals(stations.get(5).freq)
                        && stations.get(5).urls.length == 1
                        && "https://audio-lss.vov.vn/live/vov2.m3u8".equals(stations.get(5).urls[0]));

        boolean allHttps = true;
        for (int i = 0; i < stations.size(); i++) {
            for (int u = 0; u < stations.get(i).urls.length; u++) {
                if (!stations.get(i).urls[u].startsWith("https://")) allHttps = false;
            }
        }
        ok("mọi URL trong assets/radio.json đều dùng https://", allHttps);

        // Parse object wrapper + báo lỗi dữ liệu xấu
        List<RadioLogic.Station> wrapped = RadioLogic.parseStations(
                "{\"stations\":[{\"id\":\"t1\",\"name\":\"Test\",\"short\":\"T1\",\"freq\":\"FM\",\"urls\":[\"https://a/1.m3u8\"]}]}");
        ok("parseStations hỗ trợ dạng {\"stations\":[...]}", wrapped.size() == 1 && "t1".equals(wrapped.get(0).id));

        boolean threwEmpty = false;
        try { RadioLogic.parseStations("[]"); } catch (IllegalArgumentException e) { threwEmpty = true; }
        boolean threwNoUrl = false;
        try { RadioLogic.parseStations("[{\"id\":\"x\",\"name\":\"X\",\"urls\":[]}]"); } catch (IllegalArgumentException e) { threwNoUrl = true; }
        boolean threwBad = false;
        try { RadioLogic.parseStations("{bad"); } catch (IllegalArgumentException e) { threwBad = true; }
        ok("parseStations từ chối mảng rỗng, thiếu urls và JSON sai", threwEmpty && threwNoUrl && threwBad);

        // defaultStations khớp với assets/radio.json
        List<RadioLogic.Station> def = RadioLogic.defaultStations();
        boolean defMatch = def.size() == stations.size();
        for (int i = 0; defMatch && i < def.size(); i++) {
            RadioLogic.Station d = def.get(i);
            RadioLogic.Station s = stations.get(i);
            if (!d.id.equals(s.id)
                    || !d.name.equals(s.name)
                    || !d.shortLabel.equals(s.shortLabel)
                    || !d.freq.equals(s.freq)
                    || d.urls.length != s.urls.length) {
                defMatch = false;
            } else {
                for (int u = 0; u < d.urls.length; u++) {
                    if (!d.urls[u].equals(s.urls[u])) {
                        defMatch = false;
                        break;
                    }
                }
            }
        }
        ok("defaultStations khớp với assets/radio.json", defMatch);

        // 2. Vòng kênh next/prev + clamp + findIndexById
        ok("nextIndex vòng tròn 0->1->...->5->0",
                RadioLogic.nextIndex(0, 6) == 1
                        && RadioLogic.nextIndex(4, 6) == 5
                        && RadioLogic.nextIndex(5, 6) == 0);
        ok("prevIndex vòng tròn 0->5->4->...->0",
                RadioLogic.prevIndex(0, 6) == 5
                        && RadioLogic.prevIndex(5, 6) == 4
                        && RadioLogic.prevIndex(1, 6) == 0);
        ok("clampIndex & findIndexById",
                RadioLogic.clampIndex(-1, 6) == 0
                        && RadioLogic.clampIndex(6, 6) == 0
                        && RadioLogic.clampIndex(5, 6) == 5
                        && RadioLogic.findIndexById(stations, "vov_mekong") == 2
                        && RadioLogic.findIndexById(stations, "vov2") == 5
                        && RadioLogic.findIndexById(stations, "nope") == -1);

        // 3. Lịch thử lại 2 / 5 / 10 s rồi mỗi 15 s
        ok("retryDelayMs trả 2s, 5s, 10s rồi 15s lặp lại",
                RadioLogic.retryDelayMs(0) == 2000L
                        && RadioLogic.retryDelayMs(1) == 5000L
                        && RadioLogic.retryDelayMs(2) == 10000L
                        && RadioLogic.retryDelayMs(3) == 15000L
                        && RadioLogic.retryDelayMs(4) == 15000L
                        && RadioLogic.retryDelayMs(10) == 15000L);

        // 4. Luân phiên URL chính/dự phòng theo lần thử
        RadioLogic.Station hcm = stations.get(0);
        RadioLogic.Station hn = stations.get(1);
        ok("luân phiên URL chính/dự phòng cho kênh 2 URL và giữ 0 cho kênh 1 URL",
                hcm.urlForAttempt(0).equals(hcm.urls[0])
                        && hcm.urlForAttempt(1).equals(hcm.urls[1])
                        && hcm.urlForAttempt(2).equals(hcm.urls[0])
                        && hcm.urlForAttempt(3).equals(hcm.urls[1])
                        && hn.urlForAttempt(0).equals(hn.urls[0])
                        && hn.urlForAttempt(1).equals(hn.urls[0])
                        && hn.urlForAttempt(5).equals(hn.urls[0]));

        // 5. RetryTracker: chuỗi thử lại, luân phiên URL và dừng quá 3 phút
        RadioLogic.RetryTracker rt = new RadioLogic.RetryTracker();
        rt.onPlayStart();
        ok("ban đầu dùng URL 0 (chính)", rt.currentUrlIndex(2) == 0 && rt.getAttemptCount() == 0);

        long t = 10000L;
        long d0 = rt.onDrop(t);
        int u1 = rt.currentUrlIndex(2);
        t += d0 + 1000L;
        long d1 = rt.onDrop(t);
        int u2 = rt.currentUrlIndex(2);
        t += d1 + 1000L;
        long d2 = rt.onDrop(t);
        int u3 = rt.currentUrlIndex(2);
        t += d2 + 1000L;
        long d3 = rt.onDrop(t);
        int u4 = rt.currentUrlIndex(2);
        ok("RetryTracker trả đúng 2s->5s->10s->15s và luân phiên URL 1->0->1->0",
                d0 == 2000L && u1 == 1
                        && d1 == 5000L && u2 == 0
                        && d2 == 10000L && u3 == 1
                        && d3 == 15000L && u4 == 0);

        // Chạy tiếp tới quá 3 phút kể từ mốc rớt đầu (10000L -> 190000L)
        long lastDelay = d3;
        int steps = 0;
        while (lastDelay > 0L && steps < 30) {
            t += lastDelay;
            lastDelay = rt.onDrop(t);
            steps++;
        }
        ok("RetryTracker dừng (-1) khi quá 3 phút kể từ lúc rớt đầu tiên",
                lastDelay == -1L && (t - 10000L) <= RadioLogic.RETRY_MAX_WINDOW_MS && steps >= 8);

        // Kiểm biên chính xác 180_000 ms
        RadioLogic.RetryTracker rtEdge = new RadioLogic.RetryTracker();
        rtEdge.onDrop(0L); // firstDrop = 0, delay 2000
        long atLimit = rtEdge.onDrop(180000L);
        ok("RetryTracker trả -1 tại đúng mốc 180000 ms (3 phút)", atLimit == -1L);

        // 6. Đặt lại bộ đếm khi phát ổn định >= 10 s (và không đặt lại nếu < 10 s)
        RadioLogic.RetryTracker rtStable = new RadioLogic.RetryTracker();
        long s0 = rtStable.onDrop(1000L); // 2000, attempt=1
        long s1 = rtStable.onDrop(4000L); // 5000, attempt=2
        rtStable.onPlaying(10000L);
        boolean resetEarly = rtStable.checkStable(19999L); // 9999 ms < 10 s
        long s2 = rtStable.onDrop(19999L); // vẫn tiếp chuỗi: 10000 ms
        rtStable.onPlaying(30000L);
        boolean resetOk = rtStable.checkStable(40000L); // đủ 10000 ms
        boolean clearedRetrying = !rtStable.isRetrying();
        long afterReset = rtStable.onDrop(50000L); // quay lại 2000 ms
        ok("phát < 10s không đặt lại; phát >= 10s đặt lại bộ đếm về 2s",
                s0 == 2000L && s1 == 5000L && !resetEarly && s2 == 10000L
                        && resetOk && clearedRetrying && afterReset == 2000L);

        // Trường hợp rớt sau >= 10s phát mà chưa gọi checkStable trước đó
        RadioLogic.RetryTracker rtImplicit = new RadioLogic.RetryTracker();
        rtImplicit.onDrop(1000L); // attempt=1
        rtImplicit.onDrop(4000L); // attempt=2
        rtImplicit.onPlaying(10000L);
        long implicitDrop = rtImplicit.onDrop(20500L); // đã phát 10.5s -> tự reset -> 2000 ms
        ok("onDrop sau khi phát >= 10s tự đặt lại về 2s và mở mốc rớt mới",
                implicitDrop == 2000L && rtImplicit.getFirstDropAtMs() == 20500L);

        System.out.println("RadioLogicTest: " + pass + " PASS, " + fail + " FAIL");
        if (fail > 0) System.exit(1);
    }
}

package com.lamslab.launcher;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/**
 * Dò xem cam có cho xem 2 ống kính cùng lúc (phát song song) không.
 * Mở ĐỒNG THỜI vài đường RTSP (chỉ xem, không lệnh HTTP nào, không đổi cài đặt cam) trong ~5 s,
 * ghi đường nào ra hình, codec, dấu SPS (cam sau thường khác độ phân giải) và dấu khung hình khoá đầu tiên.
 * Hai đường cùng ra hình với dấu SPS hoặc khung khác nhau ⇒ có thể phát song song.
 */
final class CamStreams {
    static final String[] PATHS = {"/livestream/11", "/livestream/12", "/livestream/13", "/livestream/14",
            "/livestream/21", "/livestream/22", "/liveRTSP/av1", "/liveRTSP/av2", "/liveRTSP/av4"};

    private CamStreams() {}

    static JSONObject probe(CamRtsp.Net net, String host, long ms) {
        final List<JSONObject> res = new ArrayList<JSONObject>();
        final CountDownLatch done = new CountDownLatch(PATHS.length);
        final long until = System.currentTimeMillis() + ms;
        final List<CamRtsp> open = new ArrayList<CamRtsp>();
        for (final String p : PATHS) {
            final JSONObject o = new JSONObject();
            synchronized (res) { res.add(o); }
            final CamRtsp r = new CamRtsp(net, "rtsp://" + host + ":554" + p);
            synchronized (open) { open.add(r); }
            Thread t = new Thread(new Runnable() { public void run() {
                final int[] frames = {0};
                final String[] first = {""};
                try {
                    o.put("p", p);
                    r.play(new CamRtsp.Sink() {
                        public void onTrack(CamRtsp.Track tr) {
                            try { o.put("codec", tr.codec); o.put("sps", tr.csd.length == 0 ? "" : CamApi.md5(CamRtsp.hex(tr.csd)).substring(0, 8)); o.put("sps_len", tr.csd.length); } catch (Throwable ignored) { }
                        }
                        public void onFrame(byte[] au, boolean key, long ts) {
                            frames[0]++;
                            if (key && first[0].length() == 0) first[0] = CamApi.md5(CamRtsp.hex(au.length > 4096 ? java.util.Arrays.copyOf(au, 4096) : au)).substring(0, 8);
                        }
                        public boolean alive() { return System.currentTimeMillis() < until; }
                    });
                } catch (Throwable e) {
                    try { o.put("err", e.getClass().getSimpleName() + ": " + String.valueOf(e.getMessage()).replaceAll("\\s+", " ")); } catch (Throwable ignored) { }
                } finally {
                    try { o.put("frames", frames[0]); o.put("key", first[0]); } catch (Throwable ignored) { }
                    done.countDown();
                }
            } }, "lams-cam-streams");
            t.setDaemon(true);
            t.start();
        }
        try { done.await(ms + 6000, TimeUnit.MILLISECONDS); } catch (InterruptedException ignored) { }
        synchronized (open) { for (CamRtsp r : open) try { r.close(); } catch (Throwable ignored) { } }
        JSONObject out = new JSONObject();
        try {
            JSONArray a = new JSONArray();
            int live = 0;
            java.util.Set<String> sig = new java.util.HashSet<String>();
            synchronized (res) {
                for (JSONObject o : res) {
                    a.put(o);
                    if (o.optInt("frames") > 0) { live++; sig.add(o.optString("sps")); }
                }
            }
            out.put("paths", a);
            out.put("live", live);
            out.put("distinct", sig.size());
            out.put("parallel", sig.size() >= 2);
        } catch (Throwable ignored) { }
        return out;
    }
}

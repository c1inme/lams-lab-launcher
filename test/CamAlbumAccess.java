package com.lamslab.launcher;

import java.io.*;
import java.net.*;
import java.util.*;

/** Test chế độ Album của cam 70mai (hàm thuần + luồng mạng với HTTP cam giả nội bộ). */
public class CamAlbumAccess {
    static int ok, fail;

    static void eq(String n, Object want, Object got) {
        if (String.valueOf(want).equals(String.valueOf(got))) {
            ok++;
            System.out.println("  OK " + n);
        } else {
            fail++;
            System.out.println("  SAI " + n + " muốn=" + want + " ra=" + got);
        }
    }

    interface Handler {
        String handle(String path);
    }

    /** Redirect mọi kết nối cổng 80 sang ServerSocket nội bộ để test CamApi/CamFiles/CamAlbum không cần root. */
    static CamRtsp.Net localNet(final int port) {
        return new CamRtsp.Net() {
            public Socket tcp() {
                return new Socket() {
                    @Override public void connect(SocketAddress endpoint, int timeout) throws IOException {
                        super.connect(new InetSocketAddress("127.0.0.1", port), timeout);
                    }
                    @Override public void connect(SocketAddress endpoint) throws IOException {
                        super.connect(new InetSocketAddress("127.0.0.1", port));
                    }
                };
            }
            public DatagramSocket udp() throws IOException { return new DatagramSocket(); }
        };
    }

    static ServerSocket startFakeHttp(final Handler h) throws Exception {
        final ServerSocket ss = new ServerSocket(0);
        Thread t = new Thread(new Runnable() {
            public void run() {
                while (!ss.isClosed()) {
                    try {
                        Socket s = ss.accept();
                        try {
                            BufferedReader r = new BufferedReader(new InputStreamReader(s.getInputStream(), "UTF-8"));
                            String line = r.readLine();
                            String path = line != null && line.split(" ").length >= 2 ? line.split(" ")[1] : "/";
                            String resp = h.handle(path);
                            s.getOutputStream().write(resp.getBytes("UTF-8"));
                            s.getOutputStream().flush();
                        } finally { s.close(); }
                    } catch (IOException ignored) { }
                }
            }
        });
        t.setDaemon(true);
        t.start();
        return ss;
    }

    static String http(int code, String body) {
        return "HTTP/1.1 " + code + " X\r\nContent-Length: " + body.getBytes().length + "\r\nConnection: close\r\n\r\n" + body;
    }

    static final class MemPref implements CamAlbum.PrefStore {
        String v;
        MemPref(String init) { v = init; }
        public String get() { return v; }
        public void set(String x) { v = x; }
    }

    static final class RecSleeper implements CamAlbum.Sleeper {
        final List<Long> waits = new ArrayList<Long>();
        public void sleep(long ms) { waits.add(ms); }
    }

    public static void run() throws Exception {
        // ---- 1. Hàm thuần: getworkstate & quyết định ghi lại ----
        CamAlbum.WorkState ws1 = CamAlbum.parseWorkState(200, "{\"ResultCode\":\"0\",\"workmode\":\"NORMAL\",\"running\":\"1\"}");
        eq("parseWorkState phẳng running=1", "NORMAL/1/true", ws1.workmode + "/" + ws1.running + "/" + CamAlbum.isResumed(ws1));
        CamAlbum.WorkState ws2 = CamAlbum.parseWorkState(200, "{\"ResultCode\":\"0\",\"Result\":{\"workmode\":\"ALBUM\",\"running\":0}}");
        eq("parseWorkState lồng running=0", "ALBUM/0/false", ws2.workmode + "/" + ws2.running + "/" + CamAlbum.isResumed(ws2));
        CamAlbum.WorkState wsErr = CamAlbum.parseWorkState(200, "{\"ResultCode\":\"-6677\",\"running\":\"1\"}");
        eq("isResumed từ chối khi ResultCode lỗi", false, CamAlbum.isResumed(wsErr));
        eq("isResumed null", false, CamAlbum.isResumed(null));

        // ---- 2. Hàm thuần: quyết định enable & fallback ----
        eq("preferredEnable null → 1", 1, CamAlbum.preferredEnable(null));
        eq("preferredEnable 1 → 1", 1, CamAlbum.preferredEnable("1"));
        eq("preferredEnable 0 → 0", 0, CamAlbum.preferredEnable("0"));
        eq("oppositeEnable 1 → 0", 0, CamAlbum.oppositeEnable(1));
        eq("oppositeEnable 0 → 1", 1, CamAlbum.oppositeEnable(0));
        eq("shouldTryAlternate running=1 + 403 → true", true, CamAlbum.shouldTryAlternate(ws1, 403, "0"));
        eq("shouldTryAlternate running=0 + 403 → false", false, CamAlbum.shouldTryAlternate(ws2, 403, "0"));
        eq("shouldTryAlternate running=1 + 200 → false", false, CamAlbum.shouldTryAlternate(ws1, 200, "0"));
        eq("shouldTryAlternate lỗi -6677 → false", false, CamAlbum.shouldTryAlternate(ws1, 403, "-6677"));

        // ---- 3. Hàm thuần: tốc độ & autoExitReason ----
        eq("speed 2.9 cho phép", false, CamAlbum.isBlockedBySpeed(2.9));
        eq("speed 3.0 chặn", true, CamAlbum.isBlockedBySpeed(3.0));
        eq("speed NaN không chặn", false, CamAlbum.isBlockedBySpeed(Double.NaN));
        eq("autoExit chưa mở Album → null", null, CamAlbum.autoExitReason(false, 50.0, 9999999L, 0, 0, false));
        eq("autoExit xe 3.0 km/h → speed", "speed", CamAlbum.autoExitReason(true, 3.0, 1000L, 100L, 900L, false));
        eq("autoExit nhàn rỗi 4m59s → null", null, CamAlbum.autoExitReason(true, 0.0, 300000L, 1000L, 1001L, false));
        eq("autoExit nhàn rỗi 5m00s → idle_timeout", "idle_timeout", CamAlbum.autoExitReason(true, 0.0, 301000L, 1000L, 1000L, false));
        eq("autoExit đang tải qua 5m → gia hạn (null)", null, CamAlbum.autoExitReason(true, 0.0, 400000L, 1000L, 1000L, true));
        eq("autoExit đang tải chạm 15m → max_timeout", "max_timeout", CamAlbum.autoExitReason(true, 0.0, 901000L, 1000L, 900000L, true));

        // ---- 4. Hàm thuần: parse getfilecount & getfilelist ----
        Map<Integer, Integer> fc = CamAlbum.parseFileCount("{\"ResultCode\":\"0\",\"Result\":[{\"type\":0,\"count\":42},{\"type\":\"1\",\"count\":\"3\"},{\"type\":3,\"count\":9},{\"type\":8,\"count\":40}]}");
        eq("parseFileCount 4 loại", "{0=42, 1=3, 3=9, 8=40}", fc.toString());
        eq("parseFileCount rác → rỗng", 0, CamAlbum.parseFileCount("<html>403</html>").size());

        String flJson = "{\"ResultCode\":\"0\",\"Result\":["
                + "{\"path\":\"\\/mnt\\/sd\\/Normal\\/Front\\/NO20261224-101000-000010F.MP4\",\"name\":\"NO20261224-101000-000010F.MP4\",\"size\":1024,\"type\":0},"
                + "{\"path\":\"/mnt/sd/Event/Front/\",\"name\":\"EV20261224-100900-000009F.MP4\",\"size\":2048,\"type\":1},"
                + "{\"name\":\"NO20261224-100800-000008B.MP4\",\"size\":3072,\"type\":8},"
                + "{\"path\":\"/mnt/sd/Photo/Front/PH20261224-100700-000007.JPG\",\"name\":\"PH20261224-100700-000007.JPG\",\"type\":3},"
                + "{\"path\":\"/mnt/sd/../etc/passwd\",\"name\":\"passwd\",\"type\":0},"
                + "{\"path\":\"/mnt/sd/Normal/Front/NO20261224-101000-000010F.MP4\",\"name\":\"NO20261224-101000-000010F.MP4\",\"type\":0}"
                + "]}";
        List<CamFiles.Clip> parsed = CamAlbum.parseFileList(flJson, 0);
        eq("parseFileList lọc 3 video hợp lệ, bỏ JPG/traversal/trùng", 3, parsed.size());
        eq("parseFileList mục 1 Normal/Front", "/mnt/sd/Normal/Front/NO20261224-101000-000010F.MP4", parsed.get(0).path());
        eq("parseFileList mục 2 Event/Front", "/mnt/sd/Event/Front/EV20261224-100900-000009F.MP4", parsed.get(1).path());
        eq("parseFileList mục 3 Normal/Back từ type 8", "/mnt/sd/Normal/Back/NO20261224-100800-000008B.MP4", parsed.get(2).path());

        Map<Integer, Integer> bigCounts = new LinkedHashMap<Integer, Integer>();
        bigCounts.put(0, 400); bigCounts.put(1, 10); bigCounts.put(8, 400); bigCounts.put(6, 5);
        Map<Integer, Integer> alloc = CamAlbum.allocateLimits(bigCounts, CamAlbum.VIDEO_TYPES, 500);
        int sumAlloc = 0; for (int v : alloc.values()) sumAlloc += v;
        eq("allocateLimits tổng 500", 500, sumAlloc);
        eq("allocateLimits giữ đủ Event 1 & 6", "10/5", alloc.get(1) + "/" + alloc.get(6));
        eq("allocateLimits cân bằng trước/sau", true, alloc.get(0) >= 240 && alloc.get(8) >= 240);

        // ---- 5. Luồng đầy đủ: cam chuẩn (enable=1 vào, enable=0 thoát, phân trang 75 file, ký token) ----
        final String fakeTok = "f8cfbe7b7c89f22753630bcf24ae37e4";
        String prevTok = CamApi.token;
        CamApi.token = fakeTok;
        try {
            final boolean[] inAlb = {false};
            final List<String> seenReqs = new ArrayList<String>();
            ServerSocket ss1 = startFakeHttp(new Handler() {
                public String handle(String path) {
                    seenReqs.add(path);
                    if (path.contains("getworkstate.cgi")) {
                        return http(200, "{\"ResultCode\":\"0\",\"Result\":{\"workmode\":\"" + (inAlb[0] ? "ALBUM" : "NORMAL") + "\",\"running\":\"" + (inAlb[0] ? "0" : "1") + "\"}}");
                    }
                    if (path.contains("setaccessalbum.cgi")) {
                        inAlb[0] = path.contains("-enable=1");
                        return http(200, "{\"ResultCode\":\"0\"}");
                    }
                    if (path.contains("getfilecount.cgi")) {
                        if (!inAlb[0]) return http(403, "");
                        return http(200, "{\"ResultCode\":\"0\",\"Result\":[{\"type\":0,\"count\":75},{\"type\":1,\"count\":2},{\"type\":8,\"count\":3},{\"type\":3,\"count\":5}]}");
                    }
                    if (path.contains("getfilelist.cgi")) {
                        if (!inAlb[0]) return http(403, "");
                        int st = Integer.parseInt(path.replaceAll(".*-start=(\\d+).*", "$1"));
                        int en = Integer.parseInt(path.replaceAll(".*-end=(\\d+).*", "$1"));
                        int ty = Integer.parseInt(path.replaceAll(".*-type=(\\d+).*", "$1"));
                        int max = ty == 0 ? 75 : ty == 1 ? 2 : ty == 8 ? 3 : 0;
                        StringBuilder sb = new StringBuilder("{\"ResultCode\":\"0\",\"Result\":[");
                        boolean first = true;
                        for (int i = st; i <= en && i < max; i++) {
                            int mm = i / 60, ss = i % 60;
                            String kind = ty == 1 ? "Event" : "Normal";
                            String side = ty == 8 ? "Back" : "Front";
                            String pre = ty == 1 ? "EV" : "NO";
                            String suf = ty == 8 ? "B" : "F";
                            String nm = String.format(Locale.US, "%s20261224-10%02d%02d-%06d%s.MP4", pre, mm, ss, i + 1, suf);
                            if (!first) sb.append(',');
                            first = false;
                            sb.append("{\"path\":\"/mnt/sd/").append(kind).append('/').append(side).append('/').append(nm)
                                    .append("\",\"name\":\"").append(nm).append("\",\"size\":1000,\"type\":").append(ty).append('}');
                        }
                        sb.append("]}");
                        return http(200, sb.toString());
                    }
                    return http(inAlb[0] ? 200 : 403, "");
                }
            });
            try {
                CamRtsp.Net net = localNet(ss1.getLocalPort());
                MemPref pref = new MemPref(null);
                RecSleeper sl = new RecSleeper();
                CamAlbum.EnterResult er = CamAlbum.enter(net, "127.0.0.1", pref.get(), pref, sl);
                eq("cam chuẩn enter ok", true, er.entered && er.enableUsed == 1 && "ok".equals(er.result));
                eq("cam chuẩn lưu cam_album_on=1", "1", pref.v);
                eq("cam chuẩn lệnh có ký signkey", true, seenReqs.get(1).contains("&-signkey="));

                CamAlbum.ListResult lr = CamAlbum.list(net, "127.0.0.1");
                eq("cam chuẩn list qua api đủ 80 file (phân trang)", "api/80", lr.listVia + "/" + lr.listing.clips.size());
                eq("cam chuẩn counts ghi đủ type", 4, lr.counts.size());

                RecSleeper slExit = new RecSleeper();
                CamAlbum.ExitResult ex = CamAlbum.exit(net, "127.0.0.1", er.enableUsed, "user", slExit);
                eq("cam chuẩn exit ok 1 lần thử", "true/1/0/ok", ex.resumed + "/" + ex.tries + "/" + ex.enableUsed + "/" + ex.result);
                eq("cam chuẩn exit chờ 2s", "[2000]", slExit.waits.toString());

                // Không rò bí mật trong sự kiện camera_album
                String allEv = er.toEvent().toString() + lr.toEvent().toString() + ex.toEvent().toString();
                eq("event camera_album không chứa token/signkey", false, allEv.contains(fakeTok) || allEv.contains("signkey"));
            } finally { ss1.close(); }

            // ---- 6. Cam đảo chiều: enable=1 vẫn running=1 & 403 → tự thử enable=0 ----
            final boolean[] invAlb = {false};
            ServerSocket ss2 = startFakeHttp(new Handler() {
                public String handle(String path) {
                    if (path.contains("getworkstate.cgi")) {
                        return http(200, "{\"ResultCode\":\"0\",\"workmode\":\"" + (invAlb[0] ? "ALBUM" : "NORMAL") + "\",\"running\":\"" + (invAlb[0] ? "0" : "1") + "\"}");
                    }
                    if (path.contains("setaccessalbum.cgi")) {
                        invAlb[0] = path.contains("-enable=0");
                        return http(200, "{\"ResultCode\":\"0\"}");
                    }
                    if (!invAlb[0]) return http(403, "");
                    if (path.contains("/Normal/Front/")) return http(200, "<a href=\"NO20261224-110000-000001F.MP4\">NO20261224-110000-000001F.MP4</a>");
                    return http(404, "");
                }
            });
            try {
                CamRtsp.Net net = localNet(ss2.getLocalPort());
                MemPref pref = new MemPref(null);
                CamAlbum.EnterResult er = CamAlbum.enter(net, "127.0.0.1", pref.get(), pref, new RecSleeper());
                eq("cam đảo chiều tự thử enable=0 thành công", "true/0/ok_alt", er.entered + "/" + er.enableUsed + "/" + er.result);
                eq("cam đảo chiều lưu cam_album_on=0", "0", pref.v);

                // API getfilelist không có → rơi về HTTP thư mục
                CamAlbum.ListResult lr = CamAlbum.list(net, "127.0.0.1");
                eq("rơi về HTTP thư mục khi API trống", "http/1", lr.listVia + "/" + lr.listing.clips.size());

                // Thoát gửi ngược lại enable=1
                CamAlbum.ExitResult ex = CamAlbum.exit(net, "127.0.0.1", er.enableUsed, "user", new RecSleeper());
                eq("cam đảo chiều exit gửi enable=1 thành công", "true/1", ex.resumed + "/" + ex.enableUsed);

                // Lần sau dùng ngay enable=0 đã nhớ (không cần ok_alt)
                CamAlbum.EnterResult er2 = CamAlbum.enter(net, "127.0.0.1", pref.get(), pref, new RecSleeper());
                eq("lần sau dùng đúng cam_album_on=0 đã nhớ", "true/0/ok", er2.entered + "/" + er2.enableUsed + "/" + er2.result);
            } finally { ss2.close(); }

            // ---- 7. exit() thử lại 2 lần cách 3s, lần 3 mới ghi lại ----
            final int[] wsChecks = {0};
            ServerSocket ss3 = startFakeHttp(new Handler() {
                public String handle(String path) {
                    if (path.contains("getworkstate.cgi")) {
                        int n = wsChecks[0]++;   // 0=before, 1=try1(0), 2=try2(0), 3=try3(1)
                        return http(200, "{\"ResultCode\":\"0\",\"workmode\":\"NORMAL\",\"running\":\"" + (n >= 3 ? "1" : "0") + "\"}");
                    }
                    return http(200, "{\"ResultCode\":\"0\"}");
                }
            });
            try {
                RecSleeper sl = new RecSleeper();
                CamAlbum.ExitResult ex = CamAlbum.exit(localNet(ss3.getLocalPort()), "127.0.0.1", 1, "idle_timeout", sl);
                eq("exit thử lại thành công ở lần 3", "true/3/ok", ex.resumed + "/" + ex.tries + "/" + ex.result);
                eq("exit nhịp chờ 2s + 3s + 3s", "[2000, 3000, 3000]", sl.waits.toString());
            } finally { ss3.close(); }

            // ---- 8. exit() thất bại cả 3 lần → báo lỗi to ----
            ServerSocket ss4 = startFakeHttp(new Handler() {
                public String handle(String path) {
                    if (path.contains("getworkstate.cgi")) return http(200, "{\"ResultCode\":\"0\",\"workmode\":\"ALBUM\",\"running\":\"0\"}");
                    return http(200, "{\"ResultCode\":\"0\"}");
                }
            });
            try {
                RecSleeper sl = new RecSleeper();
                CamAlbum.ExitResult ex = CamAlbum.exit(localNet(ss4.getLocalPort()), "127.0.0.1", 1, "speed", sl);
                eq("exit thất bại trả lỗi đúng câu", "false/3/not_recording/" + CamAlbum.MSG_NOT_RECORDING, ex.resumed + "/" + ex.tries + "/" + ex.result + "/" + ex.error);
            } finally { ss4.close(); }
        } finally {
            CamApi.token = prevTok;
        }

        System.out.println("CamAlbumTest: " + ok + " OK, " + fail + " SAI");
        if (fail > 0) System.exit(1);
    }
}

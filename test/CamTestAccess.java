package com.lamslab.launcher;

import java.io.*;
import java.net.*;
import java.util.*;

/** Test CamRtsp/CamApi với camera giả trên máy (cùng package để gọi hàm nội bộ). */
public class CamTestAccess {
    static int ok, fail;
    static void eq(String n, Object want, Object got) { if (String.valueOf(want).equals(String.valueOf(got))) { ok++; System.out.println("  OK " + n); } else { fail++; System.out.println("  SAI " + n + " muốn=" + want + " ra=" + got); } }

    static byte[] rtp(int seq, long ts, boolean m, byte[] p) {
        byte[] b = new byte[12 + p.length];
        b[0] = (byte) 0x80; b[1] = (byte) (96 | (m ? 128 : 0)); b[2] = (byte) (seq >> 8); b[3] = (byte) seq;
        b[4] = (byte) (ts >> 24); b[5] = (byte) (ts >> 16); b[6] = (byte) (ts >> 8); b[7] = (byte) ts;
        System.arraycopy(p, 0, b, 12, p.length); return b;
    }
    static byte[] nal(int hdr, int n, int seed) { byte[] b = new byte[n]; new Random(seed).nextBytes(b); b[0] = (byte) hdr; return b; }
    static byte[] annexb(byte[]... ns) { ByteArrayOutputStream o = new ByteArrayOutputStream(); for (byte[] n : ns) { o.write(0); o.write(0); o.write(0); o.write(1); o.write(n, 0, n.length); } return o.toByteArray(); }
    static List<byte[]> fu264(byte[] n, int mtu) { List<byte[]> l = new ArrayList<byte[]>(); for (int o = 1; o < n.length; o += mtu) { int e = Math.min(n.length, o + mtu); byte[] p = new byte[2 + e - o]; p[0] = (byte) ((n[0] & 0xE0) | 28); p[1] = (byte) ((n[0] & 31) | (o == 1 ? 128 : 0) | (e == n.length ? 64 : 0)); System.arraycopy(n, o, p, 2, e - o); l.add(p); } return l; }
    static List<byte[]> fu265(byte[] n, int mtu) { List<byte[]> l = new ArrayList<byte[]>(); for (int o = 2; o < n.length; o += mtu) { int e = Math.min(n.length, o + mtu); byte[] p = new byte[3 + e - o]; p[0] = (byte) ((n[0] & 0x81) | (49 << 1)); p[1] = n[1]; p[2] = (byte) (((n[0] >> 1) & 63) | (o == 2 ? 128 : 0) | (e == n.length ? 64 : 0)); System.arraycopy(n, o, p, 3, e - o); l.add(p); } return l; }

    static class Got implements CamRtsp.Sink {
        List<byte[]> f = new ArrayList<byte[]>(); List<Boolean> k = new ArrayList<Boolean>(); CamRtsp.Track t; int max = 1 << 30;
        public void onTrack(CamRtsp.Track x) { t = x; }
        public void onFrame(byte[] au, boolean key, long ts) { f.add(au); k.add(key); }
        public boolean alive() { return f.size() < max; }
    }

    static final byte[] SPS = nal(0x67, 12, 1), PPS = nal(0x68, 5, 2), IDR = nal(0x65, 5000, 3), P1 = nal(0x41, 700, 4);

    /** RTSP giả: udpOnly → 461 cho TCP. */
    static ServerSocket rtsp(final boolean udpOnly, final StringBuffer log) throws Exception {
        final ServerSocket ss = new ServerSocket(0);
        Thread th = new Thread() { public void run() { while (true) try {
            final Socket s = ss.accept();
            BufferedReader r = new BufferedReader(new InputStreamReader(s.getInputStream()));
            OutputStream o = s.getOutputStream(); int cport = 0; String l;
            while ((l = r.readLine()) != null) {
                String m = l.split(" ")[0], cs = "", tr = "";
                log.append(m).append(' ');
                for (String h = r.readLine(); h != null && h.length() > 0; h = r.readLine()) { if (h.startsWith("CSeq")) cs = h; if (h.startsWith("Transport")) tr = h; }
                String head = "RTSP/1.0 200 OK\r\n" + cs + "\r\n";
                if (m.equals("DESCRIBE")) {
                    String sdp = "v=0\r\nm=audio 0 RTP/AVP 8\r\na=control:track2\r\nm=video 0 RTP/AVP 96\r\na=rtpmap:96 H264/90000\r\na=fmtp:96 packetization-mode=1;sprop-parameter-sets=" + Base64.getEncoder().encodeToString(SPS) + "," + Base64.getEncoder().encodeToString(PPS) + "\r\na=control:track1\r\n";
                    o.write((head + "Content-Type: application/sdp\r\nContent-Length: " + sdp.length() + "\r\n\r\n" + sdp).getBytes());
                } else if (m.equals("SETUP")) {
                    log.append(l.contains("/track1") ? "" : "SAI-TRACK ");
                    if (udpOnly && tr.contains("TCP")) { o.write(("RTSP/1.0 461 Unsupported Transport\r\n" + cs + "\r\n\r\n").getBytes()); continue; }
                    if (tr.contains("client_port=")) cport = Integer.parseInt(tr.replaceAll(".*client_port=(\\d+).*", "$1"));
                    o.write((head + "Session: 77;timeout=60\r\n" + tr + (cport > 0 ? ";server_port=9-10" : "") + "\r\n\r\n").getBytes());
                } else if (m.equals("PLAY")) {
                    o.write((head + "\r\n").getBytes());
                    int q = 65530; DatagramSocket d = cport > 0 ? new DatagramSocket() : null;
                    for (int i = 0; i < 4; i++) {
                        List<byte[]> ps = new ArrayList<byte[]>();
                        if (i % 2 == 0) { ps.add(SPS); ps.add(PPS); ps.addAll(fu264(IDR, 1400)); } else ps.add(P1);
                        for (int j = 0; j < ps.size(); j++) {
                            byte[] k = rtp(q++ & 0xFFFF, 3000L * i, j == ps.size() - 1, ps.get(j));
                            if (d != null) d.send(new DatagramPacket(k, k.length, InetAddress.getByName("127.0.0.1"), cport));
                            else { o.write(new byte[]{'$', 0, (byte) (k.length >> 8), (byte) k.length}); o.write(k); }
                        }
                        if (d == null) o.write((head + "\r\n").getBytes());   // chen trả lời giữa luồng
                    }
                }
                o.flush();
            }
        } catch (Exception e) { if (ss.isClosed()) return; } } };
        th.setDaemon(true); th.start(); return ss;
    }

    static final CamRtsp.Net NET = new CamRtsp.Net() { public Socket tcp() { return new Socket(); } public DatagramSocket udp() throws IOException { return new DatagramSocket(); } };

    public static void run() throws Exception {
        for (boolean udp : new boolean[]{false, true}) {
            StringBuffer log = new StringBuffer(); ServerSocket ss = rtsp(udp, log); Got g = new Got(); g.max = 4;
            new CamRtsp(NET, "rtsp://127.0.0.1:" + ss.getLocalPort() + "/livestream/12").play(g);
            String n = udp ? "UDP sau 461" : "TCP";
            eq(n + " số khung", 4, g.f.size());
            eq(n + " khung khoá đúng byte", true, Arrays.equals(annexb(SPS, PPS, IDR), g.f.get(0)));
            eq(n + " khung P đúng byte", true, Arrays.equals(annexb(P1), g.f.get(1)));
            eq(n + " cờ khoá", "[true, false, true, false]", g.k);
            eq(n + " csd từ SDP", true, Arrays.equals(annexb(SPS, PPS), g.t.csd));
            eq(n + " không gọi nhầm track", false, log.toString().contains("SAI"));
            ss.close();
        }
        // mất gói: bỏ tới khung khoá sau
        Got g = new Got(); CamRtsp.Depack d = new CamRtsp.Depack(false, g); int q = 0;
        for (byte[] p : fu264(IDR, 1400)) { byte[] k = rtp(q++, 1, q == 4, p); d.rtp(k, k.length, 96); }
        q++;
        byte[] k1 = rtp(q++, 2, true, P1); d.rtp(k1, k1.length, 96);
        k1 = rtp(q++, 3, true, P1); d.rtp(k1, k1.length, 96);
        eq("mất gói → bỏ khung P", 1, g.f.size());
        for (byte[] p : fu264(IDR, 6000)) { byte[] k = rtp(q++, 4, true, p); d.rtp(k, k.length, 96); }
        eq("khung khoá sau → có hình lại", 2, g.f.size());
        // H.265 chia mảnh
        g = new Got(); d = new CamRtsp.Depack(true, g); byte[] h = nal(19 << 1, 4000, 9); h[1] = 1; List<byte[]> fs = fu265(h, 1000);
        for (int i = 0; i < fs.size(); i++) { byte[] k = rtp(i, 1, i == fs.size() - 1, fs.get(i)); d.rtp(k, k.length, 96); }
        eq("H.265 ghép đúng byte", true, g.f.size() == 1 && Arrays.equals(annexb(h), g.f.get(0)) && g.k.get(0));
        // gói rác không làm sập
        Random r = new Random(5); d = new CamRtsp.Depack(false, new Got()); CamRtsp.Depack d2 = new CamRtsp.Depack(true, new Got());
        String err = "";
        try { for (int i = 0; i < 200000; i++) { byte[] b = new byte[13 + r.nextInt(40)]; r.nextBytes(b); b[0] = (byte) (0x80 | (b[0] & 0x3F)); d.rtp(b, b.length, -1); d2.rtp(b, b.length, -1); } } catch (Throwable e) { err = e.toString(); }
        eq("200.000 gói rác không lỗi", "", err);
        // lệnh cam (2.3.62: cho phép Album có điều kiện 0/1, getfilecount, getfilelist số; vẫn chặn xoá/sdcommand/format)
        eq("cho album enable=1 đã ký", true, CamApi.allowed("/cgi-bin/setaccessalbum.cgi?&-enable=1&-timestamp=1798105106&-signkey=87d07fa2afd5e74e273c785d615e1937"));
        eq("cho album enable=0 đã ký", true, CamApi.allowed("/cgi-bin/setaccessalbum.cgi?&-enable=0&-timestamp=1798105106&-signkey=87d07fa2afd5e74e273c785d615e1937"));
        eq("chặn album giá trị lạ 2", false, CamApi.allowed("/cgi-bin/setaccessalbum.cgi?&-enable=2"));
        eq("chặn album giá trị lạ âm", false, CamApi.allowed("/cgi-bin/setaccessalbum.cgi?&-enable=-1"));
        eq("chặn album tham số thừa", false, CamApi.allowed("/cgi-bin/setaccessalbum.cgi?&-enable=1&-del=1"));
        eq("cho getfilecount đã ký", true, CamApi.allowed("/cgi-bin/getfilecount.cgi?&-timestamp=1798105106&-signkey=87d07fa2afd5e74e273c785d615e1937"));
        eq("cho getfilelist số đã ký", true, CamApi.allowed("/cgi-bin/getfilelist.cgi?&-start=0&-end=49&-type=0&-timestamp=1798105106&-signkey=87d07fa2afd5e74e273c785d615e1937"));
        eq("chặn getfilelist chữ", false, CamApi.allowed("/cgi-bin/getfilelist.cgi?&-start=a&-end=49&-type=0"));
        eq("chặn getfilelist thiếu type", false, CamApi.allowed("/cgi-bin/getfilelist.cgi?&-start=0&-end=49"));
        eq("chặn getfilelist tham số lạ", false, CamApi.allowed("/cgi-bin/getfilelist.cgi?&-start=0&-end=49&-type=0&-x=1"));
        eq("chặn lệnh xoá delete", false, CamApi.allowed("/cgi-bin/delete.cgi"));
        eq("chặn lệnh xoá deletefile", false, CamApi.allowed("/cgi-bin/deletefile.cgi?&-name=a.MP4"));
        eq("chặn format", false, CamApi.allowed("/cgi-bin/format.cgi"));
        eq("cho bật wifiboot", true, CamApi.allowed("/cgi-bin/setwifiboot.cgi?&-enable=1&-timestamp=1798105106&-signkey=87d07fa2afd5e74e273c785d615e1937"));
        eq("chặn tắt wifiboot", false, CamApi.allowed("/cgi-bin/setwifiboot.cgi?&-enable=0"));
        eq("cho đọc menu", true, CamApi.allowed("/cgi-bin/getAllMenu.cgi"));
        eq("chặn getwifi (mật khẩu)", false, CamApi.allowed("/cgi-bin/getwifi.cgi"));
        eq("cho đọc adas", true, CamApi.allowed("/cgi-bin/getadasattr.cgi?&-timestamp=1798105106&-signkey=87d07fa2afd5e74e273c785d615e1937"));
        eq("chặn setadas", false, CamApi.allowed("/cgi-bin/setadasattr.cgi"));
        eq("chặn sdcommand", false, CamApi.allowed("/cgi-bin/sdcommand.cgi"));
        eq("che mật khẩu", "{\"wifikey\":\"•••\",\"ver\":\"1.8\"}", CamApi.redact("{\"wifikey\":\"abc123\",\"ver\":\"1.8\"}"));
        eq("jsonStr chuỗi", "0", CamApi.jsonStr("{\"ResultCode\":\"0\",\"wifibootenable\": \"0\"}", "wifibootenable"));
        eq("jsonStr số", "1", CamApi.jsonStr("{\"wifibootenable\":1}", "wifibootenable"));
        eq("jsonStr thiếu", null, CamApi.jsonStr("{}", "wifibootenable"));
        eq("cho lệnh ống kính", true, CamApi.allowed("/cgi-bin/setwifistream.cgi?&-sensor=1"));
        CamApi.State s = CamApi.parseState("{\"ResultCode\":\"0\",\"Result\":{\"rec\":\"1\",\"backcam\":\"0\",\"sensor\":\"1\"}}");
        eq("đọc đang ghi", "true true true false 1", s.known + " " + s.recording + " " + s.rearKnown + " " + s.rearConnected + " " + s.sensor);
        eq("đòi ghép nối → không biết", false, CamApi.parseState("{\"ResultCode\":\"-4444\"}").known);
        eq("mã số không ngoặc", "-4444", CamApi.field("{\"ResultCode\": -4444}", "ResultCode"));
        eq("trang lạ không phải cam", false, CamApi.isCamera("<html>router</html>"));
        eq("địa chỉ nhớ đứng đầu, không trùng", "rtsp://1.2.3.4:554 5", CamRtsp.candidates("1.2.3.4", "rtsp://1.2.3.4:554").get(0) + " " + CamRtsp.candidates("1.2.3.4", "rtsp://1.2.3.4:554").size());
        System.out.println("CamRtspTest: " + ok + " OK, " + fail + " SAI");
        if (fail > 0) System.exit(1);
    }
}

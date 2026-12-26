package com.lamslab.launcher;

import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * 2.3.52: nhận hình trực tiếp RTSP của camera hành trình (70mai) – Java thuần, không android.*, test được trên máy.
 * TCP (interleaved) trước, camera từ chối thì UDP. Ghép RTP H.264 / H.265 thành khung Annex-B. CHỈ XEM.
 */
public final class CamRtsp {
    /** Tạo socket đi qua đúng mạng Wi-Fi của camera. */
    public interface Net {
        Socket tcp() throws IOException;
        DatagramSocket udp() throws IOException;
    }

    public interface Sink {
        void onTrack(Track t);
        void onFrame(byte[] au, boolean key, long rtpTs);
        boolean alive();
    }

    public static final class Track {
        public String codec = "";          // "H264" / "H265"
        public int pt = -1;
        public String control = "";
        public byte[] csd = new byte[0];   // SPS/PPS(/VPS) Annex-B lấy từ SDP
    }

    public static final class RtspException extends IOException {
        public final int code;
        RtspException(int code, String m) { super(m); this.code = code; }
    }

    static final class Resp {
        int code;
        final Map<String, String> h = new HashMap<String, String>();
        String body = "";
        String get(String k) { String v = h.get(k); return v == null ? "" : v; }
    }

    static final int READ_MS = 6000, CONNECT_MS = 3000;
    static final long KEEPALIVE_MS = 20000;

    private final Net net;
    private final String url;
    private int cseq;
    private volatile Socket sock;
    private volatile DatagramSocket rtp;
    private String session = "";

    public CamRtsp(Net net, String url) { this.net = net; this.url = url; }

    /** Đóng từ luồng khác để dừng ngay. */
    public void close() {
        try { Socket s = sock; if (s != null) s.close(); } catch (Throwable ignored) { }
        try { DatagramSocket d = rtp; if (d != null) d.close(); } catch (Throwable ignored) { }
    }

    /** Chạy tới khi sink.alive() = false (trả về) hoặc lỗi (ném). */
    public void play(Sink sink) throws IOException {
        try { playOnce(sink, true); }
        catch (RtspException e) {
            if (e.code != 461 || !sink.alive()) throw e;
            close();
            cseq = 0; session = "";
            playOnce(sink, false);
        } finally { close(); }
    }

    private void playOnce(Sink sink, boolean tcp) throws IOException {
        String[] hp = hostPort(url);
        String host = hp[0];
        int port = Integer.parseInt(hp[1]);
        Socket s = net.tcp();
        sock = s;
        DatagramSocket rtcp = null;
        s.connect(new InetSocketAddress(host, port), CONNECT_MS);
        s.setSoTimeout(READ_MS);
        s.setTcpNoDelay(true);
        InputStream in = new BufferedInputStream(s.getInputStream(), 65536);
        OutputStream out = s.getOutputStream();
        try {
            Resp d = req(in, out, "DESCRIBE", url, "Accept: application/sdp\r\n");
            must(d, "DESCRIBE");
            Track t = parseSdp(d.body);
            if (t == null) throw new RtspException(415, "camera không trả luồng H.264/H.265");
            sink.onTrack(t);
            String base = d.get("content-base").length() > 0 ? d.get("content-base") : url;
            String ctl = resolve(base, t.control);
            String tr;
            if (tcp) tr = "RTP/AVP/TCP;unicast;interleaved=0-1";
            else {
                rtp = net.udp();
                rtp.setSoTimeout(READ_MS);
                try { rtp.setReceiveBufferSize(1 << 20); } catch (Throwable ignored) { }
                rtcp = net.udp();
                tr = "RTP/AVP;unicast;client_port=" + rtp.getLocalPort() + "-" + rtcp.getLocalPort();
            }
            Resp st = req(in, out, "SETUP", ctl, "Transport: " + tr + "\r\n");
            must(st, "SETUP");
            session = st.get("session");
            int semi = session.indexOf(';');
            if (semi >= 0) session = session.substring(0, semi);
            session = session.trim();
            must(req(in, out, "PLAY", base, "Range: npt=0.000-\r\n"), "PLAY");
            Depack dp = new Depack("H265".equals(t.codec), sink);
            if (tcp) loopTcp(in, out, base, dp, sink, rtpChannel(st.get("transport")), t.pt);
            else loopUdp(in, out, base, dp, sink, InetAddress.getByName(host), serverPort(st.get("transport")), t.pt);
            try { send(out, "TEARDOWN", base, ""); } catch (Throwable ignored) { }
        } finally {
            if (rtcp != null) rtcp.close();
            close();
        }
    }

    private void loopTcp(InputStream in, OutputStream out, String base, Depack dp, Sink sink, int ch, int pt) throws IOException {
        long ka = System.currentTimeMillis(), lastRtp = ka;
        byte[] buf = new byte[65536];
        while (sink.alive()) {
            int b = in.read();
            if (b < 0) throw new EOFException("camera ngắt luồng hình");
            if (b == '$') {
                int c = u8(in), len = (u8(in) << 8) | u8(in);
                readFully(in, buf, len);
                if (c == ch) { dp.rtp(buf, len, pt); lastRtp = System.currentTimeMillis(); }
            } else if (b == 'R') readResp(in, "R");   // trả lời của lệnh giữ kết nối
            long now = System.currentTimeMillis();
            if (now - lastRtp > READ_MS) throw new SocketTimeoutException("camera không gửi hình");
            if (now - ka > KEEPALIVE_MS) { ka = now; send(out, "OPTIONS", base, ""); }
        }
    }

    private void loopUdp(InputStream in, OutputStream out, String base, Depack dp, Sink sink, InetAddress host, int sport, int pt) throws IOException {
        byte[] buf = new byte[65536];
        if (sport > 0) rtp.send(new DatagramPacket(new byte[]{(byte) 0x80, 0, 0, 0}, 4, host, sport));   // mở đường qua tường lửa
        long ka = System.currentTimeMillis();
        while (sink.alive()) {
            DatagramPacket p = new DatagramPacket(buf, buf.length);
            rtp.receive(p);
            if (p.getAddress().equals(host)) dp.rtp(buf, p.getLength(), pt);
            long now = System.currentTimeMillis();
            if (now - ka > KEEPALIVE_MS) { ka = now; send(out, "OPTIONS", base, ""); }
            while (in.available() > 0) in.read();
        }
    }

    // ---------------- lệnh RTSP ----------------

    private void send(OutputStream out, String m, String u, String extra) throws IOException {
        String r = m + " " + u + " RTSP/1.0\r\nCSeq: " + (++cseq) + "\r\nUser-Agent: LamsLauncher\r\n"
                + (session.length() > 0 ? "Session: " + session + "\r\n" : "") + extra + "\r\n";
        out.write(r.getBytes("UTF-8"));
        out.flush();
    }

    private Resp req(InputStream in, OutputStream out, String m, String u, String extra) throws IOException {
        send(out, m, u, extra);
        for (int guard = 0; guard < 2000; guard++) {
            int b = in.read();
            if (b < 0) throw new EOFException("camera đóng kết nối khi " + m);
            if (b == '$') { u8(in); int len = (u8(in) << 8) | u8(in); readFully(in, new byte[len], len); continue; }
            if (b == 'R') return readResp(in, "R");
        }
        throw new IOException("camera trả lời lạ khi " + m);
    }

    private static void must(Resp r, String m) throws IOException {
        if (r.code != 200) throw new RtspException(r.code, m + " → " + r.code);
    }

    static Resp readResp(InputStream in, String first) throws IOException {
        Resp r = new Resp();
        String[] sl = (first + line(in)).split(" ");
        try { r.code = Integer.parseInt(sl[1]); } catch (RuntimeException e) { throw new IOException("trả lời RTSP hỏng"); }
        for (String l = line(in); l.length() > 0; l = line(in)) {
            int i = l.indexOf(':');
            if (i > 0) r.h.put(l.substring(0, i).trim().toLowerCase(Locale.US), l.substring(i + 1).trim());
        }
        int n = 0;
        try { n = Integer.parseInt(r.get("content-length")); } catch (NumberFormatException ignored) { }
        if (n > 0 && n < 65536) { byte[] b = new byte[n]; readFully(in, b, n); r.body = new String(b, "UTF-8"); }
        return r;
    }

    private static String line(InputStream in) throws IOException {
        StringBuilder sb = new StringBuilder();
        for (int c = in.read(); c != '\n'; c = in.read()) {
            if (c < 0) throw new EOFException("camera đóng kết nối");
            if (c != '\r') sb.append((char) c);
            if (sb.length() > 4096) throw new IOException("dòng quá dài");
        }
        return sb.toString();
    }

    private static int u8(InputStream in) throws IOException { int b = in.read(); if (b < 0) throw new EOFException("camera ngắt luồng hình"); return b; }

    private static void readFully(InputStream in, byte[] b, int n) throws IOException {
        for (int o = 0; o < n; ) { int k = in.read(b, o, n - o); if (k < 0) throw new EOFException("camera ngắt luồng hình"); o += k; }
    }

    // ---------------- phân tích ----------------

    /** {host, port} của rtsp://host[:port][/path]. */
    static String[] hostPort(String u) {
        String r = u.startsWith("rtsp://") ? u.substring(7) : u;
        int sl = r.indexOf('/');
        if (sl >= 0) r = r.substring(0, sl);
        int at = r.lastIndexOf('@');
        if (at >= 0) r = r.substring(at + 1);
        int c = r.indexOf(':');
        return c < 0 ? new String[]{r, "554"} : new String[]{r.substring(0, c), r.substring(c + 1)};
    }

    static String resolve(String base, String ctl) {
        if (ctl.length() == 0 || "*".equals(ctl)) return base;
        if (ctl.startsWith("rtsp://")) return ctl;
        return base.endsWith("/") ? base + ctl : base + "/" + ctl;
    }

    static int rtpChannel(String transport) { return num(transport, "interleaved=", 0); }
    static int serverPort(String transport) { return num(transport, "server_port=", 0); }

    private static int num(String s, String key, int def) {
        int i = s.indexOf(key);
        if (i < 0) return def;
        int j = i + key.length(), v = 0, k = j;
        while (k < s.length() && Character.isDigit(s.charAt(k))) v = v * 10 + s.charAt(k++) - '0';
        return k == j ? def : v;
    }

    static Track parseSdp(String sdp) {
        Track t = null;
        for (String l : sdp.split("\r?\n")) {
            if (l.startsWith("m=")) {
                if (t != null && t.codec.length() > 0) return t;
                t = null;
                if (l.startsWith("m=video")) {
                    t = new Track();
                    String[] p = l.trim().split(" +");
                    try { t.pt = Integer.parseInt(p[3]); } catch (RuntimeException ignored) { }
                }
            } else if (t != null && l.startsWith("a=control:")) t.control = l.substring(10).trim();
            else if (t != null && l.startsWith("a=rtpmap:")) {
                String u = l.toUpperCase(Locale.US);
                if (u.contains("H264/")) t.codec = "H264";
                else if (u.contains("H265/") || u.contains("HEVC/")) t.codec = "H265";
            } else if (t != null && l.startsWith("a=fmtp:")) t.csd = csd(l);
        }
        return t != null && t.codec.length() > 0 ? t : null;
    }

    private static byte[] csd(String fmtp) {
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        int sp = fmtp.indexOf(' ');
        if (sp < 0) return new byte[0];
        Map<String, String> m = new HashMap<String, String>();
        for (String kv : fmtp.substring(sp + 1).split(";")) {
            int i = kv.indexOf('=');
            if (i > 0) m.put(kv.substring(0, i).trim().toLowerCase(Locale.US), kv.substring(i + 1).trim());
        }
        for (String k : new String[]{"sprop-vps", "sprop-sps", "sprop-pps", "sprop-parameter-sets"}) {
            String v = m.get(k);
            if (v == null) continue;
            for (String one : v.split(",")) {
                byte[] n = b64(one);
                if (n.length > 0) { o.write(0); o.write(0); o.write(0); o.write(1); o.write(n, 0, n.length); }
            }
        }
        return o.toByteArray();
    }

    /** Base64 tự viết: java.util.Base64 cần Android 8, launcher chạy từ Android 5. */
    static byte[] b64(String s) {
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        int acc = 0, bits = 0;
        for (int i = 0; i < s.length(); i++) {
            int v = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/".indexOf(s.charAt(i));
            if (v < 0) continue;
            acc = (acc << 6) | v; bits += 6;
            if (bits >= 8) { bits -= 8; o.write((acc >> bits) & 0xFF); }
        }
        return o.toByteArray();
    }

    /** Ghép gói RTP thành khung. Mất gói → bỏ tới khung khoá kế tiếp, tránh hình vỡ. */
    static final class Depack {
        private final boolean hevc;
        private final Sink sink;
        private final ByteArrayOutputStream au = new ByteArrayOutputStream(65536);
        private boolean key, bad, waitKey = true, inFu;
        private int seq = -1, dropped;
        private long ts = -1;

        Depack(boolean hevc, Sink sink) { this.hevc = hevc; this.sink = sink; }

        void rtp(byte[] b, int len, int pt) {
            if (len < 13 || (b[0] & 0xC0) != 0x80) return;
            if (pt >= 0 && (b[1] & 0x7F) != pt) return;
            boolean marker = (b[1] & 0x80) != 0;
            int sq = (b[2] & 0xFF) << 8 | (b[3] & 0xFF);
            long t = (b[4] & 0xFFL) << 24 | (b[5] & 0xFF) << 16 | (b[6] & 0xFF) << 8 | (b[7] & 0xFF);
            int off = 12 + 4 * (b[0] & 0x0F);
            if ((b[0] & 0x10) != 0) { if (off + 4 > len) return; off += 4 + 4 * ((b[off + 2] & 0xFF) << 8 | (b[off + 3] & 0xFF)); }
            if ((b[0] & 0x20) != 0) len -= b[len - 1] & 0xFF;
            if (off >= len) return;
            if (seq >= 0) {
                int gap = (sq - seq) & 0xFFFF;
                if (gap == 0 || gap > 0x8000) return;   // trùng hoặc tới trễ
                if (gap != 1) { bad = true; inFu = false; waitKey = true; }
            }
            seq = sq;
            if (ts != t && au.size() > 0) flush();
            ts = t;
            if (hevc) h265(b, off, len); else h264(b, off, len);
            if (marker) flush();
        }

        private void h264(byte[] b, int o, int end) {
            int type = b[o] & 0x1F;
            if (type >= 1 && type <= 23) nal(b, o, end);
            else if (type == 24) {
                for (int p = o + 1; p + 2 < end; ) { int n = (b[p] & 0xFF) << 8 | (b[p + 1] & 0xFF); p += 2; if (n == 0 || p + n > end) break; nal(b, p, p + n); p += n; }
            } else if (type == 28 && o + 2 < end) {
                int fu = b[o + 1];
                if ((fu & 0x80) != 0) { start(fu & 0x1F); au.write((b[o] & 0xE0) | (fu & 0x1F)); inFu = true; }
                if (inFu) au.write(b, o + 2, end - o - 2); else bad = true;
                if ((fu & 0x40) != 0) inFu = false;
            }
        }

        private void h265(byte[] b, int o, int end) {
            if (o + 3 > end) return;
            int type = (b[o] >> 1) & 0x3F;
            if (type < 48) nal(b, o, end);
            else if (type == 48) {
                for (int p = o + 2; p + 2 < end; ) { int n = (b[p] & 0xFF) << 8 | (b[p + 1] & 0xFF); p += 2; if (n == 0 || p + n > end) break; nal(b, p, p + n); p += n; }
            } else if (type == 49) {
                int fu = b[o + 2], ft = fu & 0x3F;
                if ((fu & 0x80) != 0) { start(ft); au.write((b[o] & 0x81) | (ft << 1)); au.write(b[o + 1]); inFu = true; }
                if (inFu) au.write(b, o + 3, end - o - 3); else bad = true;
                if ((fu & 0x40) != 0) inFu = false;
            }
        }

        private void nal(byte[] b, int o, int end) {
            start(hevc ? (b[o] >> 1) & 0x3F : b[o] & 0x1F);
            au.write(b, o, end - o);
        }

        private void start(int type) {
            if (hevc ? type >= 16 && type <= 21 : type == 5) key = true;
            au.write(0); au.write(0); au.write(0); au.write(1);
        }

        private void flush() {
            if (au.size() > 0 && !bad) {
                // luồng không có khung khoá rõ ràng: sau ~3 s thì cứ giải mã
                if (waitKey && (key || ++dropped > 90)) { waitKey = false; dropped = 0; }
                if (!waitKey) sink.onFrame(au.toByteArray(), key, ts);
            }
            au.reset(); key = false; bad = false; inFu = false;
        }
    }

    static String hex(byte[] b) {
        StringBuilder sb = new StringBuilder(b.length * 2);
        for (byte x : b) sb.append(Character.forDigit((x >> 4) & 15, 16)).append(Character.forDigit(x & 15, 16));
        return sb.toString();
    }

    /** Các địa chỉ thử lần lượt: địa chỉ đã chạy được lần trước đứng đầu. */
    public static List<String> candidates(String host, String lastOk) {
        List<String> l = new ArrayList<String>();
        String b = "rtsp://" + host + ":554";
        if (lastOk != null && (lastOk.equals(b) || lastOk.startsWith(b + "/"))) l.add(lastOk);
        for (String p : new String[]{"/livestream/12", "/livestream/13", "/liveRTSP/av4", "/livestream/1", ""})
            if (!l.contains(b + p)) l.add(b + p);
        return l;
    }
}

package com.lamslab.launcher;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.RandomAccessFile;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.security.MessageDigest;
import java.text.ParseException;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 2.3.53: tìm và tải video gốc trong thẻ nhớ cam 70mai (Java thuần). CHỈ ĐỌC, KHÔNG mở chế độ album → cam vẫn ghi.
 * Tìm tên video theo thứ tự: mục lục thư mục HTTP → nhật ký GPS (mỗi dòng ghi tên đoạn đang quay) → FTP.
 */
public final class CamFiles {
    private CamFiles() {}

    static final String SD = "/mnt/sd/", GPS = "GPSData000001.txt";
    static final String[] KINDS = {"Normal", "Event"}, SIDES = {"Front", "Back", "Rear"};
    private static final Pattern NAME = Pattern.compile("(NO|EV|PA)(\\d{8}-\\d{6})-(\\d{6})([A-Z]?)\\.(?:MP4|mp4)");
    private static final Pattern PATH = Pattern.compile("/{1,3}mnt/sd/(?:(?:Normal|Event|Parking)/(?:Front|Back|Rear)/(?:(?:NO|EV|PA)\\d{8}-\\d{6}-\\d{6}[A-Z]?\\.(?:MP4|mp4))?|GPSData\\d{6}\\.txt)");

    static boolean allowed(String p) { return PATH.matcher(p).matches(); }

    public static final class Clip {
        public final String kind, side, name;   // kind = Normal/Event, side = Front/Back/Rear
        public final long start;
        public final int seq;
        Clip(String kind, String side, String name, long start, int seq) { this.kind = kind; this.side = side; this.name = name; this.start = start; this.seq = seq; }
        public boolean rear() { return !"Front".equals(side); }
        String path() { return SD + kind + "/" + side + "/" + name; }
    }

    public static final class Listing {
        public final List<Clip> clips = new ArrayList<Clip>();
        public String how = "";        // http / gps / ftp
        public String log = "";        // vì sao từng cách không được (gửi về để sửa)
        String prefix = "";            // có firmware đòi "///mnt/sd"
    }

    // ---------------- HTTP ----------------

    static final class Res implements java.io.Closeable {
        int code; long length = -1, total = -1; InputStream in; Socket s;
        public void close() { try { s.close(); } catch (IOException ignored) { } }
    }

    static Res open(CamRtsp.Net net, String host, String method, String path, long from, long to) throws IOException {
        if (!allowed(path)) throw new SecurityException("đường dẫn bị chặn: " + path);
        Res r = new Res();
        r.s = net.tcp();
        try {
            r.s.connect(new InetSocketAddress(host, 80), 4000);
            r.s.setSoTimeout(15000);
            String rg = from > 0 || to >= 0 ? "Range: bytes=" + from + "-" + (to >= 0 ? String.valueOf(to) : "") + "\r\n" : "";
            r.s.getOutputStream().write((method + " " + path + " HTTP/1.1\r\nHost: " + host + "\r\n" + rg + "Connection: close\r\n\r\n").getBytes("UTF-8"));
            r.s.getOutputStream().flush();
            r.in = new java.io.BufferedInputStream(r.s.getInputStream(), 65536);
            String[] sl = line(r.in).split(" ");
            try { r.code = Integer.parseInt(sl[1]); } catch (RuntimeException e) { throw new IOException("trả lời HTTP hỏng"); }
            for (String l = line(r.in); l.length() > 0; l = line(r.in)) {
                String k = l.toLowerCase(Locale.US);
                try {
                    if (k.startsWith("content-length:")) r.length = Long.parseLong(l.substring(15).trim());
                    else if (k.startsWith("content-range:")) r.total = Long.parseLong(l.substring(l.lastIndexOf('/') + 1).trim());
                } catch (NumberFormatException ignored) { }
            }
            return r;
        } catch (IOException e) { r.close(); throw e; }
    }

    private static String line(InputStream in) throws IOException {
        StringBuilder b = new StringBuilder();
        for (int c = in.read(); c != '\n'; c = in.read()) {
            if (c < 0) throw new IOException("cam ngắt kết nối");
            if (c != '\r') b.append((char) c);
            if (b.length() > 8192) throw new IOException("dòng quá dài");
        }
        return b.toString();
    }

    private static String body(Res r, int max) throws IOException {
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        byte[] b = new byte[16384];
        try {
            while (o.size() < max && (r.length < 0 || o.size() < r.length)) { int n = r.in.read(b); if (n < 0) break; o.write(b, 0, n); }
        } catch (java.net.SocketTimeoutException e) { if (o.size() == 0) throw e; }
        return o.toString("ISO-8859-1");
    }

    // ---------------- tìm đoạn video ----------------

    static Clip clip(String kind, String side, String name) {
        Matcher m = NAME.matcher(name);
        if (!m.matches()) return null;
        try { return new Clip(kind, side, name, fmt().parse(m.group(2)).getTime(), Integer.parseInt(m.group(3))); } catch (ParseException e) { return null; }
    }
    private static SimpleDateFormat fmt() { return new SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US); }

    static void addNames(String text, String kind, String side, List<Clip> out, Set<String> seen) {
        Matcher m = NAME.matcher(text);
        while (m.find()) {
            Clip c = clip(kind != null ? kind : "EV".equals(m.group(1)) ? "Event" : "Normal", side, m.group());
            if (c != null && !(kind == null && "PA".equals(m.group(1))) && seen.add(c.path())) out.add(c);
        }
    }

    public static Listing list(CamRtsp.Net net, String host) {
        Listing l = new Listing();
        StringBuilder log = new StringBuilder();
        Set<String> seen = new HashSet<String>();
        for (String pre : new String[]{"", "//"}) {
            int bad = 0;
            for (String k : KINDS) for (String side : SIDES) {
                if (bad >= 2 && l.clips.isEmpty()) break;   // mục lục bị khoá: khỏi thử hết
                try {
                    for (int t = 0; t < 4; t++) {
                        Res r = open(net, host, "GET", pre + SD + k + "/" + side + "/", 0, -1);
                        try {
                            if (r.code == 503) { Thread.sleep(700); continue; }   // cam đang ghi, bận chốc lát
                            if (r.code == 200) addNames(body(r, 4 << 20), k, side, l.clips, seen);
                            else { bad++; log.append("http ").append(k).append('/').append(side).append('=').append(r.code).append("; "); }
                        } finally { r.close(); }
                        break;
                    }
                } catch (InterruptedException e) { break; }
                catch (IOException e) { bad++; log.append("http ").append(side).append(": ").append(e.getMessage()).append("; "); }
            }
            if (!l.clips.isEmpty()) { l.how = "http"; l.prefix = pre; break; }
        }
        if (l.clips.isEmpty()) try { byGps(net, host, l, seen, log); } catch (IOException e) { log.append("gps: ").append(e.getMessage()).append("; "); }
        if (l.clips.isEmpty()) try {
            CamFtp f = new CamFtp(net, host);
            try {
                for (String k : KINDS) for (String side : SIDES) try { addNames(f.list(SD + k + "/" + side + "/"), k, side, l.clips, seen); } catch (CamFtp.Refused e) { log.append("ftp ").append(side).append(": ").append(e.getMessage()).append("; "); }
            } finally { f.close(); }
            if (!l.clips.isEmpty()) l.how = "ftp";
        } catch (IOException e) { log.append("ftp: ").append(e.getMessage()).append("; "); }
        Collections.sort(l.clips, NEWEST);
        l.log = log.length() > 600 ? log.substring(0, 600) : log.toString();
        return l;
    }

    static final Comparator<Clip> NEWEST = new Comparator<Clip>() {
        public int compare(Clip a, Clip b) { return a.start != b.start ? (a.start < b.start ? 1 : -1) : a.rear() == b.rear() ? 0 : a.rear() ? 1 : -1; }
    };

    private static void byGps(CamRtsp.Net net, String host, Listing l, Set<String> seen, StringBuilder log) throws IOException {
        for (String pre : new String[]{"", "//"}) {
            String txt = gpsTail(net, host, pre, 512 << 10);
            if (txt == null) { log.append("gps").append(pre).append(" không đọc được; "); continue; }
            List<Clip> front = new ArrayList<Clip>();
            addNames(txt, null, "Front", front, new HashSet<String>());
            if (front.isEmpty()) { log.append("gps không có tên video; "); return; }
            Collections.sort(front, NEWEST);
            l.prefix = pre; l.how = "gps";
            String[] rear = null;   // {thư mục, chữ cuối}: dò 1 lần rồi dùng cho các đoạn còn lại
            boolean probed = false;
            for (Clip c : front.subList(0, Math.min(front.size(), 40))) {
                if (seen.add(c.path())) l.clips.add(c);
                String base = c.name.substring(0, c.name.lastIndexOf('.')).replaceAll("[A-Z]$", ""), ext = c.name.substring(c.name.lastIndexOf('.'));
                if (!probed && front.indexOf(c) > 0) {
                    probed = true;
                    find:
                    for (String side : new String[]{"Back", "Rear"}) for (String s : new String[]{"B", "R", ""})
                        if (size(net, host, pre + SD + c.kind + "/" + side + "/" + base + s + ext) > 0) { rear = new String[]{side, s}; break find; }
                }
                if (rear != null) { Clip r = clip(c.kind, rear[0], base + rear[1] + ext); if (r != null && seen.add(r.path())) l.clips.add(r); }
            }
            return;
        }
    }

    static long size(CamRtsp.Net net, String host, String path) {
        try { Res r = open(net, host, "HEAD", path, 0, -1); try { return r.code == 200 ? Math.max(1, r.length) : -1; } finally { r.close(); } } catch (IOException e) { return -1; }
    }

    /** Phần cuối nhật ký GPS của cam; null nếu cam không cho đọc. */
    static String gpsTail(CamRtsp.Net net, String host, String pre, int max) throws IOException {
        String p = pre + SD + GPS;
        long n = size(net, host, p);
        if (n <= 1) return null;
        Res r = open(net, host, "GET", p, Math.max(0, n - max), n - 1);
        try { return r.code == 200 || r.code == 206 ? body(r, r.code == 200 ? 32 << 20 : max) : null; } finally { r.close(); }
    }

    // ---------------- chọn đoạn ----------------

    /** Các đoạn phủ N phút cuối, mới nhất trước. Mốc là đoạn mới nhất trên cam (không tin giờ Box khớp giờ cam). */
    static List<Clip> select(List<Clip> all, int minutes) {
        List<Clip> out = new ArrayList<Clip>();
        if (all.isEmpty()) return out;
        long from = newest(all) - minutes * 60000L;
        Map<String, Boolean> edge = new LinkedHashMap<String, Boolean>();
        for (Clip c : all) {   // all đã xếp mới → cũ
            if (c.start >= from) out.add(c);
            else if ("Normal".equals(c.kind) && !edge.containsKey(c.side)) {   // đoạn ngay trước mốc có thể vắt qua mốc (đoạn dài 1–5 phút)
                edge.put(c.side, true);
                if (from - c.start <= 300000L) out.add(c);
            }
        }
        return out;
    }

    static long newest(List<Clip> all) { long t = 0; for (Clip c : all) if ("Normal".equals(c.kind)) t = Math.max(t, c.start); return t > 0 ? t : all.get(0).start; }

    /** Đoạn đang quay dở (mỗi bên 1): chưa đóng tệp nên chưa xem được, phải đợi cam sang đoạn mới. */
    static boolean open_(Clip c, long newest) { return "Normal".equals(c.kind) && c.start >= newest - 3000L; }

    // ---------------- tải ----------------

    public interface Progress { void bytes(long done, long total); boolean alive(); }

    /** Tải có nối tiếp: rớt thì tải tiếp từ chỗ dở. Trả về số byte. */
    static long download(CamRtsp.Net net, String host, Listing l, Clip c, File dst, Progress pg) throws IOException {
        IOException last = null;
        long total = -1, mark = dst.length();
        for (int tries = 0; tries < 6 && pg.alive(); tries++) {
            try {
                total = "ftp".equals(l.how) ? CamFtp.fetch(net, host, c.path(), dst, pg) : http(net, host, l.prefix + c.path(), dst, pg);
                if (total >= 0 && dst.length() == total) return total;
                last = new IOException("tải thiếu " + dst.length() + "/" + total);
            } catch (CamFtp.Refused e) { throw e; }
            catch (IOException e) { last = e; }
            if (dst.length() > mark) { mark = dst.length(); tries = 0; }   // còn tiến được thì chưa bỏ cuộc
            try { Thread.sleep(1500); } catch (InterruptedException e) { break; }
        }
        throw last != null ? last : new IOException("đã dừng");
    }

    private static long http(CamRtsp.Net net, String host, String path, File dst, Progress pg) throws IOException {
        long have = dst.length();
        Res r = open(net, host, "GET", path, have, -1);
        RandomAccessFile f = null;
        try {
            if (r.code == 416) return have;
            if (r.code == 404 || r.code == 403) throw new CamFtp.Refused("cam trả mã " + r.code);
            if (r.code != 200 && r.code != 206) throw new IOException("cam trả mã " + r.code);
            if (r.code == 200) have = 0;   // cam không hỗ trợ tải tiếp: làm lại từ đầu
            long total = r.code == 206 && r.total > 0 ? r.total : r.length >= 0 ? have + r.length : -1;
            f = new RandomAccessFile(dst, "rw");
            f.setLength(have); f.seek(have);
            copy(r.in, f, have, total, pg);
            return total >= 0 ? total : dst.length();
        } finally { r.close(); if (f != null) f.close(); }
    }

    static void copy(InputStream in, RandomAccessFile f, long have, long total, Progress pg) throws IOException {
        byte[] b = new byte[65536];
        long rep = 0;
        while ((total < 0 || have < total) && pg.alive()) {
            int n = in.read(b, 0, total < 0 ? b.length : (int) Math.min(b.length, total - have));
            if (n < 0) break;
            f.write(b, 0, n);
            have += n;
            if (have - rep > 500000) { rep = have; pg.bytes(have, total); }
        }
        pg.bytes(have, total);
    }

    /** MP4 xem được phải có hộp "moov"; đoạn cam chưa đóng thì chưa có. */
    static boolean playable(File f) {
        RandomAccessFile r = null;
        try {
            r = new RandomAccessFile(f, "r");
            long p = 0, n = r.length();
            while (p + 8 <= n) {
                r.seek(p);
                long sz = r.readInt() & 0xFFFFFFFFL;
                int ty = r.readInt();
                if (ty == 0x6D6F6F76) return true;
                if (sz == 1) sz = r.readLong();
                if (sz < 8) return false;
                p += sz;
            }
        } catch (IOException ignored) { }
        finally { if (r != null) try { r.close(); } catch (IOException ignored) { } }
        return false;
    }

    static String sha256(File f) throws IOException {
        try {
            MessageDigest d = MessageDigest.getInstance("SHA-256");
            FileInputStream in = new FileInputStream(f);
            try { byte[] b = new byte[65536]; for (int n; (n = in.read(b)) > 0; ) d.update(b, 0, n); } finally { in.close(); }
            StringBuilder s = new StringBuilder();
            for (byte x : d.digest()) s.append(String.format(Locale.US, "%02x", x));
            return s.toString();
        } catch (java.security.NoSuchAlgorithmException e) { throw new IOException(e); }
    }
}

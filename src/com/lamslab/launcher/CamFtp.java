package com.lamslab.launcher;

import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.RandomAccessFile;
import java.net.InetSocketAddress;
import java.net.Socket;

/** 2.3.53: FTP tối giản tới cam – CHỈ LIST và RETR (không STOR/DELE/RNFR…). Dự phòng khi cam không cho xem mục lục qua HTTP. */
final class CamFtp {
    static final class Refused extends IOException { Refused(String m) { super(m); } }

    private final CamRtsp.Net net;
    private final String host;
    private final Socket s;
    private final InputStream in;

    CamFtp(CamRtsp.Net net, String host) throws IOException {
        this.net = net; this.host = host;
        s = net.tcp();
        try {
            s.connect(new InetSocketAddress(host, 21), 4000);
            s.setSoTimeout(15000);
            in = new BufferedInputStream(s.getInputStream());
            reply();
            int c = cmd("USER root");
            if (c == 331) c = cmd("PASS ");
            if (c >= 400) throw new Refused("đăng nhập bị từ chối (" + c + ")");
            cmd("TYPE I");
        } catch (IOException e) { close(); throw e; }
    }

    private String last = "";
    private int reply() throws IOException {
        while (true) {
            StringBuilder b = new StringBuilder();
            for (int c = in.read(); c != '\n'; c = in.read()) { if (c < 0) throw new IOException("ftp ngắt"); if (c != '\r') b.append((char) c); if (b.length() > 4096) throw new IOException("ftp lạ"); }
            last = b.toString();
            if (last.matches("\\d{3}( .*)?")) return Integer.parseInt(last.substring(0, 3));
        }
    }
    private int cmd(String c) throws IOException { s.getOutputStream().write((c + "\r\n").getBytes("UTF-8")); s.getOutputStream().flush(); return reply(); }

    private Socket data() throws IOException {
        if (cmd("PASV") != 227) throw new Refused("PASV " + last);
        String[] p = last.replaceAll(".*?(\\d+,\\d+,\\d+,\\d+,\\d+,\\d+).*", "$1").split(",");
        if (p.length != 6) throw new Refused("PASV lạ");
        Socket d = net.tcp();
        d.connect(new InetSocketAddress(host, Integer.parseInt(p[4]) * 256 + Integer.parseInt(p[5])), 4000);
        d.setSoTimeout(15000);
        return d;
    }

    String list(String dir) throws IOException {
        if (!CamFiles.allowed(dir)) throw new SecurityException(dir);
        Socket d = data();
        try {
            int c = cmd("LIST " + dir);
            if (c >= 400) throw new Refused(last);
            ByteArrayOutputStream o = new ByteArrayOutputStream();
            byte[] b = new byte[16384];
            for (int n; o.size() < 4 << 20 && (n = d.getInputStream().read(b)) > 0; ) o.write(b, 0, n);
            d.close();
            reply();
            return o.toString("ISO-8859-1");
        } finally { d.close(); }
    }

    static long fetch(CamRtsp.Net net, String host, String path, File dst, CamFiles.Progress pg) throws IOException {
        if (!CamFiles.allowed(path)) throw new SecurityException(path);
        CamFtp f = new CamFtp(net, host);
        RandomAccessFile out = null;
        try {
            long total = f.cmd("SIZE " + path) == 213 ? Long.parseLong(f.last.substring(4).trim()) : -1, have = dst.length();
            if (total >= 0 && have >= total) return total;
            Socket d = f.data();
            try {
                if (have > 0 && f.cmd("REST " + have) >= 400) have = 0;
                if (f.cmd("RETR " + path) >= 400) throw new Refused(f.last);
                out = new RandomAccessFile(dst, "rw");
                out.setLength(have); out.seek(have);
                CamFiles.copy(d.getInputStream(), out, have, total, pg);
            } finally { d.close(); }
            return total >= 0 ? total : out.length();
        } finally { if (out != null) out.close(); f.close(); }
    }

    /** Phần cuối 1 tệp chữ qua FTP (chép cả tệp vào tmp vì cam có thể không hỗ trợ REST). */
    static String tail(CamRtsp.Net net, String host, String path, int max, File tmp) {
        RandomAccessFile r = null;
        try {
            tmp.delete();
            fetch(net, host, path, tmp, new CamFiles.Progress() { public void bytes(long d, long t) { } public boolean alive() { return true; } });
            r = new RandomAccessFile(tmp, "r");
            long n = r.length(), from = Math.max(0, n - max);
            byte[] b = new byte[(int) (n - from)];
            r.seek(from); r.readFully(b);
            return b.length == 0 ? null : new String(b, "ISO-8859-1");
        } catch (IOException e) { return null; }
        finally { if (r != null) try { r.close(); } catch (IOException ignored) { } tmp.delete(); }
    }

    void close() { try { s.close(); } catch (IOException ignored) { } }
}

package com.lamslab.launcher;

import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.Map;

/** 2.3.54: đọc video trong thẻ cam theo khối, có nhớ đệm – xem được ngay, không phải tải hết đoạn. Java thuần. */
final class CamBlocks {
    static final int BS = 256 * 1024, KEEP = 64;   // 16 MB
    private final CamRtsp.Net net; private final String host, path;
    private final long size;
    private CamFiles.Res res;
    private long at = -1;
    private volatile boolean closed;
    private final Map<Long, byte[]> cache = new LinkedHashMap<Long, byte[]>(KEEP * 2, 0.75f, true) {
        @Override protected boolean removeEldestEntry(Map.Entry<Long, byte[]> e) { return size() > KEEP; }
    };

    CamBlocks(CamRtsp.Net net, String host, String path) throws IOException {
        this.net = net; this.host = host; this.path = path;
        size = CamFiles.size(net, host, path);
        if (size <= 1) throw new IOException("cam không cho đọc đoạn này");
    }
    long size() { return size; }

    synchronized int read(long pos, byte[] b, int off, int len) throws IOException {
        if (pos >= size) return -1;
        if (closed) throw new IOException("đã đóng");
        long n = pos / BS;
        byte[] k = cache.get(n);
        if (k == null) {
            try { k = fetch(n); } catch (IOException e) { drop(); if (closed) throw e; k = fetch(n); }
            cache.put(n, k);
        }
        int o = (int) (pos - n * BS), c = Math.min(len, k.length - o);
        System.arraycopy(k, o, b, off, c);
        return c;
    }

    private byte[] fetch(long n) throws IOException {
        long p = n * BS;
        if (res == null || at != p) {
            drop();
            res = CamFiles.open(net, host, "GET", path, p, size - 1);
            if (res.code != 206 && !(res.code == 200 && p == 0)) { int c = res.code; drop(); throw new IOException("cam trả mã " + c); }
            at = p;
        }
        byte[] b = new byte[(int) Math.min(BS, size - p)];
        for (int o = 0; o < b.length; ) { int c = res.in.read(b, o, b.length - o); if (c < 0) throw new IOException("cam ngắt giữa chừng"); o += c; }
        at = p + b.length;
        return b;
    }
    private void drop() { if (res != null) res.close(); res = null; at = -1; }
    void close() { closed = true; CamFiles.Res r = res; if (r != null) r.close(); }
}

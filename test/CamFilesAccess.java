package com.lamslab.launcher;
import java.io.*;
import java.util.*;

/** Test chọn/tải chứng cứ. Có tham số "net" → chạy với camera giả (fakecam.py) ở 127.0.0.1. */
public class CamFilesAccess {
    static int ok, fail;
    static void eq(String n, Object w, Object g) { if (String.valueOf(w).equals(String.valueOf(g))) { ok++; System.out.println("  OK " + n); } else { fail++; System.out.println("  SAI " + n + " muốn=" + w + " ra=" + g); } }
    static String names(List<CamFiles.Clip> l) { StringBuilder b = new StringBuilder(); for (CamFiles.Clip c : l) b.append(c.name.substring(11, 17)).append(c.rear() ? 'S' : 'T').append("Event".equals(c.kind) ? "!" : "").append(' '); return b.toString().trim(); }

    public static void run(String[] a) throws Exception {
        List<CamFiles.Clip> l = new ArrayList<CamFiles.Clip>(); Set<String> seen = new HashSet<String>();
        CamFiles.addNames("<a href=\"NO20261224-101000-000010F.MP4\">NO20261224-101000-000010F.MP4</a> NO20261224-100900-000009F.MP4 NO20261224-100800-000008F.MP4 NO20261224-100700-000007F.MP4 NO20261224-100600-000006F.MP4 rac.MP4 NO99-1.MP4", "Normal", "Front", l, seen);
        CamFiles.addNames("NO20261224-101000-000010B.MP4 NO20261224-100900-000009B.MP4 NO20261224-100600-000006B.MP4", "Normal", "Back", l, seen);
        CamFiles.addNames("EV20261224-100830-000011F.MP4 EV20261224-080000-000001F.MP4", "Event", "Front", l, seen);
        eq("đọc tên, bỏ trùng và tên lạ", 10, l.size());
        Collections.sort(l, CamFiles.NEWEST);
        eq("chọn 2 phút + đoạn vắt mốc + khẩn cấp", "101000T 101000S 100900T 100900S 100830T! 100800T 100700T 100600S", names(CamFiles.select(l, 2)));
        eq("đoạn mới nhất là đang quay", true, CamFiles.open_(l.get(0), CamFiles.newest(l)));
        eq("đoạn trước đó đã đóng", false, CamFiles.open_(l.get(2), CamFiles.newest(l)));
        eq("tên không có chữ cuối", 1, one("PH20210101-062950-000025.JPG NO20210101-062950-000025.MP4"));
        eq("cho đọc video", true, CamFiles.allowed("///mnt/sd/Normal/Back/NO20261224-101000-000010B.MP4"));
        for (String p : new String[]{"/etc/passwd", "/mnt/sd/../etc/passwd", "/mnt/sd/Normal/Front/../../x", "/mnt/sd/Normal/Front/a b.MP4", "/cgi-bin/delete.cgi"}) eq("chặn " + p, false, CamFiles.allowed(p));
        File f = File.createTempFile("mp4", ".mp4");
        box(f, "ftyp", "mdat"); eq("chưa có moov → chưa xem được", false, CamFiles.playable(f));
        box(f, "ftyp", "mdat", "moov"); eq("có moov → xem được", true, CamFiles.playable(f));
        eq("sha256", 64, CamFiles.sha256(f).length());
        if (a.length > 0) live(a[0]);
        System.out.println("CamFilesTest: " + ok + " OK, " + fail + " SAI");
        if (fail > 0) System.exit(1);
    }
    static int one(String s) { List<CamFiles.Clip> l = new ArrayList<CamFiles.Clip>(); CamFiles.addNames(s, "Normal", "Front", l, new HashSet<String>()); return l.size(); }
    static void box(File f, String... t) throws IOException { DataOutputStream o = new DataOutputStream(new FileOutputStream(f)); for (String x : t) { o.writeInt(16); o.writeBytes(x); o.writeLong(1); } o.close(); }

    static void live(String how) throws Exception {
        String h = "127.0.0.1";
        CamFiles.Listing l = CamFiles.list(CamTestAccess.NET, h);
        System.out.println("  " + l.how + " " + l.clips.size() + " | " + l.log);
        eq("liệt kê bằng " + how, how, l.how);
        List<CamFiles.Clip> w = CamFiles.select(l.clips, 3);
        int rear = 0; for (CamFiles.Clip c : w) if (c.rear()) rear++;
        eq("có cả trước và sau", true, rear > 0 && rear < w.size());
        final long[] top = {0};
        for (CamFiles.Clip c : w.subList(2, 4)) {
            File d = new File(System.getProperty("java.io.tmpdir"), "ev-" + how + "-" + c.name + c.side); d.delete();
            long n = CamFiles.download(CamTestAccess.NET, h, l, c, d, new CamFiles.Progress() { public void bytes(long x, long t) { top[0] = x; } public boolean alive() { return true; } });
            File src = new File(System.getProperty("cam.sd"), c.kind + "/" + c.side + "/" + c.name);
            eq("tải đủ " + c.side + " (" + n + " byte), đúng mã", CamFiles.sha256(src), CamFiles.sha256(d));
        }
    }
}

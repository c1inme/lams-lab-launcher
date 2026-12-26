package com.lamslab.launcher;
import java.util.*;
public class CamTripsAccess {
    static int ok, fail;
    static void eq(String n, Object w, Object g) { if (String.valueOf(w).equals(String.valueOf(g))) { ok++; System.out.println("  OK " + n); } else { fail++; System.out.println("  SAI " + n + " muốn=" + w + " ra=" + g); } }
    static String nm(long ms) { return new java.text.SimpleDateFormat("yyyyMMdd-HHmmss").format(new Date(ms)); }
    static String log(long t0, int n, long off, boolean names) {
        StringBuilder s = new StringBuilder("$V02\n");
        for (int i = 0; i < n; i++) s.append((t0 - off) / 1000 + i).append(",A,").append(16.0 + i * 0.0001).append(",108.2,9000,1111,1,2,3").append(names ? ",NO" + nm(t0 + i / 60 * 60000L) + "-000001F.MP44" : "").append(",0,0,0\n");
        return s.toString();
    }
    public static void run() throws Exception {
        long T = 1790900000000L, H = 3600000L;
        eq("lệch −8 h (theo tên video)", 8 * H, CamTrips.offsetMs(log(T, 200, 8 * H, true)));
        eq("lệch khác (không giả định 8 h)", -7 * H, CamTrips.offsetMs(log(T, 200, -7 * H, true)));
        eq("không có tên video → 8 h", 8 * H, CamTrips.offsetMs(log(T, 200, 8 * H, false)));
        String two = "4,108.2,0\n" + log(T, 200, 8 * H, true) + "123,V,0.000000,0.000000\n" + log(T + 20 * 60000, 100, 8 * H, true) + log(T + 60 * 60000, 5, 8 * H, true);
        List<CamTrips.Trip> l = CamTrips.parse(two);
        eq("tách 2 chuyến, bỏ chuyến quá ngắn", 2, l.size());
        eq("giờ bắt đầu đúng", T, l.get(0).start());
        eq("quãng đường", "2.2", String.format(Locale.US, "%.1f", l.get(0).km));
        eq("tốc độ cm/s → km/h", 40, Math.round(l.get(0).max));
        CamTrips.Trip r = CamTrips.fromCsv(l.get(0).csv());
        eq("lưu rồi đọc lại", l.get(0).fileName(), r.fileName());
        CamTrips.Info i = CamTrips.Info.of(r.fileName());
        eq("tóm tắt từ tên tệp", "2.21 40", String.format(Locale.US, "%.2f %d", i.km, i.max));
        CamTrips.Trip longer = CamTrips.parse(log(T, 400, 8 * H, true)).get(0);
        eq("cùng chuyến, đi thêm → gộp", "true 400", CamTrips.same(i, longer) + " " + CamTrips.merge(r, longer).pts.size());
        eq("khác chuyến", false, CamTrips.same(i, l.get(1)));
        eq("chạm bản đồ → đúng giây", T + 100000, r.nearest(16.0 + 0.01, 108.2001).t);
        List<CamFiles.Clip> c = new ArrayList<CamFiles.Clip>();
        for (int k : new int[]{0, 1, 2, 3, 7}) for (String s : new String[]{"Front", "Back"}) c.add(CamFiles.clip("Normal", s, "NO" + nm(T + k * 60000) + "-00000" + k + (s.equals("Front") ? "F" : "B") + ".MP4"));
        eq("video đúng lúc", T + 60000, CamTrips.clipAt(c, T + 100000, false).start);
        eq("cam sau", "Back", CamTrips.clipAt(c, T + 100000, true).side);
        eq("đoạn đã ghi đè → không lấy nhầm", null, CamTrips.clipAt(c, T + 5 * 60000, false));
        eq("đoạn kế", T + 120000, CamTrips.next(c, CamTrips.clipAt(c, T + 100000, false)).start);
        System.out.println("CamTripsTest: " + ok + " OK, " + fail + " SAI");
        if (fail > 0) System.exit(1);
    }
}

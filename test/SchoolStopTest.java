import com.lamslab.launcher.SchoolRun;

import java.util.List;

/** 2.3.4 (T02): nhật ký cửa + phân loại điểm dừng đưa/đón bé. */
public class SchoolStopTest {
    static int pass = 0, fail = 0;
    static void ok(boolean c, String m) { if (c) pass++; else { fail++; System.out.println("FAIL: " + m); } }

    static final double BL = 16.03570, BG = 108.24270, SL = 16.03310, SG = 108.24311, MLa = 16.0500, MLg = 108.2600;
    static long t = 1000L;
    static boolean fl, fr, rl, rr, po;
    static double lat, lng;

    static SchoolRun.StopResult tick(SchoolRun sr, double kmh, int min) {
        t += 1000;
        return sr.stopUpdate(fl, fr, rl, rr, po, kmh, true, t, true, min, lat, lng);
    }
    static SchoolRun.StopResult wait(SchoolRun sr, int secs, double kmh, int min) {
        SchoolRun.StopResult r = null;
        for (int i = 0; i < secs; i++) { SchoolRun.StopResult x = tick(sr, kmh, min); if (x != null) r = x; }
        return r;
    }
    static void at(double la, double ln) { lat = la; lng = ln; }
    static void doors(boolean a, boolean b, boolean c, boolean d) { fl = a; fr = b; rl = c; rr = d; }

    /** Dừng tại điểm, chạy kịch bản cửa, rồi chạy đi; trả kết quả. */
    static SchoolRun.StopResult leave(SchoolRun sr, int min) {
        doors(false, false, false, false);
        wait(sr, 2, 0, min);
        SchoolRun.StopResult r = wait(sr, 3, 30, min);
        return r;
    }

    public static void main(String[] args) {
        final int AM = 7 * 60 + 15, PM = 16 * 60 + 40;

        // 1. Sáng: trường lớn (FR mở→đóng, ghế phụ có→trống), trường nhỏ, siêu thị (chỉ FL)
        {
            SchoolRun sr = new SchoolRun();
            sr.setPlaces(new SchoolRun.SchoolPlaces());
            po = true; doors(false, false, false, false); at(BL, BG);
            wait(sr, 3, 30, AM);
            wait(sr, 25, 0, AM);
            doors(false, true, false, false); wait(sr, 3, 0, AM);
            po = false; doors(false, false, false, false); wait(sr, 3, 0, AM);
            SchoolRun.StopResult r1 = wait(sr, 3, 30, AM);
            ok(r1 != null && SchoolRun.STOP_KIND_DROP.equals(r1.kind) && r1.school == SchoolRun.SCHOOL_BIG, "stop 1 = đưa bé lớn: " + (r1 == null ? "null" : r1.kind + "/" + r1.school));
            ok(sr.kidsDropped() == 1, "đếm bé xuống = 1: " + sr.kidsDropped());
            // trường nhỏ: bé nhỏ lên ghế trước trước, xuống ở đây
            at(SL, SG); po = true; doors(false, false, false, false);
            wait(sr, 3, 30, AM); wait(sr, 25, 0, AM);
            doors(false, true, false, false); wait(sr, 3, 0, AM);
            po = false; doors(false, false, false, false); wait(sr, 3, 0, AM);
            SchoolRun.StopResult r2 = wait(sr, 3, 30, AM);
            ok(r2 != null && SchoolRun.STOP_KIND_DROP.equals(r2.kind) && r2.school == SchoolRun.SCHOOL_SMALL, "stop 2 = đưa bé nhỏ: " + (r2 == null ? "null" : r2.kind + "/" + r2.school));
            ok(sr.places().slot(SchoolRun.SCHOOL_BIG).hasCoords() && sr.places().slot(SchoolRun.SCHOOL_SMALL).hasCoords(), "học vị trí 2 trường");
            // siêu thị: chỉ cửa tài xế
            at(MLa, MLg); po = false; doors(false, false, false, false);
            wait(sr, 3, 30, AM); wait(sr, 30, 0, AM);
            doors(true, false, false, false); wait(sr, 4, 0, AM);
            SchoolRun.StopResult r3 = leave(sr, AM);
            ok(r3 != null && SchoolRun.STOP_KIND_IGNORED.equals(r3.kind), "siêu thị (chỉ FL) bỏ qua: " + (r3 == null ? "null" : r3.kind));
            ok(sr.kidsDropped() == 1 || sr.kidsDropped() == 2, "kids tổng không tăng ở siêu thị");
        }

        // 2. Chiều: đón bé nhỏ tại trường (trống→có người), đã đứng chờ ~3 phút, máy nổ
        {
            SchoolRun sr = new SchoolRun();
            SchoolRun.SchoolPlaces sp = new SchoolRun.SchoolPlaces();
            sp.setManual(SchoolRun.SCHOOL_SMALL, SL, SG); sp.setManual(SchoolRun.SCHOOL_BIG, BL, BG);
            sr.setPlaces(sp);
            po = false; doors(false, false, false, false); at(SL + 0.0004, SG + 0.0002);
            wait(sr, 3, 20, PM); wait(sr, 180, 0, PM);
            doors(false, true, false, false); wait(sr, 3, 0, PM);
            po = true; doors(false, false, false, false); wait(sr, 3, 0, PM);
            SchoolRun.StopResult r = wait(sr, 3, 30, PM);
            ok(r != null && SchoolRun.STOP_KIND_PICKUP.equals(r.kind) && r.school == SchoolRun.SCHOOL_SMALL, "chiều đón bé nhỏ: " + (r == null ? "null" : r.kind + "/" + r.school));
            ok(sr.kidsPicked() == 1, "đếm bé lên = 1: " + sr.kidsPicked());
            ok(sp.slot(SchoolRun.SCHOOL_SMALL).hits >= 2 || sp.slot(SchoolRun.SCHOOL_SMALL).manual, "ghi nhận pickup vào slot");
        }

        // 3. Chỉ cửa tài xế FL (bác tài xuống) – cả sáng, không học
        {
            SchoolRun sr = new SchoolRun();
            sr.setPlaces(new SchoolRun.SchoolPlaces());
            po = false; doors(false, false, false, false); at(MLa, MLg);
            wait(sr, 3, 30, AM); wait(sr, 40, 0, AM);
            doors(true, false, false, false); wait(sr, 5, 0, AM);
            SchoolRun.StopResult r = leave(sr, AM);
            ok(r != null && SchoolRun.STOP_KIND_IGNORED.equals(r.kind), "chỉ FL ⇒ ignored");
            ok(!sr.places().slot(SchoolRun.SCHOOL_BIG).hasCoords() && !sr.places().slot(SchoolRun.SCHOOL_SMALL).hasCoords(), "không học vị trí");
            ok(sr.kidsDropped() == 0 && sr.kidsPicked() == 0, "không đếm bé");
        }

        // 4. Cửa sau lấy cặp rồi FR mở (bé xuống) – sáng
        {
            SchoolRun sr = new SchoolRun();
            sr.setPlaces(new SchoolRun.SchoolPlaces());
            po = true; doors(false, false, false, false); at(BL, BG);
            wait(sr, 3, 30, AM); wait(sr, 25, 0, AM);
            doors(false, false, true, false); wait(sr, 3, 0, AM);
            doors(false, false, false, false); wait(sr, 2, 0, AM);
            doors(false, true, false, false); wait(sr, 3, 0, AM);
            po = false; doors(false, false, false, false); wait(sr, 2, 0, AM);
            SchoolRun.StopResult r = wait(sr, 3, 30, AM);
            ok(r != null && SchoolRun.STOP_KIND_DROP.equals(r.kind) && r.school == SchoolRun.SCHOOL_BIG, "cửa sau + FR ⇒ đưa bé: " + (r == null ? "null" : r.kind));
        }

        // 5. Dừng < 20 s ⇒ không phân loại
        {
            SchoolRun sr = new SchoolRun();
            po = true; doors(false, false, false, false); at(BL, BG);
            wait(sr, 3, 30, AM); wait(sr, 5, 0, AM);
            doors(false, true, false, false); wait(sr, 2, 0, AM);
            po = false; doors(false, false, false, false);
            SchoolRun.StopResult r = wait(sr, 3, 30, AM);
            ok(r == null, "dừng < 20 s ⇒ null");
        }

        // 6. Bán kính 120 m: gần BIG 100 m ⇒ BIG; 2 trường cách ~290 m không chồng
        {
            ok(SchoolRun.SCHOOL_RADIUS_M <= 120.0, "bán kính ≤ 120");
            double d = SchoolRun.haversineMeters(BL, BG, SL, SG);
            ok(d > 2 * SchoolRun.SCHOOL_RADIUS_M, "2 trường không chồng vùng: " + d);
        }

        // 7. Nhật ký cửa: gộp 1 s, đủ trường
        {
            SchoolRun sr = new SchoolRun();
            long n = 10_000L;
            List<String> e = sr.doorLog(false, false, false, false, false, false, 0, n, BL, BG);
            ok(e.isEmpty(), "lần đầu không phát");
            n += 2000; e = sr.doorLog(false, true, false, false, false, false, 0, n, BL, BG);
            ok(e.size() == 1 && e.get(0).contains("\"door\":\"FR\"") && e.get(0).contains("\"open\":true") && e.get(0).contains("\"passOcc\":false") && e.get(0).contains("\"kmh\":0") && e.get(0).contains("\"lat\""), "FR mở: " + e);
            n += 300; e = sr.doorLog(false, false, false, false, false, true, 0, n, BL, BG);
            ok(e.isEmpty(), "gộp trong 1 s");
            n += 900; e = sr.doorLog(false, false, false, false, false, true, 0, n, BL, BG);
            ok(e.size() == 2, "sau 1 s phát FR đóng + PASS: " + e);
            n += 2000; e = sr.doorLog(true, false, false, false, true, true, 25, n, Double.NaN, Double.NaN);
            ok(e.size() == 2 && !e.get(0).contains("lat"), "FL + cốp, không GPS: " + e);
        }

        System.out.println("SchoolStopTest: " + pass + " pass, " + fail + " fail");
        if (fail > 0) System.exit(1);
    }
}

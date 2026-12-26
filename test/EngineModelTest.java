import com.lamslab.launcher.EngineModel;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

public class EngineModelTest {
    static int pass, fail;

    static void ok(String name, boolean cond) {
        if (cond) pass++;
        else {
            fail++;
            System.out.println("FAIL " + name);
        }
    }

    static void eq(String name, Object got, Object exp) {
        boolean same = (exp == null) ? (got == null) : exp.equals(got);
        if (same) pass++;
        else {
            fail++;
            System.out.println("FAIL " + name + ": got=" + got + " exp=" + exp);
        }
    }

    static void near(String name, double got, double exp, double eps) {
        if (!Double.isNaN(got) && Math.abs(got - exp) <= eps) pass++;
        else {
            fail++;
            System.out.println("FAIL " + name + ": got=" + got + " exp=" + exp);
        }
    }

    public static void main(String[] args) {
        // ========== 1. Thứ tự nổ 1-3-4-2 trên chu kỳ 720° ==========
        {
            EngineModel m = new EngineModel();
            m.update(new EngineModel.Sample(1500, 35, 50, 88), 0L);
            List<Integer> observedOrder = new ArrayList<Integer>();
            int lastFired = 0;
            // Tại 1500 rpm: visualRps = 1500/60/25 = 1.0 rev/s = 360 deg/s -> 2.0s cho 1 chu kỳ 720°
            for (int step = 0; step < 200; step++) {
                int f = m.getFiringCylinder();
                if (f != 0 && f != lastFired) {
                    observedOrder.add(f);
                    lastFired = f;
                }
                m.advance(0.01); // bước 10ms = 3.6°
            }
            eq("thứ tự nổ chuẩn 1-3-4-2", observedOrder, Arrays.asList(1, 3, 4, 2));

            // Kiểm tra góc nổ chính xác từng xi lanh
            m.setCycleDeg(0.0);
            eq("0° -> XL1 nổ", m.getFiringCylinder(), 1);
            ok("0° -> spark XL1 > 0.9", m.getSparkIntensity(0) > 0.9f);
            eq("0° -> XL1 TDC (1.0)", Math.round(m.getPistonNormalized(0) * 1000) / 1000.0, 1.0);
            eq("0° -> XL4 TDC (1.0)", Math.round(m.getPistonNormalized(3) * 1000) / 1000.0, 1.0);
            eq("0° -> XL2 BDC (0.0)", Math.round(m.getPistonNormalized(1) * 1000) / 1000.0, 0.0);
            eq("0° -> XL3 BDC (0.0)", Math.round(m.getPistonNormalized(2) * 1000) / 1000.0, 0.0);

            m.setCycleDeg(180.0);
            eq("180° -> XL3 nổ", m.getFiringCylinder(), 3);
            eq("180° -> XL3 TDC (1.0)", Math.round(m.getPistonNormalized(2) * 1000) / 1000.0, 1.0);
            eq("180° -> XL2 TDC (1.0)", Math.round(m.getPistonNormalized(1) * 1000) / 1000.0, 1.0);
            eq("180° -> XL1 BDC (0.0)", Math.round(m.getPistonNormalized(0) * 1000) / 1000.0, 0.0);

            m.setCycleDeg(360.0);
            eq("360° -> XL4 nổ", m.getFiringCylinder(), 4);

            m.setCycleDeg(540.0);
            eq("540° -> XL2 nổ", m.getFiringCylinder(), 2);
        }

        // ========== 2. Pha trục khuỷu theo RPM + giảm tốc hiển thị + rpm 0 đứng yên ==========
        {
            EngineModel m = new EngineModel();

            // rpm = 0 -> đứng yên hoàn toàn
            m.update(new EngineModel.Sample(0, 0, 100, 85), 0L);
            m.setCycleDeg(45.0);
            m.advance(2.5);
            near("rpm=0 -> pha đứng yên", m.getCycleDeg(), 45.0, 1e-6);
            near("rpm=0 -> visualRps=0", m.getVisualRps(), 0.0, 1e-9);
            eq("rpm=0 -> không đánh lửa", m.getFiringCylinder(), 0);
            ok("rpm=0 -> sparkIntensity=0", m.getSparkIntensity(0) == 0f);

            // rpm = NaN -> đứng yên
            m.update(new EngineModel.Sample(Double.NaN, Double.NaN, Double.NaN, Double.NaN), 100L);
            m.advance(1.0);
            near("rpm=NaN -> pha đứng yên", m.getCycleDeg(), 45.0, 1e-6);

            // rpm = 750 -> visualRps = 750/60/25 = 0.5 rev/s -> 180 deg/s
            m.update(new EngineModel.Sample(750, 20, 35, 88), 200L);
            m.setCycleDeg(0.0);
            near("rpm=750 -> visualRps=0.5", m.getVisualRps(), 0.5, 1e-6);
            m.advance(1.0);
            near("rpm=750 sau 1s -> 180°", m.getCycleDeg(), 180.0, 1e-6);

            // rpm = 3000 -> visualRps = 2.0 rev/s -> nhanh hơn 750 đúng 4 lần
            m.update(new EngineModel.Sample(3000, 55, 70, 90), 300L);
            m.setCycleDeg(0.0);
            near("rpm=3000 -> visualRps=2.0", m.getVisualRps(), 2.0, 1e-6);
            m.advance(0.25); // 0.5 rev = 180°
            near("rpm=3000 sau 0.25s -> 180°", m.getCycleDeg(), 180.0, 1e-6);

            // rpm = 6500 -> chạm trần MAX_VISUAL_RPS = 3.0 rev/s (1080 deg/s)
            m.update(new EngineModel.Sample(6500, 95, 98, 95), 400L);
            near("rpm=6500 -> trần MAX_VISUAL_RPS=3.0", m.getVisualRps(), EngineModel.MAX_VISUAL_RPS, 1e-6);
            m.setCycleDeg(0.0);
            m.advance(0.5); // 1.5 rev = 540°
            near("rpm=6500 sau 0.5s -> 540°", m.getCycleDeg(), 540.0, 1e-6);
        }

        // ========== 3. NaN -> noMisfireData ==========
        {
            EngineModel m = new EngineModel();
            ok("mới khởi tạo -> isNoMisfireData=true", m.isNoMisfireData());

            EngineModel.Sample sNaN = new EngineModel.Sample(850, 22, 34, 88);
            // mặc định misfireCur là {NaN, NaN, NaN, NaN}
            m.update(sNaN, 1000L);
            ok("misfire toàn NaN -> isNoMisfireData=true", m.isNoMisfireData());
            ok("misfire toàn NaN -> không có highlight", !m.hasActiveMisfireHighlight(1000L));
            eq("misfire toàn NaN -> tổng phiên = 0", m.getTotalSessionMisfires(), 0);

            // Khi có dữ liệu thật -> isNoMisfireData=false
            EngineModel.Sample sOk = new EngineModel.Sample(850, 22, 34, 88).setMisfires(0, 0, 0, 0);
            m.update(sOk, 2000L);
            ok("misfire hợp lệ -> isNoMisfireData=false", !m.isNoMisfireData());

            // Nếu sau đó chỉ nhận toàn NaN -> quay về isNoMisfireData=true
            m.update(sNaN, 3000L);
            ok("misfire đổi về toàn NaN -> isNoMisfireData=true", m.isNoMisfireData());
        }

        // ========== 4. Phát hiện bỏ máy khi bộ đếm tăng + giữ highlight 5 giây + tổng phiên ==========
        {
            EngineModel m = new EngineModel();
            // Mốc đầu tiên có sẵn bộ đếm 2 ở XL1 -> là mốc nền, không báo bỏ máy mới
            m.update(new EngineModel.Sample(1200, 30, 45, 89).setMisfires(2, 0, 0, 0), 1000L);
            ok("mẫu nền -> chưa highlight XL1", !m.isMisfiring(0, 1000L));
            eq("mẫu nền -> tổng phiên XL1 = 0", m.getSessionMisfires(0), 0);

            // Bộ đếm XL3 tăng 0 -> 1 tại t = 2000ms
            m.update(new EngineModel.Sample(1200, 30, 45, 89).setMisfires(2, 0, 1, 0), 2000L);
            ok("XL3 tăng 0->1 -> đang bỏ máy tại t=2000", m.isMisfiring(2, 2000L));
            ok("XL1 không tăng -> không bỏ máy", !m.isMisfiring(0, 2000L));
            eq("XL3 tổng phiên = 1", m.getSessionMisfires(2), 1);

            // Giữ highlight trọn 5 giây: t = 6999 vẫn sáng, t = 7000 tắt
            ok("XL3 vẫn highlight tại +4999ms (6999)", m.isMisfiring(2, 6999L));
            ok("XL3 hết highlight tại +5000ms (7000)", !m.isMisfiring(2, 7000L));
            eq("sau hết highlight vẫn giữ tổng phiên = 1", m.getSessionMisfires(2), 1);

            // Bộ đếm giữ nguyên (1 -> 1) -> không bật lại highlight, không tăng tổng
            m.update(new EngineModel.Sample(1200, 30, 45, 89).setMisfires(2, 0, 1, 0), 7500L);
            ok("XL3 giữ nguyên 1->1 -> không highlight", !m.isMisfiring(2, 7500L));
            eq("XL3 giữ nguyên -> tổng phiên vẫn = 1", m.getSessionMisfires(2), 1);

            // Bộ đếm tăng vọt +3 (1 -> 4) tại t = 8000ms
            m.update(new EngineModel.Sample(1200, 30, 45, 89).setMisfires(2, 0, 4, 0), 8000L);
            ok("XL3 tăng 1->4 -> highlight bật lại", m.isMisfiring(2, 8000L));
            ok("XL3 giữ đến t=12999", m.isMisfiring(2, 12999L));
            ok("XL3 tắt tại t=13000", !m.isMisfiring(2, 13000L));
            eq("XL3 cộng dồn 1+3 = 4", m.getSessionMisfires(2), 4);

            // ECU reset bộ đếm về 0 (4 -> 0) -> không báo bỏ máy giả
            m.update(new EngineModel.Sample(1200, 30, 45, 89).setMisfires(0, 0, 0, 0), 14000L);
            ok("bộ đếm reset 4->0 -> không highlight", !m.isMisfiring(2, 14000L));
            eq("bộ đếm reset -> tổng phiên vẫn giữ 4", m.getSessionMisfires(2), 4);

            // Tăng lại từ 0 -> 1 sau reset -> phát hiện tiếp và cộng lên 5
            m.update(new EngineModel.Sample(1200, 30, 45, 89).setMisfires(0, 0, 1, 0), 15000L);
            ok("sau reset tăng 0->1 -> highlight", m.isMisfiring(2, 15000L));
            eq("sau reset tăng 0->1 -> tổng phiên = 5", m.getSessionMisfires(2), 5);
        }

        // ========== 5. Chế độ demo (800–3000 rpm + bỏ máy giả ở xi lanh 3) ==========
        {
            EngineModel m = new EngineModel();
            m.setDemoMode(true, 0L);
            ok("demo bật -> isDemoMode=true", m.isDemoMode());
            ok("demo bật -> có dữ liệu bỏ máy", !m.isNoMisfireData());

            double minRpm = Double.MAX_VALUE, maxRpm = -1.0;
            boolean sawCyl3Misfire = false;
            boolean otherCylMisfired = false;
            for (long t = 0L; t <= 10000L; t += 100L) {
                m.step(t);
                double r = m.getRpm();
                if (r < minRpm) minRpm = r;
                if (r > maxRpm) maxRpm = r;
                if (m.isMisfiring(2, t)) sawCyl3Misfire = true;
                if (m.isMisfiring(0, t) || m.isMisfiring(1, t) || m.isMisfiring(3, t)) {
                    otherCylMisfired = true;
                }
            }
            near("demo minRpm = 800", minRpm, 800.0, 5.0);
            near("demo maxRpm = 3000", maxRpm, 3000.0, 5.0);
            ok("demo có bỏ máy giả ở XL3", sawCyl3Misfire);
            ok("demo không bỏ máy giả ở XL1/2/4", !otherCylMisfired);
            ok("demo có tổng bỏ máy XL3 >= 2 sau 10s", m.getSessionMisfires(2) >= 2);
            ok("demo có thời gian phun > 0", m.getInjDur(0) > 1.0);
            ok("demo có góc trễ kích nổ XL3 < 0", m.getKnockRetard(2) < 0.0);

            // Tắt demo -> xoá dữ liệu mô phỏng, không làm bẩn phiên thật
            m.setDemoMode(false, 11000L);
            ok("tắt demo -> isDemoMode=false", !m.isDemoMode());
            ok("tắt demo -> quay lại noMisfireData=true", m.isNoMisfireData());
            eq("tắt demo -> tổng bỏ máy = 0", m.getTotalSessionMisfires(), 0);
        }

        System.out.println("EngineModelTest: " + pass + " pass, " + fail + " fail");
        if (fail > 0) System.exit(1);
    }
}

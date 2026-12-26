import com.lamslab.launcher.SignalHold;

public class SignalHoldTest {
    static int pass, fail;

    static void ok(String name, boolean cond) {
        if (cond) pass++;
        else {
            fail++;
            System.out.println("FAIL " + name);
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
        // 1. Mẫu đầu tiên
        {
            SignalHold h = new SignalHold(3, 1.0, 60_000L);
            ok("chua co gia tri -> shown NaN", Double.isNaN(h.shown(1000)));
            ok("NaN dau tien -> van NaN", Double.isNaN(h.push(Double.NaN, 1000)));
            near("mau hop le dau tien nhan ngay", h.push(90.0, 2000), 90.0, 1e-9);
            near("shown tra gia tri vua nhan", h.shown(2500), 90.0, 1e-9);
        }

        // 2. 3 liên tiếp cùng phía mới đổi (tăng và giảm) + nhỏ hơn minStep không đổi
        {
            SignalHold h = new SignalHold(3, 1.0, 60_000L);
            h.push(90.0, 0);
            near("lech < minStep khong doi", h.push(90.5, 1000), 90.0, 1e-9);
            near("lech < minStep lan 2", h.push(90.9, 2000), 90.0, 1e-9);
            near("lech < minStep lan 3 van giu", h.push(90.8, 3000), 90.0, 1e-9);

            near("tang lan 1 chua doi", h.push(91.0, 4000), 90.0, 1e-9);
            near("tang lan 2 chua doi", h.push(91.0, 5000), 90.0, 1e-9);
            near("tang lan 3 doi", h.push(91.0, 6000), 91.0, 1e-9);

            near("giam lan 1 chua doi", h.push(90.0, 7000), 91.0, 1e-9);
            near("giam lan 2 chua doi", h.push(90.0, 8000), 91.0, 1e-9);
            near("giam lan 3 doi", h.push(90.0, 9000), 90.0, 1e-9);
        }

        // 3. Nhiễu lẻ (spike đơn hoặc 2 mẫu rồi quay về -> đếm lại)
        {
            SignalHold h = new SignalHold(3, 1.0, 60_000L);
            h.push(88.0, 0);
            near("nhieu le 1", h.push(95.0, 1000), 88.0, 1e-9);
            near("nhieu le 2", h.push(95.0, 2000), 88.0, 1e-9);
            near("quay ve gia tri cu -> reset dem", h.push(88.0, 3000), 88.0, 1e-9);
            near("tang lai lan 1 chua doi", h.push(95.0, 4000), 88.0, 1e-9);
            near("tang lai lan 2 chua doi", h.push(95.0, 5000), 88.0, 1e-9);
            near("tang lai lan 3 moi doi", h.push(95.0, 6000), 95.0, 1e-9);
        }

        // 4. Đổi chiều đếm lại
        {
            SignalHold h = new SignalHold(3, 1.0, 60_000L);
            h.push(90.0, 0);
            near("tang 1", h.push(92.0, 1000), 90.0, 1e-9);
            near("tang 2", h.push(92.0, 2000), 90.0, 1e-9);
            near("dao chieu giam 1 -> dem lai", h.push(88.0, 3000), 90.0, 1e-9);
            near("quay lai tang 1 (khong cong don)", h.push(92.0, 4000), 90.0, 1e-9);
            near("tang 2", h.push(92.0, 5000), 90.0, 1e-9);
            near("tang 3 -> doi", h.push(92.0, 6000), 92.0, 1e-9);

            // Đổi chiều sang giảm 3 lần liên tiếp từ mẫu đảo chiều đầu tiên
            near("tang 1 sau 92", h.push(94.0, 7000), 92.0, 1e-9);
            near("dao chieu giam 1", h.push(90.0, 8000), 92.0, 1e-9);
            near("giam 2", h.push(90.0, 9000), 92.0, 1e-9);
            near("giam 3 -> doi 90", h.push(90.0, 10000), 90.0, 1e-9);
        }

        // 5. NaN giữ tới holdMs & 6. Quá hạn trả NaN, sau quá hạn nhận mẫu mới ngay
        {
            SignalHold h = new SignalHold(3, 1.0, 60_000L);
            h.push(85.0, 10_000L);
            near("NaN giu gia tri cu", h.push(Double.NaN, 30_000L), 85.0, 1e-9);
            near("Infinity giu gia tri cu", h.push(Double.POSITIVE_INFINITY, 50_000L), 85.0, 1e-9);
            near("dung moc holdMs van giu", h.shown(70_000L), 85.0, 1e-9);
            ok("qua holdMs -> push NaN tra NaN", Double.isNaN(h.push(Double.NaN, 70_001L)));
            ok("qua holdMs -> shown tra NaN", Double.isNaN(h.shown(70_001L)));
            near("sau qua han co mau moi -> nhan ngay", h.push(42.0, 75_000L), 42.0, 1e-9);
        }

        // 7. Trung vị của confirmN mẫu (lẻ & chẵn)
        {
            SignalHold h = new SignalHold(3, 1.0, 60_000L);
            h.push(90.0, 0);
            h.push(92.0, 1000);
            h.push(98.0, 2000);
            near("trung vi [92, 98, 94] = 94", h.push(94.0, 3000), 94.0, 1e-9);

            SignalHold hEven = new SignalHold(4, 1.0, 60_000L);
            hEven.push(50.0, 0);
            hEven.push(52.0, 1000);
            hEven.push(60.0, 2000);
            hEven.push(56.0, 3000);
            near("trung vi chan [52, 60, 56, 54] = 55", hEven.push(54.0, 4000), 55.0, 1e-9);
        }

        // 8. Thông số nhanh (confirmN=1, minStep=0, holdMs=10s) & bước 0.1 (điện áp)
        {
            SignalHold fast = new SignalHold(1, 0.0, 10_000L);
            near("fast dau tien", fast.push(800.0, 0), 800.0, 1e-9);
            near("fast doi ngay", fast.push(1250.0, 500), 1250.0, 1e-9);
            near("fast NaN giu 10s", fast.push(Double.NaN, 10_500), 1250.0, 1e-9);
            ok("fast qua 10s -> NaN", Double.isNaN(fast.shown(10_501)));

            SignalHold volt = new SignalHold(3, 0.1, 60_000L);
            volt.push(12.6, 0);
            volt.push(12.7, 1000);
            volt.push(12.7, 2000);
            near("dien ap 12.6 -> 12.7 (buoc 0.1)", volt.push(12.7, 3000), 12.7, 1e-9);
        }

        System.out.println("SignalHoldTest: " + pass + " passed, " + fail + " failed");
        if (fail > 0) System.exit(1);
    }
}

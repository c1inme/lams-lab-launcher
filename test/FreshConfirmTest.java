import com.lamslab.launcher.FreshConfirm;

public class FreshConfirmTest {
    static int pass, fail;
    static void ok(String name, boolean cond) { if (cond) pass++; else { fail++; System.out.println("FAIL " + name); } }

    /** Giả lập 1 mẫu: giá trị + mốc ts; chỉ công nhận nếu ts > mốc yêu cầu. */
    static final class Sim implements FreshConfirm.Probe {
        double val = Double.NaN; long ts = 0; final double thr;
        Sim(double thr) { this.thr = thr; }
        public Boolean sample(long sinceWall, long sinceElapsed) {
            if (Double.isNaN(val) || ts <= sinceWall) return null;
            return Math.abs(val) > thr;
        }
    }

    public static void main(String[] a) {
        // 1. Giá trị cũ (ts <= mốc yêu cầu) bị bỏ, không báo, chưa hết hạn -> còn PENDING
        { Sim s = new Sim(30); s.val = 45; s.ts = 900;
          FreshConfirm f = new FreshConfirm(1000, 5000, 5000, s);
          ok("cu bi bo -> pending", f.poll(6000) == FreshConfirm.PENDING); }
        // 2. Cũ mãi, quá hạn -> TIMEOUT (không báo)
        { Sim s = new Sim(30); s.val = 45; s.ts = 900;
          FreshConfirm f = new FreshConfirm(1000, 5000, 5000, s);
          ok("qua han -> timeout", f.poll(10000) == FreshConfirm.TIMEOUT);
          ok("timeout giu nguyen", f.poll(10100) == FreshConfirm.TIMEOUT); }
        // 3. Mới và vẫn sai (|45| > 30) -> CONFIRMED (báo)
        { Sim s = new Sim(30);
          FreshConfirm f = new FreshConfirm(1000, 5000, 5000, s);
          ok("chua co mau -> pending", f.poll(5500) == FreshConfirm.PENDING);
          s.val = -45; s.ts = 1200;
          ok("moi van sai -> confirmed", f.poll(5800) == FreshConfirm.CONFIRMED); }
        // 4. Mới và đúng (|5| <= 30) -> REJECTED (không báo)
        { Sim s = new Sim(30); s.val = 5; s.ts = 1500;
          FreshConfirm f = new FreshConfirm(1000, 5000, 5000, s);
          ok("moi dung -> rejected", f.poll(5600) == FreshConfirm.REJECTED);
          s.val = 90; s.ts = 1800;
          ok("rejected khong doi lai", f.poll(5900) == FreshConfirm.REJECTED); }
        // 5. Mẫu đến đúng hạn chót vẫn được xét trước timeout
        { Sim s = new Sim(30); s.val = 60; s.ts = 1100;
          FreshConfirm f = new FreshConfirm(1000, 5000, 5000, s);
          ok("mau den luc het han -> confirmed", f.poll(10000) == FreshConfirm.CONFIRMED); }
        // 6. Phanh tay (cờ 0/1): cũ=1 bị bỏ, mới=0 -> rejected
        { Sim s = new Sim(0.5); s.val = 1; s.ts = 500;
          FreshConfirm f = new FreshConfirm(1000, 0, 5000, s);
          ok("phanh tay cu bi bo", f.poll(1000) == FreshConfirm.PENDING);
          s.val = 0; s.ts = 1300;
          ok("phanh tay moi=0 -> rejected", f.poll(2000) == FreshConfirm.REJECTED); }
        System.out.println("FreshConfirmTest pass=" + pass + " fail=" + fail);
        if (fail > 0) System.exit(1);
    }
}

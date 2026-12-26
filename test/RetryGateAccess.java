package com.lamslab.launcher;
public class RetryGateAccess {
    static int ok, fail;
    static void eq(String n, Object w, Object g) { if (String.valueOf(w).equals(String.valueOf(g))) { ok++; System.out.println("  OK " + n); } else { fail++; System.out.println("  SAI " + n + " muốn=" + w + " ra=" + g); } }
    public static void run() {
        RetryGate g = new RetryGate();
        g.fail(0); eq("hỏng lần đầu lúc mới nối → hỏi lại ngay", "true false", g.ready(1) + " " + g.lost());
        g.fail(1000); g.fail(2000); eq("3 lần → báo mất, nghỉ 2 s", "true false true", g.lost() + " " + g.ready(3000) + " " + g.ready(4000));
        long t = 4000, max = 0; for (int i = 0; i < 10; i++) { g.fail(t); long a = t; while (!g.ready(t)) t += 500; max = Math.max(max, t - a); }
        eq("không bao giờ nghỉ quá 15 s", 15000, max);
        g.ok(); eq("xe trả lời lại → như mới", "false true", g.lost() + " " + g.ready(t));
        g.reset(); t = 0; for (int i = 0; i < 40; i++) g.fail(t); eq("xe không có hộp này → giãn 60 s", "false true", g.ready(59000) + " " + g.ready(60000));
        System.out.println("RetryGateTest: " + ok + " OK, " + fail + " SAI"); if (fail > 0) System.exit(1);
    }
}

import com.lamslab.launcher.CanListen;

public class CanListenTest {
    static int pass, fail;
    static void ok(String n, boolean c) { if (c) pass++; else { fail++; System.out.println("FAIL " + n); } }

    public static void main(String[] a) {
        CanListen c = new CanListen(1000);
        ok("11bit", c.feed("1E5 00 11 22 33 44 55 66 77", 1000));
        ok("lặp", c.feed("1E5 00 11 22 33 44 55 66 77", 1100));
        ok("đổi", c.feed("1E5 01 11 22 33 44 55 66 77", 1500));
        ok("ats0", c.feed("5440102", 1600));
        ok("29bit", c.feed("18 DA F1 10 02 01 00", 1700));
        ok("bf", !c.feed("BUFFER FULL", 1800));
        ok("rác", !c.feed("SEARCHING...", 1800));
        ok("rác2", !c.feed("ZZZ 00", 1800));
        ok("quá 8 byte", !c.feed("123 00 00 00 00 00 00 00 00 00", 1800));
        ok("frames 5", c.frames() == 5);
        ok("ids 3", c.idCount() == 3);
        ok("bf 1", c.bufferFull() == 1);
        String j = c.toJson(3000);
        ok("json dur", j.startsWith("{\"dur\":2000,"));
        ok("json 1E5 n3 2 chg", j.contains("{\"id\":\"1E5\",\"n\":3,\"chg\":[[0,\"00 11 22 33 44 55 66 77\"],[500,\"01 11 22 33 44 55 66 77\"]]}"));
        ok("json ats0", j.contains("{\"id\":\"544\",\"n\":1,\"chg\":[[600,\"01 02\"]]}"));
        ok("json 29", j.contains("\"id\":\"18DAF110\""));
        CanListen m = new CanListen(0);
        for (int i = 0; i < 20; i++) m.feed("100 " + String.format("%02X", i), i);
        ok("lost", m.toJson(20).contains("\"lost\":8"));
        for (int i = 0; i < CanListen.MAX_IDS + 5; i++) m.feed(String.format("%03X 00", 0x200 + i), 30);
        ok("cap ids", m.idCount() == CanListen.MAX_IDS);
        System.out.println("CanListenTest " + (fail == 0 ? "OK" : "FAILED") + " (" + pass + " pass, " + fail + " fail)");
        if (fail > 0) System.exit(1);
    }
}

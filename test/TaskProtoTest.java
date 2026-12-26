import com.lamslab.launcher.TaskProto;

public class TaskProtoTest {
    static int fail = 0;
    static void ok(String name, boolean c) { System.out.println((c ? "PASS " : "FAIL ") + name); if (!c) fail++; }

    public static void main(String[] a) {
        // validate pkg
        ok("pkg hợp lệ maps", TaskProto.validPkg("com.google.android.apps.maps"));
        ok("pkg hợp lệ waze", TaskProto.validPkg("com.waze"));
        ok("pkg có dấu cách bị từ chối", !TaskProto.validPkg("com.a b"));
        ok("pkg có ; bị từ chối", !TaskProto.validPkg("com.a;reboot"));
        ok("pkg có $() bị từ chối", !TaskProto.validPkg("com.$(id).x"));
        ok("pkg một đoạn bị từ chối", !TaskProto.validPkg("maps"));
        ok("pkg rỗng/null bị từ chối", !TaskProto.validPkg("") && !TaskProto.validPkg(null));
        // display, key
        ok("display 0 bị từ chối", !TaskProto.validDisplay(0));
        ok("display âm bị từ chối", !TaskProto.validDisplay(-3));
        ok("display 7 hợp lệ", TaskProto.validDisplay(7));
        ok("chỉ phím 4 và F", TaskProto.validKey(4) && TaskProto.validKey(34) && !TaskProto.validKey(26) && !TaskProto.validKey(3));
        ok("START d=0 lỗi", TaskProto.parse("START 0 com.a.b").error != null);
        ok("KEY d=0 lỗi", TaskProto.parse("KEY 0 4").error != null);
        ok("KEY 26 (nguồn) lỗi", TaskProto.parse("KEY 5 26").error != null);
        ok("TOUCH d=0 lỗi", TaskProto.parse("TOUCH 0 0 1 1 1 0 10 10").error != null);
        // encode/decode
        TaskProto.Cmd c = TaskProto.parse(TaskProto.encStart(9, "com.google.android.youtube"));
        ok("START round-trip", c.error == null && c.type == TaskProto.T_START && c.display == 9 && "com.google.android.youtube".equals(c.pkg));
        c = TaskProto.parse(TaskProto.encKey(3, 4));
        ok("KEY round-trip", c.error == null && c.type == TaskProto.T_KEY && c.display == 3 && c.code == 4);
        c = TaskProto.parse(TaskProto.encPing());
        ok("PING", c.error == null && c.type == TaskProto.T_PING);
        c = TaskProto.parse(TaskProto.encTouch(4, 2, 1000L, 1016L, 1, new int[]{0}, new float[]{120.5f}, new float[]{300f}));
        ok("TOUCH 1 ngón", c.error == null && c.n == 1 && c.ids[0] == 0 && Math.abs(c.xs[0] - 120.5f) < 0.01 && Math.abs(c.ys[0] - 300f) < 0.01
                && c.downTime == 1000L && c.eventTime == 1016L && c.action == 2);
        c = TaskProto.parse(TaskProto.encTouch(4, 5 | (1 << 8), 5, 9, 2, new int[]{0, 1}, new float[]{10f, 200f}, new float[]{20f, 220f}));
        ok("TOUCH 2 ngón (pointer down idx1)", c.error == null && c.n == 2 && c.ids[1] == 1 && c.xs[1] == 200f && c.ys[1] == 220f);
        int[] ids = new int[10]; float[] xs = new float[10], ys = new float[10];
        for (int i = 0; i < 10; i++) { ids[i] = i; xs[i] = i * 3; ys[i] = i * 5; }
        c = TaskProto.parse(TaskProto.encTouch(2, 2, 1, 2, 10, ids, xs, ys));
        ok("TOUCH 10 ngón hợp lệ", c.error == null && c.n == 10 && c.xs[9] == 27f);
        ok("TOUCH 0 ngón lỗi", TaskProto.parse("TOUCH 4 0 1 1 0").error != null);
        ok("TOUCH 11 ngón lỗi", TaskProto.parse("TOUCH 4 2 1 1 11 0 1 1 1 1 1 2 1 1 3 1 1 4 1 1 5 1 1 6 1 1 7 1 1 8 1 1 9 1 1 10 1 1").error != null);
        ok("TOUCH thiếu toạ độ lỗi", TaskProto.parse("TOUCH 4 0 1 1 2 0 5 5").error != null);
        ok("TOUCH NaN lỗi", TaskProto.parse("TOUCH 4 0 1 1 1 0 NaN 5").error != null);
        ok("TOUCH Infinity lỗi", TaskProto.parse("TOUCH 4 0 1 1 1 0 Infinity 5").error != null);
        ok("TOUCH action lạ lỗi", TaskProto.parse("TOUCH 4 9 1 1 1 0 5 5").error != null);
        ok("lệnh lạ lỗi", TaskProto.parse("SHELL rm -rf /").error != null);
        ok("dòng rỗng/null lỗi", TaskProto.parse("").error != null && TaskProto.parse(null).error != null);
        ok("START pkg độc lỗi", TaskProto.parse("START 5 com.a.b;reboot").error != null);
        ok("START thừa tham số lỗi", TaskProto.parse("START 5 com.a.b extra").error != null);
        // scale
        ok("scale 1:1", TaskProto.scale(100f, 800, 800) == 100f);
        ok("scale x1.5", Math.abs(TaskProto.scale(100f, 800, 1200) - 150f) < 0.01);
        ok("scale kẹp biên trên", TaskProto.scale(900f, 800, 800) == 799f);
        ok("scale kẹp biên dưới", TaskProto.scale(-5f, 800, 800) == 0f);
        // parseStackList
        String sl = "RootTask id=2 bounds=[0,0][1920,720] displayId=0 userId=0\n"
                + "  configuration={1.0 ...}\n"
                + "  taskId=2: com.lams.launcher/.HomeActivity bounds=[0,0][1920,720] userId=0 visible=true topActivity=ComponentInfo{x}\n"
                + "RootTask id=12 bounds=[0,0][1000,500] displayId=9 userId=0\n"
                + "  taskId=12: com.google.android.apps.maps/com.google.android.maps.MapsActivity bounds=[0,0][1000,500] userId=0 visible=true\n";
        int[] r = TaskProto.parseStackList(sl, "com.google.android.apps.maps");
        ok("stack: task ở display 9", r != null && r[0] == 12 && r[1] == 9);
        String sl2 = "RootTask id=12 bounds=[0,0][1080,2400] displayId=0 userId=0\n  taskId=12: com.google.android.youtube/.HomeActivity bounds=[0,0][1080,2400]\n";
        r = TaskProto.parseStackList(sl2, "com.google.android.youtube");
        ok("stack: task còn ở display 0", r != null && r[0] == 12 && r[1] == 0);
        ok("stack: không có task của pkg", TaskProto.parseStackList(sl, "com.waze") == null);
        ok("stack: không nhầm tiền tố pkg", TaskProto.parseStackList(sl, "com.google.android.apps") == null);
        ok("stack: rỗng/null", TaskProto.parseStackList("", "a.b") == null && TaskProto.parseStackList(null, "a.b") == null);
        // parseResolve
        String rs = "priority=0 preferredOrder=0 match=0x108000 specificIndex=-1 isDefault=false\ncom.google.android.apps.maps/com.google.android.maps.MapsActivity\n";
        ok("resolve ra component", "com.google.android.apps.maps/com.google.android.maps.MapsActivity".equals(TaskProto.parseResolve(rs, "com.google.android.apps.maps")));
        ok("resolve pkg khác bị bỏ", TaskProto.parseResolve(rs, "com.waze") == null);
        ok("resolve No activity found", TaskProto.parseResolve("No activity found\n", "a.b") == null);
        ok("resolve viết tắt .Act", "com.waze/.MainActivity".equals(TaskProto.parseResolve("x\ncom.waze/.MainActivity", "com.waze")));

        // 2.1.44 CLOSE
        TaskProto.Cmd cc = TaskProto.parse(TaskProto.encClose(4));
        ok("CLOSE parse", cc.error == null && cc.type == TaskProto.T_CLOSE && cc.display == 4);
        ok("CLOSE từ chối display 0", TaskProto.parse("CLOSE 0").error != null);
        ok("CLOSE thiếu tham số", TaskProto.parse("CLOSE").error != null && TaskProto.parse("CLOSE 3 x").error != null);
        String box = "RootTask id=12611 bounds=[0,0][1920,720] displayId=0 userId=0\n  taskId=12612: com.lamslab.launcher/com.lamslab.launcher.HomeActivity bounds=[0,0][1920,720]\n"
                + "RootTask id=12614 bounds=[0,0][714,552] displayId=4 userId=0\n  taskId=12614: com.google.android.apps.maps/com.google.android.maps.MapsActivity bounds=[0,0][714,552]\n"
                + "RootTask id=12618 bounds=[0,0][714,552] displayId=5 userId=0\n";
        java.util.List<Integer> on4 = TaskProto.rootTasksOnDisplay(box, 4);
        ok("rootTasks display 4", on4.size() == 1 && on4.get(0) == 12614);
        ok("rootTasks display 0 bị chặn", TaskProto.rootTasksOnDisplay(box, 0).isEmpty());
        ok("rootTasks display trống", TaskProto.rootTasksOnDisplay(box, 9).isEmpty() && TaskProto.rootTasksOnDisplay(null, 4).isEmpty());

        // 2.1.53 YTFULL + findView
        TaskProto.Cmd yf = TaskProto.parse(TaskProto.encYtFull(7, true));
        ok("YTFULL parse", yf.error == null && yf.type == TaskProto.T_YTFULL && yf.display == 7 && yf.code == 1);
        ok("YTFULL chặn 2", TaskProto.parse("YTFULL 7 2").error != null && TaskProto.parse("YTFULL 0 1").error != null);
        String dump = "  ACTIVITY com.other/.A 1 pid=1\n    View Hierarchy:\n      DecorView@1[A]\n        a.B{1 V.E...... ........ 0,0-10,10 #1 app:id/fullscreen_button}\n"
                + "  ACTIVITY com.google.android.youtube/.Shell 2 pid=2\n    View Hierarchy:\n      DecorView@2[S]\n"
                + "        a.L{2 V.E...... ........ 0,0-714,552 #1020002 android:id/content}\n"
                + "          a.F{3 VFE...... ........ 10,20-474,281 #7f0b17d4 app:id/watch_player aid=1}\n"
                + "            a.T{4 VFED..C.. ......ID 402,211-464,261 #7f0b081c app:id/fullscreen_button}\n"
                + "            a.T{5 GFED..... ......ID 0,0-50,50 #7f0b0999 app:id/hidden}\n";
        int[] fb = TaskProto.findView(dump, "com.google.android.youtube", "app:id/fullscreen_button");
        ok("findView cộng cha", fb != null && fb[0] == 412 && fb[1] == 231 && fb[2] == 474 && fb[3] == 281);
        ok("findView ẩn", TaskProto.findView(dump, "com.google.android.youtube", "app:id/hidden") == null);
        ok("findView đúng gói", TaskProto.findView(dump, "com.other", "app:id/fullscreen_button") != null && TaskProto.findView(dump, "com.nope", "app:id/x") == null);

        // 2.1.46 VIEW
        TaskProto.Cmd vw = TaskProto.parse(TaskProto.encView(5, "com.google.android.apps.maps", "google.navigation:q=17%20Duy%20T%C3%A2n"));
        ok("VIEW parse", vw.error == null && vw.type == TaskProto.T_VIEW && vw.display == 5 && vw.uri.startsWith("google.navigation:"));
        ok("VIEW geo", TaskProto.validNavUri("geo:0,0?q=abc"));
        ok("VIEW chặn scheme khác", !TaskProto.validNavUri("intent://x#Intent;end") && !TaskProto.validNavUri("http://evil") && !TaskProto.validNavUri("file:///sdcard"));
        ok("VIEW chặn khoảng trắng/;", TaskProto.parse("VIEW 5 a.b google.navigation:q=a b").error != null && !TaskProto.validNavUri("geo:0,0?q=a\nb"));
        ok("VIEW chặn display 0", TaskProto.parse("VIEW 0 a.b geo:0,0").error != null);

        if (fail > 0) { System.out.println(fail + " FAIL"); System.exit(1); }
        System.out.println("TaskProtoTest OK");
    }
}

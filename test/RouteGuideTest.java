import com.lamslab.launcher.RouteGuide;

public class RouteGuideTest {
    static int fail = 0, pass = 0;
    static void ok(String name, boolean c) { if (c) pass++; else { fail++; System.out.println("FAIL " + name); } }

    public static void main(String[] a) {
        RouteGuide.Step s = RouteGuide.parse("300 m", "Rẽ trái vào Lê Lợi", "15 phút · 6,2 km · 17:56");
        ok("trái", s.maneuver == RouteGuide.M_LEFT);
        ok("300m", s.distToTurnM == 300);
        ok("đường", "Lê Lợi".equals(s.road));
        ok("phút", s.remainMin == 15);
        ok("km còn", s.remainM == 6200);

        s = RouteGuide.parse("Turn right onto Nguyen Hue", "1.2 km", "1 hr 5 min · 40 km");
        ok("đảo ngược", s.maneuver == RouteGuide.M_RIGHT && s.distToTurnM == 1200 && "Nguyen Hue".equals(s.road));
        ok("giờ+phút", s.remainMin == 65 && s.remainM == 40000);

        ok("quay đầu", RouteGuide.maneuver("Quay đầu tại Võ Chí Công") == RouteGuide.M_UTURN);
        ok("vòng xuyến vào", RouteGuide.maneuver("Tại vòng xuyến, đi theo lối ra thứ 2") == RouteGuide.M_ROUND_OUT
                || RouteGuide.maneuver("Tại vòng xuyến, đi theo lối ra thứ 2") == RouteGuide.M_ROUND_IN);
        ok("đến nơi", RouteGuide.maneuver("Đã đến nơi") == RouteGuide.M_ARRIVE);
        ok("đi thẳng", RouteGuide.maneuver("Đi thẳng trên Võ Văn Kiệt") == RouteGuide.M_STRAIGHT);
        ok("chếch phải", RouteGuide.maneuver("Chếch phải vào cầu") == RouteGuide.M_SLIGHT_RIGHT);
        ok("giữ trái", RouteGuide.maneuver("Đi bên trái tại ngã ba") == RouteGuide.M_KEEP_LEFT);
        ok("rỗng", RouteGuide.maneuver("") == RouteGuide.M_NONE && !RouteGuide.parse(null, null, null).valid());
        ok("mét ft", RouteGuide.meters("500 ft") == 152);

        s = RouteGuide.parse("300 m", "Rẽ trái vào Lê Lợi", "15 phút · 6,2 km");
        byte[] r = RouteGuide.encRouteUpdate(1, s);
        ok("khung 4040", (r[0] & 0xff) == 0x40 && (r[1] & 0xff) == 0x40);
        ok("độ dài khung", (((r[2] & 0xff) << 8) | (r[3] & 0xff)) == r.length);
        ok("mã 5201", (r[4] & 0xff) == 0x52 && (r[5] & 0xff) == 0x01);
        byte[] m = RouteGuide.encManeuverUpdate(1, s);
        ok("mã 5202", (m[4] & 0xff) == 0x52 && (m[5] & 0xff) == 0x02 && (((m[2] & 0xff) << 8) | (m[3] & 0xff)) == m.length);
        // tham số đầu: len 6, id 0, data 0001
        ok("tham số đầu", RouteGuide.hex(m).startsWith("40400") && RouteGuide.hex(m).substring(12, 24).equals("000600000001"));

        System.out.println("RouteGuideTest " + (fail == 0 ? "OK" : "FAIL") + " (" + pass + " pass, " + fail + " fail)");
        if (fail > 0) System.exit(1);
    }
}

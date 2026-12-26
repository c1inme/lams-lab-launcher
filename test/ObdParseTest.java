import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import com.lamslab.launcher.BodyAlerts;
import com.lamslab.launcher.BodyState;
import com.lamslab.launcher.ClusterOdo;
import com.lamslab.launcher.Fuel;
import com.lamslab.launcher.ObdData;
import com.lamslab.launcher.OdoAnchor;
import com.lamslab.launcher.SignalWizard;
import com.lamslab.launcher.ObdParse;
import com.lamslab.launcher.TripStats;

public class ObdParseTest {
    static int fail = 0;

    static void ok(String name, boolean cond) {
        System.out.println((cond ? "PASS " : "FAIL ") + name);
        if (!cond) fail++;
    }

    static void eq(String name, Object got, Object want) {
        boolean c = (got == null) ? want == null : got.equals(want);
        System.out.println((c ? "PASS " : "FAIL ") + name + (c ? "" : "  got=" + got + " want=" + want));
        if (!c) fail++;
    }

    static boolean near(double a, double b, double e) { return Math.abs(a - b) <= e; }

    static void dec(int pid, String raw, double want) {
        double g = ObdParse.decode(pid, raw);
        ok(String.format("decode %02X %s = %s", pid, raw, want), near(g, want, 0.006));
    }

    static List<String> L(String... s) { return Arrays.asList(s); }

    public static void main(String[] a) {
        eq("speed 41 0D 3C", ObdParse.speedKmh("41 0D 3C\r\r>"), 60);
        eq("speed 410D00", ObdParse.speedKmh("410D00"), 0);
        eq("speed SEARCHING", ObdParse.speedKmh("SEARCHING...\r41 0D 50"), 80);
        eq("rpm 1A F8", ObdParse.rpm("41 0C 1A F8"), 1726);
        eq("rpm 0", ObdParse.rpm("41 0C 00 00"), 0);
        eq("coolant 7B", ObdParse.coolantC("41 05 7B"), 83);
        eq("coolant 28", ObdParse.coolantC("41 05 28"), 0);
        ok("volt 12.6V", Math.abs(ObdParse.voltage("12.6V") - 12.6) < 0.001);
        ok("volt echo 14.1", Math.abs(ObdParse.voltage("ATRV\r14.1V\r>") - 14.1) < 0.001);
        ok("volt pid 0142", Math.abs(ObdParse.voltage("41 42 31 2E") - 12.59) <= 0.01);
        ok("mil on 83", ObdParse.milOn("41 01 83 07 65 04"));
        eq("count 83", ObdParse.dtcCount("41 01 83 07 65 04"), 3);
        ok("mil off 00", !ObdParse.milOn("41 01 00 07 65 04"));
        eq("count 00", ObdParse.dtcCount("41 01 00 07 65 04"), 0);

        eq("dtc iso P0133", ObdParse.dtcs("43 01 33 00 00 00 00"), L("P0133"));
        eq("dtc can P0133", ObdParse.dtcs("43 01 01 33"), L("P0133"));
        eq("dtc none", ObdParse.dtcs("43 00"), Collections.<String>emptyList());
        eq("dtc multi iso", ObdParse.dtcs("43 03 01 04 20 C1 23"), L("P0301", "P0420", "U0123"));
        eq("dtc can multiframe", ObdParse.dtcs("00A\r0: 43 04 01 71 03 00\r1: 04 20 81 23 00 00 00"), L("P0171", "P0300", "P0420", "B0123"));
        eq("dtc dedupe", ObdParse.dtcs("43 01 33 01 33"), L("P0133"));

        String[] bad = {"NO DATA", "UNABLE TO CONNECT", "?", "", null, "CAN ERROR", "STOPPED"};
        for (String b : bad) {
            String n = String.valueOf(b);
            eq("bad speed [" + n + "]", ObdParse.speedKmh(b), -1);
            eq("bad rpm [" + n + "]", ObdParse.rpm(b), -1);
            eq("bad coolant [" + n + "]", ObdParse.coolantC(b), -1);
            ok("bad volt [" + n + "]", ObdParse.voltage(b) < 0);
            eq("bad count [" + n + "]", ObdParse.dtcCount(b), -1);
            ok("bad mil [" + n + "]", !ObdParse.milOn(b));
            eq("bad dtcs [" + n + "]", ObdParse.dtcs(b), null);
            eq("bad clean [" + n + "]", ObdParse.clean(b), null);
        }
        eq("garbage speed", ObdParse.speedKmh("41 0D"), -1);
        eq("garbage hex", ObdParse.rpm("41 0C ZZ ZZ"), -1);

        ok("describe P0301", ObdParse.describe("P0301").contains("bỏ máy"));
        eq("describe P1234", ObdParse.describe("P1234"), "Mã riêng của hãng");
        eq("describe P0999", ObdParse.describe("P0999"), "Mã lỗi chung – tra theo hãng");

        ok("name Vlink", ObdParse.isObdName("Vlink"));
        ok("name V-LINK", ObdParse.isObdName("V-LINK"));
        ok("name Android-Vlink", ObdParse.isObdName("Android-Vlink"));
        ok("name OBDII", ObdParse.isObdName("obd ii"));
        ok("name phone no", !ObdParse.isObdName("Galaxy S21") && !ObdParse.isObdName(null));
        ok("ble IOS-Vlink", ObdParse.isBleOnly("IOS-Vlink") && !ObdParse.isBleOnly("Android-Vlink"));


        // ---- v2: bảng PID ----
        dec(0x04, "41 04 FF", 100); dec(0x04, "41 04 80", 50.2);
        dec(0x05, "41 05 7B", 83); dec(0x05, "41 05 28", 0); dec(0x05, "41 05 00", -40);
        dec(0x06, "41 06 80", 0); dec(0x07, "41 07 90", 12.5); dec(0x06, "41 06 00", -100);
        dec(0x0A, "41 0A 64", 300); dec(0x0B, "41 0B 23", 35);
        dec(0x0C, "41 0C 1A F8", 1726); dec(0x0D, "41 0D 3C", 60);
        dec(0x0E, "41 0E 90", 8); dec(0x0F, "41 0F 55", 45);
        dec(0x10, "41 10 03 E8", 10); dec(0x11, "41 11 80", 50.2);
        dec(0x14, "41 14 64 FF", 0.5); dec(0x1B, "41 1B C8 FF", 1.0); dec(0x17, "41 17 00 00", 0);
        dec(0x1F, "41 1F 01 00", 256); dec(0x21, "41 21 00 0A", 10);
        dec(0x2F, "41 2F FF", 100); dec(0x31, "41 31 12 34", 4660); dec(0x33, "41 33 65", 101);
        dec(0x3C, "41 3C 0F A0", 360); dec(0x42, "41 42 31 2E", 12.59); dec(0x43, "41 43 01 00", 100.39);
        dec(0x44, "41 44 80 00", 1.0); dec(0x46, "41 46 46", 30); dec(0x5C, "41 5C 82", 90);
        dec(0x5E, "41 5E 00 64", 5); dec(0xA6, "41 A6 00 00 B0 04", 4506.0);
        for (ObdParse.PidInfo p : ObdParse.TABLE) {
            ok(String.format("table info %02X", p.pid), ObdParse.info(p.pid) == p && p.name != null && p.unit != null);
            String z = String.format("41 %02X 00 00 00 00", p.pid);
            ok(String.format("table zero %02X not NaN", p.pid), !Double.isNaN(ObdParse.decode(p.pid, z)));
            ok(String.format("table nodata %02X NaN", p.pid),
               Double.isNaN(ObdParse.decode(p.pid, "NO DATA")) && Double.isNaN(ObdParse.decode(p.pid, null))
               && Double.isNaN(ObdParse.decode(p.pid, String.format("41 %02X", p.pid)))
               && Double.isNaN(ObdParse.decode(p.pid, "41 FF 00 00 00 00")));
        }
        ok("decode pid ngoài bảng NaN", Double.isNaN(ObdParse.decode(0x99, "41 99 00")) && ObdParse.info(0x99) == null);

        Set<Integer> sp = ObdParse.parseSupported(0, "41 00 BE 1F A8 13");
        Integer[] want = {0x01,0x03,0x04,0x05,0x06,0x07,0x0C,0x0D,0x0E,0x0F,0x10,0x11,0x13,0x15,0x1C,0x1F,0x20};
        eq("bitmap 0100 size", sp.size(), want.length);
        boolean all = true;
        for (Integer w : want) if (!sp.contains(w)) all = false;
        ok("bitmap 0100 đủ PID", all);
        eq("bitmap 0100 supported()", ObdParse.supported("SEARCHING...\r41 00 BE 1F A8 13\r>"), sp);
        ok("bitmap 0120 base", ObdParse.parseSupported(0x20, "41 20 80 00 00 01").contains(0x21)
            && ObdParse.parseSupported(0x20, "41 20 80 00 00 01").contains(0x40));
        Set<Integer> two = ObdParse.parseSupported(0, "41 00 18 19 80 13\r41 00 BE 3F A8 13\r\r>");
        ok("bitmap 2 hộp gộp (13/12)", two.contains(0x0B) && two.contains(0x0F) && two.contains(0x04) && two.contains(0x0C));
        ok("bitmap 2 hộp: 1 dòng lỗi vẫn giữ dòng tốt", ObdParse.parseSupported(0, "41 00 BE\r41 00 BE 1F A8 13").contains(0x0F));
        java.util.Map<String, Set<Integer>> ec = ObdParse.parseEcus(0, "7E906410018198013\r7E8064100BE3FA813\r\r>");
        eq("ecus: 2 hộp", ec.size(), 2);
        eq("ecus: thứ tự trả lời", ec.keySet().iterator().next(), "7E9");
        ok("ecus: 7E8 có MAP/khí nạp", ec.get("7E8").contains(0x0B) && ec.get("7E8").contains(0x0F));
        eq("ecus: chọn hộp động cơ", ObdParse.pickEngine(ec), "7E8");
        eq("ecus: 29-bit", ObdParse.parseEcus(0, "18DAF11006410098180001").keySet().iterator().next(), "18DAF110");
        ok("ecus: không header → rỗng", ObdParse.parseEcus(0, "4100BE3FA813").isEmpty() && ObdParse.parseEcus(0, "NO DATA").isEmpty());
        eq("reqHdr 7E8", ObdParse.requestHeader("7E8"), "7E0");
        eq("reqHdr 7E9", ObdParse.requestHeader("7E9"), "7E1");
        eq("reqHdr 29-bit", ObdParse.requestHeader("18DAF110"), "18DA10F1");
        ok("reqHdr lạ → null", ObdParse.requestHeader("486B10") == null && ObdParse.requestHeader(null) == null && ObdParse.requestHeader("7DF") == null);
        ok("bitmap lỗi rỗng", ObdParse.parseSupported(0, "NO DATA").isEmpty() && ObdParse.parseSupported(0, null).isEmpty()
            && ObdParse.parseSupported(0, "41 00 BE").isEmpty());

        // ---- level / ngưỡng ----
        ObdParse.PidInfo cool = ObdParse.info(0x05), fuel = ObdParse.info(0x2F), volt = ObdParse.info(0x42), trim = ObdParse.info(0x06);
        eq("level nước 90", ObdParse.level(cool, 90), 0);
        eq("level nước 100", ObdParse.level(cool, 100), 1);
        eq("level nước 105", ObdParse.level(cool, 105), 2);
        eq("level xăng 50", ObdParse.level(fuel, 50), 0);
        eq("level xăng 20", ObdParse.level(fuel, 20), 1);
        eq("level xăng 10", ObdParse.level(fuel, 10), 2);
        eq("level volt 14", ObdParse.level(volt, 14), 0);
        eq("level volt 12.0", ObdParse.level(volt, 12.0), 1);
        eq("level volt 11.5", ObdParse.level(volt, 11.5), 2);
        eq("level trim -22", ObdParse.level(trim, -22), 2);
        eq("level trim 12", ObdParse.level(trim, 12), 1);
        eq("level NaN", ObdParse.level(cool, Double.NaN), 0);
        eq("level null", ObdParse.level(null, 5), 0);
        eq("level 21 =0 / >0", ObdParse.level(ObdParse.info(0x21), 0) * 10 + ObdParse.level(ObdParse.info(0x21), 5), 2);
        eq("level không ngưỡng", ObdParse.level(ObdParse.info(0x0D), 300), 0);

        // ---- Fuel ----
        ok("fuel maf 10 g/s = 3.29 L/h", near(Fuel.lph(Double.NaN, 10), 3.287, 0.01));
        ok("fuel 5E ưu tiên", near(Fuel.lph(7.5, 10), 7.5, 1e-9));
        ok("fuel thiếu = NaN", Double.isNaN(Fuel.lph(Double.NaN, Double.NaN)));
        ok("l100 60km/h = 5.48", near(Fuel.l100(Fuel.lph(Double.NaN, 10), 60), 5.478, 0.01));
        ok("l100 <20km/h NaN", Double.isNaN(Fuel.l100(3, 19.9)) && Double.isNaN(Fuel.l100(3, Double.NaN)) && Double.isNaN(Fuel.l100(Double.NaN, 60)));

        // ---- Fuel ước lượng speed-density (số thật Seltos: MAP 43, IAT 44, rpm 700, 1.353 L, VE 0.85 ≈ 1.05 L/h) ----
        double est = Fuel.estimate(43, 44, 700, Double.NaN, 0, 1.591, 0.85);
        ok("est MAP43/IAT44/rpm700/1.591L ≈ 1.23 (±0.05)", near(est, 1.23, 0.05));
        ok("est thiếu MAP/IAT/rpm = NaN", Double.isNaN(Fuel.estimate(Double.NaN, 44, 700, 5, 0, 1.353, 0.85))
                && Double.isNaN(Fuel.estimate(43, Double.NaN, 700, 5, 0, 1.353, 0.85))
                && Double.isNaN(Fuel.estimate(43, 44, Double.NaN, 5, 0, 1.353, 0.85)));
        ok("est cắt nhiên liệu (ga≤1, rpm>1200, >20km/h) = 0", Fuel.estimate(30, 40, 2500, 0.5, 60, 1.353, 0.85) == 0);
        ok("est không cắt khi ga mở", Fuel.estimate(60, 40, 2500, 12, 60, 1.353, 0.85) > 3);
        ok("est không cắt khi đứng yên", Fuel.estimate(30, 40, 1500, 0, 0, 1.353, 0.85) > 0);
        ok("est tỉ lệ dung tích (1.8 > 1.6)", Fuel.estimate(43, 44, 700, Double.NaN, 0, 1.8, 0.85) > est);
        eq("nguồn 5E > MAF > EST", (Fuel.source(2, 3, 4) + Fuel.source(Double.NaN, 3, 4) + Fuel.source(Double.NaN, Double.NaN, 4)), "5EMAFEST");
        ok("nguồn không có = null", Fuel.source(Double.NaN, Double.NaN, Double.NaN) == null);
        ok("lph ưu tiên 5E > 10 > EST", near(Fuel.lph(7.5, 10, 1.0), 7.5, 1e-9) && near(Fuel.lph(Double.NaN, 10, 1.0), 3.287, 0.01)
                && near(Fuel.lph(Double.NaN, Double.NaN, 1.0), 1.0, 1e-9) && Double.isNaN(Fuel.lph(Double.NaN, Double.NaN, Double.NaN)));

        // ---- Whitelist lệnh gửi xuống cục OBD (CHỈ ĐỌC) ----
        String[] badCmds = {"04", "0400", "2E F1 90 00", "3101", "10 03", "11 01", "14 FF FF FF", "27 01", "28 00", "2F 01 02 03", "30 00", "3B 00", "85 02", "3E 01", "00", "", "FF",
                "0100\r04", "01 0G", "ZZ", "A"};
        for (String c : badCmds) ok("whitelist TỪ CHỐI '" + c.replace("\r", "\\r") + "'", !ObdParse.isAllowedCommand(c));
        ok("whitelist từ chối null", !ObdParse.isAllowedCommand(null));
        String[] goodCmds = {"0100", "22 F190", "ATSH 7B3", "ATSH 7DF", "ATZ", "atsp0", "03", "0902", "220100", "22B002", "0105", "ATAR", "ATRV", "3E 00"};
        for (String c : goodCmds) ok("whitelist CHO PHÉP '" + c + "'", ObdParse.isAllowedCommand(c));

        // ---- Neo số km theo PID 31 ----
        OdoAnchor oa = new OdoAnchor();
        eq("neo: chưa có odo → -1 nhưng nhớ 31", oa.onPid31(23544, false, 0), -1L);
        ok("neo: nhớ lastSeen", oa.lastSeen == 23544 && !oa.anchored);
        eq("neo lần đầu (có odo 25000) → giữ 25000", oa.onPid31(23544, true, 25000), 25000L);
        eq("neo: 31 tăng +7 → odo +7", oa.onPid31(23551, true, 25003), 25007L);
        eq("neo: 31 tăng tiếp +10", oa.onPid31(23561, true, 25100), 25017L);
        eq("neo: xoá lỗi (31 giảm về 3) → neo lại, không trừ km", oa.onPid31(3, true, 25020), 25020L);
        eq("neo: sau xoá lỗi 31=10 → +7", oa.onPid31(10, true, 25025), 25027L);
        // mất kết nối: không có onPid31; GPS cộng thêm; nối lại với cùng 31 → quay về giá trị neo (OBD chính xác hơn)
        eq("neo: nối lại cùng 31", oa.onPid31(10, true, 25100), 25027L);
        eq("neo: NaN/âm bỏ qua", oa.onPid31(Double.NaN, true, 1) + oa.onPid31(-5, true, 1), -2L);
        ok("neo: giá trị lỗi không đổi lastSeen", oa.lastSeen == 10);
        oa.reanchor(30000);
        eq("neo: sửa số km tay → neo vào 31 hiện có", oa.onPid31(15, true, 30002), 30005L);
        OdoAnchor ob = new OdoAnchor();
        ob.reanchor(5000);
        ok("neo: reanchor khi chưa thấy 31 → chưa neo", !ob.anchored);

        // ---- Lượt dò: chỉ AT* và 22* ----
        for (String c : ObdParse.probeCommands()) ok("probe cmd hợp lệ & chỉ AT*/22*: " + c, ObdParse.isAllowedCommand(c) && (c.startsWith("AT") || c.startsWith("22")));
        boolean has04 = false;
        for (String c : ObdParse.probeCommands()) if (c.startsWith("04") || c.startsWith("2E") || c.startsWith("31") || c.startsWith("10")) has04 = true;
        ok("probe không có lệnh ghi/xoá", !has04);
        ok("probe có ATMA + khôi phục ATH0/ATCAF1/ATSH 7DF/ATAR", ObdParse.probeCommands().containsAll(Arrays.asList("ATMA", "ATH0", "ATCAF1", "ATSH 7DF", "ATAR")));
        ok("whitelist ATMA/ATCAF0/ATH1/ATAR", ObdParse.isAllowedCommand("ATMA") && ObdParse.isAllowedCommand("ATCAF0") && ObdParse.isAllowedCommand("ATH1") && ObdParse.isAllowedCommand("ATAR"));
        ObdParse.Listen ls = ObdParse.parseListen("ATMA\r2B0 8 00 12 34 56 78 9A BC DE\r2B0 8 00 13 34 56 78 9A BC DE\r541 8 01 02 03 04 05 06 07 08\r2B0 8 00 14 00 00 00 00 00 00\r2B0 8 00 15 00 00 00 00 00 00\rBUFFER FULL\r\r>");
        eq("listen đếm 2B0", ls.counts.get("2B0"), 4);
        eq("listen đếm 541", ls.counts.get("541"), 1);
        eq("listen tổng khung", ls.frames(), 5);
        eq("listen tối đa 3 mẫu/ID", ls.samples.get("2B0").size(), 3);
        eq("listen mẫu đầu", ls.samples.get("2B0").get(0), "2B0 8 00 12 34 56 78 9A BC DE");
        ok("listen giữ nguyên BUFFER FULL", ls.notes.contains("BUFFER FULL"));
        ObdParse.Listen l0 = ObdParse.parseListen("ATMA\r\r>");
        ok("listen không khung → 0", l0.frames() == 0 && l0.notes.isEmpty());
        ok("listen null an toàn", ObdParse.parseListen(null).frames() == 0);
        ok("listen 29-bit", ObdParse.parseListen("18DAF110 8 03 41 00 BE 3F A8 13\r").counts.containsKey("18DAF110"));

        // ---- Thử tín hiệu xe: lệnh chỉ AT*/22* (+010D đọc tốc độ), 11 bước ----
        eq("wizard 14 bước", SignalWizard.STEPS.length, 14);
        eq("wizard STEP_MS 6000", SignalWizard.STEP_MS, 6000);
        for (String c : SignalWizard.commands()) ok("wizard cmd hợp lệ: " + c, ObdParse.isAllowedCommand(c) && (c.startsWith("AT") || c.startsWith("22") || c.equals("010D")));
        // ---- Thử tín hiệu xe v3 (nhanh) ----
        eq("fast: đúng 40 DID (+770 0100..010E, 2.3.43 +7A0 C00B lốp)", SignalWizard.fastDidCount(), 40);
        eq("fast: 37 bước (2.1.93: +7 bước thân xe, 2.3.18: +door_lock, 2.3.43: +gear_p/tires/park_sens)", SignalWizard.STEPS_FAST.length, 40);
        eq("hvac payload", ObdParse.hvacPayload("620100FFE01A2B\r\n>", "220100"), "620100FFE01A2B");
        eq("hvac negative", ObdParse.hvacPayload("7F2231", "220100"), null);
        eq("hvac bad cmd", ObdParse.hvacPayload("620100AA", "0100"), null);
        eq("kwp 2101", ObdParse.hvacPayload("03A\r\n0:6101FFF8\r\n1:00112233\r\n>", "2101"), "6101FFF800112233");
        eq("kwp âm", ObdParse.hvacPayload("7F2112", "2101"), null);
        ok("chặn ghi 2E/31/10/14/04", !ObdParse.isAllowedCommand("2E0101") && !ObdParse.isAllowedCommand("3101") && !ObdParse.isAllowedCommand("1003") && !ObdParse.isAllowedCommand("14FF00") && !ObdParse.isAllowedCommand("04"));
        for (String c : ObdParse.HVAC_CMDS) ok("hvac cmd allowed " + c, ObdParse.isAllowedCommand(c));
        for (String[] pl : ObdParse.RAW_PLAN) { ok("raw ATSH " + pl[0], ObdParse.isAllowedCommand("ATSH " + pl[0])); for (int i = 1; i < pl.length; i++) ok("raw cmd " + pl[i], ObdParse.isAllowedCommand(pl[i]) && (pl[i].startsWith("22") || pl[i].startsWith("21"))); }
        ok("rawStoppedOnly 7D1", ObdParse.rawStoppedOnly("7D1"));
        ok("rawStoppedOnly 7D4", ObdParse.rawStoppedOnly("7D4"));
        ok("rawStoppedOnly 7E0 false", !ObdParse.rawStoppedOnly("7E0"));
        ok("rawStoppedOnly null false", !ObdParse.rawStoppedOnly(null));
        // KWP 2103 dài 101 byte (6103 + 99 byte = 202 ký tự hex) không bị cắt (≤240)
        StringBuilder kwp2103Resp = new StringBuilder("065\r\n");
        StringBuilder kwp2103Exp = new StringBuilder("6103");
        for (int b = 0; b < 99; b++) kwp2103Exp.append(String.format("%02X", (b + 1) & 0xFF));
        String kwp2103Hex = kwp2103Exp.toString();
        for (int off = 0, fn = 0; off < kwp2103Hex.length(); off += 14, fn = (fn + 1) & 0xF) {
            kwp2103Resp.append(Integer.toHexString(fn).toUpperCase()).append(':')
                    .append(kwp2103Hex, off, Math.min(off + 14, kwp2103Hex.length())).append("\r\n");
        }
        kwp2103Resp.append(">");
        String kwp2103Got = ObdParse.hvacPayload(kwp2103Resp.toString(), "2103");
        eq("kwp 2103 101 byte không cắt", kwp2103Got, kwp2103Hex);
        eq("kwp 2103 len 202", kwp2103Got != null ? kwp2103Got.length() : -1, 202);
        eq("raw 7E1 2201A0", ObdParse.hvacPayload("010\r\n0:6201A0112233\r\n1:445566778899AA\r\n>", "2201A0"), "6201A0112233445566778899AA");
        eq("raw tpms", ObdParse.hvacPayload("62C00B0102", "22C00B"), "62C00B0102");
        ok("hvac ATSH 7B3 allowed", ObdParse.isAllowedCommand("ATSH 7B3"));
        eq("norm coolant ok", ObdParse.norm(0x05, 90, 800, 0)[1], "Bình thường");
        eq("norm coolant hot", ObdParse.norm(0x05, 106, 800, 0)[2], 2);
        eq("norm MAP idle high", ObdParse.norm(0x0B, 60, 750, 0)[2], 2);
        eq("norm MAP driving info", ObdParse.norm(0x0B, 60, 2500, 60)[2], -1);
        eq("norm LTFT +12", ObdParse.norm(0x07, 12, 2000, 50)[2], 1);
        eq("norm STFT -3", ObdParse.norm(0x06, -3, 2000, 50)[1], "Bình thường");
        eq("norm volt running 14.1", ObdParse.norm(0x42, 14.1, 800, 0)[1], "Đang sạc tốt");
        eq("norm volt off 12.1", ObdParse.norm(0x42, 12.1, 0, 0)[2], 1);
        eq("norm timing negative", ObdParse.norm(0x0E, -2, 3000, 60)[2], 1);
        eq("norm APP", ObdParse.norm(0x49, 0, 800, 0)[1], "Đang nhả ga");
        eq("norm unknown", ObdParse.norm(0x10, 3, 800, 0), null);
        eq("norm NaN", ObdParse.norm(0x05, Double.NaN, 800, 0), null);
        for (int pid : new int[]{0x05, 0x42, 0x0C, 0x04, 0x11, 0x49, 0x0B, 0x0F, 0x0E, 0x06, 0x07}) ok("explain " + pid, ObdParse.explain(pid) != null && ObdParse.explain(pid).length == 3);
        eq("explain unknown", ObdParse.explain(0x10), null);
        ok("APP in TABLE", ObdParse.info(0x49) != null && ObdParse.info(0x4A) != null);
        eq("fuelcap P0455", ObdParse.fuelCapCode("P0455"), true);
        eq("fuelcap p0457", ObdParse.fuelCapCode(" p0457"), true);
        eq("fuelcap P0456 no", ObdParse.fuelCapCode("P0456"), false);
        eq("fuelcap null", ObdParse.fuelCapCode(null), false);
        eq("describe P0457", ObdParse.describe("P0457"), "Nắp bình xăng lỏng hoặc chưa đóng");
        eq("describe P0456 EVAP", ObdParse.describe("P0456"), "Lỗi hệ thống hơi xăng (EVAP)");
        {   // 2.1.38: chọn bước – chỉ dò cái chưa chắc
            java.util.Set<String> k = new java.util.HashSet<String>(java.util.Arrays.asList("door_rl", "fuel", "lux_cover"));
            String[][] p = SignalWizard.pick(k);
            StringBuilder b = new StringBuilder(); for (String[] st : p) b.append(st[0]).append(' ');
            eq("pick chưa chắc", b.toString().trim(), "idle door_rl fuel lux_cover lux_free idle_end");
            eq("choosable 37", SignalWizard.choosable().size(), 37);
            eq("fastSteps mặc định", SignalWizard.fastSteps().length, 40);
            eq("door_rl đã chốt (2.3.28)", SignalWizard.KNOWN.contains("door_rl"), true);
            // 2.1.93: 7 bước thân xe mới có trong STEPS_FAST (trước lux_cover), không trong KNOWN, 6 mã 770 mới trong fastCommands
            String[] bodyKeys = {"wiper", "washer", "rear_wiper", "mirror_fold", "rear_defog", "fog", "window_fl"};
            int luxIdx = -1;
            for (int i = 0; i < SignalWizard.STEPS_FAST.length; i++) if (SignalWizard.STEPS_FAST[i][0].equals("lux_cover")) luxIdx = i;
            ok("fast: có lux_cover", luxIdx > 0);
            for (String bk : bodyKeys) {
                int idx = -1;
                for (int i = 0; i < SignalWizard.STEPS_FAST.length; i++) if (SignalWizard.STEPS_FAST[i][0].equals(bk)) idx = i;
                ok("fast: có bước mới trước lux_cover " + bk, idx > 0 && idx < luxIdx);
                if (!java.util.Arrays.asList("wiper", "washer", "mirror_fold").contains(bk)) eq("fast: bước mới không vào KNOWN " + bk, SignalWizard.KNOWN.contains(bk), false);   // 2.3.28: 3 bước này đã chốt
            }
            java.util.List<String> fcmds = SignalWizard.fastCommands();
            for (String did : new String[]{"220100", "220101", "220102", "220103", "22010A", "22010E"}) {
                ok("fast: có mã 770 mới " + did, fcmds.contains(did) && ObdParse.isAllowedCommand(did));
            }
        }
        { boolean su = false, ps = false, pb = false; int hd = -1, ie = -1, last = SignalWizard.STEPS_FAST.length - 1;
          for (int i = 0; i <= last; i++) { String k = SignalWizard.STEPS_FAST[i][0]; if (k.equals("sunroof")) su = true; if (k.equals("pass_seat")) ps = true; if (k.equals("pass_belt")) pb = true; if (k.equals("idle_end")) ie = i; if (k.equals("hood")) hd = i; }
          ok("fast: có sunroof/pass_seat/pass_belt", su && ps && pb); eq("fast: idle_end cuối", ie, last); ok("fast: có bước hood trước idle_end", hd >= 0 && hd < ie); }
        eq("fast: trần bước 120 s", SignalWizard.STEP_MAX_MS_FAST, 120000);
        eq("fast: MAX_READS_FAST 300", SignalWizard.MAX_READS_FAST, 300);
        ok("fast: 010D trong fastCommands", SignalWizard.fastCommands().contains("010D"));
        boolean rlOk = false; for (String[] st : SignalWizard.STEPS_FAST) { if (st[0].equals("door_rl") && st[2].contains("BÊN NGOÀI")) rlOk = true; ok("fast: hướng dẫn kết thúc bấm Xong " + st[0], st[2].contains("bấm Xong")); }
        ok("fast: door_rl dặn mở từ bên ngoài", rlOk);
        boolean hasSteer = false, hasHazard = false;
        for (String[] st : SignalWizard.STEPS_FAST) { if (st[0].equals("steer_lr")) hasSteer = true; if (st[0].equals("hazard")) hasHazard = true; }
        ok("fast: không có steer_lr", !hasSteer);
        ok("fast: có hazard", hasHazard);
        for (String c : SignalWizard.fastCommands()) ok("fast cmd hợp lệ: " + c, ObdParse.isAllowedCommand(c) && (c.startsWith("AT") || c.startsWith("22") || c.equals("010D")));
        ObdParse.Listen lw = ObdParse.parseListen("2B0 8 00 12 00 00 00 00 00 00\r2B0 8 00 12 00 00 00 00 00 00\r2B0 8 00 20 00 00 00 00 00 00\r");
        eq("wizard: đếm 2B0", lw.counts.get("2B0"), 3);
        eq("wizard: chỉ giữ khung khác nhau", lw.distinct.get("2B0").size(), 2);
        StringBuilder many = new StringBuilder();
        for (int i = 0; i < 100; i++) many.append("2B0 8 00 ").append(String.format("%02X", i)).append(" 00 00 00 00 00 00\r");
        eq("wizard: tối đa 40 khung/ID", ObdParse.parseListen(many.toString()).distinct.get("2B0").size(), 40);

        // ---- TripStats ----
        TripStats ts = new TripStats();
        long t = 1000;
        for (int i = 0; i < 20; i++) { ts.update(t, 0, 800, 1.0); t += 100; }         // đứng yên 2 s
        double kmh = 0;
        for (int i = 0; i < 60; i++) { kmh += 2; ts.update(t, Math.min(kmh, 120), 3000, 10); t += 100; } // 0→100 sau 5 s
        ok("0-100 ~5s", near(ts.last0100, 4.9, 0.25));
        ok("best = last", near(ts.best0100, ts.last0100, 1e-9));
        ok("max kmh 120", near(ts.maxKmh, 120, 1e-9) && near(ts.maxRpm, 3000, 1e-9));
        ok("seconds ~7.9", near(ts.seconds(), 7.9, 0.2));
        ok("km > 0, liters > 0", ts.km > 0.1 && ts.liters > 0);
        ok("avgL100 hữu hạn", !Double.isNaN(ts.avgL100()) && ts.avgL100() > 0);
        double best = ts.best0100;
        // lần 2 chậm hơn, giữ best; lần 3 bị huỷ do giảm tốc
        for (int i = 0; i < 20; i++) { ts.update(t, 0, 800, 1.0); t += 100; }
        kmh = 0;
        for (int i = 0; i < 100; i++) { kmh += 1.2; ts.update(t, kmh, 3000, 10); t += 100; }
        ok("best giữ nguyên khi chậm hơn", near(ts.best0100, best, 1e-9) && ts.last0100 > best);
        double last = ts.last0100;
        for (int i = 0; i < 20; i++) { ts.update(t, 0, 800, 1.0); t += 100; }
        for (int i = 0; i < 10; i++) { ts.update(t, 8 * (i + 1), 3000, 10); t += 100; }
        for (int i = 0; i < 10; i++) { ts.update(t, 80 - 5 * i, 3000, 10); t += 100; }
        ok("huỷ khi giảm tốc", near(ts.last0100, last, 1e-9));
        // không đứng yên ≥1 s: không tính
        TripStats t2 = new TripStats();
        long u = 0;
        t2.update(u, 0, 800, 1); u += 300; kmh = 0;
        for (int i = 0; i < 80; i++) { kmh += 2; t2.update(u, kmh, 3000, 5); u += 100; }
        ok("đứng yên <1s không bấm giờ", Double.isNaN(t2.last0100));
        TripStats cp = ts.copy();
        ts.reset();
        ok("reset giữ best, xoá còn lại", near(ts.best0100, best, 1e-9) && ts.km == 0 && ts.maxKmh == 0 && Double.isNaN(ts.last0100) && ts.seconds() == 0);
        ok("copy độc lập", cp.km > 0 && near(cp.maxKmh, 120, 0.01));
        TripStats nn = new TripStats();
        nn.update(0, Double.NaN, Double.NaN, Double.NaN); nn.update(100, Double.NaN, Double.NaN, Double.NaN);
        ok("NaN an toàn", nn.km == 0 && nn.liters == 0 && nn.maxKmh == 0 && Double.isNaN(nn.avgL100()));
        nn.setBest(8.5);
        ok("setBest", near(nn.best0100, 8.5, 1e-9));

        // ---- ObdData ----
        double[] vals = new double[256];
        java.util.Arrays.fill(vals, Double.NaN);
        vals[0x0C] = 3000; vals[0x0D] = 60;
        Set<Integer> sup = new java.util.TreeSet<Integer>(java.util.Arrays.asList(0x0C, 0x0D));
        ObdData od = new ObdData(vals, sup, true, 2, 13.8, 5.0, 8.3, ts);
        vals[0x0C] = 1; sup.add(0x05);
        ok("ObdData bất biến", od.get(0x0C) == 3000 && od.has(0x0D) && !od.has(0x05) && od.supported.size() == 2);
        ok("ObdData ngoài dải", Double.isNaN(od.get(-1)) && Double.isNaN(od.get(999)));
        ok("ObdData fuelSrc mặc định null", od.fuelSrc == null);
        ObdData od2 = new ObdData(vals, sup, false, 0, 13.8, 1.0, Double.NaN, ts, "EST");
        ok("ObdData fuelSrc EST", "EST".equals(od2.fuelSrc));
        ok("ObdData trường", od.mil && od.dtcCount == 2 && od.adapterVolt == 13.8 && od.fuelLph == 5.0 && od.fuelL100 == 8.3 && od.trip != ts);

        // T08: dò DID thân xe
        ok("SCAN tổng lệnh ≤ 160", SignalWizard.scanTotal() <= SignalWizard.SCAN_MAX_CMDS && SignalWizard.scanTotal() > 0);
        eq("SCAN 3 nhóm", SignalWizard.scan().length, 3);
        boolean scanCmd = false, hasMA = false, mode22only = true;
        for (String c : SignalWizard.commands()) {
            if (c.equals("22B001")) scanCmd = true;
            if (c.equals("ATMA")) hasMA = true;
            if (!(c.startsWith("AT") || c.startsWith("22") || c.equals("010D"))) mode22only = false;
        }
        ok("commands() có lệnh SCAN 22B001", scanCmd);
        ok("commands() không còn ATMA", !hasMA);
        ok("commands() chỉ AT/22/010D", mode22only);
        for (String[] g : SignalWizard.scan()) for (int i = 1; i < g.length; i++) ok("scan DID 4 hex " + g[0] + ":" + g[i], g[i].matches("[0-9A-F]{4}") && ObdParse.isAllowedCommand("22" + g[i]));
        ok("isPositive22 mẫu ISO-TP", ObdParse.isPositive22("00F 0:62B002E00000 1:0102030405060708", "B002"));
        ok("isPositive22 nhiều dòng", ObdParse.isPositive22("00F\r0: 62 B0 02 E0 00 00\r1: 01 02", "B002"));
        ok("isPositive22 một khung", ObdParse.isPositive22("62B00201", "b002"));
        ok("isPositive22 7F âm", !ObdParse.isPositive22("7F2231", "B002"));
        ok("isPositive22 NO DATA âm", !ObdParse.isPositive22("NO DATA", "B002"));
        ok("isPositive22 DID khác âm", !ObdParse.isPositive22("62B001E0", "B002"));
        ok("isPositive22 null/DID sai", !ObdParse.isPositive22(null, "B002") && !ObdParse.isPositive22("62B002", "B0"));
        // T09: odo cụm đồng hồ
        eq("cluster odo mẫu 37942", ObdParse.parseClusterOdo("00F 0:62B002E00000 1:0034AF00943600 2:00000000000000"), 37942L);
        eq("cluster odo nhiều dòng \\r", ObdParse.parseClusterOdo("00F\r0: 62 B0 02 E0 00 00\r1: 00 34 AF 00 94 36 00\r2: 00 00 00 00 00 00 00"), 37942L);
        eq("cluster odo 7F → -1", ObdParse.parseClusterOdo("7F2231"), -1L);
        // 2.3.9: nhiệt dầu máy 22E001 d34 × 0.75 − 48 (0xB0=176 → 84 °C)
        ok("dầu máy E001 = 84", Math.abs(ObdParse.parseOilTempE001("62E00100000000000000000000000000000000000000000000000000000000000000000000B0000000") - 84.0) < 0.01);
        ok("dầu máy E001 thiếu byte → NaN", Double.isNaN(ObdParse.parseOilTempE001("62E0010011")));
        ok("dầu máy E001 7F → NaN", Double.isNaN(ObdParse.parseOilTempE001("7F2231")));
        double[] e1 = ObdParse.parseE001("62E00100000000BEBECC0000000000000000000000000000000000000000000000000000A0B0000000");
        ok("E001 ắc quy ~12.9V", e1 != null && Math.abs(e1[0] - 190 * 17.37 / 255.0) < 0.01);
        ok("E001 SOC 80%", e1 != null && Math.abs(e1[2] - 80.0) < 0.01);
        ok("E001 khí nạp 72", e1 != null && Math.abs(e1[3] - 72.0) < 0.01);
        ok("E001 ngắn → null", ObdParse.parseE001("62E00100") == null);
        eq("cluster odo NO DATA → -1", ObdParse.parseClusterOdo("NO DATA"), -1L);
        eq("cluster odo null → -1", ObdParse.parseClusterOdo(null), -1L);
        eq("cluster odo payload ngắn → -1", ObdParse.parseClusterOdo("62B002E00000003400"), -1L);
        eq("cluster odo 0 km → -1", ObdParse.parseClusterOdo("62B002E00000000034AF000000"), -1L);
        eq("cluster odo >2tr → -1", ObdParse.parseClusterOdo("62B002E00000000034AFFFFFFF"), -1L);
        ok("cluster: nhỏ hơn PID31 → từ chối", !ClusterOdo.accept(37000, 37743, -1));
        ok("cluster: lần đầu ≥ PID31 → nhận", ClusterOdo.accept(37942, 37743, -1));
        ok("cluster: chưa có PID31 → nhận", ClusterOdo.accept(37942, -1, -1));
        ok("cluster: giảm so lần trước → từ chối", !ClusterOdo.accept(37940, 37743, 37942));
        ok("cluster: nhảy >500 → từ chối", !ClusterOdo.accept(38600, 37743, 37942));
        ok("cluster: nhảy đúng 500 → nhận", ClusterOdo.accept(38442, 37743, 37942));
        ok("cluster: tăng 4 → nhận", ClusterOdo.accept(37946, 37743, 37942));
        ok("cluster: bằng lần trước → nhận", ClusterOdo.accept(37942, 37743, 37942));
        ok("cluster: 0 / quá lớn → từ chối", !ClusterOdo.accept(0, -1, -1) && !ClusterOdo.accept(2000001, -1, -1));
        ok("cluster: lệnh vẫn trong danh sách trắng, không nới", ObdParse.isAllowedCommand("ATSH 7C6") && ObdParse.isAllowedCommand("22B002") && !ObdParse.isAllowedCommand("2EB002FF") && !ObdParse.isAllowedCommand("1003"));
        ok("ObdData odoKm mặc định -1", od.odoKm == -1);
        ok("ObdData odoKm 37942", new ObdData(vals, sup, false, 0, 13.8, 1.0, 8.3, ts, null, null, null, 37942).odoKm == 37942);
        // 2.1.95: mức xăng thật từ cụm đồng hồ 7C6 22B002 (3 mẫu thật + kiểm odo không đổi)
        String cf18 = "00F 0:62B002E00000 1:0012AF0094AC00 2:00000000000000";
        String cf16 = "00F 0:62B002E00000 1:0010AC0094B000 2:00000000000000";
        String cf82 = "00F 0:62B002E00000 1:0052AE0094B100 2:00000000000000";
        eq("cluster fuel mẫu 18%", ObdParse.parseClusterFuel(cf18), 18.0);
        eq("cluster fuel mẫu 16%", ObdParse.parseClusterFuel(cf16), 16.0);
        eq("cluster fuel mẫu 82%", ObdParse.parseClusterFuel(cf82), 82.0);
        eq("cluster odo mẫu 38060 không đổi", ObdParse.parseClusterOdo(cf18), 38060L);
        eq("cluster odo mẫu 38064 không đổi", ObdParse.parseClusterOdo(cf16), 38064L);
        eq("cluster odo mẫu 38065 không đổi", ObdParse.parseClusterOdo(cf82), 38065L);
        eq("cluster fuel nhiều dòng \\r", ObdParse.parseClusterFuel("00F\r0: 62 B0 02 E0 00 00\r1: 00 52 AE 00 94 B1 00\r2: 00 00 00 00 00 00 00"), 82.0);
        eq("cluster fuel 0% hợp lệ", ObdParse.parseClusterFuel("00F 0:62B002E00000 1:0000AE0094B100 2:00000000000000"), 0.0);
        eq("cluster fuel 100% hợp lệ", ObdParse.parseClusterFuel("00F 0:62B002E00000 1:0064AE0094B100 2:00000000000000"), 100.0);
        ok("cluster fuel >100 → NaN", Double.isNaN(ObdParse.parseClusterFuel("00F 0:62B002E00000 1:0065AE0094B100 2:00000000000000"))
                && Double.isNaN(ObdParse.parseClusterFuel("00F 0:62B002E00000 1:00FFAE0094B100 2:00000000000000")));
        ok("cluster fuel 7F2231 → NaN", Double.isNaN(ObdParse.parseClusterFuel("7F2231")));
        ok("cluster fuel NO DATA / null / ngắn → NaN", Double.isNaN(ObdParse.parseClusterFuel("NO DATA"))
                && Double.isNaN(ObdParse.parseClusterFuel(null))
                && Double.isNaN(ObdParse.parseClusterFuel("62B002E00000003400"))
                && Double.isNaN(ObdParse.parseClusterFuel("00F 0:62B002E00000 1:00+5AE0094B100")));
        ObdData odFuel = new ObdData(vals, sup, false, 0, 13.8, 1.0, 8.3, ts);
        odFuel.set(0x2F, 82.0);
        odFuel.set(-1, 1.0);
        odFuel.set(256, 1.0);
        ok("ObdData.set 0x2F = 82", odFuel.has(0x2F) && odFuel.get(0x2F) == 82.0);
        // ---- T13: thân xe ----
        ok("body: payload ngắn → invalid", !ObdParse.parseBody("62BC03FFEE20", null).valid);
        // b0..b3 = FF EE 20 63, b4 = 4A, b5 = 60 (ví dụ design: …FFEE20634A600400…)
        BodyState n = ObdParse.parseBody("62BC03FFEE20634A600400", null);
        ok("body: ví dụ design b4=4A không cửa", n.valid && !n.anyDoorOpen() && !n.belt);
        ok("body: b4=6A → doorFL", ObdParse.parseBody("62BC03FFEE20636A600400", null).doorFL);
        ok("body: b4=5A → doorFR", ObdParse.parseBody("62BC03FFEE20635A600400", null).doorFR);
        ok("body: b4=4E → doorRR", ObdParse.parseBody("62BC03FFEE20634E600400", null).doorRR);
        ok("body: b4=CA → trunk", ObdParse.parseBody("62BC03FFEE2063CA600400", null).trunk);
        ok("body: b5=62 → belt", ObdParse.parseBody("62BC03FFEE20634A620400", null).belt);
        ok("body: b4=4B → bit lạ 01 coi như cửa mở", ObdParse.parseBody("62BC03FFEE20634B600400", null).anyDoorOpen());
        ok("body: 08/02/40 không tính cửa", !ObdParse.parseBody("62BC03FFEE20634A600400", null).anyDoorOpen());
        BodyState t6 = ObdParse.parseBody("62BC03FFEE20634A600400", "62BC06000000002D0200");
        ok("body: BC06 b4=2D brake, b5=02 turnL", t6.brake && t6.turnL && !t6.turnR);
        ok("body: BC06 b5=01 turnR", ObdParse.parseBody("62BC03FFEE20634A600400", "62BC06000000000001").turnR);
        ok("body: 7F2231 invalid", !ObdParse.parseBody("7F2231", null).valid);
        ok("body: raw03 giữ payload", n.raw03 != null && n.raw03.startsWith("FFEE"));
        ok("body: không đoán passOccupied/sunroof", !n.passOccupied && !n.passBelt && !n.sunroof);
        ok("body: ATSH 770/22BC03/22BC06 hợp lệ", ObdParse.isAllowedCommand("ATSH 770") && ObdParse.isAllowedCommand("22BC03") && ObdParse.isAllowedCommand("22BC06"));
        ok("body: 2E/27 vẫn bị chặn", !ObdParse.isAllowedCommand("2EBC03") && !ObdParse.isAllowedCommand("27BC03"));
        // BodyAlerts
        long T = 1000000;
        BodyState open = new BodyState(true, false, true, false, false, 0x10, true, false, false, false);
        BodyAlerts al = new BodyAlerts();
        eq("alert: cửa phụ mở đứng yên → im", al.update(open, 0, T).size(), 0);
        eq("alert: chạy 6 km/h → nói", al.update(open, 6, T + 1000).get(0), "Cửa phụ đang mở");
        eq("alert: không lặp trước 30 s", al.update(open, 60, T + 20000).size(), 0);
        eq("alert: nhắc sau 30 s", al.update(open, 60, T + 32000).size(), 1);
        eq("alert: nhắc lần 3", al.update(open, 60, T + 64000).size(), 1);
        eq("alert: tối đa 3 lần", al.update(open, 60, T + 100000).size(), 0);
        BodyState shut = new BodyState(true, false, false, false, false, 0, true, false, false, false);
        al.update(shut, 60, T + 101000);
        eq("alert: đóng rồi mở lại → nói lại", al.update(open, 60, T + 102000).size(), 1);
        BodyState trunkO = new BodyState(true, false, false, false, true, 0x80, true, false, false, false);
        eq("alert: cốp", new BodyAlerts().update(trunkO, 10, T).get(0), "Cốp đang mở");
        BodyState noBelt = new BodyState(true, false, false, false, false, 0, false, false, false, false);
        BodyAlerts ab = new BodyAlerts();
        eq("belt: vừa vượt 5 km/h → chưa nói", ab.update(noBelt, 6, T).size(), 0);
        eq("belt: 4 s → chưa", ab.update(noBelt, 6, T + 4000).size(), 0);
        eq("belt: 5 s → nói", ab.update(noBelt, 6, T + 5000).get(0), "Bạn chưa cài dây an toàn");
        eq("belt: chưa tới 60 s", ab.update(noBelt, 6, T + 30000).size(), 0);
        eq("belt: nhắc sau 60 s", ab.update(noBelt, 6, T + 66000).size(), 1);
        eq("belt: nhắc lần 3", ab.update(noBelt, 6, T + 130000).size(), 1);
        eq("belt: tối đa 3", ab.update(noBelt, 6, T + 200000).size(), 0);
        BodyAlerts ab2 = new BodyAlerts();
        ab2.update(noBelt, 4, T); eq("belt: 4 km/h (<5) không tính", ab2.update(noBelt, 4, T + 9000).size(), 0);
        BodyAlerts ab3 = new BodyAlerts();
        ab3.update(noBelt, 20, T); ab3.update(noBelt, 0, T + 3000);   // dừng → reset đếm liên tục
        eq("belt: ngắt quãng reset", ab3.update(noBelt, 20, T + 6000).size(), 0);
        ab3.update(shut, 20, T + 7000);
        eq("belt: cài dây thì dừng", ab3.update(shut, 20, T + 20000).size(), 0);
        BodyState tl = new BodyState(true, false, false, false, false, 0, true, true, false, false);
        BodyAlerts at = new BodyAlerts();
        at.update(tl, 50, T);
        eq("turn: 29 s chưa", at.update(tl, 50, T + 29000).size(), 0);
        eq("turn: 30 s + 50 km/h nói", at.update(tl, 50, T + 30000).get(0), "Xi nhan vẫn đang bật");
        eq("turn: 1 lần mỗi lần bật", at.update(tl, 50, T + 40000).size(), 0);
        BodyAlerts at2 = new BodyAlerts();
        at2.update(tl, 30, T);
        eq("turn: 30 km/h (<40) im", at2.update(tl, 30, T + 40000).size(), 0);
        eq("alert: body null im", new BodyAlerts().update(null, 80, T).size(), 0);
        eq("alert: invalid im", new BodyAlerts().update(BodyState.invalid(), 80, T).size(), 0);
        // ghế phụ / cửa sổ trời: mặc định TẮT
        ok("EXTRA_DECODED = true (2.1.34)", BodyAlerts.EXTRA_DECODED);
        BodyState bx = ObdParse.parseBody("62BC03000000004A65", null, "62BC0300000000F0C0".replace("BC03", "BC05"));
        ok("bx: ghế phụ có người", bx.passOccupied); ok("bx: dây phụ cài", bx.passBelt); ok("bx: capo", bx.hood); ok("bx: dây lái", !bx.belt);
        BodyState by = ObdParse.parseBody("62BC03000000004A60", null, "62BC050000000040 40".replace(" ", ""));
        ok("by: ghế phụ trống", !by.passOccupied); ok("by: dây phụ tháo", !by.passBelt); ok("by: capo đóng", !by.hood);
        eq("sunroof mở", String.valueOf(ObdParse.parseSunroof("62B00800000000000020")), "true");
        eq("sunroof đóng", String.valueOf(ObdParse.parseSunroof("62B00800000000000000")), "false");
        eq("sunroof thiếu", String.valueOf(ObdParse.parseSunroof("NO DATA")), "null");
        BodyState.SeatLatch sl = new BodyState.SeatLatch();
        ok("seat latch giữ", sl.update(true, T) && sl.update(false, T + 20000) && !sl.update(false, T + 31000));
        ok("fault: ghế phụ chưa dây khi chạy", new BodyState(true, false, false, false, false, 0, true, false, false, false, true, false, false, null).anyFault(true));
        BodyState ps = new BodyState(true, false, false, false, false, 0, true, false, false, false, true, false, true, null);
        BodyAlerts ap = new BodyAlerts(); ap.setExtraDecoded(false);
        ap.update(ps, 20, T);
        eq("pass: cờ tắt → im", ap.update(ps, 20, T + 6000).size(), 0);
        BodyAlerts ap2 = new BodyAlerts();
        ap2.setExtraDecoded(true);
        List<String> first = ap2.update(ps, 20, T);
        ok("sunroof: cờ bật → nói ngay", first.contains("Cửa sổ trời đang mở"));
        ok("sunroof: 1 lần", !ap2.update(ps, 20, T + 1000).contains("Cửa sổ trời đang mở"));
        eq("pass: 5 s → nhắc ghế phụ", ap2.update(ps, 20, T + 5000).contains("Ghế phụ chưa cài dây an toàn"), true);
        BodyState psb = new BodyState(true, false, false, false, false, 0, true, false, false, false, true, true, false, null);
        BodyAlerts ap3 = new BodyAlerts(); ap3.setExtraDecoded(true);
        ap3.update(psb, 20, T);
        eq("pass: đã cài dây → im", ap3.update(psb, 20, T + 9000).size(), 0);

        // 2.1.25: hazard BC05 + latch + cảnh báo + capo
        ok("bc05: F0 → hazardRaw", ObdParse.parseBody("62BC03FFEE20634A600400", null, "62BC0500000000F0").hazardRaw);
        ok("bc05: 50 (xi nhan trái) → không", !ObdParse.parseBody("62BC03FFEE20634A600400", null, "62BC0500000000" + "50").hazardRaw);
        ok("bc05: A0 (xi nhan phải) → không", !ObdParse.parseBody("62BC03FFEE20634A600400", null, "62BC0500000000A0").hazardRaw);
        ok("bc05: thiếu → không", !ObdParse.parseBody("62BC03FFEE20634A600400", null, null).hazardRaw);
        ok("bc05: 22BC05 hợp lệ", ObdParse.isAllowedCommand("22BC05"));
        BodyState.HazardLatch hl = new BodyState.HazardLatch();
        ok("latch: chưa thấy → false", !hl.update(false, 1000));
        ok("latch: thấy F0 → true", hl.update(true, 2000));
        ok("latch: tắt nháy 1,0 s vẫn giữ", hl.update(false, 3000));
        ok("latch: 1,5 s vẫn giữ", hl.update(false, 3500));
        ok("latch: quá 1,5 s → false", !hl.update(false, 3501));
        BodyState hzB = new BodyState(true, false, false, false, false, 0, true, true, false, false, false, false, false, null, false, true, true, null);
        BodyState hzNoTurn = new BodyState(true, false, false, false, false, 0, true, false, false, false, false, false, false, null, false, true, true, null);
        BodyAlerts ah = new BodyAlerts();
        eq("hazard: +xi nhan +5 km/h → nói ngay", ah.update(hzB, 5, T).get(0), "Đèn khẩn cấp đang bật");
        eq("hazard: chưa 30 s im", ah.update(hzB, 50, T + 29000).size(), 0);
        ok("hazard: nhắc sau 30 s", ah.update(hzB, 50, T + 30000).contains("Đèn khẩn cấp đang bật"));
        ok("hazard: nhắc lần 3", ah.update(hzB, 50, T + 60000).contains("Đèn khẩn cấp đang bật"));
        ok("hazard: tối đa 3", !ah.update(hzB, 50, T + 120000).contains("Đèn khẩn cấp đang bật"));
        ah.update(shut, 50, T + 121000);
        ok("hazard: tắt rồi bật lại → nói lại", ah.update(hzB, 50, T + 122000).contains("Đèn khẩn cấp đang bật"));
        eq("hazard: không xi nhan → im", new BodyAlerts().update(hzNoTurn, 80, T).size(), 0);
        eq("hazard: 0 km/h → im", new BodyAlerts().update(hzB, 0, T).size(), 0);
        eq("hazard: 4 km/h → im", new BodyAlerts().update(hzB, 4, T).size(), 0);
        ok("fault: hazard → có lỗi", hzNoTurn.anyFault(false));
        ok("fault: xe ổn → không", !shut.anyFault(true));
        ok("fault: chưa cài dây khi chạy", noBelt.anyFault(true) && !noBelt.anyFault(false));
        BodyState hoodB = new BodyState(true, false, false, false, false, 0, true, false, false, false, false, false, false, null, true, false, false, null);
        eq("hood: cờ tắt → im", offAlerts().update(hoodB, 30, T).size(), 0);
        BodyAlerts ahd = new BodyAlerts(); ahd.setExtraDecoded(true);
        eq("hood: cờ bật + 30 km/h → nói", ahd.update(hoodB, 30, T).get(0), "Nắp capo chưa đóng chặt");
        eq("hood: 0 km/h → im", ahd.update(hoodB, 0, T + 1000).size() + (new BodyAlerts().update(hoodB, 0, T).size()), 0);

        System.out.println(fail == 0 ? "ALL PASS" : ("FAILED: " + fail));
        System.exit(fail == 0 ? 0 : 1);
    }
    static BodyAlerts offAlerts() { BodyAlerts a = new BodyAlerts(); a.setExtraDecoded(false); return a; }
}

import java.io.File;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import com.lamslab.launcher.CarProfile;
import com.lamslab.launcher.MiniJson;
import com.lamslab.launcher.ObdParse;

/** 2.3.23: kiểm hồ sơ xe JSON (chạy từ thư mục gốc dự án: đọc assets/cars/kia-seltos-2021.json). */
public class CarProfileTest {
    static int pass, fail;

    static void ok(String name, boolean cond) {
        if (cond) pass++;
        else { fail++; System.out.println("FAIL " + name); }
    }

    static void eq(String name, Object got, Object exp) {
        if ((got == null && exp == null) || (got != null && got.equals(exp))) pass++;
        else { fail++; System.out.println("FAIL " + name + ": got=" + got + " exp=" + exp); }
    }

    static String read(String path) throws Exception { return new String(Files.readAllBytes(new File(path).toPath()), "UTF-8"); }

    static final String[] SELTOS_IDS = {
        "SELTOS_ATF_T", "SELTOS_ATF_T_7E1", "SELTOS_BATTERY_SOC", "SELTOS_BATTERY_V", "SELTOS_BELT_RL", "SELTOS_BELT_RM", "SELTOS_BELT_RR",
        "SELTOS_BRAKE_P_V2", "SELTOS_CALC_OIL_T", "SELTOS_DOOR_FL", "SELTOS_DOOR_FR", "SELTOS_DOOR_RL", "SELTOS_DOOR_RR", "SELTOS_EIT", "SELTOS_EOT",
        "SELTOS_FL_INVALID", "SELTOS_FR_INVALID", "SELTOS_GEAR_R", "SELTOS_HANDBRAKE", "SELTOS_HL_HIGH", "SELTOS_HOOD",
        "SELTOS_INJ_DUR_1", "SELTOS_INJ_DUR_2", "SELTOS_INJ_DUR_3", "SELTOS_INJ_DUR_4",
        "SELTOS_KNOCK_RETARD_1", "SELTOS_KNOCK_RETARD_2", "SELTOS_KNOCK_RETARD_3", "SELTOS_KNOCK_RETARD_4",
        "SELTOS_MISFIRES_C1_CUR", "SELTOS_MISFIRES_C2_CUR", "SELTOS_MISFIRES_C3_CUR", "SELTOS_MISFIRES_C4_CUR",
        "SELTOS_PARKING_SENS_REAR", "SELTOS_PARKING_SENS_REAR_CENTER", "SELTOS_RL_INVALID", "SELTOS_RPM", "SELTOS_RPM_7E5", "SELTOS_RR_INVALID",
        "SELTOS_STEER_ANGLE_V2", "SELTOS_TEMP_EXT", "SELTOS_TEMP_INT", "SELTOS_TORQUE_CONVERTER_SLIP",
        "SELTOS_TP_FL", "SELTOS_TP_FR", "SELTOS_TP_RL", "SELTOS_TP_RR", "SELTOS_TRUNK", "SELTOS_TT_FL", "SELTOS_TT_FR", "SELTOS_TT_RL", "SELTOS_TT_RR",
        "SELTOS_VPWR", "SELTOS_WHEEL_ANGLE_ABS"};
    static final String[] OB_KEYS = {"door_fl", "door_fr", "door_rl", "door_rr", "hood", "trunk", "handbrake", "lock_fl", "gear_r", "head_high",
        "belt_rl", "belt_rm", "belt_rr", "oil_temp", "oil_temp_calc", "intake_temp", "cabin_temp", "outside_temp", "batt_soc", "batt_v", "rpm", "atf_temp",
        "tc_slip", "brake_pressure", "steer_angle", "park_sens_rear", "park_sens_rear_center", "tp_fl", "tp_fr", "tp_rl", "tp_rr",
        "tp_fl_invalid", "tp_fr_invalid", "tp_rl_invalid", "tp_rr_invalid", "tt_fl", "tt_fr", "tt_rl", "tt_rr",
        "misfire_1", "misfire_2", "misfire_3", "misfire_4", "knock_1", "knock_2", "knock_3", "knock_4", "inj_dur_1", "inj_dur_2", "inj_dur_3", "inj_dur_4"};

    public static void main(String[] a) throws Exception {
        String good = read("assets/" + CarProfile.ASSET_PATH);

        // ---- MiniJson ----
        Object o = MiniJson.parse(" {\"a\":[1,2.5,\"x\\n\\u0041\",true,false,null],\"b\":{}} ");
        ok("minijson object", o instanceof java.util.Map);
        eq("minijson string", ((List<?>) ((java.util.Map<?, ?>) o).get("a")).get(2), "x\nA");
        eq("minijson number", ((List<?>) ((java.util.Map<?, ?>) o).get("a")).get(1), Double.valueOf(2.5));
        String[] badJson = {"", "{", "{\"a\":}", "[1,]", "{\"a\":1}x", "\"abc", "{'a':1}", "[01]", "nul"};
        for (String b : badJson) {
            boolean threw = false;
            try { MiniJson.parse(b); } catch (IllegalArgumentException e) { threw = true; }
            ok("minijson reject " + b, threw);
        }

        // ---- hồ sơ assets ----
        eq("assets validate", CarProfile.validate(good), null);
        CarProfile p = CarProfile.parse(good);
        eq("id", p.id(), "kia-seltos-2021");
        ok("version", p.version().length() > 0);
        ok("name", p.name().length() > 0);
        eq("load assets", CarProfile.load(good, null), null);
        eq("current is assets", CarProfile.get().id(), "kia-seltos-2021");

        // mọi lệnh/header trong hồ sơ qua isAllowedCommand
        String[] reqs = {"body", "body_bc06", "body_bc05", "lock", "lights_bc09", "sunroof", "lights", "mirror", "wiper", "lux", "washer",
            "cluster", "cluster_b001", "cluster_b003", "engine_e001", "tcu", "mdps"};
        for (String r : reqs) {
            ok("cmd allowed " + r, ObdParse.isAllowedCommand(p.cmd(r)) && p.cmd(r).length() >= 4 && !p.cmd(r).startsWith("AT"));
            ok("hdr 3 hex " + r, p.hdr(r).matches("[0-9A-F]{3}"));
            eq("did " + r, p.did(r), p.cmd(r).substring(2));
        }
        String[] plans = {"raw_plan", "probe_plan", "journey_plan"};
        for (String k : plans) {
            String[][] pl = p.plan(k);
            ok("plan not empty " + k, pl.length > 0);
            for (String[] g : pl) {
                ok("plan hdr " + k + g[0], g[0].matches("[0-9A-F]{3}") && ObdParse.isAllowedCommand("ATSH " + g[0]));
                for (int i = 1; i < g.length; i++) ok("plan cmd " + k + g[i], ObdParse.isAllowedCommand(g[i]) && !g[i].startsWith("AT") && !g[i].startsWith("10") && !g[i].startsWith("3E"));
            }
        }
        for (String c : p.list("hvac_cmds")) ok("hvac allowed " + c, ObdParse.isAllowedCommand(c));
        ok("plan is a copy", p.plan("raw_plan") != p.plan("raw_plan") && p.plan("raw_plan")[0] != p.plan("raw_plan")[0]);
        ok("stopped only 7D1", p.stoppedOnlyHdr("7d1") && p.stoppedOnlyHdr("7D4") && !p.stoppedOnlyHdr("7E0") && !p.stoppedOnlyHdr(null));
        eq("raw_plan == ObdParse.RAW_PLAN", java.util.Arrays.deepToString(p.plan("raw_plan")), java.util.Arrays.deepToString(ObdParse.RAW_PLAN));
        eq("periodMs lights", p.periodMs("lights", 99), 2000L);
        eq("periodMs missing → def", p.periodMs("mdps", 7777), 7777L);
        eq("hdr unknown", p.hdr("nope"), "");

        // ---- ob(): đủ tên ----
        Set<String> all = new HashSet<String>();
        for (String k : OB_KEYS) { for (String id : p.obAll(k)) all.add(id); ok("ob first " + k, p.ob(k).length() > 0 && p.ob(k).equals(p.obAll(k)[0])); }
        int missing = 0;
        for (String id : SELTOS_IDS) if (!all.contains(id)) { missing++; System.out.println("FAIL ob thiếu " + id); }
        eq("ob đủ tên SELTOS (" + SELTOS_IDS.length + ")", missing, 0);
        eq("ob unknown", p.ob("khong-co"), "");
        eq("obAll unknown", p.obAll("khong-co").length, 0);
        eq("ob batt_v first", p.ob("batt_v"), "SELTOS_BATTERY_V");
        eq("obAll batt_v", p.obAll("batt_v")[1], "SELTOS_VPWR");

        // ---- th()/car() ----
        eq("th oil_warn", p.th("oil_warn_c", -1), 110.0);
        eq("th oil_crit", p.th("oil_crit_c", -1), 125.0);
        eq("th ltft", p.th("ltft_warn_pct", -1), 8.0);
        eq("th lux_bright", p.th("lux_bright", -1), 60.0);
        eq("th default", p.th("khong_co", 42.5), 42.5);
        eq("car tank", p.car("tank_l", -1), 50.0);
        eq("car dte_k", p.car("dte_k", -1), 1.139);
        eq("car default", p.car("khong_co", 3.0), 3.0);
        eq("gear ratios", p.gearRatios().length, 6);
        eq("gear ratio 0", p.gearRatios()[0], 154.0);

        // ---- giải mã mẫu ----
        eq("door_fl", p.bool("door_fl", "62BC03000000002000"), Boolean.TRUE);
        eq("byteIdx/mask", p.byteIdx("door_rl") * 1000 + p.mask("door_rl"), 4001);
        eq("valueMask folding", p.valueMask("mirror_motion", "folding"), 0x40);
        eq("valueMask opening", p.valueMask("mirror_motion", "opening"), 0x80);
        eq("bool missing", p.bool("door_fl", "NO DATA"), null);
        eq("num oil", p.num("oil_temp", "62E001" + zeros(34) + "A0"), 0xA0 * 0.75 - 48.0);
        eq("enum selector", p.enumStr("selector", "6201A0" + zeros(20) + "09"), "N");
        eq("enum selector default", p.enumStr("selector", "6201A0" + zeros(20) + "0C"), "");   // 12 chưa khai → rỗng (10 nay là R)


        // ---- 2.3.24 (T04): khoá mới đọc đúng giá trị cũ ----
        eq("car rpm_max", p.car("rpm_max", -1), 7000.0);
        eq("car rpm_warn", p.car("rpm_warn", -1), 5500.0);
        eq("car redline_rpm", p.car("redline_rpm", -1), 6500.0);
        eq("car engine_l", p.car("engine_l", -1), 1.591);
        eq("car ve", p.car("ve", -1), 0.85);
        eq("engines names", java.util.Arrays.toString(p.engineNames()), "[1.6, 1.5, 1.4 Turbo]");
        eq("engines l", java.util.Arrays.toString(p.engineL()), "[1.591, 1.497, 1.353]");
        eq("th coolant_warn", p.th("coolant_warn_c", -1), 100.0);
        eq("th coolant_crit", p.th("coolant_crit_c", -1), 105.0);
        eq("th coolant_view_danger", p.th("coolant_view_danger_c", -1), 110.0);
        eq("th coolant_view_warn", p.th("coolant_view_warn_c", -1), 102.0);
        eq("th coolant_view_cold", p.th("coolant_view_cold_c", -1), 50.0);
        eq("th atf_min", p.th("atf_min_c", -1), 100.0);
        eq("th rpm_hi", p.th("rpm_hi", -1), 3500.0);
        eq("th rpm_hi_cold", p.th("rpm_hi_cold", -1), 2500.0);
        eq("th cold_c", p.th("cold_c", -1), 60.0);
        eq("th cold_rpm", p.th("cold_rpm", -1), 3000.0);
        eq("th cold_load", p.th("cold_load", -1), 70.0);
        eq("period cluster", p.periodMs("cluster", -1), 20000L);
        eq("period cluster nofix", p.periodMs("cluster", "nofix", -1), 600000L);
        eq("period oil", p.periodMs("engine_e001", -1), 60000L);
        eq("period oil moving", p.periodMs("engine_e001", "moving", -1), 90000L);
        eq("period body", p.periodMs("body", -1), 1000L);
        eq("period hvac", p.periodMs("hvac", -1), 5000L);
        eq("period kind missing → def", p.periodMs("body", "moving", 4321), 4321L);
        eq("hvac hdr", p.hdr("hvac"), "7B3");
        eq("obdb group tpms by hdr+did", p.obdbGroup("X", "7A0", "C00B", 3), 0);
        eq("obdb group tpms by id", p.obdbGroup("SELTOS_TP_FL", "", "", 3), 0);
        eq("obdb group brake", p.obdbGroup("SELTOS_BRAKE_P_V2", "7D1", "0101", 3), 1);
        eq("obdb group body 7A0", p.obdbGroup("ZZZ", "7A0", "B00D", 3), 2);
        eq("obdb group hvac", p.obdbGroup("ZZZ", "7B3", "0100", 3), 5);
        eq("obdb group atf", p.obdbGroup("SELTOS_ATF_T", "7E1", "01A0", 3), 4);
        eq("obdb group volt", p.obdbGroup("SELTOS_VPWR", "7E0", "E001", 3), 6);
        eq("obdb group default", p.obdbGroup("SELTOS_EOT", "7E0", "E001", 3), 3);
        eq("obdb group order: 7D4 STEER before body", p.obdbGroup("SELTOS_DOOR_FL", "7D4", "0101", 3), 1);
        eq("wizard_fast groups", p.plan("wizard_fast").length, 5);
        eq("wizard_fast 770 first", p.plan("wizard_fast")[0][0], "770");
        eq("wizard_m22 groups", p.plan("wizard_m22").length, 3);
        eq("wizard_scan groups", p.wizardScan().length, 3);
        eq("wizard_scan 7A0 count", p.wizardScan()[0].length, 1 + 32 + 15);
        eq("wizard_scan first DID", p.wizardScan()[0][1], "B001");
        eq("safe_while_driving", java.util.Arrays.toString(p.list("safe_while_driving")), "[7A0, 770, 7B3, 7C6]");
        eq("didscan_kwp_hdrs", java.util.Arrays.toString(p.list("didscan_kwp_hdrs")), "[7E0, 7E1]");
        eq("didscan_ranges n", p.ranges("didscan_ranges").length, 5);
        eq("didscan_ranges B0", p.ranges("didscan_ranges")[1][0], 0xB000);
        eq("cluster_ext_dids", p.ranges("cluster_ext_dids")[0][1], 0xB1FF);
        // hồ sơ cũ (2.3.23) không khai mục mới → thừa hưởng từ mặc định (giữ hành vi cũ)
        {
            int a1 = good.indexOf("\"engines\": ["), a2 = good.indexOf("\"requests\": {");
            int b1 = good.indexOf("\"obdb_groups\": ["), b2 = good.indexOf("\"raw_plan\": [");
            ok("lean cut idx", a1 > 0 && a2 > a1 && b1 > 0 && b2 > b1);
            String lean = good.substring(0, a1) + good.substring(a2, b1) + good.substring(b2);
            lean = lean.replace(",\n    \"rpm_max\": 7000, \"rpm_warn\": 5500, \"redline_rpm\": 6500,\n    \"engine_l\": 1.591, \"ve\": 0.85", "");
            CarProfile lp = CarProfile.parse(lean);
            eq("lean inherits engines", java.util.Arrays.toString(lp.engineNames()), "[1.6, 1.5, 1.4 Turbo]");
            eq("lean inherits obdb_groups", lp.obdbGroup("SELTOS_TP_FL", "", "", 3), 0);
            eq("lean inherits wizard_fast", lp.plan("wizard_fast").length, 5);
            eq("lean inherits wizard_scan", lp.wizardScan().length, 3);
            eq("lean inherits safe_while_driving", lp.list("safe_while_driving").length, 4);
            eq("lean inherits didscan_ranges", lp.ranges("didscan_ranges").length, 5);
            eq("lean inherits hvac", lp.hdr("hvac"), "7B3");
            // khai mảng rỗng = tắt (không thừa hưởng)
            CarProfile off = CarProfile.parse(lean.replace("\"requests\": {", "\"engines\": [], \"obdb_groups\": [], \"wizard_scan\": [], \"requests\": {"));
            eq("empty engines = none", off.engineNames().length, 0);
            eq("empty obdb_groups = default", off.obdbGroup("SELTOS_TP_FL", "", "", 3), 3);
            eq("empty wizard_scan = none", off.wizardScan().length, 0);
        }

        // ---- hồ sơ xấu bị loại ----
        String[][] bads = {
            {"22BC03", "2EBC03"}, {"22BC03", "1003"}, {"22BC03", "ATZ"}, {"22BC03", "10 03"}, {"22BC03", "3E00"}, {"22BC03", "27BC03"},
            {"\"hdr\": \"770\", \"cmd\": \"22BC03\"", "\"hdr\": \"7X0\", \"cmd\": \"22BC03\""},
            {"\"hdr\": \"770\", \"cmd\": \"22BC03\"", "\"hdr\": \"7700\", \"cmd\": \"22BC03\""},
            {"\"hdr\": \"770\", \"cmd\": \"22BC03\"", "\"hdr\": \"77\", \"cmd\": \"22BC03\""},
            {"[\"7B3\", \"220100\", \"220101\", \"220102\"],\n    [\"7A0\", \"220100\", \"220101\"]", "[\"7B3\", \"220100\", \"2E0101\", \"220102\"],\n    [\"7A0\", \"220100\", \"220101\"]"},
            {"\"schema\": 1", "\"schema\": 2"},
            {"\"req\": \"body\", \"byte\": 4, \"mask\": \"0x20\"", "\"req\": \"khong-co\", \"byte\": 4, \"mask\": \"0x20\""},
            {"\"raw_stopped_only\": [\"7D1\", \"7D4\"]", "\"raw_stopped_only\": [\"7D1\", \"ATSH\"]"},
            {"\"hvac_cmds\": [\"220100\", \"220101\", \"220102\"]", "\"hvac_cmds\": [\"220100\", \"3101\"]"},
            // 2.3.23 (review): thiếu request/tín hiệu/ngưỡng code dùng, số liệu xe ngoài khoảng → loại
            {"\"cluster\":", "\"cluster_x\":"},
            {"\"body\":", "\"body_x\":"},
            {"\"lights\":", "\"lights_x\":"},
            {"\"door_rl\":", "\"door_rl_x\":"},
            {"\"handbrake\":      {\"req\": \"body\", \"byte\": 4, \"mask\": \"0x40\",", "\"handbrake\":      {\"req\": \"body\", \"byte\": 4,"},
            {"\"folding\": \"0x40\", ", ""},
            {"\"lux_dark\": 36", "\"lux_dark_x\": 36"},
            {"\"lux_bright\": 60", "\"lux_bright\": 300"},
            {"\"tank_l\": 50", "\"tank_l\": -5"},
            {"\"dte_k\": 1.139", "\"dte_k\": 0"},
            {"\"raw_plan\":", "\"raw_plan_x\":"},
            // 2.3.24 (T04): mục mới sai → loại cả hồ sơ
            {"[\"7A0\", \"770\", \"7B3\", \"7C6\"]", "[\"7A0\", \"7D1\", \"7B3\", \"7C6\"]"},
            {"\"safe_while_driving\": [\"7A0\"", "\"safe_while_driving\": [\"7E0\", \"7A0\""},
            {"\"safe_while_driving\": [\"7A0\"", "\"safe_while_driving\": [\"7B1\", \"7A0\""},
            {"\"safe_while_driving\": [\"7A0\"", "\"safe_while_driving\": [\"7X0\", \"7A0\""},
            {"{\"hdr\": \"7A0\", \"ranges\"", "{\"hdr\": \"7A00\", \"ranges\""},
            {"[\"0xB001\", \"0xB020\"]", "[\"0xB020\", \"0xB001\"]"},
            {"[\"0xB001\", \"0xB020\"]", "[\"0xB001\", \"0x1B020\"]"},
            {"[\"0xB000\", \"0xB1FF\"]", "[\"0xB000\", \"0xB3FF\"]"},
            {"\"22BC01\", \"22BC03\"", "\"22BC01\", \"2EBC03\""},
            {"\"22BC01\", \"22BC03\"", "\"22BC01\", \"1003\""},
            {"\"wizard_m22\": [\n    [\"7A0\"", "\"wizard_m22\": [\n    [\"ZZ0\""},
            {"\"hdr_did\": [[\"7A0\", \"C00\"]]", "\"hdr_did\": [[\"7A0\", \"XYZ\"]]"},
            {"\"hdr\": [\"7D1\", \"7D4\"], \"id_contains\"", "\"hdr\": [\"7D1\", \"7DD4\"], \"id_contains\""},
            {"\"group\": 6,", "\"group\": 66,"},
            {"{\"name\": \"1.6\", \"l\": 1.591}", "{\"name\": \"1.6\", \"l\": 91}"},
            {"\"period_nofix_ms\": 600000", "\"period_nofix_ms\": 5"},
            {"\"period_moving_ms\": 90000", "\"period_moving_ms\": \"x\""},
            {"\"rpm_warn\": 5500", "\"rpm_warn\": 9500"},
            {"\"redline_rpm\": 6500", "\"redline_rpm\": 500"},
            {"\"engine_l\": 1.591", "\"engine_l\": 0"},
            {"\"coolant_warn_c\": 100", "\"coolant_warn_c\": 120"},
            {"\"cold_load\": 70", "\"cold_load\": 700"},
            {"\"period_ms\": 1000", "\"period_ms\": 100"},
            {"\"wizard_fast\": [\n    [\"770\", \"22BC01\"", "\"wizard_fast\": [\n    [\"770\", \"2101\""},
        };
        for (int i = 0; i < bads.length; i++) {
            ok("bad pattern present " + i, good.contains(bads[i][0]));
            String bad = good.replace(bads[i][0], bads[i][1]);
            ok("bad validate " + i, CarProfile.validate(bad) != null);
            boolean threw = false;
            try { CarProfile.parse(bad); } catch (IllegalArgumentException e) { threw = true; }
            ok("bad parse throws " + i, threw);
            String why = CarProfile.load(good, bad);
            ok("bad load returns reason " + i, why != null && why.length() > 0);
            eq("bad load keeps assets " + i, CarProfile.get().version(), p.version());
        }
        ok("not json", CarProfile.validate("hello") != null);
        ok("null json", CarProfile.validate(null) != null);

        // ---- load(): override hợp lệ thắng assets ----
        String over = good.replaceFirst("\"version\": \"[^\"]+\"", "\"version\": \"OVR-1\"");
        ok("override differs", !over.equals(good));
        eq("load override ok", CarProfile.load(good, over), null);
        eq("override active", CarProfile.get().version(), "OVR-1");
        CarProfile.load(good, null);
        eq("back to assets", CarProfile.get().version(), p.version());

        // ---- installOverride / clearOverride ----
        File dir = Files.createTempDirectory("carprof").toFile();
        try {
            String bad = good.replace("22BC03", "ATZ");
            String why = CarProfile.installOverride(dir, bad);
            ok("install bad rejected", why != null);
            ok("install bad writes nothing", new File(dir, CarProfile.OVERRIDE_FILE).length() == 0 && !new File(dir, CarProfile.OVERRIDE_FILE).exists());
            ok("install bad no tmp", !new File(dir, CarProfile.OVERRIDE_FILE + ".tmp").exists());
            eq("install bad keeps current", CarProfile.get().version(), p.version());
            eq("install ok", CarProfile.installOverride(dir, over), null);
            ok("install wrote file", new File(dir, CarProfile.OVERRIDE_FILE).isFile());
            eq("install file content", read(new File(dir, CarProfile.OVERRIDE_FILE).getPath()), over);
            ok("install no tmp left", !new File(dir, CarProfile.OVERRIDE_FILE + ".tmp").exists());
            eq("install sets current", CarProfile.get().version(), "OVR-1");
            // ghi đè lần 2 (tệp đã tồn tại)
            String over2 = good.replaceFirst("\"version\": \"[^\"]+\"", "\"version\": \"OVR-2\"");
            eq("install again", CarProfile.installOverride(dir, over2), null);
            eq("install again content", read(new File(dir, CarProfile.OVERRIDE_FILE).getPath()), over2);
            // lỗi sau thành công: tệp cũ giữ nguyên
            ok("install bad after ok rejected", CarProfile.installOverride(dir, "{}") != null);
            eq("file intact after bad", read(new File(dir, CarProfile.OVERRIDE_FILE).getPath()), over2);
            CarProfile.clearOverride(dir);
            ok("clear removes file", !new File(dir, CarProfile.OVERRIDE_FILE).exists());
            eq("clear back to assets", CarProfile.get().version(), p.version());
            // 2.3.24: install → clear lần nữa (không còn tệp → vẫn về assets, không ném)
            eq("reinstall ok", CarProfile.installOverride(dir, over), null);
            eq("reinstall active", CarProfile.get().version(), "OVR-1");
            CarProfile.clearOverride(dir);
            ok("clear2 removes file", !new File(dir, CarProfile.OVERRIDE_FILE).exists());
            eq("clear2 back to assets", CarProfile.get().version(), p.version());
            CarProfile.clearOverride(dir);
            eq("clear w/o file ok", CarProfile.get().version(), p.version());
        } finally {
            File[] fs = dir.listFiles();
            if (fs != null) for (File f : fs) f.delete();
            dir.delete();
        }

        System.out.println("CarProfileTest: " + pass + " pass, " + fail + " fail");
        if (fail > 0) System.exit(1);
    }

    static String zeros(int nBytes) {
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < nBytes; i++) b.append("00");
        return b.toString();
    }
}

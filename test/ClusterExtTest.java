import com.lamslab.launcher.ClusterExt;
import com.lamslab.launcher.ObdParse;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public class ClusterExtTest {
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

    static boolean hasMatch(List<ClusterExt.Match> list, String did, int bix, int len, String formula) {
        for (ClusterExt.Match m : list) {
            if (did.equals(m.did) && m.bix == bix && m.len == len && formula.equals(m.formula)) {
                return true;
            }
        }
        return false;
    }

    public static void main(String[] args) {
        // ========== 1. Kế hoạch lệnh hằng số chỉ chứa lệnh cho phép ==========
        List<String> dids = ClusterExt.didCommands();
        eq("did count B000..B1FF", dids.size(), 512);
        eq("first did", dids.get(0), "22B000");
        eq("last did", dids.get(dids.size() - 1), "22B1FF");

        List<String> plan = ClusterExt.planCommands();
        ok("plan non-empty", plan.size() == 517);
        eq("plan[0] ATSH 7C6", plan.get(0), "ATSH 7C6");
        eq("plan[1] ATCRA 7CE", plan.get(1), "ATCRA 7CE");
        eq("plan[2] 1003", plan.get(2), "1003");
        eq("plan[3] 3E80", plan.get(3), "3E80");
        eq("plan last 1001", plan.get(plan.size() - 1), "1001");
        ok("tester present interval <= 2s", ClusterExt.TESTER_PRESENT_MS > 0 && ClusterExt.TESTER_PRESENT_MS <= 2000L);

        boolean allPlanOk = true;
        for (String c : plan) {
            if (!ClusterExt.isClusterExtCommand(c)) {
                allPlanOk = false;
                System.out.println("FAIL plan cmd rejected: " + c);
            }
        }
        ok("every command in plan passes isClusterExtCommand", allPlanOk);

        // ========== 2. isClusterExtCommand chỉ chấp nhận đúng tập 7C6 ==========
        ok("allow ATSH 7C6", ClusterExt.isClusterExtCommand("ATSH 7C6"));
        ok("allow ATCRA 7CE", ClusterExt.isClusterExtCommand("ATCRA 7CE"));
        ok("allow 1003", ClusterExt.isClusterExtCommand("1003"));
        ok("allow 10 03", ClusterExt.isClusterExtCommand("10 03"));
        ok("allow 3E80", ClusterExt.isClusterExtCommand("3E80"));
        ok("allow 1001", ClusterExt.isClusterExtCommand("1001"));
        ok("allow 22B000", ClusterExt.isClusterExtCommand("22B000"));
        ok("allow 22B0FF", ClusterExt.isClusterExtCommand("22B0FF"));
        ok("allow 22B100", ClusterExt.isClusterExtCommand("22B100"));
        ok("allow 22B1FF", ClusterExt.isClusterExtCommand("22B1FF"));

        ok("reject null", !ClusterExt.isClusterExtCommand(null));
        ok("reject empty", !ClusterExt.isClusterExtCommand(""));
        ok("reject ATSH 7E0", !ClusterExt.isClusterExtCommand("ATSH 7E0"));
        ok("reject ATSH 7DF", !ClusterExt.isClusterExtCommand("ATSH 7DF"));
        ok("reject ATSH 770", !ClusterExt.isClusterExtCommand("ATSH 770"));
        ok("reject ATCRA 7E8", !ClusterExt.isClusterExtCommand("ATCRA 7E8"));
        ok("reject ATAR", !ClusterExt.isClusterExtCommand("ATAR"));
        ok("reject ATZ", !ClusterExt.isClusterExtCommand("ATZ"));
        ok("reject 1002", !ClusterExt.isClusterExtCommand("1002"));
        ok("reject 1004", !ClusterExt.isClusterExtCommand("1004"));
        ok("reject 3E00", !ClusterExt.isClusterExtCommand("3E00"));
        ok("reject 22AFFF", !ClusterExt.isClusterExtCommand("22AFFF"));
        ok("reject 22B200", !ClusterExt.isClusterExtCommand("22B200"));
        ok("reject 22F190", !ClusterExt.isClusterExtCommand("22F190"));
        ok("reject 2EB002 write", !ClusterExt.isClusterExtCommand("2EB00201"));
        ok("reject 2701 security", !ClusterExt.isClusterExtCommand("2701"));
        ok("reject 04 clear", !ClusterExt.isClusterExtCommand("04"));
        ok("reject 010D", !ClusterExt.isClusterExtCommand("010D"));
        ok("reject CR injection", !ClusterExt.isClusterExtCommand("1003\r2EB002"));
        ok("reject LF injection", !ClusterExt.isClusterExtCommand("22B000\n04"));

        // ========== 3. Whitelist chung ObdParse.isAllowedCommand KHÔNG đổi ==========
        ok("ObdParse blocks 1003", !ObdParse.isAllowedCommand("1003"));
        ok("ObdParse blocks 10 03", !ObdParse.isAllowedCommand("10 03"));
        ok("ObdParse allows 1001", ObdParse.isAllowedCommand("1001"));
        ok("ObdParse allows 3E80", ObdParse.isAllowedCommand("3E80"));
        ok("ObdParse allows 22B000", ObdParse.isAllowedCommand("22B000"));
        ok("ObdParse blocks 04", !ObdParse.isAllowedCommand("04"));

        // ========== 4. Phản hồi phiên mở rộng & NRC dừng ==========
        ok("pos 50 03", ClusterExt.isPositiveExtSession("50 03 00 32 01 F4"));
        ok("pos 7CE 06 50 03", ClusterExt.isPositiveExtSession("7CE 06 50 03 00 32 01 F4"));
        ok("neg 7F 10 11", !ClusterExt.isPositiveExtSession("7F 10 11"));
        ok("neg 50 01", !ClusterExt.isPositiveExtSession("50 01 00 32 01 F4"));
        ok("neg NO DATA", !ClusterExt.isPositiveExtSession("NO DATA"));

        eq("nrc 7F 10 11", ClusterExt.extractNrc("7F 10 11"), "11");
        eq("nrc 7F 22 31", ClusterExt.extractNrc("7F 22 31"), "31");
        eq("nrc 7F 22 33", ClusterExt.extractNrc("7F 22 33"), "33");
        eq("nrc 7F 22 7F", ClusterExt.extractNrc("7F 22 7F"), "7F");
        eq("nrc positive null", ClusterExt.extractNrc("62 B0 02 11 22"), null);

        ok("stop nrc 7F", ClusterExt.isStopNrc("7F"));
        ok("stop nrc 11", ClusterExt.isStopNrc("11"));
        ok("stop nrc 12", ClusterExt.isStopNrc("12"));
        ok("stop nrc 33", ClusterExt.isStopNrc("33"));
        ok("continue nrc 31", !ClusterExt.isStopNrc("31"));
        ok("continue nrc 22", !ClusterExt.isStopNrc("22"));

        eq("extract single payload",
                ClusterExt.extractDidPayloadHex("22B005", "62 B0 05 00 01 02 62 03 D4"),
                "0001026203D4");
        eq("extract multiframe payload",
                ClusterExt.extractDidPayloadHex("22B002", "00E\r0: 62 B0 02 11 22 33\r1: 44 55 66 >"),
                "112233445566");
        eq("extract negative null",
                ClusterExt.extractDidPayloadHex("22B005", "7F 22 31"),
                null);

        // ========== 5. findMatches trên payload giả ==========
        // avg = 9.8 L/100km:
        //   byte 3 (bix=24, len=8): 0x62 = 98 -> avg_x10 = 9.8
        //   byte 4..5 (bix=32, len=16): 0x03D4 = 980 -> avg_x100 = 9.80
        //   byte 6 (bix=48, len=8): 0x66 = 102 -> kml_x10 = 10.2 (100/9.8 = 10.204)
        //   byte 7..8 (bix=56, len=16): 0x019A = 410 -> dte_x1 = 410 km
        Map<String, String> mock = new LinkedHashMap<String, String>();
        mock.put("B005", "0001026203D466019A");
        // Little-endian test at B006: D4 03 (980 LE -> 9.80 avg_x100_le), 9A 01 (410 LE -> dte_x1_le)
        mock.put("B006", "D4039A01");

        List<ClusterExt.Match> ms = ClusterExt.findMatches(mock, 9.8, 410.0);
        ok("match B005 byte 3 avg_x10 (0x62=98)", hasMatch(ms, "B005", 24, 8, "avg_x10"));
        ok("match B005 byte 4..5 avg_x100 (0x03D4=980)", hasMatch(ms, "B005", 32, 16, "avg_x100"));
        ok("match B005 byte 6 kml_x10 (0x66=102)", hasMatch(ms, "B005", 48, 8, "kml_x10"));
        ok("match B005 byte 7..8 dte_x1 (0x019A=410)", hasMatch(ms, "B005", 56, 16, "dte_x1"));
        ok("match B006 byte 0..1 avg_x100_le (D403)", hasMatch(ms, "B006", 0, 16, "avg_x100_le"));
        ok("match B006 byte 2..3 dte_x1_le (9A01)", hasMatch(ms, "B006", 16, 16, "dte_x1_le"));

        // Kiểm tra dung sai ±1 đơn vị cuối cho avg = 9.8 (9.7=0x61, 9.9=0x63 khớp; 9.6=0x60, 10.0=0x64 loại)
        Map<String, String> tolMap = new LinkedHashMap<String, String>();
        tolMap.put("B010", "60616364FFFF0000");
        List<ClusterExt.Match> tolMs = ClusterExt.findMatches(tolMap, 9.8, Double.NaN);
        ok("tol 0x61 (9.7) matched", hasMatch(tolMs, "B010", 8, 8, "avg_x10"));
        ok("tol 0x63 (9.9) matched", hasMatch(tolMs, "B010", 16, 8, "avg_x10"));
        ok("tol 0x60 (9.6) rejected", !hasMatch(tolMs, "B010", 0, 8, "avg_x10"));
        ok("tol 0x64 (10.0) rejected", !hasMatch(tolMs, "B010", 24, 8, "avg_x10"));

        // Dung sai ±1 km cho DTE = 410 (409=0x0199, 411=0x019B khớp; 408=0x0198, 412=0x019C loại)
        Map<String, String> dteMap = new LinkedHashMap<String, String>();
        dteMap.put("B011", "01980199019B019C");
        List<ClusterExt.Match> dteMs = ClusterExt.findMatches(dteMap, Double.NaN, 410.0);
        ok("dte 409 matched", hasMatch(dteMs, "B011", 16, 16, "dte_x1"));
        ok("dte 411 matched", hasMatch(dteMs, "B011", 32, 16, "dte_x1"));
        ok("dte 408 rejected", !hasMatch(dteMs, "B011", 0, 16, "dte_x1"));
        ok("dte 412 rejected", !hasMatch(dteMs, "B011", 48, 16, "dte_x1"));

        // ========== 6. Sự kiện clu_ext JSON & calcResetAvgL100 ==========
        Map<String, Integer> neg = new LinkedHashMap<String, Integer>();
        neg.put("31", 510);
        String ev = ClusterExt.toEventJson(9.8, 410.0, mock, neg, ms, "ok");
        ok("json has type clu_ext", ev.contains("\"type\":\"clu_ext\""));
        ok("json has avg_l100", ev.contains("\"avg_l100\":9.80"));
        ok("json has dte", ev.contains("\"dte\":410.0"));
        ok("json has pos B005", ev.contains("\"B005\":\"0001026203D466019A\""));
        ok("json has neg 31", ev.contains("\"31\":510"));
        ok("json has matches", ev.contains("\"formula\":\"avg_x10\""));
        ok("json no NaN", !ev.contains("NaN"));

        String evNoDte = ClusterExt.toEventJson(9.8, Double.NaN, mock, neg, ms, "denied");
        ok("json null dte", evNoDte.contains("\"dte\":null"));

        near("reset avg 25km / 2.45L = 9.8", ClusterExt.calcResetAvgL100(25.0, 2.45), 9.8, 0.01);
        ok("reset avg < 0.5km -> NaN", Double.isNaN(ClusterExt.calcResetAvgL100(0.3, 0.05)));
        ok("reset avg 0L -> NaN", Double.isNaN(ClusterExt.calcResetAvgL100(10.0, 0.0)));

        System.out.println("ClusterExtTest: " + pass + " pass, " + fail + " fail");
        if (fail > 0) System.exit(1);
    }
}

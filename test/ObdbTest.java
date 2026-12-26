import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import com.lamslab.launcher.ObdParse;
import com.lamslab.launcher.ObdbDiff;
import com.lamslab.launcher.ObdbGlossary;
import com.lamslab.launcher.ObdbHeader;
import com.lamslab.launcher.ObdbPoller;
import com.lamslab.launcher.ObdbSignal;

public class ObdbTest {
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

    private static String readUtf8(String path) throws IOException {
        File f = new File(path);
        byte[] buf = new byte[(int) f.length()];
        FileInputStream in = new FileInputStream(f);
        try {
            int off = 0;
            while (off < buf.length) {
                int r = in.read(buf, off, buf.length - off);
                if (r < 0) break;
                off += r;
            }
        } finally {
            in.close();
        }
        return new String(buf, StandardCharsets.UTF_8);
    }

    public static void main(String[] args) throws Exception {
        // ========== 1. Decode tín hiệu OBDb (>= 12 ca) ==========
        // Ca 1: 8-bit unsigned + div=2 (SELTOS_FLI_VOL bix=32, len=8, div=2, nullmax=127.5)
        ObdbSignal sigFuel = new ObdbSignal("SELTOS_FLI_VOL", "Fuel level", "Fuel", "liters",
                new ObdbSignal.Fmt(32, 8, false, 1, 2, 0, false, Double.NaN, 127.5, Double.NaN, 127.5, null));
        byte[] plFuel = ObdbSignal.hexToBytes("E000000052AE0094B100");
        near("decode 1: fuel 0x52 -> 41.0 L", sigFuel.decode(plFuel), 41.0, 1e-9);

        // Ca 2: nullmax=127.5 với 0xFF -> NaN
        byte[] plFuelFF = ObdbSignal.hexToBytes("E0000000FFAE0094B100");
        ok("decode 2: fuel 0xFF nullmax 127.5 -> NaN", Double.isNaN(sigFuel.decode(plFuelFF)));

        // Ca 3: nullmin=0 (SELTOS_VPWR bix=40, len=8, div=12.8, nullmin=0)
        ObdbSignal sigVpwr = new ObdbSignal("SELTOS_VPWR", "Battery", "Battery", "volts",
                new ObdbSignal.Fmt(40, 8, false, 1, 12.8, 0, false, Double.NaN, 18.0, 0.0, Double.NaN, null));
        near("decode 3a: vpwr 0xAE -> 13.59375 V", sigVpwr.decode(plFuel), 174.0 / 12.8, 1e-6);
        ok("decode 3b: vpwr 0x00 nullmin=0 -> NaN", Double.isNaN(sigVpwr.decode(ObdbSignal.hexToBytes("E00000005200"))));

        // Ca 4: nullmin âm (add=-50, nullmin=-50)
        ObdbSignal sigTemp = new ObdbSignal("SELTOS_TT_FL", "Tire temp", "Tires", "celsius",
                new ObdbSignal.Fmt(0, 8, false, 1, 1, -50, false, -50, 205, -50, Double.NaN, null));
        ok("decode 4a: temp 0x00 -> -50 == nullmin -> NaN", Double.isNaN(sigTemp.decode(new byte[]{0x00})));
        near("decode 4b: temp 0x50 (80) -> 30 C", sigTemp.decode(new byte[]{0x50}), 30.0, 1e-9);

        // Ca 5: blsb=true 16-bit (little-endian)
        ObdbSignal sigBlsb16 = new ObdbSignal("GDI_IT", "Injection time", "Engine", "ms",
                new ObdbSignal.Fmt(8, 16, false, 1, 10, 0, true, 0, 6553.5, Double.NaN, Double.NaN, null));
        near("decode 5: blsb 16-bit 0x34 0x12 -> 0x1234/10 = 466.0",
                sigBlsb16.decode(ObdbSignal.hexToBytes("003412")), 466.0, 1e-9);

        // Ca 6: blsb=true 32-bit (little-endian)
        ObdbSignal sigBlsb32 = new ObdbSignal("GPF_ODO", "GPF odo", "Trips", "km",
                new ObdbSignal.Fmt(0, 32, false, 1, 1000, 0, true, 0, 4294967, Double.NaN, Double.NaN, null));
        near("decode 6: blsb 32-bit 40 E2 01 00 -> 123.456 km",
                sigBlsb32.decode(ObdbSignal.hexToBytes("40E20100")), 123.456, 1e-9);

        // Ca 7: sign=true 16-bit big-endian (bù 2 âm)
        ObdbSignal sigSign16 = new ObdbSignal("CLU_DUTY", "Clutch duty", "Engine", "percent",
                new ObdbSignal.Fmt(0, 16, true, 1, 10, 0, false, -3276.8, 100, Double.NaN, Double.NaN, null));
        near("decode 7a: sign 16-bit 0xFF9C (-100) / 10 = -10.0",
                sigSign16.decode(ObdbSignal.hexToBytes("FF9C")), -10.0, 1e-9);
        near("decode 7b: sign 16-bit 0x01F4 (+500) / 10 = 50.0",
                sigSign16.decode(ObdbSignal.hexToBytes("01F4")), 50.0, 1e-9);

        // Ca 8: sign=true + blsb=true 16-bit (little-endian âm)
        ObdbSignal sigSignBlsb16 = new ObdbSignal("SIGN_LE", "Signed LE", "Engine", "deg",
                new ObdbSignal.Fmt(0, 16, true, 1, 10, 0, true, -3276.8, 3276.7, Double.NaN, Double.NaN, null));
        near("decode 8: sign+blsb 16-bit 0x9C 0xFF (-100) / 10 = -10.0",
                sigSignBlsb16.decode(ObdbSignal.hexToBytes("9CFF")), -10.0, 1e-9);

        // Ca 9: sign=true 8-bit (bù 2)
        ObdbSignal sigSign8 = new ObdbSignal("SIGN8", "Signed 8", "Engine", "c",
                new ObdbSignal.Fmt(0, 8, true, 1, 1, 0, false, -128, 127, Double.NaN, Double.NaN, null));
        near("decode 9a: sign 8-bit 0xF6 -> -10", sigSign8.decode(new byte[]{(byte) 0xF6}), -10.0, 1e-9);
        near("decode 9b: sign 8-bit 0x7F -> +127", sigSign8.decode(new byte[]{0x7F}), 127.0, 1e-9);

        // Ca 10: mul + add đồng thời (SELTOS_OXYGEN_SENSOR_11)
        ObdbSignal sigO2 = new ObdbSignal("O2_11", "O2", "Engine", "volts",
                new ObdbSignal.Fmt(0, 8, false, 0.00521, 1, -0.2, false, -0.2, 1.12, Double.NaN, Double.NaN, null));
        near("decode 10: mul*raw+add (100*0.00521 - 0.2 = 0.321)", sigO2.decode(new byte[]{100}), 0.321, 1e-9);

        // Ca 11: bit không chẵn byte (bix đếm từ MSB byte 0: 1-bit flags & 4-bit nibble)
        // byte 0 = 0xA5 = 1010_0101 -> bix0=1, bix1=0, bix2=1, bix3=0, bix4..7=0101 (5)
        ObdbSignal bit0 = new ObdbSignal("B0", "b0", "B", "", new ObdbSignal.Fmt(0, 1, false, 1, 1, 0, false, Double.NaN, Double.NaN, Double.NaN, Double.NaN, null));
        ObdbSignal bit1 = new ObdbSignal("B1", "b1", "B", "", new ObdbSignal.Fmt(1, 1, false, 1, 1, 0, false, Double.NaN, Double.NaN, Double.NaN, Double.NaN, null));
        ObdbSignal bit2 = new ObdbSignal("B2", "b2", "B", "", new ObdbSignal.Fmt(2, 1, false, 1, 1, 0, false, Double.NaN, Double.NaN, Double.NaN, Double.NaN, null));
        ObdbSignal nibLo = new ObdbSignal("NLO", "nlo", "B", "", new ObdbSignal.Fmt(4, 4, false, 1, 1, 0, false, Double.NaN, Double.NaN, Double.NaN, Double.NaN, null));
        byte[] bA5 = new byte[]{(byte) 0xA5};
        near("decode 11a: bix=0 MSB của 0xA5 = 1", bit0.decode(bA5), 1.0, 1e-9);
        near("decode 11b: bix=1 của 0xA5 = 0", bit1.decode(bA5), 0.0, 1e-9);
        near("decode 11c: bix=2 của 0xA5 = 1", bit2.decode(bA5), 1.0, 1e-9);
        near("decode 11d: bix=4 len=4 của 0xA5 = 5", nibLo.decode(bA5), 5.0, 1e-9);

        // Ca 12: 24-bit big-endian (SELTOS_ODO_KM) & 40-bit rộng
        ObdbSignal sigOdo24 = new ObdbSignal("ODO", "Odo", "Trips", "km",
                new ObdbSignal.Fmt(48, 24, false, 1, 1, 0, false, 0, 16777215, Double.NaN, Double.NaN, null));
        near("decode 12a: 24-bit odo 0x0094B1 = 38065", sigOdo24.decode(plFuel), 38065.0, 1e-9);
        ObdbSignal sig40 = new ObdbSignal("DIST40", "Dist40", "Trips", "km",
                new ObdbSignal.Fmt(0, 40, false, 1, 1, 0, false, 0, 1099511627775.0, Double.NaN, Double.NaN, null));
        near("decode 12b: 40-bit 0x0100000002 = 4294967298",
                sig40.decode(ObdbSignal.hexToBytes("0100000002")), 4294967298.0, 1e-9);

        // Ca 13: Ngoài [min, max] -> NaN
        ObdbSignal sigRange = new ObdbSignal("RNG", "Rng", "T", "",
                new ObdbSignal.Fmt(0, 8, false, 1, 1, 0, false, 10, 100, Double.NaN, Double.NaN, null));
        ok("decode 13a: < min (9) -> NaN", Double.isNaN(sigRange.decode(new byte[]{9})));
        near("decode 13b: == min (10) -> 10", sigRange.decode(new byte[]{10}), 10.0, 1e-9);
        near("decode 13c: == max (100) -> 100", sigRange.decode(new byte[]{100}), 100.0, 1e-9);
        ok("decode 13d: > max (101) -> NaN", Double.isNaN(sigRange.decode(new byte[]{101})));

        // Ca 14: Payload quá ngắn / null -> NaN
        ok("decode 14a: payload null -> NaN", Double.isNaN(sigFuel.decode(null)));
        ok("decode 14b: payload ngắn -> NaN", Double.isNaN(sigFuel.decode(new byte[]{1, 2, 3, 4})));

        // Ca 15: map -> decodeLabel
        Map<Long, String> gearMap = new LinkedHashMap<Long, String>();
        gearMap.put(0L, "PARK");
        gearMap.put(5L, "DRIVE");
        gearMap.put(7L, "REVERSE");
        ObdbSignal sigGear = new ObdbSignal("GEAR", "Gear", "Trans", "",
                new ObdbSignal.Fmt(0, 8, false, 1, 1, 0, false, Double.NaN, Double.NaN, Double.NaN, Double.NaN, gearMap));
        eq("decode 15a: map 0 -> PARK", sigGear.decodeLabel(new byte[]{0}), "PARK");
        eq("decode 15b: map 5 -> DRIVE", sigGear.decodeLabel(new byte[]{5}), "DRIVE");
        eq("decode 15c: map unknown 9 -> null", sigGear.decodeLabel(new byte[]{9}), null);

        // Ca 16: extractPayload từ phản hồi ELM327 22 & 21 & 7F
        byte[] ep22 = ObdbSignal.extractPayload("00F\r0: 62 B0 02 E0 00 00\r1: 00 52 AE 00 94 B1 00\r2: 00 00 00 00 00 00 00", "22", "B002");
        ok("decode 16a: extractPayload 22B002 không null & fuel=41L", ep22 != null && Math.abs(sigFuel.decode(ep22) - 41.0) < 1e-9);
        byte[] ep21 = ObdbSignal.extractPayload("0: 61 01 AA BB CC", "21", "01");
        ok("decode 16b: extractPayload 2101 = AA BB CC", ep21 != null && ep21.length == 3 && (ep21[0] & 0xFF) == 0xAA);
        ok("decode 16c: extractPayload 7F2231 -> null", ObdbSignal.extractPayload("7F 22 31", "22", "B002") == null);

        // ========== 2. Nạp kia_seltos.json thật + CSV + Overlay ==========
        String jsonReal = readUtf8("assets/obdb/kia_seltos.json");
        String csvReal = readUtf8("assets/obdb/kia_seltos_glossary.csv");
        ObdbGlossary glJson = ObdbGlossary.load(jsonReal, null, null, 2023);
        ObdbGlossary gl = ObdbGlossary.load(jsonReal, csvReal, null, 2023);

        eq("real JSON: 93 commands", gl.commands().size(), 93);
        eq("real JSON: 432 signals", gl.allSignals().size(), 432);

        ObdbGlossary.ObdbCommand c7c6Json = glJson.findCommand("7C6", "22", "B002");
        ok("7C6 22B002 tồn tại (JSON)", c7c6Json != null);
        if (c7c6Json != null) {
            ok("7C6 22B002 fcm1=true", c7c6Json.fcm1);
            eq("7C6 22B002 rax=7CE", c7c6Json.effectiveRax(), "7CE");
            eq("7C6 22B002 status=ok với 2023 (JSON)", c7c6Json.status, ObdbGlossary.STATUS_OK);
            eq("SELTOS_FLI_VOL status=ok với 2023 (JSON)", glJson.statusOf("SELTOS_FLI_VOL"), ObdbGlossary.STATUS_OK);
        }
        ObdbGlossary.ObdbCommand c7c6 = gl.findCommand("7C6", "22", "B002");
        ok("7C6 22B002 tồn tại (JSON+CSV)", c7c6 != null);
        if (c7c6 != null) {
            ok("7C6 22B002 status ok/confirmed với CSV thật",
                    ObdbGlossary.STATUS_OK.equals(c7c6.status) || ObdbGlossary.STATUS_CONFIRMED.equals(c7c6.status));
            // Decode SELTOS_FLI_VOL trực tiếp từ glossary thật
            ObdbSignal realFuelSig = gl.signalById("SELTOS_FLI_VOL");
            near("real SELTOS_FLI_VOL decode 0x52 -> 41.0", realFuelSig.decode(ep22), 41.0, 1e-9);
            ok("real SELTOS_FLI_VOL decode 0xFF -> NaN", Double.isNaN(realFuelSig.decode(plFuelFF)));
        }

        // Lệnh thiếu rax trong JSON (7E0 22E005) -> mặc định 7E8
        ObdbGlossary.ObdbCommand cNoRax = gl.findCommand("7E0", "22", "E005");
        ok("7E0 22E005 rax mặc định 7E8", cNoRax != null && "7E8".equals(cNoRax.effectiveRax()));
        // dbgfilter {to:2019, years:[2021,2022,2024], from:2026} -> năm 2023 KHÔNG khớp -> ok
        if (cNoRax != null) {
            eq("7E0 22E005 status=ok với 2023", cNoRax.status, ObdbGlossary.STATUS_OK);
        }
        // Năm 2024 khớp years:[2021,2022,2024] -> suspected
        ObdbGlossary gl2024 = ObdbGlossary.load(jsonReal, null, null, 2024);
        ObdbGlossary.ObdbCommand cNoRax2024 = gl2024.findCommand("7E0", "22", "E005");
        ok("7E0 22E005 status=suspected với 2024", cNoRax2024 != null && ObdbGlossary.STATUS_SUSPECTED.equals(cNoRax2024.status));

        // dbg:true -> suspected (740 2201A1)
        ObdbGlossary.ObdbCommand cDbg = gl.findCommand("740", "22", "01A1");
        ok("740 2201A1 dbg:true -> suspected", cDbg != null && ObdbGlossary.STATUS_SUSPECTED.equals(cDbg.status));
        eq("SELTOS_AWD_CLU_DUTY status=suspected", gl.statusOf("SELTOS_AWD_CLU_DUTY"), ObdbGlossary.STATUS_SUSPECTED);

        // Kiểm map thật SELTOS_TB_FL
        ObdbSignal realMapSig = gl.signalById("SELTOS_TB_FL");
        ok("real SELTOS_TB_FL map 0->3V+, 3->2_4-", realMapSig != null
                && "3V+".equals(realMapSig.decodeLabel(ObdbSignal.hexToBytes("00000000000000")))
                && "2_4-".equals(realMapSig.decodeLabel(ObdbSignal.hexToBytes("00000000000003"))));

        // CSV "debug" hạ tín hiệu ok xuống suspected; Overlay confirmed thắng tất cả; rejected bỏ khỏi poll
        String csvOverride = "signal_id,status\nSELTOS_VPWR,debug\n";
        String ov1 = ObdbGlossary.overlayPut(null, "SELTOS_AWD_CLU_DUTY", "confirmed",
                "740", "748", "2201A1", 72, 16, "raw/10", "đã kiểm xe thật", 1700000000L);
        ov1 = ObdbGlossary.overlayPut(ov1, "SELTOS_VPWR", "confirmed", "xác nhận điện áp", 1700000001L);
        ov1 = ObdbGlossary.overlayPut(ov1, "SELTOS_FLI_VOL", "rejected", "test reject", 1700000002L);
        ObdbGlossary glOv = ObdbGlossary.load(jsonReal, csvOverride, ov1, 2023);
        eq("overlay confirmed thắng dbg:true", glOv.statusOf("SELTOS_AWD_CLU_DUTY"), ObdbGlossary.STATUS_CONFIRMED);
        eq("overlay confirmed thắng CSV debug", glOv.statusOf("SELTOS_VPWR"), ObdbGlossary.STATUS_CONFIRMED);
        eq("overlay rejected ghi nhận", glOv.statusOf("SELTOS_FLI_VOL"), ObdbGlossary.STATUS_REJECTED);

        // CSV debug không có overlay -> suspected
        ObdbGlossary glCsvDbg = ObdbGlossary.load(jsonReal, csvOverride, null, 2023);
        eq("CSV debug -> suspected", glCsvDbg.statusOf("SELTOS_VPWR"), ObdbGlossary.STATUS_SUSPECTED);

        // overlayPut TỪ CHỐI ghi đè id đang confirmed sang trạng thái khác
        String ovRejectTry = ObdbGlossary.overlayPut(ov1, "SELTOS_AWD_CLU_DUTY", "suspected", "hạ cấp", 1700000010L);
        eq("overlayPut từ chối hạ confirmed -> suspected (trả nguyên)", ovRejectTry, ov1);
        String ovRejectTry2 = ObdbGlossary.overlayPut(ov1, "SELTOS_AWD_CLU_DUTY", "rejected", "xoá", 1700000011L);
        eq("overlayPut từ chối hạ confirmed -> rejected (trả nguyên)", ovRejectTry2, ov1);
        // Với force=true thì cho phép
        String ovForced = ObdbGlossary.overlayPut(ov1, "SELTOS_AWD_CLU_DUTY", "suspected",
                null, null, null, -1, -1, null, "force", 1700000012L, true);
        ok("overlayPut force=true cho phép đổi confirmed", !ovForced.equals(ov1)
                && ObdbGlossary.STATUS_SUSPECTED.equals(ObdbGlossary.load(jsonReal, null, ovForced, 2023).statusOf("SELTOS_AWD_CLU_DUTY")));

        // ========== 3. ObdbHeader (AC3) ==========
        ObdbGlossary.ObdbCommand cmd7e0 = new ObdbGlossary.ObdbCommand("7E0", null, "22", "E001", 1.0, false, "ok", null);
        ObdbGlossary.ObdbCommand cmd7e0b = new ObdbGlossary.ObdbCommand("7E0", "7E8", "22", "E002", 1.0, false, "ok", null);
        ObdbGlossary.ObdbCommand cmd7c6f = new ObdbGlossary.ObdbCommand("7C6", "7CE", "22", "B002", 1.0, true, "ok", null);
        ObdbGlossary.ObdbCommand cmd7c6f2 = new ObdbGlossary.ObdbCommand("7C6", "7CE", "22", "B003", 1.0, true, "ok", null);
        ObdbGlossary.ObdbCommand cmd770 = new ObdbGlossary.ObdbCommand("770", "778", "22", "BC03", 1.0, false, "ok", null);

        eq("header đầu tiên 7E0 (rax=7E8)", ObdbHeader.setup((ObdbGlossary.ObdbCommand) null, cmd7e0),
                Arrays.asList("ATSH 7E0", "ATCRA 7E8"));
        eq("header cùng nhóm 7E0 -> rỗng", ObdbHeader.setup(cmd7e0, cmd7e0b), Collections.<String>emptyList());
        eq("header chuyển sang 7C6 fcm1", ObdbHeader.setup(cmd7e0b, cmd7c6f),
                Arrays.asList("ATSH 7C6", "ATCRA 7CE", "ATFCSH 7C6", "ATFCSD 300000", "ATFCSM1"));
        eq("header cùng nhóm 7C6 fcm1 -> rỗng", ObdbHeader.setup(cmd7c6f, cmd7c6f2), Collections.<String>emptyList());
        eq("header rời fcm1 sang 770 -> có ATFCSM0", ObdbHeader.setup(cmd7c6f2, cmd770),
                Arrays.asList("ATFCSM0", "ATSH 770", "ATCRA 778"));

        // ========== 4. ObdbPoller (AC2) ==========
        ObdbGlossary.ObdbCommand pFast = new ObdbGlossary.ObdbCommand("7E0", "7E8", "21", "01", 0.1, false, "ok", null);
        ObdbGlossary.ObdbCommand pSlow = new ObdbGlossary.ObdbCommand("7C6", "7CE", "22", "B002", 2.0, true, "ok", null);
        ObdbGlossary.ObdbCommand pRej = new ObdbGlossary.ObdbCommand("770", "778", "22", "BC03", 1.0, false, "rejected", null);

        ObdbPoller poller = new ObdbPoller(Arrays.asList(pFast, pSlow, pRej), false);
        eq("poller bỏ nhóm rejected", poller.commandCount(), 2);
        eq("chu kỳ 0.1s chuẩn bị kẹp tối thiểu 0.25s", ObdbPoller.computePeriodMs(0.1, false), 250L);
        eq("chu kỳ 0.25s trên BLE làm tròn 0.5s", ObdbPoller.computePeriodMs(0.25, true), 500L);

        List<ObdbPoller.PollItem> r0 = poller.dueItems(1000L);
        eq("vòng t=1000: cả 2 nhóm đến hạn (mỗi nhóm 1 lần)", r0.size(), 2);
        for (ObdbPoller.PollItem it : r0) poller.markDone(it.command, true);

        // Tại t=1200 (+200ms < 250ms) chưa nhóm nào đến hạn
        eq("vòng t=1200: 0 nhóm đến hạn", poller.due(1200L).size(), 0);
        // Tại t=1250 (+250ms) chỉ pFast đến hạn
        List<ObdbPoller.PollItem> r1 = poller.dueItems(1250L);
        eq("vòng t=1250: chỉ pFast đến hạn", r1.size(), 1);
        eq("vòng t=1250: lệnh cuối là 2101", r1.get(0).wireCommands[r1.get(0).wireCommands.length - 1], "2101");

        // Kiểm tra backoff sau 3 lần lỗi liên tiếp (NO DATA / 7F) -> lùi 60 s
        poller.markDone(pFast, false, 1250L); // lỗi 1
        eq("sau lỗi 1 vẫn due ở +250ms", poller.dueItems(1500L).size(), 1);
        poller.markDone(pFast, false, 1500L); // lỗi 2
        eq("sau lỗi 2 vẫn due ở +250ms", poller.dueItems(1750L).size(), 1);
        poller.markDone(pFast, false, 1750L); // lỗi 3 -> backoff đến 61750
        eq("sau lỗi 3 bị lùi 60s (t=2500 không có pFast, chỉ pSlow ở t=3000)", poller.dueItems(2500L).size(), 0);
        eq("t=61749 pFast vẫn đang backoff", poller.backoffUntilMs(pFast), 61750L);
        List<ObdbPoller.PollItem> rBackoff = poller.dueItems(61750L);
        boolean foundFast = false;
        for (ObdbPoller.PollItem it : rBackoff) {
            if (it.command.key().equals(pFast.key())) foundFast = true;
        }
        ok("t=61750 pFast hết backoff, được poll lại", foundFast);
        poller.markDone(pFast, true, 61750L);
        eq("sau ok=true reset consecutiveFailures=0", poller.consecutiveFailures(pFast), 0);

        // Toàn bộ 93 lệnh từ kia_seltos.json qua ObdbPoller đều qua whitelist
        ObdbPoller realPoller = new ObdbPoller(gl, true);
        eq("realPoller nạp đủ 93 nhóm", realPoller.commandCount(), 93);
        List<String[]> realBatch = realPoller.due(1000L);
        eq("realPoller vòng 1 trả đúng 93 nhóm", realBatch.size(), 93);
        boolean allAllowed = true;
        for (String[] seq : realBatch) {
            for (String wire : seq) {
                if (!ObdParse.isAllowedCommand(wire)) allAllowed = false;
            }
        }
        ok("mọi lệnh phát ra từ realPoller đều qua isAllowedCommand", allAllowed);

        // ========== 5. ObdbDiff (AC8) ==========
        Map<String, byte[]> snapMapA = new LinkedHashMap<String, byte[]>();
        byte[] raw770 = ObdbSignal.hexToBytes("00000000000000");
        snapMapA.put("770:22BC03", raw770);
        ObdbDiff.Snapshot snapA = ObdbDiff.snapshot(snapMapA);
        // Đổi mảng gốc không ảnh hưởng snapA
        raw770[4] = (byte) 0x80; // bật bit MSB byte 4 (bix=32, len=1)
        ObdbDiff.Snapshot snapB = ObdbDiff.snapshot(snapMapA);
        List<ObdbDiff.ByteDiff> diffs = ObdbDiff.diff(snapA, snapB);
        eq("diff phát hiện đúng 1 byte đổi", diffs.size(), 1);
        eq("diff byteIdx=4, mask=0x80", diffs.get(0).byteIdx == 4 && diffs.get(0).bitMask == 0x80, true);
        List<ObdbDiff.Candidate> cands = ObdbDiff.suggest(diffs);
        eq("suggest gợi ý 1 ứng viên 1-bit", cands.size(), 1);
        ok("suggest bix=32, len=1, 0->1", cands.get(0).bix == 32 && cands.get(0).len == 1
                && cands.get(0).beforeRaw == 0 && cands.get(0).afterRaw == 1);

        // 2 byte liền kề đổi -> gợi ý thêm 16-bit
        Map<String, byte[]> m1 = Collections.singletonMap("7E0:220100", ObdbSignal.hexToBytes("00102000"));
        Map<String, byte[]> m2 = Collections.singletonMap("7E0:220100", ObdbSignal.hexToBytes("00112500"));
        List<ObdbDiff.Candidate> cands16 = ObdbDiff.suggest(ObdbDiff.diff(m1, m2));
        boolean has16 = false;
        for (ObdbDiff.Candidate c : cands16) {
            if (c.bix == 8 && c.len == 16 && c.beforeRaw == 0x1020 && c.afterRaw == 0x1125) has16 = true;
        }
        ok("suggest 2 byte liền kề có ứng viên 16-bit bix=8", has16);

        // ========== 6. Whitelist AC7 ==========
        String[] allowedAC7 = {
            "1001", "10 01", "3E00", "3E 00", "3E80", "3E 80",
            "1901", "19 02 FF", "190A", "1904",
            "22B002", "22 F1 90", "2101", "010D", "0902", "03",
            "ATZ", "ATSH 7C6", "ATCRA 7CE", "ATFCSH 7C6", "ATFCSD 300000", "ATFCSM1", "ATFCSM0"
        };
        for (String c : allowedAC7) {
            ok("AC7 ALLOW '" + c + "'", ObdParse.isAllowedCommand(c));
        }

        String[] blockedAC7 = {
            "2E0101", "2E F1 90 00", "2F010203", "3101",
            "3400", "3500", "3601", "37", "3B00",
            "1101", "14FFFFFF", "04", "0400",
            "2701", "2800", "8502",
            "1002", "10 03", "1004", "10FF", "10", "100100",
            "3E", "3E01", "3E02", "3E81", "3E0000",
            "19", "190",
            "0100\r04", "0100\n2E01", "", "00", "FF", null
        };
        for (String c : blockedAC7) {
            ok("AC7 BLOCK '" + (c == null ? "null" : c.replace("\r", "\\r").replace("\n", "\\n")) + "'",
                    !ObdParse.isAllowedCommand(c));
        }

        System.out.println("ObdbTest: " + pass + " passed, " + fail + " failed");
        if (fail > 0) System.exit(1);
    }
}

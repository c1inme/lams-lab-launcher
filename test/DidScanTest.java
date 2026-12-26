import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import com.lamslab.launcher.DidScan;
import com.lamslab.launcher.ObdParse;

public class DidScanTest {
    static int pass, fail;
    static void ok(String name, boolean cond) {
        if (cond) pass++;
        else { fail++; System.out.println("FAIL " + name); }
    }

    public static void main(String[] args) throws Exception {
        // 1. Danh sách header ứng viên: đủ 7 nhóm × 8 = 56, không có 7DF
        List<String> hdrs = DidScan.candidateHeaders();
        ok("hdrs size 56", hdrs.size() == 56);
        ok("hdrs has 7E0", hdrs.contains("7E0"));
        ok("hdrs has 7A0", hdrs.contains("7A0"));
        ok("hdrs has 770", hdrs.contains("770"));
        ok("hdrs has 7F7", hdrs.contains("7F7"));
        ok("hdrs no 7DF", !hdrs.contains("7DF"));

        // 2. Tổng lệnh/hộp: 7E0 & 7E1 > 7A0; thứ tự ưu tiên 0100 -> B000 -> C000 -> BC00 -> F100 (+ 21xx)
        List<String> d7e0 = DidScan.didsFor("7E0");
        List<String> d7e1 = DidScan.didsFor("7E1");
        List<String> d7a0 = DidScan.didsFor("7A0");
        ok("7E0 > 7A0", d7e0.size() > d7a0.size());
        ok("7E1 == 7E0", d7e1.size() == d7e0.size());
        ok("7A0 count 1056", d7a0.size() == 1056);
        ok("7E0 count 1312", d7e0.size() == 1312);
        ok("order first 220100", "220100".equals(d7a0.get(0)));
        ok("order B000 after 01FF", "22B000".equals(d7a0.get(256)));
        ok("order C000 after B0FF", "22C000".equals(d7a0.get(512)));
        ok("order BC00 after C0FF", "22BC00".equals(d7a0.get(768)));
        ok("order F100 after BC1F", "22F100".equals(d7a0.get(800)));
        ok("order 7E0 ends 21FF", "21FF".equals(d7e0.get(d7e0.size() - 1)));
        ok("7A0 no 21xx", !d7a0.contains("2100"));

        // 3. Mọi lệnh kế hoạch đều qua ObdParse.isAllowedCommand và CHỈ gồm 22 / 21 / AT
        List<String> all = DidScan.allPlanCommands();
        boolean allAllowed = !all.isEmpty();
        boolean allReadOnlyPrefix = true;
        for (String c : all) {
            if (!ObdParse.isAllowedCommand(c)) {
                allAllowed = false;
                System.out.println("BLOCKED: " + c);
                break;
            }
            String u = c.replace(" ", "").toUpperCase(Locale.ROOT);
            if (!(u.startsWith("22") || u.startsWith("21") || u.startsWith("AT"))) {
                allReadOnlyPrefix = false;
                System.out.println("BAD PREFIX: " + c);
                break;
            }
        }
        ok("all plan cmds allowed", allAllowed);
        ok("all plan cmds only 22/21/AT", allReadOnlyPrefix);
        ok("speed check 010D allowed", ObdParse.isAllowedCommand("010D"));

        // 4. present()
        ok("present 7F2231", DidScan.present("7F2231"));
        ok("present 7A8 03 7F 22 31", DidScan.present("7A8 03 7F 22 31"));
        ok("present 62F190", DidScan.present("014\r0:62F1904B4E41\r1:31323334353637"));
        ok("present searching+7F", DidScan.present("SEARCHING...\r\n7F 22 11\r\n>"));
        ok("present NO DATA false", !DidScan.present("NO DATA"));
        ok("present empty false", !DidScan.present(""));
        ok("present null false", !DidScan.present(null));
        ok("present ? false", !DidScan.present("?"));
        ok("present CAN ERROR false", !DidScan.present("CAN ERROR"));
        ok("present SEARCHING+NO DATA false", !DidScan.present("SEARCHING...\rNO DATA\r>"));
        ok("present STOPPED false", !DidScan.present("STOPPED"));

        // 5. positive()
        ok("pos 22B002 match", DidScan.positive("22B002", "62B002E0001234"));
        ok("pos 22B002 multiline", DidScan.positive("22B002", "010\r0:62B002E000\r1:1122334455"));
        ok("pos 22B003 mismatch", !DidScan.positive("22B003", "62B002E0001234"));
        ok("pos 22B002 neg false", !DidScan.positive("22B002", "7F2231"));
        ok("pos 21 01 match", DidScan.positive("21 01", "6101AABBCC"));
        ok("pos 2101 spaced resp", DidScan.positive("2101", "61 01 AA BB"));
        ok("pos 2102 mismatch", !DidScan.positive("2102", "6101AABBCC"));
        ok("pos 2101 neg false", !DidScan.positive("2101", "7F2112"));

        // 6. nrc()
        ok("nrc 7F2231", "31".equals(DidScan.nrc("7F2231")));
        ok("nrc hdr 7A8 03 7F 22 31", "31".equals(DidScan.nrc("7A8 03 7F 22 31")));
        ok("nrc 7F 21 12", "12".equals(DidScan.nrc("7F 21 12")));
        ok("nrc pending then 31", "31".equals(DidScan.nrc("7F 22 78\r\n7F 22 31")));
        ok("nrc pos null", DidScan.nrc("62B002E0001234") == null);
        ok("nrc NO DATA null", DidScan.nrc("NO DATA") == null);

        // 7. JSON ecus & chunk (kèm cắt 400 khi vượt 120 KB)
        String ej = DidScan.ecusJson(Arrays.asList("7E0", "7A0"), 54);
        ok("ecusJson", "{\"present\":[\"7E0\",\"7A0\"],\"absent\":54}".equals(ej));

        List<String[]> pos = new ArrayList<String[]>();
        pos.add(new String[]{"22B002", "62B002E000"});
        LinkedHashMap<String, Integer> neg = new LinkedHashMap<String, Integer>();
        neg.put("31", 100);
        String cj = DidScan.chunkJson("7A0", 1056, pos, neg, 4500);
        ok("chunkJson format", "{\"hdr\":\"7A0\",\"n\":1056,\"pos\":[[\"22B002\",\"62B002E000\"]],\"neg\":{\"31\":100},\"ms\":4500}".equals(cj));

        // 500 bản ghi dài (~260 B/mục → >120 KB) → tự cắt giữ 400 mục đầu
        List<String[]> big = new ArrayList<String[]>();
        StringBuilder pad = new StringBuilder();
        for (int i = 0; i < 240; i++) pad.append('A');
        for (int i = 0; i < 500; i++) big.add(new String[]{String.format(Locale.ROOT, "22%04X", i), "62" + pad.toString()});
        String bigJson = DidScan.chunkJson("7E0", 1312, big, neg, 9999);
        ok("big chunk trimmed <=120KB", bigJson.getBytes("UTF-8").length <= DidScan.MAX_BYTES);
        ok("big chunk has 0", bigJson.contains("220000"));
        ok("big chunk has 399", bigJson.contains("22018F"));
        ok("big chunk dropped 400", !bigJson.contains("220190"));

        // 8. A6 – Quét chậm khi xe chạy: danh sách trắng cố định, không 7D*/7E*, chỉ 22xxxx, ≤4 lệnh/vòng
        ok("SAFE_WHILE_DRIVING len 4", DidScan.safeWhileDriving().length == 4);
        ok("SAFE_WHILE_DRIVING exact list", Arrays.equals(
                DidScan.safeWhileDriving(), new String[]{"7A0", "770", "7B3", "7C6"}));
        ok("DRIVE_BATCH <= 4", DidScan.DRIVE_BATCH > 0 && DidScan.DRIVE_BATCH <= 4);
        boolean noUnsafeInWhitelist = true;
        for (String h : DidScan.safeWhileDriving()) {
            if (h.startsWith("7D") || h.startsWith("7E") || h.startsWith("7F")) {
                noUnsafeInWhitelist = false;
            }
        }
        ok("SAFE_WHILE_DRIVING no 7D*/7E*/7F*", noUnsafeInWhitelist);
        ok("safe 7A0 true", DidScan.isSafeWhileDriving("7A0"));
        ok("safe 770 true", DidScan.isSafeWhileDriving("770"));
        ok("safe 7B3 true", DidScan.isSafeWhileDriving("7B3"));
        ok("safe 7C6 true", DidScan.isSafeWhileDriving("7C6"));
        ok("unsafe 7D0 false", !DidScan.isSafeWhileDriving("7D0"));
        ok("unsafe 7D7 false", !DidScan.isSafeWhileDriving("7D7"));
        ok("unsafe 7E0 false", !DidScan.isSafeWhileDriving("7E0"));
        ok("unsafe 7E1 false", !DidScan.isSafeWhileDriving("7E1"));
        ok("unsafe 7A5 false", !DidScan.isSafeWhileDriving("7A5"));
        ok("unsafe 7B0 false", !DidScan.isSafeWhileDriving("7B0"));
        ok("unsafe 7F0 false", !DidScan.isSafeWhileDriving("7F0"));
        ok("unsafe 7DF false", !DidScan.isSafeWhileDriving("7DF"));

        // Kế hoạch drive chỉ gồm 4 hộp, chỉ lệnh 22xxxx (không 21xx), mọi lệnh qua isAllowedCommand
        List<String> dh = DidScan.driveHeaders();
        ok("driveHeaders size 4", dh.size() == 4);
        ok("driveDidsFor 7E0 empty", DidScan.driveDidsFor("7E0").isEmpty());
        ok("driveDidsFor 7D0 empty", DidScan.driveDidsFor("7D0").isEmpty());
        ok("driveDidsFor 7A5 empty", DidScan.driveDidsFor("7A5").isEmpty());
        ok("driveDidsFor 7A0 size 1056", DidScan.driveDidsFor("7A0").size() == 1056);

        List<String> drivePlan = DidScan.drivePlanCommands();
        int driveAtshCount = 0;
        boolean driveAllAllowed = !drivePlan.isEmpty();
        boolean driveOnlySafeHdrs = true;
        boolean driveOnly22 = true;
        for (String c : drivePlan) {
            if (!ObdParse.isAllowedCommand(c)) {
                driveAllAllowed = false;
                System.out.println("DRIVE BLOCKED: " + c);
                break;
            }
            String u = c.trim().toUpperCase(Locale.ROOT);
            if (u.startsWith("ATSH ")) {
                driveAtshCount++;
                String h = u.substring(5).trim();
                if (!DidScan.isSafeWhileDriving(h) || h.startsWith("7D") || h.startsWith("7E")) {
                    driveOnlySafeHdrs = false;
                    System.out.println("DRIVE UNSAFE HDR: " + h);
                    break;
                }
            } else if (!u.startsWith("AT")) {
                if (!DidScan.isDriveCommand(u)) {
                    driveOnly22 = false;
                    System.out.println("DRIVE NON-22 CMD: " + c);
                    break;
                }
            }
        }
        ok("drive plan all allowed", driveAllAllowed);
        ok("drive plan exactly 4 ATSH", driveAtshCount == 4);
        ok("drive plan only safe hdrs", driveOnlySafeHdrs);
        ok("drive plan only 22xxxx", driveOnly22);
        ok("isDriveCommand 22B002 true", DidScan.isDriveCommand("22B002"));
        ok("isDriveCommand 2101 false", !DidScan.isDriveCommand("2101"));
        ok("isDriveCommand 010D false", !DidScan.isDriveCommand("010D"));

        // 9. A6 – Con trỏ tiến/khôi phục đúng (hàm thuần nextCursor, parseCursor, chuyển chạy <-> đỗ)
        DidScan.Cursor c0 = DidScan.parseCursor("");
        ok("cursor init 7A0:0", !c0.done() && c0.ecuIdx == 0 && c0.didIdx == 0 && "7A0".equals(c0.hdr()) && c0.found == 0);
        DidScan.Cursor c1 = DidScan.nextCursor(c0, 4);
        ok("cursor +4 -> 7A0:4", c1.ecuIdx == 0 && c1.didIdx == 4 && "7A0".equals(c1.hdr()));
        DidScan.Cursor c2 = DidScan.nextCursor(c1, 4, 2);
        ok("cursor +4,+2 -> 7A0:8:2", c2.ecuIdx == 0 && c2.didIdx == 8 && c2.found == 2 && "7A0:8:2".equals(c2.serialize()));
        DidScan.Cursor c2p = DidScan.parseCursor(c2.serialize());
        ok("cursor roundtrip", c2p.ecuIdx == 0 && c2p.didIdx == 8 && c2p.found == 2);

        // Chuyển hộp chính xác tại biên 1056 và vượt biên
        DidScan.Cursor cEdge = DidScan.nextCursor(new DidScan.Cursor(0, 1052, 5), 4, 1);
        ok("cursor exact wrap -> 770:0:6", cEdge.ecuIdx == 1 && "770".equals(cEdge.hdr()) && cEdge.didIdx == 0 && cEdge.found == 6);
        DidScan.Cursor cOver = DidScan.nextCursor(new DidScan.Cursor(0, 1054, 3), 4, 1);
        ok("cursor over wrap -> 770:2:4", cOver.ecuIdx == 1 && "770".equals(cOver.hdr()) && cOver.didIdx == 2 && cOver.found == 4);

        // Xong cả 4 hộp -> DONE
        DidScan.Cursor cDone = DidScan.nextCursor(new DidScan.Cursor(3, 1052, 10), 4, 2);
        ok("cursor done", cDone.done() && cDone.hdr() == null && cDone.found == 12 && "DONE:12".equals(cDone.serialize()));
        DidScan.Cursor cDoneP = DidScan.parseCursor(cDone.serialize());
        ok("cursor done roundtrip", cDoneP.done() && cDoneP.found == 12);

        // Chuỗi prefs hỏng / hộp 7E0/7D0 bị ép về đầu danh sách an toàn
        DidScan.Cursor cBad1 = DidScan.parseCursor("7E0:10:0");
        DidScan.Cursor cBad2 = DidScan.parseCursor("7D0:5:1");
        DidScan.Cursor cBad3 = DidScan.parseCursor("garbage");
        ok("cursor reject 7E0", "7A0".equals(cBad1.hdr()) && cBad1.didIdx == 0);
        ok("cursor reject 7D0", "7A0".equals(cBad2.hdr()) && cBad2.didIdx == 0);
        ok("cursor reject garbage", "7A0".equals(cBad3.hdr()) && cBad3.didIdx == 0);

        // Đổi chạy <-> đỗ không quét lại từ đầu
        DidScan.Cursor cMid = DidScan.parseCursor("770:400:5");
        ok("startDidFor 7A0 done", DidScan.startDidFor(cMid, "7A0") == 1056);
        ok("startDidFor 770 mid", DidScan.startDidFor(cMid, "770") == 400);
        ok("startDidFor 7B3 fresh", DidScan.startDidFor(cMid, "7B3") == 0);
        ok("startDidFor 7E0 always 0", DidScan.startDidFor(cMid, "7E0") == 0);
        DidScan.Cursor cAdv1 = DidScan.advanceParkedCursor(cMid, "770", 700, 3);
        ok("advanceParked mid", "770".equals(cAdv1.hdr()) && cAdv1.didIdx == 700 && cAdv1.found == 8);
        DidScan.Cursor cAdv2 = DidScan.advanceParkedCursor(cMid, "770", 1056, 4);
        ok("advanceParked wrap", "7B3".equals(cAdv2.hdr()) && cAdv2.didIdx == 0 && cAdv2.found == 9);
        DidScan.Cursor cAdvOther = DidScan.advanceParkedCursor(cMid, "7E0", 500, 2);
        ok("advanceParked ignore 7E0", cAdvOther == cMid);

        // 10. A6 – chunkJson kèm "mode":"drive"
        String dcj = DidScan.chunkJson("7A0", 1056, pos, neg, 4500, DidScan.MODE_DRIVE);
        ok("chunkJson drive mode", "{\"hdr\":\"7A0\",\"n\":1056,\"pos\":[[\"22B002\",\"62B002E000\"]],\"neg\":{\"31\":100},\"ms\":4500,\"mode\":\"drive\"}".equals(dcj));
        ok("chunkJson parked no mode", !cj.contains("\"mode\""));

        // 11. 2.1.96 (A1/A4) – Quét chậm phát từng đoạn 50 DID: 130 DID → 3 chunk (50, 50, 30), from/to liền nhau không chồng
        ok("DRIVE_CHUNK_DIDS == 50", DidScan.DRIVE_CHUNK_DIDS == 50);
        ok("DRIVE_CHUNK_MS == 120000", DidScan.DRIVE_CHUNK_MS == 120000L);
        DidScan.DriveChunkBuf buf130 = new DidScan.DriveChunkBuf();
        List<String> chunks130 = new ArrayList<String>();
        List<String> dids7a0 = DidScan.driveDidsFor("7A0");
        long t = 1000L;
        for (int i = 0; i < 130; i++) {
            t += 200L;
            String cmd = dids7a0.get(i);
            boolean isPos = (i == 10 || i == 60 || i == 110);
            String resp = isPos ? ("62" + cmd.substring(2) + "AA") : "7F2231";
            String emitted = buf130.record("7A0", i, cmd, resp, isPos, isPos ? null : "31", t);
            if (emitted != null) chunks130.add(emitted);
        }
        String last130 = buf130.flush(t + 100L);
        if (last130 != null) chunks130.add(last130);
        ok("130 DIDs -> 3 chunks", chunks130.size() == 3);
        ok("130 flush again null", buf130.flush(t + 200L) == null);
        if (chunks130.size() == 3) {
            int n0 = jsonInt(chunks130.get(0), "n"), f0 = jsonInt(chunks130.get(0), "from"), t0 = jsonInt(chunks130.get(0), "to");
            int n1 = jsonInt(chunks130.get(1), "n"), f1 = jsonInt(chunks130.get(1), "from"), t1 = jsonInt(chunks130.get(1), "to");
            int n2 = jsonInt(chunks130.get(2), "n"), f2 = jsonInt(chunks130.get(2), "from"), t2 = jsonInt(chunks130.get(2), "to");
            ok("chunk0 n=50 [0,50)", n0 == 50 && f0 == 0 && t0 == 50);
            ok("chunk1 n=50 [50,100)", n1 == 50 && f1 == 50 && t1 == 100);
            ok("chunk2 n=30 [100,130)", n2 == 30 && f2 == 100 && t2 == 130);
            ok("chunks contiguous no overlap", t0 == f1 && t1 == f2 && (n0 + n1 + n2) == 130);
            ok("chunk0 has mode drive", chunks130.get(0).contains("\"mode\":\"drive\""));
            ok("chunk0 only pos 10", chunks130.get(0).contains(dids7a0.get(10)) && !chunks130.get(0).contains(dids7a0.get(60)));
            ok("chunk1 only pos 60", chunks130.get(1).contains(dids7a0.get(60)) && !chunks130.get(1).contains(dids7a0.get(10)));
            ok("chunk2 only pos 110", chunks130.get(2).contains(dids7a0.get(110)) && !chunks130.get(2).contains(dids7a0.get(60)));
        }

        // 12. 2.1.96 (A1/A4) – Tắt khoá giữa đoạn 2 (73 DID): flush chỉ trả phần sau "to" của chunk 1, tổng n = 73
        DidScan.DriveChunkBuf bufStop = new DidScan.DriveChunkBuf();
        List<String> chunksStop = new ArrayList<String>();
        t = 5000L;
        for (int i = 0; i < 73; i++) {
            t += 200L;
            String cmd = dids7a0.get(i);
            String emitted = bufStop.record("7A0", i, cmd, "7F2231", false, "31", t);
            if (emitted != null) chunksStop.add(emitted);
        }
        ok("stop mid seg2 emitted 1 chunk so far", chunksStop.size() == 1);
        String partialStop = bufStop.flush(t + 100L);
        ok("stop flush non-null", partialStop != null);
        ok("stop flush second call null", bufStop.flush(t + 200L) == null);
        if (chunksStop.size() == 1 && partialStop != null) {
            int n0 = jsonInt(chunksStop.get(0), "n"), t0 = jsonInt(chunksStop.get(0), "to");
            int np = jsonInt(partialStop, "n"), fp = jsonInt(partialStop, "from"), tp = jsonInt(partialStop, "to");
            ok("partial starts at chunk1.to", fp == t0 && fp == 50);
            ok("partial ends at 73, n=23", tp == 73 && np == 23);
            ok("sum n == asked 73", n0 + np == 73);
        }

        // 13. 2.1.96 (A1) – Ngưỡng thời gian 120 s (có ≥1 lệnh mới) tự phát đoạn và xoá bộ đệm
        DidScan.DriveChunkBuf bufTime = new DidScan.DriveChunkBuf();
        ok("time t=0 no flush", bufTime.record("770", 0, "220100", "7F2231", false, "31", 1000L) == null);
        ok("time t=60s no flush", bufTime.record("770", 1, "220101", "7F2231", false, "31", 61000L) == null);
        String timeChunk = bufTime.record("770", 2, "220102", "62010201", true, null, 121000L);
        ok("time t=120s flushes", timeChunk != null
                && jsonInt(timeChunk, "n") == 3
                && jsonInt(timeChunk, "from") == 0
                && jsonInt(timeChunk, "to") == 3
                && jsonInt(timeChunk, "ms") == 120000);
        ok("time cleared after flush", !bufTime.hasPending());
        ok("time next seg starts at 3", bufTime.record("770", 3, "220103", "7F2231", false, "31", 122000L) == null);
        String timeTail = bufTime.flush(125000L);
        ok("time tail [3,4)", timeTail != null && jsonInt(timeTail, "from") == 3 && jsonInt(timeTail, "to") == 4 && jsonInt(timeTail, "n") == 1);

        // 14. 2.1.96 (A2/A4) – FlushThrottle: gọi 3 lần trong 2 s → chỉ 1 flush ngay + 1 hẹn cuối cửa sổ 10 s
        DidScan.FlushThrottle ft = new DidScan.FlushThrottle(DidScan.FLUSH_SOON_MS);
        int immCount = 0, schedCount = 0;
        long[] calls = {1000L, 1800L, 2900L};
        long lastDelay = -1L;
        for (long ts : calls) {
            long r = ft.request(ts);
            if (r == 0L) immCount++;
            else if (r > 0L) { schedCount++; lastDelay = r; }
        }
        ok("flushSoon 3 calls in 2s -> 1 imm + 1 sched", immCount == 1 && schedCount == 1);
        ok("flushSoon scheduled at window end", lastDelay == 9200L && ft.isScheduled());
        ok("flushSoon fire at 11000", ft.onScheduledFire(11000L) && !ft.isScheduled());
        ok("flushSoon fire twice ignored", !ft.onScheduledFire(11001L));
        ok("flushSoon within 10s of fire schedules 1", ft.request(12000L) == 9000L && ft.request(15000L) == -1L);
        ft.cancelScheduled();
        ok("flushSoon cancel clears scheduled", !ft.isScheduled() && !ft.onScheduledFire(21000L));
        ok("flushSoon after 10s immediate", ft.request(21000L) == 0L);

        System.out.println("DidScanTest: " + pass + " PASS, " + fail + " FAIL");
        if (fail > 0) System.exit(1);
    }

    private static int jsonInt(String json, String key) {
        String needle = "\"" + key + "\":";
        int i = json.indexOf(needle);
        if (i < 0) return -1;
        int p = i + needle.length();
        int e = p;
        while (e < json.length() && json.charAt(e) >= '0' && json.charAt(e) <= '9') e++;
        return e > p ? Integer.parseInt(json.substring(p, e)) : -1;
    }
}

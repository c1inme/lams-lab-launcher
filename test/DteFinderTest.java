import java.util.Locale;
import com.lamslab.launcher.DteFinder;

public class DteFinderTest {
    static int pass, fail;

    static void ok(String name, boolean cond) {
        if (cond) pass++;
        else {
            fail++;
            System.out.println("FAIL " + name);
        }
    }

    private static String hex16BE(int v) {
        return String.format(Locale.US, "%04X", v & 0xFFFF);
    }

    private static String hex16LE(int v) {
        return String.format(Locale.US, "%02X%02X", v & 0xFF, (v >> 8) & 0xFF);
    }

    private static String hex8(int v) {
        return String.format(Locale.US, "%02X", v & 0xFF);
    }

    /** Tạo payload kiểu hvacPayload cho 22B001: 62B001 (3 byte) + pad1 (1 byte) + BE16 tại off=4 (2 byte) + pad2 (2 byte). */
    private static String b001WithBE16At4(int val) {
        return "62B001" + "00" + hex16BE(val) + "0000";
    }

    /** Tạo payload 7C6 22B002 thật: 62B002 + E0 00 00 00 <fuel@7> 00 <odo3B@9..11> <dteBE16@12..13>. */
    private static String b002Real(int fuelPct, long odoKm, int dte) {
        String odoHex = String.format(Locale.US, "%06X", odoKm & 0xFFFFFFL);
        return "62B002" + "E0000000" + hex8(fuelPct) + "00" + odoHex + hex16BE(dte);
    }

    public static void main(String[] args) {
        final long T0 = 1_700_000_000_000L;

        // 1. BE16 giảm 500 -> 497 khi odo +3 km -> next() trả đúng key, v=497
        {
            DteFinder f = new DteFinder();
            f.feed("7C6", "22B001", b001WithBE16At4(500), 10000, T0);
            f.feed("7C6", "22B001", b001WithBE16At4(499), 10001, T0 + 60_000);
            f.feed("7C6", "22B001", b001WithBE16At4(498), 10002, T0 + 120_000);
            ok("before +3km returns null", f.next(T0 + 120_000) == null);

            f.feed("7C6", "22B001", b001WithBE16At4(497), 10003, T0 + 180_000);
            DteFinder.Candidate c = f.next(T0 + 180_000);
            ok("be16 500->497 found", c != null);
            ok("be16 key exact", c != null && "7C6:22B001:4:BE16".equals(c.key()));
            ok("be16 val 497", c != null && c.value() == 497);
        }

        // 2. Offset tăng dần -> không hỏi; offset nhảy tăng >3 rồi giảm lại -> bị loại, không hỏi
        {
            DteFinder f = new DteFinder();
            for (int i = 0; i <= 5; i++) {
                f.feed("7C6", "22B003", "62B003" + "AA" + hex16BE(100 + i) + "AA", 20000 + i, T0 + i * 60_000L);
            }
            ok("increasing offset not asked", f.next(T0 + 360_000L) == null);

            DteFinder f2 = new DteFinder();
            f2.feed("7C6", "22B003", "62B003" + "AA" + hex16BE(300) + "AA", 20000, T0);
            f2.feed("7C6", "22B003", "62B003" + "AA" + hex16BE(305) + "AA", 20001, T0 + 60_000L); // tăng +5 (>3, <50) -> loại
            f2.feed("7C6", "22B003", "62B003" + "AA" + hex16BE(296) + "AA", 20004, T0 + 240_000L);
            ok("jump +5 disqualified", f2.next(T0 + 240_000L) == null);
        }

        // 3. Đổ xăng: nhảy 80 -> 520 (>= 50) -> đặt lại mốc, KHÔNG loại; sau đó giảm 520 -> 517 khi odo +3 km -> hỏi lại
        {
            DteFinder f = new DteFinder();
            f.feed("7C6", "22B001", b001WithBE16At4(85), 30000, T0);
            f.feed("7C6", "22B001", b001WithBE16At4(80), 30004, T0 + 180_000L);
            // Đổ xăng: nhảy lên 520 (+440 >= 50)
            f.feed("7C6", "22B001", b001WithBE16At4(520), 30005, T0 + 300_000L);
            ok("right after refuel anchor reset -> null", f.next(T0 + 300_000L) == null);
            // Chạy thêm 3 km: 520 -> 517
            f.feed("7C6", "22B001", b001WithBE16At4(519), 30006, T0 + 360_000L);
            f.feed("7C6", "22B001", b001WithBE16At4(517), 30008, T0 + 480_000L);
            DteFinder.Candidate c = f.next(T0 + 480_000L);
            ok("after refuel still eligible", c != null);
            ok("after refuel key exact", c != null && "7C6:22B001:4:BE16".equals(c.key()));
            ok("after refuel val 517", c != null && c.value() == 517);
        }

        // 4. Key trong dte_no -> không hỏi (cả trực tiếp và sau khi khôi phục từ prefs)
        {
            DteFinder f = new DteFinder("7C6:22B001:4:BE16|7C6:22B001:5:U8|7C6:22B001:5:LE16");
            f.feed("7C6", "22B001", b001WithBE16At4(500), 10000, T0);
            f.feed("7C6", "22B001", b001WithBE16At4(497), 10003, T0 + 180_000L);
            ok("key in dte_no skipped", f.next(T0 + 180_000L) == null);

            // answer(key, false) + exportRejected -> reload
            DteFinder f2 = new DteFinder();
            f2.feed("7C6", "22B001", "62B001FF" + hex16BE(500) + "FF", 10000, T0);
            f2.feed("7C6", "22B001", "62B001FF" + hex16BE(497) + "FF", 10003, T0 + 180_000L);
            DteFinder.Candidate c1 = f2.next(T0 + 180_000L);
            ok("c1 found before reject", c1 != null && "7C6:22B001:4:BE16".equals(c1.key()));
            f2.answer(c1.key(), false);
            String saved = f2.exportRejected();
            ok("exportRejected contains key", saved.contains("7C6:22B001:4:BE16"));
            DteFinder f3 = new DteFinder(saved);
            ok("reloaded finder rejects key", f3.isRejected("7C6:22B001:4:BE16"));
        }

        // 5. Giới hạn 1 câu / 3 phút và tối đa 6 câu / phiên
        {
            DteFinder f = new DteFinder();
            f.feed("7C6", "22B001", b001WithBE16At4(500), 10000, T0);
            f.feed("7C6", "22B001", b001WithBE16At4(497), 10003, T0 + 180_000L);
            long t = T0 + 180_000L;
            DteFinder.Candidate first = f.next(t);
            ok("ask 1 ok", first != null);
            ok("cooldown < 3m returns null", f.next(t + 179_999L) == null);
            ok("cooldown == 3m returns candidate", f.next(t + 180_000L) != null); // ask 2
            ok("ask 3 ok", f.next(t + 2 * 180_000L) != null);
            ok("ask 4 ok", f.next(t + 3 * 180_000L) != null);
            ok("ask 5 ok", f.next(t + 4 * 180_000L) != null);
            ok("ask 6 ok", f.next(t + 5 * 180_000L) != null);
            ok("askedCount is 6", f.askedCount() == 6);
            ok("ask 7 blocked by session cap", f.next(t + 6 * 180_000L) == null);
        }

        // 6. answer(key, true) -> dừng hỏi
        {
            DteFinder f = new DteFinder();
            f.feed("7C6", "22B001", b001WithBE16At4(500), 10000, T0);
            f.feed("7C6", "22B001", b001WithBE16At4(497), 10003, T0 + 180_000L);
            DteFinder.Candidate c = f.next(T0 + 180_000L);
            ok("before yes got candidate", c != null);
            f.answer(c.key(), true);
            ok("after yes next returns null", f.next(T0 + 600_000L) == null);
        }

        // 7. Không có odo: dùng thời gian >= 5 phút và giảm >= 2
        {
            DteFinder f = new DteFinder();
            f.feed("7C6", "22B001", b001WithBE16At4(400), -1, T0);
            f.feed("7C6", "22B001", b001WithBE16At4(398), -1, T0 + 4 * 60_000L);
            ok("no-odo < 5m returns null", f.next(T0 + 5 * 60_000L - 1L) == null);
            DteFinder.Candidate c = f.next(T0 + 5 * 60_000L);
            ok("no-odo >= 5m & drop>=2 ok", c != null && "7C6:22B001:4:BE16".equals(c.key()) && c.value() == 398);
        }

        // 8. Loại trừ byte xăng (7) & odo (9..11) đã biết của 7C6 22B002
        {
            DteFinder f = new DteFinder();
            // Chỉ có fuel% giảm 65 -> 62 và odo tăng; KHÔNG có DTE đổi (byte 12..13 = 0000)
            f.feed("7C6", "22B002", b002Real(65, 50000, 0), 50000, T0);
            f.feed("7C6", "22B002", b002Real(62, 50003, 0), 50003, T0 + 180_000L);
            ok("b002 known fuel/odo bytes excluded", f.next(T0 + 180_000L) == null);

            // Có thêm DTE thật ở byte 12..13 giảm 500 -> 497
            DteFinder f2 = new DteFinder();
            f2.feed("7C6", "22B002", b002Real(65, 50000, 500), 50000, T0);
            f2.feed("7C6", "22B002", b002Real(62, 50003, 497), 50003, T0 + 180_000L);
            DteFinder.Candidate c = f2.next(T0 + 180_000L);
            ok("b002 picks real DTE at off 12", c != null && "7C6:22B002:12:BE16".equals(c.key()) && c.value() == 497);
        }

        // 9. valueOf đúng BE16 / LE16 / U8 và trả -1 khi sai hdr/cmd/offset
        {
            // payload bytes: [0]=62 [1]=B0 [2]=02 [3]=01 [4]=F4 [5]=0D [6]=02 [7]=4E
            // off 3 BE16 = 0x01F4 = 500
            // off 5 LE16 = 0x020D = 525 (bytes 0D 02)
            // off 7 U8   = 0x4E   = 78
            String pl = "62B002" + hex16BE(500) + hex16LE(525) + hex8(78);
            ok("valueOf BE16", DteFinder.valueOf("7C6:22B002:3:BE16", "7C6", "22B002", pl) == 500);
            ok("valueOf LE16", DteFinder.valueOf("7C6:22B002:5:LE16", "7C6", "22B002", pl) == 525);
            ok("valueOf U8", DteFinder.valueOf("7C6:22B002:7:U8", "7C6", "22B002", pl) == 78);
            ok("valueOf wrong hdr -> -1", DteFinder.valueOf("7C6:22B002:3:BE16", "7B3", "22B002", pl) == -1);
            ok("valueOf wrong cmd -> -1", DteFinder.valueOf("7C6:22B002:3:BE16", "7C6", "22B001", pl) == -1);
            ok("valueOf oob -> -1", DteFinder.valueOf("7C6:22B002:7:BE16", "7C6", "22B002", pl) == -1);
            ok("valueOf bad key -> -1", DteFinder.valueOf("bad", "7C6", "22B002", pl) == -1);
        }

        System.out.println("DteFinderTest: " + pass + " PASS, " + fail + " FAIL");
        if (fail > 0) System.exit(1);
    }
}

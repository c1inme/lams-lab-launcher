import com.lamslab.launcher.SteeringKeys;
import com.lamslab.launcher.SteeringKeys.Classifier;
import com.lamslab.launcher.SteeringKeys.Event;
import com.lamslab.launcher.SteeringKeys.History;
import com.lamslab.launcher.SteeringKeys.HistoryEntry;
import com.lamslab.launcher.SteeringKeys.KeyLog;
import com.lamslab.launcher.SteeringKeys.KeyLogEntry;
import com.lamslab.launcher.SteeringKeys.Kind;
import com.lamslab.launcher.SteeringKeys.Mapping;
import com.lamslab.launcher.SteeringKeys.SeekRamp;

public class SteeringKeysTest {
    static int fail = 0;

    static void ok(String name, boolean c) {
        System.out.println((c ? "PASS " : "FAIL ") + name);
        if (!c) fail++;
    }

    public static void main(String[] a) {
        // 1. SINGLE (không gán DOUBLE → phát ngay lúc UP, không trễ)
        {
            Classifier clf = new Classifier();
            Event d = clf.onKey(85, SteeringKeys.ACTION_DOWN, 0, 1000, false);
            Event u = clf.onKey(85, SteeringKeys.ACTION_UP, 0, 1120, false);
            ok("không gán DOUBLE -> SINGLE ngay lúc UP", d == null && u != null && u.keyCode == 85 && u.kind == Kind.SINGLE);
            ok("không có pending single khi phát ngay", clf.pendingSingleDue(1120) == -1L);
        }

        // 2. SINGLE khi có gán DOUBLE → trễ 350 ms qua pendingSingleDue + poll
        {
            Classifier clf = new Classifier();
            ok("DOWN không phát", clf.onKey(85, SteeringKeys.ACTION_DOWN, 0, 2000, true) == null);
            ok("UP có DOUBLE chưa phát ngay", clf.onKey(85, SteeringKeys.ACTION_UP, 0, 2100, true) == null);
            ok("pendingSingleDue còn 350ms", clf.pendingSingleDue(2100) == 350L);
            ok("poll sớm 2300ms -> null", clf.poll(2300) == null);
            Event s = clf.poll(2450);
            ok("poll đủ 350ms -> SINGLE", s != null && s.keyCode == 85 && s.kind == Kind.SINGLE);
            ok("sau poll không còn pending", clf.pendingSingleDue(2450) == -1L);
        }

        // 3. LONG 700 ms (cả nhánh repeatCount > 0 lẫn nhánh UP trực tiếp không repeat, và UP sau LONG không phát SINGLE)
        {
            Classifier clf = new Classifier();
            clf.onKey(87, SteeringKeys.ACTION_DOWN, 0, 3000, true);
            ok("repeat 400ms chưa LONG", clf.onKey(87, SteeringKeys.ACTION_DOWN, 1, 3400, true) == null);
            Event lg = clf.onKey(87, SteeringKeys.ACTION_DOWN, 2, 3700, true);
            ok("LONG 700ms (repeatCount>0)", lg != null && lg.keyCode == 87 && lg.kind == Kind.LONG);
            ok("repeat tiếp sau LONG -> null", clf.onKey(87, SteeringKeys.ACTION_DOWN, 3, 3900, true) == null);
            ok("UP sau LONG không phát SINGLE", clf.onKey(87, SteeringKeys.ACTION_UP, 0, 4000, true) == null);
            ok("không có pending single sau LONG", clf.pendingSingleDue(4000) == -1L);
        }
        {
            Classifier clf = new Classifier();
            clf.onKey(87, SteeringKeys.ACTION_DOWN, 0, 5000, false);
            Event lg = clf.onKey(87, SteeringKeys.ACTION_UP, 0, 5700, false);
            ok("LONG 700ms (UP không repeat)", lg != null && lg.keyCode == 87 && lg.kind == Kind.LONG);
        }
        {
            Classifier clf = new Classifier();
            clf.onKey(87, SteeringKeys.ACTION_DOWN, 0, 6000, true);
            ok("pendingLongDue không repeat = 900ms", clf.pendingLongDue(6000) == 900L);
            ok("poll 600ms không repeat -> null", clf.poll(6600) == null);
            Event lg = clf.poll(6900);
            ok("LONG qua poll không repeat tại 900ms", lg != null && lg.keyCode == 87 && lg.kind == Kind.LONG);
            ok("UP sau poll LONG -> null", clf.onKey(87, SteeringKeys.ACTION_UP, 0, 7050, true) == null);
        }

        // 4. DOUBLE: 2 lần nhả cách 200 ms
        {
            Classifier clf = new Classifier();
            clf.onKey(88, SteeringKeys.ACTION_DOWN, 0, 1000, true);
            ok("nhả lần 1 chờ double", clf.onKey(88, SteeringKeys.ACTION_UP, 0, 1050, true) == null);
            clf.onKey(88, SteeringKeys.ACTION_DOWN, 0, 1180, true);
            Event dbl = clf.onKey(88, SteeringKeys.ACTION_UP, 0, 1250, true); // cách 200 ms <= 350 ms
            ok("DOUBLE 2 nhả cách 200ms", dbl != null && dbl.keyCode == 88 && dbl.kind == Kind.DOUBLE);
            ok("sau DOUBLE không còn pending single", clf.pendingSingleDue(1250) == -1L && clf.poll(2000) == null);
        }

        // 5. 2 nhả cách 500 ms = 2 SINGLE
        {
            Classifier clf = new Classifier();
            clf.onKey(88, SteeringKeys.ACTION_DOWN, 0, 1000, true);
            ok("nhả 1 tại 1050", clf.onKey(88, SteeringKeys.ACTION_UP, 0, 1050, true) == null);
            Event s1 = clf.poll(1400); // 1050 + 350
            ok("SINGLE 1 phát tại +350ms", s1 != null && s1.keyCode == 88 && s1.kind == Kind.SINGLE);
            clf.onKey(88, SteeringKeys.ACTION_DOWN, 0, 1500, true);
            ok("nhả 2 tại 1550 (cách 500ms)", clf.onKey(88, SteeringKeys.ACTION_UP, 0, 1550, true) == null);
            Event s2 = clf.poll(1900); // 1550 + 350
            ok("SINGLE 2 phát tại +350ms", s2 != null && s2.keyCode == 88 && s2.kind == Kind.SINGLE);
        }

        // 6. Mapping round-trip + chuỗi hỏng + phím hệ thống bị khoá
        {
            Mapping m = new Mapping();
            m.set(85, Kind.SINGLE, SteeringKeys.ACT_PLAY_PAUSE);
            m.set(87, Kind.LONG, SteeringKeys.ACT_EQ_NEXT);
            m.set(87, Kind.DOUBLE, SteeringKeys.ACT_ROAD);
            m.set(SteeringKeys.KEYCODE_VOLUME_UP, Kind.SINGLE, SteeringKeys.ACT_AI); // bị khoá
            m.set(SteeringKeys.KEYCODE_POWER, Kind.LONG, SteeringKeys.ACT_HOME_SCREEN); // bị khoá
            String ser = m.serialize();
            ok("Mapping serialize chuẩn", "85:S=play_pause;87:L=eq_next;87:D=road".equals(ser));

            Mapping m2 = Mapping.parse(ser);
            ok("Mapping round-trip get",
                    "play_pause".equals(m2.get(85, Kind.SINGLE))
                    && "eq_next".equals(m2.get(87, Kind.LONG))
                    && "road".equals(m2.get(87, Kind.DOUBLE))
                    && "system".equals(m2.get(85, Kind.DOUBLE)));
            ok("Mapping hasAny / hasDouble / mappedKeyCount",
                    m2.hasAny(85) && !m2.hasDouble(85)
                    && m2.hasAny(87) && m2.hasDouble(87)
                    && !m2.hasAny(SteeringKeys.KEYCODE_VOLUME_UP)
                    && m2.mappedKeyCount() == 2);

            // Chuỗi hỏng / rỗng / mục sai lẫn mục đúng
            Mapping empty = Mapping.parse("");
            Mapping nil = Mapping.parse(null);
            ok("Mapping rỗng/null an toàn", empty.size() == 0 && nil.size() == 0);
            Mapping mixed = Mapping.parse("abc;85:X=ai;999:S=bogus;24:S=ai;88:S=prev;;-5:S=next;87:L=nav_home");
            ok("Mapping bỏ mục hỏng giữ mục hợp lệ",
                    mixed.size() == 2
                    && "prev".equals(mixed.get(88, Kind.SINGLE))
                    && "nav_home".equals(mixed.get(87, Kind.LONG))
                    && "system".equals(mixed.get(24, Kind.SINGLE)));
        }

        // 7. History tối đa 30 + đếm count + round-trip + chuỗi hỏng
        {
            History h = new History();
            for (int i = 1; i <= 35; i++) {
                h.record(100 + i, "KEY_" + i, 200 + i, "steer \"dev\"", Kind.SINGLE, 1000L + i);
            }
            ok("History tối đa 30 mục (" + h.size() + ")", h.size() == 30);
            ok("History mới nhất ở đầu (135)", h.entries().get(0).keyCode == 135);
            ok("History bỏ 5 mục cũ nhất (101..105)", h.find(101) == null && h.find(105) == null && h.find(106) != null);

            h.record(110, "KEY_10", 210, "steer \"dev\"", Kind.LONG, 9000L);
            h.record(110, "KEY_10", 210, "steer \"dev\"", Kind.DOUBLE, 9500L);
            HistoryEntry e110 = h.find(110);
            ok("History đếm count = 3 + đủ 3 kiểu",
                    e110 != null && e110.count == 3
                    && e110.hasKind(Kind.SINGLE) && e110.hasKind(Kind.LONG) && e110.hasKind(Kind.DOUBLE)
                    && h.entries().get(0).keyCode == 110);

            String js = h.serialize();
            History h2 = History.parse(js);
            HistoryEntry p110 = h2.find(110);
            ok("History round-trip JSON thuần",
                    h2.size() == 30 && p110 != null && p110.count == 3
                    && "steer \"dev\"".equals(p110.device)
                    && "SLD".equals(p110.kindsCode())
                    && p110.lastT == 9500L);

            ok("History chuỗi rỗng/hỏng -> rỗng",
                    History.parse("").size() == 0
                    && History.parse(null).size() == 0
                    && History.parse("{not-array}").size() == 0
                    && History.parse("[{\"k\":85,\"n\":\"A\"").size() == 0
                    && History.parse("broken!!!").size() == 0);
        }

        // 8. 2.1.83 SeekRamp: bước 10/30 s, kẹp 0 và duration-1000, duration <= 0
        {
            ok("SeekRamp TICK_MS = 400", SeekRamp.TICK_MS == 400L);
            ok("SeekRamp nhịp 0..4 = 10 s",
                    SeekRamp.stepMs(0) == 10000L
                    && SeekRamp.stepMs(1) == 10000L
                    && SeekRamp.stepMs(4) == 10000L);
            ok("SeekRamp nhịp >= 5 = 30 s",
                    SeekRamp.stepMs(5) == 30000L
                    && SeekRamp.stepMs(6) == 30000L
                    && SeekRamp.stepMs(20) == 30000L);
            ok("SeekRamp clampPos bình thường",
                    SeekRamp.clampPos(30000L, 10000L, 180000L) == 40000L
                    && SeekRamp.clampPos(30000L, -10000L, 180000L) == 20000L);
            ok("SeekRamp clampPos kẹp 0",
                    SeekRamp.clampPos(5000L, -10000L, 180000L) == 0L
                    && SeekRamp.clampPos(0L, -30000L, 180000L) == 0L);
            ok("SeekRamp clampPos kẹp duration-1000",
                    SeekRamp.clampPos(175000L, 10000L, 180000L) == 179000L
                    && SeekRamp.clampPos(179000L, 30000L, 180000L) == 179000L
                    && SeekRamp.clampPos(200L, 10000L, 500L) == 0L);
            ok("SeekRamp clampPos duration <= 0 chỉ kẹp >= 0",
                    SeekRamp.clampPos(50000L, 30000L, 0L) == 80000L
                    && SeekRamp.clampPos(5000L, -10000L, 0L) == 0L
                    && SeekRamp.clampPos(10000L, 10000L, -1L) == 20000L);
        }

        // 9. 2.1.83 Mapping parse seek_fwd/seek_back + holdSeekAction + cờ đang giữ trên Classifier
        {
            Mapping ms = Mapping.parse("87:S=seek_fwd;88:L=seek_back;89:D=seek_fwd");
            ok("Mapping parse seek_fwd/seek_back",
                    SteeringKeys.ACT_SEEK_FWD.equals(ms.get(87, Kind.SINGLE))
                    && SteeringKeys.ACT_SEEK_BACK.equals(ms.get(88, Kind.LONG))
                    && SteeringKeys.ACT_SEEK_FWD.equals(ms.get(89, Kind.DOUBLE))
                    && "Tua tới 10 s".equals(SteeringKeys.actionLabel(SteeringKeys.ACT_SEEK_FWD))
                    && "Tua lùi 10 s".equals(SteeringKeys.actionLabel(SteeringKeys.ACT_SEEK_BACK))
                    && SteeringKeys.seekDirection(SteeringKeys.ACT_SEEK_FWD) == 1
                    && SteeringKeys.seekDirection(SteeringKeys.ACT_SEEK_BACK) == -1
                    && SteeringKeys.seekDirection(SteeringKeys.ACT_NEXT) == 0);
            ok("Mapping serialize seek_fwd/seek_back",
                    "87:S=seek_fwd;88:L=seek_back;89:D=seek_fwd".equals(ms.serialize()));

            Mapping mh = new Mapping();
            mh.set(87, Kind.SINGLE, SteeringKeys.ACT_SEEK_FWD); // LONG mặc định -> giữ tua tới
            mh.set(88, Kind.SINGLE, SteeringKeys.ACT_PREV);
            mh.set(88, Kind.LONG, SteeringKeys.ACT_SEEK_BACK);  // LONG gán seek_back -> giữ tua lùi
            mh.set(89, Kind.SINGLE, SteeringKeys.ACT_SEEK_FWD);
            mh.set(89, Kind.LONG, SteeringKeys.ACT_EQ_NEXT);    // LONG gán việc khác -> không giữ tua
            mh.set(90, Kind.DOUBLE, SteeringKeys.ACT_SEEK_FWD); // chỉ DOUBLE -> không giữ tua
            ok("holdSeekAction đúng luật SINGLE/LONG",
                    SteeringKeys.ACT_SEEK_FWD.equals(mh.holdSeekAction(87))
                    && SteeringKeys.ACT_SEEK_BACK.equals(mh.holdSeekAction(88))
                    && mh.holdSeekAction(89) == null
                    && mh.holdSeekAction(90) == null
                    && mh.holdSeekAction(85) == null);

            Classifier clf = new Classifier();
            ok("ban đầu không giữ", !clf.isHolding() && clf.holdingKey() == 0);
            clf.onKey(87, SteeringKeys.ACTION_DOWN, 0, 1000, false);
            ok("sau DOWN đang giữ chưa LONG", clf.isHolding(87) && !clf.isHoldingLong(87) && clf.holdingKey() == 87);
            Event lg = clf.poll(1900);
            ok("sau poll LONG (900ms không repeat) vẫn đang giữ", lg != null && lg.kind == Kind.LONG && clf.isHolding(87) && clf.isHoldingLong(87));
            Event up = clf.onKey(87, SteeringKeys.ACTION_UP, 0, 2400, false);
            ok("sau UP dừng giữ và không phát SINGLE", up == null && !clf.isHolding() && !clf.isHolding(87) && !clf.isHoldingLong(87));

            // Nhả ngay >= LONG_MS không qua poll -> phát LONG nhưng isHolding = false (không khởi động lặp)
            clf.onKey(87, SteeringKeys.ACTION_DOWN, 0, 3000, false);
            Event lgUp = clf.onKey(87, SteeringKeys.ACTION_UP, 0, 3700, false);
            ok("UP >= LONG_MS phát LONG nhưng không còn đang giữ", lgUp != null && lgUp.kind == Kind.LONG && !clf.isHolding(87));
        }

        // 10. 2.1.84 Chống bấm thường thành giữ (sawRepeat + LONG_NOREPEAT_MS = 900)
        {
            ok("LONG_NOREPEAT_MS = 900", SteeringKeys.LONG_NOREPEAT_MS == 900L);

            // DOWN không repeat, poll ở 700 ms -> không LONG; ở 950 ms -> LONG
            Classifier clf = new Classifier();
            clf.onKey(87, SteeringKeys.ACTION_DOWN, 0, 10000, false);
            ok("DOWN không repeat: sawRepeat=false", !clf.sawRepeat());
            ok("DOWN không repeat, poll ở 700ms -> không LONG", clf.poll(10700) == null && !clf.isHoldingLong(87));
            Event lg = clf.poll(10950);
            ok("DOWN không repeat, poll ở 950ms -> LONG", lg != null && lg.keyCode == 87 && lg.kind == Kind.LONG);

            // DOWN có repeat ở 650 ms -> LONG ngay
            Classifier clfRep = new Classifier();
            clfRep.onKey(87, SteeringKeys.ACTION_DOWN, 0, 20000, false);
            ok("DOWN repeat ở 400ms đặt sawRepeat=true, chưa LONG",
                    clfRep.onKey(87, SteeringKeys.ACTION_DOWN, 1, 20400, false) == null
                    && clfRep.sawRepeat() && clfRep.pendingLongDue(20400) == 200L);
            Event lgRep = clfRep.onKey(87, SteeringKeys.ACTION_DOWN, 2, 20650, false);
            ok("DOWN repeat ở 650ms -> LONG", lgRep != null && lgRep.keyCode == 87 && lgRep.kind == Kind.LONG);

            // DOWN có repeat ở 400ms rồi poll ở 600ms -> LONG
            Classifier clfRepPoll = new Classifier();
            clfRepPoll.onKey(87, SteeringKeys.ACTION_DOWN, 0, 25000, false);
            clfRepPoll.onKey(87, SteeringKeys.ACTION_DOWN, 1, 25400, false);
            Event lgRepPoll = clfRepPoll.poll(25600);
            ok("DOWN có repeat + poll ở 600ms -> LONG", lgRepPoll != null && lgRepPoll.keyCode == 87 && lgRepPoll.kind == Kind.LONG);

            // UP ở 300 ms -> SINGLE
            Classifier clfUp = new Classifier();
            clfUp.onKey(87, SteeringKeys.ACTION_DOWN, 0, 30000, false);
            Event s300 = clfUp.onKey(87, SteeringKeys.ACTION_UP, 0, 30300, false);
            ok("UP ở 300ms -> SINGLE", s300 != null && s300.keyCode == 87 && s300.kind == Kind.SINGLE);
        }

        // 11. 2.1.84 KeyLog vòng 50 mục + serialize/parse + formatLine
        {
            ok("MAX_KEY_LOG = 50", SteeringKeys.MAX_KEY_LOG == 50);
            KeyLog kl = new KeyLog();
            for (int i = 1; i <= 55; i++) {
                kl.record(1700000000000L + i * 1000L, 80 + (i % 10), "KEY_" + i, 100 + i, 3,
                        i % 2 == 0 ? (100L + i) : -1L, i % 3 == 0, i % 2 == 0 ? "S" : "L", "Bài \"tiếp\" " + i);
            }
            ok("KeyLog giới hạn 50 mục (" + kl.size() + ")", kl.size() == 50);
            KeyLogEntry top = kl.entries().get(0);
            KeyLogEntry last = kl.entries().get(49);
            ok("KeyLog mới nhất ở đầu (KEY_55), bỏ 5 mục cũ nhất (cuối KEY_6)",
                    "KEY_55".equals(top.name) && "KEY_6".equals(last.name));
            ok("KeyLog holdLabel không có UP khi holdMs < 0",
                    "không có UP".equals(top.holdLabel()) && "154ms".equals(kl.entries().get(1).holdLabel()));
            String line = top.formatLine("14:22:08");
            ok("KeyLog formatLine đủ trường",
                    line.contains("14:22:08") && line.contains("KEY_55(85)") && line.contains("sc=155")
                    && line.contains("dev=3") && line.contains("không có UP") && line.contains("[L]"));

            String js = kl.serialize();
            KeyLog kl2 = KeyLog.parse(js);
            KeyLogEntry pTop = kl2.entries().get(0);
            ok("KeyLog round-trip serialize/parse",
                    kl2.size() == 50
                    && pTop.timeMs == top.timeMs
                    && pTop.keyCode == top.keyCode
                    && "KEY_55".equals(pTop.name)
                    && pTop.scanCode == 155
                    && pTop.deviceId == 3
                    && pTop.holdMs == -1L
                    && pTop.repeat == top.repeat
                    && "L".equals(pTop.kind)
                    && "Bài \"tiếp\" 55".equals(pTop.action));

            ok("KeyLog chuỗi rỗng/hỏng -> rỗng an toàn",
                    KeyLog.parse("").size() == 0
                    && KeyLog.parse(null).size() == 0
                    && KeyLog.parse("not-json").size() == 0
                    && KeyLog.parse("[{\"k\":85,\"n\":\"A\"").size() == 0);
        }

        // 12. 2.1.85 KeyLog nguồn "A" / "W" + tương thích JSON cũ không có trường "s"
        {
            KeyLog kl = new KeyLog();
            kl.record(1700000001000L, 87, "KEYCODE_MEDIA_NEXT", 163, 2, 120L, false, "D", "Tua +10 s", "A");
            kl.record(1700000002000L, 88, "KEYCODE_MEDIA_PREVIOUS", 165, 2, 700L, true, "L", "Tua -10 s", "W");
            KeyLogEntry wTop = kl.entries().get(0);
            KeyLogEntry aNext = kl.entries().get(1);
            ok("KeyLog formatLine hiện [A] / [W]",
                    wTop.formatLine("17:45:02").contains("17:45:02 [W] KEYCODE_MEDIA_PREVIOUS(88)")
                    && aNext.formatLine("17:45:01").contains("17:45:01 [A] KEYCODE_MEDIA_NEXT(87)"));

            KeyLog kl2 = KeyLog.parse(kl.serialize());
            ok("KeyLog round-trip nguồn A/W",
                    kl2.size() == 2
                    && "W".equals(kl2.entries().get(0).source)
                    && "A".equals(kl2.entries().get(1).source));

            KeyLog legacy = KeyLog.parse("[{\"t\":1700000000000,\"k\":87,\"n\":\"KEY_87\",\"sc\":163,\"d\":2,\"h\":80,\"r\":0,\"kd\":\"S\",\"a\":\"Bài tiếp\"}]");
            ok("KeyLog JSON cũ thiếu trường s -> source rỗng",
                    legacy.size() == 1
                    && "".equals(legacy.entries().get(0).source)
                    && !legacy.entries().get(0).formatLine("17:00:00").contains("[]"));
        }

        if (fail > 0) {
            System.out.println(fail + " FAIL");
            System.exit(1);
        }
        System.out.println("SteeringKeysTest OK");
    }
}

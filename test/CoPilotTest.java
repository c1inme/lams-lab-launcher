import com.lamslab.launcher.CoPilot;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.*;

/** 2.1.73: test "Vợ Ngồi Cạnh" – Java thuần, JSON parse bằng parser tối giản tự viết. */
public class CoPilotTest {
    static int fail = 0;
    static void ok(boolean c, String m) { if (!c) { fail++; System.out.println("FAIL " + m); } }

    // ---- parser JSON tối giản ----
    static String js; static int p;
    static Object parse(String s) { js = s; p = 0; return val(); }
    static void ws() { while (p < js.length() && Character.isWhitespace(js.charAt(p))) p++; }
    static Object val() {
        ws(); char c = js.charAt(p);
        if (c == '{') { Map<String, Object> m = new LinkedHashMap<String, Object>(); p++; ws();
            if (js.charAt(p) == '}') { p++; return m; }
            while (true) { ws(); String k = str(); ws(); p++; m.put(k, val()); ws(); if (js.charAt(p++) == '}') return m; } }
        if (c == '[') { List<Object> l = new ArrayList<Object>(); p++; ws();
            if (js.charAt(p) == ']') { p++; return l; }
            while (true) { l.add(val()); ws(); if (js.charAt(p++) == ']') return l; } }
        if (c == '"') return str();
        if (js.startsWith("true", p)) { p += 4; return Boolean.TRUE; }
        if (js.startsWith("false", p)) { p += 5; return Boolean.FALSE; }
        int q = p; while (p < js.length() && "-+.0123456789eE".indexOf(js.charAt(p)) >= 0) p++;
        return Double.parseDouble(js.substring(q, p));
    }
    static String str() {
        StringBuilder b = new StringBuilder(); p++;
        while (js.charAt(p) != '"') { char c = js.charAt(p++); if (c == '\\') { char n = js.charAt(p++); if (n == 'u') { b.append((char) Integer.parseInt(js.substring(p, p + 4), 16)); p += 4; } else b.append(n == 'n' ? '\n' : n); } else b.append(c); }
        p++; return b.toString();
    }

    @SuppressWarnings("unchecked")
    static List<CoPilot.Scenario> load() throws Exception {
        String t = new String(Files.readAllBytes(Paths.get("assets/copilot.json")), StandardCharsets.UTF_8);
        List<CoPilot.Scenario> r = new ArrayList<CoPilot.Scenario>();
        for (Object o : (List<Object>) parse(t)) {
            Map<String, Object> m = (Map<String, Object>) o;
            List<Object> say = (List<Object>) m.get("say");
            String[] sy = new String[say.size()]; for (int i = 0; i < sy.length; i++) sy[i] = (String) say.get(i);
            r.add(new CoPilot.Scenario((String) m.get("id"), ((Double) m.get("prio")).intValue(), ((Double) m.get("cooldownSec")).intValue(), (Map<String, Object>) m.get("when"), sy));
        }
        return r;
    }

    static CoPilot.Ctx ctx(long now) { CoPilot.Ctx c = new CoPilot.Ctx(); c.nowMs = now; c.speed = 70; c.hour = 10; c.limit = 50; c.who = "bác tài"; return c; }
    static void up(CoPilot.Ctx c, int type, int dist, int lim) { c.upType = new int[]{type}; c.upDist = new int[]{dist}; c.upLim = new int[]{lim}; }

    public static void main(String[] a) throws Exception {
        List<CoPilot.Scenario> all = load();
        // --- JSON ---
        ok(all.size() >= 100, "kịch bản >= 100: " + all.size());
        Set<String> ids = new HashSet<String>();
        Map<String, Set<String>> need = new HashMap<String, Set<String>>();
        need.put("dist", set("upcoming")); need.put("next", set("upcoming")); need.put("overnext", set("upcoming"));
        need.put("limit", set("overLimitBy", "overLimitMax", "limitMin")); need.put("over", set("overLimitBy", "overLimitMax", "limitMin"));
        need.put("min", set("driveMinMin")); need.put("fuel", set("fuelPctMax")); need.put("temp", set("coolantMin")); need.put("volt", set("battVMax")); need.put("kid", set("kid"));
        need.put("atf", set("atfMin", "atfMax", "atfRiseMin")); need.put("gear", set("gearMin", "gearMax", "lowGearRevSecMin"));
        need.put("cyl", set("misfireCylMin")); need.put("tire", set("tireMinBarMax"));
        need.put("oil", set("oilTempMin")); need.put("soc", set("battSocMax"));
        for (CoPilot.Scenario s : all) {
            ok(ids.add(s.id), "id trùng " + s.id);
            ok(s.say.length >= 2 && s.say.length <= 4, "2–4 câu: " + s.id);
            ok(s.prio >= 1 && s.prio <= 4 && s.cooldownSec > 0, "prio/cooldown " + s.id);
            for (String k : s.when.keySet()) ok(CoPilot.KNOWN_KEYS.contains(k), "khoá lạ " + k + " ở " + s.id);
            for (String t : s.say) {
                ok(t.replaceAll("\\{[a-z]+\\}", "x").split(" ").length <= 25, "quá 25 chữ " + s.id);
                ok(!t.toLowerCase().contains("vợ"), "tự xưng vợ " + s.id);
                for (int i = 0; i < t.length(); i++) ok(t.charAt(i) < 0x2190, "emoji " + s.id);
                java.util.regex.Matcher m = java.util.regex.Pattern.compile("\\{([^}]*)\\}").matcher(t);
                while (m.find()) {
                    String v = m.group(1);
                    ok(CoPilot.VARS_ORIG.contains(v), "biến lạ {" + v + "} ở " + s.id);
                    Set<String> rq = need.get(v);
                    if (rq != null) { boolean has = false; for (String k : rq) if (s.when.containsKey(k)) has = true; ok(has, "biến {" + v + "} thiếu điều kiện ở " + s.id); }
                }
            }
        }
        // điền hết biến: chạy 1 kịch bản mẫu
        CoPilot.Ctx c = ctx(1000000);
        CoPilot cp = new CoPilot(all, new Random(1));
        for (int i = 0; i < 6; i++) { c.nowMs += 1000; c.speed = 70; cp.tick(c); }
        up(c, 8, 300, 0); c.nowMs += 1000;
        CoPilot.Line ln = cp.tick(c);
        ok(ln != null && ln.id.startsWith("res_in_mid"), "RES_IN 300 m + 70 steady → nhóm A: " + (ln == null ? null : ln.id));
        ok(ln != null && ln.text.indexOf('{') < 0 && ln.text.indexOf('}') < 0, "biến thay hết: " + (ln == null ? null : ln.text));
        // 25 s: tối đa 1 câu
        int n = 1; long t0 = c.nowMs;
        for (int i = 1; i <= 24; i++) { c.nowMs = t0 + i * 1000; if (cp.tick(c) != null) n++; }
        ok(n == 1, "25 s chỉ 1 câu: " + n);
        // cooldown: cùng id không lặp trong 600 s
        int rep = 0;
        for (int i = 25; i < 590; i++) { c.nowMs = t0 + i * 1000; CoPilot.Line l2 = cp.tick(c); if (l2 != null && l2.id.equals(ln.id) && i < 300) rep++; }
        ok(rep == 0, "cooldown riêng đúng: " + rep);
        // đang decel → khen hoặc im
        cp = new CoPilot(all, new Random(2)); c = ctx(5000000);
        for (int i = 0; i < 6; i++) { c.nowMs += 1000; c.speed = 90 - i * 3; cp.tick(c); }
        up(c, 8, 120, 0);
        CoPilot.Line first = null;
        for (int i = 6; i < 12; i++) { c.nowMs += 1000; c.speed = 90 - i * 3; first = cp.tick(c); if (first != null) break; }
        ok(first == null || first.id.endsWith("decel"), "decel → khen/im: " + (first == null ? null : first.id));
        // no-pass + turnL 3 s → câu C ; turnR → im
        cp = new CoPilot(all, new Random(3)); c = ctx(9000000); c.noPass = true; c.hasObd = true; c.turnL = true; c.speed = 55; c.heading = 90;
        CoPilot.Line cl = null;
        for (int i = 0; i < 4 && cl == null; i++) { c.nowMs += 1000; cl = cp.tick(c); }
        ok(cl != null && cl.id.startsWith("nopass"), "cấm vượt + xi nhan trái → nhóm C: " + (cl == null ? null : cl.id));
        cp = new CoPilot(all, new Random(3)); c = ctx(9000000); c.noPass = true; c.hasObd = true; c.turnR = true; c.speed = 55;
        int cnt = 0; for (int i = 0; i < 20; i++) { c.nowMs += 1000; if (cp.tick(c) != null) cnt++; }
        ok(cnt == 0, "xi nhan phải → im: " + cnt);
        // người lạ chỉ nhận câu lịch sự; chủ xe không nhận câu người lạ
        cp = new CoPilot(all, new Random(4)); c = ctx(1); c.riderUnknown = true; c.limit = 50; c.speed = 60;
        CoPilot.Line sl = null; for (int i = 0; i < 4 && sl == null; i++) { c.nowMs += 1000; sl = cp.tick(c); }
        ok(sl != null && sl.id.startsWith("stranger_"), "người lạ → câu lịch sự");
        // luật chung: TTS đang nói, cảnh báo 10 s, tắt, mức ít nói
        cp = new CoPilot(all, new Random(5)); c = ctx(1); c.noPass = true; c.hasObd = true; c.turnL = true;
        c.ttsBusy = true; int tb = 0; for (int i = 0; i < 10; i++) { c.nowMs += 1000; if (cp.tick(c) != null) tb++; }
        ok(tb == 0, "TTS đang nói → im");
        c.ttsBusy = false; c.lastAlertMs = c.nowMs; tb = 0; for (int i = 0; i < 8; i++) { c.nowMs += 1000; c.lastAlertMs = c.nowMs - 3000; if (cp.tick(c) != null) tb++; }
        ok(tb == 0, "sau cảnh báo 10 s → im");
        c.lastAlertMs = 0; c.nowMs += 1000; ok(cp.tick(c) != null, "hết 10 s → nói");
        cp = new CoPilot(all, new Random(5)); c = ctx(1); c.on = false; c.noPass = true; c.hasObd = true; c.turnL = true;
        tb = 0; for (int i = 0; i < 10; i++) { c.nowMs += 1000; if (cp.tick(c) != null) tb++; }
        ok(tb == 0, "tắt công tắc → im");
        // trần 12 câu/giờ (mức Vừa) và Nhiều bỏ trần
        for (int lvl = CoPilot.MID; lvl <= CoPilot.MANY; lvl++) {
            cp = new CoPilot(Arrays.asList(new CoPilot.Scenario("t", 2, 1, new HashMap<String, Object>(), new String[]{"câu thử một hai ba bốn"})), new Random(6));
            c = ctx(1); c.level = lvl; int said = 0;
            for (int i = 0; i < 3600; i++) { c.nowMs += 1000; if (cp.tick(c) != null) said++; }
            if (lvl == CoPilot.MID) ok(said <= 12, "trần 12/giờ: " + said); else ok(said > 12, "Nhiều bỏ trần: " + said);
        }
        // đà tốc độ: tăng rồi giảm
        cp = new CoPilot(Arrays.asList(new CoPilot.Scenario("d", 3, 1, mapOf("trend", "decel"), new String[]{"đang giảm ga"})), new Random(7));
        c = ctx(1); int got = 0; for (int i = 0; i < 40; i++) { c.nowMs += 1000; c.speed = 120 - i * 3; if (cp.tick(c) != null) got++; }
        ok(got >= 1, "nhận ra decel (hồi quy 5 s)");
        // mức Ít nói chỉ prio ≤ 2
        cp = new CoPilot(Arrays.asList(new CoPilot.Scenario("p3", 3, 1, new HashMap<String, Object>(), new String[]{"câu thử một hai ba bốn"})), new Random(8));
        c = ctx(1); c.level = CoPilot.FEW; c.nowMs += 1000; ok(cp.tick(c) == null, "Ít nói bỏ prio 3");
        // bộ câu rỗng → cần hỏi AI
        cp = new CoPilot(Arrays.asList(new CoPilot.Scenario("empty", 2, 1, new HashMap<String, Object>(), new String[0])), new Random(9));
        c = ctx(1); c.nowMs += 1000; ok(cp.tick(c) == null && "empty".equals(cp.takeNeed()), "bộ rỗng → báo cần AI");
        // định dạng khoảng cách
        ok(CoPilot.fmtDist(310).equals("300 mét") && CoPilot.fmtDist(1000).equals("1 cây số") && CoPilot.fmtDist(1480).equals("1,5 cây số"), "fmtDist");

        // --- gộp câu học ---
        CoPilot base = new CoPilot(all, new Random(1));
        Map<String, Set<String>> al = base.allowedVars(); Map<String, String[]> orig = base.origSay();
        Map<String, List<String>> learned = new HashMap<String, List<String>>(), inc = new HashMap<String, List<String>>();
        String rid = "res_in_mid_fast";
        String longT = "một hai ba bốn năm sáu bảy tám chín mười một hai ba bốn năm sáu bảy tám chín mười một hai ba bốn năm sáu";
        inc.put(rid, new ArrayList<String>(Arrays.asList(
                "Khu dân cư tới nơi rồi {who}, mình nhả ga nhẹ nhàng nha.",   // ok
                longT,                                                          // quá dài
                "Mình giảm {abc} chút nha {who}.",                              // biến lạ
                "Sắp tới khu dân cư rồi 😀 mình giảm ga nha",                    // emoji
                "Xin lỗi, vợ nhắc mình giảm ga nha {who}.",                     // xưng vợ
                "{who} ơi cách {dist} nữa là khu dân cư, mình giảm ga nha.",   // ok
                orig.get(rid)[0],                                               // trùng câu gốc
                "{who} ơi, {fuel} phần trăm xăng thôi mà.")));                  // biến không có trong câu gốc
        inc.put("khong_ton_tai", new ArrayList<String>(Arrays.asList("Câu này vào id không có nha {who}.")));
        int added = CoPilot.merge(learned, al, orig, inc);
        ok(added == 2, "chỉ 2 câu hợp lệ: " + added);
        ok(learned.get(rid).size() == 2 && !learned.containsKey("khong_ton_tai"), "id lạ bị bỏ");
        ok(orig.get(rid).length == 2, "câu gốc nguyên vẹn");
        // trần 6 câu, bỏ cũ nhất
        Map<String, List<String>> inc2 = new HashMap<String, List<String>>(); List<String> many = new ArrayList<String>();
        for (int i = 0; i < 9; i++) many.add("Câu học số " + i + " cho {who} nhé, mình giảm ga nha.");
        inc2.put(rid, many);
        CoPilot.merge(learned, al, orig, inc2);
        ok(learned.get(rid).size() == CoPilot.LEARNED_CAP, "trần 6 câu: " + learned.get(rid).size());
        ok(learned.get(rid).contains("Câu học số 8 cho {who} nhé, mình giảm ga nha.") && !learned.get(rid).contains("Câu học số 0 cho {who} nhé, mình giảm ga nha."), "bỏ câu cũ nhất");
        ok(orig.get(rid).length == 2 && all.get(0).say.length >= 2, "gộp không đụng câu gốc");
        // câu học được dùng chung với câu gốc
        base.setLearned(learned);
        ok(base.learnedCopy().get(rid).size() == 6, "setLearned");
        // câu học cho biển lạ
        CoPilot lp = new CoPilot(all, new Random(11));
        Map<String, Set<String>> al2 = new HashMap<String, Set<String>>(); al2.put("road_x", set("who", "dist"));
        Map<String, List<String>> l2 = new HashMap<String, List<String>>(), i3 = new HashMap<String, List<String>>();
        i3.put("road_x", new ArrayList<String>(Arrays.asList("Phía trước {dist} có biển lạ, mình chú ý nha {who}.")));
        CoPilot.merge(l2, al2, new HashMap<String, String[]>(), i3); lp.setLearned(l2);
        c = ctx(1); c.nowMs += 1000;
        CoPilot.Line vl = lp.pickLearned("road_x", c, 200, 600);
        ok(vl != null && vl.text.contains("200 mét") && vl.text.indexOf('{') < 0, "pickLearned điền biến");
        c.nowMs += 30000; ok(lp.pickLearned("road_x", c, 200, 600) == null, "pickLearned cooldown theo loại");

        // QA: người lạ + nước nóng → vẫn nói câu chung; GPS nhiễu 50→80→50 không báo; chặn câu tự xưng anh/em
        cp = new CoPilot(all, new Random(12)); c = ctx(1); c.riderUnknown = true; c.coolant = 112; c.speed = 60;
        CoPilot.Line cw = null; for (int i = 0; i < 4 && cw == null; i++) { c.nowMs += 1000; cw = cp.tick(c); }
        ok(cw != null && cw.id.startsWith("coolant_"), "người lạ + coolant cao vẫn nói: " + (cw == null ? null : cw.id));
        cp = new CoPilot(all, new Random(12)); c = ctx(1); c.hasObd = false; int spikes = 0;
        double[] seq = {50, 50, 50, 50, 50, 80, 50, 50, 50, 50, 50, 50};
        for (double v : seq) { c.nowMs += 1000; c.speed = v; CoPilot.Line sl2 = cp.tick(c); if (sl2 != null && sl2.id.startsWith("harsh")) spikes++; }
        ok(spikes == 0, "50→80→50 không báo harsh");
        Set<String> wo = set("who");
        ok(CoPilot.checkLine("Anh nhắc mình giảm ga nha", wo) == null && CoPilot.checkLine("Em thấy mình nên chạy chậm", wo) == null, "chặn câu tự xưng anh/em");
        ok(CoPilot.checkLine("{who} ơi, mình giảm ga nha", wo) != null, "{who} vẫn qua");

        // --- 2.1.77: hiểu người, hiểu xe ---
        cp = new CoPilot(all, new Random(21)); c = cabin("family", 45, "");
        CoPilot.Line cb = run(cp, c);
        ok(cb != null && cb.id.startsWith("cabin_stuffy_mild"), "cabin bí: cả nhà 45 phút → có câu: " + (cb == null ? null : cb.id));
        ok(cb != null && !cb.text.matches(".*\\d.*"), "câu cabin không đọc số người");
        cp = new CoPilot(all, new Random(21)); c = cabin("family", 45, "rain");
        cb = run(cp, c);
        ok(cb == null || !cb.id.startsWith("cabin_"), "trời mưa → không gợi ý mở cửa: " + (cb == null ? null : cb.id));
        cp = new CoPilot(all, new Random(21)); c = cabin("alone", 30, "");
        ok(run(cp, c) == null, "một mình 30 phút → im");
        cp = new CoPilot(all, new Random(21)); c = cabin("alone", 95, "");
        ok(runIds(cp, c).contains("cabin_stuffy_mild"), "một mình 95 phút → có câu cabin");
        cp = new CoPilot(all, new Random(21)); c = cabin("guest", 65, "");
        cb = run(cp, c); ok(cb != null && cb.id.startsWith("cabin_stuffy"), "có khách 65 phút → có câu");
        cp = new CoPilot(all, new Random(21)); c = cabin("family", 45, ""); c.tempOut = 34;
        cb = run(cp, c); ok(cb != null && cb.id.equals("cabin_stuffy_hot"), "trời nóng → gợi ý lấy gió ngoài: " + (cb == null ? null : cb.id));
        cp = new CoPilot(all, new Random(21)); c = cabin("family", 45, ""); c.sunroof = true;
        cb = run(cp, c); ok(cb == null || !cb.id.startsWith("cabin_"), "cửa sổ trời đã mở → không bảo mở");
        // cửa sổ trời mở + mưa → nhắc đóng
        cp = new CoPilot(all, new Random(22)); c = cabin("alone", 5, "rain"); c.sunroof = true;
        cb = run(cp, c); ok(cb != null && cb.id.equals("sunroof_open_rain"), "mưa + cửa sổ trời mở → nhắc đóng: " + (cb == null ? null : cb.id));
        // máy nguội đạp mạnh
        cp = new CoPilot(all, new Random(23)); c = cabin("alone", 5, ""); c.coolant = 45; c.rpm = 3500;
        cb = run(cp, c); ok(cb != null && cb.id.equals("cold_engine_rev"), "máy nguội + vòng tua cao: " + (cb == null ? null : cb.id));
        // Ngưỡng nhắc xăng: 40 km không nhắc, ≤ 25 km mới nhắc
        cp = new CoPilot(all, new Random(24)); c = cabin("alone", 5, ""); c.rangeKm = 40;
        cb = run(cp, c); ok(cb == null || !cb.id.startsWith("fuel_"), "xăng 40 km → không nhắc: " + (cb == null ? null : cb.id));
        cp = new CoPilot(all, new Random(24)); c = cabin("alone", 5, ""); c.rangeKm = 20;
        cb = run(cp, c); ok(cb != null && cb.id.equals("fuel_range_25"), "xăng ≤ 25 km → nhắc: " + (cb == null ? null : cb.id));
        // ắc quy yếu dần, thói quen giờ đi
        cp = new CoPilot(all, new Random(25)); c = cabin("alone", 5, ""); c.battTrend = true;
        cb = run(cp, c); ok(cb != null && cb.id.equals("battery_trend_down"), "ắc quy yếu dần: " + (cb == null ? null : cb.id));
        cp = new CoPilot(all, new Random(26)); c = cabin("alone", 2, ""); c.habit = "early";
        cb = run(cp, c); ok(cb != null && cb.id.equals("habit_early_departure"), "đi sớm hơn thói quen: " + (cb == null ? null : cb.id));
        // một mình về khuya
        cp = new CoPilot(all, new Random(27)); c = cabin("alone", 40, ""); c.hour = 22;
        cb = run(cp, c); ok(cb != null && cb.id.equals("alone_late_night"), "một mình về khuya: " + (cb == null ? null : cb.id));
        cp = new CoPilot(all, new Random(27)); c = cabin("guest", 40, ""); c.hour = 22;
        cb = run(cp, c); ok(cb == null || !cb.id.equals("alone_late_night"), "có khách thì không nhắc một mình");
        // kẹt xe lâu: chậm 11 phút
        cp = new CoPilot(all, new Random(28)); c = cabin("alone", 20, ""); c.speed = 6;
        CoPilot.Line jl = null;
        for (int i = 0; i < 700 && jl == null; i++) { c.nowMs += 1000; jl = cp.tick(c); }
        ok(jl != null && jl.id.equals("jam_long_10"), "kẹt xe > 10 phút: " + (jl == null ? null : jl.id));
        // trẻ em: giảm mức nói (bỏ prio >= 4) + câu riêng khi phanh gắt
        CoPilot p4 = new CoPilot(Arrays.asList(new CoPilot.Scenario("p4", 4, 1, new HashMap<String, Object>(), new String[]{"câu thử một hai ba bốn"})), new Random(29));
        c = ctx(1); c.nowMs += 1000; ok(p4.tick(c) != null, "không có bé: prio 4 vẫn nói");
        p4 = new CoPilot(Arrays.asList(new CoPilot.Scenario("p4", 4, 1, new HashMap<String, Object>(), new String[]{"câu thử một hai ba bốn"})), new Random(29));
        c = ctx(1); c.kid = true; c.nowMs += 1000; ok(p4.tick(c) == null, "có bé: bỏ prio 4");
        cp = new CoPilot(all, new Random(30)); c = cabin("alone", 5, "");
        for (int i = 0; i < 6; i++) { c.nowMs += 1000; c.speed = 60; cp.tick(c); }
        c.crew = "kid"; c.kid = true; c.nowMs += 1000; c.speed = 47; cb = cp.tick(c);
        ok(cb != null && cb.id.equals("kid_after_brake") && cb.text.contains("bé"), "bé + phanh gắt → nhắc êm: " + (cb == null ? null : cb.text));
        cp = new CoPilot(all, new Random(30)); c = cabin("alone", 5, "");
        for (int i = 0; i < 6; i++) { c.nowMs += 1000; c.speed = 60; cp.tick(c); }
        c.crew = "kid"; c.kid = true; c.kidName = "bé Na"; c.nowMs += 1000; c.speed = 47; cb = cp.tick(c);
        ok(cb != null && cb.text.contains("bé Na") && cb.text.indexOf('{') < 0, "dùng tên bé đã khai: " + (cb == null ? null : cb.text));
        cp = new CoPilot(all, new Random(31)); c = cabin("guest", 5, "");
        for (int i = 0; i < 6; i++) { c.nowMs += 1000; c.speed = 60; cp.tick(c); }
        c.nowMs += 1000; c.speed = 47; cb = cp.tick(c);
        ok(cb != null && cb.id.equals("guest_after_brake"), "có khách + phanh gắt → câu lịch sự: " + (cb == null ? null : cb.id));
        // cảnh báo ngưỡng cabin
        ok(CoPilot.cabinLimitMin("alone") == 90 && CoPilot.cabinLimitMin("kid") == 60 && CoPilot.cabinLimitMin("guest") == 60 && CoPilot.cabinLimitMin("family") == 40, "ngưỡng cabin theo nhóm");
        // 2.1.87 (T01): nextDriveStart (dừng 3 phút -> giữ start; nghỉ 16 phút -> start mới; start 0 -> now)
        long s0 = 1_000_000L;
        long restAt = s0 + 40 * 60_000L;
        ok(CoPilot.nextDriveStart(s0, restAt, restAt + 3 * 60_000L) == s0, "nextDriveStart dừng 3 phút giữ start");
        ok(CoPilot.nextDriveStart(s0, restAt, restAt + 15 * 60_000L) == restAt + 15 * 60_000L, "nextDriveStart nghỉ 15 phút start mới");
        ok(CoPilot.nextDriveStart(s0, restAt, restAt + 16 * 60_000L) == restAt + 16 * 60_000L, "nextDriveStart nghỉ 16 phút start mới");
        ok(CoPilot.nextDriveStart(0L, 0L, 500_000L) == 500_000L, "nextDriveStart start 0 -> now");
        ok(CoPilot.nextDriveStart(s0, 0L, s0 + 20 * 60_000L) == s0, "nextDriveStart restFrom 0 giữ start");
        // 2.1.96 (T02): đạp ga gắt theo chân ga PID 0x49 + fallback slope khi pedal NaN
        // pedal 70 + slope 2: 1 nhịp chưa báo, giữ ≥1 s (2 nhịp liên tiếp) → harsh_accel
        cp = new CoPilot(all, new Random(32)); c = cabin("alone", 5, ""); c.pedal = 70;
        double[] s2 = {30, 32, 34, 36};
        CoPilot.Line ha1 = null;
        for (double v : s2) { c.nowMs += 1000; c.speed = v; CoPilot.Line l = cp.tick(c); if (l != null) ha1 = l; }
        ok(ha1 == null, "pedal 70 + slope 2 mới 1 nhịp → chưa harsh: " + (ha1 == null ? null : ha1.id));
        c.nowMs += 1000; c.speed = 38; ha1 = cp.tick(c);
        ok(ha1 != null && ha1.id.equals("harsh_accel"), "pedal 70 + slope 2 giữ ≥1 s (2 nhịp) → harsh_accel: " + (ha1 == null ? null : ha1.id));
        // pedal 70 chỉ 1 nhịp rồi nhả ga → KHÔNG harsh
        cp = new CoPilot(all, new Random(32)); c = cabin("alone", 5, ""); c.pedal = 70;
        CoPilot.Line haBrief = null;
        for (double v : new double[]{30, 32, 34, 36}) { c.nowMs += 1000; c.speed = v; CoPilot.Line l = cp.tick(c); if (l != null) haBrief = l; }
        c.pedal = 20; c.nowMs += 1000; c.speed = 38; CoPilot.Line lAfter = cp.tick(c); if (lAfter != null) haBrief = lAfter;
        ok(haBrief == null, "pedal 70 chỉ 1 nhịp rồi nhả → không harsh: " + (haBrief == null ? null : haBrief.id));
        // pedal 30 + slope 4 → KHÔNG harsh
        cp = new CoPilot(all, new Random(33)); c = cabin("alone", 5, ""); c.pedal = 30;
        CoPilot.Line haLow = null;
        for (double v : new double[]{20, 24, 28, 32, 36, 40}) { c.nowMs += 1000; c.speed = v; CoPilot.Line l = cp.tick(c); if (l != null) haLow = l; }
        ok(haLow == null, "pedal 30 + slope 4 → không harsh: " + (haLow == null ? null : haLow.id));
        // pedal NaN + slope 4 → fallback logic cũ → harsh_accel
        cp = new CoPilot(all, new Random(34)); c = cabin("alone", 5, ""); c.pedal = Double.NaN;
        CoPilot.Line haNan = null;
        for (double v : new double[]{20, 24, 28, 32, 36}) { c.nowMs += 1000; c.speed = v; CoPilot.Line l = cp.tick(c); if (l != null && haNan == null) haNan = l; }
        ok(haNan != null && haNan.id.equals("harsh_accel"), "pedal NaN + slope 4 → harsh_accel: " + (haNan == null ? null : haNan.id));
        // 4 lần đạp ga gắt với pedal 70 + slope 2 → kích harsh_accel_repeat
        cp = new CoPilot(all, new Random(35)); c = cabin("alone", 5, "");
        CoPilot.Line haRep = null;
        for (int b = 0; b < 4; b++) {
            c.pedal = 20;
            for (int k = 0; k < 30; k++) { c.nowMs += 1000; c.speed = 30; cp.tick(c); }
            c.pedal = 70;
            for (double v : new double[]{32, 34, 36, 38, 40}) { c.nowMs += 1000; c.speed = v; CoPilot.Line l = cp.tick(c); if (l != null && l.id.equals("harsh_accel_repeat")) haRep = l; }
        }
        ok(haRep != null && haRep.id.equals("harsh_accel_repeat"), "4 lần đạp ga gắt (pedal 70 + slope 2) → harsh_accel_repeat");
        // phanh gấp không bật harshNow (không báo tăng ga gắt)
        cp = new CoPilot(all, new Random(36)); c = cabin("alone", 5, ""); c.pedal = 0;
        for (int k = 0; k < 5; k++) { c.nowMs += 1000; c.speed = 60; cp.tick(c); }
        c.ttsBusy = true; c.nowMs += 1000; c.speed = 45; cp.tick(c);
        c.ttsBusy = false; c.nowMs += 1000; c.speed = 45; CoPilot.Line afterBrake = cp.tick(c);
        ok(afterBrake == null || !afterBrake.id.equals("harsh_accel"), "phanh gấp không kích harsh_accel: " + (afterBrake == null ? null : afterBrake.id));

        // 2.2.1 (T01): 7 kịch bản AI hộp số / tải / góc lái – khoá mới, NaN/-1, biến {atf}/{gear}, copilot.json
        ok(CoPilot.VARS.contains("atf") && CoPilot.VARS.contains("gear"), "VARS có atf & gear");
        for (String nk : new String[]{"atfMin", "atfMax", "gearMin", "gearMax", "lowGearRevSecMin", "heavyLoadSecMin", "atfRiseMin", "pedalMin"}) {
            ok(CoPilot.KNOWN_KEYS.contains(nk), "KNOWN_KEYS có " + nk);
        }
        Set<String> newIds = set("atf_cold_push", "low_gear_rev", "heavy_load_atf", "atf_warm_wife", "low_gear_wife", "jam_low_gear");
        for (String nid : newIds) ok(ids.contains(nid), "copilot.json có " + nid);
        for (CoPilot.Scenario s : all) {
            if (!newIds.contains(s.id)) continue;
            ok(s.say.length == 3, s.id + " có đúng 3 câu");
            for (String t : s.say) {
                java.util.regex.Matcher vm = java.util.regex.Pattern.compile("\\{([^}]*)\\}").matcher(t);
                while (vm.find()) ok(CoPilot.VARS.contains(vm.group(1)), s.id + " biến trong VARS: " + vm.group(1));
            }
        }
        // 1) atf_cold_push: atfMax 40 + pedalMin 60 + hasObd (NaN / vượt ngưỡng -> không khớp)
        cp = new CoPilot(all, new Random(41)); c = cabin("alone", 5, ""); c.atf = Double.NaN; c.pedal = 70;
        ok(run(cp, c) == null, "atf NaN -> không kích atf_cold_push");
        cp = new CoPilot(all, new Random(41)); c = cabin("alone", 5, ""); c.atf = 35; c.pedal = Double.NaN;
        ok(run(cp, c) == null, "pedal NaN -> không kích atf_cold_push");
        cp = new CoPilot(all, new Random(41)); c = cabin("alone", 5, ""); c.atf = 45; c.pedal = 70;
        ok(run(cp, c) == null, "atf 45 > 40 -> không kích atf_cold_push");
        cp = new CoPilot(all, new Random(41)); c = cabin("alone", 5, ""); c.atf = 35.4; c.pedal = 65;
        CoPilot.Line t1 = run(cp, c);
        ok(t1 != null && t1.id.equals("atf_cold_push") && t1.text.contains("35") && t1.text.indexOf('{') < 0, "atf_cold_push + {atf}: " + (t1 == null ? null : t1.id + " | " + t1.text));
        // 2) low_gear_rev: lowGearRevSecMin 8 + {gear}
        cp = new CoPilot(all, new Random(42)); c = cabin("alone", 5, ""); c.gear = 2; c.lowGearRevSec = 7;
        ok(run(cp, c) == null, "lowGearRevSec 7 < 8 -> im");
        c.lowGearRevSec = 8;
        CoPilot.Line t2 = run(cp, c);
        ok(t2 != null && t2.id.equals("low_gear_rev") && t2.text.contains("2") && t2.text.indexOf('{') < 0, "low_gear_rev + {gear}: " + (t2 == null ? null : t2.id + " | " + t2.text));
        // 3) heavy_load_atf: heavyLoadSecMin 45 + atfRiseMin 4 (NaN -> không khớp)
        cp = new CoPilot(all, new Random(43)); c = cabin("alone", 5, ""); c.heavyLoadSec = 50; c.atfRise = Double.NaN; c.atf = 95;
        ok(run(cp, c) == null, "atfRise NaN -> không kích heavy_load_atf");
        cp = new CoPilot(all, new Random(43)); c = cabin("alone", 5, ""); c.heavyLoadSec = 44; c.atfRise = 5; c.atf = 95;
        ok(run(cp, c) == null, "heavyLoadSec 44 < 45 -> không kích heavy_load_atf");
        cp = new CoPilot(all, new Random(43)); c = cabin("alone", 5, ""); c.heavyLoadSec = 45; c.atfRise = 4.2; c.atf = 98;
        CoPilot.Line t3 = run(cp, c);
        ok(t3 != null && t3.id.equals("heavy_load_atf") && t3.text.contains("98") && t3.text.indexOf('{') < 0, "heavy_load_atf + {atf}: " + (t3 == null ? null : t3.id + " | " + t3.text));
        // 4) atf_warm_wife: atfMin 105..atfMax 114
        cp = new CoPilot(all, new Random(44)); c = cabin("alone", 5, ""); c.atf = 104;
        ok(run(cp, c) == null, "atf 104 < 105 -> im");
        cp = new CoPilot(all, new Random(44)); c = cabin("alone", 5, ""); c.atf = 115;
        ok(run(cp, c) == null, "atf 115 > 114 -> im");
        cp = new CoPilot(all, new Random(44)); c = cabin("alone", 5, ""); c.atf = 109.6;
        CoPilot.Line t4 = run(cp, c);
        ok(t4 != null && t4.id.equals("atf_warm_wife") && t4.text.contains("110") && t4.text.indexOf('{') < 0, "atf_warm_wife + {atf}: " + (t4 == null ? null : t4.id + " | " + t4.text));
        // 5) low_gear_wife: lowGearRevSecMin 15 + crew family (không khớp khi alone)
        CoPilot.Scenario lgWife = null;
        for (CoPilot.Scenario s : all) if ("low_gear_wife".equals(s.id)) lgWife = s;
        cp = new CoPilot(Arrays.asList(lgWife), new Random(45)); c = cabin("alone", 5, ""); c.lowGearRevSec = 16; c.gear = 1;
        ok(run(cp, c) == null, "low_gear_wife alone -> im");
        c.crew = "family";
        CoPilot.Line t5 = run(cp, c);
        ok(t5 != null && t5.id.equals("low_gear_wife") && t5.text.contains("1") && t5.text.indexOf('{') < 0, "low_gear_wife family + {gear}: " + (t5 == null ? null : t5.id + " | " + t5.text));
        // 6) jam_low_gear: jamMin 10 + gearMax 2 (gear -1 hoặc 3 -> không khớp)
        CoPilot.Scenario jamLg = null;
        for (CoPilot.Scenario s : all) if ("jam_low_gear".equals(s.id)) jamLg = s;
        cp = new CoPilot(Arrays.asList(jamLg), new Random(46)); c = cabin("alone", 20, ""); c.speed = 6; c.gear = -1;
        CoPilot.Line t6No = null; for (int i = 0; i < 650 && t6No == null; i++) { c.nowMs += 1000; t6No = cp.tick(c); }
        ok(t6No == null, "jam_low_gear gear=-1 -> im");
        c.gear = 3; c.nowMs += 1000; ok(cp.tick(c) == null, "jam_low_gear gear=3 -> im");
        c.gear = 2; c.nowMs += 1000; CoPilot.Line t6 = cp.tick(c);
        ok(t6 != null && t6.id.equals("jam_low_gear") && t6.text.contains("2") && t6.text.indexOf('{') < 0, "jam_low_gear gear=2 + {gear}: " + (t6 == null ? null : t6.text));
        // 7) gearMin / gearMax với gear = -1
        CoPilot gMinCp = new CoPilot(Arrays.asList(new CoPilot.Scenario("gm", 2, 1, mapOf("gearMin", 3), new String[]{"đang số {gear} nha {who}"})), new Random(47));
        c = ctx(1000); c.gear = -1; c.nowMs += 1000; ok(gMinCp.tick(c) == null, "gearMin gear=-1 -> im");
        c.gear = 2; c.nowMs += 1000; ok(gMinCp.tick(c) == null, "gearMin gear=2 < 3 -> im");
        c.gear = 3; c.nowMs += 1000; CoPilot.Line gm = gMinCp.tick(c);
        ok(gm != null && gm.text.contains("số 3"), "gearMin gear=3 -> khớp: " + (gm == null ? null : gm.text));
        // --- 2.2.5 (T06 lượt 2): kịch bản OBDb mới + SchoolRun/RearItems (KHÔNG dây an toàn ghế sau, bỏ rear_check cũ) ---
        {
            // Kiểm tra không có kịch bản dây an toàn ghế sau và đã bỏ rear_check cũ
            for (CoPilot.Scenario s : all) {
                ok(!s.id.contains("rear_belt") && !s.id.contains("belt_rear"), "không kịch bản dây ghế sau: " + s.id);
                ok(!"rear_check".equals(s.id), "đã bỏ kịch bản rear_check cũ: " + s.id);
            }
            // 1. Lốp non (< 1.9 bar)
            cp = new CoPilot(all, new Random(51)); c = cabin("alone", 5, ""); c.tireMinBar = 1.75;
            CoPilot.Line l = run(cp, c);
            ok(l != null && l.id.equals("tire_low") && l.text.contains("1,8"), "tire_low: " + (l == null ? null : l.id + " | " + l.text));
            // 2. Lốp lệch (> 0.3 bar)
            cp = new CoPilot(all, new Random(52)); c = cabin("alone", 5, ""); c.tireDiffBar = 0.4;
            l = run(cp, c);
            ok(l != null && l.id.equals("tire_imbalance"), "tire_imbalance: " + (l == null ? null : l.id));
            // 3. Lốp nóng (> 70 C)
            cp = new CoPilot(all, new Random(53)); c = cabin("alone", 5, ""); c.tireMaxC = 73;
            l = run(cp, c);
            ok(l != null && l.id.equals("tire_hot"), "tire_hot: " + (l == null ? null : l.id));
            // 4. Ắc quy yếu khi đỗ (SOC < 60% hoặc < 12.2V)
            cp = new CoPilot(all, new Random(54)); c = cabin("alone", 0, ""); c.speed = 0; c.parked = true; c.battSoc = 55;
            l = run(cp, c);
            ok(l != null && l.id.equals("batt_park_soc_low") && l.text.contains("55"), "batt_park_soc_low: " + (l == null ? null : l.id + " | " + l.text));
            cp = new CoPilot(all, new Random(55)); c = cabin("alone", 0, ""); c.speed = 0; c.parked = true; c.battV = 12.0;
            l = run(cp, c);
            ok(l != null && l.id.equals("batt_park_v_low") && l.text.contains("12,0"), "batt_park_v_low: " + (l == null ? null : l.id + " | " + l.text));
            // 5. Dầu máy nóng (> 120 C)
            cp = new CoPilot(all, new Random(56)); c = cabin("alone", 5, ""); c.oilTemp = 124;
            l = run(cp, c);
            ok(l != null && l.id.equals("oil_hot") && l.text.contains("124"), "oil_hot: " + (l == null ? null : l.id + " | " + l.text));
            // 6. Xi lanh N bỏ máy
            cp = new CoPilot(all, new Random(57)); c = cabin("alone", 5, ""); c.misfireCyl = 3;
            l = run(cp, c);
            ok(l != null && l.id.equals("cyl_misfire") && l.text.contains("3"), "cyl_misfire: " + (l == null ? null : l.id + " | " + l.text));
            // 7. Kích nổ nhiều
            cp = new CoPilot(all, new Random(58)); c = cabin("alone", 5, ""); c.knockAbs = 5.2;
            l = run(cp, c);
            ok(l != null && l.id.equals("knock_high"), "knock_high: " + (l == null ? null : l.id));
            // 8. Trượt biến mô cao lúc ATF nóng
            cp = new CoPilot(all, new Random(59)); c = cabin("alone", 5, ""); c.atf = 100; c.tccSlip = 320; c.speed = 60;
            l = run(cp, c);
            ok(l != null && l.id.equals("tcc_slip_hot") && l.text.contains("100"), "tcc_slip_hot: " + (l == null ? null : l.id));
            // 9. Phanh gấp (áp phanh cao)
            cp = new CoPilot(all, new Random(60)); c = cabin("alone", 5, ""); c.brakeP = 75; c.speed = 40;
            l = run(cp, c);
            ok(l != null && l.id.equals("brake_pressure_hard"), "brake_pressure_hard: " + (l == null ? null : l.id));
            // 10. Vào cua nhanh
            cp = new CoPilot(all, new Random(61)); c = cabin("alone", 5, ""); c.cornerScore = 2200; c.speed = 40;
            l = run(cp, c);
            ok(l != null && l.id.equals("corner_fast"), "corner_fast: " + (l == null ? null : l.id));
            // 11. Quên xi nhan khi đánh lái >60° ở >15 km/h
            cp = new CoPilot(all, new Random(62)); c = cabin("alone", 5, ""); c.speed = 25; c.steerAbs = 75; c.turnL = false; c.turnR = false;
            l = run(cp, c);
            ok(l == null || !l.id.equals("steer_no_signal"), "2.2.6 góc lái cũ (không tươi) -> KHÔNG báo xi nhan: " + (l == null ? null : l.id));
            cp = new CoPilot(all, new Random(62)); c = cabin("alone", 5, ""); c.speed = 25; c.steerAbs = 75; c.steerFresh = true; c.turnL = false; c.turnR = false;
            l = run(cp, c);
            ok(l != null && l.id.equals("steer_no_signal"), "steer_no_signal: " + (l == null ? null : l.id));
            // 2.2.6: có xi nhan lúc vào cua rồi tự tắt khi trả lái -> không báo
            cp = new CoPilot(all, new Random(62)); c = cabin("alone", 5, ""); c.speed = 25; c.steerAbs = 75; c.steerFresh = true; c.turnL = true;
            cp.tick(c); c.turnL = false; l = null;
            for (int i = 0; i < 6 && l == null; i++) { c.nowMs += 1000; l = cp.tick(c); }   // 6 s sau khi xi nhan tự tắt
            ok(l == null || !l.id.equals("steer_no_signal"), "2.2.6 xi nhan vừa tắt khi trả lái -> KHÔNG báo: " + (l == null ? null : l.id));
            // 12. Chạy mà phanh tay chưa nhả
            cp = new CoPilot(all, new Random(63)); c = cabin("alone", 5, ""); c.speed = 20; c.handbrake = true;
            l = run(cp, c);
            ok(l != null && l.id.equals("handbrake_moving"), "handbrake_moving: " + (l == null ? null : l.id));
            // 13. Cửa/capo/cốp mở khi chạy
            cp = new CoPilot(all, new Random(64)); c = cabin("alone", 5, ""); c.speed = 20; c.doorOpen = true;
            l = run(cp, c);
            ok(l != null && l.id.equals("door_open_moving"), "door_open_moving: " + (l == null ? null : l.id));
            // 14. Cảm biến đỗ sau rất gần khi lùi số R (tốc độ chậm 2 km/h)
            cp = new CoPilot(all, new Random(65)); c = cabin("alone", 0, ""); c.speed = 2; c.gearR = true; c.rearSonarClose = true;
            l = run(cp, c);
            ok(l != null && l.id.equals("rear_sonar_close"), "rear_sonar_close: " + (l == null ? null : l.id));
            // 15. Quên tắt đèn pha khi đỗ
            cp = new CoPilot(all, new Random(66)); c = cabin("alone", 0, ""); c.speed = 0; c.parked = true; c.headHigh = true;
            l = run(cp, c);
            ok(l != null && l.id.equals("hl_high_parked"), "hl_high_parked: " + (l == null ? null : l.id));
            // 16. Quên cặp ở ghế sau khi cửa phụ đóng và xe bắt đầu chạy >3 km/h (nói ngay dù tốc độ 4 km/h)
            cp = new CoPilot(all, new Random(67)); c = cabin("alone", 5, ""); c.speed = 4; c.forgotBag = true;
            l = run(cp, c);
            ok(l != null && l.id.equals("school_forgot_bag"), "school_forgot_bag: " + (l == null ? null : l.id + " | " + l.text));
            // 17. Tắt khoá còn đồ ở ghế sau (tốc độ NaN vẫn nói ngay)
            cp = new CoPilot(all, new Random(68)); c = cabin("alone", 0, ""); c.speed = Double.NaN; c.parked = true; c.rearItemsOff = true;
            l = run(cp, c);
            ok(l != null && l.id.equals("rear_items_off"), "rear_items_off: " + (l == null ? null : l.id + " | " + l.text));
            // 18. Điểm dừng 1 (bé lớn xuống)
            cp = new CoPilot(all, new Random(69)); c = cabin("kid", 10, ""); c.speed = 10; c.schoolStop1 = true;
            l = run(cp, c);
            ok(l != null && l.id.equals("school_stop1"), "school_stop1: " + (l == null ? null : l.id + " | " + l.text));
            // 19. Điểm dừng cuối (bé nhỏ vào lớp, xe đỗ >2 phút)
            cp = new CoPilot(all, new Random(70)); c = cabin("alone", 0, ""); c.speed = 0; c.parked = true; c.schoolStopFinal = true;
            l = run(cp, c);
            ok(l != null && l.id.equals("school_stop_final"), "school_stop_final: " + (l == null ? null : l.id + " | " + l.text));
        }

        // --- 2.3.2 (A3): mentionsOthers + đi một mình (crew="alone") không trả câu nhắc "người ngồi cạnh"/người khác ---
        {
            ok(CoPilot.mentionsOthers("Phanh êm chút kẻo người ngồi cạnh giật mình nha {who}."), "mentionsOthers: người ngồi cạnh");
            ok(CoPilot.mentionsOthers("Mọi người trên xe hơi mệt rồi đó {who}."), "mentionsOthers: mọi người (hoa/thường)");
            ok(CoPilot.mentionsOthers("Cả xe ngồi lâu rồi, mở kính cho thoáng nha."), "mentionsOthers: cả xe");
            ok(CoPilot.mentionsOthers("Có khách trên xe mình chạy êm nha {who}."), "mentionsOthers: khách");
            ok(CoPilot.mentionsOthers("Cả nhà đi chơi vui nha {who}."), "mentionsOthers: cả nhà");
            ok(CoPilot.mentionsOthers("Để ý người ngồi ghế phụ nha."), "mentionsOthers: ghế phụ");
            ok(CoPilot.mentionsOthers("{kid} ngủ rồi đó {who}."), "mentionsOthers: {kid}");
            ok(!CoPilot.mentionsOthers("Mình nhả ga nhẹ nhàng chút nha {who}."), "mentionsOthers: câu solo -> false");
            ok(!CoPilot.mentionsOthers(null) && !CoPilot.mentionsOthers(""), "mentionsOthers: null/rỗng -> false");

            // Kịch bản có lẫn câu "người ngồi cạnh" và câu solo -> đi một mình CHỈ trả câu solo
            CoPilot.Scenario mix = new CoPilot.Scenario("mix_solo", 2, 1, new HashMap<String, Object>(),
                    new String[]{"Phanh gấp quá, người ngồi cạnh giật mình đó {who}.", "Mình phanh êm hơn chút cho dễ chịu nha {who}."});
            for (int seed = 1; seed <= 30; seed++) {
                CoPilot cpMix = new CoPilot(Arrays.asList(mix), new Random(seed));
                CoPilot.Ctx cm = cabin("alone", 5, ""); cm.nowMs += 1000;
                CoPilot.Line lm = cpMix.tick(cm);
                ok(lm != null && !lm.text.toLowerCase(Locale.ROOT).contains("người ngồi cạnh") && !CoPilot.mentionsOthers(lm.text),
                        "crew alone không trả câu người ngồi cạnh (seed=" + seed + "): " + (lm == null ? null : lm.text));
            }

            // Kịch bản chỉ toàn câu nhắc người khác -> alone bỏ qua (null), family vẫn nói
            CoPilot.Scenario onlyOthers = new CoPilot.Scenario("only_others", 2, 1, new HashMap<String, Object>(),
                    new String[]{"Đạp ga êm cho người ngồi cạnh đỡ say nha {who}."});
            CoPilot cpAlone = new CoPilot(Arrays.asList(onlyOthers), new Random(71));
            CoPilot.Ctx ca = cabin("alone", 5, ""); ca.nowMs += 1000;
            ok(cpAlone.tick(ca) == null, "crew alone + toàn câu nhắc người khác -> im");
            CoPilot cpFam = new CoPilot(Arrays.asList(onlyOthers), new Random(71));
            CoPilot.Ctx cf = cabin("family", 5, ""); cf.nowMs += 1000;
            CoPilot.Line lf = cpFam.tick(cf);
            ok(lf != null && lf.text.contains("người ngồi cạnh"), "crew family vẫn trả câu người ngồi cạnh");

            // Kịch bản thật từ copilot.json khi đi một mình (cabin_stuffy_mild & harsh_accel) không trả câu nhắc người khác
            for (int seed = 1; seed <= 20; seed++) {
                CoPilot cpReal = new CoPilot(all, new Random(seed));
                CoPilot.Ctx cr = cabin("alone", 95, "");
                CoPilot.Line lr = run(cpReal, cr);
                if (lr != null) {
                    ok(!CoPilot.mentionsOthers(lr.text) && !lr.text.toLowerCase(Locale.ROOT).contains("người ngồi cạnh"),
                            "copilot.json alone cabin_stuffy không nhắc người khác: " + lr.text);
                }
            }
        }
        // thống kê nhóm
        Map<String, Integer> g = new TreeMap<String, Integer>();
        for (CoPilot.Scenario s : all) { String k = s.id.startsWith("res_in") || s.id.startsWith("res_out") ? "A+B" : s.id.split("_")[0]; g.put(k, g.containsKey(k) ? g.get(k) + 1 : 1); }
        // ===== Xi nhan trước khi cua, tự tắt khi trả lái → KHÔNG báo quên xi nhan =====
        {
            CoPilot cq = new CoPilot(all, new Random(31)); CoPilot.Ctx q = ctx(20000000); q.hasObd = true; q.speed = 25; q.heading = 0; q.steerFresh = true; q.steerAbs = 0;
            Set<String> sid = new HashSet<String>();
            for (int i = 0; i < 5; i++) { q.nowMs += 1000; CoPilot.Line l = cq.tick(q); if (l != null) sid.add(l.id); }
            q.turnR = true;   // bật xi nhan trước cua 4 s
            for (int i = 0; i < 4; i++) { q.nowMs += 1000; CoPilot.Line l = cq.tick(q); if (l != null) sid.add(l.id); }
            for (int i = 0; i < 6; i++) { q.nowMs += 1000; q.steerAbs = 40 + i * 20; q.heading = (i + 1) * 15; q.turnR = (i % 2 == 0); CoPilot.Line l = cq.tick(q); if (l != null) sid.add(l.id); }   // cua, xi nhan nhấp nháy
            q.turnR = false;   // trả lái → xi nhan tự tắt, vô lăng còn >60°
            for (int i = 0; i < 4; i++) { q.nowMs += 1000; q.steerAbs = 110 - i * 30; q.heading = 90; CoPilot.Line l = cq.tick(q); if (l != null) sid.add(l.id); }
            for (int i = 0; i < 6; i++) { q.nowMs += 1000; q.steerAbs = 3; CoPilot.Line l = cq.tick(q); if (l != null) sid.add(l.id); }
            ok(!sid.contains("steer_no_signal") && !sid.contains("turn_no_signal") && !sid.contains("turn_no_signal_fast"), "xi nhan trước cua rồi tự tắt → không báo: " + sid);
        }
        {   // không xi nhan mà đánh lái lớn → vẫn báo
            CoPilot cq = new CoPilot(all, new Random(32)); CoPilot.Ctx q = ctx(21000000); q.hasObd = true; q.speed = 25; q.heading = 0; q.steerFresh = true; q.steerAbs = 0;
            Set<String> sid = new HashSet<String>();
            for (int i = 0; i < 25; i++) { q.nowMs += 1000; CoPilot.Line l = cq.tick(q); if (l != null) sid.add(l.id); }
            for (int i = 0; i < 5; i++) { q.nowMs += 1000; q.steerAbs = 50 + i * 20; CoPilot.Line l = cq.tick(q); if (l != null) sid.add(l.id); }
            ok(sid.contains("steer_no_signal"), "đánh lái không xi nhan → báo: " + sid);
        }
        {   // dừng đèn đỏ bật xi nhan 60 s rồi bò 10 km/h 25 s → không nhắc tắt xi nhan
            CoPilot cq = new CoPilot(all, new Random(33)); CoPilot.Ctx q = ctx(22000000); q.hasObd = true; q.heading = 0; q.turnL = true;
            Set<String> sid = new HashSet<String>();
            for (int i = 0; i < 60; i++) { q.nowMs += 1000; q.speed = 0; CoPilot.Line l = cq.tick(q); if (l != null) sid.add(l.id); }
            for (int i = 0; i < 25; i++) { q.nowMs += 1000; q.speed = (i % 6 == 5) ? 3 : 12; CoPilot.Line l = cq.tick(q); if (l != null) sid.add(l.id); }
            boolean nag = false; for (String sid1 : sid) if (sid1.startsWith("turn_forgot")) nag = true;
            ok(!nag, "chờ đèn đỏ bật xi nhan → không nhắc: " + sid);
        }
        {   // quên xi nhan thật: chạy thẳng 30 km/h 60 s (~500 m) → nhắc
            CoPilot cq = new CoPilot(all, new Random(34)); CoPilot.Ctx q = ctx(23000000); q.hasObd = true; q.heading = 0; q.speed = 30;
            Set<String> sid = new HashSet<String>();
            for (int i = 0; i < 10; i++) { q.nowMs += 1000; cq.tick(q); }
            q.turnL = true;
            for (int i = 0; i < 60; i++) { q.nowMs += 1000; CoPilot.Line l = cq.tick(q); if (l != null) sid.add(l.id); }
            boolean nag = false; for (String sid1 : sid) if (sid1.startsWith("turn_forgot")) nag = true;
            ok(nag, "quên tắt xi nhan đi thẳng 500 m → nhắc: " + sid);
        }
        System.out.println("CoPilotTest: " + all.size() + " kịch bản " + g);
        if (fail > 0) { System.out.println("CoPilotTest: " + fail + " lỗi"); System.exit(1); }
        System.out.println("CoPilotTest OK");
    }


    /** Ngữ cảnh chạy ổn định 50 km/h, không giới hạn, có dữ liệu thân xe, cửa sổ trời đóng, nhiệt ngoài 24 °C. */
    static CoPilot.Ctx cabin(String crew, int driveMin, String weather) {
        CoPilot.Ctx c = new CoPilot.Ctx(); c.nowMs = 100000000L; c.speed = 50; c.hour = 10; c.limit = 0; c.who = "bác tài";
        c.hasObd = true; c.crew = crew; c.driveMin = driveMin; c.weather = weather; c.tempOut = 24;
        return c;
    }

    /** Chạy 120 giây, gom id các câu đã nói. */
    static List<String> runIds(CoPilot cp, CoPilot.Ctx c) {
        List<String> r = new ArrayList<String>();
        for (int i = 0; i < 120; i++) { c.nowMs += 1000; CoPilot.Line l = cp.tick(c); if (l != null) r.add(l.id); }
        return r;
    }

    /** Chạy 10 giây ở tốc độ ổn định, trả câu đầu tiên (nếu có). */
    static CoPilot.Line run(CoPilot cp, CoPilot.Ctx c) {
        for (int i = 0; i < 10; i++) { c.nowMs += 1000; CoPilot.Line l = cp.tick(c); if (l != null) return l; }
        return null;
    }

    static Set<String> set(String... s) { return new HashSet<String>(Arrays.asList(s)); }
    static Map<String, Object> mapOf(String k, Object v) { Map<String, Object> m = new HashMap<String, Object>(); m.put(k, v); return m; }
}

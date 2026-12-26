package com.lamslab.launcher;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Nạp danh mục OBDb (JSON + CSV seed + overlay JSON), giải quyết trạng thái theo modelYear
 * và gom tín hiệu theo nhóm (hdr, rax, svc, did). Java thuần, không thư viện ngoài.
 */
public final class ObdbGlossary {
    public static final String STATUS_CONFIRMED = "confirmed";
    public static final String STATUS_OK = "ok";
    public static final String STATUS_SUSPECTED = "suspected";
    public static final String STATUS_REJECTED = "rejected";

    /** Nhóm lệnh OBDb: 1 request CAN (hdr/rax/svc/did) chứa nhiều tín hiệu. */
    public static final class ObdbCommand {
        public final String hdr;
        public final String rax;
        public final String svc;
        public final String did;
        public final double freq;
        public final boolean fcm1;
        public final String status;
        public final List<ObdbSignal> signals;

        public ObdbCommand(String hdr, String rax, String svc, String did,
                           double freq, boolean fcm1, String status, List<ObdbSignal> signals) {
            this.hdr = hdr == null ? "" : hdr.trim().toUpperCase(Locale.ROOT);
            String r = rax == null ? "" : rax.trim().toUpperCase(Locale.ROOT);
            this.rax = r.isEmpty() ? ObdbHeader.defaultRax(this.hdr) : r;
            this.svc = svc == null ? "" : svc.trim().toUpperCase(Locale.ROOT);
            this.did = did == null ? "" : did.trim().toUpperCase(Locale.ROOT);
            this.freq = freq;
            this.fcm1 = fcm1;
            this.status = status;
            this.signals = signals == null ? Collections.<ObdbSignal>emptyList()
                    : Collections.unmodifiableList(new ArrayList<ObdbSignal>(signals));
        }

        /** Lệnh OBD hex đầy đủ, vd "22B002" hoặc "2101". */
        public String requestHex() {
            return svc + did;
        }

        /** Địa chỉ nhận (rax tường minh hoặc hdr+8). */
        public String effectiveRax() {
            return (rax != null && !rax.isEmpty()) ? rax : ObdbHeader.defaultRax(hdr);
        }

        /** Khoá duy nhất cho nhóm (hdr, rax, cmd). */
        public String key() {
            return hdr + ":" + effectiveRax() + ":" + svc + did;
        }
    }

    private final List<ObdbCommand> commands;
    private final List<ObdbSignal> allSignals;
    private final Map<String, String> signalStatus;
    private final Map<String, ObdbSignal> signalById;
    private final Map<String, ObdbCommand> commandBySignalId;

    private ObdbGlossary(List<ObdbCommand> commands,
                         List<ObdbSignal> allSignals,
                         Map<String, String> signalStatus,
                         Map<String, ObdbSignal> signalById,
                         Map<String, ObdbCommand> commandBySignalId) {
        this.commands = Collections.unmodifiableList(commands);
        this.allSignals = Collections.unmodifiableList(allSignals);
        this.signalStatus = Collections.unmodifiableMap(signalStatus);
        this.signalById = Collections.unmodifiableMap(signalById);
        this.commandBySignalId = Collections.unmodifiableMap(commandBySignalId);
    }

    public List<ObdbCommand> commands() {
        return commands;
    }

    /** Các nhóm lệnh không bị rejected (đủ điều kiện poll). */
    public List<ObdbCommand> activeCommands() {
        List<ObdbCommand> out = new ArrayList<ObdbCommand>();
        for (ObdbCommand c : commands) {
            if (!STATUS_REJECTED.equals(c.status)) out.add(c);
        }
        return out;
    }

    public List<ObdbSignal> allSignals() {
        return allSignals;
    }

    public String statusOf(String id) {
        return id == null ? null : signalStatus.get(id);
    }

    public ObdbSignal signalById(String id) {
        return id == null ? null : signalById.get(id);
    }

    public ObdbCommand commandOf(String signalId) {
        return signalId == null ? null : commandBySignalId.get(signalId);
    }

    public ObdbCommand findCommand(String hdr, String svc, String did) {
        if (hdr == null || svc == null || did == null) return null;
        String h = hdr.trim().toUpperCase(Locale.ROOT);
        String s = svc.trim().toUpperCase(Locale.ROOT);
        String d = did.trim().toUpperCase(Locale.ROOT);
        for (ObdbCommand c : commands) {
            if (c.hdr.equals(h) && c.svc.equals(s) && c.did.equals(d)) return c;
        }
        return null;
    }

    /**
     * Nạp OBDb JSON + CSV seed (tuỳ chọn) + overlay JSON (tuỳ chọn) theo năm sản xuất xe.
     */
    @SuppressWarnings("unchecked")
    public static ObdbGlossary load(String json, String csv, String overlayJson, int modelYear) {
        Map<String, String> csvStatuses = parseCsvStatuses(csv);
        Map<String, String> overlayStatuses = parseOverlayStatuses(overlayJson);

        List<ObdbCommand> resultCommands = new ArrayList<ObdbCommand>();
        List<ObdbSignal> allSigs = new ArrayList<ObdbSignal>();
        Map<String, String> sigStatusMap = new LinkedHashMap<String, String>();
        Map<String, ObdbSignal> sigByIdMap = new LinkedHashMap<String, ObdbSignal>();
        Map<String, ObdbCommand> cmdBySigId = new LinkedHashMap<String, ObdbCommand>();

        if (json == null || json.trim().isEmpty()) {
            return new ObdbGlossary(resultCommands, allSigs, sigStatusMap, sigByIdMap, cmdBySigId);
        }

        Object parsed = MiniJson.parse(json);
        if (!(parsed instanceof Map)) {
            return new ObdbGlossary(resultCommands, allSigs, sigStatusMap, sigByIdMap, cmdBySigId);
        }
        Map<String, Object> root = (Map<String, Object>) parsed;
        Object cmdsObj = root.get("commands");
        if (!(cmdsObj instanceof List)) {
            return new ObdbGlossary(resultCommands, allSigs, sigStatusMap, sigByIdMap, cmdBySigId);
        }

        // Gom nhóm theo (hdr, effectiveRax, svc, did) giữ nguyên thứ tự xuất hiện
        final class GroupAcc {
            String hdr, rax, svc, did;
            double freq;
            boolean fcm1;
            String baseStatus;
            List<ObdbSignal> signals = new ArrayList<ObdbSignal>();
            Map<String, String> sigBaseStatus = new LinkedHashMap<String, String>();
        }
        Map<String, GroupAcc> groups = new LinkedHashMap<String, GroupAcc>();

        for (Object item : (List<Object>) cmdsObj) {
            if (!(item instanceof Map)) continue;
            Map<String, Object> cm = (Map<String, Object>) item;

            String hdr = asString(cm.get("hdr"));
            if (hdr == null || hdr.isEmpty()) continue;
            hdr = hdr.trim().toUpperCase(Locale.ROOT);

            String raxRaw = asString(cm.get("rax"));
            String rax = (raxRaw == null || raxRaw.trim().isEmpty())
                    ? ObdbHeader.defaultRax(hdr)
                    : raxRaw.trim().toUpperCase(Locale.ROOT);

            String svc = null;
            String did = null;
            Object cmdField = cm.get("cmd");
            if (cmdField instanceof Map) {
                Map<String, Object> cmdMap = (Map<String, Object>) cmdField;
                for (Map.Entry<String, Object> e : cmdMap.entrySet()) {
                    svc = e.getKey().trim().toUpperCase(Locale.ROOT);
                    did = asString(e.getValue());
                    if (did != null) did = did.trim().toUpperCase(Locale.ROOT);
                    break;
                }
            }
            if (svc == null || did == null) continue;

            double freq = asDouble(cm.get("freq"), 1.0);
            boolean fcm1 = asBoolean(cm.get("fcm1"), false);
            String cmdBaseStatus = resolveCommandJsonStatus(cm, modelYear);

            String key = hdr + ":" + rax + ":" + svc + did;
            GroupAcc acc = groups.get(key);
            if (acc == null) {
                acc = new GroupAcc();
                acc.hdr = hdr;
                acc.rax = rax;
                acc.svc = svc;
                acc.did = did;
                acc.freq = freq;
                acc.fcm1 = fcm1;
                acc.baseStatus = cmdBaseStatus;
                groups.put(key, acc);
            } else {
                if (freq > 0 && (acc.freq <= 0 || freq < acc.freq)) acc.freq = freq;
                acc.fcm1 = acc.fcm1 || fcm1;
                if (STATUS_OK.equals(cmdBaseStatus)) acc.baseStatus = STATUS_OK;
            }

            Object sigsObj = cm.get("signals");
            if (sigsObj instanceof List) {
                for (Object sItem : (List<Object>) sigsObj) {
                    if (!(sItem instanceof Map)) continue;
                    ObdbSignal sig = parseSignal((Map<String, Object>) sItem);
                    if (sig == null) continue;
                    acc.signals.add(sig);
                    acc.sigBaseStatus.put(sig.id, cmdBaseStatus);
                }
            }
        }

        for (GroupAcc acc : groups.values()) {
            boolean hasConfirmed = false;
            boolean hasOk = false;
            boolean hasSuspected = false;
            int rejectedCount = 0;

            for (ObdbSignal sig : acc.signals) {
                String st = acc.sigBaseStatus.get(sig.id);
                if (st == null) st = acc.baseStatus;

                // CSV "debug" ⇒ suspected
                String csvSt = csvStatuses.get(sig.id);
                if (csvSt != null) {
                    if (STATUS_SUSPECTED.equals(csvSt)) {
                        st = STATUS_SUSPECTED;
                    } else if (STATUS_CONFIRMED.equals(csvSt)) {
                        st = STATUS_CONFIRMED;
                    } else if (STATUS_REJECTED.equals(csvSt)) {
                        st = STATUS_REJECTED;
                    }
                }

                // Overlay thắng tất cả (confirmed > ok > suspected; rejected bỏ khỏi poll)
                String ovSt = overlayStatuses.get(sig.id);
                if (ovSt != null) {
                    st = ovSt;
                }

                sigStatusMap.put(sig.id, st);
                sigByIdMap.put(sig.id, sig);
                allSigs.add(sig);

                if (STATUS_CONFIRMED.equals(st)) hasConfirmed = true;
                else if (STATUS_OK.equals(st)) hasOk = true;
                else if (STATUS_SUSPECTED.equals(st)) hasSuspected = true;
                else if (STATUS_REJECTED.equals(st)) rejectedCount++;
            }

            String cmdStatus;
            if (acc.signals.isEmpty()) {
                cmdStatus = acc.baseStatus;
            } else if (rejectedCount == acc.signals.size()) {
                cmdStatus = STATUS_REJECTED;
            } else if (hasConfirmed) {
                cmdStatus = STATUS_CONFIRMED;
            } else if (hasOk) {
                cmdStatus = STATUS_OK;
            } else if (hasSuspected) {
                cmdStatus = STATUS_SUSPECTED;
            } else {
                cmdStatus = acc.baseStatus;
            }

            ObdbCommand cmd = new ObdbCommand(acc.hdr, acc.rax, acc.svc, acc.did,
                    acc.freq, acc.fcm1, cmdStatus, acc.signals);
            resultCommands.add(cmd);
            for (ObdbSignal sig : acc.signals) {
                cmdBySigId.put(sig.id, cmd);
            }
        }

        return new ObdbGlossary(resultCommands, allSigs, sigStatusMap, sigByIdMap, cmdBySigId);
    }

    @SuppressWarnings("unchecked")
    private static String resolveCommandJsonStatus(Map<String, Object> cm, int modelYear) {
        if (asBoolean(cm.get("dbg"), false)) {
            return STATUS_SUSPECTED;
        }
        Object dfObj = cm.get("dbgfilter");
        if (dfObj instanceof Map) {
            Map<String, Object> df = (Map<String, Object>) dfObj;
            if (matchesDbgFilter(df, modelYear)) {
                return STATUS_SUSPECTED;
            }
        }
        return STATUS_OK;
    }

    @SuppressWarnings("unchecked")
    static boolean matchesDbgFilter(Map<String, Object> df, int modelYear) {
        if (df == null) return false;
        Object toObj = df.get("to");
        if (toObj instanceof Number && modelYear <= ((Number) toObj).intValue()) {
            return true;
        }
        Object fromObj = df.get("from");
        if (fromObj instanceof Number && modelYear >= ((Number) fromObj).intValue()) {
            return true;
        }
        Object yearsObj = df.get("years");
        if (yearsObj instanceof List) {
            for (Object y : (List<Object>) yearsObj) {
                if (y instanceof Number && ((Number) y).intValue() == modelYear) {
                    return true;
                }
            }
        }
        return false;
    }

    @SuppressWarnings("unchecked")
    private static ObdbSignal parseSignal(Map<String, Object> sm) {
        String id = asString(sm.get("id"));
        if (id == null || id.isEmpty()) return null;
        String name = asString(sm.get("name"));
        String path = asString(sm.get("path"));
        String desc = asString(sm.get("description"));
        String suggested = asString(sm.get("suggestedMetric"));

        Object fmtObj = sm.get("fmt");
        if (!(fmtObj instanceof Map)) return null;
        Map<String, Object> fm = (Map<String, Object>) fmtObj;

        int bix = (int) Math.round(asDouble(fm.get("bix"), 0.0));
        int len = (int) Math.round(asDouble(fm.get("len"), 8.0));
        boolean sign = asBoolean(fm.get("sign"), false);
        double mul = asDouble(fm.get("mul"), 1.0);
        double div = asDouble(fm.get("div"), 1.0);
        double add = asDouble(fm.get("add"), 0.0);
        boolean blsb = asBoolean(fm.get("blsb"), false);
        double min = asDouble(fm.get("min"), Double.NaN);
        double max = asDouble(fm.get("max"), Double.NaN);
        double nullmin = asDouble(fm.get("nullmin"), Double.NaN);
        double nullmax = asDouble(fm.get("nullmax"), Double.NaN);
        String unit = asString(fm.get("unit"));

        Map<Long, String> mapVal = null;
        Map<Long, String> mapDesc = null;
        Object mapObj = fm.get("map");
        if (mapObj instanceof Map) {
            mapVal = new LinkedHashMap<Long, String>();
            mapDesc = new LinkedHashMap<Long, String>();
            for (Map.Entry<String, Object> e : ((Map<String, Object>) mapObj).entrySet()) {
                Long key;
                try {
                    key = Long.valueOf(Long.parseLong(e.getKey().trim()));
                } catch (NumberFormatException ex) {
                    continue;
                }
                if (e.getValue() instanceof Map) {
                    Map<String, Object> entry = (Map<String, Object>) e.getValue();
                    String v = asString(entry.get("value"));
                    String d = asString(entry.get("description"));
                    if (v != null) mapVal.put(key, v);
                    if (d != null) mapDesc.put(key, d);
                } else if (e.getValue() instanceof String) {
                    mapVal.put(key, (String) e.getValue());
                }
            }
        }

        ObdbSignal.Fmt fmt = new ObdbSignal.Fmt(bix, len, sign, mul, div, add, blsb,
                min, max, nullmin, nullmax, mapVal, mapDesc);
        return new ObdbSignal(id, name, path, unit, desc, suggested, fmt);
    }

    /** Đọc CSV glossary (UTF-8 / BOM), trả map signal_id -> trạng thái chuẩn hoá nếu đặc biệt (debug/confirmed/rejected). */
    private static Map<String, String> parseCsvStatuses(String csv) {
        Map<String, String> out = new HashMap<String, String>();
        if (csv == null || csv.isEmpty()) return out;

        List<List<String>> rows = parseCsvRows(csv);
        if (rows.isEmpty()) return out;

        List<String> header = rows.get(0);
        int idCol = -1;
        int stCol = -1;
        for (int i = 0; i < header.size(); i++) {
            String h = header.get(i).trim().toLowerCase(Locale.ROOT);
            if (i == 0 && h.length() > 0 && h.charAt(0) == '\uFEFF') {
                h = h.substring(1).trim();
            }
            if ("signal_id".equals(h) || "id".equals(h)) idCol = i;
            else if ("status".equals(h)) stCol = i;
        }
        if (idCol < 0 || stCol < 0) return out;

        for (int r = 1; r < rows.size(); r++) {
            List<String> row = rows.get(r);
            if (row.size() <= Math.max(idCol, stCol)) continue;
            String id = row.get(idCol).trim();
            String st = row.get(stCol).trim().toLowerCase(Locale.ROOT);
            if (id.isEmpty() || st.isEmpty()) continue;
            if ("debug".equals(st) || STATUS_SUSPECTED.equals(st)) {
                out.put(id, STATUS_SUSPECTED);
            } else if (STATUS_CONFIRMED.equals(st)) {
                out.put(id, STATUS_CONFIRMED);
            } else if (STATUS_REJECTED.equals(st)) {
                out.put(id, STATUS_REJECTED);
            }
        }
        return out;
    }

    private static List<List<String>> parseCsvRows(String csv) {
        List<List<String>> rows = new ArrayList<List<String>>();
        List<String> curRow = new ArrayList<String>();
        StringBuilder field = new StringBuilder();
        boolean inQuotes = false;
        int len = csv.length();
        for (int i = 0; i < len; i++) {
            char c = csv.charAt(i);
            if (inQuotes) {
                if (c == '"') {
                    if (i + 1 < len && csv.charAt(i + 1) == '"') {
                        field.append('"');
                        i++;
                    } else {
                        inQuotes = false;
                    }
                } else {
                    field.append(c);
                }
            } else {
                if (c == '"') {
                    inQuotes = true;
                } else if (c == ',') {
                    curRow.add(field.toString());
                    field.setLength(0);
                } else if (c == '\n') {
                    curRow.add(field.toString());
                    field.setLength(0);
                    if (!(curRow.size() == 1 && curRow.get(0).isEmpty())) {
                        rows.add(curRow);
                    }
                    curRow = new ArrayList<String>();
                } else if (c == '\r') {
                    // bỏ qua CR trong CRLF
                } else {
                    field.append(c);
                }
            }
        }
        if (field.length() > 0 || !curRow.isEmpty()) {
            curRow.add(field.toString());
            if (!(curRow.size() == 1 && curRow.get(0).isEmpty())) {
                rows.add(curRow);
            }
        }
        return rows;
    }

    @SuppressWarnings("unchecked")
    private static Map<String, String> parseOverlayStatuses(String overlayJson) {
        Map<String, String> out = new LinkedHashMap<String, String>();
        if (overlayJson == null || overlayJson.trim().isEmpty()) return out;
        try {
            Object parsed = MiniJson.parse(overlayJson);
            if (!(parsed instanceof Map)) return out;
            for (Map.Entry<String, Object> e : ((Map<String, Object>) parsed).entrySet()) {
                if (!(e.getValue() instanceof Map)) continue;
                Map<String, Object> entry = (Map<String, Object>) e.getValue();
                String st = normalizeStatus(asString(entry.get("status")));
                if (st != null) out.put(e.getKey(), st);
            }
        } catch (RuntimeException ignored) {
            // overlay lỗi cú pháp ⇒ bỏ qua an toàn
        }
        return out;
    }

    private static String normalizeStatus(String s) {
        if (s == null) return null;
        String low = s.trim().toLowerCase(Locale.ROOT);
        if (STATUS_CONFIRMED.equals(low) || STATUS_OK.equals(low)
                || STATUS_SUSPECTED.equals(low) || STATUS_REJECTED.equals(low)) {
            return low;
        }
        return null;
    }

    /**
     * Cập nhật overlay JSON cho 1 signal id (không force).
     * TỪ CHỐI (trả nguyên overlayJson) nếu id đang confirmed và status mới khác confirmed.
     */
    public static String overlayPut(String overlayJson, String id, String status,
                                    String tx, String rx, String request,
                                    int bix, int len, String formula, String note, long ts) {
        return overlayPut(overlayJson, id, status, tx, rx, request, bix, len, formula, note, ts, false);
    }

    /**
     * Cập nhật overlay JSON rút gọn (chỉ status, note, ts – giữ lại thông tin kỹ thuật cũ nếu có).
     * TỪ CHỐI (trả nguyên) nếu id đang confirmed và status mới khác confirmed.
     */
    public static String overlayPut(String overlayJson, String id, String status, String note, long ts) {
        return overlayPut(overlayJson, id, status, null, null, null, -1, -1, null, note, ts, false);
    }

    /**
     * Cập nhật overlay JSON; nếu id đang confirmed và status mới khác confirmed thì chỉ cho phép khi force=true.
     */
    @SuppressWarnings("unchecked")
    public static String overlayPut(String overlayJson, String id, String status,
                                    String tx, String rx, String request,
                                    int bix, int len, String formula, String note, long ts, boolean force) {
        String normStatus = normalizeStatus(status);
        if (id == null || id.trim().isEmpty() || normStatus == null) {
            return overlayJson == null ? "{}" : overlayJson;
        }
        String key = id.trim();
        Map<String, Object> root = new LinkedHashMap<String, Object>();
        if (overlayJson != null && !overlayJson.trim().isEmpty()) {
            try {
                Object parsed = MiniJson.parse(overlayJson);
                if (parsed instanceof Map) {
                    root.putAll((Map<String, Object>) parsed);
                }
            } catch (RuntimeException e) {
                return overlayJson;
            }
        }

        Map<String, Object> existing = null;
        Object exObj = root.get(key);
        if (exObj instanceof Map) {
            existing = (Map<String, Object>) exObj;
            String curSt = normalizeStatus(asString(existing.get("status")));
            if (STATUS_CONFIRMED.equals(curSt) && !STATUS_CONFIRMED.equals(normStatus) && !force) {
                return overlayJson;
            }
        }

        Map<String, Object> entry = new LinkedHashMap<String, Object>();
        if (existing != null) entry.putAll(existing);
        entry.put("status", normStatus);
        if (tx != null) entry.put("tx", tx);
        if (rx != null) entry.put("rx", rx);
        if (request != null) entry.put("request", request);
        if (bix >= 0) entry.put("bix", Long.valueOf(bix));
        if (len > 0) entry.put("len", Long.valueOf(len));
        if (formula != null) entry.put("formula", formula);
        if (note != null) entry.put("note", note);
        entry.put("ts", Long.valueOf(ts));

        root.put(key, entry);
        return MiniJson.stringify(root);
    }

    private static String asString(Object o) {
        return o == null ? null : String.valueOf(o);
    }

    private static double asDouble(Object o, double def) {
        if (o instanceof Number) return ((Number) o).doubleValue();
        if (o instanceof String) {
            try { return Double.parseDouble(((String) o).trim()); } catch (NumberFormatException ignored) {}
        }
        return def;
    }

    private static boolean asBoolean(Object o, boolean def) {
        if (o instanceof Boolean) return ((Boolean) o).booleanValue();
        return def;
    }

    /**
     * Trình đọc/ghi JSON tối giản không phụ thuộc thư viện ngoài (object, array, string, number, boolean, null).
     */
    public static final class MiniJson {
        private final String s;
        private int pos;

        private MiniJson(String s) {
            this.s = s;
            this.pos = 0;
        }

        public static Object parse(String json) {
            if (json == null) throw new IllegalArgumentException("null json");
            MiniJson p = new MiniJson(json);
            p.skipWs();
            if (p.pos < p.s.length() && p.s.charAt(p.pos) == '\uFEFF') {
                p.pos++;
                p.skipWs();
            }
            Object val = p.readValue();
            p.skipWs();
            if (p.pos != p.s.length()) {
                throw new IllegalArgumentException("Trailing content at " + p.pos);
            }
            return val;
        }

        private void skipWs() {
            while (pos < s.length()) {
                char c = s.charAt(pos);
                if (c == ' ' || c == '\t' || c == '\r' || c == '\n') pos++;
                else break;
            }
        }

        private Object readValue() {
            skipWs();
            if (pos >= s.length()) throw new IllegalArgumentException("Unexpected EOF");
            char c = s.charAt(pos);
            if (c == '{') return readObject();
            if (c == '[') return readArray();
            if (c == '"') return readString();
            if (c == 't') return readLiteral("true", Boolean.TRUE);
            if (c == 'f') return readLiteral("false", Boolean.FALSE);
            if (c == 'n') return readLiteral("null", null);
            if (c == '-' || (c >= '0' && c <= '9')) return readNumber();
            throw new IllegalArgumentException("Unexpected char '" + c + "' at " + pos);
        }

        private Map<String, Object> readObject() {
            pos++; // '{'
            Map<String, Object> map = new LinkedHashMap<String, Object>();
            skipWs();
            if (pos < s.length() && s.charAt(pos) == '}') {
                pos++;
                return map;
            }
            while (true) {
                skipWs();
                if (pos >= s.length() || s.charAt(pos) != '"') {
                    throw new IllegalArgumentException("Expected string key at " + pos);
                }
                String k = readString();
                skipWs();
                if (pos >= s.length() || s.charAt(pos) != ':') {
                    throw new IllegalArgumentException("Expected ':' at " + pos);
                }
                pos++;
                Object v = readValue();
                map.put(k, v);
                skipWs();
                if (pos >= s.length()) throw new IllegalArgumentException("Unterminated object");
                char sep = s.charAt(pos++);
                if (sep == '}') return map;
                if (sep != ',') throw new IllegalArgumentException("Expected ',' or '}' at " + (pos - 1));
            }
        }

        private List<Object> readArray() {
            pos++; // '['
            List<Object> list = new ArrayList<Object>();
            skipWs();
            if (pos < s.length() && s.charAt(pos) == ']') {
                pos++;
                return list;
            }
            while (true) {
                list.add(readValue());
                skipWs();
                if (pos >= s.length()) throw new IllegalArgumentException("Unterminated array");
                char sep = s.charAt(pos++);
                if (sep == ']') return list;
                if (sep != ',') throw new IllegalArgumentException("Expected ',' or ']' at " + (pos - 1));
            }
        }

        private String readString() {
            pos++; // '"'
            StringBuilder sb = new StringBuilder();
            while (pos < s.length()) {
                char c = s.charAt(pos++);
                if (c == '"') return sb.toString();
                if (c == '\\') {
                    if (pos >= s.length()) throw new IllegalArgumentException("Unterminated escape");
                    char e = s.charAt(pos++);
                    switch (e) {
                        case '"': sb.append('"'); break;
                        case '\\': sb.append('\\'); break;
                        case '/': sb.append('/'); break;
                        case 'b': sb.append('\b'); break;
                        case 'f': sb.append('\f'); break;
                        case 'n': sb.append('\n'); break;
                        case 'r': sb.append('\r'); break;
                        case 't': sb.append('\t'); break;
                        case 'u':
                            if (pos + 4 > s.length()) throw new IllegalArgumentException("Bad unicode escape");
                            int cp = Integer.parseInt(s.substring(pos, pos + 4), 16);
                            sb.append((char) cp);
                            pos += 4;
                            break;
                        default:
                            throw new IllegalArgumentException("Invalid escape \\" + e);
                    }
                } else {
                    sb.append(c);
                }
            }
            throw new IllegalArgumentException("Unterminated string");
        }

        private Object readLiteral(String lit, Object val) {
            if (!s.startsWith(lit, pos)) {
                throw new IllegalArgumentException("Expected " + lit + " at " + pos);
            }
            pos += lit.length();
            return val;
        }

        private Number readNumber() {
            int start = pos;
            boolean isFloat = false;
            if (s.charAt(pos) == '-') pos++;
            while (pos < s.length() && s.charAt(pos) >= '0' && s.charAt(pos) <= '9') pos++;
            if (pos < s.length() && s.charAt(pos) == '.') {
                isFloat = true;
                pos++;
                while (pos < s.length() && s.charAt(pos) >= '0' && s.charAt(pos) <= '9') pos++;
            }
            if (pos < s.length() && (s.charAt(pos) == 'e' || s.charAt(pos) == 'E')) {
                isFloat = true;
                pos++;
                if (pos < s.length() && (s.charAt(pos) == '+' || s.charAt(pos) == '-')) pos++;
                while (pos < s.length() && s.charAt(pos) >= '0' && s.charAt(pos) <= '9') pos++;
            }
            String tok = s.substring(start, pos);
            if (!isFloat) {
                try {
                    return Long.valueOf(Long.parseLong(tok));
                } catch (NumberFormatException ignored) {
                    // tràn long ⇒ dùng double
                }
            }
            return Double.valueOf(Double.parseDouble(tok));
        }

        public static String stringify(Object val) {
            StringBuilder sb = new StringBuilder();
            writeValue(val, sb);
            return sb.toString();
        }

        @SuppressWarnings("unchecked")
        private static void writeValue(Object val, StringBuilder sb) {
            if (val == null) {
                sb.append("null");
            } else if (val instanceof Boolean) {
                sb.append(((Boolean) val).booleanValue() ? "true" : "false");
            } else if (val instanceof Long || val instanceof Integer) {
                sb.append(val.toString());
            } else if (val instanceof Number) {
                double d = ((Number) val).doubleValue();
                if (Double.isNaN(d) || Double.isInfinite(d)) sb.append("null");
                else sb.append(d);
            } else if (val instanceof String) {
                writeString((String) val, sb);
            } else if (val instanceof Map) {
                sb.append('{');
                boolean first = true;
                for (Map.Entry<String, Object> e : ((Map<String, Object>) val).entrySet()) {
                    if (!first) sb.append(',');
                    first = false;
                    writeString(String.valueOf(e.getKey()), sb);
                    sb.append(':');
                    writeValue(e.getValue(), sb);
                }
                sb.append('}');
            } else if (val instanceof List) {
                sb.append('[');
                boolean first = true;
                for (Object item : (List<Object>) val) {
                    if (!first) sb.append(',');
                    first = false;
                    writeValue(item, sb);
                }
                sb.append(']');
            } else {
                writeString(String.valueOf(val), sb);
            }
        }

        private static void writeString(String str, StringBuilder sb) {
            sb.append('"');
            for (int i = 0; i < str.length(); i++) {
                char c = str.charAt(i);
                switch (c) {
                    case '"': sb.append("\\\""); break;
                    case '\\': sb.append("\\\\"); break;
                    case '\b': sb.append("\\b"); break;
                    case '\f': sb.append("\\f"); break;
                    case '\n': sb.append("\\n"); break;
                    case '\r': sb.append("\\r"); break;
                    case '\t': sb.append("\\t"); break;
                    default:
                        if (c < 0x20) {
                            sb.append(String.format(Locale.ROOT, "\\u%04x", (int) c));
                        } else {
                            sb.append(c);
                        }
                }
            }
            sb.append('"');
        }
    }
}

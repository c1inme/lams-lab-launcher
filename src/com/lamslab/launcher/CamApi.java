package com.lamslab.launcher;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 2.3.52: lệnh HTTP của cam 70mai (Java thuần). DANH SÁCH TRẮNG chặt: chỉ cho phép các lệnh đọc, ghép đôi, đổi ống kính live,
 * bật wifiboot=1, và cho phép CÓ ĐIỀU KIỆN chế độ Album (setaccessalbum 0/1,
 * getfilecount, getfilelist, getworkstate) CHỈ khi xe đỗ, có tự thoát và kiểm tra cam ghi lại.
 * KHÔNG có lệnh xoá (delete/deletefile), không định dạng (format), không sdcommand, không đổi cài đặt khác, không telnet.
 * Dấu & ngay sau ? là bắt buộc với loại cam này.
 */
public final class CamApi {
    private CamApi() {}

    static final String INFO = "/cgi-bin/getdeviceattr.cgi";
    static final String STATE = "/cgi-bin/getdvrstate.cgi";
    static final String LENS = "/cgi-bin/setwifistream.cgi?&-sensor=";

    public static final class State {
        public boolean known, recording, rearKnown, rearConnected;
        public int sensor = -1;
    }

    // 2.3.57: ghép đôi (A500S đời mới trả -6677 cho lệnh không ký). Chỉ thêm 3 lệnh ghép đôi/đăng ký, vẫn KHÔNG có album.
    static final String BIND = "/cgi-bin/BindByBanya.cgi?&-usr=";
    static final String CONFIRM = "/cgi-bin/UserconfirmByBanya.cgi?&-timestamp=";
    static final String REGISTER = "/cgi-bin/client.cgi?&-operation=register&-ip=";
    /** Đọc menu + bật "Wi-Fi tự bật khi khởi động". Chỉ đúng giá trị 1, không lệnh cài đặt nào khác. */
    static final String MENU = "/cgi-bin/getAllMenu.cgi";
    static final String WIFIBOOT_ON = "/cgi-bin/setwifiboot.cgi?&-enable=1";
    /** Chỉ các lệnh ĐỌC thông tin cam; không gọi getwifi (mật khẩu). */
    static final String[] READS = {"/cgi-bin/getdeviceattr.cgi", "/cgi-bin/getAllMenu.cgi", "/cgi-bin/getadasattr.cgi",
            "/cgi-bin/getcapability.cgi", "/cgi-bin/getworkstate.cgi", "/cgi-bin/getsdstate.cgi", "/cgi-bin/getbacksensor.cgi",
            "/cgi-bin/getwifiboot.cgi", "/cgi-bin/getcollision.cgi", "/cgi-bin/getsystime.cgi"};
    /** Chế độ Album có điều kiện (CHỈ khi đỗ) + liệt kê tệp video. KHÔNG thêm delete/sdcommand/format. */
    static final String ALBUM_ON = "/cgi-bin/setaccessalbum.cgi?&-enable=1";
    static final String ALBUM_OFF = "/cgi-bin/setaccessalbum.cgi?&-enable=0";
    static final String WORKSTATE = "/cgi-bin/getworkstate.cgi";
    static final String FILE_COUNT = "/cgi-bin/getfilecount.cgi";
    static final String FILE_LIST = "/cgi-bin/getfilelist.cgi?&-start=";
    private static final Pattern FILE_LIST_PAT = Pattern.compile("/cgi-bin/getfilelist\\.cgi\\?&-start=[0-9]{1,6}&-end=[0-9]{1,6}&-type=[0-9]{1,3}");
    private static final String MAGIC = "73VpsAfdety8FDd0";   // hằng số ghép đôi công khai (alu.dog, app 70mai)

    /** Mã tin cậy cam cấp khi ghép đôi; null = chưa ghép → gửi lệnh không ký như cũ. offset = giờ cam − giờ box (giây). */
    static volatile String token;
    static volatile long offset;

    static boolean allowed(String path) {
        if (path == null) return false;
        String q = path.replaceAll("&-signkey=[0-9a-f]{32}$", "");
        if (q.startsWith(BIND)) return q.substring(BIND.length()).matches("[0-9]{1,10}");
        if (q.startsWith(CONFIRM)) return q.substring(CONFIRM.length()).matches("[0-9]{1,12}");
        String p = q.replaceAll("&-timestamp=[0-9]{1,12}$", "");
        String p0 = p.endsWith("?") ? p.substring(0, p.length() - 1) : p;
        if (java.util.Arrays.asList(READS).contains(p0)) return true;
        if (FILE_COUNT.equals(p0)) return true;
        if (INFO.equals(p) || STATE.equals(p) || MENU.equals(p) || WIFIBOOT_ON.equals(p)
                || ALBUM_ON.equals(p) || ALBUM_OFF.equals(p)
                || (LENS + "0").equals(p) || (LENS + "1").equals(p)) return true;
        if (FILE_LIST_PAT.matcher(p).matches()) return true;
        return p.startsWith(REGISTER) && p.substring(REGISTER.length()).matches("[0-9.]{7,15}");
    }

    /** Giá trị của "key" trong JSON phẳng của cam ("key":"v" hoặc "key":v); null nếu không có. */
    static String jsonStr(String body, String key) {
        if (body == null) return null;
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("\"" + java.util.regex.Pattern.quote(key) + "\"\\s*:\\s*\"?([^\",}\\s]*)").matcher(body);
        return m.find() ? m.group(1) : null;
    }

    /** Che giá trị khoá nhạy cảm (key/pass/pwd/token/secret) trước khi gửi lên server. */
    static String redact(String body) {
        if (body == null) return null;
        return body.replaceAll("(?i)(\"[^\"]*(key|pass|pwd|token|secret)[^\"]*\"\\s*:\\s*)\"[^\"]*\"", "$1\"•••\"");
    }

    static String md5(String s) {
        try {
            byte[] d = java.security.MessageDigest.getInstance("MD5").digest(s.getBytes("UTF-8"));
            StringBuilder b = new StringBuilder();
            for (byte x : d) b.append(String.format("%02x", x & 0xff));
            return b.toString();
        } catch (Exception e) { throw new RuntimeException(e); }
    }

    /** Lệnh có ký: md5("<tên>.cgi?&<tham số>&-timestamp=<giây>" + token); token không gửi đi. */
    static String signed(String path, String tok, long ts) {
        String q = path + (path.contains("?") ? "" : "?") + "&-timestamp=" + ts;
        if (q.contains("?&&")) q = q.replace("?&&", "?&");
        String rel = q.substring(q.lastIndexOf('/') + 1);
        return q + "&-signkey=" + md5(rel + tok);
    }

    /** Bước 1 ghép đôi: trả {Token, timestamp} hoặc ném lỗi kèm mã. */
    static String[] bind(CamRtsp.Net net, String host, long usr) throws IOException {
        String b = get(net, host, BIND + usr + "&-signkey=" + md5(usr + MAGIC), false);
        String code = field(b, "ResultCode"), t = field(b, "Token"), ts = field(b, "timestamp");
        if (!"0".equals(code) || t.length() == 0) throw new IOException("bind " + (code.length() == 0 ? "?" : code));
        return new String[]{t, ts};
    }
    /** Bước 2: "0" = người dùng đã bấm nút trên cam; "-6674" = đang chờ bấm. */
    static String confirm(CamRtsp.Net net, String host, String ts) throws IOException {
        return field(get(net, host, CONFIRM + ts + "&-signkey=" + md5(ts + MAGIC), false), "ResultCode");
    }
    /** Đăng ký box là máy đang xem (app 70mai gửi lại vài giây một lần). */
    static String register(CamRtsp.Net net, String host, String ip) throws IOException {
        return field(get(net, host, REGISTER + ip), "ResultCode");
    }

    public static String info(CamRtsp.Net net, String host) throws IOException { return get(net, host, INFO); }
    public static State state(CamRtsp.Net net, String host) throws IOException { return parseState(get(net, host, STATE)); }

    /** Mã trả lời của cam: "0" = đã đổi; "-4444" = đòi ghép nối; "" = không hiểu. */
    public static String lens(CamRtsp.Net net, String host, boolean rear) throws IOException {
        return field(get(net, host, LENS + (rear ? "1" : "0")), "ResultCode");
    }

    static final class HttpRes {
        final int code;
        final String body;
        HttpRes(int code, String body) { this.code = code; this.body = body; }
    }

    static String get(CamRtsp.Net net, String host, String path) throws IOException { return get(net, host, path, true); }

    static String get(CamRtsp.Net net, String host, String path, boolean sign) throws IOException {
        return getRes(net, host, path, sign).body;
    }

    static HttpRes getRes(CamRtsp.Net net, String host, String path, boolean sign) throws IOException {
        if (!allowed(path)) throw new SecurityException("lệnh camera bị chặn: " + path);
        String tok = token;
        if (sign && tok != null) path = signed(path, tok, System.currentTimeMillis() / 1000 + offset);
        Socket s = net.tcp();
        try {
            s.connect(new InetSocketAddress(host, 80), 2500);
            s.setSoTimeout(4000);
            s.getOutputStream().write(("GET " + path + " HTTP/1.0\r\nHost: " + host + "\r\nConnection: close\r\n\r\n").getBytes("UTF-8"));
            s.getOutputStream().flush();
            InputStream in = s.getInputStream();
            ByteArrayOutputStream o = new ByteArrayOutputStream();
            byte[] b = new byte[4096];
            try {
                for (int n; o.size() < 262144 && (n = in.read(b)) > 0; ) o.write(b, 0, n);
            } catch (java.net.SocketTimeoutException e) { if (o.size() == 0) throw e; }   // cam giữ kết nối mở: dùng phần đã nhận
            String r = o.toString("UTF-8");
            int i = r.indexOf("\r\n\r\n");
            int code = 0;
            if (i >= 0) {
                int eol = r.indexOf('\r');
                String sl = eol > 0 && eol < i ? r.substring(0, eol) : r.substring(0, i);
                String[] sp = sl.split(" ");
                if (sp.length >= 2) try { code = Integer.parseInt(sp[1].trim()); } catch (NumberFormatException ignored) { }
            }
            return new HttpRes(code, i < 0 ? r : r.substring(i + 4));
        } finally { try { s.close(); } catch (IOException ignored) { } }
    }

    static boolean isCamera(String body) { return field(body, "ResultCode").length() > 0; }

    /** Giá trị của "key" trong JSON phẳng, có hoặc không có ngoặc kép; "" nếu thiếu. */
    static String field(String json, String key) {
        if (json == null) return "";
        Matcher m = Pattern.compile("\"" + Pattern.quote(key) + "\"\\s*:\\s*(?:\"([^\"]*)\"|(-?[0-9]+))").matcher(json);
        return m.find() ? (m.group(1) != null ? m.group(1) : m.group(2)) : "";
    }

    static State parseState(String body) {
        State s = new State();
        if (!"0".equals(field(body, "ResultCode"))) return s;
        String rec = field(body, "rec"), back = field(body, "backcam"), sen = field(body, "sensor");
        s.known = rec.length() > 0;
        s.recording = "1".equals(rec);
        s.rearKnown = back.length() > 0;
        s.rearConnected = "1".equals(back);
        try { s.sensor = Integer.parseInt(sen); } catch (NumberFormatException ignored) { }
        return s;
    }
}

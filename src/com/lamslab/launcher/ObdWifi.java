package com.lamslab.launcher;

import java.io.IOException;
import java.io.InputStream;

/**
 * 2.1.75: logic thuần (không android.*) cho cục OBD ELM327 Wi-Fi (TCP) + ghép dòng trả lời tới dấu '>'.
 * Địa chỉ lưu trong pref obd_mac dạng "WIFI:192.168.0.10:35000". CHỈ ĐỌC xe – file này không tạo lệnh OBD nào.
 */
public final class ObdWifi {
    private ObdWifi() {}

    public static final String PREFIX = "WIFI:";
    public static final String DEFAULT_HOST = "192.168.0.10";
    public static final int DEFAULT_PORT = 35000;

    public interface Alive { boolean ok(); }

    public static boolean isWifi(String mac) { return mac != null && mac.startsWith(PREFIX); }

    public static String make(String host, int port) { return PREFIX + host + ":" + port; }

    public static String makeDefault() { return make(DEFAULT_HOST, DEFAULT_PORT); }

    /** {host, port} hoặc null nếu không phải địa chỉ Wi-Fi hợp lệ (host rỗng, port ngoài 1–65535). */
    public static String[] parse(String mac) {
        if (!isWifi(mac)) return null;
        String rest = mac.substring(PREFIX.length()).trim();
        int i = rest.lastIndexOf(':');
        String host = i < 0 ? rest : rest.substring(0, i);
        int port = DEFAULT_PORT;
        if (i >= 0) {
            try { port = Integer.parseInt(rest.substring(i + 1).trim()); } catch (NumberFormatException e) { return null; }
        }
        host = host.trim();
        if (host.length() == 0 || port < 1 || port > 65535) return null;
        return new String[]{host, String.valueOf(port)};
    }

    /** Đọc từng byte tới '>' (không gồm '>') hoặc hết timeout; EOF → IOException. alive=false → InterruptedException. */
    public static String readToPrompt(InputStream in, long timeoutMs, Alive alive) throws IOException, InterruptedException {
        StringBuilder sb = new StringBuilder();
        long end = System.currentTimeMillis() + timeoutMs;
        while (System.currentTimeMillis() < end) {
            if (alive != null && !alive.ok()) throw new InterruptedException();
            if (in.available() > 0) {
                int ch = in.read();
                if (ch < 0) throw new IOException("ngắt kết nối");
                if (ch == '>') return sb.toString();
                sb.append((char) ch);
            } else {
                Thread.sleep(5);
            }
        }
        return sb.toString();
    }
}

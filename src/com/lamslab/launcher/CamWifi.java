package com.lamslab.launcher;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Android không tự quay lại Wi-Fi cam (không có internet).
 * Mở màn Camera mà box chưa nối Wi-Fi → (root) đọc mạng 70mai đã lưu trong WifiConfigStore.xml và nối lại bằng
 * `cmd wifi connect-network`. Mật khẩu chỉ dùng trong lệnh su, không ghi log/báo cáo.
 */
final class CamWifi {
    private CamWifi() {}

    static final String READ = "cat /data/misc/apexdata/com.android.wifi/WifiConfigStore.xml 2>/dev/null || cat /data/misc/wifi/WifiConfigStore.xml 2>/dev/null";

    /** {ssid, psk} của mạng cam đã lưu (SSID có "70mai" hoặc "dashcam"); psk "" = mạng mở; null nếu không có. */
    static String[] pick(String xml) {
        if (xml == null) return null;
        String[] best = null;
        for (String blk : xml.split("<Network>")) {
            String ssid = val(blk, "SSID");
            if (ssid == null) continue;
            String l = ssid.toLowerCase();
            if (!l.contains("70mai") && !l.contains("dashcam")) continue;
            String psk = val(blk, "PreSharedKey");
            best = new String[]{ssid, psk == null ? "" : psk};
        }
        return best;
    }

    private static String val(String blk, String name) {
        Matcher m = Pattern.compile("<string name=\"" + name + "\">([^<]*)</string>").matcher(blk);
        if (!m.find()) return null;
        String v = unxml(m.group(1));
        if (v.length() >= 2 && v.startsWith("\"") && v.endsWith("\"")) v = v.substring(1, v.length() - 1);
        return v;
    }

    private static String unxml(String s) {
        return s.replace("&quot;", "\"").replace("&apos;", "'").replace("&lt;", "<").replace("&gt;", ">").replace("&amp;", "&");
    }

    static String q(String s) { return "'" + s.replace("'", "'\\''") + "'"; }

    /** Lệnh shell nối mạng (chạy qua su). */
    static String connectCmd(String ssid, String psk) {
        return "svc wifi enable; cmd wifi connect-network " + q(ssid) + (psk.length() == 0 ? " open" : " wpa2 " + q(psk));
    }
}

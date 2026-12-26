package com.lamslab.launcher;
public class CamWifiAccess {
    static int ok, fail;
    static void eq(String n, Object w, Object g) { if (String.valueOf(w).equals(String.valueOf(g))) { ok++; System.out.println("  OK " + n); } else { fail++; System.out.println("  SAI " + n + " muốn=" + w + " ra=" + g); } }
    public static void run() {
        String x = "<NetworkList><Network><WifiConfiguration><string name=\"ConfigKey\">&quot;Home&quot;WPA_PSK</string><string name=\"SSID\">&quot;Home&quot;</string><string name=\"PreSharedKey\">&quot;h0me&quot;</string></WifiConfiguration></Network>"
            + "<Network><WifiConfiguration><string name=\"SSID\">&quot;70mai_Demo_0001&quot;</string><string name=\"PreSharedKey\">&quot;ab&amp;c'd&quot;</string></WifiConfiguration></Network></NetworkList>";
        String[] p = CamWifi.pick(x);
        eq("ssid", "70mai_Demo_0001", p[0]);
        eq("psk", "ab&c'd", p[1]);
        eq("cmd", "svc wifi enable; cmd wifi connect-network '70mai_Demo_0001' wpa2 'ab&c'\\''d'", CamWifi.connectCmd(p[0], p[1]));
        eq("open", "svc wifi enable; cmd wifi connect-network 'X' open", CamWifi.connectCmd("X", ""));
        eq("none", null, CamWifi.pick("<Network><string name=\"SSID\">&quot;Home&quot;</string></Network>"));
        System.out.println("CamWifi: " + ok + " đạt, " + fail + " sai");
        if (fail > 0) System.exit(1);
    }
}

import com.lamslab.launcher.ObdWifi;
import java.io.ByteArrayInputStream;

public class ObdWifiTest {
    static int fails = 0;
    static void eq(Object a, Object b, String m) { if (a == null ? b != null : !a.equals(b)) { fails++; System.out.println("FAIL " + m + ": " + a + " != " + b); } }
    public static void main(String[] x) throws Exception {
        eq(ObdWifi.makeDefault(), "WIFI:192.168.0.10:35000", "default");
        String[] p = ObdWifi.parse("WIFI:192.168.0.10:35000");
        eq(p[0], "192.168.0.10", "host"); eq(p[1], "35000", "port");
        eq(ObdWifi.parse("WIFI:10.0.0.5")[1], "35000", "port mặc định");
        eq(ObdWifi.parse("AA:BB:CC:DD:EE:FF"), null, "mac BT không phải wifi");
        eq(ObdWifi.parse("WIFI:host:0"), null, "port 0");
        eq(ObdWifi.parse("WIFI::35000"), null, "host rỗng");
        eq(ObdWifi.parse("WIFI:h:abc"), null, "port chữ");
        eq(ObdWifi.isWifi("AA:BB"), false, "isWifi");
        // ghép dòng: dữ liệu tới '>' thì dừng, phần sau '>' để lại
        ByteArrayInputStream in = new ByteArrayInputStream("41 0C 1A F8\r\r>41 0D 00\r>".getBytes("US-ASCII"));
        eq(ObdWifi.readToPrompt(in, 500, null), "41 0C 1A F8\r\r", "dòng 1");
        eq(ObdWifi.readToPrompt(in, 500, null), "41 0D 00\r", "dòng 2");
        // hết timeout không có '>' → trả phần đã nhận
        eq(ObdWifi.readToPrompt(new ByteArrayInputStream("SEARCHING".getBytes("US-ASCII")), 60, null), "SEARCHING", "timeout");
        // EOF khi đang chờ là sau khi đọc hết: available=0 → chờ tới timeout, không ném
        // alive=false → InterruptedException
        boolean intr = false;
        try { ObdWifi.readToPrompt(new ByteArrayInputStream(new byte[0]), 500, new ObdWifi.Alive() { public boolean ok() { return false; } }); }
        catch (InterruptedException e) { intr = true; }
        eq(intr, true, "alive=false");
        System.out.println(fails == 0 ? "ObdWifiTest OK" : "ObdWifiTest FAIL " + fails);
        if (fails > 0) System.exit(1);
    }
}

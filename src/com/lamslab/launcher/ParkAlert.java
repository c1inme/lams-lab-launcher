package com.lamslab.launcher;

import java.util.ArrayList;
import java.util.List;

/**
 * Quyết định cảnh báo khi tắt máy mà xe còn mở cửa sổ trời / capo / cốp / cửa (KHÔNG tính cửa lái).
 * Java thuần (không import Android) để test trên Mac. Mỗi lượt đọc thân xe HỢP LỆ gọi {@link #onBody}.
 * ign true→false → gửi NGAY nếu có issue. Sau đó (box còn điện, quét lại cửa sau ≤15 phút): gửi khi danh sách issue THAY ĐỔI và không rỗng
 * (tối đa {@link #MAX_SENDS} lần mỗi lần tắt máy, cách nhau ≥ {@link #MIN_GAP_MS}); đã cảnh báo mà đọc thấy đóng hết → trả danh sách RỖNG đúng 1 lần
 * (= "đã đóng hết", người gọi gửi closed:true). ign bật lại → reset.
 */
public final class ParkAlert {
    public static final long MIN_GAP_MS = 10000, SCAN_MS = 15 * 60000L;
    public static final int MAX_SENDS = 4;
    /** Kiểm chính (hazard, xi nhan, cốp, gương, gạt mưa, chưa khoá) sau khi tài xế xuống xe. Đèn tự tắt (AUTO) nên không báo đèn. */
    public static final long CHECK_AFTER_MS = 30000;   // mọi cảnh báo chỉ kiểm + báo 30 s sau khi tài xế xuống xe (đóng cửa lái)
    /** Tài xế đã xuống xe: mở rồi đóng cửa lái; không thấy cửa lái đổi thì sau ≥20 s; chốt cuối 120 s. */
    public static final long NO_DOOR_DUE_MS = 20000, FORCE_DUE_MS = 120000;
    /** Đèn khẩn cấp nháy; quét sau tắt máy cách ~3,5 s nên giữ "đang bật" 6 s kể từ lần thấy sáng cuối (không nhấp nháy theo pha tắt). */
    public static final long HAZARD_HOLD_MS = 6000;

    private Boolean prevIgn;
    private boolean armed, warned;
    private int sends;
    private long offAt, lastSendAt;
    private long hazSeenAt = Long.MIN_VALUE / 2, turnSeenAt = Long.MIN_VALUE / 2, leftAt;
    private boolean doorOpened, driverLeft, keyUsed;
    private boolean checked;   // đã xử lý ≥1 lượt đọc thân xe sau khi tới lúc kiểm (checkDue)
    private List<String> lastIssues = new ArrayList<String>();

    /** Danh sách issue theo thứ tự cố định; cửa lái (doorFL) và cốp bị loại. */
    public static List<String> issuesOf(BodyState b) {
        List<String> r = new ArrayList<String>();
        if (b == null || !b.valid) return r;
        if (b.sunroof) r.add("sunroof");
        if (b.hood) r.add("hood");
        // cốp: không báo ngay – tắt máy rồi ra lấy đồ ở cốp là bình thường
        if (b.doorFR) r.add("door_fr");
        if (b.doorRR) r.add("door_rr");
        if (b.unknownDoorBits()) r.add("door_rl");
        return r;
    }

    /** Thời điểm (ms) phát hiện tắt máy – dùng làm trường "at". */
    public long offAt() { return offAt; }

    public int sends() { return sends; }

    /** Còn trong cửa sổ quét cửa sau tắt máy (đã tắt máy, chưa quá {@link #SCAN_MS}, ign chưa bật lại)? */
    /**
     * 2.3.19 (chuyến 19/12 15:43): OBD rớt ngay lúc tắt khoá nên không có lượt đọc thân xe nào mang ign=false →
     * không vào chế độ đỗ, không quét. HomeActivity gọi hàm này khi phát hiện tắt máy (ciOnStop) để vào chế độ đỗ luôn.
     * Trả true nếu vừa vào (trước đó chưa armed).
     */
    public boolean forceOff(long now) {
        if (armed) return false;
        prevIgn = Boolean.FALSE;
        armed = true; warned = false; sends = 0; offAt = now; lastSendAt = 0;
        doorOpened = false; driverLeft = false; keyUsed = false; checked = false;
        hazSeenAt = Long.MIN_VALUE / 2; turnSeenAt = Long.MIN_VALUE / 2;
        lastIssues = new ArrayList<String>();
        return true;
    }

    public boolean scanActive(long now) { return armed && now - offAt >= 0 && now - offAt < SCAN_MS; }

    /**
     * Trả: null = không làm gì; danh sách KHÔNG rỗng = gửi cảnh báo; danh sách RỖNG = đã đóng hết sau cảnh báo (gửi closed:true, 1 lần).
     */
    public List<String> onBody(BodyState b, long now) {
        if (b == null || !b.valid) return null;
        if (b.ign) {
            prevIgn = Boolean.TRUE;
            armed = false; warned = false; sends = 0; lastSendAt = 0;
            doorOpened = false; driverLeft = false; keyUsed = false; checked = false; hazSeenAt = Long.MIN_VALUE / 2; turnSeenAt = Long.MIN_VALUE / 2;
            lastIssues = new ArrayList<String>();
            return null;
        }
        boolean wasOn = prevIgn != null && prevIgn.booleanValue();
        prevIgn = Boolean.FALSE;
        if (b.hazardRaw || b.hazard) hazSeenAt = now;
        else if (b.turnL != b.turnR) turnSeenAt = now;   // một bên xi nhan nháy (cả hai = hazard)
        if (wasOn) { doorOpened = b.doorFL; driverLeft = false; keyUsed = false; checked = false; hazSeenAt = (b.hazardRaw || b.hazard) ? now : Long.MIN_VALUE / 2; turnSeenAt = (!(b.hazardRaw || b.hazard) && b.turnL != b.turnR) ? now : Long.MIN_VALUE / 2; }
        else if (armed) {
            if (b.doorFL) doorOpened = true;
            else if (doorOpened && !driverLeft) { driverLeft = true; leftAt = now; }
        }
        List<String> cur = compute(b, now, wasOn);
        if (wasOn) {   // tắt máy → chỉ vào chế độ đỗ, không báo ngay (hành khách còn đang xuống xe)
            armed = true; warned = false; sends = 0; offAt = now; lastSendAt = 0;
            lastIssues = new ArrayList<String>();
            return null;
        }
        if (!armed) return null;
        if (!checkDue(now)) return null;   // chưa tới 30 s sau khi tài xế đóng cửa lái → chưa báo gì
        checked = true;
        if (cur.isEmpty()) {
            if (warned) {   // đã báo mà giờ đóng hết → báo "đã đóng hết" 1 lần
                warned = false;
                lastIssues = new ArrayList<String>();
                return new ArrayList<String>();
            }
            return null;
        }
        if (cur.equals(lastIssues) || sends >= MAX_SENDS) return null;
        boolean key = checkDue(now) && !keyUsed;   // 2.3.18: lúc tài xế vừa xuống xe → gửi ngay, bỏ khoảng cách tối thiểu
        if (!key && lastSendAt > 0 && now - lastSendAt < MIN_GAP_MS) return null;   // chống nhấp nháy: đọc lại ở lượt sau
        if (checkDue(now)) keyUsed = true;
        return send(cur, now);
    }

    /** Đã tới lúc kiểm toàn bộ (tài xế xuống xe). */
    public boolean checkDue(long now) {
        if (!armed || !driverLeft) return false;   // 2.3.34: chỉ khi thấy tài xế mở rồi đóng cửa lái
        return now >= leftAt + CHECK_AFTER_MS;
    }

    public boolean driverLeft() { return driverLeft; }

    /** Đã kiểm xong – armed và đã xử lý ≥1 lượt đọc sau khi checkDue true (dùng cho chế độ nhường cổng OBD). */
    public boolean checkDone() { return armed && checked; }

    /** Thời điểm coi như tài xế đã xuống xe. */
    public long dueAt() { return driverLeft ? leftAt : (!doorOpened ? offAt + NO_DOOR_DUE_MS : offAt + FORCE_DUE_MS); }

    /** Danh sách issue hiện tại (có gác thời gian) – dùng cho màn báo tại chỗ; KHÔNG đổi trạng thái. */
    public List<String> issuesNow(BodyState b, long now) { return compute(b, now, false); }

    private List<String> compute(BodyState b, long now, boolean justOff) {
        List<String> r = issuesOf(b);
        if (b == null || !b.valid || b.ign || !armed && !justOff) return r;
        if (justOff || !checkDue(now)) return new ArrayList<String>();   // 2.3.34: trước lúc kiểm không báo gì (cả màn tại chỗ)
        {
            if (now - hazSeenAt <= HAZARD_HOLD_MS) r.add("hazard_on");
            if (now - turnSeenAt <= HAZARD_HOLD_MS) r.add("turn_signal_on");
            if (b.trunk) r.add("trunk");   // tài xế có thể mở cốp dỡ đồ → chỉ xét ở lượt kiểm 60 s sau khi xuống xe
            if (b.mirror == BodyState.MIRROR_OPEN) r.add("mirror_open");
            if (b.aux != null && b.aux.wiper) r.add("wiper_on");
            if (b.aux != null && Boolean.FALSE.equals(b.aux.locked)) r.add("unlocked");   // chỉ khi đã giải mã bit khoá (hiện luôn null)
        }
        return r;
    }

    private List<String> send(List<String> cur, long now) {
        lastIssues = cur; warned = true; sends++; lastSendAt = now;
        return new ArrayList<String>(cur);
    }
}

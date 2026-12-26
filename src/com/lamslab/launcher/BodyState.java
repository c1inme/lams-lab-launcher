package com.lamslab.launcher;

/** Trạng thái thân xe (cửa/cốp/dây an toàn/xi nhan/phanh) đọc từ 770 BC03 + BC06. Bất biến, Java thuần. */
public final class BodyState {
    public final boolean valid;
    public final boolean doorFL, doorFR, doorRR, trunk;
    /** Byte b4 của BC03 nguyên (0x80 cốp, 0x20 FL, 0x10 FR, 0x08 phanh tay OBDb, 0x04 RR, 0x01 RL). */
    public final int rawDoors;
    /** Cửa sau trái mở: BC03 b4 &amp; 0x01 (bix39 SELTOS_DOOR_RL theo OBDb). */
    public final boolean doorRL;
    /** Phanh tay đang kéo: BC03 b4 &amp; 0x08 (bix36 SELTOS_HANDBRAKE theo OBDb, KHÔNG phải mở khoá). */
    public final boolean handbrake;
    /** Dây an toàn lái đã cài. */
    public final boolean belt;
    public final boolean turnL, turnR, brake;
    /** Dự phòng, CHƯA giải mã bit (luôn false cho tới khi có bảng bit – không đoán). */
    public final boolean passOccupied, passBelt, sunroof;
    /** Payload BC03 nguyên (hex, sau "62BC03") để dò bit sau; null nếu không có. */
    public final String raw03;
    /** Nắp capo mở – CHƯA giải mã (luôn false cho tới khi có bit; 2.1.25). */
    public final boolean hood;
    /** BC05 b4 &amp; 0xF0 == 0xF0 ở lần đọc này (đèn khẩn cấp đang sáng; nháy nên chưa phải trạng thái). */
    public final boolean hazardRaw;
    /** Đèn khẩn cấp đang bật = đã thấy hazardRaw trong 1,5 s gần nhất (latch, xem {@link HazardLatch}). */
    public final boolean hazard;
    /** Payload BC05 nguyên (hex) để dò; null nếu không có. */
    public final String raw05;
    /** Khoá điện ON: BC03 b5 &amp; 0x60 != 0 (2.1.37, 16-body-signals-decoded.md). */
    public final boolean ign;
    /** Trạng thái đèn cos / pha / demi (null = chưa giải mã / không rõ; KHÔNG đoán). 2.1.88 */
    public final Boolean headLow, headHigh, headPark;
    /** Pha A (2.1.88): chưa giải mã bit đèn. TODO pha B: đổi sang true sau khi hoàn tất decodeHeadlights. */
    public static final boolean HEADLIGHTS_DECODED = true;   // 2.3.18: 7A0 B00D b[7] (wizard 19/12) – xem ObdParse.parseLights
    /** Gương chiếu hậu (7A0 B00C b[7] là hoạt động motor, nên trạng thái = lần chuyển động cuối): 2.3.18. */
    public static final int MIRROR_UNKNOWN = 0, MIRROR_OPEN = 1, MIRROR_FOLDED = 2, MIRROR_MOVING = 3;
    public final int mirror;
    /** Cảm biến sáng / gạt mưa / phun nước (2.3.18); Aux.NONE khi chưa đọc. */
    public final Aux aux;
    /** 7A0 B003 b[9] = lux (-1 chưa biết), B007 b[7]&0x04 = gạt mưa trước, B004 b[10]&0x10 = bơm nước rửa kính. */
    public static final class Aux {
        public static final Aux NONE = new Aux(-1, false, false, false, null);
        public final int lux; public final boolean wiper, washer, known;
        /** Khoá cửa: Boolean.FALSE = chưa khoá; null = CHƯA GIẢI MÃ / không rõ (2.3.18: chưa có bit khoá chắc chắn – chạy bước dò door_lock). */
        public final Boolean locked;
        public Aux(int lux, boolean wiper, boolean washer, boolean known) { this(lux, wiper, washer, known, null); }
        public Aux(int lux, boolean wiper, boolean washer, boolean known, Boolean locked) { this.lux = lux; this.wiper = wiper; this.washer = washer; this.known = known; this.locked = locked; }
    }
    /** Đèn demi / cos / pha đang bật (false khi chưa biết – xem {@link #lightsKnown}). */
    public final boolean lightsPark, lightsLow, lightsHigh;
    /** Đã đọc được trạng thái đèn thật (ít nhất một trong demi/cos/pha khác null). */
    public final boolean lightsKnown;

    public BodyState(boolean valid, boolean doorFL, boolean doorFR, boolean doorRR, boolean trunk,
                     int rawDoors, boolean belt, boolean turnL, boolean turnR, boolean brake) {
        this(valid, doorFL, doorFR, doorRR, trunk, rawDoors, belt, turnL, turnR, brake, false, false, false, null);
    }

    public BodyState(boolean valid, boolean doorFL, boolean doorFR, boolean doorRR, boolean trunk,
                     int rawDoors, boolean belt, boolean turnL, boolean turnR, boolean brake,
                     boolean passOccupied, boolean passBelt, boolean sunroof, String raw03) {
        this(valid, doorFL, doorFR, doorRR, trunk, rawDoors, belt, turnL, turnR, brake,
                passOccupied, passBelt, sunroof, raw03, false, false, false, null);
    }

    public BodyState(boolean valid, boolean doorFL, boolean doorFR, boolean doorRR, boolean trunk,
                     int rawDoors, boolean belt, boolean turnL, boolean turnR, boolean brake,
                     boolean passOccupied, boolean passBelt, boolean sunroof, String raw03,
                     boolean hood, boolean hazardRaw, boolean hazard, String raw05) {
        this(valid, doorFL, doorFR, doorRR, trunk, rawDoors, belt, turnL, turnR, brake,
                passOccupied, passBelt, sunroof, raw03, hood, hazardRaw, hazard, raw05, false);
    }

    public BodyState(boolean valid, boolean doorFL, boolean doorFR, boolean doorRR, boolean trunk,
                     int rawDoors, boolean belt, boolean turnL, boolean turnR, boolean brake,
                     boolean passOccupied, boolean passBelt, boolean sunroof, String raw03,
                     boolean hood, boolean hazardRaw, boolean hazard, String raw05, boolean ign) {
        this(valid, doorFL, doorFR, doorRR, trunk, rawDoors, belt, turnL, turnR, brake,
                passOccupied, passBelt, sunroof, raw03, hood, hazardRaw, hazard, raw05, ign,
                decodeHeadlights(raw03, null, raw05, null));
    }

    private BodyState(boolean valid, boolean doorFL, boolean doorFR, boolean doorRR, boolean trunk,
                      int rawDoors, boolean belt, boolean turnL, boolean turnR, boolean brake,
                      boolean passOccupied, boolean passBelt, boolean sunroof, String raw03,
                      boolean hood, boolean hazardRaw, boolean hazard, String raw05, boolean ign,
                      Boolean[] hl) {
        this(valid, doorFL, doorFR, doorRR, trunk, rawDoors, belt, turnL, turnR, brake,
                passOccupied, passBelt, sunroof, raw03, hood, hazardRaw, hazard, raw05, ign,
                hl != null && hl.length > 0 ? hl[0] : null,
                hl != null && hl.length > 1 ? hl[1] : null,
                hl != null && hl.length > 2 ? hl[2] : null);
    }

    public BodyState(boolean valid, boolean doorFL, boolean doorFR, boolean doorRR, boolean trunk,
                     int rawDoors, boolean belt, boolean turnL, boolean turnR, boolean brake,
                     boolean passOccupied, boolean passBelt, boolean sunroof, String raw03,
                     boolean hood, boolean hazardRaw, boolean hazard, String raw05, boolean ign,
                     Boolean headLow, Boolean headHigh, Boolean headPark) {
        this(valid, doorFL, doorFR, doorRR, trunk, rawDoors, belt, turnL, turnR, brake,
                passOccupied, passBelt, sunroof, raw03, hood, hazardRaw, hazard, raw05, ign,
                headLow, headHigh, headPark, MIRROR_UNKNOWN, Aux.NONE);
    }

    public BodyState(boolean valid, boolean doorFL, boolean doorFR, boolean doorRR, boolean trunk,
                     int rawDoors, boolean belt, boolean turnL, boolean turnR, boolean brake,
                     boolean passOccupied, boolean passBelt, boolean sunroof, String raw03,
                     boolean hood, boolean hazardRaw, boolean hazard, String raw05, boolean ign,
                     Boolean headLow, Boolean headHigh, Boolean headPark, int mirror, Aux aux) {
        this.mirror = mirror;
        this.aux = aux == null ? Aux.NONE : aux;
        this.lightsPark = Boolean.TRUE.equals(headPark);
        this.lightsLow = Boolean.TRUE.equals(headLow);
        this.lightsHigh = Boolean.TRUE.equals(headHigh);
        this.lightsKnown = headPark != null || headLow != null || headHigh != null;
        this.ign = ign;
        this.headLow = headLow; this.headHigh = headHigh; this.headPark = headPark;
        this.hood = hood; this.hazardRaw = hazardRaw; this.hazard = hazard; this.raw05 = raw05;
        this.passOccupied = passOccupied; this.passBelt = passBelt; this.sunroof = sunroof; this.raw03 = raw03;
        this.valid = valid;
        this.doorFL = doorFL; this.doorFR = doorFR; this.doorRR = doorRR; this.trunk = trunk;
        this.rawDoors = rawDoors; this.belt = belt;
        CarProfile cp = CarProfile.get();   // 2.3.23: mask cửa sau trái / phanh tay theo hồ sơ xe (Seltos 0x01 / 0x08)
        this.doorRL = valid && (rawDoors & cp.mask("door_rl")) != 0;
        this.handbrake = valid && (rawDoors & cp.mask("handbrake")) != 0;
        this.turnL = turnL; this.turnR = turnR; this.brake = brake;
    }

    /**
     * Một chỗ giải mã đèn duy nhất: trả mảng {headLow, headHigh, headPark} từ payload BC03/BC04/BC05/BC06.
     * Pha A (2.1.88): chưa biết bit đèn của xe → luôn trả {null, null, null} (TODO pha B sau khi bác tài chạy dò).
     */
    public static Boolean[] decodeHeadlights(String bc03, String bc04, String bc05, String bc06) {
        return new Boolean[]{null, null, null};
    }

    public static BodyState invalid() { return new BodyState(false, false, false, false, false, 0, false, false, false, false); }

    /** Bit 0x01 của b4: cửa sau trái (BC03 bix39 SELTOS_DOOR_RL theo OBDb; giữ tên cũ cho tương thích). */
    public boolean unknownDoorBits() { return doorRL; }

    /** Bản sao với hazard đã latch. */
    public BodyState withHazard(boolean latched) {
        return new BodyState(valid, doorFL, doorFR, doorRR, trunk, rawDoors, belt, turnL, turnR, brake,
                passOccupied, passBelt, sunroof, raw03, hood, hazardRaw, latched, raw05, ign, headLow, headHigh, headPark, mirror, aux);
    }

    /** Bản sao với ghế phụ đã chống chập chờn và cửa sổ trời (đọc riêng 7A0 B008). 2.1.34 */
    public BodyState withExtra(boolean passOcc, boolean sun) {
        return new BodyState(valid, doorFL, doorFR, doorRR, trunk, rawDoors, belt, turnL, turnR, brake,
                passOcc, passBelt, sun, raw03, hood, hazardRaw, hazard, raw05, ign, headLow, headHigh, headPark, mirror, aux);
    }

    /** Bản sao với trạng thái đèn cos / pha / demi (2.1.88). */
    public BodyState withHeadlights(Boolean low, Boolean high, Boolean park) {
        return new BodyState(valid, doorFL, doorFR, doorRR, trunk, rawDoors, belt, turnL, turnR, brake,
                passOccupied, passBelt, sunroof, raw03, hood, hazardRaw, hazard, raw05, ign, low, high, park, mirror, aux);
    }

    /** Bản sao với cảm biến sáng / gạt mưa / nước rửa kính (2.3.18). */
    public BodyState withAux(Aux a) {
        return new BodyState(valid, doorFL, doorFR, doorRR, trunk, rawDoors, belt, turnL, turnR, brake,
                passOccupied, passBelt, sunroof, raw03, hood, hazardRaw, hazard, raw05, ign, headLow, headHigh, headPark, mirror, a);
    }

    /** Bản sao với trạng thái gương (MIRROR_*), 2.3.18. */
    public BodyState withMirror(int m) {
        return new BodyState(valid, doorFL, doorFR, doorRR, trunk, rawDoors, belt, turnL, turnR, brake,
                passOccupied, passBelt, sunroof, raw03, hood, hazardRaw, hazard, raw05, ign, headLow, headHigh, headPark, m, aux);
    }

    /**
     * Gương: 7A0 B00C b[7] (tính từ byte 0x62) là hoạt động motor (0x40 đang gập, 0x80 đang mở, 0 = nghỉ), KHÔNG phải trạng thái.
     * Nhớ lần chuyển động cuối: 0x40 → FOLDED, 0x80 → OPEN; đang chạy motor thì báo MOVING. Chưa thấy chuyển động → UNKNOWN.
     */
    public static final class MirrorLatch {
        private int last;
        public MirrorLatch(int saved) { last = saved == MIRROR_OPEN || saved == MIRROR_FOLDED ? saved : MIRROR_UNKNOWN; }
        /** @param motion byte hoạt động (âm = không đọc được → giữ nguyên). */
        public int update(int motion) {
            if (motion < 0) return last;
            CarProfile cp = CarProfile.get();   // 2.3.23: mask chuyển động gương theo hồ sơ (Seltos gập 0x40 / mở 0x80)
            boolean f = (motion & cp.valueMask("mirror_motion", "folding")) != 0, o = (motion & cp.valueMask("mirror_motion", "opening")) != 0;
            if (f && !o) { last = MIRROR_FOLDED; return MIRROR_MOVING; }
            if (o && !f) { last = MIRROR_OPEN; return MIRROR_MOVING; }
            return last;
        }
        public int last() { return last; }
        public void restore(int saved) { if (last == MIRROR_UNKNOWN && (saved == MIRROR_OPEN || saved == MIRROR_FOLDED)) last = saved; }
    }

    /** Ghế phụ có người hay chập chờn về 0 khi đang chạy (13/12) → giữ true thêm HOLD_MS sau lần thấy cuối. */
    public static final class SeatLatch {
        public static final long HOLD_MS = 30000;
        private long lastSeen = Long.MIN_VALUE / 2;
        public boolean update(boolean raw, long now) { if (raw) lastSeen = now; return now - lastSeen <= HOLD_MS; }
        public void reset() { lastSeen = Long.MIN_VALUE / 2; }
    }

    /** Giữ trạng thái hazard vì đèn nháy: true nếu đã thấy raw trong HOLD_MS gần nhất. Java thuần, có test. */
    public static final class HazardLatch {
        public static final long HOLD_MS = 1500;
        private long lastSeen = Long.MIN_VALUE / 2;
        public boolean update(boolean raw, long now) {
            if (raw) lastSeen = now;
            return now - lastSeen <= HOLD_MS;
        }
        public void reset() { lastSeen = Long.MIN_VALUE / 2; }
    }

    /** Có lỗi cần hiện hình xe: cửa/cốp/capo/cửa sổ trời mở, dây chưa cài khi chạy, hoặc hazard. */
    public boolean anyFault(boolean moving) {
        if (!valid) return false;
        return anyDoorOpen() || hood || sunroof || hazard || (moving && (!belt || (passOccupied && !passBelt) || mirror == MIRROR_FOLDED));   // 2.3.28: gương gập khi chạy
    }

    public boolean anyDoorOpen() { return valid && (doorFL || doorFR || doorRR || trunk || unknownDoorBits()); }

    /** Khoá so sánh để ghi sự kiện khi đổi (không gồm phanh). */
    public String key() {
        return valid ? Integer.toHexString(rawDoors) + "|" + belt + "|" + turnL + "|" + turnR + "|" + hazard : "-";
    }
}

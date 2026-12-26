package com.lamslab.launcher;

import java.util.ArrayList;
import java.util.List;

/**
 * Logic cảnh báo cửa / dây an toàn / xi nhan (Java thuần, không Android). Gọi update() mỗi lần có dữ liệu mới;
 * trả danh sách câu cần nói ngay (thường rỗng).
 */
public final class BodyAlerts {
    /** Bật khi đã có bảng bit ghế phụ/cửa sổ trời/capo (chưa giải mã → TẮT, không đoán bit). */
    public static final boolean EXTRA_DECODED = true;   // 2.1.34: đã giải mã ghế phụ/dây phụ/capo/cửa sổ trời
    public static final double DOOR_KMH = 5, BELT_KMH = 5, TURN_KMH = 40;
    public static final long DOOR_REPEAT_MS = 30000, BELT_HOLD_MS = 5000, BELT_REPEAT_MS = 60000, TURN_HOLD_MS = 30000;
    public static final long HAZARD_REPEAT_MS = 30000;
    public static final int DOOR_MAX = 3, BELT_MAX = 3, HAZARD_MAX = 3;

    private static final int N = 4;   // 0 lái, 1 phụ, 2 sau (RR + bit lạ), 3 cốp
    private static final String[] DOOR_MSG = {"Cửa lái đang mở", "Cửa phụ đang mở", "Cửa sau đang mở", "Cốp đang mở"};
    private final int[] doorCnt = new int[N];
    private final long[] doorLast = new long[N];

    private long beltSince = 0;
    private int beltCnt = 0;
    private long beltLast = 0;

    private boolean passDecoded = EXTRA_DECODED;
    private long passSince = 0;
    private int passCnt = 0;
    private long passLast = 0;
    private boolean sunSpoken = false, hoodSpoken = false;
    private int hazCnt = 0;
    private long hazLast = 0;

    /** Chỉ cho test: giả lập cờ đã giải mã. */
    public void setExtraDecoded(boolean on) { passDecoded = on; }

    private long turnSince = 0;
    private boolean turnSpoken = false;

    /** Chuyến mới / phiên OBD mới. */
    public void reset() {
        for (int i = 0; i < N; i++) { doorCnt[i] = 0; doorLast[i] = 0; }
        beltSince = 0; beltCnt = 0; beltLast = 0;
        turnSince = 0; turnSpoken = false;
        passSince = 0; passCnt = 0; passLast = 0; sunSpoken = false; hoodSpoken = false;
        hazCnt = 0; hazLast = 0;
    }

    public List<String> update(BodyState b, double kmh, long now) {
        List<String> out = new ArrayList<String>();
        if (b == null || !b.valid) {
            for (int i = 0; i < N; i++) doorCnt[i] = 0;
            beltSince = 0; turnSince = 0; turnSpoken = false; passSince = 0; sunSpoken = false; hoodSpoken = false; hazCnt = 0;
            return out;
        }
        double v = Double.isNaN(kmh) ? 0 : kmh;

        boolean[] open = {b.doorFL, b.doorFR, b.doorRR || b.unknownDoorBits(), b.trunk};
        for (int i = 0; i < N; i++) {
            if (!open[i]) { doorCnt[i] = 0; continue; }
            if (v < DOOR_KMH) continue;
            if (doorCnt[i] == 0 || (doorCnt[i] < DOOR_MAX && now - doorLast[i] >= DOOR_REPEAT_MS)) {
                doorCnt[i]++;
                doorLast[i] = now;
                out.add(DOOR_MSG[i]);
            }
        }

        if (b.belt || v < BELT_KMH) {
            beltSince = 0;
        } else {
            if (beltSince == 0) beltSince = now;
            if (now - beltSince >= BELT_HOLD_MS && beltCnt < BELT_MAX && (beltCnt == 0 || now - beltLast >= BELT_REPEAT_MS)) {
                beltCnt++;
                beltLast = now;
                out.add("Bạn chưa cài dây an toàn");
            }
        }

        if (passDecoded) {
            if (!b.passOccupied || b.passBelt || v < BELT_KMH) {
                passSince = 0;
            } else {
                if (passSince == 0) passSince = now;
                if (now - passSince >= BELT_HOLD_MS && passCnt < BELT_MAX && (passCnt == 0 || now - passLast >= BELT_REPEAT_MS)) {
                    passCnt++;
                    passLast = now;
                    out.add("Ghế phụ chưa cài dây an toàn");
                }
            }
            if (!b.sunroof) sunSpoken = false;
            else if (!sunSpoken && v >= DOOR_KMH) { sunSpoken = true; out.add("Cửa sổ trời đang mở"); }
            if (!b.hood) hoodSpoken = false;
            else if (!hoodSpoken && v >= DOOR_KMH) { hoodSpoken = true; out.add("Nắp capo chưa đóng chặt"); }
        }

        // Đèn khẩn cấp: chỉ khi hazard + gạt xi nhan + >= 5 km/h (KHÔNG luật theo tốc độ đơn thuần – hay bật khi mưa lớn)
        if (!b.hazard) {
            hazCnt = 0;
        } else if (v >= DOOR_KMH && (b.turnL || b.turnR)
                && (hazCnt == 0 || (hazCnt < HAZARD_MAX && now - hazLast >= HAZARD_REPEAT_MS))) {
            hazCnt++;
            hazLast = now;
            out.add("Đèn khẩn cấp đang bật");
        }

        if (!(b.turnL || b.turnR)) {
            turnSince = 0; turnSpoken = false;
        } else {
            if (turnSince == 0 || v < DOOR_KMH) turnSince = now;   // 2.3.36: dừng chờ rẽ thì đếm lại
            if (!turnSpoken && now - turnSince >= TURN_HOLD_MS && v >= TURN_KMH) {
                turnSpoken = true;
                out.add("Xi nhan vẫn đang bật");
            }
        }
        return out;
    }
}

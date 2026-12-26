package com.lamslab.launcher;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/**
 * Sinh chuỗi lệnh AT cấu hình header CAN (ATSH, ATCRA, ATFC*) cho ELM327 theo nhóm lệnh OBDb.
 * Đổi header chỉ khi khác nhóm trước; hỗ trợ fcm1 (ATFCSH/ATFCSD 300000/ATFCSM1) và tắt ATFCSM0 khi rời fcm1.
 */
public final class ObdbHeader {
    private ObdbHeader() {}

    /** Tính địa chỉ nhận mặc định = hdr + 8 (chuẩn ISO 15765 11-bit CAN, vd 7E0 -> 7E8). */
    public static String defaultRax(String hdr) {
        if (hdr == null) return "";
        String h = hdr.trim().toUpperCase(Locale.ROOT);
        if (h.isEmpty()) return "";
        try {
            long val = Long.parseLong(h, 16) + 8L;
            if (h.length() <= 3) {
                return String.format(Locale.ROOT, "%03X", val);
            }
            return String.format(Locale.ROOT, "%0" + h.length() + "X", val);
        } catch (NumberFormatException e) {
            return "";
        }
    }

    /**
     * Sinh danh sách lệnh AT cần gửi trước khi gửi {@code cmd}, dựa vào lệnh trước {@code prev}.
     * Nếu cùng (hdr, rax, fcm1) với {@code prev} ⇒ trả danh sách rỗng.
     */
    public static List<String> setup(ObdbGlossary.ObdbCommand prev, ObdbGlossary.ObdbCommand cmd) {
        if (cmd == null) return Collections.emptyList();
        String hdr = cmd.hdr;
        String rax = cmd.effectiveRax();
        boolean fcm1 = cmd.fcm1;

        String prevHdr = prev == null ? null : prev.hdr;
        String prevRax = prev == null ? null : prev.effectiveRax();
        boolean prevFcm1 = prev != null && prev.fcm1;

        return setup(prevHdr, prevRax, prevFcm1, hdr, rax, fcm1);
    }

    /** Overload theo chữ ký thiết kế setup(prevHdr, cmd) (giả định nhóm trước không fcm1). */
    public static List<String> setup(String prevHdr, ObdbGlossary.ObdbCommand cmd) {
        return setup(prevHdr, false, cmd);
    }

    /** Overload setup(prevHdr, prevFcm1, cmd). */
    public static List<String> setup(String prevHdr, boolean prevFcm1, ObdbGlossary.ObdbCommand cmd) {
        if (cmd == null) return Collections.emptyList();
        String pHdr = (prevHdr == null || prevHdr.trim().isEmpty())
                ? null : prevHdr.trim().toUpperCase(Locale.ROOT);
        String pRax = pHdr == null ? null : defaultRax(pHdr);
        return setup(pHdr, pRax, prevFcm1, cmd.hdr, cmd.effectiveRax(), cmd.fcm1);
    }

    private static List<String> setup(String prevHdr, String prevRax, boolean prevFcm1,
                                      String hdr, String rax, boolean fcm1) {
        if (hdr == null || hdr.isEmpty()) return Collections.emptyList();
        String effRax = (rax == null || rax.isEmpty()) ? defaultRax(hdr) : rax;

        boolean sameHdr = prevHdr != null && prevHdr.equalsIgnoreCase(hdr);
        boolean sameRax = prevRax != null && prevRax.equalsIgnoreCase(effRax);
        if (sameHdr && sameRax && prevFcm1 == fcm1) {
            return Collections.emptyList();
        }

        List<String> out = new ArrayList<String>(5);
        // Rời nhóm fcm1 ⇒ tắt Flow Control mode 1 trước
        if (prevFcm1 && !fcm1) {
            out.add("ATFCSM0");
        }
        if (!sameHdr) {
            out.add("ATSH " + hdr);
        }
        if (!sameRax && !effRax.isEmpty()) {
            out.add("ATCRA " + effRax);
        }
        if (fcm1 && (!prevFcm1 || !sameHdr)) {
            out.add("ATFCSH " + hdr);
            out.add("ATFCSD 300000");
            out.add("ATFCSM1");
        }
        return out;
    }

    /** Chuỗi lệnh khôi phục header chuẩn OBD-II (7DF + tự động nhận). */
    public static List<String> reset() {
        List<String> out = new ArrayList<String>(3);
        out.add("ATFCSM0");
        out.add("ATAR");
        out.add("ATSH 7DF");
        return out;
    }
}

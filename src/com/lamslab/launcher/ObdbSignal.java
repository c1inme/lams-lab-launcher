package com.lamslab.launcher;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

/**
 * Tín hiệu OBDb và giải mã nhị phân theo quy ước OBDb (Java thuần, không android.*).
 * Payload đầu vào là các byte SAU tiêu đề phản hồi dương tính ("62"+DID cho 22, "61"+LID cho 21).
 * Quy ước bit: bix đếm từ bit MSB của byte 0 payload (bix=0 là bit 7 của payload[0]).
 */
public final class ObdbSignal {
    private static final double EPS_NULL = 1e-9;
    private static final double EPS_RANGE = 1e-12;

    public static final class Fmt {
        public final int bix;
        public final int len;
        public final boolean sign;
        public final double mul;
        public final double div;
        public final double add;
        public final boolean blsb;
        public final double min;
        public final double max;
        public final double nullmin;
        public final double nullmax;
        public final Map<Long, String> map;
        public final Map<Long, String> mapDesc;

        public Fmt(int bix, int len, boolean sign, double mul, double div, double add,
                   boolean blsb, double min, double max, double nullmin, double nullmax,
                   Map<Long, String> map, Map<Long, String> mapDesc) {
            this.bix = bix;
            this.len = len;
            this.sign = sign;
            this.mul = Double.isNaN(mul) ? 1.0 : mul;
            this.div = (Double.isNaN(div) || div == 0.0) ? 1.0 : div;
            this.add = Double.isNaN(add) ? 0.0 : add;
            this.blsb = blsb;
            this.min = min;
            this.max = max;
            this.nullmin = nullmin;
            this.nullmax = nullmax;
            this.map = map == null ? Collections.<Long, String>emptyMap()
                    : Collections.unmodifiableMap(new LinkedHashMap<Long, String>(map));
            this.mapDesc = mapDesc == null ? Collections.<Long, String>emptyMap()
                    : Collections.unmodifiableMap(new LinkedHashMap<Long, String>(mapDesc));
        }

        public Fmt(int bix, int len, boolean sign, double mul, double div, double add,
                   boolean blsb, double min, double max, double nullmin, double nullmax,
                   Map<Long, String> map) {
            this(bix, len, sign, mul, div, add, blsb, min, max, nullmin, nullmax, map, null);
        }
    }

    public final String id;
    public final String name;
    public final String path;
    public final String unit;
    public final String description;
    public final String suggestedMetric;
    public final Fmt fmt;

    public ObdbSignal(String id, String name, String path, String unit,
                      String description, String suggestedMetric, Fmt fmt) {
        this.id = id;
        this.name = name;
        this.path = path;
        this.unit = unit;
        this.description = description;
        this.suggestedMetric = suggestedMetric;
        this.fmt = fmt;
    }

    public ObdbSignal(String id, String name, String path, String unit, Fmt fmt) {
        this(id, name, path, unit, null, null, fmt);
    }

    /**
     * Trích xuất giá trị số nguyên thô (đã xử lý blsb và bù 2 nếu sign=true).
     * Trả null nếu payload null/quá ngắn hoặc fmt không hợp lệ.
     */
    public Long extractRaw(byte[] payload) {
        if (payload == null || fmt == null || fmt.bix < 0 || fmt.len <= 0 || fmt.len > 63) {
            return null;
        }
        if ((long) fmt.bix + (long) fmt.len > (long) payload.length * 8L) {
            return null;
        }

        long raw = 0L;
        if (fmt.blsb && (fmt.len % 8 == 0)) {
            int numBytes = fmt.len / 8;
            if (fmt.bix % 8 == 0) {
                int startByte = fmt.bix / 8;
                for (int i = 0; i < numBytes; i++) {
                    raw |= ((long) (payload[startByte + i] & 0xFF)) << (8 * i);
                }
            } else {
                // Trích từng byte theo vị trí bit rồi ghép little-endian
                for (int b = 0; b < numBytes; b++) {
                    int byteVal = 0;
                    for (int k = 0; k < 8; k++) {
                        int bitPos = fmt.bix + b * 8 + k;
                        int bit = (payload[bitPos / 8] >>> (7 - (bitPos % 8))) & 1;
                        byteVal = (byteVal << 1) | bit;
                    }
                    raw |= ((long) byteVal) << (8 * b);
                }
            }
        } else {
            for (int i = 0; i < fmt.len; i++) {
                int bitPos = fmt.bix + i;
                int bit = (payload[bitPos / 8] >>> (7 - (bitPos % 8))) & 1;
                raw = (raw << 1) | bit;
            }
        }

        if (fmt.sign && fmt.len < 64) {
            long signBit = 1L << (fmt.len - 1);
            if ((raw & signBit) != 0L) {
                raw -= (1L << fmt.len);
            }
        }
        return Long.valueOf(raw);
    }

    /**
     * Giải mã giá trị số từ payload (sau 62+DID / 61+LID).
     * Trả Double.NaN nếu thiếu byte, trùng nullmin/nullmax, hoặc ngoài [min, max].
     */
    public double decode(byte[] payload) {
        Long rawObj = extractRaw(payload);
        if (rawObj == null) return Double.NaN;

        double val = ((double) rawObj.longValue()) * fmt.mul / fmt.div + fmt.add;
        if (Double.isNaN(val) || Double.isInfinite(val)) return Double.NaN;

        if (!Double.isNaN(fmt.nullmin) && Math.abs(val - fmt.nullmin) <= EPS_NULL) {
            return Double.NaN;
        }
        if (!Double.isNaN(fmt.nullmax) && Math.abs(val - fmt.nullmax) <= EPS_NULL) {
            return Double.NaN;
        }
        if (!Double.isNaN(fmt.min) && val < fmt.min - EPS_RANGE) {
            return Double.NaN;
        }
        if (!Double.isNaN(fmt.max) && val > fmt.max + EPS_RANGE) {
            return Double.NaN;
        }
        return val;
    }

    /**
     * Giải mã nhãn map (trả trường "value" tương ứng với raw). Trả null nếu không có map hoặc không khớp.
     */
    public String decodeLabel(byte[] payload) {
        if (fmt == null || fmt.map.isEmpty()) return null;
        Long rawObj = extractRaw(payload);
        if (rawObj == null) return null;
        return fmt.map.get(rawObj);
    }

    /** Trả mô tả chi tiết ("description") của map theo raw nếu có, ngược lại null. */
    public String decodeDescription(byte[] payload) {
        if (fmt == null || fmt.mapDesc.isEmpty()) return null;
        Long rawObj = extractRaw(payload);
        if (rawObj == null) return null;
        return fmt.mapDesc.get(rawObj);
    }

    /**
     * Tách payload (byte[]) sau phản hồi dương tính ("62"+DID / "61"+LID) từ chuỗi phản hồi ELM327 thô.
     * Trả null nếu phản hồi âm (7F), NO DATA, không khớp tiền tố, hoặc hex không hợp lệ.
     */
    public static byte[] extractPayload(String rawResp, String svc, String did) {
        if (rawResp == null || svc == null || did == null) return null;
        String norm = ObdParse.normalizeResp(rawResp);
        if (norm.isEmpty()) return null;
        String sUp = svc.trim().toUpperCase(Locale.ROOT);
        String dUp = did.trim().toUpperCase(Locale.ROOT);
        int svcInt;
        try {
            svcInt = Integer.parseInt(sUp, 16);
        } catch (NumberFormatException e) {
            return null;
        }
        String posPrefix = String.format(Locale.ROOT, "%02X", (svcInt + 0x40) & 0xFF) + dUp;
        int idx = norm.indexOf(posPrefix);
        if (idx < 0) return null;
        // Đảm bảo không phải phản hồi âm 7F đứng ngay trước
        if (idx >= 2 && norm.startsWith("7F")) return null;
        String payloadHex = norm.substring(idx + posPrefix.length());
        return hexToBytes(payloadHex);
    }

    /** Chuyển chuỗi hex thành mảng byte (bỏ qua ký tự lẻ cuối nếu độ dài lẻ). Trả null nếu có ký tự không phải hex. */
    public static byte[] hexToBytes(String hex) {
        if (hex == null) return null;
        String clean = hex.replace(" ", "").trim();
        int n = clean.length() / 2;
        byte[] out = new byte[n];
        for (int i = 0; i < n; i++) {
            int hi = Character.digit(clean.charAt(i * 2), 16);
            int lo = Character.digit(clean.charAt(i * 2 + 1), 16);
            if (hi < 0 || lo < 0) return null;
            out[i] = (byte) ((hi << 4) | lo);
        }
        return out;
    }
}

package com.lamslab.launcher;

import java.util.ArrayList;
import java.util.LinkedHashMap;

/**
 * 2.3.23: parser JSON tối giản, thuần Java (không dùng org.json – bản stub trong android.jar không chạy được trên Mac khi test).
 * object → LinkedHashMap&lt;String,Object&gt;, array → ArrayList&lt;Object&gt;, string → String, số → Double, true/false → Boolean, null → null.
 * Lỗi cú pháp → IllegalArgumentException. Giới hạn độ sâu 64 để tránh tràn ngăn xếp với dữ liệu xấu.
 */
public final class MiniJson {
    private final String s;
    private int p;

    private MiniJson(String s) { this.s = s; }

    /** Phân tích một giá trị JSON gốc (sau đó chỉ được còn khoảng trắng). */
    public static Object parse(String text) {
        if (text == null) throw new IllegalArgumentException("JSON rỗng");
        MiniJson j = new MiniJson(text);
        j.ws();
        Object v = j.value(0);
        j.ws();
        if (j.p != j.s.length()) throw j.err("còn ký tự thừa sau JSON");
        return v;
    }

    private IllegalArgumentException err(String m) { return new IllegalArgumentException("JSON sai tại vị trí " + p + ": " + m); }

    private void ws() {
        while (p < s.length()) {
            char c = s.charAt(p);
            if (c == ' ' || c == '\t' || c == '\n' || c == '\r' || c == '﻿') p++; else break;
        }
    }

    private Object value(int depth) {
        if (depth > 64) throw err("lồng quá sâu");
        if (p >= s.length()) throw err("hết dữ liệu");
        char c = s.charAt(p);
        if (c == '{') return object(depth);
        if (c == '[') return array(depth);
        if (c == '"') return string();
        if (c == 't') { lit("true"); return Boolean.TRUE; }
        if (c == 'f') { lit("false"); return Boolean.FALSE; }
        if (c == 'n') { lit("null"); return null; }
        if (c == '-' || (c >= '0' && c <= '9')) return number();
        throw err("ký tự không hợp lệ '" + c + "'");
    }

    private void lit(String w) {
        if (!s.startsWith(w, p)) throw err("mong đợi " + w);
        p += w.length();
    }

    private Object object(int depth) {
        LinkedHashMap<String, Object> m = new LinkedHashMap<String, Object>();
        p++;
        ws();
        if (p < s.length() && s.charAt(p) == '}') { p++; return m; }
        while (true) {
            ws();
            if (p >= s.length() || s.charAt(p) != '"') throw err("mong đợi khoá chuỗi");
            String k = string();
            ws();
            if (p >= s.length() || s.charAt(p) != ':') throw err("mong đợi ':'");
            p++;
            ws();
            m.put(k, value(depth + 1));
            ws();
            if (p >= s.length()) throw err("object chưa đóng");
            char c = s.charAt(p++);
            if (c == ',') continue;
            if (c == '}') return m;
            throw err("mong đợi ',' hoặc '}'");
        }
    }

    private Object array(int depth) {
        ArrayList<Object> a = new ArrayList<Object>();
        p++;
        ws();
        if (p < s.length() && s.charAt(p) == ']') { p++; return a; }
        while (true) {
            ws();
            a.add(value(depth + 1));
            ws();
            if (p >= s.length()) throw err("mảng chưa đóng");
            char c = s.charAt(p++);
            if (c == ',') continue;
            if (c == ']') return a;
            throw err("mong đợi ',' hoặc ']'");
        }
    }

    private String string() {
        StringBuilder sb = new StringBuilder();
        p++;
        while (true) {
            if (p >= s.length()) throw err("chuỗi chưa đóng");
            char c = s.charAt(p++);
            if (c == '"') return sb.toString();
            if (c < 0x20) throw err("ký tự điều khiển trong chuỗi");
            if (c != '\\') { sb.append(c); continue; }
            if (p >= s.length()) throw err("escape dở dang");
            char e = s.charAt(p++);
            switch (e) {
                case '"': sb.append('"'); break;
                case '\\': sb.append('\\'); break;
                case '/': sb.append('/'); break;
                case 'b': sb.append('\b'); break;
                case 'f': sb.append('\f'); break;
                case 'n': sb.append('\n'); break;
                case 'r': sb.append('\r'); break;
                case 't': sb.append('\t'); break;
                case 'u':
                    if (p + 4 > s.length()) throw err("\\u thiếu chữ số");
                    int cp = 0;
                    for (int i = 0; i < 4; i++) {
                        int d = Character.digit(s.charAt(p + i), 16);
                        if (d < 0) throw err("\\u sai chữ số");
                        cp = (cp << 4) | d;
                    }
                    p += 4;
                    sb.append((char) cp);
                    break;
                default: throw err("escape không hợp lệ");
            }
        }
    }

    private Double number() {
        int st = p;
        if (s.charAt(p) == '-') p++;
        if (p >= s.length()) throw err("số dở dang");
        if (s.charAt(p) == '0') p++;
        else if (s.charAt(p) >= '1' && s.charAt(p) <= '9') { while (p < s.length() && Character.isDigit(s.charAt(p)) && s.charAt(p) < 128) p++; }
        else throw err("số sai");
        if (p < s.length() && s.charAt(p) == '.') {
            p++;
            int d = p;
            while (p < s.length() && s.charAt(p) >= '0' && s.charAt(p) <= '9') p++;
            if (p == d) throw err("số thiếu chữ số sau dấu chấm");
        }
        if (p < s.length() && (s.charAt(p) == 'e' || s.charAt(p) == 'E')) {
            p++;
            if (p < s.length() && (s.charAt(p) == '+' || s.charAt(p) == '-')) p++;
            int d = p;
            while (p < s.length() && s.charAt(p) >= '0' && s.charAt(p) <= '9') p++;
            if (p == d) throw err("số thiếu mũ");
        }
        try { return Double.valueOf(s.substring(st, p)); } catch (NumberFormatException e) { throw err("số sai"); }
    }
}

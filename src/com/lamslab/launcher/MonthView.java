package com.lamslab.launcher;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.view.View;

import java.util.Calendar;

/** Lịch tháng gọn: số dương lịch + số âm lịch nhỏ, hôm nay tô màu nhấn, ngày có sự kiện có chấm. */
public class MonthView extends View {
    private final Paint num = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint lun = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint head = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint dot = new Paint(Paint.ANTI_ALIAS_FLAG);
    private int text, muted, accent, onAccent, sunday, amber;
    private java.util.Set<Integer> marked = new java.util.HashSet<Integer>();
    private java.util.Map<Integer, String> icons = new java.util.HashMap<Integer, String>();
    private final Paint emo = new Paint(Paint.ANTI_ALIAS_FLAG);
    private static final String[] WD = {"T2", "T3", "T4", "T5", "T6", "T7", "CN"};

    public MonthView(Context c) {
        super(c);
        num.setTextAlign(Paint.Align.CENTER);
        lun.setTextAlign(Paint.Align.CENTER);
        head.setTextAlign(Paint.Align.CENTER);
    }

    private float scale = 1f;
    public void setScale(float k) { scale = k; invalidate(); }

    public void setFonts(Typeface bold, Typeface semi, Typeface reg) {
        num.setTypeface(semi);
        head.setTypeface(bold);
        lun.setTypeface(reg);
        invalidate();
    }

    public void setColors(int text, int muted, int accent, int onAccent, int sunday, int amber) {
        this.text = text; this.muted = muted; this.accent = accent; this.onAccent = onAccent;
        this.sunday = sunday; this.amber = amber;
        invalidate();
    }

    /** Các ngày (dương lịch, trong tháng này) có sự kiện. */
    public void setMarked(java.util.Set<Integer> days) {
        marked = days == null ? new java.util.HashSet<Integer>() : days;
        invalidate();
    }

    /** Icon nhỏ cạnh số ngày (🎂 sinh nhật, 💍 kỷ niệm…) – từ Lịch Google (2.1.4). */
    public void setIcons(java.util.Map<Integer, String> m) {
        icons = m == null ? new java.util.HashMap<Integer, String>() : m;
        invalidate();
    }

    /** Ngày lễ Việt Nam: 0 = không, 1 = ngày lễ/kỷ niệm (chấm đỏ), 2 = nghỉ lễ chính thức (số đỏ + chấm). */
    /** Ngày lễ phổ biến tính theo thứ: Lễ Tạ ơn (Thứ Năm thứ 4 tháng 11), Ngày của Mẹ (CN thứ 2 tháng 5), Ngày của Cha (CN thứ 3 tháng 6). */
    static String floating(int d, int m, int y) {
        Calendar c = Calendar.getInstance();
        c.set(y, m - 1, d);
        int dow = c.get(Calendar.DAY_OF_WEEK), nth = (d - 1) / 7 + 1;
        if (m == 11 && dow == Calendar.THURSDAY && nth == 4) return "Lễ Tạ ơn";
        if (m == 5 && dow == Calendar.SUNDAY && nth == 2) return "Ngày của Mẹ";
        if (m == 6 && dow == Calendar.SUNDAY && nth == 3) return "Ngày của Cha";
        if (m == 10 && d == 31) return "Halloween";
        return null;
    }

    static int holiday(int d, int m, int y, int[] l) {
        if (floating(d, m, y) != null) return 1;
        String s = d + "/" + m;
        if (s.equals("1/1") || s.equals("30/4") || s.equals("1/5") || s.equals("2/9")) return 2;
        if (l[3] == 0) {
            String a = l[0] + "/" + l[1];
            if (a.equals("1/1") || a.equals("2/1") || a.equals("3/1") || a.equals("10/3")) return 2;
            if (a.equals("15/1") || a.equals("15/4") || a.equals("5/5") || a.equals("15/7") || a.equals("15/8") || a.equals("23/12")) return 1;
        }
        String[] obs = {"3/2", "14/2", "8/3", "1/6", "27/7", "20/10", "20/11", "22/12", "24/12", "25/12"};
        for (String o : obs) if (o.equals(s)) return 1;
        return 0;
    }

    @Override
    protected void onDraw(Canvas c) {
        float w = getWidth(), h = getHeight();
        Calendar now = Calendar.getInstance();
        int y = now.get(Calendar.YEAR), m = now.get(Calendar.MONTH), today = now.get(Calendar.DAY_OF_MONTH);
        Calendar first = Calendar.getInstance();
        first.set(y, m, 1);
        int lead = (first.get(Calendar.DAY_OF_WEEK) + 5) % 7;      // T2 = 0
        int days = first.getActualMaximum(Calendar.DAY_OF_MONTH);
        int rows = (lead + days + 6) / 7;
        float cw = w / 7f, headH = h * 0.11f;
        float rh = (h - headH) / rows;

        head.setTextSize(Math.min(16 * scale, headH * 0.8f));
        for (int i = 0; i < 7; i++) {
            head.setColor(i == 6 ? sunday : muted);
            c.drawText(WD[i], cw * (i + 0.5f), headH * 0.75f, head);
        }
        float ns = Math.min(22 * scale, rh * 0.52f), ls = Math.min(14 * scale, rh * 0.32f);   // chữ to hơn, ngày âm dễ đọc
        num.setTextSize(ns);
        lun.setTextSize(ls);
        for (int d = 1; d <= days; d++) {
            int idx = lead + d - 1, col = idx % 7, row = idx / 7;
            float cx = cw * (col + 0.5f), top = headH + rh * row;
            int[] l = Lunar.fromSolar(d, m + 1, y);
            boolean isToday = d == today;
            if (isToday) {
                dot.setColor(accent);
                float r = Math.min(cw, rh) * 0.47f;
                c.drawRoundRect(cx - r, top + rh / 2 - r, cx + r, top + rh / 2 + r, r * 0.55f, r * 0.55f, dot);
            }
            int hol = holiday(d, m + 1, y, l);
            num.setColor(isToday ? onAccent : col == 6 || hol == 2 ? sunday : text);
            if (hol > 0) {   // chấm đỏ ngày lễ, góc trái trên số ngày
                dot.setColor(isToday ? onAccent : sunday);
                c.drawCircle(cx - ns * 0.78f, top + rh / 2 - ns * 0.55f, 3.2f, dot);
            }
            float base = top + rh / 2 + ns * 0.12f;
            c.drawText(String.valueOf(d), cx, base, num);
            boolean firstLunar = l[0] == 1, full = l[0] == 15;
            lun.setColor(isToday ? onAccent : firstLunar || full ? amber : muted);
            c.drawText(firstLunar ? "1/" + l[1] : String.valueOf(l[0]), cx, base + ls + 2, lun);
            String ic = icons.get(d);
            if (ic != null) {
                emo.setTextSize(Math.max(10, ns * 0.72f));
                emo.setTextAlign(Paint.Align.CENTER);
                c.drawText(ic, cx + ns * 0.95f, top + rh / 2 - ns * 0.2f, emo);
            } else if (marked.contains(d) && !isToday) {
                dot.setColor(amber);
                c.drawCircle(cx + ns * 0.75f, top + rh / 2 - ns * 0.55f, 3, dot);
            }
        }
    }
}

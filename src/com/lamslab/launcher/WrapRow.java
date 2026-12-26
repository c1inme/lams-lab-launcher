package com.lamslab.launcher;

import android.content.Context;
import android.view.View;
import android.view.ViewGroup;

/** Hàng chip tự xuống dòng (không tràn ngang) – dùng ở widget dưới Chế độ Lái. */
public class WrapRow extends ViewGroup {
    private final int hGap, vGap;

    public WrapRow(Context c, int hGap, int vGap) {
        super(c);
        this.hGap = hGap;
        this.vGap = vGap;
    }

    @Override
    protected void onMeasure(int wSpec, int hSpec) {
        int maxW = MeasureSpec.getSize(wSpec);
        if (MeasureSpec.getMode(wSpec) == MeasureSpec.UNSPECIFIED) maxW = Integer.MAX_VALUE;
        int inner = maxW - getPaddingLeft() - getPaddingRight();
        int x = 0, lineH = 0, totalH = 0, usedW = 0;
        boolean any = false;
        for (int i = 0; i < getChildCount(); i++) {
            View c = getChildAt(i);
            if (c.getVisibility() == GONE) continue;
            c.measure(MeasureSpec.makeMeasureSpec(Math.max(0, inner), MeasureSpec.AT_MOST), MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED));
            int cw = c.getMeasuredWidth(), ch = c.getMeasuredHeight();
            if (x > 0 && x + cw > inner) {
                totalH += lineH + vGap;
                x = 0; lineH = 0;
            }
            x += cw + hGap;
            usedW = Math.max(usedW, x - hGap);
            lineH = Math.max(lineH, ch);
            any = true;
        }
        if (any) totalH += lineH;
        int w = MeasureSpec.getMode(wSpec) == MeasureSpec.EXACTLY ? MeasureSpec.getSize(wSpec)
                : Math.min(maxW, usedW + getPaddingLeft() + getPaddingRight());
        setMeasuredDimension(w, resolveSize(totalH + getPaddingTop() + getPaddingBottom(), hSpec));
    }

    @Override
    protected void onLayout(boolean changed, int l, int t, int r, int b) {
        int inner = r - l - getPaddingLeft() - getPaddingRight();
        int x = 0, y = getPaddingTop(), lineH = 0;
        for (int i = 0; i < getChildCount(); i++) {
            View c = getChildAt(i);
            if (c.getVisibility() == GONE) continue;
            int cw = c.getMeasuredWidth(), ch = c.getMeasuredHeight();
            if (x > 0 && x + cw > inner) {
                y += lineH + vGap;
                x = 0; lineH = 0;
            }
            c.layout(getPaddingLeft() + x, y, getPaddingLeft() + x + cw, y + ch);
            x += cw + hGap;
            lineH = Math.max(lineH, ch);
        }
    }
}

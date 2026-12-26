package com.lamslab.launcher;

import android.content.Context;
import android.widget.LinearLayout;

/** Cột dọc tự thu nhỏ (giữ tỉ lệ) khi nội dung cao hơn chỗ trống, để không bị cắt. */
public class FitColumn extends LinearLayout {
    public FitColumn(Context c) { super(c); setOrientation(VERTICAL); }

    @Override
    protected void onMeasure(int widthSpec, int heightSpec) {
        int avail = MeasureSpec.getMode(heightSpec) == MeasureSpec.UNSPECIFIED ? 0 : MeasureSpec.getSize(heightSpec);
        super.onMeasure(widthSpec, MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED));
        int need = getMeasuredHeight();
        float s = (avail > 0 && need > avail) ? avail / (float) need : 1f;
        setPivotX(0);
        setPivotY(need / 2f);
        setScaleX(s);
        setScaleY(s);
    }
}

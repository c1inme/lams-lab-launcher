package com.lamslab.launcher;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Rect;
import android.graphics.RectF;
import android.os.Handler;
import android.os.Looper;
import android.view.MotionEvent;
import android.view.View;

import java.io.File;
import java.util.ArrayList;
import java.util.List;

/**
 * Khung ảnh gia đình: ảnh hiện trọn (không cắt mặt), hai bên lấp bằng chính ảnh đó làm mờ, chuyển ảnh mờ dần.
 * Nguồn ảnh là danh sách đường dẫn file (USB / bộ nhớ máy) hoặc "res:<id>" (ảnh mặc định trong app).
 * Ảnh được giải mã ở luồng nền để không giật khi đọc ảnh lớn từ USB.
 */
public class PhotoFrameView extends View {
    interface Listener {
        void onTap();
        void onLongPress();
        void onPhotoRect(float left, float right, boolean wide);
    }

    private static final float WIDE_ASPECT_THRESHOLD = 2.2f;

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final Paint dim = new Paint();
    private final Paint txt = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Rect srcRect = new Rect();
    private final RectF rf = new RectF();
    private final Path clip = new Path();
    private final Handler h = new Handler(Looper.getMainLooper());
    private List<String> items = new ArrayList<String>();
    private int index, loadSeq;
    private Bitmap cur, curBlur, prev, prevBlur;
    private long fadeStart;
    private int intervalMs = 8000;
    private float radius = HomeActivity.CARD_R;
    private boolean full, showDots = true;
    private Listener listener;
    private String emptyText = "Thêm ảnh gia đình", emptySub = "";
    private float downX, downY;
    private boolean longFired;
    private float lastRectLeft = -1f, lastRectRight = -1f;
    private boolean lastRectWide = false;
    private Bitmap lastRectBmp = null;

    public PhotoFrameView(Context c) {
        super(c);
        dim.setColor(0x66000000);
        txt.setColor(0xFFFFFFFF);
        txt.setTextAlign(Paint.Align.CENTER);
        setClickable(true);
    }

    void setListener(Listener l) { listener = l; }
    void setFullscreen(boolean f) { full = f; radius = f ? 0 : HomeActivity.CARD_R; }
    void setShowDots(boolean b) { showDots = b; }
    void setInterval(int sec) { intervalMs = Math.max(3, sec) * 1000; }
    void setEmptyText(String t, String sub) { emptyText = t; emptySub = sub; invalidate(); }
    int count() { return items.size(); }
    int index() { return index; }
    String currentItem() { return items.isEmpty() ? null : items.get(index); }
    List<String> items() { return items; }

    void setItems(List<String> list, int startIndex) {
        items = list == null ? new ArrayList<String>() : list;
        index = items.isEmpty() ? 0 : Math.max(0, startIndex) % items.size();
        prev = prevBlur = null;
        load(false);
    }

    void next(int dir) {
        if (items.size() < 2) return;
        index = (index + dir + items.size()) % items.size();
        load(true);
    }

    private void load(final boolean fade) {
        h.removeCallbacks(advance);
        if (items.isEmpty()) { cur = curBlur = null; invalidate(); return; }
        final String item = items.get(index);
        final int seq = ++loadSeq;
        final int max = full ? 1600 : 900;
        final Context ctx = getContext().getApplicationContext();
        new Thread(new Runnable() {
            public void run() {
                final Bitmap b = decode(ctx, item, max);
                final Bitmap blur = b == null ? null
                        : Bitmap.createScaledBitmap(b, Math.max(1, b.getWidth() / 24), Math.max(1, b.getHeight() / 24), true);
                h.post(new Runnable() {
                    public void run() {
                        if (seq != loadSeq) return;
                        if (b == null) {                         // ảnh hỏng / USB vừa rút: sang ảnh khác
                            if (items.size() > 1) h.postDelayed(advance, 1500);
                            return;
                        }
                        if (fade && cur != null) { prev = cur; prevBlur = curBlur; fadeStart = System.currentTimeMillis(); }
                        else { prev = prevBlur = null; }
                        cur = b;
                        curBlur = blur;
                        notifyPhotoRect(true);
                        invalidate();
                        if (isAttachedToWindow() && items.size() > 1) h.postDelayed(advance, intervalMs);
                    }
                });
            }
        }).start();
    }

    private final Runnable advance = new Runnable() { public void run() { next(1); } };

    /** Giải mã ảnh (thu nhỏ về tối đa `max` px). Hỗ trợ đường dẫn file và "res:<id>". */
    static Bitmap decode(Context c, String item, int max) {
        try {
            BitmapFactory.Options o = new BitmapFactory.Options();
            o.inJustDecodeBounds = true;
            boolean res = item.startsWith("res:");
            int id = res ? Integer.parseInt(item.substring(4)) : 0;
            if (res) BitmapFactory.decodeResource(c.getResources(), id, o);
            else BitmapFactory.decodeFile(item, o);
            if (o.outWidth <= 0) return null;
            int s = 1;
            while (Math.max(o.outWidth, o.outHeight) / (s * 2) >= max) s *= 2;
            BitmapFactory.Options o2 = new BitmapFactory.Options();
            o2.inSampleSize = s;
            return res ? BitmapFactory.decodeResource(c.getResources(), id, o2) : BitmapFactory.decodeFile(item, o2);
        } catch (Throwable t) {
            return null;
        }
    }

    static Bitmap decode(File f, int max) { return decode(null, f.getAbsolutePath(), max); }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        notifyPhotoRect(true);
    }

    private boolean isWideFullscreen(Bitmap b) {
        return full && b != null && b.getHeight() > 0 && (b.getWidth() / (float) b.getHeight()) >= WIDE_ASPECT_THRESHOLD;
    }

    private void notifyPhotoRect(boolean force) {
        if (listener == null || cur == null) return;
        int w = getWidth(), hh = getHeight();
        if (w <= 0 || hh <= 0) return;
        boolean wide = isWideFullscreen(cur);
        float left, right;
        if (wide) {
            left = 0f;
            right = w;
        } else {
            float s = Math.min(w / (float) cur.getWidth(), hh / (float) cur.getHeight());
            if (!full) s *= 0.94f;
            float pw = cur.getWidth() * s;
            left = (w - pw) * 0.5f;
            right = (w + pw) * 0.5f;
        }
        if (force || cur != lastRectBmp || wide != lastRectWide
                || Math.abs(left - lastRectLeft) > 0.5f || Math.abs(right - lastRectRight) > 0.5f) {
            lastRectBmp = cur;
            lastRectWide = wide;
            lastRectLeft = left;
            lastRectRight = right;
            listener.onPhotoRect(left, right, wide);
        }
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        h.removeCallbacks(advance);
        if (items.size() > 1 && cur != null) h.postDelayed(advance, intervalMs);
    }

    @Override
    protected void onDetachedFromWindow() {
        h.removeCallbacks(advance);
        h.removeCallbacks(longPress);
        loadSeq++;
        super.onDetachedFromWindow();
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                downX = e.getX(); downY = e.getY(); longFired = false;
                h.postDelayed(longPress, 650);
                return true;
            case MotionEvent.ACTION_MOVE:
                if (Math.abs(e.getX() - downX) > 30 || Math.abs(e.getY() - downY) > 30) h.removeCallbacks(longPress);
                return true;
            case MotionEvent.ACTION_UP:
                h.removeCallbacks(longPress);
                if (longFired) return true;
                float dx = e.getX() - downX;
                if (Math.abs(dx) > 80 && Math.abs(dx) > Math.abs(e.getY() - downY)) { next(dx < 0 ? 1 : -1); return true; }
                if (listener != null) listener.onTap();
                return true;
            case MotionEvent.ACTION_CANCEL:
                h.removeCallbacks(longPress);
                return true;
        }
        return true;
    }

    private final Runnable longPress = new Runnable() {
        public void run() { longFired = true; if (listener != null) listener.onLongPress(); }
    };

    @Override
    protected void onDraw(Canvas c) {
        int w = getWidth(), hh = getHeight();
        rf.set(0, 0, w, hh);
        c.save();
        if (radius > 0) {
            clip.reset();
            clip.addRoundRect(rf, radius, radius, Path.Direction.CW);
            c.clipPath(clip);
        }
        c.drawColor(full ? 0xFF000000 : 0xFF151A22);
        if (cur == null) {
            if (items.isEmpty()) {
                txt.setTextSize(Math.min(26, hh * 0.13f));
                txt.setAlpha(230);
                c.drawText(emptyText, w / 2f, hh / 2f, txt);
                txt.setTextSize(Math.min(17, hh * 0.09f));
                txt.setAlpha(150);
                c.drawText(emptySub, w / 2f, hh / 2f + Math.min(34, hh * 0.17f), txt);
            }
            c.restore();
            return;
        }
        long now = System.currentTimeMillis();
        float fade = prev == null ? 1f : Math.min(1f, (now - fadeStart) / 900f);
        if (prev != null && fade < 1f) drawPhoto(c, prev, prevBlur, 255);
        else prev = prevBlur = null;
        drawPhoto(c, cur, curBlur, (int) (255 * fade));
        if (showDots && items.size() > 1) {
            int n = Math.min(items.size(), 12);
            float gap = full ? 22 : 14, r = full ? 5 : 3.5f;
            float sx = w / 2f - (n - 1) * gap / 2, y = hh - (full ? 28 : 14);
            for (int i = 0; i < n; i++) {
                paint.setColor(i == index % n ? 0xFFFFFFFF : 0x66FFFFFF);
                c.drawCircle(sx + i * gap, y, r, paint);
            }
        }
        c.restore();
        if (prev != null) postInvalidateOnAnimation();
    }

    private void drawPhoto(Canvas c, Bitmap b, Bitmap blur, int alpha) {
        int w = getWidth(), hh = getHeight();
        paint.setAlpha(alpha);
        if (isWideFullscreen(b)) {
            int bw0 = b.getWidth(), bh0 = b.getHeight();
            float scale = Math.max(w / (float) bw0, hh / (float) bh0);
            float srcW = w / scale;
            float srcH = hh / scale;
            int sl = Math.round((bw0 - srcW) * 0.5f);
            int st = Math.round((bh0 - srcH) * 0.5f);
            int sr = Math.min(bw0, Math.round(sl + srcW));
            int sb = Math.min(bh0, Math.round(st + srcH));
            srcRect.set(Math.max(0, sl), Math.max(0, st), Math.max(1, sr), Math.max(1, sb));
            rf.set(0, 0, w, hh);
            c.drawBitmap(b, srcRect, rf, paint);
            return;
        }
        float bs = Math.max(w / (float) blur.getWidth(), hh / (float) blur.getHeight());
        float bw = blur.getWidth() * bs, bh = blur.getHeight() * bs;
        rf.set((w - bw) / 2, (hh - bh) / 2, (w + bw) / 2, (hh + bh) / 2);
        c.drawBitmap(blur, null, rf, paint);
        dim.setAlpha(alpha * 100 / 255);
        c.drawRect(0, 0, w, hh, dim);
        float s = Math.min(w / (float) b.getWidth(), hh / (float) b.getHeight());
        if (!full) s *= 0.94f;
        float pw = b.getWidth() * s, ph = b.getHeight() * s;
        rf.set((w - pw) / 2, (hh - ph) / 2, (w + pw) / 2, (hh + ph) / 2);
        if (!full) {
            c.save();
            clip.reset();
            clip.addRoundRect(rf, 10, 10, Path.Direction.CW);
            c.clipPath(clip);
            c.drawBitmap(b, null, rf, paint);
            c.restore();
        } else {
            c.drawBitmap(b, null, rf, paint);
        }
    }
}

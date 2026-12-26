package com.lamslab.launcher;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Rect;
import android.graphics.RectF;
import android.view.MotionEvent;
import android.view.View;

import java.util.Random;

/** Trò ghép ảnh trượt ô (3×3 hoặc 4×4) bằng ảnh gia đình. */
public class PuzzleView extends View {
    interface Listener { void onMove(int moves, boolean solved); }

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final Paint slot = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint num = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Rect src = new Rect();
    private final RectF dst = new RectF();
    private final Path clip = new Path();
    private Bitmap img;
    private int n = 3, moves;
    private int[] tiles = new int[9];
    private boolean solved, showNumbers;
    private Listener listener;
    private final Random rnd = new Random();

    public PuzzleView(Context c) {
        super(c);
        num.setColor(0xFFFFFFFF);
        num.setTextAlign(Paint.Align.CENTER);
        num.setFakeBoldText(true);
    }

    void setListener(Listener l) { listener = l; }
    void setSlotColor(int c) { slot.setColor(c); invalidate(); }
    void setShowNumbers(boolean b) { showNumbers = b; invalidate(); }
    boolean isShowNumbers() { return showNumbers; }
    int size() { return n; }

    /** Cắt vuông từ ảnh, lệch lên trên để giữ khuôn mặt. */
    void setImage(Bitmap photo) {
        if (photo == null) return;
        int side = Math.min(photo.getWidth(), photo.getHeight());
        int x = (photo.getWidth() - side) / 2;
        int y = (int) ((photo.getHeight() - side) * 0.28f);
        Bitmap sq = Bitmap.createBitmap(photo, x, y, side, side);
        img = side > 900 ? Bitmap.createScaledBitmap(sq, 900, 900, true) : sq;
        invalidate();
    }

    Bitmap image() { return img; }

    void newGame(int size) {
        n = size;
        tiles = new int[n * n];
        for (int i = 0; i < tiles.length; i++) tiles[i] = i;
        int blank = tiles.length - 1, prev = -1;
        // xáo bằng các nước đi hợp lệ nên luôn giải được
        for (int k = 0; k < 120 * n; k++) {
            int r = blank / n, c = blank % n;
            int[] cand = new int[4];
            int cnt = 0;
            if (r > 0) cand[cnt++] = blank - n;
            if (r < n - 1) cand[cnt++] = blank + n;
            if (c > 0) cand[cnt++] = blank - 1;
            if (c < n - 1) cand[cnt++] = blank + 1;
            int next;
            do { next = cand[rnd.nextInt(cnt)]; } while (next == prev && cnt > 1);
            tiles[blank] = tiles[next];
            tiles[next] = n * n - 1;
            prev = blank;
            blank = next;
        }
        if (isSolved()) { newGame(size); return; }
        moves = 0;
        solved = false;
        if (listener != null) listener.onMove(0, false);
        invalidate();
    }

    private boolean isSolved() {
        for (int i = 0; i < tiles.length; i++) if (tiles[i] != i) return false;
        return true;
    }

    private int blankIndex() {
        for (int i = 0; i < tiles.length; i++) if (tiles[i] == n * n - 1) return i;
        return -1;
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        if (e.getActionMasked() == MotionEvent.ACTION_DOWN) return true;
        if (e.getActionMasked() != MotionEvent.ACTION_UP || solved || img == null) return true;
        float s = Math.min(getWidth(), getHeight());
        float ox = (getWidth() - s) / 2f, oy = (getHeight() - s) / 2f;
        int c = (int) ((e.getX() - ox) / (s / n)), r = (int) ((e.getY() - oy) / (s / n));
        if (r < 0 || c < 0 || r >= n || c >= n) return true;
        int b = blankIndex(), br = b / n, bc = b % n;
        if (r == br && c != bc) {            // trượt cả hàng
            int step = c > bc ? 1 : -1;
            for (int x = bc; x != c; x += step) tiles[br * n + x] = tiles[br * n + x + step];
            tiles[br * n + c] = n * n - 1;
        } else if (c == bc && r != br) {     // trượt cả cột
            int step = r > br ? 1 : -1;
            for (int y = br; y != r; y += step) tiles[y * n + bc] = tiles[(y + step) * n + bc];
            tiles[r * n + bc] = n * n - 1;
        } else {
            return true;
        }
        moves++;
        solved = isSolved();
        if (listener != null) listener.onMove(moves, solved);
        invalidate();
        return true;
    }

    @Override
    protected void onDraw(Canvas canvas) {
        if (img == null) return;
        float s = Math.min(getWidth(), getHeight());
        float ox = (getWidth() - s) / 2f, oy = (getHeight() - s) / 2f;
        if (solved) {
            dst.set(ox, oy, ox + s, oy + s);
            clip.reset();
            clip.addRoundRect(dst, 24, 24, Path.Direction.CW);
            canvas.save();
            canvas.clipPath(clip);
            canvas.drawBitmap(img, null, dst, paint);
            canvas.restore();
            return;
        }
        float cell = s / n, gap = 5;
        int iw = img.getWidth() / n;
        num.setTextSize(cell * 0.22f);
        for (int i = 0; i < tiles.length; i++) {
            float x = ox + (i % n) * cell, y = oy + (i / n) * cell;
            dst.set(x + gap, y + gap, x + cell - gap, y + cell - gap);
            int v = tiles[i];
            if (v == n * n - 1) {
                canvas.drawRoundRect(dst, 14, 14, slot);
                continue;
            }
            src.set((v % n) * iw, (v / n) * iw, (v % n + 1) * iw, (v / n + 1) * iw);
            clip.reset();
            clip.addRoundRect(dst, 14, 14, Path.Direction.CW);
            canvas.save();
            canvas.clipPath(clip);
            canvas.drawBitmap(img, src, dst, paint);
            canvas.restore();
            if (showNumbers) {
                num.setShadowLayer(6, 0, 1, 0xCC000000);
                canvas.drawText(String.valueOf(v + 1), dst.left + cell * 0.18f, dst.top + cell * 0.26f, num);
            }
        }
    }
}

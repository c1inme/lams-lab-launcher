package com.lamslab.launcher;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.view.MotionEvent;
import android.view.View;

import java.util.ArrayList;
import java.util.Random;

/** Cờ caro bàn chữ nhật (tự theo kích thước màn hình), 5 quân liên tiếp là thắng. Chơi với máy (Dễ / Khó) hoặc 2 người. */
public class CaroView extends View {
    interface Listener { void onState(); }

    static final int EMPTY = 0, X = 1, O = 2;
    private int R = 13, C = 15;
    private static final int[][] DIRS = {{1, 0}, {0, 1}, {1, 1}, {1, -1}};
    // điểm tấn công / phòng thủ theo số quân trong cửa sổ 5 ô
    private static final double[] ATK = {1, 20, 300, 8000, 1e7};
    private static final double[] DEF = {0, 2, 40, 3000, 5e6};

    private int[] board = new int[R * C];
    private final ArrayList<Integer> history = new ArrayList<Integer>();
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF rf = new RectF();
    private final Random rnd = new Random();
    private int turn = X, winner, firstPlayer = X;
    private int[] winLine;          // {ô đầu, ô cuối}
    private boolean vsAi = true, hard = true, thinking;
    private int aiSide = O;
    private Listener listener;
    private int boardBg = 0xFFF8F1E1, lineColor = 0x33000000, xColor = 0xFFE5484D, oColor = 0xFF2563EB, hiColor = 0x40F5A524;

    public CaroView(Context c) { super(c); }

    /** Đặt số hàng × cột (gọi trước newGame). */
    void setSize(int rows, int cols) {
        R = Math.max(9, rows); C = Math.max(9, cols);
        board = new int[R * C];
        history.clear();
    }
    int rows() { return R; }
    int cols() { return C; }

    void setListener(Listener l) { listener = l; }
    void setColors(int bg, int line, int x, int o) { boardBg = bg; lineColor = line; xColor = x; oColor = o; invalidate(); }

    boolean vsAi() { return vsAi; }
    boolean hard() { return hard; }
    int turn() { return turn; }
    int winner() { return winner; }
    boolean thinking() { return thinking; }
    int aiSide() { return aiSide; }
    int moves() { return history.size(); }

    /** Ván mới; người đi trước đổi lượt mỗi ván. */
    void newGame(boolean ai, boolean hardMode, boolean alternateFirst) {
        removeCallbacks(aiMove);
        vsAi = ai;
        hard = hardMode;
        if (alternateFirst) firstPlayer = firstPlayer == X ? O : X;
        for (int i = 0; i < board.length; i++) board[i] = EMPTY;
        history.clear();
        winner = 0;
        winLine = null;
        thinking = false;
        turn = firstPlayer;
        aiSide = O;                      // người luôn cầm X (đỏ), máy cầm O (xanh)
        if (vsAi && turn == aiSide) scheduleAi();
        changed();
    }

    void undo() {
        if (thinking || history.isEmpty()) return;
        int n = vsAi ? 2 : 1;
        if (vsAi && winner == aiSide) n = 2;
        else if (vsAi && winner != 0) n = 1;     // người vừa thắng: chỉ lùi nước của người
        for (int i = 0; i < n && !history.isEmpty(); i++) {
            int idx = history.remove(history.size() - 1);
            turn = board[idx];
            board[idx] = EMPTY;
        }
        winner = 0;
        winLine = null;
        if (vsAi && turn == aiSide) scheduleAi();
        changed();
    }

    private void changed() {
        invalidate();
        if (listener != null) listener.onState();
    }

    private void place(int idx) {
        board[idx] = turn;
        history.add(idx);
        if (checkWin(idx)) winner = turn;
        else if (history.size() == R * C) winner = 3;   // hoà
        else turn = turn == X ? O : X;
        changed();
        if (winner == 0 && vsAi && turn == aiSide) scheduleAi();
    }

    private void scheduleAi() {
        thinking = true;
        postDelayed(aiMove, 450);
    }

    private final Runnable aiMove = new Runnable() {
        public void run() {
            thinking = false;
            if (winner != 0) return;
            place(bestMove(aiSide));
        }
    };

    @Override
    protected void onDetachedFromWindow() {
        removeCallbacks(aiMove);
        super.onDetachedFromWindow();
    }

    // ───────── AI: chấm điểm mỗi ô trống theo các cửa sổ 5 ô (tấn công + chặn)

    private int bestMove(int me) {
        if (history.isEmpty()) return (R / 2) * C + C / 2;
        int opp = me == X ? O : X;
        double[] score = new double[R * C];
        ArrayList<Integer> cand = new ArrayList<Integer>();
        for (int i = 0; i < board.length; i++) {
            if (board[i] != EMPTY || !near(i)) continue;
            double a = evalCell(i, me, ATK), d = evalCell(i, opp, DEF);
            if (!hard) {
                // dễ: phòng thủ lơ là hơn với thế 3, cộng nhiễu
                if (d < 5e6) d *= 0.45;
                a = a * (0.7 + rnd.nextDouble() * 0.6);
            }
            score[i] = a + d + rnd.nextDouble();      // nhiễu nhỏ để ván không lặp lại y hệt
            cand.add(i);
        }
        if (cand.isEmpty()) {
            for (int i = 0; i < board.length; i++) if (board[i] == EMPTY) return i;
        }
        int best = cand.get(0);
        for (int i : cand) if (score[i] > score[best]) best = i;
        if (!hard && score[best] < 5e6 && rnd.nextDouble() < 0.3) {
            // dễ: thỉnh thoảng chọn nước tốt thứ 2–3
            int second = -1, third = -1;
            for (int i : cand) {
                if (i == best) continue;
                if (second < 0 || score[i] > score[second]) { third = second; second = i; }
                else if (third < 0 || score[i] > score[third]) third = i;
            }
            if (third >= 0 && rnd.nextBoolean()) return third;
            if (second >= 0) return second;
        }
        return best;
    }

    private boolean near(int idx) {
        int r = idx / C, c = idx % C;
        for (int dr = -2; dr <= 2; dr++)
            for (int dc = -2; dc <= 2; dc++) {
                int rr = r + dr, cc = c + dc;
                if (rr >= 0 && cc >= 0 && rr < R && cc < C && board[rr * C + cc] != EMPTY) return true;
            }
        return false;
    }

    /** Tổng điểm các cửa sổ 5 ô đi qua ô idx mà chỉ chứa quân của `side`. */
    private double evalCell(int idx, int side, double[] table) {
        int r = idx / C, c = idx % C;
        double total = 0;
        for (int[] d : DIRS) {
            for (int start = -4; start <= 0; start++) {
                int cnt = 0;
                boolean ok = true;
                for (int k = 0; k < 5; k++) {
                    int rr = r + (start + k) * d[1], cc = c + (start + k) * d[0];
                    if (rr < 0 || cc < 0 || rr >= R || cc >= C) { ok = false; break; }
                    int v = board[rr * C + cc];
                    if (rr * C + cc == idx) continue;
                    if (v == side) cnt++;
                    else if (v != EMPTY) { ok = false; break; }
                }
                if (ok) total += table[cnt];
            }
        }
        return total;
    }

    private boolean checkWin(int idx) {
        int r = idx / C, c = idx % C, me = board[idx];
        for (int[] d : DIRS) {
            int a = 0, b = 0;
            while (inside(r + (a + 1) * d[1], c + (a + 1) * d[0]) && board[(r + (a + 1) * d[1]) * C + c + (a + 1) * d[0]] == me) a++;
            while (inside(r - (b + 1) * d[1], c - (b + 1) * d[0]) && board[(r - (b + 1) * d[1]) * C + c - (b + 1) * d[0]] == me) b++;
            if (a + b + 1 >= 5) {
                winLine = new int[]{(r + a * d[1]) * C + c + a * d[0], (r - b * d[1]) * C + c - b * d[0]};
                return true;
            }
        }
        return false;
    }

    private boolean inside(int r, int c) { return r >= 0 && c >= 0 && r < R && c < C; }

    // ───────── chạm & vẽ

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        if (e.getActionMasked() == MotionEvent.ACTION_DOWN) return true;
        if (e.getActionMasked() != MotionEvent.ACTION_UP || winner != 0 || thinking) return true;
        if (vsAi && turn == aiSide) return true;
        float cell = Math.min(getWidth() / (float) C, getHeight() / (float) R);
        float ox = (getWidth() - cell * C) / 2f, oy = (getHeight() - cell * R) / 2f;
        int c = (int) ((e.getX() - ox) / cell), r = (int) ((e.getY() - oy) / cell);
        if (!inside(r, c) || board[r * C + c] != EMPTY) return true;
        place(r * C + c);
        return true;
    }

    @Override
    protected void onDraw(Canvas canvas) {
        float cell = Math.min(getWidth() / (float) C, getHeight() / (float) R);
        float bw = cell * C, bh = cell * R;
        float ox = (getWidth() - bw) / 2f, oy = (getHeight() - bh) / 2f;
        p.setStyle(Paint.Style.FILL);
        p.setColor(boardBg);
        rf.set(ox, oy, ox + bw, oy + bh);
        canvas.drawRoundRect(rf, 20, 20, p);
        p.setColor(lineColor);
        p.setStrokeWidth(1.5f);
        for (int i = 1; i < C; i++) canvas.drawLine(ox + i * cell, oy + 6, ox + i * cell, oy + bh - 6, p);
        for (int i = 1; i < R; i++) canvas.drawLine(ox + 6, oy + i * cell, ox + bw - 6, oy + i * cell, p);
        if (!history.isEmpty()) {
            int last = history.get(history.size() - 1);
            p.setColor(hiColor);
            rf.set(ox + (last % C) * cell + 2, oy + (last / C) * cell + 2, ox + (last % C + 1) * cell - 2, oy + (last / C + 1) * cell - 2);
            canvas.drawRoundRect(rf, 6, 6, p);
        }
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeCap(Paint.Cap.ROUND);
        p.setStrokeWidth(Math.max(3, cell * 0.11f));
        float pad = cell * 0.24f;
        for (int i = 0; i < board.length; i++) {
            if (board[i] == EMPTY) continue;
            float x = ox + (i % C) * cell, y = oy + (i / C) * cell;
            if (board[i] == X) {
                p.setColor(xColor);
                canvas.drawLine(x + pad, y + pad, x + cell - pad, y + cell - pad, p);
                canvas.drawLine(x + cell - pad, y + pad, x + pad, y + cell - pad, p);
            } else {
                p.setColor(oColor);
                canvas.drawCircle(x + cell / 2, y + cell / 2, cell / 2 - pad, p);
            }
        }
        if (winLine != null) {
            p.setColor(winner == X ? xColor : oColor);
            p.setAlpha(170);
            p.setStrokeWidth(Math.max(5, cell * 0.18f));
            float x1 = ox + (winLine[0] % C + 0.5f) * cell, y1 = oy + (winLine[0] / C + 0.5f) * cell;
            float x2 = ox + (winLine[1] % C + 0.5f) * cell, y2 = oy + (winLine[1] / C + 0.5f) * cell;
            canvas.drawLine(x1, y1, x2, y2, p);
            p.setAlpha(255);
        }
        p.setStyle(Paint.Style.FILL);
    }
}

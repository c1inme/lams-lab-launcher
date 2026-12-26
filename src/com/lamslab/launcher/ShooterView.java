package com.lamslab.launcher;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.view.MotionEvent;
import android.view.View;

import java.util.ArrayList;
import java.util.Random;

/**
 * "Bắn Sao": game bắn quái vật dễ thương, 1 hoặc 2 người chơi (mỗi bé giữ một nửa màn hình).
 * Kéo ngón tay để di chuyển tàu, tàu tự bắn. Nhặt tim (thêm mạng / hồi sinh bạn), sao (bắn 3 tia), khiên.
 */
public class ShooterView extends View {
    private static final int READY = 0, PLAY = 1, PAUSE = 2, OVER = 3;
    private static final int[] SHIP_COLORS = {0xFFFF7EB6, 0xFF5EEAD4};
    private static final int[] SHOT_COLORS = {0xFFFFE066, 0xFFB9FBC0};
    private static final int[] BLOB_COLORS = {0xFF8B7CF6, 0xFF60A5FA, 0xFF34D399, 0xFFF59E0B, 0xFFF472B6, 0xFFFB7185};

    static class Ship {
        float x, y, tx, fireT, invul, triple, shield;
        int lives, pointer = -1;
        boolean alive;
    }
    static class Shot { float x, y, vx, vy, r; int color; boolean enemy; }
    static class Enemy {
        float x, y, vx, vy, r, phase, shootT, flash, baseX;
        int hp, maxHp, type, color, points;
    }
    static class Part { float x, y, vx, vy, life, max, r; int color; }
    static class Pop { float x, y, life; String text; int color; }
    static class Item { float x, y, t; int kind; }

    private final SharedPreferences prefs;
    private final Random rnd = new Random();
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint txt = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint bgPaint = new Paint();
    private final Path path = new Path();
    private final RectF rf = new RectF();
    private Typeface bold;

    private final Ship[] ships = {new Ship(), new Ship()};
    private final ArrayList<Shot> shots = new ArrayList<Shot>();
    private final ArrayList<Enemy> enemies = new ArrayList<Enemy>();
    private final ArrayList<Part> parts = new ArrayList<Part>();
    private final ArrayList<Pop> pops = new ArrayList<Pop>();
    private final ArrayList<Item> items = new ArrayList<Item>();
    private float[] sx, sy, sz;

    private int state = READY, players = 1, score, level = 1, kills, best, bossLevel;
    private boolean bossAlive, newBest, running;
    private float spawnT, time, u = 1;
    private long lastNs;
    private final RectF btnA = new RectF(), btnB = new RectF(), pauseBtn = new RectF();

    public ShooterView(Context c, SharedPreferences prefs, Typeface bold) {
        super(c);
        this.prefs = prefs;
        this.bold = bold != null ? bold : Typeface.DEFAULT_BOLD;
        best = prefs.getInt("shooter_best", 0);
        txt.setTypeface(this.bold);
        txt.setTextAlign(Paint.Align.CENTER);
        setClickable(true);
    }

    // ───────── vòng lặp

    private final Runnable loop = new Runnable() {
        public void run() {
            if (!running) return;
            long now = System.nanoTime();
            float dt = lastNs == 0 ? 0.016f : Math.min(0.05f, (now - lastNs) / 1e9f);
            lastNs = now;
            update(dt);
            invalidate();
            postOnAnimation(this);
        }
    };

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        running = true;
        lastNs = 0;
        postOnAnimation(loop);
    }

    @Override
    protected void onDetachedFromWindow() {
        running = false;
        removeCallbacks(loop);
        if (state == PLAY) state = PAUSE;
        super.onDetachedFromWindow();
    }

    /** Tạm dừng (khi xe chạy hoặc rời màn hình). */
    void pause() { if (state == PLAY) { state = PAUSE; releaseAll(); } }

    @Override
    protected void onSizeChanged(int w, int h, int ow, int oh) {
        super.onSizeChanged(w, h, ow, oh);
        u = h / 600f;
        bgPaint.setShader(new LinearGradient(0, 0, 0, h, 0xFF1B1035, 0xFF0B1F44, Shader.TileMode.CLAMP));
        int n = 90;
        sx = new float[n]; sy = new float[n]; sz = new float[n];
        for (int i = 0; i < n; i++) { sx[i] = rnd.nextFloat() * w; sy[i] = rnd.nextFloat() * h; sz[i] = 0.3f + rnd.nextFloat(); }
        for (Ship s : ships) { s.y = h - 72 * u; if (s.x == 0) s.x = s.tx = w / 2f; }
    }

    private void start(int n) {
        players = n;
        score = 0; level = 1; kills = 0; bossLevel = 0; bossAlive = false; newBest = false;
        shots.clear(); enemies.clear(); items.clear(); pops.clear();
        int w = getWidth();
        for (int i = 0; i < 2; i++) {
            Ship s = ships[i];
            s.alive = i < n;
            s.lives = 3;
            s.invul = 1.5f; s.triple = 0; s.shield = 0; s.fireT = 0; s.pointer = -1;
            s.x = s.tx = n == 1 ? w / 2f : (i == 0 ? w * 0.3f : w * 0.7f);
            s.y = getHeight() - 72 * u;
        }
        spawnT = 1f;
        state = PLAY;
        pop(getWidth() / 2f, getHeight() * 0.45f, n == 2 ? "Cùng nhau bắn sao nào!" : "Bắt đầu!", 0xFFFFFFFF);
    }

    // ───────── cập nhật

    private void update(float dt) {
        time += dt;
        int w = getWidth(), h = getHeight();
        if (w == 0 || sx == null) return;
        float starSpeed = state == PLAY ? 70 : 25;
        for (int i = 0; i < sx.length; i++) {
            sy[i] += sz[i] * starSpeed * u * dt;
            if (sy[i] > h) { sy[i] = 0; sx[i] = rnd.nextFloat() * w; }
        }
        for (int i = parts.size() - 1; i >= 0; i--) {
            Part q = parts.get(i);
            q.life -= dt;
            if (q.life <= 0) { parts.remove(i); continue; }
            q.x += q.vx * dt; q.y += q.vy * dt; q.vy += 60 * u * dt;
        }
        for (int i = pops.size() - 1; i >= 0; i--) {
            Pop q = pops.get(i);
            q.life -= dt;
            q.y -= 40 * u * dt;
            if (q.life <= 0) pops.remove(i);
        }
        if (state != PLAY) return;

        // tàu
        for (int i = 0; i < 2; i++) {
            Ship s = ships[i];
            if (!s.alive) continue;
            s.x += (s.tx - s.x) * Math.min(1f, dt * 14);
            s.x = Math.max(30 * u, Math.min(w - 30 * u, s.x));
            s.invul -= dt; s.triple -= dt; s.shield -= dt; s.fireT -= dt;
            if (s.fireT <= 0) {
                s.fireT = 0.2f;
                shot(s.x, s.y - 30 * u, 0, -720 * u, SHOT_COLORS[i], false, 6 * u);
                if (s.triple > 0) {
                    shot(s.x - 10 * u, s.y - 24 * u, -170 * u, -680 * u, SHOT_COLORS[i], false, 6 * u);
                    shot(s.x + 10 * u, s.y - 24 * u, 170 * u, -680 * u, SHOT_COLORS[i], false, 6 * u);
                }
            }
        }

        // sinh quái
        if (!bossAlive && level % 4 == 0 && bossLevel < level) spawnBoss();
        spawnT -= dt;
        if (spawnT <= 0 && !bossAlive) {
            spawnEnemy();
            spawnT = Math.max(0.32f, 1.25f - level * 0.08f) * (players == 2 ? 0.7f : 1f);
        }

        // quái
        for (int i = enemies.size() - 1; i >= 0; i--) {
            Enemy e = enemies.get(i);
            e.flash -= dt;
            if (e.type == 3) {
                if (e.y < 140 * u) e.y += 60 * u * dt;
                e.x += e.vx * dt;
                if (e.x < e.r || e.x > w - e.r) { e.vx = -e.vx; e.x = Math.max(e.r, Math.min(w - e.r, e.x)); }
            } else {
                e.y += e.vy * dt;
                e.phase += dt;
                e.x = e.baseX + (float) Math.sin(e.phase * (e.type == 2 ? 3.2f : 1.6f)) * e.vx;
            }
            e.shootT -= dt;
            if (e.shootT <= 0 && e.y > 0 && e.y < h * 0.65f) {
                enemyFire(e);
                e.shootT = e.type == 3 ? 1.3f : 2.5f + rnd.nextFloat() * 3f;
            }
            if (e.y > h + 60 * u) { enemies.remove(i); continue; }
            // đụng tàu
            for (Ship s : ships) {
                if (!s.alive || s.invul > 0) continue;
                if (dist(e.x, e.y, s.x, s.y) < e.r + 20 * u) {
                    if (s.shield > 0) { s.shield = 0; }
                    else hit(s);
                    if (e.type != 3) damage(e, 99);
                    break;
                }
            }
        }

        // đạn
        for (int i = shots.size() - 1; i >= 0; i--) {
            Shot b = shots.get(i);
            b.x += b.vx * dt; b.y += b.vy * dt;
            if (b.y < -20 || b.y > h + 20 || b.x < -20 || b.x > w + 20) { shots.remove(i); continue; }
            boolean gone = false;
            if (!b.enemy) {
                for (int j = enemies.size() - 1; j >= 0; j--) {
                    Enemy e = enemies.get(j);
                    if (dist(b.x, b.y, e.x, e.y) < e.r + b.r) { damage(e, 1); gone = true; break; }
                }
            } else {
                for (Ship s : ships) {
                    if (!s.alive) continue;
                    if (dist(b.x, b.y, s.x, s.y) < 18 * u + b.r) {
                        if (s.shield > 0) { gone = true; burst(b.x, b.y, 0xFF67E8F9, 6); }
                        else if (s.invul <= 0) { hit(s); gone = true; }
                        break;
                    }
                }
            }
            if (gone && i < shots.size()) shots.remove(i);
        }

        // vật phẩm
        for (int i = items.size() - 1; i >= 0; i--) {
            Item it = items.get(i);
            it.y += 120 * u * dt; it.t += dt;
            if (it.y > h + 30 * u) { items.remove(i); continue; }
            for (int k = 0; k < 2; k++) {
                Ship s = ships[k];
                if (!s.alive || dist(it.x, it.y, s.x, s.y) > 40 * u) continue;
                collect(it, k);
                items.remove(i);
                break;
            }
        }
    }

    private void spawnEnemy() {
        Enemy e = new Enemy();
        int roll = rnd.nextInt(10);
        if (level >= 2 && roll < 2) { e.type = 1; e.r = 36 * u; e.hp = 3 + level / 3; e.vy = 55 * u; e.points = 30; e.vx = 30 * u; }
        else if (level >= 3 && roll < 5) { e.type = 2; e.r = 17 * u; e.hp = 1; e.vy = (170 + level * 8) * u; e.points = 15; e.vx = 70 * u; }
        else { e.type = 0; e.r = 24 * u; e.hp = 1; e.vy = (80 + level * 7) * u; e.points = 10; e.vx = 40 * u; }
        e.maxHp = e.hp;
        e.color = BLOB_COLORS[rnd.nextInt(BLOB_COLORS.length)];
        e.baseX = e.x = e.r + 40 * u + rnd.nextFloat() * (getWidth() - 2 * e.r - 80 * u);
        e.y = -e.r;
        e.phase = rnd.nextFloat() * 6;
        e.shootT = level >= 2 ? 1.5f + rnd.nextFloat() * 3f : 999;
        enemies.add(e);
    }

    private void spawnBoss() {
        bossLevel = level;
        bossAlive = true;
        Enemy e = new Enemy();
        e.type = 3; e.r = 78 * u; e.hp = e.maxHp = 30 + level * 6 * players; e.points = 500;
        e.color = 0xFF7C3AED;
        e.x = getWidth() / 2f; e.y = -e.r; e.vx = (110 + level * 6) * u;
        e.shootT = 2f;
        enemies.add(e);
        pop(getWidth() / 2f, getHeight() * 0.4f, "Trùm mây xuất hiện!", 0xFFFDE68A);
    }

    private void enemyFire(Enemy e) {
        if (e.type == 3) {
            for (int k = -2; k <= 2; k++) shot(e.x, e.y + e.r * 0.6f, k * 90 * u, 230 * u, 0xFFFF8FAB, true, 10 * u);
            return;
        }
        Ship t = nearest(e.x);
        float vx = t == null ? 0 : Math.max(-120 * u, Math.min(120 * u, (t.x - e.x) * 0.4f));
        shot(e.x, e.y + e.r, vx, 210 * u, 0xFFFF8FAB, true, 8 * u);
    }

    private void damage(Enemy e, int d) {
        e.hp -= d;
        e.flash = 0.08f;
        if (e.hp > 0) return;
        enemies.remove(e);
        score += e.points;
        burst(e.x, e.y, e.color, e.type == 3 ? 60 : 16);
        pop(e.x, e.y, "+" + e.points, 0xFFFFFFFF);
        if (e.type == 3) {
            bossAlive = false;
            dropItem(e.x - 40 * u, e.y, 0);
            dropItem(e.x + 40 * u, e.y, 1);
            level++;
            pop(getWidth() / 2f, getHeight() * 0.45f, "Hạ trùm! Lên cấp " + level, 0xFFFDE68A);
            return;
        }
        kills++;
        if (rnd.nextFloat() < 0.11f) dropItem(e.x, e.y, rnd.nextInt(3));
        int nl = 1 + kills / 14;
        if (nl > level) { level = nl; pop(getWidth() / 2f, getHeight() * 0.45f, "Cấp " + level + "!", 0xFFFDE68A); }
    }

    private void dropItem(float x, float y, int kind) {
        Item it = new Item();
        it.x = x; it.y = y; it.kind = kind;
        items.add(it);
    }

    private void collect(Item it, int who) {
        Ship s = ships[who];
        if (it.kind == 0) {
            Ship mate = ships[1 - who];
            if (players == 2 && !mate.alive) {
                mate.alive = true; mate.lives = 1; mate.invul = 2.5f;
                mate.x = mate.tx = s.x; mate.y = s.y;
                pop(s.x, s.y - 50 * u, "Cứu bạn rồi!", 0xFFFF8FAB);
            } else {
                s.lives = Math.min(5, s.lives + 1);
                pop(s.x, s.y - 50 * u, "Thêm mạng", 0xFFFF8FAB);
            }
        } else if (it.kind == 1) {
            s.triple = 9;
            pop(s.x, s.y - 50 * u, "Bắn 3 tia", 0xFFFDE68A);
        } else {
            s.shield = 7;
            pop(s.x, s.y - 50 * u, "Khiên", 0xFF67E8F9);
        }
        score += 5;
    }

    private void hit(Ship s) {
        s.lives--;
        s.invul = 2f;
        s.triple = 0;
        burst(s.x, s.y, 0xFFFFFFFF, 18);
        if (s.lives <= 0) {
            s.alive = false;
            s.pointer = -1;
            burst(s.x, s.y, 0xFFFF7EB6, 40);
        }
        if (!ships[0].alive && !ships[1].alive) {
            state = OVER;
            if (score > best) { best = score; newBest = true; prefs.edit().putInt("shooter_best", best).apply(); }
        }
    }

    private Ship nearest(float x) {
        Ship b = null;
        for (Ship s : ships) if (s.alive && (b == null || Math.abs(s.x - x) < Math.abs(b.x - x))) b = s;
        return b;
    }

    private void shot(float x, float y, float vx, float vy, int color, boolean enemy, float r) {
        Shot b = new Shot();
        b.x = x; b.y = y; b.vx = vx; b.vy = vy; b.color = color; b.enemy = enemy; b.r = r;
        shots.add(b);
    }

    private void burst(float x, float y, int color, int n) {
        for (int i = 0; i < n; i++) {
            Part q = new Part();
            double a = rnd.nextDouble() * Math.PI * 2;
            float sp = (60 + rnd.nextFloat() * 240) * u;
            q.x = x; q.y = y;
            q.vx = (float) Math.cos(a) * sp; q.vy = (float) Math.sin(a) * sp;
            q.life = q.max = 0.4f + rnd.nextFloat() * 0.5f;
            q.r = (2 + rnd.nextFloat() * 4) * u;
            q.color = rnd.nextInt(3) == 0 ? 0xFFFFFFFF : color;
            parts.add(q);
        }
    }

    private void pop(float x, float y, String t, int color) {
        Pop q = new Pop();
        q.x = x; q.y = y; q.text = t; q.life = 1.1f; q.color = color;
        pops.add(q);
    }

    private static float dist(float x1, float y1, float x2, float y2) {
        float dx = x1 - x2, dy = y1 - y2;
        return (float) Math.sqrt(dx * dx + dy * dy);
    }

    // ───────── chạm

    private void releaseAll() { for (Ship s : ships) s.pointer = -1; }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        int a = e.getActionMasked();
        int idx = e.getActionIndex();
        if (a == MotionEvent.ACTION_DOWN || a == MotionEvent.ACTION_POINTER_DOWN) {
            float x = e.getX(idx), y = e.getY(idx);
            int id = e.getPointerId(idx);
            if (state == READY) {
                if (btnA.contains(x, y)) start(1);
                else if (btnB.contains(x, y)) start(2);
            } else if (state == OVER) {
                if (btnA.contains(x, y)) start(players);
                else if (btnB.contains(x, y)) state = READY;
            } else if (state == PAUSE) {
                state = PLAY;
                lastNs = 0;
            } else {
                if (pauseBtn.contains(x, y)) { pause(); return true; }
                Ship s = players == 1 ? ships[0] : (x < getWidth() / 2f ? ships[0] : ships[1]);
                if (!s.alive) s = ships[0].alive ? ships[0] : ships[1];
                if (s.alive && s.pointer < 0) { s.pointer = id; s.tx = x; }
            }
        } else if (a == MotionEvent.ACTION_MOVE) {
            for (int i = 0; i < e.getPointerCount(); i++) {
                int id = e.getPointerId(i);
                for (Ship s : ships) if (s.pointer == id) s.tx = e.getX(i);
            }
        } else if (a == MotionEvent.ACTION_UP || a == MotionEvent.ACTION_POINTER_UP) {
            int id = e.getPointerId(idx);
            for (Ship s : ships) if (s.pointer == id) s.pointer = -1;
        } else if (a == MotionEvent.ACTION_CANCEL) {
            releaseAll();
        }
        return true;
    }

    // ───────── vẽ

    @Override
    protected void onDraw(Canvas c) {
        int w = getWidth(), h = getHeight();
        rf.set(0, 0, w, h);
        c.save();
        path.reset();
        path.addRoundRect(rf, 24, 24, Path.Direction.CW);
        c.clipPath(path);
        c.drawRect(0, 0, w, h, bgPaint);
        if (sx != null) {
            for (int i = 0; i < sx.length; i++) {
                p.setColor(0xFFFFFFFF);
                p.setAlpha((int) (90 + 120 * Math.abs(Math.sin(time * 1.5 + i))) * (sz[i] > 1 ? 1 : 1));
                c.drawCircle(sx[i], sy[i], sz[i] * 1.6f * u, p);
            }
        }
        p.setAlpha(255);

        for (Item it : items) drawItem(c, it);
        for (Enemy e : enemies) drawEnemy(c, e);
        for (Shot b : shots) {
            p.setColor(b.color);
            if (b.enemy) {
                c.drawCircle(b.x, b.y, b.r, p);
                p.setColor(0xFFFFFFFF);
                c.drawCircle(b.x - b.r * 0.3f, b.y - b.r * 0.3f, b.r * 0.35f, p);
            } else {
                rf.set(b.x - b.r * 0.6f, b.y - b.r * 1.8f, b.x + b.r * 0.6f, b.y + b.r * 1.8f);
                c.drawRoundRect(rf, b.r, b.r, p);
            }
        }
        if (state != READY) for (int i = 0; i < 2; i++) if (ships[i].alive) drawShip(c, ships[i], i);
        for (Part q : parts) {
            p.setColor(q.color);
            p.setAlpha((int) (255 * Math.max(0, q.life / q.max)));
            c.drawCircle(q.x, q.y, q.r, p);
        }
        p.setAlpha(255);
        for (Pop q : pops) {
            txt.setTextSize(26 * u);
            txt.setColor(q.color);
            txt.setAlpha((int) (255 * Math.min(1, q.life * 1.5f)));
            c.drawText(q.text, q.x, q.y, txt);
        }
        txt.setAlpha(255);

        if (state == PLAY || state == PAUSE) drawHud(c, w, h);
        if (state == READY) drawReady(c, w, h);
        if (state == PAUSE) {
            c.drawColor(0x99000000);
            title(c, "Tạm dừng", w / 2f, h * 0.45f, 54 * u, 0xFFFFFFFF);
            title(c, "Chạm để chơi tiếp", w / 2f, h * 0.45f + 50 * u, 24 * u, 0xFFCBD5E1);
        }
        if (state == OVER) drawOver(c, w, h);
        c.restore();
    }

    private void drawHud(Canvas c, int w, int h) {
        txt.setTextAlign(Paint.Align.LEFT);
        txt.setTextSize(26 * u);
        txt.setColor(0xFFFFFFFF);
        c.drawText("Điểm " + score + "   ·   Cấp " + level, 24 * u, 40 * u, txt);
        txt.setTextAlign(Paint.Align.CENTER);
        txt.setTextSize(18 * u);
        txt.setColor(0xFFCBD5E1);
        c.drawText("Kỷ lục " + Math.max(best, score), w / 2f, 36 * u, txt);
        // tim của từng bé
        for (int i = 0; i < players; i++) {
            Ship s = ships[i];
            float y = h - 22 * u;
            for (int k = 0; k < Math.max(0, s.lives); k++) {
                float x = i == 0 ? 26 * u + k * 30 * u : w - 26 * u - k * 30 * u;
                heart(c, x, y, 11 * u, SHIP_COLORS[i]);
            }
            if (players == 2) {
                txt.setTextSize(16 * u);
                txt.setColor(SHIP_COLORS[i]);
                txt.setTextAlign(i == 0 ? Paint.Align.LEFT : Paint.Align.RIGHT);
                c.drawText(i == 0 ? "Bé 1" : "Bé 2", i == 0 ? 16 * u : w - 16 * u, h - 44 * u, txt);
                txt.setTextAlign(Paint.Align.CENTER);
            }
        }
        if (players == 2) {
            p.setColor(0x22FFFFFF);
            c.drawRect(w / 2f - 1, 60 * u, w / 2f + 1, h, p);
        }
        // nút tạm dừng
        pauseBtn.set(w - 76 * u, 12 * u, w - 16 * u, 72 * u);
        p.setColor(0x33FFFFFF);
        c.drawCircle(pauseBtn.centerX(), pauseBtn.centerY(), 26 * u, p);
        p.setColor(0xFFFFFFFF);
        rf.set(pauseBtn.centerX() - 10 * u, pauseBtn.centerY() - 11 * u, pauseBtn.centerX() - 4 * u, pauseBtn.centerY() + 11 * u);
        c.drawRoundRect(rf, 2 * u, 2 * u, p);
        rf.offset(14 * u, 0);
        c.drawRoundRect(rf, 2 * u, 2 * u, p);
        // thanh máu trùm
        for (Enemy e : enemies) {
            if (e.type != 3) continue;
            float bw = w * 0.4f, bx = (w - bw) / 2f, by = 52 * u;
            p.setColor(0x44FFFFFF);
            rf.set(bx, by, bx + bw, by + 10 * u);
            c.drawRoundRect(rf, 5 * u, 5 * u, p);
            p.setColor(0xFFF472B6);
            rf.set(bx, by, bx + bw * Math.max(0, e.hp) / (float) e.maxHp, by + 10 * u);
            c.drawRoundRect(rf, 5 * u, 5 * u, p);
        }
    }

    private void drawReady(Canvas c, int w, int h) {
        c.drawColor(0x55000000);
        // vài con quái trang trí
        for (int i = 0; i < 5; i++) {
            Enemy e = new Enemy();
            e.r = 26 * u; e.color = BLOB_COLORS[i];
            e.x = w / 2f + (i - 2) * 90 * u;
            e.y = h * 0.16f + (float) Math.sin(time * 2 + i) * 10 * u;
            drawEnemy(c, e);
        }
        title(c, "BẮN SAO", w / 2f, h * 0.38f, 72 * u, 0xFFFFE066);
        title(c, "Kéo ngón tay để lái tàu · tàu tự bắn · nhặt tim, sao, khiên", w / 2f, h * 0.38f + 44 * u, 20 * u, 0xFFE2E8F0);
        float bw = Math.min(300 * u, w * 0.36f), bh = 76 * u, gap = 30 * u, by = h * 0.58f;
        btnA.set(w / 2f - bw - gap / 2, by, w / 2f - gap / 2, by + bh);
        btnB.set(w / 2f + gap / 2, by, w / 2f + bw + gap / 2, by + bh);
        button(c, btnA, "1 người chơi", SHIP_COLORS[0]);
        button(c, btnB, "2 người chơi", SHIP_COLORS[1]);
        title(c, "2 người: mỗi bé giữ một nửa màn hình", w / 2f, by + bh + 36 * u, 18 * u, 0xFFCBD5E1);
        if (best > 0) title(c, "Kỷ lục: " + best, w / 2f, by + bh + 70 * u, 22 * u, 0xFFFDE68A);
    }

    private void drawOver(Canvas c, int w, int h) {
        c.drawColor(0x99000000);
        title(c, "Hết lượt rồi!", w / 2f, h * 0.32f, 58 * u, 0xFFFFFFFF);
        title(c, "Điểm: " + score + "  ·  Cấp " + level, w / 2f, h * 0.32f + 50 * u, 28 * u, 0xFFFFE066);
        if (newBest) title(c, "Kỷ lục mới!", w / 2f, h * 0.32f + 90 * u, 26 * u, 0xFFFF8FAB);
        float bw = Math.min(280 * u, w * 0.34f), bh = 72 * u, gap = 30 * u, by = h * 0.6f;
        btnA.set(w / 2f - bw - gap / 2, by, w / 2f - gap / 2, by + bh);
        btnB.set(w / 2f + gap / 2, by, w / 2f + bw + gap / 2, by + bh);
        button(c, btnA, "Chơi lại", SHIP_COLORS[0]);
        button(c, btnB, "Đổi số người", 0xFF94A3B8);
    }

    private void button(Canvas c, RectF r, String label, int color) {
        p.setColor(color);
        c.drawRoundRect(r, r.height() / 2, r.height() / 2, p);
        txt.setTextSize(26 * u);
        txt.setColor(0xFF1B1035);
        c.drawText(label, r.centerX(), r.centerY() - (txt.descent() + txt.ascent()) / 2, txt);
    }

    private void title(Canvas c, String t, float x, float y, float size, int color) {
        txt.setTextAlign(Paint.Align.CENTER);
        txt.setTextSize(size);
        txt.setColor(color);
        c.drawText(t, x, y, txt);
    }

    private void drawShip(Canvas c, Ship s, int i) {
        if (s.invul > 0 && ((int) (s.invul * 10)) % 2 == 0) return;
        float x = s.x, y = s.y;
        int col = SHIP_COLORS[i];
        // lửa
        p.setColor(0xFFFFB347);
        float fl = (14 + (float) Math.abs(Math.sin(time * 30)) * 10) * u;
        path.reset();
        path.moveTo(x - 8 * u, y + 20 * u);
        path.lineTo(x + 8 * u, y + 20 * u);
        path.lineTo(x, y + 20 * u + fl);
        path.close();
        c.drawPath(path, p);
        // cánh
        p.setColor(darker(col));
        path.reset();
        path.moveTo(x - 14 * u, y - 2 * u);
        path.lineTo(x - 30 * u, y + 20 * u);
        path.lineTo(x - 12 * u, y + 16 * u);
        path.close();
        path.moveTo(x + 14 * u, y - 2 * u);
        path.lineTo(x + 30 * u, y + 20 * u);
        path.lineTo(x + 12 * u, y + 16 * u);
        path.close();
        c.drawPath(path, p);
        // thân
        p.setColor(col);
        rf.set(x - 15 * u, y - 30 * u, x + 15 * u, y + 22 * u);
        c.drawRoundRect(rf, 15 * u, 18 * u, p);
        // cửa sổ
        p.setColor(0xFFFFFFFF);
        c.drawCircle(x, y - 8 * u, 9 * u, p);
        p.setColor(0xFF7DD3FC);
        c.drawCircle(x, y - 8 * u, 6.5f * u, p);
        if (s.shield > 0) {
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(3 * u);
            p.setColor(0xFF67E8F9);
            p.setAlpha(s.shield < 1.5f && ((int) (s.shield * 8)) % 2 == 0 ? 60 : 200);
            c.drawCircle(x, y - 2 * u, 40 * u, p);
            p.setStyle(Paint.Style.FILL);
            p.setAlpha(255);
        }
    }

    private void drawEnemy(Canvas c, Enemy e) {
        float x = e.x, y = e.y, r = e.r;
        int col = e.flash > 0 ? 0xFFFFFFFF : e.color;
        p.setColor(col);
        if (e.type == 3) {
            // trùm mây: nhiều cục tròn + vương miện
            c.drawCircle(x - r * 0.55f, y + r * 0.15f, r * 0.6f, p);
            c.drawCircle(x + r * 0.55f, y + r * 0.15f, r * 0.6f, p);
            c.drawCircle(x, y - r * 0.1f, r * 0.8f, p);
            p.setColor(0xFFFDE047);
            path.reset();
            path.moveTo(x - r * 0.45f, y - r * 0.75f);
            path.lineTo(x - r * 0.3f, y - r * 1.15f);
            path.lineTo(x - r * 0.1f, y - r * 0.85f);
            path.lineTo(x, y - r * 1.25f);
            path.lineTo(x + r * 0.1f, y - r * 0.85f);
            path.lineTo(x + r * 0.3f, y - r * 1.15f);
            path.lineTo(x + r * 0.45f, y - r * 0.75f);
            path.close();
            c.drawPath(path, p);
        } else {
            c.drawCircle(x, y, r, p);
            if (e.type == 1) { // sừng
                c.drawCircle(x - r * 0.6f, y - r * 0.85f, r * 0.22f, p);
                c.drawCircle(x + r * 0.6f, y - r * 0.85f, r * 0.22f, p);
            }
        }
        // mắt
        Ship t = nearest(x);
        float lx = t == null ? 0 : Math.max(-1, Math.min(1, (t.x - x) / (r * 4)));
        float er = r * 0.24f, ey = y - r * 0.1f;
        p.setColor(0xFFFFFFFF);
        c.drawCircle(x - r * 0.35f, ey, er, p);
        c.drawCircle(x + r * 0.35f, ey, er, p);
        p.setColor(0xFF1B1035);
        c.drawCircle(x - r * 0.35f + lx * er * 0.4f, ey + er * 0.25f, er * 0.55f, p);
        c.drawCircle(x + r * 0.35f + lx * er * 0.4f, ey + er * 0.25f, er * 0.55f, p);
        // má hồng + miệng
        p.setColor(0x66FF8FAB);
        c.drawCircle(x - r * 0.6f, y + r * 0.3f, r * 0.15f, p);
        c.drawCircle(x + r * 0.6f, y + r * 0.3f, r * 0.15f, p);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(Math.max(2, r * 0.08f));
        p.setStrokeCap(Paint.Cap.ROUND);
        p.setColor(0xFF1B1035);
        rf.set(x - r * 0.22f, y + r * 0.12f, x + r * 0.22f, y + r * 0.45f);
        c.drawArc(rf, 20, 140, false, p);
        p.setStyle(Paint.Style.FILL);
        if (e.maxHp > 1 && e.type != 3 && e.hp < e.maxHp) {
            p.setColor(0x55FFFFFF);
            rf.set(x - r, y + r + 6, x + r, y + r + 11);
            c.drawRoundRect(rf, 3, 3, p);
            p.setColor(0xFFFFFFFF);
            rf.set(x - r, y + r + 6, x - r + 2 * r * e.hp / e.maxHp, y + r + 11);
            c.drawRoundRect(rf, 3, 3, p);
        }
    }

    private void drawItem(Canvas c, Item it) {
        float s = 1 + 0.12f * (float) Math.sin(it.t * 6);
        p.setColor(0x33FFFFFF);
        c.drawCircle(it.x, it.y, 24 * u * s, p);
        if (it.kind == 0) heart(c, it.x, it.y, 15 * u * s, 0xFFFF5C8A);
        else if (it.kind == 1) star(c, it.x, it.y, 17 * u * s, 0xFFFFE066);
        else {
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(4 * u);
            p.setColor(0xFF67E8F9);
            c.drawCircle(it.x, it.y, 13 * u * s, p);
            p.setStyle(Paint.Style.FILL);
        }
    }

    private void heart(Canvas c, float x, float y, float r, int color) {
        p.setColor(color);
        path.reset();
        path.moveTo(x, y + r);
        path.cubicTo(x - r * 1.6f, y - r * 0.1f, x - r * 0.9f, y - r * 1.3f, x, y - r * 0.45f);
        path.cubicTo(x + r * 0.9f, y - r * 1.3f, x + r * 1.6f, y - r * 0.1f, x, y + r);
        path.close();
        c.drawPath(path, p);
    }

    private void star(Canvas c, float x, float y, float r, int color) {
        p.setColor(color);
        path.reset();
        for (int i = 0; i < 10; i++) {
            double a = -Math.PI / 2 + i * Math.PI / 5;
            float rr = i % 2 == 0 ? r : r * 0.45f;
            float px = x + (float) Math.cos(a) * rr, py = y + (float) Math.sin(a) * rr;
            if (i == 0) path.moveTo(px, py); else path.lineTo(px, py);
        }
        path.close();
        c.drawPath(path, p);
    }

    private static int darker(int c) {
        int r = ((c >> 16) & 0xFF) * 7 / 10, g = ((c >> 8) & 0xFF) * 7 / 10, b = (c & 0xFF) * 7 / 10;
        return 0xFF000000 | (r << 16) | (g << 8) | b;
    }
}

package com.lamslab.launcher;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.os.SystemClock;
import android.view.MotionEvent;
import android.view.View;

import org.json.JSONArray;
import org.json.JSONObject;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashMap;
import java.util.Locale;
import java.util.Random;

/**
 * Nhà thú cưng: bé chọn một bạn thú, chăm (ăn, tắm, chơi bóng, ngủ) để nhận sao,
 * dùng sao mua đồ trang trí phòng và đổi màu tường. Tự thiết kế, lưu trong SharedPreferences "pet_state".
 */
public class PetView extends View {
    static final String[] PETS = {"🐱", "🐶", "🐰", "🐼", "🦊", "🐥"};
    static final String[] PET_NAMES = {"Mèo Mun", "Cún Bông", "Thỏ Bơ", "Gấu Mochi", "Cáo Cam", "Gà Bông"};
    private static final String[] FOODS = {"🍎", "🥕", "🍪", "🍙", "🐟", "🥛"};
    private static final String[][] ITEMS = {   // emoji, tên, giá
            {"🛏️", "Giường", "10"}, {"🛋️", "Ghế sofa", "12"}, {"🌵", "Xương rồng", "5"}, {"🖼️", "Tranh", "6"},
            {"🧸", "Gấu bông", "6"}, {"🎈", "Bóng bay", "3"}, {"💡", "Đèn", "5"}, {"🐠", "Bể cá", "15"},
            {"📺", "Tivi", "15"}, {"🎸", "Đàn", "12"}, {"⚽", "Bóng đá", "4"}, {"🌈", "Cầu vồng", "8"},
            {"⭐", "Ngôi sao", "5"}, {"🎂", "Bánh kem", "7"}, {"🚗", "Xe đồ chơi", "6"}, {"🏰", "Lâu đài", "20"},
            {"🎄", "Cây thông", "10"}, {"🌻", "Hoa", "4"}};
    private static final int[] WALLS = {0xFFFFE3EC, 0xFFDDF0FF, 0xFFE3F9E5, 0xFFFFF4C7, 0xFFEDE5FF, 0xFFFFE8D6};
    private static final int[] WALL_PRICE = {0, 8, 8, 8, 8, 8};
    private static final String[] STAT_ICON = {"🍎", "🛁", "🏀", "⚡"};
    private static final float[] DECAY_H = {12, 8, 15, 10};   // điểm giảm mỗi giờ

    private static final int ROOM = 0, FEED = 1, BATH = 2, PLAY = 3, SHOP = 4, EDIT = 5, CHOOSE = 6;

    private final SharedPreferences prefs;
    private final Typeface bold;
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint txt = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF rf = new RectF();
    private final Random rnd = new Random();
    private final HashMap<String, Bitmap> cache = new HashMap<String, Bitmap>();
    private KidVoice voice;

    // trạng thái lưu
    private int pet = -1, stars = 10, xp, wall, wallsOwned = 1;
    private final float[] st = {80, 80, 80, 80};
    private final ArrayList<float[]> items = new ArrayList<float[]>();   // {id, x, y} (x,y 0..1)
    private long savedAt;
    private String day = "";

    // trạng thái chơi
    private int mode = ROOM;
    private boolean sleeping;
    private float petX = 0.5f, targetX = 0.5f;
    private long nextWalk, hopAt, lastTick, lastSave, msgAt, bathDoneAt;
    private String msg = "";
    private int feedFood = -1;
    private long feedAt;
    private float ballX, ballY, ballVX, ballVY;
    private int catches;
    private boolean bathRewarded;
    private int dragItem = -1;
    private float dragOX, dragOY;
    private final ArrayList<float[]> parts = new ArrayList<float[]>();   // x, y, vx, vy, life(ms còn), kind(0 bong bóng,1 tim,2 sao,3 zzz)

    public PetView(Context c, SharedPreferences prefs, Typeface bold) {
        super(c);
        this.prefs = prefs;
        this.bold = bold;
        txt.setTextAlign(Paint.Align.CENTER);
        txt.setTypeface(bold);
        load();
        if (pet < 0) mode = CHOOSE;
        lastTick = SystemClock.uptimeMillis();
    }

    void setVoice(KidVoice v) { voice = v; }

    private void say(String s, boolean speak) {
        msg = s; msgAt = SystemClock.uptimeMillis();
        if (speak && voice != null) voice.say(s);
    }

    // ── lưu / nạp ──
    private void load() {
        try {
            String raw = prefs.getString("pet_state", null);
            if (raw == null) return;
            JSONObject o = new JSONObject(raw);
            pet = o.optInt("pet", -1); stars = o.optInt("stars", 10); xp = o.optInt("xp", 0);
            wall = o.optInt("wall", 0); wallsOwned = o.optInt("walls", 1);
            JSONArray s = o.optJSONArray("s");
            if (s != null) for (int i = 0; i < 4 && i < s.length(); i++) st[i] = (float) s.optDouble(i, 80);
            JSONArray it = o.optJSONArray("items");
            if (it != null) for (int i = 0; i < it.length(); i++) {
                JSONArray a = it.getJSONArray(i);
                items.add(new float[]{a.getInt(0), (float) a.getDouble(1), (float) a.getDouble(2)});
            }
            savedAt = o.optLong("ts", System.currentTimeMillis());
            day = o.optString("day", "");
            // bạn thú không bao giờ "ốm": khi vắng nhà chỉ giảm tới 15, tối đa 48 giờ
            float hours = Math.min(48f, Math.max(0, (System.currentTimeMillis() - savedAt) / 3600000f));
            for (int i = 0; i < 4; i++) st[i] = Math.max(Math.min(st[i], 15), st[i] - DECAY_H[i] * hours);
        } catch (Exception e) { pet = -1; }
    }

    void save() {
        try {
            JSONObject o = new JSONObject();
            o.put("pet", pet); o.put("stars", stars); o.put("xp", xp); o.put("wall", wall); o.put("walls", wallsOwned);
            JSONArray s = new JSONArray();
            for (float v : st) s.put(Math.round(v));
            o.put("s", s);
            JSONArray it = new JSONArray();
            for (float[] a : items) { JSONArray x = new JSONArray(); x.put((int) a[0]); x.put(a[1]); x.put(a[2]); it.put(x); }
            o.put("items", it);
            o.put("ts", System.currentTimeMillis());
            o.put("day", day);
            prefs.edit().putString("pet_state", o.toString()).apply();
        } catch (Exception ignored) { }
    }

    @Override
    protected void onDetachedFromWindow() { super.onDetachedFromWindow(); save(); }

    private int level() { return Math.min(20, 1 + xp / 15); }

    private void reward(int n) {
        int before = level();
        stars += n; xp += n;
        for (int i = 0; i < n; i++) parts.add(new float[]{getWidth() * petX, getHeight() * 0.62f, (rnd.nextFloat() - 0.5f) * 0.4f, -0.35f - rnd.nextFloat() * 0.2f, 1100, 2});
        if (level() > before) say(PET_NAMES[pet] + " lên cấp " + level() + " rồi! 🎉", true);
        save();
    }

    private void dailyGift() {
        String today = new SimpleDateFormat("yyyyMMdd", Locale.US).format(new Date());
        if (!today.equals(day)) {
            boolean first = day.length() > 0 || stars != 10;
            day = today;
            if (first) { stars += 5; say("Quà mỗi ngày: +5 ⭐", true); }
            save();
        }
    }

    // ── hành động từ nút bên cạnh ──
    private boolean awake() {
        if (pet < 0) return false;
        if (sleeping) { say(PET_NAMES[pet] + " đang ngủ, bé đánh thức bạn ấy trước nhé", true); return false; }
        return true;
    }

    void feed() { if (awake()) { mode = mode == FEED ? ROOM : FEED; invalidate(); } }

    void bath() {
        if (!awake()) return;
        mode = mode == BATH ? ROOM : BATH; bathRewarded = false;
        if (mode == BATH) say("Bé lấy tay chà lên " + PET_NAMES[pet] + " để tắm nhé", true);
        invalidate();
    }

    void play() {
        if (!awake()) return;
        if (mode == PLAY) { mode = ROOM; invalidate(); return; }
        mode = PLAY; catches = 0; launchBall();
        say("Chạm vào quả bóng để bắt nhé!", true);
        invalidate();
    }

    void toggleSleep() {
        if (pet < 0) return;
        sleeping = !sleeping; mode = ROOM;
        say(sleeping ? "Chúc " + PET_NAMES[pet] + " ngủ ngon 💤" : PET_NAMES[pet] + " dậy rồi!", true);
        invalidate();
    }

    void shop() { if (pet >= 0) { mode = mode == SHOP ? ROOM : SHOP; invalidate(); } }

    void edit() { if (pet >= 0) { mode = mode == EDIT ? ROOM : EDIT; invalidate(); } }

    void choosePet() { mode = CHOOSE; invalidate(); }

    private void launchBall() {
        ballX = 0.2f + rnd.nextFloat() * 0.6f; ballY = 0.35f;
        float sp = 0.35f + catches * 0.04f;
        ballVX = (rnd.nextBoolean() ? 1 : -1) * sp * (0.6f + rnd.nextFloat() * 0.6f);
        ballVY = -sp * (0.5f + rnd.nextFloat() * 0.5f);
    }

    // ── vẽ ──
    private Bitmap emoji(String e, int size) {
        size = Math.max(8, size);
        String k = e + "|" + size;
        Bitmap b = cache.get(k);
        if (b == null) {
            b = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
            Canvas c = new Canvas(b);
            Paint tp = new Paint(Paint.ANTI_ALIAS_FLAG);
            tp.setTextAlign(Paint.Align.CENTER);
            tp.setTextSize(size * 0.8f);
            c.drawText(e, size / 2f, size / 2f + size * 0.28f, tp);
            if (cache.size() > 120) cache.clear();
            cache.put(k, b);
        }
        return b;
    }

    private void drawEmoji(Canvas c, String e, float cx, float cy, float size, boolean flip) {
        Bitmap b = emoji(e, Math.round(size));
        if (flip) { c.save(); c.scale(-1, 1, cx, cy); }
        c.drawBitmap(b, cx - b.getWidth() / 2f, cy - b.getHeight() / 2f, null);
        if (flip) c.restore();
    }

    private void tick(long now) {
        float dt = Math.min(0.1f, (now - lastTick) / 1000f);
        lastTick = now;
        if (pet < 0) return;
        for (int i = 0; i < 4; i++) st[i] = Math.max(0, st[i] - DECAY_H[i] / 3600f * dt);
        if (sleeping) {
            st[3] = Math.min(100, st[3] + 2.5f * dt);
            if (rnd.nextFloat() < dt * 0.8f) parts.add(new float[]{getWidth() * petX + 40, getHeight() * 0.55f, 0.05f, -0.08f, 1800, 3});
            if (st[3] >= 100) { sleeping = false; say(PET_NAMES[pet] + " ngủ đủ rồi, dậy chơi thôi!", true); }
        } else if (mode == ROOM || mode == FEED) {
            if (now > nextWalk) { targetX = 0.2f + rnd.nextFloat() * 0.6f; nextWalk = now + 4000 + rnd.nextInt(4000); }
            float d = targetX - petX;
            petX += Math.signum(d) * Math.min(Math.abs(d), 0.06f * dt);
        }
        if (mode == PLAY) {
            ballX += ballVX * dt; ballY += ballVY * dt; ballVY += 0.5f * dt;
            if (ballX < 0.05f) { ballX = 0.05f; ballVX = Math.abs(ballVX); }
            if (ballX > 0.95f) { ballX = 0.95f; ballVX = -Math.abs(ballVX); }
            if (ballY < 0.18f) { ballY = 0.18f; ballVY = Math.abs(ballVY); }
            if (ballY > 0.86f) { ballY = 0.86f; ballVY = -Math.abs(ballVY) * 0.92f - 0.05f; }
            petX += (ballX - petX) * Math.min(1, dt * 1.5f);
        }
        if (feedFood >= 0 && now - feedAt > 600) {
            boolean give = st[0] < 90;
            st[0] = Math.min(100, st[0] + 25);
            hopAt = now;
            for (int i = 0; i < 3; i++) parts.add(new float[]{getWidth() * petX, getHeight() * 0.6f, (rnd.nextFloat() - 0.5f) * 0.3f, -0.3f, 900, 1});
            say(st[0] >= 100 ? "No căng bụng rồi! 😋" : "Ngon quá!", true);
            if (give) reward(1);
            feedFood = -1;
        }
        for (int i = parts.size() - 1; i >= 0; i--) {
            float[] q = parts.get(i);
            q[0] += q[2] * getWidth() * dt; q[1] += q[3] * getHeight() * dt; q[4] -= dt * 1000;
            if (q[5] == 2) q[3] += 0.4f * dt;
            if (q[4] <= 0) parts.remove(i);
        }
        if (now - lastSave > 15000) { lastSave = now; save(); }
    }

    @Override
    protected void onDraw(Canvas c) {
        int w = getWidth(), h = getHeight();
        long now = SystemClock.uptimeMillis();
        tick(now);
        rf.set(0, 0, w, h);
        c.save();
        android.graphics.Path clip = new android.graphics.Path();
        clip.addRoundRect(rf, HomeActivity.CARD_R, HomeActivity.CARD_R, android.graphics.Path.Direction.CW);
        c.clipPath(clip);
        if (mode == CHOOSE || pet < 0) { drawChoose(c, w, h); c.restore(); postInvalidateDelayed(50); return; }
        dailyGift();
        // phòng: tường + sàn gỗ
        float fy = h * 0.66f;
        p.setColor(WALLS[wall]); c.drawRect(0, 0, w, fy, p);
        p.setColor(0x0F000000);
        for (int x = 0; x < w; x += 60) c.drawRect(x, 0, x + 30, fy, p);   // sọc giấy dán tường
        p.setColor(0xFFD9A066); c.drawRect(0, fy, w, h, p);
        p.setColor(0x22000000);
        for (float y = fy + 34; y < h; y += 34) c.drawRect(0, y, w, y + 2, p);
        p.setColor(0x33000000); c.drawRect(0, fy - 6, w, fy, p);
        // đồ trang trí
        float isz = h * 0.16f;
        for (int i = 0; i < items.size(); i++) {
            float[] a = items.get(i);
            float s = i == dragItem ? isz * 1.15f : isz;
            drawEmoji(c, ITEMS[(int) a[0]][0], a[1] * w, a[2] * h, s, false);
        }
        // bạn thú
        float grow = 0.85f + 0.02f * level();
        float psz = h * 0.3f * grow;
        float bob = sleeping ? 0 : (float) Math.sin(now / 260.0) * 5;
        float hop = 0;
        if (now - hopAt < 450) hop = (float) Math.sin((now - hopAt) / 450.0 * Math.PI) * 50;
        float px = petX * w, py = h * 0.72f - psz * 0.25f - bob - hop;
        p.setColor(0x22000000);
        c.drawOval(px - psz * 0.35f, h * 0.72f + psz * 0.18f, px + psz * 0.35f, h * 0.72f + psz * 0.3f, p);
        boolean faceRight = targetX > petX + 0.01f || (mode == PLAY && ballX > petX);
        drawEmoji(c, PETS[pet], px, py, psz, faceRight);
        if (mode == BATH) { p.setColor(0x55FFFFFF); c.drawCircle(px, py, psz * 0.55f, p); }
        // bong bóng nhu cầu
        if (!sleeping && mode == ROOM) {
            int need = -1; float low = 35;
            for (int i = 0; i < 4; i++) if (st[i] < low) { low = st[i]; need = i; }
            if (need >= 0) {
                float bx = px + psz * 0.45f, by = py - psz * 0.55f;
                p.setColor(0xF2FFFFFF); c.drawCircle(bx, by, 34, p); c.drawCircle(bx - 30, by + 32, 9, p);
                drawEmoji(c, STAT_ICON[need], bx, by, 46, false);
            }
        }
        // hạt hiệu ứng
        for (float[] q : parts) {
            float a = Math.min(1, q[4] / 400f);
            if (q[5] == 0) { p.setColor(((int) (a * 170) << 24) | 0xFFFFFF); c.drawCircle(q[0], q[1], 10 + (q[4] % 7), p); p.setColor(((int) (a * 200) << 24) | 0x74C0FC); p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(2); c.drawCircle(q[0], q[1], 10 + (q[4] % 7), p); p.setStyle(Paint.Style.FILL); }
            else drawEmoji(c, q[5] == 1 ? "❤️" : q[5] == 2 ? "⭐" : "💤", q[0], q[1], 40, false);
        }
        if (mode == PLAY) drawEmoji(c, "🏀", ballX * w, ballY * h, h * 0.11f, false);
        if (feedFood >= 0) {
            float t = Math.min(1, (now - feedAt) / 600f);
            float sx = w * (0.18f + feedFood * 0.128f), sy = h - 60;
            drawEmoji(c, FOODS[feedFood], sx + (px - sx) * t, sy + (py - sy) * t - (float) Math.sin(t * Math.PI) * 80, 64, false);
        }
        if (sleeping) { p.setColor(0x88101530); c.drawRect(0, 0, w, h, p); drawEmoji(c, "🌙", w * 0.9f, h * 0.2f, 70, false); }
        drawHud(c, w, h, now);
        if (mode == FEED) drawFeed(c, w, h);
        if (mode == EDIT) drawEditBar(c, w, h);
        if (mode == SHOP) drawShop(c, w, h);
        c.restore();
        postInvalidateDelayed(33);
    }

    private void drawHud(Canvas c, int w, int h, long now) {
        p.setColor(0xE6FFFFFF);
        rf.set(14, 14, 14 + 4 * 150 + 10, 64);
        c.drawRoundRect(rf, 25, 25, p);
        for (int i = 0; i < 4; i++) {
            float x = 24 + i * 150;
            drawEmoji(c, STAT_ICON[i], x + 18, 39, 34, false);
            p.setColor(0x22000000); rf.set(x + 40, 33, x + 140, 45); c.drawRoundRect(rf, 6, 6, p);
            p.setColor(st[i] < 30 ? 0xFFFA5252 : st[i] < 60 ? 0xFFFAB005 : 0xFF40C057);
            rf.set(x + 40, 33, x + 40 + st[i], 45); c.drawRoundRect(rf, 6, 6, p);
        }
        p.setColor(0xE6FFFFFF);
        rf.set(w - 330, 14, w - 14, 64);
        c.drawRoundRect(rf, 25, 25, p);
        txt.setTextSize(26); txt.setColor(0xFF2B3A55); txt.setTextAlign(Paint.Align.RIGHT);
        c.drawText("⭐ " + stars + "   " + PET_NAMES[pet] + " · cấp " + level(), w - 32, 48, txt);
        txt.setTextAlign(Paint.Align.CENTER);
        if (msg.length() > 0 && now - msgAt < 3500) {
            txt.setTextSize(30);
            float tw = txt.measureText(msg) + 50;
            p.setColor(0xF0FFFFFF);
            rf.set(w / 2f - tw / 2, 84, w / 2f + tw / 2, 138);
            c.drawRoundRect(rf, 27, 27, p);
            txt.setColor(0xFF2B3A55);
            c.drawText(msg, w / 2f, 122, txt);
        }
    }

    private void drawFeed(Canvas c, int w, int h) {
        p.setColor(0xEEFFFFFF);
        rf.set(w * 0.1f, h - 110, w * 0.9f, h - 12);
        c.drawRoundRect(rf, 30, 30, p);
        for (int i = 0; i < FOODS.length; i++) drawEmoji(c, FOODS[i], w * (0.18f + i * 0.128f), h - 60, 70, false);
    }

    private static final String EDIT_HINT = "Kéo đồ để xếp phòng · kéo vào 🗑️ để cất đi";

    private float doneX(int w) { txt.setTextSize(24); return w / 2f + (txt.measureText(EDIT_HINT) + 150) / 2f - 60; }   // tâm nút "Xong"

    private void drawEditBar(Canvas c, int w, int h) {
        txt.setTextSize(24);
        float tw = txt.measureText(EDIT_HINT), bw = tw + 150, l = w / 2f - bw / 2f;
        p.setColor(0xEEFFFFFF);
        rf.set(l, 84, l + bw, 138);
        c.drawRoundRect(rf, 27, 27, p);
        txt.setColor(0xFF2B3A55); txt.setTextAlign(Paint.Align.LEFT);
        c.drawText(EDIT_HINT, l + 24, 120, txt);
        txt.setTextAlign(Paint.Align.CENTER);
        float dx = doneX(w);
        p.setColor(0xFF7950F2);
        rf.set(dx - 50, 90, dx + 50, 132);
        c.drawRoundRect(rf, 21, 21, p);
        txt.setTextSize(24); txt.setColor(0xFFFFFFFF);
        c.drawText("Xong", dx, 120, txt);
        p.setColor(dragItem >= 0 ? 0xFFFFC9C9 : 0xEEFFFFFF);
        c.drawCircle(w - 70, h - 70, 50, p);
        drawEmoji(c, "🗑️", w - 70, h - 70, 56, false);
    }

    private float cell(int w) { return (w - 120) / 6f; }

    private void drawShop(Canvas c, int w, int h) {
        p.setColor(0xF7FFFFFF);
        rf.set(30, 20, w - 30, h - 20);
        c.drawRoundRect(rf, 26, 26, p);
        txt.setTextSize(32); txt.setColor(0xFF2B3A55); txt.setTextAlign(Paint.Align.LEFT);
        c.drawText("Cửa hàng · bé có ⭐ " + stars, 60, 70, txt);
        txt.setTextAlign(Paint.Align.CENTER);
        drawEmoji(c, "✖️", w - 75, 58, 44, false);
        float cw = cell(w), ch = (h - 190) / 4f;
        int n = ITEMS.length + WALLS.length;
        for (int k = 0; k < n; k++) {
            float x = 60 + (k % 6) * cw, y = 96 + (k / 6) * ch;
            p.setColor(0xFFF1F3F5);
            rf.set(x + 4, y + 4, x + cw - 4, y + ch - 4);
            c.drawRoundRect(rf, 16, 16, p);
            String label; int price; boolean owned = false;
            if (k < ITEMS.length) {
                drawEmoji(c, ITEMS[k][0], x + cw * 0.3f, y + ch / 2f, Math.min(ch * 0.7f, 64), false);
                label = ITEMS[k][1]; price = Integer.parseInt(ITEMS[k][2]);
            } else {
                int wi = k - ITEMS.length;
                p.setColor(WALLS[wi]); rf.set(x + 16, y + ch * 0.22f, x + cw * 0.45f, y + ch * 0.78f); c.drawRoundRect(rf, 10, 10, p);
                label = wi == wall ? "Tường (đang dùng)" : "Màu tường";
                owned = (wallsOwned & (1 << wi)) != 0;
                price = WALL_PRICE[wi];
            }
            txt.setTextAlign(Paint.Align.LEFT);
            txt.setTextSize(19); txt.setColor(0xFF2B3A55);
            c.drawText(label, x + cw * 0.52f, y + ch * 0.45f, txt);
            txt.setTextSize(20); txt.setColor(owned ? 0xFF2F9E44 : stars >= price ? 0xFFE67700 : 0xFFADB5BD);
            c.drawText(owned ? "Đã có" : "⭐ " + price, x + cw * 0.52f, y + ch * 0.75f, txt);
            txt.setTextAlign(Paint.Align.CENTER);
        }
        p.setColor(0xFFE7F5FF);
        rf.set(60, h - 84, 400, h - 34);
        c.drawRoundRect(rf, 25, 25, p);
        txt.setTextSize(24); txt.setColor(0xFF1971C2);
        c.drawText("Đổi bạn thú 🐾", 230, h - 50, txt);
    }

    private void drawChoose(Canvas c, int w, int h) {
        p.setColor(0xFFFFF4E6); c.drawRect(0, 0, w, h, p);
        txt.setTextSize(40); txt.setColor(0xFF2B3A55);
        c.drawText("Chọn bạn thú của bé", w / 2f, h * 0.2f, txt);
        float cw = w / 6f;
        long now = SystemClock.uptimeMillis();
        for (int i = 0; i < PETS.length; i++) {
            float cx = cw * (i + 0.5f), cy = h * 0.5f + (float) Math.sin(now / 300.0 + i) * 8;
            p.setColor(i == pet ? 0xFFFFD8A8 : 0xFFFFFFFF);
            c.drawCircle(cx, h * 0.5f, Math.min(cw * 0.42f, h * 0.2f), p);
            drawEmoji(c, PETS[i], cx, cy, Math.min(cw * 0.6f, h * 0.26f), false);
            txt.setTextSize(26);
            c.drawText(PET_NAMES[i], cx, h * 0.5f + Math.min(cw * 0.42f, h * 0.2f) + 44, txt);
        }
    }

    // ── chạm ──
    @Override
    public boolean onTouchEvent(MotionEvent e) {
        int w = getWidth(), h = getHeight();
        float x = e.getX(), y = e.getY();
        int act = e.getActionMasked();
        long now = SystemClock.uptimeMillis();
        if (mode == CHOOSE || pet < 0) {
            if (act == MotionEvent.ACTION_DOWN) {
                int i = (int) (x / (w / 6f));
                if (i >= 0 && i < 6 && Math.abs(y - h * 0.5f) < h * 0.25f) {
                    boolean first = pet < 0;
                    pet = i; mode = ROOM; sleeping = false;
                    if (first) { for (int k = 0; k < 4; k++) st[k] = 80; }
                    save();
                    say("Xin chào, mình là " + PET_NAMES[i] + "!", true);
                    hopAt = now;
                }
            }
            return true;
        }
        float psz = h * 0.3f * (0.85f + 0.02f * level());
        float px = petX * w, py = h * 0.72f - psz * 0.25f;
        boolean onPet = Math.abs(x - px) < psz * 0.45f && Math.abs(y - py) < psz * 0.45f;
        switch (mode) {
            case SHOP:
                if (act != MotionEvent.ACTION_DOWN) return true;
                if (x > w - 120 && y < 110) { mode = ROOM; return true; }
                if (x > 60 && x < 400 && y > h - 84 && y < h - 34) { mode = CHOOSE; return true; }
                float cw = cell(w), ch = (h - 190) / 4f;
                int col = (int) ((x - 60) / cw), row = (int) ((y - 96) / ch);
                if (x < 60 || col > 5 || y < 96 || row > 3) return true;
                int k = row * 6 + col;
                if (k < ITEMS.length) {
                    int price = Integer.parseInt(ITEMS[k][2]);
                    if (stars < price) { say("Cần thêm " + (price - stars) + " sao nữa, bé chăm " + PET_NAMES[pet] + " để có sao nhé", true); return true; }
                    stars -= price;
                    items.add(new float[]{k, 0.15f + rnd.nextFloat() * 0.7f, 0.25f + rnd.nextFloat() * 0.3f});
                    mode = EDIT; say("Đã mua " + ITEMS[k][1] + "! Kéo để đặt vào phòng", true); save();
                } else if (k < ITEMS.length + WALLS.length) {
                    int wi = k - ITEMS.length;
                    if ((wallsOwned & (1 << wi)) == 0) {
                        if (stars < WALL_PRICE[wi]) { say("Cần thêm " + (WALL_PRICE[wi] - stars) + " sao nữa", true); return true; }
                        stars -= WALL_PRICE[wi]; wallsOwned |= 1 << wi;
                    }
                    wall = wi; mode = ROOM; say("Phòng mới đẹp quá!", true); save();
                }
                return true;
            case EDIT:
                if (act == MotionEvent.ACTION_DOWN) {
                    if (Math.abs(x - doneX(w)) < 60 && y > 84 && y < 140) { mode = ROOM; save(); return true; }
                    float isz = h * 0.16f;
                    for (int i = items.size() - 1; i >= 0; i--) {
                        float[] a = items.get(i);
                        if (Math.abs(x - a[1] * w) < isz * 0.5f && Math.abs(y - a[2] * h) < isz * 0.5f) { dragItem = i; dragOX = a[1] * w - x; dragOY = a[2] * h - y; break; }
                    }
                } else if (act == MotionEvent.ACTION_MOVE && dragItem >= 0) {
                    float[] a = items.get(dragItem);
                    a[1] = Math.max(0.03f, Math.min(0.97f, (x + dragOX) / w));
                    a[2] = Math.max(0.12f, Math.min(0.95f, (y + dragOY) / h));
                } else if ((act == MotionEvent.ACTION_UP || act == MotionEvent.ACTION_CANCEL) && dragItem >= 0) {
                    if (Math.hypot(x - (w - 70), y - (h - 70)) < 70) { items.remove(dragItem); say("Đã cất đi", false); }
                    dragItem = -1; save();
                }
                return true;
            case FEED:
                if (act != MotionEvent.ACTION_DOWN) return true;
                if (y > h - 115 && x > w * 0.1f && x < w * 0.9f) {
                    int f = Math.round((x / w - 0.18f) / 0.128f);
                    if (f >= 0 && f < FOODS.length && feedFood < 0) { feedFood = f; feedAt = now; }
                    return true;
                }
                if (!onPet) mode = ROOM;
                return true;
            case BATH:
                if (act == MotionEvent.ACTION_MOVE && onPet) {
                    st[1] = Math.min(100, st[1] + 0.8f);
                    if (rnd.nextFloat() < 0.5f) parts.add(new float[]{x, y, (rnd.nextFloat() - 0.5f) * 0.1f, -0.1f - rnd.nextFloat() * 0.1f, 900, 0});
                    if (st[1] >= 100 && !bathRewarded) {
                        bathRewarded = true; reward(2); say("Thơm tho sạch sẽ rồi! ✨", true); hopAt = now;
                        mode = ROOM;
                    }
                } else if (act == MotionEvent.ACTION_DOWN && !onPet && y < h * 0.4f) mode = ROOM;
                return true;
            case PLAY:
                if (act != MotionEvent.ACTION_DOWN) return true;
                if (Math.hypot(x - ballX * w, y - ballY * h) < h * 0.1f) {
                    catches++; st[2] = Math.min(100, st[2] + 12); st[3] = Math.max(0, st[3] - 3);
                    reward(1); hopAt = now;
                    if (st[2] >= 100 || catches >= 8) { mode = ROOM; say("Vui quá! Nghỉ chút nhé 😄", true); }
                    else { say("Bắt được " + catches + "!", false); launchBall(); }
                }
                return true;
            default:
                if (act == MotionEvent.ACTION_DOWN && onPet) {
                    if (sleeping) { say("Suỵt… " + PET_NAMES[pet] + " đang ngủ", false); return true; }
                    hopAt = now; st[2] = Math.min(100, st[2] + 2);
                    parts.add(new float[]{px, py - psz * 0.4f, 0, -0.15f, 900, 1});
                    String[] lines = st[0] < 35 ? new String[]{"Mình đói bụng quá…"} : st[1] < 35 ? new String[]{"Mình muốn đi tắm!"}
                            : st[3] < 35 ? new String[]{"Mình buồn ngủ rồi…"}
                            : new String[]{"Hihi, nhột quá!", "Bé chơi với mình nha!", "Mình thương bé lắm!", "Hôm nay vui ghê!"};
                    say(lines[rnd.nextInt(lines.length)], true);
                }
                return true;
        }
    }
}

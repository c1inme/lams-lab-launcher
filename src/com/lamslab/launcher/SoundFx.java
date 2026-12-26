package com.lamslab.launcher;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.media.audiofx.AudioEffect;
import android.media.audiofx.BassBoost;
import android.media.audiofx.Equalizer;
import android.media.audiofx.LoudnessEnhancer;
import android.media.audiofx.Virtualizer;

import java.util.HashMap;
import java.util.Map;

/**
 * 2.1.27: Equalizer nhạc. Gắn AudioEffect vào phiên 0 (toàn hệ thống) + phiên riêng do app nhạc báo
 * (ACTION_OPEN/CLOSE_AUDIO_EFFECT_CONTROL_SESSION). Mọi lời gọi AudioEffect bọc try/catch: lỗi không làm launcher crash.
 * Prefs (file "launcher"): eq_on (mặc định false), eq_preset, eq_custom (CSV 10 dB), eq_bass, eq_virt, eq_loud, eq_global_ok.
 */
public final class SoundFx {
    private static SoundFx inst;

    public static synchronized SoundFx get(Context c) {
        if (inst == null) inst = new SoundFx(c.getApplicationContext());
        return inst;
    }

    /** Nhận báo phiên âm thanh từ app nhạc (khai báo trong manifest; HomeActivity còn đăng ký động). */
    public static class Receiver extends BroadcastReceiver {
        @Override
        public void onReceive(Context ctx, Intent in) {
            try {
                if (in == null || in.getAction() == null) return;
                int sid = in.getIntExtra(AudioEffect.EXTRA_AUDIO_SESSION, -1);
                if (sid <= 0) return;
                SoundFx fx = SoundFx.get(ctx);
                if (AudioEffect.ACTION_OPEN_AUDIO_EFFECT_CONTROL_SESSION.equals(in.getAction())) fx.openSession(sid);
                else if (AudioEffect.ACTION_CLOSE_AUDIO_EFFECT_CONTROL_SESSION.equals(in.getAction())) fx.closeSession(sid);
            } catch (Throwable ignored) { }
        }
    }

    private static final class Group {
        Equalizer eq; BassBoost bb; Virtualizer vz; LoudnessEnhancer le;
    }

    // thông số band của máy (đọc 1 lần)
    private static boolean probed;
    private static int[] centers = {60000, 230000, 910000, 3600000, 14000000};   // mHz – dự phòng khi không đọc được
    private static int minMb = -1500, maxMb = 1500;

    private final SharedPreferences prefs;
    private final Map<Integer, Group> sessions = new HashMap<Integer, Group>();
    private final java.util.ArrayList<Integer> openSessionIds = new java.util.ArrayList<Integer>();
    private volatile int lastMusicSessionId = 0;
    private Group global;
    private boolean loudOk = true;

    private SoundFx(Context c) {
        prefs = c.getSharedPreferences("launcher", Context.MODE_PRIVATE);
    }

    // ---------- cấu hình ----------
    public boolean isOn() { return prefs.getBoolean("eq_on", false); }
    public String preset() { return prefs.getString("eq_preset", "flat"); }
    public int bass() { return clamp(prefs.getInt("eq_bass", 0), 0, 1000); }
    public int virt() { return clamp(prefs.getInt("eq_virt", 0), 0, 1000); }
    public int loud() { return clamp(prefs.getInt("eq_loud", 0), 0, 600); }
    public boolean globalOk() { return prefs.getBoolean("eq_global_ok", true); }
    public boolean loudSupported() { return loudOk; }

    /** 10 dB tham chiếu đang dùng (kiểu sẵn hoặc đường cong tuỳ chỉnh). */
    public float[] refDb() {
        String p = preset();
        if ("custom".equals(p)) {
            float[] c = EqCurve.parseCsv(prefs.getString("eq_custom", ""));
            return c != null ? c : EqCurve.presetDb("flat");
        }
        return EqCurve.presetDb(p);
    }

    public void setOn(boolean on) { prefs.edit().putBoolean("eq_on", on).apply(); apply(); }

    /** Chọn kiểu sẵn: đặt luôn bass mặc định của kiểu; "custom" giữ đường cong tuỳ chỉnh đã lưu. */
    public void setPreset(String key) {
        SharedPreferences.Editor e = prefs.edit().putString("eq_preset", key);
        if (!"custom".equals(key)) e.putInt("eq_bass", EqCurve.presetBass(key));
        e.apply();
        apply();
    }

    /** Kéo 1 band: chuyển sang Tuỳ chỉnh, lưu đường cong riêng (không ghi đè kiểu sẵn). */
    public void setBandDb(int band, float db, boolean save) {
        ensureProbe();
        if (band < 0 || band >= centers.length) return;
        float[] ref = refDb().clone();
        double fc = centers[band] / 1000.0;
        double cur = EqCurve.dbAt(ref, fc);
        double span = 1.0;                                   // độ rộng ảnh hưởng (octave) = khoảng cách band kề
        if (band + 1 < centers.length) span = Math.max(span, log2(centers[band + 1] / (double) centers[band]));
        if (band > 0) span = Math.max(span, log2(centers[band] / (double) centers[band - 1]));
        double delta = db - cur;
        for (int i = 0; i < ref.length; i++) {
            double w = 1.0 - Math.abs(log2(EqCurve.REF_HZ[i] / fc)) / span;
            if (w > 0) ref[i] = (float) Math.max(-15, Math.min(15, ref[i] + delta * w));
        }
        SharedPreferences.Editor e = prefs.edit().putString("eq_preset", "custom").putString("eq_custom", EqCurve.toCsv(ref));
        e.apply();
        apply();
    }

    public void setBass(int v) { prefs.edit().putInt("eq_bass", clamp(v, 0, 1000)).apply(); apply(); }
    public void setVirt(int v) { prefs.edit().putInt("eq_virt", clamp(v, 0, 1000)).apply(); apply(); }
    public void setLoud(int v) { prefs.edit().putInt("eq_loud", clamp(v, 0, 600)).apply(); apply(); }

    public void reset() {
        prefs.edit().putString("eq_preset", "flat").putInt("eq_bass", 0).putInt("eq_virt", 0).putInt("eq_loud", 0).apply();
        apply();
    }

    // ---------- thông số band ----------
    public int bandCount() { ensureProbe(); return centers.length; }
    public int bandCenterHz(int b) { ensureProbe(); return centers[b] / 1000; }
    public int minMb() { ensureProbe(); return minMb; }
    public int maxMb() { ensureProbe(); return maxMb; }

    /** dB hiện tại của band b (theo đường cong đang dùng). */
    public float bandDb(int b) {
        ensureProbe();
        return (float) EqCurve.dbAt(refDb(), centers[b] / 1000.0);
    }

    private static synchronized void ensureProbe() {
        if (probed) return;
        probed = true;
        Equalizer e = null;
        try {
            e = new Equalizer(0, 0);
            int n = e.getNumberOfBands();
            if (n > 0) {
                int[] c = new int[n];
                for (int i = 0; i < n; i++) c[i] = e.getCenterFreq((short) i);
                centers = c;
                short[] r = e.getBandLevelRange();
                if (r != null && r.length >= 2) { minMb = r[0]; maxMb = r[1]; }
            }
        } catch (Throwable ignored) {
        } finally {
            try { if (e != null) e.release(); } catch (Throwable ignored) { }
        }
    }

    // ---------- áp hiệu ứng ----------
    /** Áp lại theo prefs (gọi khi khởi động và mỗi lần đổi). Tắt EQ → giải phóng hết. */
    public synchronized void apply() {
        try {
            if (!isOn()) { releaseAll(); return; }
            ensureProbe();
            if (global == null && globalOk()) {
                try {
                    global = create(0);
                    if (global.eq == null) {                           // không tạo được EQ ở phiên 0
                        release(global); global = null;
                        prefs.edit().putBoolean("eq_global_ok", false).apply();
                    }
                } catch (Throwable t) {
                    global = null;
                    prefs.edit().putBoolean("eq_global_ok", false).apply();
                }
            }
            for (Group g : sessions.values()) configure(g, true);
            if (global != null) configure(global, sessions.isEmpty());   // có phiên riêng thì tắt bộ phiên 0 để khỏi cộng dồn
        } catch (Throwable ignored) { }
    }

    /** Cho UI thử lại phiên 0 (vd. sau khi bác tài bật lại). */
    public void retryGlobal() { prefs.edit().putBoolean("eq_global_ok", true).apply(); apply(); }

    /** 2.3.63: Phiên âm thanh nhạc gần nhất (kể cả khi EQ tắt) để AudioTap dự phòng khi phiên 0 toàn 0/lỗi. */
    public int lastMusicSessionId() { return lastMusicSessionId; }

    public synchronized void openSession(int sid) {
        try {
            if (sid <= 0) return;
            openSessionIds.remove(Integer.valueOf(sid));
            openSessionIds.add(sid);
            lastMusicSessionId = sid;
            if (sessions.containsKey(sid)) return;
            if (!isOn()) return;
            Group g = create(sid);
            sessions.put(sid, g);
            apply();
        } catch (Throwable ignored) { }
    }

    public synchronized void closeSession(int sid) {
        try {
            if (sid > 0) {
                openSessionIds.remove(Integer.valueOf(sid));
                lastMusicSessionId = openSessionIds.isEmpty() ? 0 : openSessionIds.get(openSessionIds.size() - 1);
            }
            Group g = sessions.remove(sid);
            if (g != null) release(g);
            apply();
        } catch (Throwable ignored) { }
    }

    public synchronized void releaseAll() {
        try {
            if (global != null) { release(global); global = null; }
            for (Group g : sessions.values()) release(g);
            sessions.clear();
        } catch (Throwable ignored) { }
    }

    private Group create(int sid) {
        Group g = new Group();
        try { g.eq = new Equalizer(1000, sid); } catch (Throwable t) { g.eq = null; }
        try { g.bb = new BassBoost(1000, sid); } catch (Throwable t) { g.bb = null; }
        try { g.vz = new Virtualizer(1000, sid); } catch (Throwable t) { g.vz = null; }
        try { g.le = new LoudnessEnhancer(sid); } catch (Throwable t) { g.le = null; if (sid == 0) loudOk = false; }
        return g;
    }

    private void configure(Group g, boolean enabled) {
        if (g.eq != null) {
            try {
                short[] lv = EqCurve.levelsFor(refDb(), centers, minMb, maxMb);
                int n = Math.min(lv.length, g.eq.getNumberOfBands());
                for (int b = 0; b < n; b++) g.eq.setBandLevel((short) b, lv[b]);
                g.eq.setEnabled(enabled);
            } catch (Throwable ignored) { }
        }
        if (g.bb != null) {
            try {
                if (g.bb.getStrengthSupported()) g.bb.setStrength((short) bass());
                g.bb.setEnabled(enabled && bass() > 0);
            } catch (Throwable ignored) { }
        }
        if (g.vz != null) {
            try {
                if (g.vz.getStrengthSupported()) g.vz.setStrength((short) virt());
                g.vz.setEnabled(enabled && virt() > 0);
            } catch (Throwable ignored) { }
        }
        if (g.le != null) {
            try {
                g.le.setTargetGain(loud());
                g.le.setEnabled(enabled && loud() > 0);
            } catch (Throwable ignored) { }
        }
    }

    private static void release(Group g) {
        try { if (g.eq != null) g.eq.release(); } catch (Throwable ignored) { }
        try { if (g.bb != null) g.bb.release(); } catch (Throwable ignored) { }
        try { if (g.vz != null) g.vz.release(); } catch (Throwable ignored) { }
        try { if (g.le != null) g.le.release(); } catch (Throwable ignored) { }
        g.eq = null; g.bb = null; g.vz = null; g.le = null;
    }

    private static int clamp(int v, int lo, int hi) { return Math.max(lo, Math.min(hi, v)); }
    private static double log2(double v) { return Math.log(v) / Math.log(2); }
}

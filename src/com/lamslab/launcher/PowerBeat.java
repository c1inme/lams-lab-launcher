package com.lamslab.launcher;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.PowerManager;
import android.os.SystemClock;
import org.json.JSONObject;

/**
 * 2.3.15: lớp Android của {@link PowerLog}. Nhịp tim 10 s (apply, commit mỗi 30 s) gọi từ ObdKeepService (sống cả khi màn tắt)
 * và từ HomeActivity; trạng thái lưu ở SharedPreferences "power_log". Event "power" để HomeActivity đẩy qua ObdRecorder.
 */
public final class PowerBeat {
    private static final PowerLog log = new PowerLog();
    private static boolean inited;
    private static long lastBeatAt, lastCommitAt;
    private static JSONObject pending;   // event "power" chờ ObdRecorder (tạo sau onCreate)

    private PowerBeat() { }

    private static SharedPreferences sp(Context c) { return c.getApplicationContext().getSharedPreferences("power_log", Context.MODE_PRIVATE); }

    private static synchronized void init(Context c) {
        if (inited) return;
        inited = true;
        SharedPreferences p = sp(c);
        log.wall = p.getLong("wall", 0); log.elapsed = p.getLong("el", 0); log.offAt = p.getLong("off", 0);
        log.ign = p.getInt("ign", -1); log.screen = p.getBoolean("scr", true);
        log.lossAt = p.getLong("loss_at", 0); log.lossAfterOffS = p.getLong("loss_off", -1);
        log.contAt = p.getLong("cont_at", 0); log.contOffS = p.getLong("cont_off", -1);
        PowerLog.Ev e = log.atStart(System.currentTimeMillis(), SystemClock.elapsedRealtime());
        if (e != null) { pending = toJson(e); save(p, true); }
    }

    private static void save(SharedPreferences p, boolean commit) {
        SharedPreferences.Editor ed = p.edit().putLong("wall", log.wall).putLong("el", log.elapsed).putLong("off", log.offAt)
                .putInt("ign", log.ign).putBoolean("scr", log.screen)
                .putLong("loss_at", log.lossAt).putLong("loss_off", log.lossAfterOffS)
                .putLong("cont_at", log.contAt).putLong("cont_off", log.contOffS);
        if (commit) ed.commit(); else ed.apply();
    }

    static JSONObject toJson(PowerLog.Ev e) {
        try {
            JSONObject o = new JSONObject();
            if ("reboot".equals(e.kind)) {
                o.put("boot_at", e.bootAt).put("last_beat", e.lastBeat).put("off_at", e.offAt)
                        .put("alive_after_off_s", e.aliveAfterOffS).put("gap_s", e.gapS);
            } else {
                o.put("continuous", true).put("off_at", e.offAt).put("on_at", e.onAt).put("off_s", e.offS);
            }
            return o;
        } catch (Throwable t) { return null; }
    }

    /** Gọi định kỳ (≥10 s/lần được tự lọc) từ Service/Activity. */
    public static synchronized void beat(Context c) {
        try {
            init(c);
            long ela = SystemClock.elapsedRealtime();
            if (lastBeatAt != 0 && ela - lastBeatAt < 9000) return;
            lastBeatAt = ela;
            boolean scr = true;
            try { scr = ((PowerManager) c.getSystemService(Context.POWER_SERVICE)).isInteractive(); } catch (Throwable ignore) { }
            log.beat(System.currentTimeMillis(), ela, scr);
            boolean commit = ela - lastCommitAt >= 30000;
            if (commit) lastCommitAt = ela;
            save(sp(c), commit);
        } catch (Throwable ignored) { }
    }

    /** Lượt đọc thân xe hợp lệ. Trả event "continuous" (nếu có) để ghi qua ObdRecorder. */
    public static synchronized JSONObject onIgn(Context c, boolean on) {
        try {
            init(c);
            int before = log.ign;
            PowerLog.Ev e = log.onIgn(on, System.currentTimeMillis());
            if (e != null || log.ign != before) save(sp(c), true);   // chỉ ghi lúc đổi trạng thái
            return e == null ? null : toJson(e);
        } catch (Throwable t) { return null; }
    }

    /** Event "reboot" chờ ghi (1 lần). */
    public static synchronized JSONObject takePending(Context c) {
        init(c);
        JSONObject o = pending;
        pending = null;
        return o;
    }

    public static synchronized String describe(Context c) {
        init(c);
        return log.describe();
    }
}

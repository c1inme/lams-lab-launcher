package com.lamslab.launcher;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Lập lịch poll các nhóm lệnh OBDb theo freq (giây), ghép lệnh AT setup khi đổi header,
 * và lùi 60 s nếu nhóm lỗi NO DATA / 7F 3 lần liên tiếp. Java thuần, không android.*.
 */
public final class ObdbPoller {
    public static final double MIN_FREQ_S = 0.25;
    public static final double BLE_MIN_FREQ_S = 0.5;
    public static final int BACKOFF_FAIL_THRESHOLD = 3;
    public static final long BACKOFF_MS = 60_000L;

    /** Cặp (nhóm lệnh OBDb, chuỗi lệnh đầy đủ gồm AT setup + request hex) trả về trong 1 vòng poll. */
    public static final class PollItem {
        public final ObdbGlossary.ObdbCommand command;
        public final String[] wireCommands;

        public PollItem(ObdbGlossary.ObdbCommand command, String[] wireCommands) {
            this.command = command;
            this.wireCommands = wireCommands;
        }
    }

    private static final class EntryState {
        final ObdbGlossary.ObdbCommand cmd;
        final long periodMs;
        final int order;
        long lastPollMs = Long.MIN_VALUE;
        int consecutiveFailures = 0;
        long backoffUntilMs = 0L;

        EntryState(ObdbGlossary.ObdbCommand cmd, long periodMs, int order) {
            this.cmd = cmd;
            this.periodMs = periodMs;
            this.order = order;
        }
    }

    private final boolean bleMode;
    private final Map<String, EntryState> states = new LinkedHashMap<String, EntryState>();
    private ObdbGlossary.ObdbCommand lastSentCmd = null;
    private long lastNowMs = 0L;

    public ObdbPoller(ObdbGlossary glossary) {
        this(glossary == null ? Collections.<ObdbGlossary.ObdbCommand>emptyList() : glossary.commands(), false);
    }

    public ObdbPoller(ObdbGlossary glossary, boolean bleMode) {
        this(glossary == null ? Collections.<ObdbGlossary.ObdbCommand>emptyList() : glossary.commands(), bleMode);
    }

    public ObdbPoller(List<ObdbGlossary.ObdbCommand> commands) {
        this(commands, false);
    }

    public ObdbPoller(List<ObdbGlossary.ObdbCommand> commands, boolean bleMode) {
        this.bleMode = bleMode;
        if (commands != null) {
            int idx = 0;
            for (ObdbGlossary.ObdbCommand cmd : commands) {
                if (cmd == null) continue;
                if (ObdbGlossary.STATUS_REJECTED.equals(cmd.status)) continue;
                String req = cmd.requestHex();
                if (!ObdParse.isAllowedCommand(req)) continue;
                String key = cmd.key();
                if (states.containsKey(key)) continue;
                long periodMs = computePeriodMs(cmd.freq, bleMode);
                states.put(key, new EntryState(cmd, periodMs, idx++));
            }
        }
    }

    /** Tính chu kỳ poll (ms): tối thiểu 0.25 s; trên BLE làm tròn lên bội 0.5 s (tối thiểu 0.5 s). */
    public static long computePeriodMs(double freqSec, boolean bleMode) {
        double f = (Double.isNaN(freqSec) || freqSec <= 0.0) ? 1.0 : freqSec;
        if (f < MIN_FREQ_S) f = MIN_FREQ_S;
        if (bleMode) {
            if (f < BLE_MIN_FREQ_S) {
                f = BLE_MIN_FREQ_S;
            } else {
                f = Math.ceil(f * 2.0 - 1e-9) / 2.0;
            }
        }
        return Math.round(f * 1000.0);
    }

    public int commandCount() {
        return states.size();
    }

    public boolean isBleMode() {
        return bleMode;
    }

    /** Đặt lại trạng thái header trước đó (vd sau khi vòng OBD chuẩn đổi sang ATSH 7DF). */
    public void resetHeader() {
        this.lastSentCmd = null;
    }

    /**
     * Trả danh sách các chuỗi lệnh (AT setup nếu đổi header + request hex) của những nhóm đến hạn tại {@code nowMs}.
     * Mỗi nhóm xuất hiện tối đa 1 lần trong một lượt gọi.
     */
    public List<String[]> due(long nowMs) {
        List<PollItem> items = dueItems(nowMs);
        List<String[]> out = new ArrayList<String[]>(items.size());
        for (PollItem item : items) {
            out.add(item.wireCommands);
        }
        return out;
    }

    /** Tương tự {@link #due(long)} nhưng kèm tham chiếu {@link ObdbGlossary.ObdbCommand} để giải mã và markDone. */
    public List<PollItem> dueItems(long nowMs) {
        this.lastNowMs = nowMs;
        List<EntryState> ready = new ArrayList<EntryState>();
        for (EntryState st : states.values()) {
            if (nowMs < st.backoffUntilMs) continue;
            if (st.lastPollMs == Long.MIN_VALUE || (nowMs - st.lastPollMs) >= st.periodMs) {
                ready.add(st);
            }
        }
        // Gom nhóm theo (hdr, rax, fcm1) để giảm số lần đổi header AT, giữ ổn định thứ tự cũ trong cùng header
        Collections.sort(ready, new Comparator<EntryState>() {
            @Override
            public int compare(EntryState a, EntryState b) {
                int c = a.cmd.hdr.compareTo(b.cmd.hdr);
                if (c != 0) return c;
                c = a.cmd.effectiveRax().compareTo(b.cmd.effectiveRax());
                if (c != 0) return c;
                if (a.cmd.fcm1 != b.cmd.fcm1) return a.cmd.fcm1 ? 1 : -1;
                return Integer.compare(a.order, b.order);
            }
        });

        List<PollItem> out = new ArrayList<PollItem>(ready.size());
        ObdbGlossary.ObdbCommand prev = this.lastSentCmd;
        for (EntryState st : ready) {
            List<String> atSetup = ObdbHeader.setup(prev, st.cmd);
            String[] wire = new String[atSetup.size() + 1];
            for (int i = 0; i < atSetup.size(); i++) {
                wire[i] = atSetup.get(i);
            }
            wire[atSetup.size()] = st.cmd.requestHex();
            out.add(new PollItem(st.cmd, wire));
            prev = st.cmd;
        }
        this.lastSentCmd = prev;
        return out;
    }

    /** 2.3.4: đánh dấu đến hạn NGAY (xoá mốc poll + backoff) cho mọi nhóm lệnh có chứa 1 trong các tín hiệu {@code signalIds}. Trả số nhóm được đánh dấu. */
    public int forceDue(String... signalIds) {
        if (signalIds == null) return 0;
        int n = 0;
        for (EntryState st : states.values()) {
            boolean hit = false;
            for (int i = 0; i < st.cmd.signals.size() && !hit; i++) {
                String id = st.cmd.signals.get(i).id;
                for (String w : signalIds) if (w != null && w.equals(id)) { hit = true; break; }
            }
            if (hit) { st.lastPollMs = Long.MIN_VALUE; st.backoffUntilMs = 0L; st.consecutiveFailures = 0; n++; }
        }
        return n;
    }

    /** Ghi nhận kết quả poll cho {@code cmd} tại mốc thời gian của lượt {@link #due(long)} gần nhất. */
    public void markDone(ObdbGlossary.ObdbCommand cmd, boolean ok) {
        markDone(cmd, ok, this.lastNowMs);
    }

    /** Ghi nhận kết quả poll cho {@code cmd} tại mốc {@code nowMs}. Lỗi 3 lần liền ⇒ lùi 60 s. */
    public void markDone(ObdbGlossary.ObdbCommand cmd, boolean ok, long nowMs) {
        if (cmd == null) return;
        markDoneByKey(cmd.key(), ok, nowMs);
    }

    public void markDoneByKey(String cmdKey, boolean ok, long nowMs) {
        if (cmdKey == null) return;
        EntryState st = states.get(cmdKey);
        if (st == null) return;
        st.lastPollMs = nowMs;
        if (ok) {
            st.consecutiveFailures = 0;
            st.backoffUntilMs = 0L;
        } else {
            st.consecutiveFailures++;
            if (st.consecutiveFailures >= BACKOFF_FAIL_THRESHOLD) {
                st.backoffUntilMs = nowMs + BACKOFF_MS;
            }
        }
    }

    /** Kiểm tra nhanh phản hồi ELM327 có phải lỗi NO DATA / 7F / ERROR không. */
    public static boolean isErrorResponse(String resp) {
        if (resp == null) return true;
        String up = resp.toUpperCase(Locale.ROOT).trim();
        if (up.isEmpty()) return true;
        if (up.contains("NO DATA") || up.contains("ERROR") || up.contains("UNABLE")
                || up.contains("STOPPED") || up.equals("?")) {
            return true;
        }
        String norm = ObdParse.normalizeResp(up);
        return norm.isEmpty() || norm.startsWith("7F");
    }

    /** Số lần lỗi liên tiếp hiện tại của 1 nhóm lệnh (hữu ích cho test / chẩn đoán). */
    public int consecutiveFailures(ObdbGlossary.ObdbCommand cmd) {
        if (cmd == null) return 0;
        EntryState st = states.get(cmd.key());
        return st == null ? 0 : st.consecutiveFailures;
    }

    /** Mốc thời gian hết backoff của 1 nhóm lệnh (0 nếu không backoff). */
    public long backoffUntilMs(ObdbGlossary.ObdbCommand cmd) {
        if (cmd == null) return 0L;
        EntryState st = states.get(cmd.key());
        return st == null ? 0L : st.backoffUntilMs;
    }
}

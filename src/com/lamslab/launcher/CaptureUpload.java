package com.lamslab.launcher;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.io.RandomAccessFile;
import java.security.MessageDigest;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.HashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TimeZone;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Tải ảnh/video quay màn hình lên máy chủ (nếu kết nối) theo từng chunk (mặc định 5 MB),
 * có lưu trạng thái để tiếp tục (resume) từ phần (part) chưa xong khi rớt mạng.
 * Lớp Java thuần (không import android.* / org.json.*) để chạy test trên Mac.
 */
public final class CaptureUpload {
    public static final int DEFAULT_PART_SIZE = 5 * 1024 * 1024;   // 5 MB
    public static final long MAX_IMAGE_BYTES = 10L * 1024 * 1024;  // 10 MB
    public static final long MAX_VIDEO_BYTES = 300L * 1024 * 1024; // 300 MB
    public static final String KIND_VIDEO = "video";
    public static final String KIND_IMAGE = "image";

    private CaptureUpload() { }

    /** Đặt tên tệp theo mẫu lams-YYYYMMDD-HHmmss.mp4 hoặc .png (giờ hệ thống). */
    public static String formatFileName(String kind, long epochMs) {
        return formatFileName(kind, epochMs, TimeZone.getDefault());
    }

    /** Đặt tên tệp theo mẫu lams-YYYYMMDD-HHmmss.mp4 / .png với múi giờ chỉ định (dùng cho test). */
    public static String formatFileName(String kind, long epochMs, TimeZone tz) {
        SimpleDateFormat df = new SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US);
        df.setTimeZone(tz != null ? tz : TimeZone.getDefault());
        String ext = KIND_IMAGE.equals(kind) ? "png" : "mp4";
        return "lams-" + df.format(new Date(epochMs)) + "." + ext;
    }

    /** Kiểm tra có phải tệp ảnh/video do launcher tạo không (bỏ qua tệp ẩn .state). */
    public static boolean isCaptureFile(String name) {
        if (name == null || name.startsWith(".")) return false;
        String low = name.toLowerCase(Locale.US);
        return low.startsWith("lams-") && (low.endsWith(".mp4") || low.endsWith(".png"));
    }

    public static String kindForName(String name) {
        if (name != null) {
            String low = name.toLowerCase(Locale.US);
            if (low.endsWith(".png") || low.endsWith(".jpg") || low.endsWith(".jpeg")) return KIND_IMAGE;
        }
        return KIND_VIDEO;
    }

    public static String mimeForName(String name) {
        if (name != null) {
            String low = name.toLowerCase(Locale.US);
            if (low.endsWith(".png")) return "image/png";
            if (low.endsWith(".jpg") || low.endsWith(".jpeg")) return "image/jpeg";
        }
        return "video/mp4";
    }

    public static long maxBytesForKind(String kind) {
        return KIND_IMAGE.equals(kind) ? MAX_IMAGE_BYTES : MAX_VIDEO_BYTES;
    }

    /** Tổng số chunk (đánh số 1..N). */
    public static int partCount(long totalBytes, int partSize) {
        if (totalBytes <= 0) return 0;
        int ps = partSize > 0 ? partSize : DEFAULT_PART_SIZE;
        return (int) ((totalBytes + ps - 1L) / ps);
    }

    /** Trả [offset, length] cho phần thứ partNumber (bắt đầu từ 1). */
    public static long[] chunkRange(long totalBytes, int partSize, int partNumber) {
        if (totalBytes <= 0 || partNumber < 1) return new long[]{0L, 0L};
        int ps = partSize > 0 ? partSize : DEFAULT_PART_SIZE;
        long offset = (long) (partNumber - 1) * (long) ps;
        if (offset >= totalBytes) return new long[]{0L, 0L};
        long len = Math.min((long) ps, totalBytes - offset);
        return new long[]{offset, len};
    }

    public static String formatBytes(long bytes) {
        if (bytes < 0) bytes = 0;
        if (bytes < 1024) return bytes + " B";
        if (bytes < 1024 * 1024) return String.format(Locale.US, "%.0f KB", bytes / 1024.0);
        return String.format(Locale.US, "%.1f MB", bytes / (1024.0 * 1024.0));
    }

    /** Tính SHA-1 hex chữ thường (40 ký tự) của nội dung tệp theo luồng 64 KB. */
    public static String sha1Hex(File file) {
        if (file == null || !file.isFile()) return "";
        FileInputStream fis = null;
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-1");
            fis = new FileInputStream(file);
            byte[] buf = new byte[64 * 1024];
            int n;
            while ((n = fis.read(buf)) > 0) {
                md.update(buf, 0, n);
            }
            byte[] dig = md.digest();
            char[] hex = new char[dig.length * 2];
            final char[] digits = "0123456789abcdef".toCharArray();
            for (int i = 0; i < dig.length; i++) {
                int v = dig[i] & 0xFF;
                hex[i * 2] = digits[v >>> 4];
                hex[i * 2 + 1] = digits[v & 0x0F];
            }
            return new String(hex);
        } catch (Throwable t) {
            return "";
        } finally {
            if (fis != null) try { fis.close(); } catch (Throwable ignored) { }
        }
    }

    // ───────────── dữ liệu & giao diện vận chuyển ─────────────

    public static final class Meta {
        public String kind;
        public String mime;
        public int durationS;
        public int width;
        public int height;
        public String note = "";

        public Meta() { }

        public Meta(String kind, String mime, int durationS, int width, int height, String note) {
            this.kind = kind;
            this.mime = mime;
            this.durationS = durationS;
            this.width = width;
            this.height = height;
            this.note = note == null ? "" : note;
        }
    }

    public static final class InitResult {
        public boolean ok;
        public int httpCode;
        public String id = "";
        public int partSize = DEFAULT_PART_SIZE;
        public boolean already;
        public String error = "";
    }

    public static final class PartResult {
        public boolean ok;
        public int httpCode;
        public String error = "";
    }

    public static final class CompleteResult {
        public boolean ok;
        public int httpCode;
        public String error = "";
    }

    public interface Transport {
        InitResult init(String kind, String mime, long bytes, int durationS, int width, int height, String note);
        PartResult uploadPart(String id, int partNumber, byte[] data, int offset, int length);
        CompleteResult complete(String id);
    }

    /** Mở rộng Transport (2.1.84) để gửi thêm tên tệp và SHA-1 chống gửi trùng; giữ tương thích Transport cũ. */
    public interface TransportV2 extends Transport {
        InitResult init(String kind, String mime, long bytes, int durationS, int width, int height, String note, String name, String sha1);
    }

    public interface ProgressListener {
        void onProgress(String fileName, long doneBytes, long totalBytes, int partDone, int totalParts);
    }

    /** Trạng thái tải lên & siêu dữ liệu kèm theo tệp (lưu ra tệp ẩn để resume sau khi rớt mạng / khởi động lại). */
    public static final class State {
        public String uploadId = "";
        public int partSize = DEFAULT_PART_SIZE;
        public int nextPart = 1;
        public int totalParts = 0;
        public long fileBytes = 0;
        public long fileMtime = 0;
        public boolean done = false;
        public long uploadedAt = 0;
        public String lastError = "";
        public int durationS = 0;
        public int width = 0;
        public int height = 0;
        public String note = "";
        public String sha1 = "";

        public String serialize() {
            StringBuilder sb = new StringBuilder(256);
            sb.append("upload_id=").append(esc(uploadId)).append('\n');
            sb.append("part_size=").append(partSize).append('\n');
            sb.append("next_part=").append(nextPart).append('\n');
            sb.append("total_parts=").append(totalParts).append('\n');
            sb.append("file_bytes=").append(fileBytes).append('\n');
            sb.append("file_mtime=").append(fileMtime).append('\n');
            sb.append("done=").append(done ? "1" : "0").append('\n');
            sb.append("uploaded_at=").append(uploadedAt).append('\n');
            sb.append("last_error=").append(esc(lastError)).append('\n');
            sb.append("duration_s=").append(durationS).append('\n');
            sb.append("width=").append(width).append('\n');
            sb.append("height=").append(height).append('\n');
            sb.append("note=").append(esc(note)).append('\n');
            sb.append("sha1=").append(esc(sha1)).append('\n');
            return sb.toString();
        }

        public static State parse(String text) {
            State s = new State();
            if (text == null || text.length() == 0) return s;
            String[] lines = text.split("\n");
            for (int i = 0; i < lines.length; i++) {
                String line = lines[i];
                int eq = line.indexOf('=');
                if (eq <= 0) continue;
                String k = line.substring(0, eq).trim();
                String v = unesc(line.substring(eq + 1));
                try {
                    if ("upload_id".equals(k)) s.uploadId = v;
                    else if ("part_size".equals(k)) s.partSize = Integer.parseInt(v);
                    else if ("next_part".equals(k)) s.nextPart = Integer.parseInt(v);
                    else if ("total_parts".equals(k)) s.totalParts = Integer.parseInt(v);
                    else if ("file_bytes".equals(k)) s.fileBytes = Long.parseLong(v);
                    else if ("file_mtime".equals(k)) s.fileMtime = Long.parseLong(v);
                    else if ("done".equals(k)) s.done = "1".equals(v) || "true".equalsIgnoreCase(v);
                    else if ("uploaded_at".equals(k)) s.uploadedAt = Long.parseLong(v);
                    else if ("last_error".equals(k)) s.lastError = v;
                    else if ("duration_s".equals(k)) s.durationS = Integer.parseInt(v);
                    else if ("width".equals(k)) s.width = Integer.parseInt(v);
                    else if ("height".equals(k)) s.height = Integer.parseInt(v);
                    else if ("note".equals(k)) s.note = v;
                    else if ("sha1".equals(k)) s.sha1 = v;
                } catch (Throwable ignored) { }
            }
            if (s.partSize <= 0) s.partSize = DEFAULT_PART_SIZE;
            if (s.nextPart < 1) s.nextPart = 1;
            return s;
        }

        private static String esc(String s) {
            if (s == null) return "";
            return s.replace("\\", "\\\\").replace("\n", "\\n").replace("\r", "");
        }

        private static String unesc(String s) {
            if (s == null || s.length() == 0) return "";
            StringBuilder out = new StringBuilder(s.length());
            for (int i = 0; i < s.length(); i++) {
                char c = s.charAt(i);
                if (c == '\\' && i + 1 < s.length()) {
                    char n = s.charAt(++i);
                    if (n == 'n') out.append('\n');
                    else out.append(n);
                } else out.append(c);
            }
            return out.toString();
        }
    }

    public interface StateStore {
        State load(String key);
        void save(String key, State state);
        void remove(String key);
    }

    /** Lưu trạng thái thành tệp ẩn .<tên-tệp>.state (ghi ở stateDir, đọc stateDir trước rồi fallback mediaDir). */
    public static final class FileStateStore implements StateStore {
        private final File mediaDir;
        private final File stateDir;

        public FileStateStore(File dir) {
            this.mediaDir = dir;
            this.stateDir = dir;
        }

        public FileStateStore(File mediaDir, File stateDir) {
            this.mediaDir = mediaDir;
            this.stateDir = stateDir != null ? stateDir : mediaDir;
        }

        private static File stateFileIn(File dir, String key) {
            if (dir == null) return null;
            String safe = key == null ? "unknown" : key.replace('/', '_').replace('\\', '_');
            return new File(dir, "." + safe + ".state");
        }

        private static State readFile(File f) {
            if (f == null || !f.isFile()) return null;
            BufferedReader br = null;
            try {
                br = new BufferedReader(new InputStreamReader(new FileInputStream(f), "UTF-8"));
                StringBuilder sb = new StringBuilder();
                String line;
                while ((line = br.readLine()) != null) sb.append(line).append('\n');
                return State.parse(sb.toString());
            } catch (Throwable t) {
                return null;
            } finally {
                if (br != null) try { br.close(); } catch (Throwable ignored) { }
            }
        }

        @Override
        public State load(String key) {
            State s = readFile(stateFileIn(stateDir, key));
            if (s != null) return s;
            if (mediaDir != null && !mediaDir.equals(stateDir)) {
                return readFile(stateFileIn(mediaDir, key));
            }
            return null;
        }

        @Override
        public void save(String key, State state) {
            if (stateDir == null || state == null) return;
            OutputStreamWriter w = null;
            try {
                if (!stateDir.exists()) stateDir.mkdirs();
                File f = stateFileIn(stateDir, key);
                w = new OutputStreamWriter(new FileOutputStream(f), "UTF-8");
                w.write(state.serialize());
                w.flush();
            } catch (Throwable ignored) {
            } finally {
                if (w != null) try { w.close(); } catch (Throwable ignored) { }
            }
        }

        @Override
        public void remove(String key) {
            try {
                File f = stateFileIn(stateDir, key);
                if (f != null) f.delete();
            } catch (Throwable ignored) { }
            if (mediaDir != null && !mediaDir.equals(stateDir)) {
                try {
                    File f2 = stateFileIn(mediaDir, key);
                    if (f2 != null) f2.delete();
                } catch (Throwable ignored) { }
            }
        }
    }

    public static final class UploadResult {
        public boolean ok;
        public boolean already;
        public String uploadId = "";
        public int partsUploaded;
        public int totalParts;
        public boolean resumed;
        public String error = "";
    }

    /**
     * Tải 1 tệp theo từng chunk và tự resume từ part chưa xong.
     * Chạy đồng bộ trên thread gọi (luôn gọi trên thread nền).
     */
    public static UploadResult uploadFile(File file, Meta meta, Transport transport, StateStore store, ProgressListener listener) {
        UploadResult res = new UploadResult();
        if (file == null || !file.isFile()) { res.error = "Không tìm thấy tệp"; return res; }
        long totalBytes = file.length();
        if (totalBytes <= 0) { res.error = "Tệp rỗng"; return res; }
        if (transport == null) { res.error = "Chưa có kết nối tải lên"; return res; }

        String name = file.getName();
        String kind = meta != null && meta.kind != null && meta.kind.length() > 0 ? meta.kind : kindForName(name);
        String mime = meta != null && meta.mime != null && meta.mime.length() > 0 ? meta.mime : mimeForName(name);
        long maxBytes = maxBytesForKind(kind);
        if (totalBytes > maxBytes) {
            res.error = "Tệp vượt giới hạn (" + formatBytes(maxBytes) + ")";
            return res;
        }

        long mtime = file.lastModified();
        State state = store != null ? store.load(name) : null;
        if (state == null) state = new State();
        if (meta != null) {
            if (meta.durationS > 0) state.durationS = meta.durationS;
            if (meta.width > 0) state.width = meta.width;
            if (meta.height > 0) state.height = meta.height;
            if (meta.note != null && meta.note.length() > 0) state.note = meta.note;
        }

        if (state.done && state.fileBytes == totalBytes && state.fileMtime == mtime) {
            res.ok = true;
            res.uploadId = state.uploadId;
            res.totalParts = state.totalParts;
            return res;
        }

        boolean fileChanged = state.fileBytes != totalBytes || state.fileMtime != mtime;
        boolean canResume = state.uploadId != null && state.uploadId.length() > 0
                && !fileChanged
                && state.partSize > 0 && state.nextPart >= 1;
        if (!canResume) {
            state.uploadId = "";
            state.nextPart = 1;
            state.done = false;
            state.lastError = "";
            if (fileChanged) state.sha1 = "";
            state.fileBytes = totalBytes;
            state.fileMtime = mtime;
        } else if (state.nextPart > 1) {
            res.resumed = true;
        }

        boolean retriedSession = false;
        while (true) {
            if (state.uploadId == null || state.uploadId.length() == 0) {
                if (state.sha1 == null || state.sha1.length() == 0) {
                    state.sha1 = sha1Hex(file);
                }
                InitResult ir = (transport instanceof TransportV2)
                        ? ((TransportV2) transport).init(kind, mime, totalBytes, state.durationS, state.width, state.height, state.note, name, state.sha1)
                        : transport.init(kind, mime, totalBytes, state.durationS, state.width, state.height, state.note);
                if (ir == null || !ir.ok || ((ir.id == null || ir.id.length() == 0) && !ir.already)) {
                    state.lastError = ir != null && ir.error != null && ir.error.length() > 0 ? ir.error : "Khởi tạo tải lên thất bại";
                    if (store != null) store.save(name, state);
                    res.error = state.lastError;
                    return res;
                }
                if (ir.already) {
                    state.uploadId = ir.id != null ? ir.id : "";
                    state.done = true;
                    state.uploadedAt = System.currentTimeMillis();
                    state.lastError = "";
                    state.fileBytes = totalBytes;
                    state.fileMtime = mtime;
                    if (store != null) store.save(name, state);
                    res.ok = true;
                    res.already = true;
                    res.uploadId = state.uploadId;
                    return res;
                }
                state.uploadId = ir.id;
                state.partSize = ir.partSize > 0 ? ir.partSize : DEFAULT_PART_SIZE;
                state.totalParts = partCount(totalBytes, state.partSize);
                state.nextPart = 1;
                state.lastError = "";
                state.fileBytes = totalBytes;
                state.fileMtime = mtime;
                if (store != null) store.save(name, state);
            } else {
                state.totalParts = partCount(totalBytes, state.partSize);
            }

            res.uploadId = state.uploadId;
            res.totalParts = state.totalParts;

            int bufCap = (int) Math.min((long) state.partSize, totalBytes);
            byte[] buf = new byte[Math.max(1, bufCap)];
            RandomAccessFile raf = null;
            boolean sessionExpired = false;
            try {
                raf = new RandomAccessFile(file, "r");
                for (int part = state.nextPart; part <= state.totalParts; part++) {
                    long[] range = chunkRange(totalBytes, state.partSize, part);
                    long offset = range[0];
                    int len = (int) range[1];
                    if (len <= 0) break;
                    if (buf.length < len) buf = new byte[len];
                    raf.seek(offset);
                    raf.readFully(buf, 0, len);

                    PartResult pr = transport.uploadPart(state.uploadId, part, buf, 0, len);
                    if (pr == null || !pr.ok) {
                        int code = pr == null ? 0 : pr.httpCode;
                        if ((code == 404 || code == 410) && !retriedSession) {
                            sessionExpired = true;
                            break;
                        }
                        state.lastError = pr != null && pr.error != null && pr.error.length() > 0 ? pr.error : "Lỗi tải phần " + part;
                        if (store != null) store.save(name, state);
                        res.error = state.lastError;
                        return res;
                    }
                    state.nextPart = part + 1;
                    state.lastError = "";
                    res.partsUploaded++;
                    if (store != null) store.save(name, state);
                    if (listener != null) {
                        long doneBytes = Math.min(totalBytes, offset + len);
                        listener.onProgress(name, doneBytes, totalBytes, part, state.totalParts);
                    }
                }
            } catch (Throwable t) {
                state.lastError = "Lỗi đọc tệp: " + t.getClass().getSimpleName();
                if (store != null) store.save(name, state);
                res.error = state.lastError;
                return res;
            } finally {
                if (raf != null) try { raf.close(); } catch (Throwable ignored) { }
            }

            if (sessionExpired) {
                retriedSession = true;
                res.resumed = false;
                state.uploadId = "";
                state.nextPart = 1;
                if (store != null) store.save(name, state);
                continue;
            }

            CompleteResult cr = transport.complete(state.uploadId);
            if (cr == null || !cr.ok) {
                int code = cr == null ? 0 : cr.httpCode;
                if ((code == 404 || code == 410) && !retriedSession) {
                    retriedSession = true;
                    res.resumed = false;
                    state.uploadId = "";
                    state.nextPart = 1;
                    if (store != null) store.save(name, state);
                    continue;
                }
                state.lastError = cr != null && cr.error != null && cr.error.length() > 0 ? cr.error : "Hoàn tất tải lên thất bại";
                if (store != null) store.save(name, state);
                res.error = state.lastError;
                return res;
            }

            state.done = true;
            state.uploadedAt = System.currentTimeMillis();
            state.lastError = "";
            if (store != null) store.save(name, state);
            res.ok = true;
            return res;
        }
    }

    // ───────────── hàng đợi tải nền không chặn UI ─────────────

    public interface QueueCallback {
        void onStateChanged(String fileName, UploadResult finished);
    }

    public static final class Queue {
        private final ExecutorService exec = Executors.newSingleThreadExecutor();
        private final Transport transport;
        private final Set<String> active = new HashSet<String>();
        private final Map<String, Integer> pct = new ConcurrentHashMap<String, Integer>();

        public Queue(Transport transport) { this.transport = transport; }

        public boolean isActive(String fileName) {
            synchronized (active) { return active.contains(fileName); }
        }

        public int progressPct(String fileName) {
            Integer v = pct.get(fileName);
            return v == null ? -1 : v.intValue();
        }

        public boolean enqueue(final File file, final Meta meta, final QueueCallback cb) {
            return enqueue(file, meta, null, cb);
        }

        public boolean enqueue(final File file, final Meta meta, final StateStore stateStore, final QueueCallback cb) {
            if (file == null || !file.isFile()) return false;
            final String name = file.getName();
            synchronized (active) {
                if (active.contains(name)) return false;
                active.add(name);
            }
            pct.put(name, 0);
            if (cb != null) try { cb.onStateChanged(name, null); } catch (Throwable ignored) { }
            exec.submit(new Runnable() {
                public void run() {
                    UploadResult r = null;
                    try {
                        File parent = file.getParentFile();
                        StateStore store = stateStore != null ? stateStore : (parent != null ? new FileStateStore(parent) : null);
                        r = uploadFile(file, meta, transport, store, new ProgressListener() {
                            public void onProgress(String fn, long doneBytes, long totalBytes, int partDone, int totalParts) {
                                int p = totalBytes > 0 ? (int) Math.min(99L, (doneBytes * 100L) / totalBytes) : 0;
                                pct.put(fn, p);
                                if (cb != null) try { cb.onStateChanged(fn, null); } catch (Throwable ignored) { }
                            }
                        });
                    } catch (Throwable t) {
                        r = new UploadResult();
                        r.error = "Lỗi tải lên: " + t.getClass().getSimpleName();
                    } finally {
                        synchronized (active) { active.remove(name); }
                        pct.remove(name);
                        if (cb != null) try { cb.onStateChanged(name, r); } catch (Throwable ignored) { }
                    }
                }
            });
            return true;
        }

        public void shutdown() {
            try { exec.shutdownNow(); } catch (Throwable ignored) { }
        }
    }
}

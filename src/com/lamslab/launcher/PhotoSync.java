package com.lamslab.launcher;

import java.io.File;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Đồng bộ ảnh từ máy chủ tuỳ chọn (CloudClient) về filesDir/family_photos/&lt;sha1&gt;.jpg.
 * Bản công khai mặc định không kết nối máy chủ; ảnh lưu sẵn trong thư mục vẫn được đọc bình thường.
 */
final class PhotoSync {
    static final String PREF_ON = "photo_sync_on";          // mặc định bật
    static final String PREF_LAST = "photo_sync_last";      // ms lần đồng bộ thành công gần nhất
    static final long PERIOD_MS = 6L * 3600 * 1000;
    static final int MAX_NEW_PER_RUN = 300;
    private static final Object LOCK = new Object();

    static final class Result {
        boolean ok;
        int added, removed, total, failed;
        String error;
        String summary() {
            if (error != null) return error;
            return "Đã đồng bộ " + total + " ảnh (+" + added + " mới, −" + removed + " gỡ" + (failed > 0 ? ", " + failed + " lỗi" : "") + ")";
        }
    }

    static File dir(File filesDir) {
        File d = new File(filesDir, "family_photos");
        if (!d.exists()) d.mkdirs();
        return d;
    }

    /** Các ảnh đã đồng bộ (đường dẫn tuyệt đối, sắp theo tên để thứ tự ổn định). */
    static List<String> localPhotos(File filesDir) {
        java.util.ArrayList<String> out = new java.util.ArrayList<String>();
        File[] fs = dir(filesDir).listFiles();
        if (fs == null) return out;
        java.util.Arrays.sort(fs);
        for (File f : fs) if (f.isFile() && f.getName().endsWith(".jpg") && f.length() > 0) out.add(f.getAbsolutePath());
        return out;
    }

    /** Logic chọn tên tệp từ sha1 – tách riêng để test. */
    static String fileName(String sha1) { return sha1.toLowerCase(Locale.ROOT) + ".jpg"; }

    static Result run(File filesDir) {
        Result r = new Result();
        synchronized (LOCK) {
            if (!CloudClient.connected()) { r.error = "Chưa cấu hình máy chủ"; return r; }
            CloudClient.PhotoList pl = CloudClient.photos();
            if (pl.error != null) { r.error = pl.error; return r; }
            File d = dir(filesDir);
            Set<String> want = new HashSet<String>();
            for (CloudClient.PhotoItem it : pl.items) want.add(fileName(it.sha1));
            // Danh sách rỗng do lỗi thoáng qua vẫn hợp lệ (người dùng xoá hết ảnh) → gỡ hết, nhưng không đụng ảnh USB/mặc định.
            File[] have = d.listFiles();
            if (have != null) for (File f : have) {
                String n = f.getName();
                if (n.endsWith(".part") || !want.contains(n)) { if (f.delete()) r.removed++; }
            }
            for (CloudClient.PhotoItem it : pl.items) {
                File dst = new File(d, fileName(it.sha1));
                if (dst.exists() && dst.length() > 0) continue;
                if (r.added >= MAX_NEW_PER_RUN) break;
                File tmp = new File(d, it.sha1 + ".part");
                String e = CloudClient.downloadPhoto(it, tmp);
                if (e == null && tmp.renameTo(dst)) r.added++;
                else { r.failed++; tmp.delete(); if (e != null && e.startsWith("Không có mạng")) { r.error = e; break; } }
            }
            File[] now = d.listFiles();
            int n = 0;
            if (now != null) for (File f : now) if (f.getName().endsWith(".jpg")) n++;
            r.total = n;
            if (r.error == null) r.ok = true;
        }
        return r;
    }
}

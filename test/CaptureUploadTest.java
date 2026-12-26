import com.lamslab.launcher.CaptureUpload;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Calendar;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TimeZone;

/** 2.1.79: Test CaptureUpload (Java thuần): tên tệp, chia chunk, resume từ part đã xong, hết hạn phiên. */
public class CaptureUploadTest {
    static int fails = 0;

    static void eq(Object a, Object b, String m) {
        if (a == null ? b != null : !a.equals(b)) {
            fails++;
            System.out.println("FAIL " + m + ": " + a + " != " + b);
        }
    }

    static void check(boolean cond, String m) {
        if (!cond) {
            fails++;
            System.out.println("FAIL " + m);
        }
    }

    /** Mock Transport hỗ trợ lỗi giả lập ở 1 part cụ thể hoặc mã HTTP 410 (hết hạn phiên). */
    static final class MockTransport implements CaptureUpload.Transport {
        int initCalls = 0;
        int completeCalls = 0;
        int partSize;
        int failOnPart = -1;
        int failHttpCode = 0;
        final List<Integer> uploadedParts = new ArrayList<Integer>();
        final Map<Integer, byte[]> received = new HashMap<Integer, byte[]>();
        String lastKind, lastMime, lastNote;
        long lastBytes;
        int lastDur, lastW, lastH;
        String activeId = "";

        MockTransport(int partSize) { this.partSize = partSize; }

        @Override
        public CaptureUpload.InitResult init(String kind, String mime, long bytes, int durationS, int width, int height, String note) {
            initCalls++;
            lastKind = kind; lastMime = mime; lastBytes = bytes;
            lastDur = durationS; lastW = width; lastH = height; lastNote = note;
            activeId = "cap-" + initCalls;
            received.clear();
            CaptureUpload.InitResult r = new CaptureUpload.InitResult();
            r.ok = true;
            r.httpCode = 200;
            r.id = activeId;
            r.partSize = partSize;
            return r;
        }

        @Override
        public CaptureUpload.PartResult uploadPart(String id, int partNumber, byte[] data, int offset, int length) {
            CaptureUpload.PartResult r = new CaptureUpload.PartResult();
            if (failOnPart == partNumber) {
                r.ok = false;
                r.httpCode = failHttpCode;
                r.error = failHttpCode == 410 ? "Phiên hết hạn" : "Rớt mạng giả lập";
                failOnPart = -1; // chỉ lỗi 1 lần
                return r;
            }
            uploadedParts.add(partNumber);
            byte[] copy = new byte[length];
            System.arraycopy(data, offset, copy, 0, length);
            received.put(partNumber, copy);
            r.ok = true;
            r.httpCode = 200;
            return r;
        }

        @Override
        public CaptureUpload.CompleteResult complete(String id) {
            completeCalls++;
            CaptureUpload.CompleteResult r = new CaptureUpload.CompleteResult();
            r.ok = id.equals(activeId);
            r.httpCode = r.ok ? 200 : 404;
            if (!r.ok) r.error = "Không khớp id";
            return r;
        }

        byte[] reassemble(int totalParts) {
            ByteArrayOutputStream bo = new ByteArrayOutputStream();
            for (int p = 1; p <= totalParts; p++) {
                byte[] b = received.get(p);
                if (b != null) bo.write(b, 0, b.length);
            }
            return bo.toByteArray();
        }
    }

    /** Mock TransportV2 (2.1.84) kiểm tra name/sha1 và phản hồi already=true. */
    static final class MockTransportV2 implements CaptureUpload.TransportV2 {
        int initCalls = 0;
        int partCalls = 0;
        int completeCalls = 0;
        boolean returnAlready = false;
        String alreadyId = "cap-existing-1";
        String lastName = "";
        String lastSha1 = "";

        @Override
        public CaptureUpload.InitResult init(String kind, String mime, long bytes, int durationS, int width, int height, String note) {
            return init(kind, mime, bytes, durationS, width, height, note, "", "");
        }

        @Override
        public CaptureUpload.InitResult init(String kind, String mime, long bytes, int durationS, int width, int height, String note, String name, String sha1) {
            initCalls++;
            lastName = name;
            lastSha1 = sha1;
            CaptureUpload.InitResult r = new CaptureUpload.InitResult();
            r.ok = true;
            r.httpCode = 200;
            r.id = returnAlready ? alreadyId : ("cap-v2-" + initCalls);
            r.already = returnAlready;
            r.partSize = 512;
            return r;
        }

        @Override
        public CaptureUpload.PartResult uploadPart(String id, int partNumber, byte[] data, int offset, int length) {
            partCalls++;
            CaptureUpload.PartResult r = new CaptureUpload.PartResult();
            r.ok = true;
            r.httpCode = 200;
            return r;
        }

        @Override
        public CaptureUpload.CompleteResult complete(String id) {
            completeCalls++;
            CaptureUpload.CompleteResult r = new CaptureUpload.CompleteResult();
            r.ok = true;
            r.httpCode = 200;
            return r;
        }
    }

    public static void main(String[] args) throws Exception {
        // 1. Tên tệp lams-YYYYMMDD-HHmmss.mp4 / .png
        TimeZone vn = TimeZone.getTimeZone("GMT+07:00");
        Calendar cal = Calendar.getInstance(vn);
        cal.clear();
        cal.set(2026, Calendar.DECEMBER, 15, 8, 5, 9);
        long ts = cal.getTimeInMillis();
        eq(CaptureUpload.formatFileName(CaptureUpload.KIND_VIDEO, ts, vn), "lams-20261215-080509.mp4", "tên tệp video");
        eq(CaptureUpload.formatFileName(CaptureUpload.KIND_IMAGE, ts, vn), "lams-20261215-080509.png", "tên tệp ảnh");
        eq(CaptureUpload.isCaptureFile("lams-20261215-080509.mp4"), true, "isCaptureFile mp4");
        eq(CaptureUpload.isCaptureFile("lams-20261215-080509.png"), true, "isCaptureFile png");
        eq(CaptureUpload.isCaptureFile(".lams-20261215-080509.mp4.state"), false, "bỏ qua tệp state ẩn");
        eq(CaptureUpload.isCaptureFile("random.mp4"), false, "bỏ qua tệp khác");
        eq(CaptureUpload.kindForName("lams-20261215-080509.png"), "image", "kind ảnh");
        eq(CaptureUpload.mimeForName("lams-20261215-080509.png"), "image/png", "mime ảnh");
        eq(CaptureUpload.kindForName("lams-20261215-080509.mp4"), "video", "kind video");
        eq(CaptureUpload.mimeForName("lams-20261215-080509.mp4"), "video/mp4", "mime video");

        // 2. Chia chunk (5 MB chuẩn và kích thước lẻ)
        int ps5 = CaptureUpload.DEFAULT_PART_SIZE;
        eq(ps5, 5 * 1024 * 1024, "mặc định 5MB");
        eq(CaptureUpload.partCount(0, ps5), 0, "0 byte -> 0 part");
        eq(CaptureUpload.partCount(1024, ps5), 1, "nhỏ hơn 1 part -> 1");
        eq(CaptureUpload.partCount(10L * 1024 * 1024, ps5), 2, "10MB / 5MB -> 2");
        eq(CaptureUpload.partCount(12L * 1024 * 1024, ps5), 3, "12MB / 5MB -> 3");

        long[] r1 = CaptureUpload.chunkRange(12L * 1024 * 1024, ps5, 1);
        long[] r2 = CaptureUpload.chunkRange(12L * 1024 * 1024, ps5, 2);
        long[] r3 = CaptureUpload.chunkRange(12L * 1024 * 1024, ps5, 3);
        long[] r4 = CaptureUpload.chunkRange(12L * 1024 * 1024, ps5, 4);
        eq(r1[0], 0L, "p1 offset"); eq(r1[1], (long) ps5, "p1 len");
        eq(r2[0], (long) ps5, "p2 offset"); eq(r2[1], (long) ps5, "p2 len");
        eq(r3[0], 2L * ps5, "p3 offset"); eq(r3[1], 2L * 1024 * 1024, "p3 len");
        eq(r4[1], 0L, "p4 ngoài phạm vi");

        // 3. Upload chia chunk + resume từ part đã xong khi rớt mạng
        File tmpDir = File.createTempFile("cap_test_", "");
        tmpDir.delete();
        tmpDir.mkdirs();
        try {
            File f = new File(tmpDir, "lams-20261215-080509.mp4");
            byte[] payload = new byte[1000];
            for (int i = 0; i < payload.length; i++) payload[i] = (byte) ((i * 31 + 7) & 0xFF);
            FileOutputStream fos = new FileOutputStream(f);
            fos.write(payload);
            fos.close();

            CaptureUpload.FileStateStore store = new CaptureUpload.FileStateStore(tmpDir);
            MockTransport tr = new MockTransport(300); // 4 parts: 300, 300, 300, 100
            tr.failOnPart = 3; // rớt mạng ở part 3

            CaptureUpload.Meta meta = new CaptureUpload.Meta("video", "video/mp4", 42, 1280, 720, "Không tiếng (app chặn)");
            CaptureUpload.UploadResult res1 = CaptureUpload.uploadFile(f, meta, tr, store, null);
            eq(res1.ok, false, "lần 1 thất bại ở part 3");
            eq(tr.initCalls, 1, "gọi init 1 lần");
            eq(tr.uploadedParts, Arrays.asList(1, 2), "đã đẩy part 1, 2 trước khi rớt");
            eq(tr.completeCalls, 0, "chưa gọi complete");
            eq(tr.lastDur, 42, "duration_s gửi lên đúng");
            eq(tr.lastW, 1280, "width gửi lên đúng");
            eq(tr.lastH, 720, "height gửi lên đúng");
            eq(tr.lastNote, "Không tiếng (app chặn)", "note gửi lên đúng");

            CaptureUpload.State mid = store.load(f.getName());
            check(mid != null, "state được lưu ra đĩa");
            eq(mid.uploadId, "cap-1", "lưu uploadId");
            eq(mid.nextPart, 3, "nextPart phải là 3 để resume");
            eq(mid.done, false, "chưa done");

            // Lần 2: resume từ part 3, không init lại, không đẩy lại part 1, 2
            tr.uploadedParts.clear();
            final List<Integer> progParts = new ArrayList<Integer>();
            CaptureUpload.UploadResult res2 = CaptureUpload.uploadFile(f, null, tr, store, new CaptureUpload.ProgressListener() {
                public void onProgress(String fn, long doneBytes, long totalBytes, int partDone, int totalParts) {
                    progParts.add(partDone);
                }
            });
            eq(res2.ok, true, "lần 2 resume thành công");
            eq(res2.resumed, true, "đánh dấu đã resume");
            eq(tr.initCalls, 1, "không gọi init lại khi resume");
            eq(tr.uploadedParts, Arrays.asList(3, 4), "chỉ đẩy part 3 và 4");
            eq(progParts, Arrays.asList(3, 4), "tiến trình báo part 3, 4");
            eq(tr.completeCalls, 1, "gọi complete đúng 1 lần");
            check(Arrays.equals(tr.reassemble(4), payload), "dữ liệu ghép lại khớp 100%");

            CaptureUpload.State doneState = store.load(f.getName());
            eq(doneState.done, true, "đánh dấu đã xong");

            // Lần 3: tệp đã tải xong → bỏ qua, không gọi lại mạng
            tr.uploadedParts.clear();
            CaptureUpload.UploadResult res3 = CaptureUpload.uploadFile(f, null, tr, store, null);
            eq(res3.ok, true, "lần 3 trả ok ngay");
            eq(tr.uploadedParts.size(), 0, "không tải lại phần nào");
            eq(tr.completeCalls, 1, "không complete lại");

            // 4. Phiên cũ hết hạn (HTTP 410) khi resume → tự khởi tạo lại từ part 1
            File f2 = new File(tmpDir, "lams-20261215-090000.mp4");
            FileOutputStream fos2 = new FileOutputStream(f2);
            fos2.write(payload);
            fos2.close();
            MockTransport tr2 = new MockTransport(400); // 3 parts: 400, 400, 200
            tr2.failOnPart = 2; // rớt mạng ở part 2
            CaptureUpload.uploadFile(f2, meta, tr2, store, null);
            eq(store.load(f2.getName()).nextPart, 2, "f2 dừng ở part 2");

            tr2.uploadedParts.clear();
            tr2.failOnPart = 2;
            tr2.failHttpCode = 410; // máy chủ báo phiên hết hạn
            CaptureUpload.UploadResult res4 = CaptureUpload.uploadFile(f2, meta, tr2, store, null);
            eq(res4.ok, true, "tự khởi tạo lại khi 410 thành công");
            eq(tr2.initCalls, 2, "đã gọi init lần 2");
            eq(tr2.uploadedParts, Arrays.asList(1, 2, 3), "đẩy lại đủ part 1..3");
            check(Arrays.equals(tr2.reassemble(3), payload), "f2 ghép lại khớp 100%");

            // 5. State serialize / parse giữ nguyên note có ký tự đặc biệt
            CaptureUpload.State st = new CaptureUpload.State();
            st.uploadId = "u-99";
            st.partSize = ps5;
            st.nextPart = 4;
            st.totalParts = 6;
            st.note = "Không tiếng\nDòng 2 \\ test";
            CaptureUpload.State st2 = CaptureUpload.State.parse(st.serialize());
            eq(st2.uploadId, st.uploadId, "roundtrip uploadId");
            eq(st2.nextPart, 4, "roundtrip nextPart");
            eq(st2.note, st.note, "roundtrip note có xuống dòng");

            // 6. 2.1.84: mediaDir chỉ-đọc vẫn lưu state done ở stateDir; lần 2 uploadFile không gọi transport
            File roMediaDir = new File(tmpDir, "media-ro");
            File stateDir = new File(tmpDir, "capture-state");
            roMediaDir.mkdirs();
            stateDir.mkdirs();
            try {
                File img = new File(roMediaDir, "lams-20261216-101500.png");
                FileOutputStream fosImg = new FileOutputStream(img);
                fosImg.write(payload);
                fosImg.close();

                // Tạo state cũ ở mediaDir để kiểm tra fallback đọc + remove xoá cả 2 nơi
                File legacyImg = new File(roMediaDir, "lams-20261216-101600.png");
                FileOutputStream fosLeg = new FileOutputStream(legacyImg);
                fosLeg.write(payload);
                fosLeg.close();
                CaptureUpload.FileStateStore legacyOnly = new CaptureUpload.FileStateStore(roMediaDir);
                CaptureUpload.State legSt = new CaptureUpload.State();
                legSt.uploadId = "legacy-1";
                legSt.done = true;
                legSt.fileBytes = legacyImg.length();
                legSt.fileMtime = legacyImg.lastModified();
                legacyOnly.save(legacyImg.getName(), legSt);

                roMediaDir.setWritable(false);
                CaptureUpload.FileStateStore splitStore = new CaptureUpload.FileStateStore(roMediaDir, stateDir);

                // Fallback đọc state cũ từ mediaDir khi stateDir chưa có
                CaptureUpload.State loadedLegacy = splitStore.load(legacyImg.getName());
                check(loadedLegacy != null && loadedLegacy.done && "legacy-1".equals(loadedLegacy.uploadId),
                        "đọc fallback state cũ từ mediaDir");

                // Tải ảnh mới khi mediaDir chỉ-đọc → lưu done ở stateDir
                MockTransport trRo = new MockTransport(600);
                CaptureUpload.Meta imgMeta = new CaptureUpload.Meta("image", "image/png", 0, 1280, 720, "");
                CaptureUpload.UploadResult ro1 = CaptureUpload.uploadFile(img, imgMeta, trRo, splitStore, null);
                eq(ro1.ok, true, "tải ảnh từ mediaDir chỉ-đọc thành công");
                eq(trRo.initCalls, 1, "lần 1 gọi init 1 lần");
                eq(trRo.completeCalls, 1, "lần 1 gọi complete 1 lần");
                check(new File(stateDir, "." + img.getName() + ".state").isFile(), "tệp state lưu trong stateDir");
                check(!new File(roMediaDir, "." + img.getName() + ".state").exists(), "không tạo tệp state trong mediaDir chỉ-đọc");
                CaptureUpload.State roState = splitStore.load(img.getName());
                check(roState != null && roState.done, "đọc lại state done từ stateDir");

                // Lần 2 gọi uploadFile → không gọi transport nữa
                trRo.uploadedParts.clear();
                CaptureUpload.UploadResult ro2 = CaptureUpload.uploadFile(img, imgMeta, trRo, splitStore, null);
                eq(ro2.ok, true, "lần 2 trả ok ngay");
                eq(trRo.initCalls, 1, "lần 2 không gọi init");
                eq(trRo.uploadedParts.size(), 0, "lần 2 không gọi uploadPart");
                eq(trRo.completeCalls, 1, "lần 2 không gọi complete");

                // Remove xoá cả stateDir lẫn mediaDir (sau khi mở quyền ghi cho cleanup)
                roMediaDir.setWritable(true);
                splitStore.save(legacyImg.getName(), legSt);
                check(new File(stateDir, "." + legacyImg.getName() + ".state").isFile(), "legacy đã lưu sang stateDir");
                splitStore.remove(legacyImg.getName());
                check(!new File(stateDir, "." + legacyImg.getName() + ".state").exists(), "remove xoá ở stateDir");
                check(!new File(roMediaDir, "." + legacyImg.getName() + ".state").exists(), "remove xoá ở mediaDir");
            } finally {
                roMediaDir.setWritable(true);
                File[] mf = roMediaDir.listFiles();
                if (mf != null) for (File x : mf) x.delete();
                roMediaDir.delete();
                File[] sf = stateDir.listFiles();
                if (sf != null) for (File x : sf) x.delete();
                stateDir.delete();
            }

            // 7. 2.1.84: init trả already=true → không gọi uploadPart/complete, state.done=true + uploadedAt + sha1
            File fDup = new File(tmpDir, "lams-20261216-120000.png");
            FileOutputStream fosDup = new FileOutputStream(fDup);
            fosDup.write(payload);
            fosDup.close();
            MockTransportV2 trDup = new MockTransportV2();
            trDup.returnAlready = true;
            trDup.alreadyId = "cap-dup-77";
            CaptureUpload.UploadResult resDup = CaptureUpload.uploadFile(fDup, meta, trDup, store, null);
            eq(resDup.ok, true, "already trả ok=true");
            eq(resDup.already, true, "already trả already=true");
            eq(resDup.uploadId, "cap-dup-77", "already giữ uploadId server trả");
            eq(trDup.initCalls, 1, "already gọi init 1 lần");
            eq(trDup.partCalls, 0, "already không gọi uploadPart");
            eq(trDup.completeCalls, 0, "already không gọi complete");
            eq(trDup.lastName, fDup.getName(), "init gửi đúng tên tệp");
            check(trDup.lastSha1 != null && trDup.lastSha1.length() == 40, "init gửi sha1 40 ký tự hex");
            eq(trDup.lastSha1, trDup.lastSha1.toLowerCase(java.util.Locale.US), "sha1 là hex chữ thường");
            CaptureUpload.State dupState = store.load(fDup.getName());
            check(dupState != null && dupState.done, "already lưu state.done=true");
            check(dupState != null && dupState.uploadedAt > 0, "already lưu uploadedAt");
            eq(dupState.sha1, trDup.lastSha1, "state lưu đúng sha1");

            // 8. 2.1.84: sha1 ổn định cho cùng nội dung (kể cả tệp > 64 KB) và khác khi nội dung khác
            byte[] big = new byte[150 * 1024 + 17];
            for (int i = 0; i < big.length; i++) big[i] = (byte) ((i * 17 + 3) & 0xFF);
            File fA = new File(tmpDir, "lams-20261216-120100.mp4");
            File fB = new File(tmpDir, "lams-20261216-120101.mp4");
            File fC = new File(tmpDir, "lams-20261216-120102.mp4");
            FileOutputStream foa = new FileOutputStream(fA); foa.write(big); foa.close();
            FileOutputStream fob = new FileOutputStream(fB); fob.write(big); fob.close();
            big[big.length - 1] ^= 0x01;
            FileOutputStream foc = new FileOutputStream(fC); foc.write(big); foc.close();
            String hA1 = CaptureUpload.sha1Hex(fA);
            String hA2 = CaptureUpload.sha1Hex(fA);
            String hB = CaptureUpload.sha1Hex(fB);
            String hC = CaptureUpload.sha1Hex(fC);
            check(hA1.length() == 40, "sha1 40 ký tự cho tệp >64KB");
            eq(hA1, hA2, "sha1 lặp lại trên cùng tệp ổn định");
            eq(hA1, hB, "sha1 giống nhau cho 2 tệp cùng nội dung");
            check(!hA1.equals(hC), "sha1 khác nhau khi nội dung khác 1 bit");
        } finally {
            File[] fs = tmpDir.listFiles();
            if (fs != null) for (File x : fs) x.delete();
            tmpDir.delete();
        }

        if (fails > 0) {
            System.out.println("CaptureUploadTest FAILED: " + fails);
            System.exit(1);
        }
        System.out.println("CaptureUploadTest OK");
    }
}

package com.lamslab.launcher;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageInstaller;
import android.util.Log;
import android.widget.Toast;

/** Nhận kết quả PackageInstaller: hiện hộp "Cài đặt" của Android khi cần người dùng xác nhận; luồng tự cập nhật im lặng báo về HomeActivity (không Toast/hộp thoại). */
public class ApkInstallReceiver extends BroadcastReceiver {
    static final String ACTION = "com.lamslab.launcher.INSTALL_RESULT";
    static final String EXTRA_SILENT = "silent";

    interface Callback {
        void onSilentInstallResult(int status, String message);
    }

    static volatile Callback silentCallback;

    @Override
    public void onReceive(Context ctx, Intent intent) {
        int status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE);
        String msg = intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE);
        boolean silent = intent.getBooleanExtra(EXTRA_SILENT, false);
        if (silent) {
            if (status == PackageInstaller.STATUS_SUCCESS) {
                Log.i("LamsUpdate", "PackageInstaller cài thành công");
            } else {
                Log.w("LamsUpdate", "PackageInstaller cài lỗi: status=" + status + (msg != null && msg.length() > 0 ? " msg=" + msg : ""));
            }
            Callback cb = silentCallback;
            if (cb != null) {
                try { cb.onSilentInstallResult(status, msg); } catch (Throwable ignored) { }
            } else if (status == PackageInstaller.STATUS_SUCCESS) {
                // 2.3.66: tiến trình mới, chưa có màn chính → tự mở lại ngay (không chờ Android gọi Home)
                try {
                    ctx.startActivity(new Intent(ctx, HomeActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                    Log.i("LamsUpdate", "mở lại màn chính sau khi cài");
                } catch (Throwable t) { Log.w("LamsUpdate", "không tự mở lại được: " + t); }
            }
            return;
        }
        if (status == PackageInstaller.STATUS_PENDING_USER_ACTION) {
            Intent confirm = (Intent) intent.getParcelableExtra(Intent.EXTRA_INTENT);
            if (confirm != null) {
                confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                try { ctx.startActivity(confirm); } catch (Throwable t) {
                    Toast.makeText(ctx, "Không mở được hộp cài đặt của Android", Toast.LENGTH_LONG).show();
                }
            }
        } else if (status != PackageInstaller.STATUS_SUCCESS) {
            Toast.makeText(ctx, "Cài đặt chưa xong" + (msg != null && msg.length() > 0 ? ": " + msg : ""), Toast.LENGTH_LONG).show();
        }
    }
}

package com.lamslab.launcher;

import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothGatt;
import android.bluetooth.BluetoothGattCallback;
import android.bluetooth.BluetoothGattCharacteristic;
import android.bluetooth.BluetoothGattDescriptor;
import android.bluetooth.BluetoothGattService;
import android.bluetooth.BluetoothProfile;
import android.content.Context;
import android.os.Build;

import java.io.Closeable;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.LinkedList;
import java.util.List;
import java.util.UUID;

/**
 * Vận chuyển ELM327 qua BLE (GATT) cho cục OBD không có Bluetooth Classic (vd Vgate iCar Pro 2S).
 * Cho ObdLink một InputStream/OutputStream y như socket RFCOMM; mọi thứ phía trên không đổi.
 * CHỈ truyền byte lệnh do ObdLink tạo (whitelist chỉ-đọc giữ nguyên ở ObdLink) – lớp này không tạo lệnh OBD.
 */
final class BleObdTransport implements Closeable {
    private static final UUID CCCD = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb");
    private static final int WANT_MTU = 185;

    private final Context ctx;
    private final BluetoothDevice dev;
    private final Object lock = new Object();
    private BluetoothGatt gatt;
    private BluetoothGattCharacteristic wr, nt;
    private BlePick.Pair pair;
    private boolean connected, servicesDone, descDone, mtuDone, writeDone;
    private int writeStatus = 0, mtu = 23;
    private volatile boolean closed = false;
    private final LinkedList<byte[]> rx = new LinkedList<byte[]>();
    private int rxBytes = 0, rxOff = 0;
    private final In in = new In();
    private final Out out = new Out();

    BleObdTransport(Context ctx, BluetoothDevice dev) { this.ctx = ctx.getApplicationContext(); this.dev = dev; }

    InputStream getInputStream() { return in; }
    OutputStream getOutputStream() { return out; }

    private final BluetoothGattCallback cb = new BluetoothGattCallback() {
        @Override public void onConnectionStateChange(BluetoothGatt g, int status, int newState) {
            synchronized (lock) {
                if (newState == BluetoothProfile.STATE_CONNECTED && status == 0) connected = true;
                else if (newState == BluetoothProfile.STATE_DISCONNECTED || status != 0) closed = true;
                lock.notifyAll();
            }
            if (newState == BluetoothProfile.STATE_CONNECTED && status == 0) {
                try { g.discoverServices(); } catch (Throwable t) { synchronized (lock) { closed = true; lock.notifyAll(); } }
            }
        }
        @Override public void onServicesDiscovered(BluetoothGatt g, int status) {
            synchronized (lock) { servicesDone = status == 0; if (status != 0) closed = true; lock.notifyAll(); }
        }
        @Override public void onMtuChanged(BluetoothGatt g, int m, int status) {
            synchronized (lock) { if (status == 0) mtu = m; mtuDone = true; lock.notifyAll(); }
        }
        @Override public void onDescriptorWrite(BluetoothGatt g, BluetoothGattDescriptor d, int status) {
            synchronized (lock) { descDone = true; if (status != 0) writeStatus = status; lock.notifyAll(); }
        }
        @Override public void onCharacteristicWrite(BluetoothGatt g, BluetoothGattCharacteristic c, int status) {
            synchronized (lock) { writeDone = true; writeStatus = status; lock.notifyAll(); }
        }
        @Override public void onCharacteristicChanged(BluetoothGatt g, BluetoothGattCharacteristic c) {
            byte[] v = c.getValue();
            if (v == null || v.length == 0) return;
            synchronized (lock) { rx.add(v.clone()); rxBytes += v.length; lock.notifyAll(); }
        }
    };

    /** Mở GATT, tìm đặc tính, bật notify. Ném IOException nếu không được trong timeoutMs. */
    void connect(int timeoutMs) throws IOException {
        long end = System.currentTimeMillis() + timeoutMs;
        if (Build.VERSION.SDK_INT >= 23) gatt = dev.connectGatt(ctx, false, cb, BluetoothDevice.TRANSPORT_LE);
        else gatt = dev.connectGatt(ctx, false, cb);
        if (gatt == null) throw new IOException("Không mở được GATT");
        try {
            waitUntil(0, end, "BLE: không kết nối được");
            waitUntil(1, end, "BLE: không đọc được dịch vụ");
            List<BlePick.Ch> all = new ArrayList<BlePick.Ch>();
            for (BluetoothGattService s : gatt.getServices()) {
                for (BluetoothGattCharacteristic c : s.getCharacteristics())
                    all.add(new BlePick.Ch(s.getUuid().toString(), c.getUuid().toString(), c.getProperties()));
            }
            pair = BlePick.pick(all);
            if (pair == null) throw new IOException("BLE: cục không có kênh đọc/ghi dùng được");
            nt = find(pair.notify);
            wr = find(pair.write);
            if (nt == null || wr == null) throw new IOException("BLE: không tìm lại được đặc tính");
            if (Build.VERSION.SDK_INT >= 21) {
                try { if (gatt.requestMtu(WANT_MTU)) waitUntil(2, Math.min(end, System.currentTimeMillis() + 1500), null); } catch (Throwable ignore) { }
            }
            if (!gatt.setCharacteristicNotification(nt, true)) throw new IOException("BLE: không bật được notify");
            BluetoothGattDescriptor d = nt.getDescriptor(CCCD);
            if (d != null) {
                boolean ind = (nt.getProperties() & BlePick.P_NOTIFY) == 0;
                d.setValue(ind ? BluetoothGattDescriptor.ENABLE_INDICATION_VALUE : BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE);
                synchronized (lock) { descDone = false; }
                if (!gatt.writeDescriptor(d)) throw new IOException("BLE: không ghi được CCCD");
                waitUntil(3, end, "BLE: bật notify quá lâu");
            }
        } catch (IOException e) {
            close();
            throw e;
        }
    }

    private BluetoothGattCharacteristic find(BlePick.Ch c) {
        for (BluetoothGattService s : gatt.getServices()) {
            if (!BlePick.norm(s.getUuid().toString()).equals(c.service)) continue;
            for (BluetoothGattCharacteristic x : s.getCharacteristics())
                if (BlePick.norm(x.getUuid().toString()).equals(c.ch)) return x;
        }
        return null;
    }

    /** what: 0 đã nối, 1 có dịch vụ, 2 xong MTU, 3 xong CCCD. errMsg null = hết giờ thì bỏ qua. */
    private void waitUntil(int what, long end, String errMsg) throws IOException {
        synchronized (lock) {
            while (true) {
                boolean ok = what == 0 ? connected : what == 1 ? servicesDone : what == 2 ? mtuDone : descDone;
                if (ok) return;
                if (closed) throw new IOException(errMsg == null ? "BLE: mất kết nối" : errMsg);
                long left = end - System.currentTimeMillis();
                if (left <= 0) { if (errMsg == null) return; throw new IOException(errMsg); }
                try { lock.wait(left); } catch (InterruptedException ie) { Thread.currentThread().interrupt(); throw new IOException("BLE: bị ngắt"); }
            }
        }
    }

    @Override public void close() {
        BluetoothGatt g;
        synchronized (lock) { closed = true; g = gatt; gatt = null; lock.notifyAll(); }
        if (g != null) {
            try { g.disconnect(); } catch (Throwable ignore) { }
            try { g.close(); } catch (Throwable ignore) { }
        }
    }

    private final class In extends InputStream {
        @Override public int available() throws IOException {
            synchronized (lock) {
                if (rxBytes <= 0 && closed) throw new IOException("BLE: mất kết nối");
                return rxBytes;
            }
        }
        @Override public int read() throws IOException {
            synchronized (lock) {
                long end = System.currentTimeMillis() + 5000;
                while (rxBytes <= 0) {
                    if (closed) throw new IOException("BLE: mất kết nối");
                    long left = end - System.currentTimeMillis();
                    if (left <= 0) throw new IOException("BLE: hết giờ chờ dữ liệu");
                    try { lock.wait(left); } catch (InterruptedException ie) { Thread.currentThread().interrupt(); throw new IOException("BLE: bị ngắt"); }
                }
                byte[] c = rx.getFirst();
                int b = c[rxOff++] & 0xFF;
                rxBytes--;
                if (rxOff >= c.length) { rx.removeFirst(); rxOff = 0; }
                return b;
            }
        }
    }

    private final class Out extends OutputStream {
        @Override public void write(int b) throws IOException { write(new byte[]{(byte) b}, 0, 1); }
        @Override public void write(byte[] data, int off, int len) throws IOException {
            if (len <= 0) return;
            byte[] all = new byte[len];
            System.arraycopy(data, off, all, 0, len);
            int m;
            synchronized (lock) { m = mtu; }
            for (byte[] part : BlePick.split(all, m)) {
                BluetoothGatt g;
                synchronized (lock) {
                    if (closed || gatt == null) throw new IOException("BLE: mất kết nối");
                    g = gatt; writeDone = false; writeStatus = 0;
                }
                boolean noResp = pair.writeNoResponse();
                wr.setWriteType(noResp ? BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE : BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT);
                wr.setValue(part);
                if (!g.writeCharacteristic(wr)) throw new IOException("BLE: ghi thất bại");
                if (noResp) {
                    try { Thread.sleep(10); } catch (InterruptedException ie) { Thread.currentThread().interrupt(); throw new IOException("BLE: bị ngắt"); }
                } else {
                    synchronized (lock) {
                        long end = System.currentTimeMillis() + 2000;
                        while (!writeDone) {
                            if (closed) throw new IOException("BLE: mất kết nối");
                            long left = end - System.currentTimeMillis();
                            if (left <= 0) throw new IOException("BLE: ghi quá lâu");
                            try { lock.wait(left); } catch (InterruptedException ie) { Thread.currentThread().interrupt(); throw new IOException("BLE: bị ngắt"); }
                        }
                        if (writeStatus != 0) throw new IOException("BLE: ghi lỗi " + writeStatus);
                    }
                }
            }
        }
        @Override public void flush() { }
    }
}

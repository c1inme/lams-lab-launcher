package com.lamslab.launcher;

import android.content.Context;
import android.net.ConnectivityManager;
import android.net.LinkProperties;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.NetworkRequest;
import android.net.RouteInfo;

import java.io.IOException;
import java.net.DatagramSocket;
import java.net.Inet4Address;
import java.net.Socket;

/** 2.3.54: giữ Wi-Fi của cam (không cần internet) và tạo socket đi đúng mạng đó. */
final class CamNet implements CamRtsp.Net {
    private final ConnectivityManager cm;
    private volatile Network wifi;
    private ConnectivityManager.NetworkCallback cb;

    CamNet(Context c) { cm = (ConnectivityManager) c.getApplicationContext().getSystemService(Context.CONNECTIVITY_SERVICE); }

    void open() {
        if (cb != null) return;
        cb = new ConnectivityManager.NetworkCallback() {
            @Override public void onAvailable(Network n) { wifi = n; }
            @Override public void onLost(Network n) { if (n.equals(wifi)) wifi = null; }
        };
        try { cm.requestNetwork(new NetworkRequest.Builder().addTransportType(NetworkCapabilities.TRANSPORT_WIFI).removeCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET).build(), cb); }
        catch (Throwable t) { cb = null; }
    }
    void close() { try { if (cb != null) cm.unregisterNetworkCallback(cb); } catch (Throwable ignored) { } cb = null; wifi = null; }

    /**
     * 2.3.62: tách kết nối Wi-Fi hiện tại ra một tay cầm riêng để luồng thoát Album gọi setaccessalbum/getworkstate
     * xong mới nhả NetworkCallback trong finally.
     */
    static final class Handle implements CamRtsp.Net, java.io.Closeable {
        private final ConnectivityManager cm;
        private final ConnectivityManager.NetworkCallback cb;
        private volatile Network wifi;
        Handle(ConnectivityManager cm, ConnectivityManager.NetworkCallback cb, Network wifi) { this.cm = cm; this.cb = cb; this.wifi = wifi; }
        public Socket tcp() throws IOException { Network n = wifi; if (n == null) throw new IOException("mất Wi-Fi của cam"); return n.getSocketFactory().createSocket(); }
        public DatagramSocket udp() throws IOException { return new DatagramSocket(); }
        public void close() { try { if (cb != null) cm.unregisterNetworkCallback(cb); } catch (Throwable ignored) { } wifi = null; }
    }

    Handle detach() {
        Handle h = new Handle(cm, cb, wifi);
        cb = null;
        wifi = null;
        return h;
    }

    boolean waitUp(long ms) {
        for (long e = System.currentTimeMillis() + ms; wifi == null && System.currentTimeMillis() < e; ) try { Thread.sleep(100); } catch (InterruptedException x) { break; }
        return wifi != null;
    }
    String host(String fixed) {
        if (fixed != null && fixed.trim().length() > 0) return fixed.trim();
        try {
            LinkProperties lp = cm.getLinkProperties(wifi);
            if (lp != null) for (RouteInfo r : lp.getRoutes())
                if (r.isDefaultRoute() && r.getGateway() instanceof Inet4Address && !r.getGateway().isAnyLocalAddress()) return r.getGateway().getHostAddress();
        } catch (Throwable ignored) { }
        return "192.168.0.1";
    }
    public Socket tcp() throws IOException { Network n = wifi; if (n == null) throw new IOException("mất Wi-Fi của cam"); return n.getSocketFactory().createSocket(); }
    public DatagramSocket udp() throws IOException { return new DatagramSocket(); }
}

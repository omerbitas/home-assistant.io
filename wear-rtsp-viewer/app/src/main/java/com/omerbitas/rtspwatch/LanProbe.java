package com.omerbitas.rtspwatch;

import android.net.Uri;

import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.Socket;

import javax.net.SocketFactory;

/**
 * Quick check whether the camera answers on its LAN address, used to tell "at home" from "away"
 * without relying on Wi-Fi state or the SSID: at home the watch often stays on the phone's
 * Bluetooth link with Wi-Fi off, or Wi-Fi takes longer to come up than the app waits.
 *
 * Sends one RTSP OPTIONS request (no session is created, so it doesn't use up one of the camera's
 * few connections) and only counts a real "RTSP/..." reply, so a proxy that accepts any connection
 * doesn't look like the camera.
 */
final class LanProbe {

    private LanProbe() {
    }

    /**
     * @param factory network to probe through, or null for the process default
     * @return true if the camera at {@code url} replied within about {@code timeoutMs}
     */
    static boolean reachable(String url, SocketFactory factory, int timeoutMs) {
        if (url == null) return false;
        Socket s = null;
        try {
            Uri uri = Uri.parse(url);
            String host = uri.getHost();
            if (host == null) return false;
            boolean tls = "rtsps".equalsIgnoreCase(uri.getScheme());
            int port = uri.getPort() != -1 ? uri.getPort() : (tls ? 322 : 554);
            long deadline = System.currentTimeMillis() + timeoutMs;
            s = factory != null ? factory.createSocket() : new Socket();
            s.connect(new InetSocketAddress(host, port), timeoutMs);
            if (tls) return true; // connecting is enough: no plain-text reply over TLS
            s.setSoTimeout((int) Math.max(200, deadline - System.currentTimeMillis()));
            String requestUrl = url.replaceFirst("(?i)(rtsps?://)[^@/]*@", "$1");
            OutputStream out = s.getOutputStream();
            out.write(("OPTIONS " + requestUrl + " RTSP/1.0\r\nCSeq: 1\r\nUser-Agent: RtspWatch\r\n\r\n")
                    .getBytes("US-ASCII"));
            out.flush();
            InputStream in = s.getInputStream();
            byte[] head = new byte[5];
            int n = 0;
            while (n < head.length) {
                int r = in.read(head, n, head.length - n);
                if (r < 0) return false;
                n += r;
            }
            return "RTSP/".equals(new String(head, "US-ASCII"));
        } catch (Exception e) {
            return false;
        } finally {
            if (s != null) {
                try {
                    s.close();
                } catch (Exception ignored) {
                }
            }
        }
    }
}

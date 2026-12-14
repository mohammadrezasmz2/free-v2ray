package com.serveryab.app;

import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.security.cert.X509Certificate;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.ConcurrentHashMap;

import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLSocket;
import javax.net.ssl.SSLSocketFactory;
import javax.net.ssl.TrustManager;
import javax.net.ssl.X509TrustManager;

/**
 * Measures how fast a server answers on the network the phone is on right now.
 *
 *  - WebSocket / HTTPUpgrade configs (incl. ones behind a CDN): opens TCP (+TLS), sends the
 *    upgrade request to the config's path and waits for "101 Switching Protocols". That proves
 *    the real backend is alive, not only the CDN edge. The time from request to 101 is reported.
 *  - Everything else (Reality, gRPC, raw TCP, SS): TCP connect round-trip time.
 *  - Hysteria2 / TUIC run over UDP and can't be measured this way; they are listed last.
 */
public class Prober {

    public int connectTimeout = 2500;
    public int readTimeout = 3500;

    private final ConcurrentHashMap<String, Object> dns = new ConcurrentHashMap<String, Object>();
    private static final Object NO_ADDR = new Object();
    private static SSLSocketFactory trustAll;

    public void clearDns() { dns.clear(); }

    InetAddress resolve(String host) {
        Object o = dns.get(host);
        if (o == NO_ADDR) return null;
        if (o != null) return (InetAddress) o;
        try {
            InetAddress a = InetAddress.getByName(host);
            dns.put(host, a);
            return a;
        } catch (Exception e) {
            dns.put(host, NO_ADDR);
            return null;
        }
    }

    /** One measurement. Returns milliseconds or -1 if the server did not answer correctly. */
    /** Plain TCP connect only. Returns ms, -1 if the port did not answer, -2 if the name did not resolve. */
    public int tcpOnce(Config c) {
        InetAddress a = resolve(c.host);
        if (a == null) return -2;
        int m = tcpRtt(a, c.port);
        if (m < 0) m = tcpRtt(a, c.port);   // one retry
        return m;
    }

    public int measureOnce(Config c) {
        InetAddress a = resolve(c.host);
        if (a == null) return -1;
        if (c.isWsLike()) return wsProbe(c, a);
        return tcpRtt(a, c.port);
    }

    int tcpRtt(InetAddress a, int port) {
        Socket s = new Socket();
        try {
            long t = System.nanoTime();
            s.connect(new InetSocketAddress(a, port), connectTimeout);
            return Math.max(1, (int) ((System.nanoTime() - t) / 1000000L));
        } catch (Exception e) {
            return -1;
        } finally {
            try { s.close(); } catch (Exception ignored) { }
        }
    }

    int wsProbe(Config c, InetAddress a) {
        Socket s = new Socket();
        Socket io = s;
        try {
            s.connect(new InetSocketAddress(a, c.port), connectTimeout);
            s.setSoTimeout(readTimeout);
            if (c.isTls()) {
                SSLSocket ss = (SSLSocket) factory().createSocket(s, c.sni, c.port, true);
                ss.setSoTimeout(readTimeout);
                ss.startHandshake();
                io = ss;
            }
            String hostHeader = !c.wsHost.isEmpty() ? c.wsHost : c.sni;
            String path = c.path == null || c.path.isEmpty() ? "/" : c.path;
            if (!path.startsWith("/")) path = "/" + path;
            path = path.replace(" ", "%20");
            String req = "GET " + path + " HTTP/1.1\r\n"
                    + "Host: " + hostHeader + "\r\n"
                    + "User-Agent: Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 Chrome/124 Mobile Safari/537.36\r\n"
                    + "Upgrade: websocket\r\n"
                    + "Connection: Upgrade\r\n"
                    + "Sec-WebSocket-Key: dGhlIHNhbXBsZSBub25jZQ==\r\n"
                    + "Sec-WebSocket-Version: 13\r\n\r\n";
            OutputStream out = io.getOutputStream();
            InputStream in = io.getInputStream();
            long t = System.nanoTime();
            out.write(req.getBytes("UTF-8"));
            out.flush();
            StringBuilder line = new StringBuilder();
            int b;
            while ((b = in.read()) != -1 && b != '\n' && line.length() < 200) line.append((char) b);
            int ms = (int) ((System.nanoTime() - t) / 1000000L);
            String l = line.toString();
            if (l.startsWith("HTTP/") && l.contains(" 101")) return Math.max(1, ms);
            return -1;
        } catch (Exception e) {
            return -1;
        } finally {
            try { io.close(); } catch (Exception ignored) { }
            try { s.close(); } catch (Exception ignored) { }
        }
    }

    /** Median of a few samples; fills okCount/tryCount. */
    public int measureMany(Config c, int samples) {
        List<Integer> ok = new ArrayList<Integer>();
        for (int i = 0; i < samples; i++) {
            int m = measureOnce(c);
            c.tryCount++;
            if (m > 0) { ok.add(m); c.okCount++; }
        }
        if (ok.isEmpty()) return -1;
        Collections.sort(ok);
        return ok.get(ok.size() / 2);
    }

    private static synchronized SSLSocketFactory factory() throws Exception {
        if (trustAll == null) {
            // This is only a reachability probe: no user data is sent, so the certificate is not checked
            // (many free configs use self-signed certs with allowInsecure=1).
            TrustManager[] tm = new TrustManager[]{new X509TrustManager() {
                public void checkClientTrusted(X509Certificate[] c, String a) { }
                public void checkServerTrusted(X509Certificate[] c, String a) { }
                public X509Certificate[] getAcceptedIssuers() { return new X509Certificate[0]; }
            }};
            SSLContext ctx = SSLContext.getInstance("TLS");
            ctx.init(null, tm, new java.security.SecureRandom());
            trustAll = ctx.getSocketFactory();
        }
        return trustAll;
    }
}

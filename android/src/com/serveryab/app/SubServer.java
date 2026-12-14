package com.serveryab.app;

import android.util.Base64;

import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.util.ArrayList;
import java.util.List;

/**
 * Tiny local subscription server: http://127.0.0.1:PORT/top50 , /top100 , /all
 * Serves the currently verified servers (best first) as a standard base64 subscription,
 * so Hiddify / v2rayNG / Happ can add it as a subscription and "update" it later.
 */
public class SubServer {

    public static volatile List<String> ranked = new ArrayList<String>();
    private static SubServer instance;
    public int port = -1;
    private ServerSocket ss;

    public static synchronized SubServer get() {
        if (instance == null) {
            instance = new SubServer();
            instance.start();
        }
        return instance;
    }

    public String url(String path) {
        return "http://127.0.0.1:" + port + "/" + path;
    }

    private void start() {
        int[] tries = {10808 + 2000, 12808, 13808, 14808, 15808};
        for (int p : tries) {
            try {
                ss = new ServerSocket(p, 20, InetAddress.getByName("127.0.0.1"));
                port = p;
                break;
            } catch (Exception ignored) { }
        }
        if (ss == null) return;
        Thread t = new Thread(new Runnable() {
            public void run() {
                while (true) {
                    try {
                        final Socket s = ss.accept();
                        new Thread(new Runnable() {
                            public void run() { handle(s); }
                        }).start();
                    } catch (Exception e) {
                        if (ss.isClosed()) return;
                    }
                }
            }
        }, "sub-server");
        t.setDaemon(true);
        t.start();
    }

    public static String body(int n) {
        List<String> l = ranked;
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < l.size() && i < n; i++) b.append(l.get(i)).append('\n');
        return b.toString().trim();
    }

    private void handle(Socket s) {
        try {
            s.setSoTimeout(5000);
            InputStream in = s.getInputStream();
            StringBuilder line = new StringBuilder();
            int c;
            while ((c = in.read()) != -1 && c != '\n' && line.length() < 500) line.append((char) c);
            String[] p = line.toString().trim().split(" ");
            String path = p.length > 1 ? p[1] : "/";
            int n = path.contains("top50") ? 50 : path.contains("top100") ? 100 : path.contains("top20") ? 20 : 100000;
            String title = n >= 100000 ? "ServerYab All" : "ServerYab Top " + n;
            String plain = body(n);
            byte[] payload = Base64.encodeToString(plain.getBytes("UTF-8"), Base64.NO_WRAP).getBytes("UTF-8");
            String head = "HTTP/1.1 200 OK\r\n"
                    + "Content-Type: text/plain; charset=utf-8\r\n"
                    + "Content-Length: " + payload.length + "\r\n"
                    + "profile-title: base64:" + Base64.encodeToString(title.getBytes("UTF-8"), Base64.NO_WRAP) + "\r\n"
                    + "profile-update-interval: 1\r\n"
                    + "Content-Disposition: attachment; filename=\"" + title.replace(' ', '_') + "\"\r\n"
                    + "Connection: close\r\n\r\n";
            OutputStream out = s.getOutputStream();
            out.write(head.getBytes("UTF-8"));
            out.write(payload);
            out.flush();
        } catch (Exception ignored) {
        } finally {
            try { s.close(); } catch (Exception ignored) { }
        }
    }
}

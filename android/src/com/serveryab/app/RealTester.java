package com.serveryab.app;

import android.content.Context;
import android.os.Build;
import android.util.Base64;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileInputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.Proxy;
import java.net.URL;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import libXray.LibXray;

/**
 * REAL test: runs the Xray core (libXray) inside the app with one local HTTP inbound per config
 * and opens Telegram (and YouTube / Instagram) through each config. Everything is logged to L.
 */
public class RealTester {

    public interface Listener {
        boolean cancelled();
        void onResult(Config c);
    }

    public static final int STRICT_TG = 0;       // Telegram site must open (default)
    public static final int STRICT_TG_YT = 1;    // Telegram + YouTube
    public static final int STRICT_ALL = 2;      // Telegram + YouTube + Instagram

    static final String UA = "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0 Mobile Safari/537.36";
    static final String URL_TG = "https://web.telegram.org/";
    static final String URL_TG2 = "https://telegram.org/";
    static final String URL_YT = "https://www.youtube.com/generate_204";
    static final String URL_IG = "https://www.instagram.com/";
    static final String[] URL_SPEED = {
            "https://speed.cloudflare.com/__down?bytes=25000000",
            "https://cachefly.cachefly.net/10mb.test"};

    private static final Object LOCK = new Object();
    private static boolean loaded;
    public static String loadError = "";

    final Context ctx;
    final Prober prober;
    public int timeoutMs = 10000;
    public int strict = STRICT_TG;
    public int batchSize = 20;
    public boolean verbose = true;
    private boolean loggedConfig;
    private final Set<String> loggedProto = new HashSet<String>();

    public RealTester(Context ctx, Prober prober) {
        this.ctx = ctx.getApplicationContext();
        this.prober = prober;
    }

    public static boolean init(Context ctx) {
        synchronized (LOCK) {
            if (loaded) return true;
            try {
                L.i("libXray: loading native core… ABI=" + Build.SUPPORTED_ABIS[0] + " Android " + Build.VERSION.RELEASE + " (SDK " + Build.VERSION.SDK_INT + ")");
                go.Seq.setContext(ctx.getApplicationContext());
                LibXray.touch();
                loaded = true;
                L.i("libXray: loaded OK, Xray version " + version());
            } catch (Throwable t) {
                loadError = String.valueOf(t);
                L.i("libXray: LOAD FAILED: " + t);
            }
            return loaded;
        }
    }

    public static String version() {
        try {
            JSONObject r = call(LibXray.xrayVersion());
            return r.optString("data");
        } catch (Throwable t) {
            return "? (" + t.getMessage() + ")";
        }
    }

    // ------------------------------------------------------------------ libXray helpers
    static String b64(String s) {
        try {
            return Base64.encodeToString(s.getBytes("UTF-8"), Base64.NO_WRAP);
        } catch (Exception e) {
            return "";
        }
    }

    static JSONObject call(String encoded) throws Exception {
        String json = new String(Base64.decode(encoded, Base64.DEFAULT), "UTF-8");
        JSONObject o = new JSONObject(json);
        if (!o.optBoolean("success")) throw new Exception(o.optString("error", "libXray error: " + L.cut(json, 300)));
        return o;
    }

    /** Converts a share link to an Xray outbound object using libXray's own parser. */
    JSONObject outbound(Config c) throws Exception {
        if (c.outboundJson == null) {
            String raw = LibXray.convertShareLinksToXrayJson(b64(c.raw));
            JSONObject r;
            try {
                r = call(raw);
            } catch (Exception e) {
                L.i("convert FAILED [" + c.proto + "] " + L.cut(c.name, 40) + ": " + e.getMessage());
                throw e;
            }
            Object data = r.opt("data");
            JSONObject d = data instanceof JSONObject ? (JSONObject) data : new JSONObject(String.valueOf(data));
            JSONArray obs = d.optJSONArray("outbounds");
            if (obs == null || obs.length() == 0) {
                L.i("convert: no outbounds in result: " + L.cut(d.toString(), 400));
                throw new Exception("no outbound");
            }
            JSONObject ob = obs.getJSONObject(0);
            // libXray keeps the link's name in "sendThrough"; Xray reads that field as a local IP
            // and refuses to start ("unable to send through: 🇺🇸"). Remove it and all empty fields.
            ob.remove("sendThrough");
            clean(ob);
            c.outboundJson = ob.toString();
            synchronized (loggedProto) {
                String k = c.proto + "/" + c.network + "/" + c.security;
                if (loggedProto.add(k)) L.i("convert sample " + k + ": " + L.cut(c.outboundJson, 700));
            }
        }
        return new JSONObject(c.outboundJson);
    }

    /** Removes null values and empty strings (recursively) so Xray uses its own defaults. */
    static void clean(Object o) throws Exception {
        if (o instanceof JSONObject) {
            JSONObject j = (JSONObject) o;
            JSONArray names = j.names();
            if (names == null) return;
            for (int i = 0; i < names.length(); i++) {
                String k = names.getString(i);
                Object v = j.opt(k);
                if (v == null || v == JSONObject.NULL || (v instanceof String && ((String) v).isEmpty())) j.remove(k);
                else clean(v);
            }
        } else if (o instanceof JSONArray) {
            JSONArray a = (JSONArray) o;
            for (int i = 0; i < a.length(); i++) clean(a.opt(i));
        }
    }

    static boolean isIp(String h) {
        return h.matches("[0-9.]+") || h.contains(":");
    }

    File logFile() {
        File dir = new File(ctx.getFilesDir(), "xray");
        dir.mkdirs();
        return new File(dir, "xray_error.log");
    }

    JSONObject logSection() throws Exception {
        return new JSONObject()
                .put("loglevel", "warning")
                .put("access", "none")
                .put("error", logFile().getAbsolutePath());
    }

    String buildConfig(List<Config> cs, int basePort) throws Exception {
        JSONObject root = new JSONObject();
        root.put("log", logSection());
        JSONArray ins = new JSONArray(), outs = new JSONArray(), rules = new JSONArray();
        for (int i = 0; i < cs.size(); i++) {
            Config c = cs.get(i);
            JSONObject ob = outbound(c);
            ob.put("tag", "o" + i);
            if (!isIp(c.host)) {
                InetAddress a = prober.resolve(c.host);
                if (a != null) pinAddress(ob, c.host, a.getHostAddress());
            }
            outs.put(ob);
            ins.put(httpInbound("i" + i, basePort + i));
            rules.put(new JSONObject()
                    .put("type", "field")
                    .put("inboundTag", new JSONArray().put("i" + i))
                    .put("outboundTag", "o" + i));
        }
        outs.put(new JSONObject().put("tag", "block").put("protocol", "blackhole"));
        root.put("inbounds", ins);
        root.put("outbounds", outs);
        root.put("routing", new JSONObject().put("domainStrategy", "AsIs").put("rules", rules));
        return root.toString();
    }

    static JSONObject httpInbound(String tag, int port) throws Exception {
        return new JSONObject()
                .put("tag", tag)
                .put("listen", "127.0.0.1")
                .put("port", port)
                .put("protocol", "http")
                .put("settings", new JSONObject());
    }

    /**
     * Puts the already-resolved IP into the outbound, but keeps the original domain wherever the
     * server needs to see it (TLS SNI and the HTTP Host header of ws / httpupgrade / xhttp).
     */
    static void pinAddress(JSONObject ob, String domain, String ip) throws Exception {
        JSONObject ss = ob.optJSONObject("streamSettings");
        if (ss == null) { ss = new JSONObject(); ob.put("streamSettings", ss); }
        String sec = ss.optString("security", "");
        String net = ss.optString("network", "tcp");
        String sn = "";
        if ("tls".equals(sec)) {
            JSONObject t = ss.optJSONObject("tlsSettings");
            if (t == null) { t = new JSONObject(); ss.put("tlsSettings", t); }
            if (t.optString("serverName", "").isEmpty()) t.put("serverName", domain);
            sn = t.optString("serverName", "");
        }
        String hostHdr = sn.isEmpty() ? domain : sn;
        String[][] map = {{"ws", "wsSettings"}, {"httpupgrade", "httpupgradeSettings"},
                {"xhttp", "xhttpSettings"}, {"splithttp", "splithttpSettings"}};
        for (String[] m : map) {
            if (!m[0].equals(net)) continue;
            JSONObject w = ss.optJSONObject(m[1]);
            if (w == null) { w = new JSONObject(); ss.put(m[1], w); }
            JSONObject hd = w.optJSONObject("headers");
            boolean has = !w.optString("host", "").isEmpty()
                    || (hd != null && (!hd.optString("Host", "").isEmpty() || !hd.optString("host", "").isEmpty()));
            if (!has) w.put("host", hostHdr);
        }
        replaceAddr(ob.opt("settings"), domain, ip);
    }

    static void replaceAddr(Object o, String domain, String ip) throws Exception {
        if (o instanceof JSONObject) {
            JSONObject j = (JSONObject) o;
            JSONArray names = j.names();
            if (names == null) return;
            for (int i = 0; i < names.length(); i++) {
                String k = names.getString(i);
                Object v = j.opt(k);
                if (("address".equals(k) || "server".equals(k)) && v instanceof String
                        && ((String) v).equalsIgnoreCase(domain)) {
                    j.put(k, ip);
                } else replaceAddr(v, domain, ip);
            }
        } else if (o instanceof JSONArray) {
            JSONArray a = (JSONArray) o;
            for (int i = 0; i < a.length(); i++) replaceAddr(a.opt(i), domain, ip);
        }
    }

    int freeBasePort(int n) {
        for (int base = 21000; base < 60000; base += n + 7) {
            boolean ok = true;
            for (int i = 0; i < n && ok; i++) {
                try {
                    java.net.ServerSocket s = new java.net.ServerSocket();
                    s.bind(new InetSocketAddress("127.0.0.1", base + i));
                    s.close();
                } catch (Exception e) {
                    ok = false;
                }
            }
            if (ok) return base;
        }
        return 21000;
    }

    String start(String configJson) {
        try {
            stop();
            logFile().delete();
            File dir = new File(ctx.getFilesDir(), "xray");
            dir.mkdirs();
            String req = LibXray.newXrayRunFromJSONRequest(dir.getAbsolutePath(), configJson);
            call(LibXray.runXrayFromJSON(req));
            try { Thread.sleep(400); } catch (InterruptedException ignored) { }
            return null;
        } catch (Throwable t) {
            return String.valueOf(t.getMessage());
        }
    }

    static void stop() {
        try {
            if (LibXray.getXrayState()) LibXray.stopXray();
        } catch (Throwable ignored) { }
    }

    /** Copies the tail of Xray's own error log into our log. */
    void flushXrayLog(int maxLines) {
        try {
            File f = logFile();
            if (!f.exists() || f.length() == 0) return;
            long len = f.length();
            FileInputStream in = new FileInputStream(f);
            long skip = Math.max(0, len - 60000);
            in.skip(skip);
            byte[] b = new byte[(int) (len - skip)];
            int off = 0, n;
            while (off < b.length && (n = in.read(b, off, b.length - off)) > 0) off += n;
            in.close();
            String[] ls = new String(b, 0, off, "UTF-8").split("\n");
            int from = Math.max(0, ls.length - maxLines);
            L.i("---- Xray core log (" + (ls.length - from) + " of " + ls.length + " lines) ----");
            for (int i = from; i < ls.length; i++) if (ls[i].trim().length() > 0) L.i("xray> " + L.cut(ls[i], 260));
        } catch (Throwable ignored) { }
    }

    // ------------------------------------------------------------------ real test
    public void testAll(List<Config> list, Listener l) {
        synchronized (LOCK) {
            loggedConfig = false;
            L.i("REAL TEST: " + list.size() + " configs, batch=" + batchSize + ", timeout=" + timeoutMs + "ms, rule="
                    + (strict == STRICT_TG ? "Telegram" : strict == STRICT_TG_YT ? "Telegram+YouTube" : "Telegram+YouTube+Instagram"));
            try {
                List<Config> ready = new ArrayList<Config>();
                for (Config c : list) {
                    if (l.cancelled()) return;
                    try {
                        outbound(c);
                        ready.add(c);
                    } catch (Throwable t) {
                        c.state = Config.FAIL;
                        c.note = "تبدیل کانفیگ ناموفق: " + t.getMessage();
                        l.onResult(c);
                    }
                }
                L.i("converted " + ready.size() + " of " + list.size());
                int bn = 0;
                for (int i = 0; i < ready.size() && !l.cancelled(); i += batchSize) {
                    runBatch(ready.subList(i, Math.min(ready.size(), i + batchSize)), l, ++bn);
                }
            } finally {
                stop();
            }
        }
    }

    private void runBatch(final List<Config> b, final Listener l, int bn) {
        if (b.isEmpty() || l.cancelled()) return;
        int base = freeBasePort(b.size());
        String err;
        String cfg = null;
        try {
            cfg = buildConfig(b, base);
            err = start(cfg);
        } catch (Exception e) {
            err = "build: " + e;
        }
        if (!loggedConfig && cfg != null) {
            loggedConfig = true;
            L.i("config sample (" + cfg.length() + " chars): " + L.cut(cfg, 1500));
        }
        if (err != null) {
            L.i("batch " + bn + " (" + b.size() + "): Xray START FAILED: " + err);
            flushXrayLog(30);
            if (b.size() == 1) {
                Config c = b.get(0);
                c.state = Config.FAIL;
                c.note = "هسته Xray این کانفیگ را قبول نکرد: " + L.cut(err, 120);
                l.onResult(c);
                return;
            }
            int h = b.size() / 2;
            runBatch(new ArrayList<Config>(b.subList(0, h)), l, bn);
            runBatch(new ArrayList<Config>(b.subList(h, b.size())), l, bn);
            return;
        }
        L.i("batch " + bn + ": Xray started with " + b.size() + " configs on ports " + base + "-" + (base + b.size() - 1));
        ExecutorService ex = Executors.newFixedThreadPool(Math.min(b.size(), 40));
        for (int i = 0; i < b.size(); i++) {
            final Config c = b.get(i);
            final int port = base + i;
            ex.submit(new Runnable() {
                public void run() {
                    try {
                        if (!l.cancelled()) probe(c, port);
                    } catch (Throwable t) {
                        c.state = Config.FAIL;
                        c.note = "خطا: " + t;
                        L.i("probe crash " + c.name + ": " + t);
                    }
                    l.onResult(c);
                }
            });
        }
        ex.shutdown();
        try {
            while (!ex.awaitTermination(500, TimeUnit.MILLISECONDS)) {
                if (l.cancelled()) {
                    stop();
                    ex.shutdownNow();
                    ex.awaitTermination(10, TimeUnit.SECONDS);
                    break;
                }
            }
        } catch (InterruptedException ignored) { }
        stop();
        flushXrayLog(40);
    }

    /** Result of one HTTP request through a proxy. */
    static class Res {
        int ms = -1, code = -1;
        String err = "";

        boolean ok() { return ms > 0; }

        public String toString() {
            return ok() ? ("OK " + code + " " + ms + "ms") : ("FAIL" + (code > 0 ? " code=" + code : "") + " " + err);
        }
    }

    void probe(final Config c, final int port) {
        Res tg = get(port, URL_TG, false);
        Res tg2 = null;
        if (!tg.ok()) tg2 = get(port, URL_TG2, false);
        c.tg = tg.ok() || (tg2 != null && tg2.ok());

        final Res[] yt = new Res[1], ig = new Res[1];
        boolean needMore = c.tg || strict != STRICT_TG;
        if (needMore) {
            Thread a = new Thread(new Runnable() { public void run() { yt[0] = get(port, URL_YT, true); } });
            Thread b = new Thread(new Runnable() { public void run() { ig[0] = get(port, URL_IG, false); } });
            a.start();
            b.start();
            try { a.join(timeoutMs + 3000); b.join(timeoutMs + 3000); } catch (InterruptedException ignored) { }
        }
        c.yt = yt[0] != null && yt[0].ok();
        c.ig = ig[0] != null && ig[0].ok();

        boolean pass;
        if (strict == STRICT_TG) pass = c.tg;
        else if (strict == STRICT_TG_YT) pass = c.tg && c.yt;
        else pass = c.tg && c.yt && c.ig;

        int delay = -1;
        if (tg.ok()) delay = tg.ms;
        else if (tg2 != null && tg2.ok()) delay = tg2.ms;
        if (c.yt && (delay <= 0 || yt[0].ms < delay)) delay = yt[0].ms;

        if (pass) {
            c.state = Config.OK;
            c.ms = delay > 0 ? delay : 9999;
            c.note = "";
        } else {
            c.state = Config.FAIL;
            if (!c.tg) c.note = "تلگرام باز نشد: " + shortErr(tg2 != null ? tg2 : tg);
            else if (!c.yt) c.note = "یوتیوب باز نشد: " + shortErr(yt[0]);
            else c.note = "اینستاگرام باز نشد: " + shortErr(ig[0]);
        }
        if (verbose) {
            L.i((pass ? "[OK]   " : "[FAIL] ") + L.cut(c.name, 32) + " | " + c.label() + " | " + c.host + ":" + c.port
                    + " | pre " + c.preMs + "ms"
                    + " | TG " + tg + (tg2 != null ? " / TG2 " + tg2 : "")
                    + (yt[0] != null ? " | YT " + yt[0] : "")
                    + (ig[0] != null ? " | IG " + ig[0] : ""));
        }
    }

    static String shortErr(Res r) {
        if (r == null) return "تست نشد";
        if (r.code > 0) return "کد " + r.code;
        String e = r.err;
        if (e.contains("Timeout") || e.contains("timed out") || e.contains("timeout")) return "مهلت تمام شد (timeout)";
        if (e.contains("SSL") || e.contains("Handshake")) return "خطای TLS";
        if (e.contains("refused")) return "اتصال رد شد";
        if (e.contains("reset") || e.contains("EOF") || e.contains("end of stream")) return "اتصال قطع شد";
        return L.cut(e, 60);
    }

    Res get(int port, String url, boolean need204) {
        Res r = new Res();
        HttpURLConnection c = null;
        long t = System.nanoTime();
        try {
            Proxy p = new Proxy(Proxy.Type.HTTP, new InetSocketAddress("127.0.0.1", port));
            c = (HttpURLConnection) new URL(url).openConnection(p);
            c.setConnectTimeout(timeoutMs);
            c.setReadTimeout(timeoutMs);
            c.setInstanceFollowRedirects(false);
            c.setUseCaches(false);
            c.setRequestProperty("User-Agent", UA);
            c.setRequestProperty("Accept", "text/html,*/*");
            c.setRequestProperty("Connection", "close");
            r.code = c.getResponseCode();
            int ms = (int) ((System.nanoTime() - t) / 1000000L);
            boolean good = need204 ? (r.code == 204 || r.code == 200) : (r.code >= 100 && r.code < 500);
            if (good) r.ms = Math.max(1, ms);
            else r.err = "http " + r.code;
        } catch (Throwable e) {
            r.err = e.getClass().getSimpleName() + ": " + e.getMessage() + " @" + ((System.nanoTime() - t) / 1000000L) + "ms";
        } finally {
            if (c != null) try { c.disconnect(); } catch (Throwable ignored) { }
        }
        return r;
    }

    // ------------------------------------------------------------------ download speed
    public void speedTest(List<Config> list, Listener l, int seconds) {
        synchronized (LOCK) {
            try {
                if (list.isEmpty()) return;
                int base = freeBasePort(list.size());
                String err;
                try {
                    err = start(buildConfig(list, base));
                } catch (Exception e) {
                    err = String.valueOf(e);
                }
                if (err != null) {
                    L.i("speed test: Xray start failed: " + err);
                    return;
                }
                for (int i = 0; i < list.size() && !l.cancelled(); i++) {
                    Config c = list.get(i);
                    int k = -1;
                    for (String u : URL_SPEED) {
                        k = download(base + i, u, seconds * 1000);
                        if (k > 0) break;
                    }
                    c.speedKbps = Math.max(0, k);
                    L.i("speed " + L.cut(c.name, 32) + ": " + (k > 0 ? c.speedText() : "failed"));
                    l.onResult(c);
                }
            } finally {
                stop();
            }
        }
    }

    int download(int port, String url, int maxMs) {
        HttpURLConnection c = null;
        try {
            Proxy p = new Proxy(Proxy.Type.HTTP, new InetSocketAddress("127.0.0.1", port));
            c = (HttpURLConnection) new URL(url).openConnection(p);
            c.setConnectTimeout(timeoutMs);
            c.setReadTimeout(timeoutMs);
            c.setUseCaches(false);
            c.setRequestProperty("User-Agent", UA);
            c.setRequestProperty("Connection", "close");
            if (c.getResponseCode() != 200) return -1;
            InputStream in = c.getInputStream();
            byte[] buf = new byte[32768];
            long start = System.nanoTime(), bytes = 0;
            int n;
            while ((n = in.read(buf)) > 0) {
                bytes += n;
                if ((System.nanoTime() - start) / 1000000L > maxMs) break;
            }
            long ms = Math.max(1, (System.nanoTime() - start) / 1000000L);
            if (bytes < 4096) return -1;
            return (int) (bytes * 8 / ms);
        } catch (Throwable e) {
            return -1;
        } finally {
            if (c != null) try { c.disconnect(); } catch (Throwable ignored) { }
        }
    }

    // ------------------------------------------------------------------ diagnostics
    static Res direct(String url, int to) {
        Res r = new Res();
        HttpURLConnection c = null;
        long t = System.nanoTime();
        try {
            c = (HttpURLConnection) new URL(url).openConnection();
            c.setConnectTimeout(to);
            c.setReadTimeout(to);
            c.setInstanceFollowRedirects(false);
            c.setRequestProperty("User-Agent", UA);
            r.code = c.getResponseCode();
            r.ms = (int) ((System.nanoTime() - t) / 1000000L);
        } catch (Throwable e) {
            r.err = e.getClass().getSimpleName() + ": " + e.getMessage();
        } finally {
            if (c != null) try { c.disconnect(); } catch (Throwable ignored) { }
        }
        return r;
    }

    /** Checks the app's own pipeline: Xray with a DIRECT outbound must be able to fetch normal sites. */
    public boolean selfTest() {
        synchronized (LOCK) {
            L.i("==== SELF-TEST ====");
            L.i("direct google 204: " + direct("https://www.google.com/generate_204", 8000));
            L.i("direct aparat: " + direct("https://www.aparat.com/", 8000));
            L.i("direct web.telegram.org (normally blocked in Iran): " + direct(URL_TG, 6000));
            try {
                int port = freeBasePort(1);
                JSONObject root = new JSONObject();
                root.put("log", logSection());
                root.put("inbounds", new JSONArray().put(httpInbound("i0", port)));
                root.put("outbounds", new JSONArray().put(new JSONObject().put("tag", "direct").put("protocol", "freedom")));
                String err = start(root.toString());
                if (err != null) {
                    L.i("SELF-TEST: Xray could not start even a simple config: " + err);
                    flushXrayLog(30);
                    return false;
                }
                Res a = get(port, "https://www.google.com/generate_204", true);
                Res b = get(port, "https://www.aparat.com/", false);
                Res c = get(port, "https://1.1.1.1/", false);
                L.i("via Xray(direct) google 204: " + a);
                L.i("via Xray(direct) aparat: " + b);
                L.i("via Xray(direct) https://1.1.1.1 (no DNS needed): " + c);
                stop();
                flushXrayLog(30);
                boolean ok = a.ok() || b.ok() || c.ok();
                L.i(ok ? "SELF-TEST PASSED: Xray + local proxy work; failures are from the servers/network."
                        : "SELF-TEST FAILED: the app's proxy pipeline itself is broken on this phone.");
                return ok;
            } catch (Throwable t) {
                L.i("SELF-TEST crash: " + t);
                stop();
                return false;
            }
        }
    }
}

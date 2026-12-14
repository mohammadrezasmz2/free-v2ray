package com.serveryab.app;

/** One proxy config parsed from a share link. */
public class Config {
    public static final int UNTESTED = 0;   // not tested yet
    public static final int OK = 1;         // passed the REAL test through Xray (sites opened)
    public static final int FAIL = 2;       // rejected
    public static final int PRE = 4;        // port answers (quick pre-check), waiting for real test

    public String raw;        // original share link (sent to the client app)
    public String proto;      // vless / vmess / trojan / ss / hysteria2 / tuic
    public String name = "";
    public String host = "";
    public int port;
    public String id = "";    // uuid / password (for de-duplication)
    public String network = "tcp";
    public String security = "";
    public String sni = "";
    public String wsHost = "";
    public String path = "/";
    public boolean udp;

    // results
    public volatile int state = UNTESTED;
    public volatile int ms = -1;          // OK: real delay through the proxy; PRE: port round-trip
    public volatile int preMs = -1;       // port round-trip from the quick pre-check
    public volatile boolean verified;     // websocket backend answered "101" in pre-check
    public volatile int okCount, tryCount;
    public volatile boolean yt, tg, ig;   // YouTube / Telegram Web / Instagram opened through it
    public volatile int speedKbps = -1;   // download speed through the proxy (-1 = not measured)
    public volatile String note = "";     // why it was rejected
    public String outboundJson;           // cached Xray outbound (converted by libXray)

    public String key() {
        return proto + "|" + host.toLowerCase() + "|" + port + "|" + id + "|" + network + "|" + path;
    }

    public boolean isWsLike() {
        return ("ws".equals(network) || "httpupgrade".equals(network))
                && !"reality".equals(security);
    }

    public boolean isTls() {
        return "tls".equals(security);
    }

    public String label() {
        String p = proto.toUpperCase();
        if ("HYSTERIA2".equals(p)) p = "HY2";
        StringBuilder b = new StringBuilder(p);
        if (!udp && network != null && !network.isEmpty() && !"tcp".equals(network)) b.append(" · ").append(network);
        if ("reality".equals(security)) b.append(" · Reality");
        else if ("tls".equals(security)) b.append(" · TLS");
        return b.toString();
    }

    public int lossPercent() {
        if (tryCount == 0) return 0;
        return (tryCount - okCount) * 100 / tryCount;
    }

    public String speedText() {
        if (speedKbps < 0) return "";
        if (speedKbps >= 1000) return String.format(java.util.Locale.US, "%.1f Mbps", speedKbps / 1000f);
        return speedKbps + " Kbps";
    }

    public void resetResults() {
        state = udp ? PRE : UNTESTED;
        ms = -1;
        preMs = -1;
        verified = false;
        okCount = 0;
        tryCount = 0;
        yt = tg = ig = false;
        speedKbps = -1;
        note = "";
    }
}

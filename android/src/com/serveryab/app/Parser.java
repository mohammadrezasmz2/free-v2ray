package com.serveryab.app;

import java.io.ByteArrayOutputStream;
import java.net.URLDecoder;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Pulls share links out of any text (plain list, base64 subscription, Telegram HTML page) and parses them. */
public class Parser {

    private static final Pattern LINK = Pattern.compile(
            "(?<![A-Za-z0-9])(vless|vmess|trojan|ss|hysteria2|hy2|tuic)://[^\\s<>\"'`\\\\]+",
            Pattern.CASE_INSENSITIVE);

    public static List<String> extractLinks(String content) {
        List<String> out = new ArrayList<String>();
        if (content == null) return out;
        String text = content.trim();
        if (!text.contains("://")) {
            String d = b64(text.replaceAll("\\s", ""));
            if (d != null && d.contains("://")) text = d;
        }
        text = text.replace("&amp;", "&").replace("&#38;", "&");
        Matcher m = LINK.matcher(text);
        while (m.find()) {
            String l = m.group();
            // trim trailing junk that often sticks to links in HTML/markdown
            while (l.length() > 0 && ").,;]".indexOf(l.charAt(l.length() - 1)) >= 0) l = l.substring(0, l.length() - 1);
            out.add(l);
        }
        return out;
    }

    public static Config parse(String link) {
        try {
            int i = link.indexOf("://");
            if (i < 0) return null;
            String scheme = link.substring(0, i).toLowerCase();
            String rest = link.substring(i + 3);
            Config c;
            if (scheme.equals("vmess")) c = vmess(rest);
            else c = uriStyle(scheme, rest);
            if (c == null || c.host.isEmpty() || c.port <= 0 || c.port > 65535) return null;
            c.raw = link;
            c.proto = scheme.equals("hy2") ? "hysteria2" : scheme;
            c.udp = c.proto.equals("hysteria2") || c.proto.equals("tuic");
            if (c.sni.isEmpty()) c.sni = c.wsHost.isEmpty() ? c.host : c.wsHost;
            if (c.name.trim().isEmpty()) c.name = c.host + ":" + c.port;
            return c;
        } catch (Exception e) {
            return null;
        }
    }

    // ---------------------------------------------------------------- vless / trojan / ss / hy2 / tuic
    private static Config uriStyle(String scheme, String rest) {
        Config c = new Config();
        int h = rest.indexOf('#');
        if (h >= 0) {
            c.name = dec(rest.substring(h + 1));
            rest = rest.substring(0, h);
        }
        String query = "";
        int q = rest.indexOf('?');
        if (q >= 0) {
            query = rest.substring(q + 1);
            rest = rest.substring(0, q);
        }
        while (rest.endsWith("/")) rest = rest.substring(0, rest.length() - 1);

        if (scheme.equals("ss") && rest.indexOf('@') < 0) {
            String d = b64(dec(rest));            // ss://BASE64(method:pass@host:port)
            if (d == null) return null;
            rest = d.trim();
        }
        String user = "";
        int at = rest.lastIndexOf('@');
        if (at >= 0) {
            user = rest.substring(0, at);
            rest = rest.substring(at + 1);
        }
        if (!hostPort(c, rest)) return null;
        c.id = dec(user);

        Map<String, String> p = query(query);
        c.network = low(p.get("type"), "tcp");
        c.security = low(p.get("security"), scheme.equals("trojan") ? "tls" : "");
        c.sni = first(p.get("sni"), p.get("peer"), "");
        c.wsHost = firstHost(p.get("host"));
        c.path = nz(p.get("path"), "/");
        if (scheme.equals("ss")) {
            c.network = "tcp";
            c.security = "";
            String pl = nz(p.get("plugin"), "");
            if (pl.contains("obfs") || pl.contains("v2ray")) c.network = "plugin";
        }
        return c;
    }

    // ---------------------------------------------------------------- vmess (base64 json)
    private static Config vmess(String rest) {
        String body = rest;
        int h = body.indexOf('#');
        String frag = "";
        if (h >= 0) { frag = dec(body.substring(h + 1)); body = body.substring(0, h); }
        String json = b64(dec(body));
        if (json == null) return null;
        Map<String, String> j = flatJson(json);
        Config c = new Config();
        c.host = nz(j.get("add"), "").trim();
        if (c.host.startsWith("[") && c.host.endsWith("]")) c.host = c.host.substring(1, c.host.length() - 1);
        c.port = Integer.parseInt(nz(j.get("port"), "0").trim());
        c.id = nz(j.get("id"), "");
        c.network = low(j.get("net"), "tcp");
        String tls = low(j.get("tls"), "");
        c.security = tls.equals("tls") || tls.equals("reality") ? tls : "";
        c.sni = nz(j.get("sni"), "");
        c.wsHost = firstHost(j.get("host"));
        c.path = nz(j.get("path"), "/");
        c.name = nz(j.get("ps"), frag);
        return c;
    }

    // ---------------------------------------------------------------- helpers
    private static boolean hostPort(Config c, String s) {
        s = s.trim();
        String host, port;
        if (s.startsWith("[")) {
            int e = s.indexOf(']');
            if (e < 0) return false;
            host = s.substring(1, e);
            port = s.substring(e + 1).replace(":", "");
        } else {
            int k = s.lastIndexOf(':');
            if (k < 0) return false;
            host = s.substring(0, k);
            port = s.substring(k + 1);
        }
        port = port.replaceAll("[^0-9]", "");
        if (host.isEmpty() || port.isEmpty() || port.length() > 5) return false;
        c.host = host;
        c.port = Integer.parseInt(port);
        return true;
    }

    private static Map<String, String> query(String q) {
        Map<String, String> m = new HashMap<String, String>();
        if (q == null || q.isEmpty()) return m;
        for (String part : q.split("&")) {
            int e = part.indexOf('=');
            if (e <= 0) continue;
            m.put(part.substring(0, e).toLowerCase(), dec(part.substring(e + 1)));
        }
        return m;
    }

    static String dec(String s) {
        try {
            return URLDecoder.decode(s.replace("+", "%2B"), "UTF-8");
        } catch (Exception e) {
            return s;
        }
    }

    private static String nz(String s, String d) { return s == null || s.isEmpty() ? d : s; }
    private static String low(String s, String d) { return nz(s, d).toLowerCase().trim(); }
    private static String first(String a, String b, String d) { return nz(a, nz(b, d)); }
    private static String firstHost(String s) {
        if (s == null) return "";
        int k = s.indexOf(',');
        return (k >= 0 ? s.substring(0, k) : s).trim();
    }

    /** Lenient base64 (standard or url-safe, with or without padding). Returns null if not valid text. */
    public static String b64(String s) {
        if (s == null) return null;
        s = s.trim().replace('-', '+').replace('_', '/').replaceAll("[\\s=]", "");
        if (s.isEmpty()) return null;
        ByteArrayOutputStream out = new ByteArrayOutputStream(s.length() * 3 / 4 + 3);
        int buf = 0, bits = 0;
        for (int i = 0; i < s.length(); i++) {
            char ch = s.charAt(i);
            int v;
            if (ch >= 'A' && ch <= 'Z') v = ch - 'A';
            else if (ch >= 'a' && ch <= 'z') v = ch - 'a' + 26;
            else if (ch >= '0' && ch <= '9') v = ch - '0' + 52;
            else if (ch == '+') v = 62;
            else if (ch == '/') v = 63;
            else return null;
            buf = (buf << 6) | v;
            bits += 6;
            if (bits >= 8) {
                bits -= 8;
                out.write((buf >> bits) & 0xFF);
            }
        }
        try {
            return new String(out.toByteArray(), "UTF-8");
        } catch (Exception e) {
            return null;
        }
    }

    /** Minimal parser for a flat JSON object (enough for vmess links). */
    static Map<String, String> flatJson(String s) {
        Map<String, String> m = new HashMap<String, String>();
        int i = s.indexOf('{');
        if (i < 0) return m;
        i++;
        int n = s.length();
        while (i < n) {
            while (i < n && (Character.isWhitespace(s.charAt(i)) || s.charAt(i) == ',')) i++;
            if (i >= n || s.charAt(i) == '}') break;
            if (s.charAt(i) != '"') break;
            StringBuilder key = new StringBuilder();
            i = readStr(s, i, key);
            while (i < n && s.charAt(i) != ':') i++;
            i++;
            while (i < n && Character.isWhitespace(s.charAt(i))) i++;
            if (i >= n) break;
            StringBuilder val = new StringBuilder();
            char ch = s.charAt(i);
            if (ch == '"') {
                i = readStr(s, i, val);
            } else if (ch == '{' || ch == '[') {
                int depth = 0;
                for (; i < n; i++) {
                    char x = s.charAt(i);
                    if (x == '{' || x == '[') depth++;
                    else if (x == '}' || x == ']') { depth--; if (depth == 0) { i++; break; } }
                }
            } else {
                while (i < n && s.charAt(i) != ',' && s.charAt(i) != '}') val.append(s.charAt(i++));
            }
            m.put(key.toString(), val.toString().trim());
        }
        return m;
    }

    private static int readStr(String s, int i, StringBuilder out) {
        i++; // opening quote
        int n = s.length();
        while (i < n) {
            char ch = s.charAt(i++);
            if (ch == '"') break;
            if (ch == '\\' && i < n) {
                char e = s.charAt(i++);
                switch (e) {
                    case 'n': out.append('\n'); break;
                    case 't': out.append('\t'); break;
                    case 'r': out.append('\r'); break;
                    case 'b': out.append('\b'); break;
                    case 'f': out.append('\f'); break;
                    case 'u':
                        if (i + 4 <= n) {
                            try { out.append((char) Integer.parseInt(s.substring(i, i + 4), 16)); } catch (Exception ignored) { }
                            i += 4;
                        }
                        break;
                    default: out.append(e);
                }
            } else out.append(ch);
        }
        return i;
    }
}

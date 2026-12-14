package com.serveryab.app;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.ArrayList;
import java.util.List;

/** Subscription sources (from the user's list) + downloading with a CDN mirror fallback. */
public class Sources {

    public static class Src {
        public boolean on;
        public String name;
        public String url;

        public Src(boolean on, String name, String url) {
            this.on = on;
            this.name = name;
            this.url = url;
        }
    }

    public static List<Src> defaults() {
        List<Src> l = new ArrayList<Src>();
        l.add(new Src(true, "⭐ free-v2ray · همه سالم‌ها (مخزن خودم)",
                "https://raw.githubusercontent.com/mohammadrezasmz2/free-v2ray/main/sub/all.txt"));
        l.add(new Src(true, "⭐ free-v2ray · سریع‌ترین‌ها (مخزن خودم)",
                "https://raw.githubusercontent.com/mohammadrezasmz2/free-v2ray/main/sub/fast.txt"));
        l.add(new Src(true, "Freedom-V2Ray · VLESS (هر ۲ ساعت)",
                "https://raw.githubusercontent.com/MahanKenway/Freedom-V2Ray/main/configs/vless.txt"));
        l.add(new Src(false, "Freedom-V2Ray · Mix (خیلی بزرگ)",
                "https://raw.githubusercontent.com/MahanKenway/Freedom-V2Ray/main/configs/mix.txt"));
        l.add(new Src(true, "SiNAVM · VLESS (آینه 10Dream)",
                "https://raw.githubusercontent.com/10Dream/sub-mod/main/sub/base64/sinavm-SVM-vless.txt"));
        l.add(new Src(true, "Freedom-V2Ray · Trojan",
                "https://raw.githubusercontent.com/MahanKenway/Freedom-V2Ray/main/configs/trojan.txt"));
        l.add(new Src(false, "V2Hub3 · Merged (خیلی بزرگ)",
                "https://raw.githubusercontent.com/10Dream/sub-mod/main/sub/base64/10ium-V2Hub3-merged"));
        l.add(new Src(true, "Radikal · TOP 100 (از v2ray-sub)",
                "https://raw.githubusercontent.com/0xRadikal/Free-v2ray-Configs/main/top100.txt"));
        l.add(new Src(true, "Radikal · Fast (از v2ray-sub)",
                "https://raw.githubusercontent.com/0xRadikal/Free-v2ray-Configs/main/fast/configs.txt"));
        l.add(new Src(true, "Radikal · Verified (از v2ray-sub)",
                "https://raw.githubusercontent.com/0xRadikal/Free-v2ray-Configs/main/verified/configs.txt"));
        l.add(new Src(false, "SoliSpirit · همه (خیلی بزرگ، از tconfig)",
                "https://raw.githubusercontent.com/SoliSpirit/v2ray-configs/refs/heads/main/all_configs.txt"));
        l.add(new Src(false, "تلگرام · OnlineVpnConfigs",
                "https://t.me/s/OnlineVpnConfigs"));
        l.add(new Src(false, "تلگرام · proxyvpn_azad_v2ray",
                "https://t.me/s/proxyvpn_azad_v2ray"));
        return l;
    }

    public static String serialize(List<Src> l) {
        StringBuilder b = new StringBuilder();
        for (Src s : l) {
            b.append(s.on ? "1" : "0").append('\t')
                    .append(s.name.replace('\t', ' ').replace('\n', ' ')).append('\t')
                    .append(s.url.trim()).append('\n');
        }
        return b.toString();
    }

    public static List<Src> deserialize(String s) {
        List<Src> l = new ArrayList<Src>();
        if (s == null) return l;
        for (String line : s.split("\n")) {
            String[] p = line.split("\t");
            if (p.length == 3) l.add(new Src("1".equals(p[0]), p[1], p[2]));
        }
        return l;
    }

    /** raw.githubusercontent.com/U/R/BRANCH/PATH  ->  cdn.jsdelivr.net/gh/U/R@BRANCH/PATH */
    static String mirror(String url) {
        String pre = "https://raw.githubusercontent.com/";
        if (!url.startsWith(pre)) return null;
        String[] p = url.substring(pre.length()).split("/", 4);
        if (p.length < 4) return null;
        return "https://cdn.jsdelivr.net/gh/" + p[0] + "/" + p[1] + "@" + p[2] + "/" + p[3];
    }

    public static String fetch(String url) throws Exception {
        Exception last = null;
        String[] tries = mirror(url) == null ? new String[]{url} : new String[]{url, mirror(url)};
        for (String u : tries) {
            try {
                return get(u);
            } catch (Exception e) {
                last = e;
            }
        }
        throw last;
    }

    private static String get(String u) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(u).openConnection();
        c.setConnectTimeout(12000);
        c.setReadTimeout(20000);
        c.setInstanceFollowRedirects(true);
        c.setRequestProperty("User-Agent", "v2rayNG/1.9.0");
        try {
            int code = c.getResponseCode();
            if (code != 200) throw new Exception("HTTP " + code);
            InputStream in = c.getInputStream();
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[16384];
            int n;
            int total = 0;
            while ((n = in.read(buf)) > 0) {
                out.write(buf, 0, n);
                total += n;
                if (total > 15 * 1024 * 1024) break;
            }
            return out.toString("UTF-8");
        } finally {
            c.disconnect();
        }
    }
}

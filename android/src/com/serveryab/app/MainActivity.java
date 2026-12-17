package com.serveryab.app;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ActivityNotFoundException;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.NetworkInfo;
import android.net.NetworkRequest;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.telephony.TelephonyManager;
import android.text.TextUtils;
import android.util.Base64;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.BaseAdapter;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.ProgressBar;
import android.widget.Spinner;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.Date;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

public class MainActivity extends Activity {

    static final int BG = 0xFF0B1220, CARD = 0xFF162033, CARD2 = 0xFF1E2A42, TXT = 0xFFE5E7EB,
            SUB = 0xFF94A3B8, GREEN = 0xFF22C55E, YELLOW = 0xFFFACC15, ORANGE = 0xFFFB923C,
            RED = 0xFFEF4444, BLUE = 0xFF3B82F6, PURPLE = 0xFF8B5CF6;

    static final String[] CLIENTS = {"Hiddify", "Happ", "v2rayNG", "هر بار بپرس"};
    static final String[] PKGS = {"app.hiddify.com", "com.happproxy", "com.v2ray.ang"};
    static final String[] DL = {
            "https://github.com/hiddify/hiddify-app/releases",
            "https://play.google.com/store/apps/details?id=com.happproxy",
            "https://github.com/2dust/v2rayNG/releases"};
    static final String[] FILTERS = {"سالم · کمترین پینگ", "سالم · بیشترین سرعت", "VLESS", "VMess", "Trojan",
            "Shadowsocks", "Hysteria2 / TUIC", "ردشده‌ها"};
    static final int[] MAX_OPTS = {500, 1000, 1500, 2500, 4000};
    static final int[] REAL_OPTS = {100, 200, 300, 500};
    static final int[] SITE_TO = {7000, 10000, 15000};
    static final int[] BATCH_OPTS = {10, 20, 40};
    static final int SPEED_TOP = 10;

    SharedPreferences prefs;
    final Handler ui = new Handler(Looper.getMainLooper());
    final Prober prober = new Prober();
    RealTester real;
    boolean realReady;

    final List<Config> all = new ArrayList<Config>();
    final List<Config> shown = new ArrayList<Config>();
    volatile boolean testing;
    volatile int generation;
    ExecutorService pool;
    String lastNet = "";
    String testedNet = "";
    long testedAt;

    TextView netView, statusView;
    ProgressBar progress;
    Button btnFetch, btnRetest;
    Spinner clientSpin, filterSpin;
    RowAdapter adapter;

    // =====================================================================================
    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        prefs = getSharedPreferences("main", MODE_PRIVATE);
        installCrashLog();
        L.i("ServerYab 3.2 started");
        buildUi();
        lastNet = netLabel();
        netView.setText(lastNet);
        loadCache();
        refreshList();
        if (all.isEmpty()) statusView.setText("برای شروع «دریافت و تست» را بزنید.");
        else statusView.setText(summary() + "\nآخرین تست: " + testedNet + " · " + timeStr(testedAt));
        SubServer.get();
        watchNetwork();
        real = new RealTester(this, prober);
        new Thread(new Runnable() {
            public void run() {
                final boolean ok = RealTester.init(MainActivity.this);
                final String v = ok ? RealTester.version() : "";
                ui.post(new Runnable() {
                    public void run() {
                        realReady = ok;
                        if (!ok) statusView.setText("⚠ هسته Xray روی این گوشی بارگذاری نشد؛ فقط تست پینگ ممکن است.\n" + RealTester.loadError);
                        else if (all.isEmpty()) statusView.setText("هسته Xray " + v + " آماده است. «دریافت و تست» را بزنید.");
                    }
                });
            }
        }).start();
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        generation++;
        if (pool != null) pool.shutdownNow();
    }

    // =====================================================================================
    // UI helpers
    int dp(float v) { return (int) (v * getResources().getDisplayMetrics().density + 0.5f); }

    GradientDrawable round(int color, float r) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(dp(r));
        return g;
    }

    Button button(String text, int color) {
        Button bt = new Button(this);
        bt.setText(text);
        bt.setAllCaps(false);
        bt.setTextColor(Color.WHITE);
        bt.setTextSize(13.5f);
        bt.setBackground(round(color, 10));
        bt.setPadding(dp(6), 0, dp(6), 0);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, dp(44), 1f);
        lp.setMargins(dp(4), dp(4), dp(4), dp(4));
        bt.setLayoutParams(lp);
        return bt;
    }

    TextView text(String s, float size, int color) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(size);
        t.setTextColor(color);
        return t;
    }

    void toast(String s) { Toast.makeText(this, s, Toast.LENGTH_LONG).show(); }

    void buildUi() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(BG);
        root.setPadding(dp(10), dp(14), dp(10), dp(6));
        root.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        getWindow().setStatusBarColor(BG);
        getWindow().setNavigationBarColor(BG);

        LinearLayout head = new LinearLayout(this);
        head.setGravity(Gravity.CENTER_VERTICAL);
        TextView title = text("سرور یاب", 22, TXT);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        head.addView(title, new LinearLayout.LayoutParams(0, -2, 1f));
        netView = text("", 12, TXT);
        netView.setBackground(round(CARD2, 20));
        netView.setPadding(dp(12), dp(5), dp(12), dp(5));
        head.addView(netView);
        TextView gear = text("⚙", 22, TXT);
        gear.setPadding(dp(12), 0, dp(4), 0);
        head.addView(gear);
        root.addView(head);

        statusView = text("", 13, SUB);
        statusView.setPadding(dp(4), dp(8), dp(4), dp(4));
        root.addView(statusView);

        progress = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        progress.setMax(1000);
        progress.setVisibility(View.GONE);
        root.addView(progress, new LinearLayout.LayoutParams(-1, dp(8)));

        LinearLayout r1 = new LinearLayout(this);
        btnFetch = button("⬇  دریافت و تست", 0xFF15803D);
        btnRetest = button("⟳  تست مجدد", BLUE);
        r1.addView(btnFetch);
        r1.addView(btnRetest);
        root.addView(r1);

        LinearLayout r2 = new LinearLayout(this);
        Button bSrc = button("منابع", CARD2);
        Button b50 = button("ساب Top 50", PURPLE);
        Button b100 = button("ساب Top 100", PURPLE);
        r2.addView(bSrc);
        r2.addView(b50);
        r2.addView(b100);
        root.addView(r2);

        LinearLayout r3 = new LinearLayout(this);
        r3.setGravity(Gravity.CENTER_VERTICAL);
        r3.setPadding(dp(4), dp(4), dp(4), dp(4));
        r3.addView(text("اتصال با:", 13, SUB));
        clientSpin = new Spinner(this);
        clientSpin.setAdapter(spinAdapter(CLIENTS));
        clientSpin.setSelection(prefs.getInt("client", 0));
        r3.addView(clientSpin, new LinearLayout.LayoutParams(0, -2, 1f));
        filterSpin = new Spinner(this);
        filterSpin.setAdapter(spinAdapter(FILTERS));
        filterSpin.setSelection(Math.min(prefs.getInt("filter2", 0), FILTERS.length - 1));
        r3.addView(filterSpin, new LinearLayout.LayoutParams(0, -2, 1.3f));
        root.addView(r3);

        LinearLayout r4 = new LinearLayout(this);
        Button bLog = button("📋 لاگ", 0xFF334155);
        Button bDiag = button("🩺 عیب‌یابی", 0xFF334155);
        Button bClip = button("🧪 تست کپی‌شده", 0xFF334155);
        r4.addView(bLog);
        r4.addView(bDiag);
        r4.addView(bClip);
        root.addView(r4);
        bLog.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { logDialog(); }
        });
        bDiag.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { diagnose(); }
        });
        bClip.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { testClipboard(); }
        });

        ListView lv = new ListView(this);
        lv.setDivider(null);
        lv.setDividerHeight(0);
        lv.setFastScrollEnabled(true);
        adapter = new RowAdapter();
        lv.setAdapter(adapter);
        root.addView(lv, new LinearLayout.LayoutParams(-1, 0, 1f));

        TextView foot = text("فقط سرورهایی که واقعاً سایت تلگرام را باز کردند نمایش داده می‌شوند · روی سرور بزنید = اتصال · نگه‌دارید = گزینه‌ها", 11, SUB);
        foot.setGravity(Gravity.CENTER);
        foot.setPadding(0, dp(4), 0, 0);
        root.addView(foot);

        setContentView(root);

        btnFetch.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { if (testing) stopTest(); else fetchAndTest(); }
        });
        btnRetest.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                if (testing) return;
                if (all.isEmpty()) fetchAndTest(); else retestAll("تست مجدد");
            }
        });
        bSrc.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { sourcesDialog(); }
        });
        b50.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { subDialog(50); }
        });
        b100.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { subDialog(100); }
        });
        gear.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { settingsDialog(); }
        });
        clientSpin.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            public void onItemSelected(AdapterView<?> p, View v, int pos, long id) { prefs.edit().putInt("client", pos).apply(); }
            public void onNothingSelected(AdapterView<?> p) { }
        });
        filterSpin.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            public void onItemSelected(AdapterView<?> p, View v, int pos, long id) {
                prefs.edit().putInt("filter2", pos).apply();
                refreshList();
            }
            public void onNothingSelected(AdapterView<?> p) { }
        });
        lv.setOnItemClickListener(new AdapterView.OnItemClickListener() {
            public void onItemClick(AdapterView<?> p, View v, int pos, long id) {
                Config c = shown.get(pos);
                if (c.state == Config.FAIL) {
                    toast("این سرور رد شده: " + c.note);
                    return;
                }
                int cl = clientSpin.getSelectedItemPosition();
                if (cl == 3) chooseClient(c); else openIn(cl, c);
            }
        });
        lv.setOnItemLongClickListener(new AdapterView.OnItemLongClickListener() {
            public boolean onItemLongClick(AdapterView<?> p, View v, int pos, long id) {
                itemMenu(shown.get(pos));
                return true;
            }
        });
    }

    ArrayAdapter<String> spinAdapter(String[] items) {
        ArrayAdapter<String> a = new ArrayAdapter<String>(this, android.R.layout.simple_spinner_item, items);
        a.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        return a;
    }

    void setBusy(boolean busy) {
        testing = busy;
        progress.setVisibility(busy ? View.VISIBLE : View.GONE);
        btnFetch.setText(busy ? "■  توقف" : "⬇  دریافت و تست");
        btnFetch.setBackground(round(busy ? RED : 0xFF15803D, 10));
        btnRetest.setEnabled(!busy);
        btnRetest.setAlpha(busy ? 0.4f : 1f);
    }

    // =====================================================================================
    class RowAdapter extends BaseAdapter {
        public int getCount() { return shown.size(); }
        public Object getItem(int i) { return shown.get(i); }
        public long getItemId(int i) { return i; }

        public View getView(int i, View v, ViewGroup parent) {
            Holder h;
            if (v == null) {
                LinearLayout row = new LinearLayout(MainActivity.this);
                row.setGravity(Gravity.CENTER_VERTICAL);
                row.setPadding(dp(10), dp(10), dp(10), dp(10));
                row.setLayoutParams(new android.widget.AbsListView.LayoutParams(-1, -2));
                h = new Holder();
                h.rank = text("", 13, Color.WHITE);
                h.rank.setGravity(Gravity.CENTER);
                h.rank.setTypeface(Typeface.DEFAULT_BOLD);
                row.addView(h.rank, new LinearLayout.LayoutParams(dp(34), dp(34)));
                LinearLayout mid = new LinearLayout(MainActivity.this);
                mid.setOrientation(LinearLayout.VERTICAL);
                mid.setPadding(dp(10), 0, dp(10), 0);
                h.name = text("", 14, TXT);
                h.name.setSingleLine(true);
                h.name.setEllipsize(TextUtils.TruncateAt.END);
                h.name.setTextDirection(View.TEXT_DIRECTION_FIRST_STRONG);
                h.info = text("", 11, SUB);
                h.info.setSingleLine(true);
                h.info.setEllipsize(TextUtils.TruncateAt.END);
                h.sites = text("", 11, GREEN);
                h.sites.setSingleLine(true);
                mid.addView(h.name);
                mid.addView(h.info);
                mid.addView(h.sites);
                row.addView(mid, new LinearLayout.LayoutParams(0, -2, 1f));
                h.ms = text("", 15, TXT);
                h.ms.setTypeface(Typeface.DEFAULT_BOLD);
                h.ms.setGravity(Gravity.CENTER);
                row.addView(h.ms, new LinearLayout.LayoutParams(dp(80), -2));
                row.setTag(h);
                v = row;
            }
            h = (Holder) v.getTag();
            Config c = shown.get(i);
            h.rank.setText(String.valueOf(i + 1));
            h.name.setText(c.name);
            h.info.setText(c.label());
            int col;
            String ms;
            if (c.state == Config.OK) {
                ms = c.ms + " ms";
                col = c.ms < 700 ? GREEN : c.ms < 1500 ? YELLOW : c.ms < 3000 ? ORANGE : RED;
                StringBuilder s = new StringBuilder();
                s.append(c.tg ? "Telegram ✓  " : "Telegram ✗  ");
                s.append(c.yt ? "YouTube ✓  " : "YouTube ✗  ");
                s.append(c.ig ? "Instagram ✓" : "Instagram ✗");
                if (c.speedKbps >= 0) s.append("   ⬇ ").append(c.speedKbps == 0 ? "کند" : c.speedText());
                h.sites.setText(s.toString());
                h.sites.setTextColor(GREEN);
                h.sites.setVisibility(View.VISIBLE);
            } else if (c.state == Config.FAIL) {
                ms = "رد";
                col = 0xFF64748B;
                h.sites.setText(c.note == null || c.note.isEmpty() ? "جواب نداد" : c.note);
                h.sites.setTextColor(RED);
                h.sites.setVisibility(View.VISIBLE);
            } else {
                ms = "…";
                col = SUB;
                h.sites.setText(c.state == Config.PRE ? "در صف تست واقعی" : "");
                h.sites.setTextColor(SUB);
                h.sites.setVisibility(c.state == Config.PRE ? View.VISIBLE : View.GONE);
            }
            h.ms.setText(ms);
            h.ms.setTextColor(col);
            h.rank.setBackground(round(c.state == Config.OK ? col : 0xFF334155, 17));
            h.rank.setTextColor(c.state == Config.OK ? 0xFF0B1220 : Color.WHITE);
            v.setBackground(round(CARD, 12));
            v.setAlpha(c.state == Config.FAIL ? 0.6f : 1f);
            return v;
        }
    }

    static class Holder {
        TextView rank, name, info, sites, ms;
    }

    // =====================================================================================
    // Sorting / filtering
    static long sortKey(Config c, boolean bySpeed) {
        switch (c.state) {
            case Config.OK:
                if (bySpeed) return c.speedKbps > 0 ? 1000000L - Math.min(c.speedKbps, 999999) : 2000000L + c.ms;
                return c.ms;
            case Config.PRE:
                return 1000000000L + Math.max(c.preMs, 0);
            case Config.UNTESTED:
                return 1500000000L;
            default:
                return 2000000000L;
        }
    }

    static void sortList(List<Config> l, final boolean bySpeed) {
        final Map<Config, Long> k = new HashMap<Config, Long>();
        for (Config c : l) k.put(c, sortKey(c, bySpeed));
        Collections.sort(l, new Comparator<Config>() {
            public int compare(Config a, Config b) {
                long x = k.get(a), y = k.get(b);
                return x < y ? -1 : x > y ? 1 : 0;
            }
        });
    }

    boolean passes(Config c, int f) {
        boolean ok = c.state == Config.OK;
        switch (f) {
            case 0: case 1: return ok;
            case 2: return ok && "vless".equals(c.proto);
            case 3: return ok && "vmess".equals(c.proto);
            case 4: return ok && "trojan".equals(c.proto);
            case 5: return ok && "ss".equals(c.proto);
            case 6: return ok && c.udp;
            default: return c.state == Config.FAIL;
        }
    }

    /** Verified servers, best first (by real delay). */
    List<Config> ranked() {
        List<Config> copy;
        synchronized (all) { copy = new ArrayList<Config>(all); }
        List<Config> ok = new ArrayList<Config>();
        for (Config c : copy) if (c.state == Config.OK) ok.add(c);
        sortList(ok, false);
        return ok;
    }

    void refreshList() {
        List<Config> copy;
        synchronized (all) { copy = new ArrayList<Config>(all); }
        int f = filterSpin.getSelectedItemPosition();
        sortList(copy, f == 1);
        shown.clear();
        for (Config c : copy) if (passes(c, f)) shown.add(c);
        if (testing && f <= 1) {
            // while testing also show the ones still waiting, below the verified ones
            for (Config c : copy) if (c.state == Config.PRE && shown.size() < 400) shown.add(c);
        }
        adapter.notifyDataSetChanged();
        List<String> links = new ArrayList<String>();
        for (Config c : ranked()) links.add(c.raw);
        SubServer.ranked = links;
    }

    String summary() {
        int ok = 0, fail = 0, pre = 0, best = -1;
        synchronized (all) {
            for (Config c : all) {
                if (c.state == Config.OK) {
                    ok++;
                    if (best < 0 || c.ms < best) best = c.ms;
                } else if (c.state == Config.FAIL) fail++;
                else if (c.state == Config.PRE) pre++;
            }
        }
        String s = "✓ " + ok + " سرور واقعاً کار می‌کند · " + fail + " رد شد";
        if (pre > 0) s += " · " + pre + " در صف";
        if (best > 0) s += "\nبهترین تأخیر واقعی: " + best + " ms";
        return s;
    }

    // =====================================================================================
    // Fetch + test
    void fetchAndTest() {
        final List<Sources.Src> srcs = new ArrayList<Sources.Src>();
        for (Sources.Src s : loadSources()) if (s.on) srcs.add(s);
        if (srcs.isEmpty()) {
            toast("هیچ منبعی فعال نیست. از «منابع» یکی را روشن کنید.");
            return;
        }
        final int gen = ++generation;
        setBusy(true);
        progress.setIndeterminate(true);
        statusView.setText("در حال دریافت کانفیگ‌ها از " + srcs.size() + " منبع…");
        final int max = prefs.getInt("max", 1500);
        new Thread(new Runnable() {
            public void run() {
                ExecutorService fp = Executors.newFixedThreadPool(4);
                List<Future<List<Config>>> fs = new ArrayList<Future<List<Config>>>();
                for (final Sources.Src s : srcs) {
                    fs.add(fp.submit(new java.util.concurrent.Callable<List<Config>>() {
                        public List<Config> call() throws Exception {
                            String body = Sources.fetch(s.url);
                            List<Config> out = new ArrayList<Config>();
                            for (String l : Parser.extractLinks(body)) {
                                Config c = Parser.parse(l);
                                if (c != null) out.add(c);
                            }
                            return out;
                        }
                    }));
                }
                List<List<Config>> per = new ArrayList<List<Config>>();
                final StringBuilder errs = new StringBuilder();
                for (int i = 0; i < fs.size(); i++) {
                    try {
                        per.add(fs.get(i).get(60, TimeUnit.SECONDS));
                        L.i("source OK: " + srcs.get(i).name + " -> " + per.get(per.size() - 1).size() + " configs");
                    } catch (Exception e) {
                        L.i("source FAILED: " + srcs.get(i).name + " -> " + e);
                        if (errs.length() > 0) errs.append("، ");
                        errs.append(srcs.get(i).name);
                    }
                }
                fp.shutdownNow();
                if (gen != generation) return;

                final List<Config> merged = new ArrayList<Config>();
                Set<String> seen = new HashSet<String>();
                int idx = 0;
                boolean more = true;
                while (more && merged.size() < max) {
                    more = false;
                    for (List<Config> l : per) {
                        if (idx < l.size()) {
                            more = true;
                            Config c = l.get(idx);
                            if (seen.add(c.key())) merged.add(c);
                            if (merged.size() >= max) break;
                        }
                    }
                    idx++;
                }
                ui.post(new Runnable() {
                    public void run() {
                        if (gen != generation) return;
                        if (merged.isEmpty()) {
                            setBusy(false);
                            statusView.setText("هیچ کانفیگی دریافت نشد."
                                    + (errs.length() > 0 ? "\nمنابع در دسترس نبودند: " + errs : "")
                                    + "\nاینترنت را چک کنید یا از «منابع» لینک دیگری اضافه کنید.");
                            return;
                        }
                        synchronized (all) {
                            all.clear();
                            all.addAll(merged);
                        }
                        if (errs.length() > 0) toast("دریافت نشد: " + errs);
                        runTests(gen, merged.size() + " کانفیگ دریافت شد");
                    }
                });
            }
        }).start();
    }

    void retestAll(String why) {
        final int gen = ++generation;
        setBusy(true);
        runTests(gen, why);
    }

    void stopTest() {
        generation++;
        if (pool != null) pool.shutdownNow();
        RealTester.stop();
        setBusy(false);
        refreshList();
        statusView.setText("متوقف شد · " + summary());
    }

    void status(final int gen, final String s, final int prog) {
        ui.post(new Runnable() {
            public void run() {
                if (gen != generation) return;
                statusView.setText(s);
                if (prog >= 0) progress.setProgress(prog);
            }
        });
    }

    void runTests(final int gen, final String headline) {
        final List<Config> list;
        synchronized (all) { list = new ArrayList<Config>(all); }
        final List<Config> tcp = new ArrayList<Config>();
        final List<Config> udp = new ArrayList<Config>();
        for (Config c : list) {
            c.resetResults();
            if (c.udp) udp.add(c); else tcp.add(c);
        }
        final String net = netLabel();
        progress.setIndeterminate(false);
        progress.setProgress(0);
        statusView.setText(headline + " · بررسی اولیه روی «" + net + "»…");
        refreshList();
        prober.clearDns();
        prober.connectTimeout = 2500;
        prober.readTimeout = 3500;
        real.timeoutMs = SITE_TO[Math.min(prefs.getInt("siteTo", 1), SITE_TO.length - 1)];
        real.strict = prefs.getInt("strict3", RealTester.STRICT_TG);
        real.batchSize = prefs.getInt("batch", 20);
        final int realMax = prefs.getInt("realMax", 300);

        final Runnable ticker = new Runnable() {
            public void run() {
                if (gen != generation) return;
                refreshList();
                ui.postDelayed(this, 800);
            }
        };
        ui.postDelayed(ticker, 800);

        new Thread(new Runnable() {
            public void run() {
                // ---------- phase A: quick port check of every server (drops the dead ones fast)
                final AtomicInteger done = new AtomicInteger();
                final AtomicInteger dnsFail = new AtomicInteger(), portFail = new AtomicInteger();
                final int total = tcp.size();
                L.i("==== TEST on " + net + " · " + list.size() + " configs (" + tcp.size() + " tcp, " + udp.size() + " udp) ====");
                pool = Executors.newFixedThreadPool(48);
                for (final Config c : tcp) {
                    pool.submit(new Runnable() {
                        public void run() {
                            if (gen != generation) return;
                            int m = prober.tcpOnce(c);
                            c.preMs = m;
                            if (m > 0) c.state = Config.PRE;
                            else {
                                c.state = Config.FAIL;
                                c.note = m == -2 ? "آدرس سرور (DNS) پیدا نشد" : "پورت سرور جواب نداد";
                                if (m == -2) dnsFail.incrementAndGet(); else portFail.incrementAndGet();
                            }
                            int d = done.incrementAndGet();
                            if (d % 10 == 0 || d == total)
                                status(gen, "مرحله ۱ از ۳ · بررسی اولیه: " + d + " از " + total, total == 0 ? 300 : d * 300 / total);
                        }
                    });
                }
                pool.shutdown();
                try { pool.awaitTermination(15, TimeUnit.MINUTES); } catch (InterruptedException ignored) { }
                if (gen != generation) return;

                L.i("phase 1 (port check): " + (total - dnsFail.get() - portFail.get()) + " answered, "
                        + portFail.get() + " port dead, " + dnsFail.get() + " DNS failed");
                // ---------- phase B: REAL test through Xray
                List<Config> pre = new ArrayList<Config>();
                for (Config c : tcp) if (c.state == Config.PRE) pre.add(c);
                Collections.sort(pre, new Comparator<Config>() {
                    public int compare(Config a, Config b) { return a.preMs - b.preMs; }
                });
                final List<Config> cand = new ArrayList<Config>(pre.subList(0, Math.min(realMax, pre.size())));
                for (int i = realMax; i < pre.size(); i++) {
                    pre.get(i).state = Config.FAIL;
                    pre.get(i).note = "به تست واقعی نرسید (کندتر از " + realMax + " سرور اول)";
                }
                for (int i = 0; i < udp.size() && i < 40; i++) cand.add(udp.get(i));
                for (int i = 40; i < udp.size(); i++) { udp.get(i).state = Config.FAIL; udp.get(i).note = "به تست نرسید"; }

                boolean ready = RealTester.init(MainActivity.this);
                realReady = ready;
                L.i("phase 2 candidates: " + cand.size() + (ready ? "" : " (Xray core NOT available -> ping only)"));
                if (!ready) {
                    // fallback: core not available on this phone -> keep port-check results
                    for (Config c : cand) {
                        if (c.udp) { c.state = Config.FAIL; c.note = "بدون هسته قابل تست نیست"; continue; }
                        c.state = Config.OK;
                        c.ms = c.preMs;
                        c.note = "فقط پینگ";
                    }
                } else {
                    final int ct = cand.size();
                    final AtomicInteger d2 = new AtomicInteger();
                    final AtomicInteger okN = new AtomicInteger();
                    status(gen, "مرحله ۲ از ۳ · تست واقعی " + ct + " سرور با هسته Xray…", 300);
                    real.testAll(cand, new RealTester.Listener() {
                        public boolean cancelled() { return gen != generation; }
                        public void onResult(Config c) {
                            int d = d2.incrementAndGet();
                            if (c.state == Config.OK) okN.incrementAndGet();
                            status(gen, "مرحله ۲ از ۳ · تست واقعی (باز کردن سایت تلگرام): " + d + " از " + ct
                                    + "\n✓ " + okN.get() + " سرور سالم پیدا شد", 300 + (ct == 0 ? 600 : d * 600 / ct));
                        }
                        public void log(String s) { }
                    });
                    if (gen != generation) return;

                    // ---------- phase C: download speed of the best ones
                    List<Config> ok = new ArrayList<Config>();
                    for (Config c : cand) if (c.state == Config.OK) ok.add(c);
                    sortList(ok, false);
                    final List<Config> top = new ArrayList<Config>(ok.subList(0, Math.min(SPEED_TOP, ok.size())));
                    if (!top.isEmpty() && prefs.getBoolean("speed", true)) {
                        final AtomicInteger d3 = new AtomicInteger();
                        status(gen, "مرحله ۳ از ۳ · تست سرعت دانلود " + top.size() + " سرور برتر…", 900);
                        real.speedTest(top, new RealTester.Listener() {
                            public boolean cancelled() { return gen != generation; }
                            public void onResult(Config c) {
                                int d = d3.incrementAndGet();
                                status(gen, "مرحله ۳ از ۳ · تست سرعت دانلود: " + d + " از " + top.size(), 900 + d * 100 / top.size());
                            }
                            public void log(String s) { }
                        }, 5);
                    }
                }
                if (gen != generation) return;

                ui.post(new Runnable() {
                    public void run() {
                        if (gen != generation) return;
                        ui.removeCallbacks(ticker);
                        testedNet = net;
                        testedAt = System.currentTimeMillis();
                        setBusy(false);
                        refreshList();
                        saveCache();
                        L.i("DONE: " + summary().replace('\n', ' '));
                        statusView.setText("تست روی «" + net + "» تمام شد\n" + summary()
                                + (realReady ? "" : "\n⚠ هسته Xray بارگذاری نشد؛ نتیجه فقط پینگ است."));
                        if (!net.equals(netLabel())) statusView.append("\nشبکه وسط تست عوض شد؛ دوباره تست کنید.");
                    }
                });
            }
        }).start();
    }

    void retestOne(final Config c, final boolean speed) {
        if (testing) { toast("صبر کنید تست فعلی تمام شود."); return; }
        if (!realReady) { toast("هسته Xray در دسترس نیست."); return; }
        toast(speed ? "تست سرعت دانلود: " + c.name : "تست واقعی دوباره: " + c.name);
        real.timeoutMs = SITE_TO[Math.min(prefs.getInt("siteTo", 1), SITE_TO.length - 1)];
        real.strict = prefs.getInt("strict3", RealTester.STRICT_TG);
        new Thread(new Runnable() {
            public void run() {
                List<Config> one = new ArrayList<Config>();
                one.add(c);
                RealTester.Listener l = new RealTester.Listener() {
                    public boolean cancelled() { return false; }
                    public void onResult(Config x) { }
                    public void log(String s) { }
                };
                if (!speed) {
                    c.yt = c.tg = c.ig = false;
                    real.testAll(one, l);
                }
                if (c.state == Config.OK) real.speedTest(one, l, 6);
                ui.post(new Runnable() {
                    public void run() {
                        refreshList();
                        saveCache();
                        toast(c.state == Config.OK
                                ? "✓ سالم · " + c.ms + " ms" + (c.speedKbps >= 0 ? " · ⬇ " + c.speedText() : "")
                                : "✗ رد شد: " + c.note);
                    }
                });
            }
        }).start();
    }

    // =====================================================================================
    // Opening configs in client apps
    boolean tryStart(Intent i) {
        try {
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(i);
            return true;
        } catch (ActivityNotFoundException e) {
            return false;
        } catch (SecurityException e) {
            return false;
        }
    }

    boolean launchApp(String pkg) {
        Intent i = new Intent(Intent.ACTION_MAIN);
        i.addCategory(Intent.CATEGORY_LAUNCHER);
        i.setPackage(pkg);
        return tryStart(i);
    }

    void copy(String s) {
        ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
        cm.setPrimaryClip(ClipData.newPlainText("config", s));
    }

    void notInstalled(final int client) {
        new AlertDialog.Builder(this)
                .setTitle(CLIENTS[client] + " نصب نیست")
                .setMessage("کانفیگ در کلیپ‌بورد کپی شد. می‌خواهید صفحه دانلود " + CLIENTS[client] + " باز شود؟")
                .setPositiveButton("دانلود", new DialogInterface.OnClickListener() {
                    public void onClick(DialogInterface d, int w) {
                        tryStart(new Intent(Intent.ACTION_VIEW, Uri.parse(DL[client])));
                    }
                })
                .setNegativeButton("بستن", null)
                .show();
    }

    void openIn(final int client, Config c) {
        copy(c.raw);
        String pkg = PKGS[client];
        if (client == 0) {
            Intent i = new Intent(Intent.ACTION_VIEW, Uri.parse("hiddify://import/" + c.raw));
            i.setPackage(pkg);
            if (tryStart(i)) { toast("در Hiddify باز شد؛ «افزودن» را بزنید و وصل شوید."); return; }
            if (tryStart(new Intent(Intent.ACTION_VIEW, Uri.parse("hiddify://import/" + c.raw)))) return;
        } else {
            Intent i = new Intent(Intent.ACTION_VIEW, Uri.parse(c.raw));
            i.setPackage(pkg);
            if (tryStart(i)) { toast("کانفیگ به " + CLIENTS[client] + " فرستاده شد."); return; }
        }
        if (launchApp(pkg)) {
            if (client == 2) toast("کانفیگ کپی شد ✓\nدر v2rayNG: دکمه + ← Import config from Clipboard، بعد وصل شوید.");
            else if (client == 1) toast("کانفیگ کپی شد ✓\nدر Happ: دکمه + ← وارد کردن از کلیپ‌بورد (Clipboard).");
            else toast("کانفیگ کپی شد ✓\nدر Hiddify: دکمه + ← افزودن از کلیپ‌بورد.");
            return;
        }
        notInstalled(client);
    }

    void chooseClient(final Config c) {
        new AlertDialog.Builder(this)
                .setTitle("باز کردن در…")
                .setItems(new String[]{CLIENTS[0], CLIENTS[1], CLIENTS[2]}, new DialogInterface.OnClickListener() {
                    public void onClick(DialogInterface d, int w) { openIn(w, c); }
                }).show();
    }

    void itemMenu(final Config c) {
        String head = c.name + "\n" + c.label() + " · " + c.host + ":" + c.port
                + (c.state == Config.OK ? "\nتأخیر واقعی " + c.ms + " ms" + (c.speedKbps >= 0 ? " · ⬇ " + c.speedText() : "") : "")
                + (c.state == Config.FAIL ? "\nرد شد: " + c.note : "");
        String[] items = {"باز کردن در Hiddify", "باز کردن در Happ", "باز کردن در v2rayNG",
                "کپی لینک کانفیگ", "اشتراک‌گذاری…", "تست واقعی دوباره", "تست سرعت دانلود"};
        new AlertDialog.Builder(this)
                .setTitle(head)
                .setItems(items, new DialogInterface.OnClickListener() {
                    public void onClick(DialogInterface d, int w) {
                        if (w <= 2) openIn(w, c);
                        else if (w == 3) { copy(c.raw); toast("کپی شد ✓"); }
                        else if (w == 4) {
                            Intent s = new Intent(Intent.ACTION_SEND);
                            s.setType("text/plain");
                            s.putExtra(Intent.EXTRA_TEXT, c.raw);
                            tryStart(Intent.createChooser(s, "اشتراک‌گذاری کانفیگ"));
                        } else retestOne(c, w == 6);
                    }
                }).show();
    }

    // =====================================================================================
    // Top 50 / Top 100 subscription export
    void subDialog(final int n) {
        final List<Config> ok = ranked();
        if (ok.isEmpty()) {
            toast("هنوز سرور سالمی پیدا نشده. اول «دریافت و تست» را بزنید.");
            return;
        }
        final int count = Math.min(n, ok.size());
        final SubServer srv = SubServer.get();
        final String path = n >= 100 ? "top100" : "top50";
        final String subUrl = srv.url(path);
        final String title = "ServerYab-Top" + n;
        String[] items = {
                "➕ افزودن به Hiddify به‌صورت ساب",
                "➕ افزودن به v2rayNG به‌صورت ساب",
                "➕ افزودن به Happ به‌صورت ساب",
                "📋 کپی محتوای ساب (Base64) برای Import from clipboard",
                "📋 کپی لینک‌ها خط به خط",
                "🔗 کپی آدرس ساب (" + subUrl + ")",
                "📤 اشتراک‌گذاری / ذخیره در فایل…"};
        new AlertDialog.Builder(this)
                .setTitle("ساب Top " + n + " — " + count + " سرور تأییدشده")
                .setItems(items, new DialogInterface.OnClickListener() {
                    public void onClick(DialogInterface d, int w) {
                        String plain = SubServer.body(n);
                        String b64 = Base64.encodeToString(plain.getBytes(java.nio.charset.Charset.forName("UTF-8")), Base64.NO_WRAP);
                        if (srv.port < 0 && w <= 2) w = 3;
                        switch (w) {
                            case 0: {
                                Intent i = new Intent(Intent.ACTION_VIEW, Uri.parse("hiddify://import/" + subUrl + "#" + title));
                                i.setPackage(PKGS[0]);
                                copy(b64);
                                if (!tryStart(i)) notInstalled(0);
                                else toast("در Hiddify «افزودن» را بزنید.\nاگر خطا داد: + ← افزودن از کلیپ‌بورد (محتوا کپی شده).");
                                break;
                            }
                            case 1: {
                                Intent i = new Intent(Intent.ACTION_VIEW, Uri.parse("v2rayng://install-config?url="
                                        + Uri.encode(subUrl) + "&name=" + Uri.encode(title)));
                                i.setPackage(PKGS[2]);
                                copy(b64);
                                if (!tryStart(i)) {
                                    if (launchApp(PKGS[2])) toast("محتوای ساب کپی شد ✓\nدر v2rayNG: + ← Import config from Clipboard");
                                    else notInstalled(2);
                                } else toast("در v2rayNG ساب اضافه شد؛ از منو «Update subscription» را بزنید.\nاگر نشد: + ← Import from Clipboard.");
                                break;
                            }
                            case 2: {
                                Intent i = new Intent(Intent.ACTION_VIEW, Uri.parse("happ://add/" + subUrl));
                                i.setPackage(PKGS[1]);
                                copy(b64);
                                if (!tryStart(i)) {
                                    if (launchApp(PKGS[1])) toast("محتوای ساب کپی شد ✓\nدر Happ: + ← از کلیپ‌بورد");
                                    else notInstalled(1);
                                }
                                break;
                            }
                            case 3:
                                copy(b64);
                                toast(count + " سرور به‌صورت ساب Base64 کپی شد ✓\nدر برنامه فیلترشکن: + ← Import from clipboard");
                                break;
                            case 4:
                                copy(plain);
                                toast(count + " لینک کپی شد ✓");
                                break;
                            case 5:
                                copy(subUrl);
                                toast("آدرس ساب کپی شد ✓\nتا وقتی سرور یاب باز است کار می‌کند.");
                                break;
                            default: {
                                Intent s = new Intent(Intent.ACTION_SEND);
                                s.setType("text/plain");
                                s.putExtra(Intent.EXTRA_SUBJECT, title);
                                s.putExtra(Intent.EXTRA_TEXT, plain);
                                tryStart(Intent.createChooser(s, "اشتراک‌گذاری " + title));
                            }
                        }
                    }
                })
                .setNegativeButton("بستن", null)
                .show();
    }

    // =====================================================================================
    // Log / diagnostics
    void installCrashLog() {
        L.setFile(new File(getFilesDir(), "log.txt"));
        final Thread.UncaughtExceptionHandler prev = Thread.getDefaultUncaughtExceptionHandler();
        Thread.setDefaultUncaughtExceptionHandler(new Thread.UncaughtExceptionHandler() {
            public void uncaughtException(Thread t, Throwable e) {
                java.io.StringWriter sw = new java.io.StringWriter();
                e.printStackTrace(new java.io.PrintWriter(sw));
                L.i("CRASH in thread " + t.getName() + ": " + sw);
                if (prev != null) prev.uncaughtException(t, e);
            }
        });
    }

    String deviceInfo() {
        return "Android " + Build.VERSION.RELEASE + " (SDK " + Build.VERSION.SDK_INT + ") · "
                + Build.MANUFACTURER + " " + Build.MODEL + " · ABI " + Build.SUPPORTED_ABIS[0]
                + " · network: " + netLabel();
    }

    String fullLog() {
        StringBuilder b = new StringBuilder();
        b.append("ServerYab 3.2 · ").append(deviceInfo()).append('\n');
        b.append("settings: rule=").append(prefs.getInt("strict3", 0)).append(" timeout=")
                .append(SITE_TO[Math.min(prefs.getInt("siteTo", 1), 2)]).append(" batch=").append(prefs.getInt("batch", 20))
                .append(" realMax=").append(prefs.getInt("realMax", 300)).append('\n');
        if (L.previous.length() > 0) {
            String p = L.previous;
            if (p.length() > 12000) p = p.substring(p.length() - 12000);
            b.append("==== previous run (tail) ====\n").append(p).append("\n==== this run ====\n");
        }
        b.append(L.dump(220000));
        return b.toString();
    }

    void logDialog() {
        final String content = fullLog();
        final TextView tv = new TextView(this);
        tv.setText(content.length() > 150000 ? content.substring(content.length() - 150000) : content);
        tv.setTextSize(10);
        tv.setTypeface(Typeface.MONOSPACE);
        tv.setTextColor(TXT);
        tv.setTextIsSelectable(true);
        tv.setTextDirection(View.TEXT_DIRECTION_LTR);
        tv.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
        tv.setPadding(dp(8), dp(8), dp(8), dp(8));
        final android.widget.ScrollView sv = new android.widget.ScrollView(this);
        sv.addView(tv);
        sv.post(new Runnable() {
            public void run() { sv.fullScroll(View.FOCUS_DOWN); }
        });
        new AlertDialog.Builder(this)
                .setTitle("لاگ (" + L.size() + " خط)")
                .setView(sv)
                .setPositiveButton("کپی همه", new DialogInterface.OnClickListener() {
                    public void onClick(DialogInterface d, int w) {
                        String c = content.length() > 90000 ? content.substring(content.length() - 90000) : content;
                        copy(c);
                        toast("لاگ کپی شد ✓ (" + c.length() + " کاراکتر)");
                    }
                })
                .setNeutralButton("خروجی فایل / ارسال", new DialogInterface.OnClickListener() {
                    public void onClick(DialogInterface d, int w) { exportLogMenu(content); }
                })
                .setNegativeButton("بستن", null)
                .show();
    }

    File writeLogFile(String content) throws Exception {
        File dir = new File(getFilesDir(), "export");
        dir.mkdirs();
        File[] old = dir.listFiles();
        if (old != null) for (File f : old) f.delete();
        String name = "ServerYab_log_" + new SimpleDateFormat("yyyy-MM-dd_HH-mm", Locale.US).format(new Date()) + ".txt";
        File f = new File(dir, name);
        FileOutputStream o = new FileOutputStream(f);
        o.write(content.getBytes("UTF-8"));
        o.close();
        return f;
    }

    void exportLogMenu(final String content) {
        String[] items = {"📎 ارسال به‌صورت فایل txt (تلگرام، ایمیل…)", "💾 ذخیره فایل txt در پوشه Download", "📝 ارسال به‌صورت متن"};
        new AlertDialog.Builder(this)
                .setTitle("خروجی لاگ")
                .setItems(items, new DialogInterface.OnClickListener() {
                    public void onClick(DialogInterface d, int w) {
                        try {
                            if (w == 0) {
                                File f = writeLogFile(content);
                                Uri u = LogProvider.uriFor(f);
                                Intent s = new Intent(Intent.ACTION_SEND);
                                s.setType("text/plain");
                                s.putExtra(Intent.EXTRA_STREAM, u);
                                s.putExtra(Intent.EXTRA_SUBJECT, f.getName());
                                s.setClipData(ClipData.newRawUri(f.getName(), u));
                                s.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                                Intent ch = Intent.createChooser(s, "ارسال فایل لاگ");
                                ch.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                                tryStart(ch);
                            } else if (w == 1) {
                                saveToDownloads(content);
                            } else {
                                Intent s = new Intent(Intent.ACTION_SEND);
                                s.setType("text/plain");
                                s.putExtra(Intent.EXTRA_SUBJECT, "ServerYab log");
                                s.putExtra(Intent.EXTRA_TEXT, content.length() > 200000 ? content.substring(content.length() - 200000) : content);
                                tryStart(Intent.createChooser(s, "ارسال لاگ"));
                            }
                        } catch (Exception e) {
                            toast("خطا در ساخت فایل: " + e.getMessage());
                        }
                    }
                }).show();
    }

    void saveToDownloads(String content) throws Exception {
        String name = "ServerYab_log_" + new SimpleDateFormat("yyyy-MM-dd_HH-mm", Locale.US).format(new Date()) + ".txt";
        byte[] data = content.getBytes("UTF-8");
        if (Build.VERSION.SDK_INT >= 29) {
            android.content.ContentValues v = new android.content.ContentValues();
            v.put("_display_name", name);
            v.put("mime_type", "text/plain");
            v.put("relative_path", "Download/");
            Uri u = getContentResolver().insert(Uri.parse("content://media/external/downloads"), v);
            if (u == null) throw new Exception("MediaStore");
            java.io.OutputStream o = getContentResolver().openOutputStream(u);
            o.write(data);
            o.close();
            toast("ذخیره شد ✓\nپوشه Download / " + name);
        } else {
            File dir = getExternalFilesDir(null);
            File f = new File(dir, name);
            FileOutputStream o = new FileOutputStream(f);
            o.write(data);
            o.close();
            toast("ذخیره شد ✓\n" + f.getAbsolutePath());
        }
    }

    void diagnose() {
        if (testing) { toast("صبر کنید تست فعلی تمام شود."); return; }
        setBusy(true);
        progress.setIndeterminate(true);
        statusView.setText("عیب‌یابی… (حدود ۱ دقیقه)");
        final int gen = ++generation;
        real.timeoutMs = SITE_TO[Math.min(prefs.getInt("siteTo", 1), SITE_TO.length - 1)];
        real.strict = prefs.getInt("strict3", RealTester.STRICT_TG);
        new Thread(new Runnable() {
            public void run() {
                L.i("==== DIAGNOSE ==== " + deviceInfo());
                boolean core = RealTester.init(MainActivity.this);
                realReady = core;
                boolean self = core && real.selfTest();
                // test a few servers from the list with full detail
                List<Config> sample = new ArrayList<Config>();
                synchronized (all) {
                    for (Config c : all) {
                        if (sample.size() >= 6) break;
                        Config x = Parser.parse(c.raw);
                        if (x != null) sample.add(x);
                    }
                }
                if (core && !sample.isEmpty()) {
                    L.i("---- detailed test of " + sample.size() + " servers from the list ----");
                    for (Config x : sample) {
                        x.preMs = prober.tcpOnce(x);
                        L.i("pre-check " + L.cut(x.name, 30) + " " + x.host + ":" + x.port + " -> " + x.preMs + "ms");
                    }
                    real.testAll(sample, new RealTester.Listener() {
                        public boolean cancelled() { return false; }
                        public void onResult(Config c) { }
                    });
                }
                final boolean fc = core, fs = self;
                ui.post(new Runnable() {
                    public void run() {
                        if (gen == generation) setBusy(false);
                        statusView.setText(!fc ? "✗ هسته Xray روی این گوشی اجرا نشد. لاگ را بفرستید."
                                : fs ? "✓ خود برنامه سالم است (Xray و پروکسی داخلی کار می‌کنند). جزئیات سرورها در لاگ."
                                : "✗ مسیر تست داخل برنامه روی این گوشی کار نمی‌کند. لاگ را بفرستید.");
                        logDialog();
                    }
                });
            }
        }).start();
    }

    void testClipboard() {
        if (testing) { toast("صبر کنید تست فعلی تمام شود."); return; }
        String text = "";
        try {
            ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
            if (cm.hasPrimaryClip()) {
                CharSequence t = cm.getPrimaryClip().getItemAt(0).coerceToText(this);
                if (t != null) text = t.toString();
            }
        } catch (Exception ignored) { }
        final List<Config> list = new ArrayList<Config>();
        for (String l : Parser.extractLinks(text)) {
            Config c = Parser.parse(l);
            if (c != null && list.size() < 50) list.add(c);
        }
        if (list.isEmpty()) {
            toast("در کلیپ‌بورد کانفیگی (vless:// یا vmess:// …) پیدا نشد.\nیک کانفیگ را که می‌دانید کار می‌کند کپی کنید و دوباره بزنید.");
            return;
        }
        setBusy(true);
        progress.setIndeterminate(true);
        statusView.setText("تست " + list.size() + " کانفیگ کپی‌شده با جزئیات کامل…");
        final int gen = ++generation;
        real.timeoutMs = SITE_TO[Math.min(prefs.getInt("siteTo", 1), SITE_TO.length - 1)];
        real.strict = prefs.getInt("strict3", RealTester.STRICT_TG);
        new Thread(new Runnable() {
            public void run() {
                L.i("==== TEST FROM CLIPBOARD: " + list.size() + " configs ==== " + deviceInfo());
                boolean core = RealTester.init(MainActivity.this);
                realReady = core;
                for (Config c : list) {
                    c.preMs = prober.tcpOnce(c);
                    L.i("pre-check " + L.cut(c.name, 30) + " " + c.host + ":" + c.port + " -> " + c.preMs + "ms");
                }
                if (core) real.testAll(list, new RealTester.Listener() {
                    public boolean cancelled() { return false; }
                    public void onResult(Config c) { }
                });
                int ok = 0;
                for (Config c : list) if (c.state == Config.OK) ok++;
                final int fok = ok;
                ui.post(new Runnable() {
                    public void run() {
                        if (gen == generation) setBusy(false);
                        synchronized (all) {
                            Set<String> keys = new HashSet<String>();
                            for (Config c : all) keys.add(c.key());
                            for (Config c : list) if (c.state == Config.OK && !keys.contains(c.key())) all.add(c);
                        }
                        refreshList();
                        statusView.setText("کانفیگ‌های کپی‌شده: " + fok + " از " + list.size() + " سالم بودند.");
                        logDialog();
                    }
                });
            }
        }).start();
    }

    // =====================================================================================
    // Sources & settings
    List<Sources.Src> loadSources() {
        String s = prefs.getString("sources", null);
        List<Sources.Src> l = s == null ? null : Sources.deserialize(s);
        if (l == null || l.isEmpty()) l = Sources.defaults();
        if (prefs.getInt("srcver", 0) < 5) {
            // v4: SiNAVM's repo was removed (HTTP 404) -> drop dead links, add the new default sources
            List<Sources.Src> out = new ArrayList<Sources.Src>();
            Set<String> urls = new HashSet<String>();
            for (Sources.Src x : l) {
                if (x.url.contains("githubusercontent.com/sinavm/SVM/")) continue;
                out.add(x);
                urls.add(x.url);
            }
            int pos = 0;
            for (Sources.Src x : Sources.defaults()) {
                if (urls.contains(x.url)) continue;
                if (x.url.contains("mohammadrezasmz2/free-v2ray")) out.add(pos++, x); else out.add(x);
            }
            l = out;
            prefs.edit().putString("sources", Sources.serialize(l)).putInt("srcver", 5).apply();
        }
        return l;
    }

    void saveSources(List<Sources.Src> l) {
        prefs.edit().putString("sources", Sources.serialize(l)).apply();
    }

    void sourcesDialog() {
        final List<Sources.Src> l = loadSources();
        String[] names = new String[l.size()];
        final boolean[] on = new boolean[l.size()];
        for (int i = 0; i < l.size(); i++) {
            names[i] = l.get(i).name;
            on[i] = l.get(i).on;
        }
        new AlertDialog.Builder(this)
                .setTitle("منابع کانفیگ")
                .setMultiChoiceItems(names, on, new DialogInterface.OnMultiChoiceClickListener() {
                    public void onClick(DialogInterface d, int w, boolean c) { on[w] = c; }
                })
                .setPositiveButton("ذخیره", new DialogInterface.OnClickListener() {
                    public void onClick(DialogInterface d, int w) {
                        for (int i = 0; i < l.size(); i++) l.get(i).on = on[i];
                        saveSources(l);
                        toast("ذخیره شد. «دریافت و تست» را بزنید.");
                    }
                })
                .setNeutralButton("+ افزودن / حذف", new DialogInterface.OnClickListener() {
                    public void onClick(DialogInterface d, int w) {
                        for (int i = 0; i < l.size(); i++) l.get(i).on = on[i];
                        saveSources(l);
                        addSourceDialog();
                    }
                })
                .setNegativeButton("بستن", null)
                .show();
    }

    void addSourceDialog() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(20), dp(10), dp(20), 0);
        final EditText name = new EditText(this);
        name.setHint("نام (اختیاری)");
        final EditText url = new EditText(this);
        url.setHint("لینک سابسکریپشن (https://…)");
        url.setTextDirection(View.TEXT_DIRECTION_LTR);
        try {
            ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
            if (cm.hasPrimaryClip()) {
                CharSequence t = cm.getPrimaryClip().getItemAt(0).getText();
                if (t != null && t.toString().trim().startsWith("http")) url.setText(t.toString().trim());
            }
        } catch (Exception ignored) { }
        box.addView(name);
        box.addView(url);
        final List<Sources.Src> l = loadSources();
        new AlertDialog.Builder(this)
                .setTitle("افزودن منبع")
                .setMessage("لینک ساب (متنی یا base64) یا صفحه عمومی کانال تلگرام مثل https://t.me/s/NAME")
                .setView(box)
                .setPositiveButton("افزودن", new DialogInterface.OnClickListener() {
                    public void onClick(DialogInterface d, int w) {
                        String u = url.getText().toString().trim();
                        if (!u.startsWith("http")) { toast("لینک باید با http شروع شود."); return; }
                        String n = name.getText().toString().trim();
                        if (n.isEmpty()) n = Uri.parse(u).getHost() + " · " + Uri.parse(u).getLastPathSegment();
                        l.add(0, new Sources.Src(true, n, u));
                        saveSources(l);
                        toast("اضافه شد ✓");
                    }
                })
                .setNeutralButton("حذف یک منبع", new DialogInterface.OnClickListener() {
                    public void onClick(DialogInterface d, int w) { deleteSourceDialog(); }
                })
                .setNegativeButton("لغو", null)
                .show();
    }

    void deleteSourceDialog() {
        final List<Sources.Src> l = loadSources();
        String[] names = new String[l.size() + 1];
        for (int i = 0; i < l.size(); i++) names[i] = "✕  " + l.get(i).name;
        names[l.size()] = "↺  بازگردانی منابع پیش‌فرض";
        new AlertDialog.Builder(this)
                .setTitle("حذف منبع")
                .setItems(names, new DialogInterface.OnClickListener() {
                    public void onClick(DialogInterface d, int w) {
                        if (w == l.size()) {
                            saveSources(Sources.defaults());
                            toast("منابع پیش‌فرض برگشت.");
                        } else {
                            l.remove(w);
                            saveSources(l);
                            toast("حذف شد.");
                        }
                    }
                })
                .setNegativeButton("لغو", null).show();
    }

    void settingsDialog() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(20), dp(10), dp(20), 0);
        box.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);

        box.addView(text("شرط قبولی سرور:", 14, TXT));
        final Spinner strictSp = new Spinner(this);
        strictSp.setAdapter(spinAdapter(new String[]{
                "سایت تلگرام باز شود (پیش‌فرض)",
                "تلگرام + یوتیوب",
                "تلگرام + یوتیوب + اینستاگرام"}));
        strictSp.setSelection(prefs.getInt("strict3", 0));
        box.addView(strictSp);

        box.addView(text("تعداد سرور برای تست واقعی:", 14, TXT));
        final Spinner realSp = new Spinner(this);
        String[] rl = new String[REAL_OPTS.length];
        int curR = prefs.getInt("realMax", 300), selR = 2;
        for (int i = 0; i < REAL_OPTS.length; i++) {
            rl[i] = REAL_OPTS[i] + " سرور";
            if (REAL_OPTS[i] == curR) selR = i;
        }
        realSp.setAdapter(spinAdapter(rl));
        realSp.setSelection(selR);
        box.addView(realSp);

        box.addView(text("حداکثر کانفیگ دریافتی:", 14, TXT));
        final Spinner maxSp = new Spinner(this);
        String[] maxL = new String[MAX_OPTS.length];
        int cur = prefs.getInt("max", 1500), sel = 2;
        for (int i = 0; i < MAX_OPTS.length; i++) {
            maxL[i] = String.valueOf(MAX_OPTS[i]);
            if (MAX_OPTS[i] == cur) sel = i;
        }
        maxSp.setAdapter(spinAdapter(maxL));
        maxSp.setSelection(sel);
        box.addView(maxSp);

        box.addView(text("مهلت باز شدن هر سایت:", 14, TXT));
        final Spinner toSp = new Spinner(this);
        toSp.setAdapter(spinAdapter(new String[]{"۷ ثانیه", "۱۰ ثانیه", "۱۵ ثانیه (اینترنت ضعیف)"}));
        toSp.setSelection(Math.min(prefs.getInt("siteTo", 1), 2));
        box.addView(toSp);

        box.addView(text("تعداد سرور همزمان در هر دور تست:", 14, TXT));
        final Spinner batchSp = new Spinner(this);
        batchSp.setAdapter(spinAdapter(new String[]{"۱۰ (اینترنت ضعیف)", "۲۰", "۴۰ (سریع‌تر)"}));
        int bcur = prefs.getInt("batch", 20);
        batchSp.setSelection(bcur == 10 ? 0 : bcur == 40 ? 2 : 1);
        box.addView(batchSp);

        final CheckBox speed = new CheckBox(this);
        speed.setText("تست سرعت دانلود " + SPEED_TOP + " سرور برتر");
        speed.setChecked(prefs.getBoolean("speed", true));
        box.addView(speed);

        final CheckBox auto = new CheckBox(this);
        auto.setText("وقتی شبکه عوض شد (وای‌فای ↔ دیتا) خودکار دوباره تست کن");
        auto.setChecked(prefs.getBoolean("auto", true));
        box.addView(auto);

        android.widget.ScrollView sv = new android.widget.ScrollView(this);
        sv.addView(box);
        new AlertDialog.Builder(this)
                .setTitle("تنظیمات")
                .setView(sv)
                .setPositiveButton("ذخیره", new DialogInterface.OnClickListener() {
                    public void onClick(DialogInterface d, int w) {
                        prefs.edit()
                                .putInt("strict3", strictSp.getSelectedItemPosition())
                                .putInt("batch", BATCH_OPTS[batchSp.getSelectedItemPosition()])
                                .putInt("realMax", REAL_OPTS[realSp.getSelectedItemPosition()])
                                .putInt("max", MAX_OPTS[maxSp.getSelectedItemPosition()])
                                .putInt("siteTo", toSp.getSelectedItemPosition())
                                .putBoolean("speed", speed.isChecked())
                                .putBoolean("auto", auto.isChecked())
                                .apply();
                    }
                })
                .setNegativeButton("لغو", null).show();
    }

    // =====================================================================================
    // Network awareness
    String netLabel() {
        try {
            ConnectivityManager cm = (ConnectivityManager) getSystemService(Context.CONNECTIVITY_SERVICE);
            NetworkInfo ni = cm.getActiveNetworkInfo();
            if (ni == null || !ni.isConnected()) return "بدون اینترنت";
            boolean vpn = ni.getType() == ConnectivityManager.TYPE_VPN;
            boolean wifi = ni.getType() == ConnectivityManager.TYPE_WIFI;
            boolean cell = ni.getType() == ConnectivityManager.TYPE_MOBILE;
            if (Build.VERSION.SDK_INT >= 23) {
                Network n = cm.getActiveNetwork();
                NetworkCapabilities nc = n == null ? null : cm.getNetworkCapabilities(n);
                if (nc != null) {
                    vpn |= nc.hasTransport(NetworkCapabilities.TRANSPORT_VPN);
                    wifi |= nc.hasTransport(NetworkCapabilities.TRANSPORT_WIFI);
                    cell |= nc.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR);
                }
            }
            String base;
            if (wifi) base = "Wi-Fi";
            else if (cell) {
                String op = "";
                try {
                    TelephonyManager tm = (TelephonyManager) getSystemService(Context.TELEPHONY_SERVICE);
                    op = tm.getNetworkOperatorName();
                } catch (Exception ignored) { }
                base = "دیتا" + (op == null || op.isEmpty() ? "" : " " + op);
            } else base = ni.getTypeName();
            return vpn ? "⚠ VPN روشن · " + base : base;
        } catch (Exception e) {
            return "شبکه نامشخص";
        }
    }

    final Runnable netChanged = new Runnable() {
        public void run() {
            String n = netLabel();
            netView.setText(n);
            if (n.equals(lastNet)) return;
            lastNet = n;
            if (n.startsWith("⚠")) {
                toast("VPN روشن است؛ نتیجه تست از مسیر VPN است. برای نتیجه درست، VPN را خاموش کنید.");
                return;
            }
            boolean hasList;
            synchronized (all) { hasList = !all.isEmpty(); }
            if (prefs.getBoolean("auto", true) && hasList && !testing && !n.equals("بدون اینترنت")) {
                toast("شبکه عوض شد (" + n + ") — تست دوباره…");
                retestAll("شبکه عوض شد");
            } else if (hasList && !testing) {
                statusView.setText("شبکه عوض شد (" + n + "). برای نتیجه درست «تست مجدد» را بزنید.");
            }
        }
    };

    void watchNetwork() {
        try {
            ConnectivityManager cm = (ConnectivityManager) getSystemService(Context.CONNECTIVITY_SERVICE);
            NetworkRequest req = new NetworkRequest.Builder().build();
            cm.registerNetworkCallback(req, new ConnectivityManager.NetworkCallback() {
                void ping() {
                    ui.removeCallbacks(netChanged);
                    ui.postDelayed(netChanged, 3000);
                }
                @Override public void onAvailable(Network n) { ping(); }
                @Override public void onLost(Network n) { ping(); }
                @Override public void onCapabilitiesChanged(Network n, NetworkCapabilities c) { ping(); }
            });
        } catch (Exception ignored) { }
    }

    // =====================================================================================
    // Cache of last results
    static String clean(String s) { return s == null ? "" : s.replace('\t', ' ').replace('\n', ' '); }

    void saveCache() {
        try {
            StringBuilder b = new StringBuilder();
            b.append("#2\t").append(clean(testedNet)).append('\t').append(testedAt).append('\n');
            synchronized (all) {
                for (Config c : all) {
                    b.append(c.state).append('\t').append(c.ms).append('\t').append(c.yt ? 1 : 0).append(c.tg ? 1 : 0).append(c.ig ? 1 : 0)
                            .append('\t').append(c.speedKbps).append('\t').append(clean(c.note)).append('\t').append(c.raw).append('\n');
                }
            }
            FileOutputStream o = new FileOutputStream(new File(getFilesDir(), "results2.tsv"));
            o.write(b.toString().getBytes("UTF-8"));
            o.close();
        } catch (Exception ignored) { }
    }

    void loadCache() {
        try {
            File f = new File(getFilesDir(), "results2.tsv");
            if (!f.exists()) return;
            FileInputStream in = new FileInputStream(f);
            byte[] data = new byte[(int) f.length()];
            int off = 0, n;
            while (off < data.length && (n = in.read(data, off, data.length - off)) > 0) off += n;
            in.close();
            for (String line : new String(data, "UTF-8").split("\n")) {
                String[] p = line.split("\t", 6);
                if (p.length >= 3 && p[0].equals("#2")) {
                    testedNet = p[1];
                    testedAt = Long.parseLong(p[2]);
                    continue;
                }
                if (p.length < 6) continue;
                Config c = Parser.parse(p[5]);
                if (c == null) continue;
                c.state = Integer.parseInt(p[0]);
                if (c.state != Config.OK && c.state != Config.FAIL) c.state = Config.FAIL;
                c.ms = Integer.parseInt(p[1]);
                c.yt = p[2].length() > 0 && p[2].charAt(0) == '1';
                c.tg = p[2].length() > 1 && p[2].charAt(1) == '1';
                c.ig = p[2].length() > 2 && p[2].charAt(2) == '1';
                c.speedKbps = Integer.parseInt(p[3]);
                c.note = p[4];
                all.add(c);
            }
        } catch (Exception ignored) { }
    }

    static String timeStr(long t) {
        if (t <= 0) return "-";
        return new SimpleDateFormat("HH:mm  yyyy/MM/dd", Locale.US).format(new Date(t));
    }
}

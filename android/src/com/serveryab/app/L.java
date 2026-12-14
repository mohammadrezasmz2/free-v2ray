package com.serveryab.app;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.OutputStreamWriter;
import java.io.Writer;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.Locale;

/** In-app log (shown in the "لاگ" screen, can be copied / shared). Also written to a file so it survives crashes. */
public class L {
    private static final ArrayList<String> lines = new ArrayList<String>();
    private static final int MAX = 8000;
    private static final SimpleDateFormat F = new SimpleDateFormat("HH:mm:ss", Locale.US);
    private static Writer w;
    public static String previous = "";

    /** Keeps the tail of the previous session's log, then starts a new log file. */
    public static synchronized void setFile(File f) {
        try {
            if (f.exists() && f.length() > 0) {
                long len = f.length();
                FileInputStream in = new FileInputStream(f);
                long skip = Math.max(0, len - 40000);
                in.skip(skip);
                byte[] b = new byte[(int) (len - skip)];
                int off = 0, n;
                while (off < b.length && (n = in.read(b, off, b.length - off)) > 0) off += n;
                in.close();
                previous = new String(b, 0, off, "UTF-8");
            }
            w = new OutputStreamWriter(new FileOutputStream(f, false), "UTF-8");
        } catch (Exception ignored) { }
    }

    public static synchronized void i(String s) {
        String line = F.format(new Date()) + "  " + s;
        lines.add(line);
        if (lines.size() > MAX) lines.subList(0, 2000).clear();
        if (w != null) {
            try {
                w.write(line);
                w.write('\n');
                w.flush();
            } catch (Exception ignored) { }
        }
    }

    public static synchronized void clear() { lines.clear(); previous = ""; }

    public static synchronized int size() { return lines.size(); }

    /** Most recent lines, at most maxChars characters. */
    public static synchronized String dump(int maxChars) {
        StringBuilder b = new StringBuilder();
        int i = lines.size() - 1, total = 0;
        for (; i >= 0; i--) {
            total += lines.get(i).length() + 1;
            if (total > maxChars) break;
        }
        for (int k = Math.max(0, i + 1); k < lines.size(); k++) b.append(lines.get(k)).append('\n');
        return b.toString();
    }

    public static String cut(String s, int n) {
        if (s == null) return "null";
        s = s.replace('\n', ' ');
        return s.length() <= n ? s : s.substring(0, n) + "…";
    }
}

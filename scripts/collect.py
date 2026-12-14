#!/usr/bin/env python3
"""Collect free V2Ray/Xray configs from the sources in sources.txt.

Writes work/candidates.txt (one link per line, deduplicated, shuffled, capped)
and work/sources_report.json (how many links each source gave).
"""
import base64
import html
import json
import os
import random
import re
import sys
import urllib.request
from concurrent.futures import ThreadPoolExecutor
from urllib.parse import urlsplit, unquote

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
WORK = os.path.join(ROOT, "work")

MAX_PER_SOURCE = int(os.environ.get("MAX_PER_SOURCE", "1500"))
MAX_TOTAL = int(os.environ.get("MAX_TOTAL", "5000"))
TG_PAGES = int(os.environ.get("TG_PAGES", "3"))
UA = "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 Chrome/124 Mobile Safari/537.36"

PROTOS = ("vless", "vmess", "trojan", "ss", "hysteria2", "hy2", "tuic")
LINK_RE = re.compile(r"(?:%s)://[^\s<>\"'`]+" % "|".join(PROTOS), re.I)
B64_RE = re.compile(r"^[A-Za-z0-9+/=_\-\s]+$")


def fetch(url, timeout=40):
    req = urllib.request.Request(url, headers={"User-Agent": UA})
    with urllib.request.urlopen(req, timeout=timeout) as r:
        return r.read(64 * 1024 * 1024).decode("utf-8", "replace")


def b64decode(s):
    s = re.sub(r"\s+", "", s)
    s += "=" * (-len(s) % 4)
    try:
        return base64.urlsafe_b64decode(s.replace("+", "-").replace("/", "_")).decode("utf-8", "replace")
    except Exception:
        return ""


def extract(text):
    text = html.unescape(text)
    if "://" not in text[:4000] and B64_RE.match(text.strip()[:4000] or "x"):
        decoded = b64decode(text)
        if "://" in decoded:
            text = decoded
    out = []
    for m in LINK_RE.finditer(text):
        link = m.group(0).strip().rstrip(".,;)]}")
        link = html.unescape(link)
        out.append(link)
    return out


def from_telegram(channel):
    links, before = [], None
    for _ in range(TG_PAGES):
        url = f"https://t.me/s/{channel}" + (f"?before={before}" if before else "")
        page = fetch(url)
        # config text lives inside <code> / message text; strip tags first
        text = re.sub(r"<br\s*/?>", "\n", page)
        text = re.sub(r"<[^>]+>", " ", text)
        links += extract(text)
        ids = [int(x) for x in re.findall(r'data-post="[^/]+/(\d+)"', page)]
        if not ids:
            break
        before = min(ids)
    return links


def key_of(link):
    """Loose identity so the same server isn't tested twice."""
    proto = link.split("://", 1)[0].lower()
    body = link.split("#", 1)[0]
    if proto == "vmess":
        raw = b64decode(body[8:])
        try:
            j = json.loads(raw)
            return ("vmess", str(j.get("add")), str(j.get("port")), str(j.get("id")),
                    str(j.get("net")), str(j.get("path")), str(j.get("sni") or j.get("host")))
        except Exception:
            return ("vmess", body)
    try:
        u = urlsplit(body)
        return (proto, u.hostname, u.port, unquote(u.username or ""), u.query)
    except Exception:
        return (proto, body)


def valid(link):
    if len(link) > 3000:
        return False
    proto = link.split("://", 1)[0].lower()
    if proto == "vmess":
        return bool(b64decode(link.split("#", 1)[0][8:]).strip().startswith("{"))
    try:
        u = urlsplit(link.split("#", 1)[0])
        return bool(u.hostname) and (u.port or 0) > 0
    except Exception:
        return False


def load_sources():
    path = os.path.join(ROOT, "sources.txt")
    with open(path, encoding="utf-8") as f:
        return [l.strip() for l in f if l.strip() and not l.strip().startswith("#")]


def grab(src):
    try:
        links = from_telegram(src[3:]) if src.startswith("tg:") else extract(fetch(src))
        links = [l for l in links if valid(l)]
        random.shuffle(links)
        return src, links[:MAX_PER_SOURCE], None
    except Exception as e:  # one bad source must not stop the run
        return src, [], str(e)[:200]


def main():
    os.makedirs(WORK, exist_ok=True)
    sources = load_sources()
    with ThreadPoolExecutor(8) as ex:
        results = list(ex.map(grab, sources))

    seen, out, report = set(), [], []
    for src, links, err in results:
        added = 0
        for l in links:
            k = key_of(l)
            if k in seen:
                continue
            seen.add(k)
            out.append(l)
            added += 1
        report.append({"source": src, "found": len(links), "new": added, "error": err})
        print(f"{'ERR ' if err else 'ok  '}{src}: {len(links)} found, {added} new" + (f" ({err})" if err else ""))

    random.shuffle(out)
    out = out[:MAX_TOTAL]
    with open(os.path.join(WORK, "candidates.txt"), "w", encoding="utf-8") as f:
        f.write("\n".join(out) + "\n")
    with open(os.path.join(WORK, "sources_report.json"), "w", encoding="utf-8") as f:
        json.dump(report, f, ensure_ascii=False, indent=1)
    print(f"total candidates: {len(out)}")
    if not out:
        sys.exit("no configs collected")


if __name__ == "__main__":
    main()

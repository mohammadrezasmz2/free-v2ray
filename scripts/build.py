#!/usr/bin/env python3
"""Turn xray-knife test results into subscriptions, the web page data and the README.

  python scripts/build.py pick    -> work/top.txt  (best by delay, for the speed test)
  python scripts/build.py build   -> sub/*, docs/data.json, README.md
"""
import base64
import json
import os
import re
import sys
from datetime import datetime, timezone, timedelta
from urllib.parse import quote

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
WORK = os.path.join(ROOT, "work")
SUB = os.path.join(ROOT, "sub")
DOCS = os.path.join(ROOT, "docs")

TOP_SPEED = int(os.environ.get("TOP_SPEED", "80"))     # how many go to the speed test
FAST_COUNT = int(os.environ.get("FAST_COUNT", "50"))   # size of the "fast" subscription
ALL_COUNT = int(os.environ.get("ALL_COUNT", "300"))    # size of the "all working" subscription
REPO = os.environ.get("GITHUB_REPOSITORY", "OWNER/REPO")
BRANCH = os.environ.get("GITHUB_REF_NAME", "main")
TEHRAN = timezone(timedelta(hours=3, minutes=30))


def load(path):
    if not os.path.exists(path) or os.path.getsize(path) == 0:
        return []
    with open(path, encoding="utf-8") as f:
        data = json.load(f)
    if isinstance(data, dict):
        data = data.get("results") or data.get("data") or []
    return data or []


def passed(results):
    return [r for r in results if r.get("status") == "passed" and r.get("link") and (r.get("delay") or 0) > 0]


def pick():
    res = sorted(passed(load(os.path.join(WORK, "results.json"))), key=lambda r: r["delay"])
    top = [r["link"] for r in res[:TOP_SPEED]]
    with open(os.path.join(WORK, "top.txt"), "w", encoding="utf-8") as f:
        f.write("\n".join(top) + "\n")
    print(f"passed latency test: {len(res)}, sent to speed test: {len(top)}")


def flag(cc):
    cc = (cc or "").upper()
    if len(cc) != 2 or not cc.isalpha() or cc in ("XX", "T1"):
        return "🏳️"
    return "".join(chr(0x1F1E6 + ord(c) - 65) for c in cc)


def b64d(s):
    s += "=" * (-len(s) % 4)
    return base64.b64decode(s.replace("-", "+").replace("_", "/")).decode("utf-8", "replace")


def rename(link, name):
    proto = link.split("://", 1)[0].lower()
    if proto == "vmess":
        try:
            body = link.split("#", 1)[0][8:]
            j = json.loads(b64d(body))
            j["ps"] = name
            return "vmess://" + base64.b64encode(json.dumps(j, ensure_ascii=False).encode()).decode()
        except Exception:
            return link
    return link.split("#", 1)[0] + "#" + quote(name, safe="")


def proto_label(link, tls):
    p = link.split("://", 1)[0].lower()
    p = {"hy2": "hysteria2", "ss": "shadowsocks"}.get(p, p)
    if tls == "reality":
        return f"{p}·reality"
    return p


def write_sub(basename, links, title):
    os.makedirs(SUB, exist_ok=True)
    head = (f"#profile-title: base64:{base64.b64encode(title.encode()).decode()}\n"
            "#profile-update-interval: 3\n")
    with open(os.path.join(SUB, basename + ".txt"), "w", encoding="utf-8") as f:
        f.write(head + "\n".join(links) + "\n")
    with open(os.path.join(SUB, basename + "_b64.txt"), "w", encoding="utf-8") as f:
        f.write(base64.b64encode(("\n".join(links) + "\n").encode()).decode())


def build():
    results = passed(load(os.path.join(WORK, "results.json")))
    speed = {r["link"]: r for r in load(os.path.join(WORK, "speed.json")) if r.get("link")}

    rows = []
    for r in results:
        s = speed.get(r["link"], {})
        ok_speed = s.get("status") == "passed"
        rows.append({
            "link": r["link"],
            "cc": (s.get("location") or r.get("location") or "").upper(),
            "tls": r.get("tls") or "",
            "delay": int((s.get("delay") if ok_speed and s.get("delay") else r["delay"])),
            "down": round(float(s.get("download") or 0), 1) if ok_speed else 0.0,
            "up": round(float(s.get("upload") or 0), 1) if ok_speed else 0.0,
            "speed_tested": r["link"] in speed,
        })

    # speed-tested first, scored by download speed with a penalty for high ping;
    # configs without a speed result follow, by delay
    rows.sort(key=lambda x: (-(x["down"] > 0), -x["down"] / (1 + x["delay"] / 1000), x["delay"]))
    by_delay = sorted(rows, key=lambda x: x["delay"])

    stamp = datetime.now(TEHRAN)
    for i, x in enumerate(rows, 1):
        x["rank"] = i
        sp = f" | {x['down']:g}Mbps" if x["down"] else ""
        x["name"] = f"{flag(x['cc'])} {x['cc'] or '??'} | {x['delay']}ms{sp} | #{i}"
        x["named_link"] = rename(x["link"], x["name"])
        x["proto"] = proto_label(x["link"], x["tls"])

    fast = [x["named_link"] for x in rows[:FAST_COUNT]]
    allw = [x["named_link"] for x in by_delay[:ALL_COUNT]]
    if not fast:
        sys.exit("no working configs this run — keeping the previous files")
    write_sub("fast", fast, "Free V2Ray ⚡ Fast")
    write_sub("all", allw, "Free V2Ray ✅ All working")

    raw = f"https://raw.githubusercontent.com/{REPO}/{BRANCH}/sub"
    cdn = f"https://cdn.jsdelivr.net/gh/{REPO}@{BRANCH}/sub"
    owner, name = (REPO.split("/") + [""])[:2]
    data = {
        "updated": stamp.strftime("%Y-%m-%d %H:%M"),
        "repo": REPO,
        "page": f"https://{owner.lower()}.github.io/{name}/",
        "subs": {
            "fast": {"raw": f"{raw}/fast.txt", "raw_b64": f"{raw}/fast_b64.txt",
                     "cdn": f"{cdn}/fast.txt", "cdn_b64": f"{cdn}/fast_b64.txt", "count": len(fast)},
            "all": {"raw": f"{raw}/all.txt", "raw_b64": f"{raw}/all_b64.txt",
                    "cdn": f"{cdn}/all.txt", "cdn_b64": f"{cdn}/all_b64.txt", "count": len(allw)},
        },
        "stats": {"tested": len(load(os.path.join(WORK, "results.json"))), "working": len(rows),
                  "speed_tested": len(speed)},
        "configs": [{k: x[k] for k in ("rank", "name", "proto", "cc", "delay", "down", "up", "named_link")}
                    for x in rows[:FAST_COUNT * 2]],
    }
    os.makedirs(DOCS, exist_ok=True)
    with open(os.path.join(DOCS, "data.json"), "w", encoding="utf-8") as f:
        json.dump(data, f, ensure_ascii=False, indent=1)
    write_readme(data)
    print(f"working: {len(rows)}, fast sub: {len(fast)}, all sub: {len(allw)}")


def write_readme(d):
    tpl_path = os.path.join(ROOT, "scripts", "README.template.md")
    with open(tpl_path, encoding="utf-8") as f:
        tpl = f.read()
    lines = ["| # | کشور | پروتکل | پینگ (ms) | دانلود (Mbps) | آپلود (Mbps) |",
             "|---|---|---|---|---|---|"]
    for c in d["configs"][:20]:
        lines.append(f"| {c['rank']} | {flag(c['cc'])} {c['cc'] or '??'} | {c['proto']} | {c['delay']} | "
                     f"{c['down'] or '—'} | {c['up'] or '—'} |")
    out = (tpl.replace("{{PAGE}}", d["page"])
              .replace("{{UPDATED}}", d["updated"])
              .replace("{{FAST_RAW}}", d["subs"]["fast"]["raw"])
              .replace("{{FAST_CDN}}", d["subs"]["fast"]["cdn"])
              .replace("{{FAST_B64}}", d["subs"]["fast"]["raw_b64"])
              .replace("{{ALL_RAW}}", d["subs"]["all"]["raw"])
              .replace("{{ALL_CDN}}", d["subs"]["all"]["cdn"])
              .replace("{{TESTED}}", str(d["stats"]["tested"]))
              .replace("{{WORKING}}", str(d["stats"]["working"]))
              .replace("{{TABLE}}", "\n".join(lines)))
    with open(os.path.join(ROOT, "README.md"), "w", encoding="utf-8") as f:
        f.write(out)


if __name__ == "__main__":
    {"pick": pick, "build": build}[sys.argv[1] if len(sys.argv) > 1 else "build"]()

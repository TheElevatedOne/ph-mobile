#!/usr/bin/env python3
"""HAR analyser for the site-map. Stdlib only. Run with: python3 -I tools/har_analyze.py captures/*.har

Modes (first argument): none = summary per HAR, --pages, --list, --show=REGEX (one or more entries in full), and
--endpoints: one table over all given HARs of the site's own pages and calls (method, path with names and ids replaced,
query keys, status codes, HARs), to compare with the "Coverage" section of docs/site-map.md.

Never prints cookie/token values: header values for sensitive names are replaced by <redacted>,
and query/form values for sensitive keys are masked.
"""
import json, mmap, os, re, sys, urllib.parse
from collections import OrderedDict

SENSITIVE_HDR = {"cookie", "set-cookie", "authorization", "x-csrf-token", "x-xsrf-token"}
SENSITIVE_KEY = re.compile(r"(token|csrf|session|pass|auth|key|sig|hash|cookie|email|user_?id|uid|hdnea|hmac|validto|nonce|^[hes]$)", re.I)

def mask_query(url):
    p = urllib.parse.urlsplit(url)
    q = urllib.parse.parse_qsl(p.query, keep_blank_values=True)
    q = [(k, "<redacted>" if SENSITIVE_KEY.search(k) else v) for k, v in q]
    return urllib.parse.urlunsplit((p.scheme, p.netloc, p.path, urllib.parse.urlencode(q), ""))

def pattern(url):
    p = urllib.parse.urlsplit(url)
    path = re.sub(r"/\d{3,}", "/{n}", p.path)
    path = re.sub(r"[0-9a-f]{12,}", "{hex}", path)
    keys = sorted({k for k, _ in urllib.parse.parse_qsl(p.query, keep_blank_values=True)})
    return f"{p.netloc}{path}" + (f"?{'&'.join(keys)}" if keys else "")

TOKEN_RX = re.compile(r'((?:token|csrf|session|hash|nonce)[\w"\']*\s*[:=]\s*["\']?)([A-Za-z0-9_\-\.%+/=]{12,})', re.I)

def redact_text(t):
    return TOKEN_RX.sub(lambda m: m.group(1) + "<redacted>", t)

limit = int(__import__("os").environ.get("BODY", "400"))

def load(path):
    with open(path, "r", encoding="utf-8") as f:
        return json.load(f)

# One entry of a HAR: its request line, then the first status after it. Read straight from the file (they are large).
ENTRY_RX = re.compile(rb'"method"\s*:\s*"(\w+)"\s*,\s*"url"\s*:\s*"([^"]*)"|"status"\s*:\s*(\d+)')
STATIC_RX = re.compile(r"\.(js|css|png|jpe?g|gif|webp|svg|ico|woff2?|ttf|mp4|m3u8|ts|txt|map|vtt)$", re.I)

def endpoint(url):
    """(path with names and ids replaced, query keys) of a page or call of the site itself, else None."""
    p = urllib.parse.urlsplit(url)
    if not re.search(r"(^|\.)pornhub\.com$", p.netloc) or STATIC_RX.search(p.path):
        return None
    path = re.sub(r"^/(users|model|pornstar|channels)/(?!search)[^/]+", r"/\1/<name>", p.path)
    path = re.sub(r"^/shorties/tag/.+", "/shorties/tag/<tag>", path)
    path = re.sub(r"^/shorties/(?=\w*\d)[0-9a-z]{10,}$", "/shorties/<vkey>", path)
    path = re.sub(r"/\d{3,}(?=/|$)", "/<id>", path)
    keys = sorted({k for k, _ in urllib.parse.parse_qsl(p.query, keep_blank_values=True)})
    return path, "&".join(keys)

def endpoints(paths):
    rows = {}
    for path in paths:
        with open(path, "rb") as f, mmap.mmap(f.fileno(), 0, access=mmap.ACCESS_READ) as m:
            row = None
            for e in ENTRY_RX.finditer(m):
                if e.group(1):
                    ep = endpoint(e.group(2).decode("utf-8", "replace").replace("\\/", "/"))
                    row = ep and rows.setdefault((ep[0], e.group(1).decode(), ep[1]), {"n": 0, "status": set(), "hars": set()})
                    if row:
                        row["n"] += 1
                        row["hars"].add(os.path.basename(path).removesuffix(".har").removeprefix("www.pornhub.com").strip("-") or "www.pornhub.com")
                elif row:
                    row["status"].add(int(e.group(3)))
                    row = None
    for (path, method, keys), r in sorted(rows.items()):
        print(f"{method:6} {','.join(map(str, sorted(r['status']))):9} {r['n']:4}x {path}{'?' + keys if keys else ''}  [{', '.join(sorted(r['hars']))[:80]}]")

def main():
    args = sys.argv[1:]
    if args and args[0] == "--endpoints":
        return endpoints(args[1:])
    mode = "summary"
    if args and args[0].startswith("--"):
        mode, args = args[0][2:], args[1:]
    for path in args:
        har = load(path)
        log = har["log"]
        pages = {p["id"]: p.get("title", "") for p in log.get("pages", [])}
        if mode == "pages":
            for pid, t in pages.items():
                print(pid, mask_query(t))
            continue
        if mode == "summary":
            agg = OrderedDict()
            for e in log["entries"]:
                rq, rs = e["request"], e["response"]
                ct = (rs.get("content", {}).get("mimeType") or "").split(";")[0]
                key = (rq["method"], pattern(rq["url"]), rs["status"], ct)
                a = agg.setdefault(key, {"n": 0, "req": 0, "res": 0, "pages": set()})
                a["n"] += 1
                a["req"] += max(rq.get("bodySize", 0), 0)
                a["res"] += max(rs.get("content", {}).get("size", 0), 0)
                a["pages"].add(e.get("pageref", "-"))
            for (m, pat, st, ct), a in agg.items():
                print(f"{m:6} {st:3} {a['n']:4}x req={a['req']:>8} res={a['res']:>10} {ct:28} {pat}  [{','.join(sorted(a['pages']))[:60]}]")
        elif mode.startswith("show="):
            # --show=REGEX : dump matching entries (headers redacted, bodies truncated)
            rx = re.compile(mode[5:])
            for i, e in enumerate(log["entries"]):
                rq, rs = e["request"], e["response"]
                if not rx.search(rq["url"]):
                    continue
                print(f"===== #{i} {e.get('pageref','-')} {rq['method']} {rs['status']} {mask_query(rq['url'])}")
                for h in rq["headers"]:
                    n = h["name"].lower()
                    if n.startswith("sec-") or n in (":authority", ":method", ":scheme", "accept-encoding", "accept-language", "priority", "content-length"):
                        continue
                    if n in (":path", "referer"):
                        print(f"  > {h['name']}: {mask_query(h['value']) if n == 'referer' else mask_query('https://x' + h['value'])[9:]}")
                    elif n == "cookie":
                        names = [c.split("=", 1)[0].strip() for c in h["value"].split(";")]
                        print(f"  > cookie names: {', '.join(names)}")
                    elif n in SENSITIVE_HDR or SENSITIVE_KEY.search(n):
                        print(f"  > {h['name']}: <redacted>")
                    else:
                        print(f"  > {h['name']}: {h['value'][:160]}")
                pd = rq.get("postData")
                if pd:
                    print(f"  > [body {pd.get('mimeType')}]")
                    for prm in pd.get("params") or []:
                        v = "<redacted>" if SENSITIVE_KEY.search(prm["name"]) else prm.get("value", "")[:120]
                        print(f"      {prm['name']} = {v}")
                    if not pd.get("params"):
                        print("      " + redact_text(pd.get("text", ""))[:600])
                for h in rs["headers"]:
                    n = h["name"].lower()
                    if n == "set-cookie":
                        attrs = h["value"].split(";")
                        print(f"  < set-cookie: {attrs[0].split('=',1)[0]}=<redacted>;{';'.join(attrs[1:])[:120]}")
                    elif n in ("content-type", "location", "cache-control", "x-frame-options", "retry-after"):
                        print(f"  < {h['name']}: {mask_query(h['value']) if n=='location' else h['value']}")
                body = rs.get("content", {}).get("text")
                if body and limit:
                    print("  < [body] " + redact_text(body)[:limit].replace("\n", "\n            "))
        elif mode == "list":
            for i, e in enumerate(log["entries"]):
                rq, rs = e["request"], e["response"]
                ct = (rs.get("content", {}).get("mimeType") or "").split(";")[0]
                print(f"{i:5} {e.get('pageref','-'):8} {rq['method']:6} {rs['status']:3} {ct:26} {mask_query(rq['url'])[:220]}")

if __name__ == "__main__":
    main()

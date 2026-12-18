#!/usr/bin/env python3
"""Pseudonymises the account's own lists in the test fixtures: ids, view keys, titles and uploader names in the
personal pages (favourites, likes, playlists, subscriptions, recommendations, user profiles) are replaced by made-up
ones. Run it ONCE on fixtures fresh from make_fixtures.py, before committing them: set PERSONAL to the new files,
then fix the ids the tests assert on with the printed map file. A second run on the same files renumbers them again.

    python3 tools/scrub_fixtures.py <repo root> <map.json outside the repo>
"""
import hashlib, html, json, os, re, sys, glob, collections

ROOT = sys.argv[1]
FX = os.path.join(ROOT, "extractor/src/test/resources/fixtures")
PERSONAL = """favorites.html liked_videos.html photo_favorites.html playlists_favorites.html playlists.html
playlist_owner.html playlist.html playlist_videos.json playlist_chunk.html playlist_count.json playlist_create.json
playlist_add.json playlist_update.json playlist_favourite_add.json playlist_favourite_remove.json playlist_rate.json
mobile_subscriptions.html watchlater_list.json watchlater_add.json recommended.html mobile_recommended.html
gay_recommended.html login_home.html login_response.json user_profile.html user_playlists.html user_subscriptions.html
user_channel_subscriptions.html user_pornstar_subscriptions.html comments_show.html video_comments.html
favourite_toggle_remove.json subscribe_add.json subscribe_remove.json""".split()
SALT = os.urandom(16)
CHROME_FILES = 8  # a value seen in this many fixtures is site chrome (menus), not the account's data

fixtures = {os.path.basename(p): open(p, encoding="utf-8").read() for p in sorted(glob.glob(FX + "/*")) if os.path.isfile(p)}
missing = [p for p in PERSONAL if p not in fixtures]
if missing: print("missing personal fixtures:", missing)
P = [p for p in PERSONAL if p in fixtures]

def h(s, n, alphabet):
    d = hashlib.sha256(SALT + s.encode()).digest()
    return "".join(alphabet[b % len(alphabet)] for b in d[:n] * (n // 32 + 1))[:n]

def files_with(rx):
    c = collections.Counter()
    for name, t in fixtures.items():
        for v in set(rx.findall(t)): c[v] += 1
    return c

# 1. numbers: every run of 6+ digits in a personal page, 4+ digits where it is clearly an id
num = set()
ID_CTX = re.compile(r'(?:/(?:playlist|gif|photo|album|albums)/|data-[a-z-]*id="|[?&](?:id|playlist_id|pid)=|"(?:id|playlist_id|video_id|album_id|user_id|userId)"\s*:\s*"?)(\d{4,})')
for p in P:
    num.update(re.findall(r"(?<![\d.])\d{6,}(?![\d.])", fixtures[p]))
    num.update(ID_CTX.findall(fixtures[p]))
num_count = files_with(re.compile(r"(?<![\d.])\d{4,}(?![\d.])"))
num = {n for n in num if num_count[n] < CHROME_FILES and n != "1000000001"}
num_map = {n: str(1 + int(hashlib.sha256(SALT + n.encode()).hexdigest(), 16) % 9) + h(n, len(n) - 1, "0123456789") for n in num}

# 2. view keys
VK = re.compile(r'(?:viewkey=|vkey=|vkey\\?"\s*:\s*\\?"|data-video-vkey="|data-vkey="|/embed/|video_vkey\\?"\s*:\s*\\?")([A-Za-z0-9]{6,})')
vk = set()
for p in P: vk.update(VK.findall(fixtures[p]))
vk_count = files_with(VK)
vk = {k for k in vk if vk_count[k] < CHROME_FILES and not k.isdigit()}
def fake_vk(k):
    pre = "ph" if k.startswith("ph") else ""
    return pre + h(k, len(k) - len(pre), "0123456789abcdef")
vk_map = {k: fake_vk(k) for k in vk}

# 3. uploader / user slugs and the display names made of the same words
SL = re.compile(r'/(model|pornstar|channels|users)/([A-Za-z0-9_%.-]{2,})(?=[/"?#\'\\ &<])')
sl = set()
for p in P: sl.update(SL.findall(fixtures[p]))
sl_count = files_with(SL)
KEEP = {"testuser", "default", "u"}
sl = {s for s in sl if sl_count[s] < CHROME_FILES and s[1] not in KEEP and not s[1].isdigit()}
kinds = {"model": "Model", "pornstar": "Star", "channels": "Channel", "users": "User"}
sl_map, name_map, alts = {}, {}, []
key = lambda s: re.sub(r"[^a-z]+", "", s.lower())
for i, (kind, slug) in enumerate(sorted(sl), 1):
    sl_map[(kind, slug)] = f"sample-{kinds[kind].lower()}-{i}"
    words = [w for w in re.split(r"[-_.%0-9]+", slug) if w]
    if words and len("".join(words)) >= 6 and key(slug) not in name_map:
        name_map[key(slug)] = f"Sample {kinds[kind]} {i}"
        alts.append(r"[\s_.-]*".join(map(re.escape, words)))
NAME = re.compile(r"(?<![A-Za-z0-9])(?:" + "|".join(sorted(alts, key=len, reverse=True)) + r")(?![A-Za-z0-9])", re.I) if alts else None

# Only text people read is rewritten for names and titles: some attribute values, text nodes, some JSON values.
ATTR = re.compile(r'((?:\btitle|\balt|data-title|data-playlist-title|aria-label|content|data-mxptext|data-name)=")([^"]*)(?=")')
TEXT = re.compile(r'(>)([^<>]*[A-Za-z][^<>]*)(?=<)')
JS = re.compile(r'(\\?"(?:title|video_title|name|playlist_name|playlistTitle|description|username|video_title_orig|toolTipTitle)\\?"\s*:\s*\\?")((?:[^"\\]|\\[^"])*)(?=\\?")')

EQ = re.compile(r'(&quot;(?:videoTitle|title|username|name|uploaderName|channelName|modelName|videoUploader|pornstars|description)&quot;:&quot;)(.*?)(?=&quot;)')

SL2 = re.compile(r'\\/(model|pornstar|channels|users)\\/([A-Za-z0-9_%.-]{2,})(?=[\\\\/"?#&])')

def apply_ids(t):
    t = re.sub(r"(?<![\d.])\d{4,}(?![\d.])", lambda m: num_map.get(m.group(0), m.group(0)), t)
    t = re.sub(r"(?<![A-Za-z0-9])[A-Za-z0-9]{6,}(?![A-Za-z0-9])", lambda m: vk_map.get(m.group(0), m.group(0)), t)
    t = SL2.sub(lambda m: "\\/" + m.group(1) + "\\/" + sl_map.get((m.group(1), m.group(2)), m.group(2)), t)
    return SL.sub(lambda m: "/" + m.group(1) + "/" + sl_map.get((m.group(1), m.group(2)), m.group(2)), t)

for p in P: fixtures[p] = apply_ids(fixtures[p])

def is_title(v):
    return (len(v) >= 12 or (len(v) >= 8 and " " in v)) and not v.startswith("Sample ") and not re.fullmatch(r"[\d\s:.,%/-]+", v)
cand, cnt = set(), collections.Counter()
for name, t in fixtures.items():
    vals = {m.group(2).strip() for rx in (ATTR, JS, EQ) for m in rx.finditer(t)}
    for v in vals: cnt[v] += 1
    if name in P: cand |= vals
titles = {v for v in cand if is_title(v) and cnt[v] < CHROME_FILES}
title_map = {v: f"Sample title {i}" for i, v in enumerate(sorted(titles), 1)}

def chunk(m):
    v = m.group(2); s = v.strip()
    if s in title_map: return m.group(1) + v.replace(s, title_map[s])
    if NAME: v = NAME.sub(lambda n: name_map.get(key(n.group(0)), n.group(0)), v)
    return m.group(1) + v
for p in P:
    t = fixtures[p]
    for rx in (ATTR, JS, EQ, TEXT): t = rx.sub(chunk, t)
    for v, rep in title_map.items():  # long titles wherever else they are written
        if len(v) >= 20:
            for form in {v, html.unescape(v), json.dumps(html.unescape(v))[1:-1], html.escape(html.unescape(v), quote=True)}:
                if form in t: t = t.replace(form, rep)
    if NAME: t = NAME.sub(lambda n: name_map.get(key(n.group(0).replace("%20", "")), n.group(0)), t)
    fixtures[p] = t
    open(os.path.join(FX, p), "w", encoding="utf-8").write(t)

import json
json.dump({"num": num_map, "vk": vk_map, "slug": {f"{k}/{s}": v for (k, s), v in sl_map.items()}, "name": name_map,
           "title": title_map}, open(sys.argv[2], "w"), ensure_ascii=False, indent=0)

left = collections.Counter()
norm = lambda s: re.sub(r"[^a-z0-9]+", " ", html.unescape(s).lower()).strip()
for p in P:
    t = fixtures[p]; nt = norm(t)
    toks = set(re.findall(r"(?<![A-Za-z0-9.])[A-Za-z0-9]{4,}(?![A-Za-z0-9.])", t))
    left["id in " + p] += len(toks & (set(num_map) | set(vk_map)))
    left["title in " + p] += sum(1 for v in titles if len(norm(v)) >= 14 and norm(v) in nt)
    left["name in " + p] += len(NAME.findall(t)) if NAME else 0
ctx = collections.Counter()
for p in P:
    for m in (NAME.finditer(fixtures[p]) if NAME else []):
        ctx[re.sub(r"[0-9a-f]{6,}|\d+", "#", fixtures[p][max(0, m.start() - 28):m.start()]).replace("\n", " ") + "<" + str(len(m.group(0))) + ">"] += 1
for p in P:
    for v in titles:
        i = fixtures[p].find(v[:30])
        if i >= 0 and len(v) >= 14: ctx["T " + re.sub(r"[0-9a-f]{6,}|\d+", "#", fixtures[p][max(0, i - 34):i]).replace("\n", " ")] += 1
print("name contexts:", ctx.most_common(14))
print(f"numbers {len(num_map)}, view keys {len(vk_map)}, slugs {len(sl_map)}, names {len(name_map)}, titles {len(title_map)}")
print("leftovers:", {k: v for k, v in left.items() if v} or "none")

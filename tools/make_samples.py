#!/usr/bin/env python3
"""Makes small test pages out of recorded ones, with nothing of the real page left but its structure.

Every word that is not the site's own ("wrote a post"), every name, title, number, key, token and picture address is
replaced by a made-up one of the same shape. Needs lxml.

    python3 -I tools/make_samples.py captures/2026-12-27 extractor/src/test/resources/fixtures
"""
import argparse
import copy
import json
import pathlib
import re

import lxml.html

# file name: (address, recording or None, [(selector, index or None for one of each data-table)], container)
PAGES = {
    "feed.html": (r"com/feeds$", "social1", [("section.feedItemSection", None)], '<div class="feedItems">'),
    "feed_comments.html": (r"com/feeds\?section=comments$", "social1", [("section.feedItemSection", 0)], '<div class="feedItems">'),
    "community.html": (r"com/community\?member=verified&content=albums$", "social1", [("section.feedItemSection", 0), ("section.feedItemSection", 1)], '<div class="feedItems">'),
    "members.html": (r"com/user/search$", "social1", [("ul.userWidgetWrapperGrid > *", 0), ("ul.userWidgetWrapperGrid > *", 1)], '<ul class="userWidgetWrapperGrid">'),
    "contests.html": (r"com/contest_hub$", "social1", [(".contestHub--viewersChoice", 0), (".contestHub--previousContests", 0)], None),
    "contest_entries.html": (r"com/contest_hub/viewers_choice$", None, [(".contestEntry", 0), (".contestEntry", 1)], None),
    "hall_of_fame.html": (r"com/contest_hub/hall-of-fame$", None, [("li.modelBox", 0), ("li.modelBox", 1)], None),
    "clips_list.html": (r"com/clips$", "first", [("li.verticalVideoBox", 0), ("li.verticalVideoBox", 1)], "<ul>"),
}
KEEP_WORDS = set("""wrote a post uploaded new video videos photos photo to an album added earned achievement subscribed is now
subscribers subscriber commented on comment ago minute minutes hour hours day days week weeks month months year years view views the achieved
pornhub viewer viewers choice contest entries place st nd rd winner more see all""".split())
KEEP_ATTRS = {"class", "id", "name", "type", "data-table", "method", "onclick", "data-attributes"}


class Fakes:
    def __init__(self):
        self.maps = {}

    def get(self, kind, value, make):
        m = self.maps.setdefault(kind, {})
        return m.setdefault(value, make(len(m) + 1))

    def number(self, n):
        return self.get("num", n, lambda i: str(10 ** (len(n) - 1) + i * 7) if len(n) > 4 else n)

    def key(self, k):
        return self.get("key", k, lambda i: ("ph" if k.startswith("ph") else "6") + format(0xABC000000000 + i, "x")[: len(k) - 1])

    def slug(self, s):
        return self.get("slug", s, lambda i: f"member-{i}")

    def text(self, t):
        def word(m):
            w = m.group(0)
            return w if w.lower() in KEEP_WORDS or re.fullmatch(r"\d+[KMB]", w) else "w" + "o" * max(0, len(w) - 2) + "rd"[-1:]
        return re.sub(r"[^\W_]*[^\W\d_][^\W_]*", word, t)

    def url(self, u):
        if re.match(r"(https?:)?//[^/]*(phncdn|pornhub)[^/]*/", u) and re.search(r"\.(jpe?g|png|webm|mp4|gif|webp)|/\(m=|/m=", u):
            ext = re.search(r"\.(webm|mp4|gif|png)", u)
            return self.get("pic", u, lambda i: f"https://ei.phncdn.com/x/{i}.{ext.group(1) if ext else 'jpg'}")
        if not re.match(r"(https?://[a-z]+\.pornhub\.com)?/", u):
            return u if u.startswith(("#", "javascript")) or not u else "https://example.org/"
        u = re.sub(r"(viewkey=|/embed/)([\w]+)", lambda m: m.group(1) + self.key(m.group(2)), u)
        u = re.sub(r"(/(?:users|model|pornstar|channels|viewers_choice)/)([^/?\"']+)", lambda m: m.group(1) + self.slug(m.group(2)), u)
        u = re.sub(r"token=[^&\"']+", "token=TOKEN", u)
        u = re.sub(r"(?:rk|hash|pkey)=[^&\"']+", "", u)
        return re.sub(r"\d{5,}", lambda m: self.number(m.group(0)), u)

    def attribute(self, name, v):
        if name in {"class", "id"}:
            return re.sub(r"\d{5,}", lambda m: self.number(m.group(0)), v)
        if name == "onclick":
            v = re.sub(r"'([^']*)'", lambda m: "'" + (m.group(1) if re.fullmatch(r"[a-zA-Z_]{0,40}|\d{0,4}", m.group(1)) else self.url(m.group(1)) if "/" in m.group(1) else re.sub(r"\w{12,}", "TOKEN", m.group(1)) if not m.group(1).isdigit() else self.number(m.group(1))) + "'", v)
            return v
        if name == "data-attributes":
            try:
                o = json.loads(v)
            except ValueError:
                return "{}"
            return json.dumps({k: self.url(o[k]) for k in ("poster",) if isinstance(o.get(k), str)})
        if name in KEEP_ATTRS:
            return v
        if re.search(r"vkey|viewkey", name):
            return self.key(v)
        if v.startswith(("javascript:", "#")) or not v:
            return v
        if v.isdigit():
            return self.number(v)
        if re.match(r"(https?:)?//|/", v):
            return self.url(v)
        return self.text(v)


def anonymous(e, fakes):
    e = copy.deepcopy(e)
    for bad in list(e.iter("script", "style", "noscript", "svg", "iframe")) + [c for c in e.iter() if not isinstance(c.tag, str)]:
        if bad.getparent() is not None:
            bad.drop_tree()
    comments = e.cssselect(".feedComments .commentBox")
    for c in comments[3:]:
        c.drop_tree()
    for group in (".videoBox, li.pcVideoListItem", "li.photoAlbumListContainer", "ul.js_navUserGroupings > li"):
        for c in e.cssselect(group)[2:]:
            c.drop_tree()
    e.tail = None
    for c in e.iter():
        c.text = fakes.text(c.text) if c.text else c.text
        c.tail = fakes.text(c.tail) if c.tail and c is not e else c.tail
        for k, v in list(c.attrib.items()):
            if k.startswith("on") and k != "onclick":
                del c.attrib[k]
            else:
                c.attrib[k] = fakes.attribute(k, v)
    out = lxml.html.tostring(e, encoding="unicode")
    return "\n".join(l.strip() for l in out.splitlines() if l.strip())


def main():
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("recordings", type=pathlib.Path, help="folder with *.jsonl from the browser")
    ap.add_argument("fixtures", type=pathlib.Path, help="where the test pages go")
    args = ap.parse_args()
    pages = {}
    for f in sorted(args.recordings.glob("*.jsonl")):
        for line in f.open(encoding="utf-8"):
            r = json.loads(line)
            if r.get("type") == "Document" and r.get("body"):
                pages.setdefault(f.stem, []).append(r)
    for name, (address, stem, picks, container) in PAGES.items():
        found = next((r for s, l in pages.items() if stem in (None, s) for r in l if re.search(address, r["url"])), None)
        if not found:
            print(f"{name}: no recording of {address}")
            continue
        doc, fakes, parts = lxml.html.fromstring(found["body"]), Fakes(), []
        for css, index in picks:
            els = doc.cssselect(css)
            if index is None:
                seen = set()
                els = [e for e in els if not (e.get("data-table") in seen or seen.add(e.get("data-table")))]
            else:
                els = els[index:index + 1]
            parts += [anonymous(e, fakes) for e in els]
        extra = doc.cssselect("#moreDataBtnStream, #moreDataBtn")
        more = f'<div id="moreData"><button id="moreDataBtnStream" data-maxpage="{extra[0].get("data-maxpage") or 3}"></button></div>' if extra else ""
        tag = re.match(r"<(\w+)", container or "<div>").group(1)
        html = f"<!DOCTYPE html><html><body>\n{container or '<div>'}\n" + "\n".join(parts) + f"\n</{tag}>\n{more}\n</body></html>\n"
        (args.fixtures / name).write_text(html, encoding="utf-8")
        print(f"{name}: {len(parts)} parts, {len(html) // 1024} KB")


if __name__ == "__main__":
    main()

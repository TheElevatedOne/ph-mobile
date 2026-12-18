#!/usr/bin/env python3
"""Build redacted, trimmed test fixtures from HAR captures. Stdlib only.

    python3 -I tools/make_fixtures.py extractor/src/test/resources/fixtures captures/*.har

Each HAR (by file name) has its own target list in TARGETS; unknown HARs are skipped.

What is removed / redacted:
  * <style>, <svg>, <noscript>, HTML comments, and every <script> except the few the parsers read
    (flashvars_*, WIDGET_RATINGS_LIKE_FAV, VIDEO_SHOW, WIDGET_COMMENTS, application/ld+json).
  * Per-session tokens (base64 "MTc5..." tokens, token=/hash=/validto=/hdnea=/h= query values, hmac),
    long opaque strings (>= 48 chars of [A-Za-z0-9_+-]), the account's username and numeric user id,
    e-mail addresses, munged session ids, IPv4 addresses, ISP and geo location.
Cookie values never reach the fixtures because only response bodies are written.
"""
import base64, json, os, re, sys, urllib.parse

# HAR file name -> [(fixture name, URL regex, pageref or None)]
TARGETS = {
    "www.pornhub.com.har": [
        ("home.html", r"^https://www\.pornhub\.com/$", "page_14"),
        ("video_list_category.html", r"/video\?c=35$", None),
        ("video_list_paged.html", r"/video\?page=3$", None),
        ("video_incategories.html", r"/video/incategories/", None),
        ("search.html", r"/video/search\?search=anal\+squirt$", None),
        ("categories.html", r"/categories$", None),
        ("pornstars.html", r"/pornstars$", None),
        ("pornstar_videos.html", r"/pornstar/[^/]+/videos$", None),
        ("channel.html", r"/channels/[^/]+$", None),
        ("channel_videos.html", r"/channels/[^/]+/videos\?o=vi$", None),
        ("favorites.html", r"/users/[^/]+/videos/favorites$", None),
        ("liked_videos.html", r"/likedvideos$", None),
        ("video_with_pornstars.html", r"view_video\.php", "page_13"),
        ("video_channel.html", r"view_video\.php", "page_56"),
        ("search_autocomplete.json", r"search_autocomplete", None),
        ("favourite_toggle_remove.json", r"/video/favourite$", "page_5"),
        ("watchlater_add.json", r"video_add_watchlater", None),
        ("subscribe_add.json", r"subscribe_add_json", None),
        ("subscribe_remove.json", r"subscribe_remove_json", None),
        ("maintenance_429.html", r"/api/v1/video/rate", None),
    ],
    "www.pornhub.com-missing-things.har": [
        ("playlists.html", r"/users/[^/]+/playlists$", None),
        ("playlist.html", r"/playlist/\d+$", None),
        ("playlist_create.json", r"/api/v2/playlist/create$", None),
        ("playlist_add.json", r"/api/v2/playlist/video$", None),
        ("recommended.html", r"/recommended$", None),
        ("channels_directory.html", r"/channels$", None),
        ("video_vertical.html", r"view_video\.php", "page_19"),
        ("video_rate.json", r"/api/v1/video/rate", None),
        ("comments_show.html", r"/comment/show", None),
    ],
    "www.pornhub.com-mobile.har": [
        ("get_media.json", r"/video/get_media", None),
        ("watchlater_list.json", r"videos_watchlater", None),
        ("mobile_video_list.html", r"/video\?c=65$", None),
        ("mobile_home.html", r"^https://www\.pornhub\.com/$", "page_33"),
        ("mobile_video_paged.html", r"/video\?page=2$", None),
        ("mobile_channel.html", r"/channels/[^/]+$", None),
        ("mobile_channel_videos.html", r"/channels/[^/]+/videos\?o=vi$", None),
        ("mobile_recommended.html", r"/recommended$", None),
        ("mobile_pornstar.html", r"/pornstar/[^/]+$", None),
        ("mobile_pornstar_videos.html", r"/pornstar/[^/]+/videos$", None),
        ("mobile_subscriptions.html", r"/subscriptions$", None),
    ],
    "www.pornhub.com-types.har": [
        ("gay_home.html", r"/gayporn$", None),
        ("gay_shorties.html", r"/gay/shorties$", None),
        ("gay_recommended.html", r"/gay/recommended$", None),
        ("gay_pornstars.html", r"/gay/pornstars$", None),
        ("gay_categories.html", r"/gay/categories$", None),
        ("gay_gifs.html", r"/gay/gifs", None),
        ("lesbian_home.html", r"/lesbian$", None),
        ("lesbian_pornstars.html", r"/lesbian/pornstars$", None),
        ("lesbian_categories.html", r"/lesbian/categories$", None),
        ("trans_home.html", r"/transgender$", None),
    ],
    "www.pornhub.com-playlists.har": [
        ("playlists_directory.html", r"/playlists$", None),
        ("playlists_weekly.html", r"/playlists\?t=w$", None),
        ("playlists_gay.html", r"/gay/playlists$", None),
        ("playlist_count.json", r"/api/v1/playlist/count$", None),
    ],
    "www.pornhub.com-playlists2.har": [
        ("playlists_toprated.html", r"/playlists\?o=tr$", None),
        ("playlist_public.html", r"/playlist/\d+$", None),
        ("playlist_videos.json", r"/api/v2/playlist/\d+/videos", None),
        ("playlist_chunk.html", r"/playlist/viewChunked", None),
        ("playlist_favourite_add.json", r"/api/v1/playlist/favourite_add$", None),
        ("playlist_favourite_remove.json", r"/favourite_remove", None),
        ("playlist_rate.json", r"/api/v1/playlist/rate$", None),
        ("playlists_favorites.html", r"/users/[^/]+/playlists/favorites$", None),
    ],
    "www.pornhub.com-mobile2.har": [
        ("login_home.html", r"^https://www\.pornhub\.com/$", "js-loginForm"),
        ("login_response.json", r"/front/authenticate$", None),
        ("playlist_owner.html", r"/playlist/\d+$", "js-editPlaylistTitle"),
        ("playlist_update.json", r"/api/v2/playlist/\d+/update", None),
    ],
    "shorts-gifs-photos-3.har": [
        ("gifs_list.html", r"/gifs\?o=tr$", None),
        ("mobile_search.html", r"/video/search\?search=femboy$", None),
        ("gifs_search.html", r"/gifs/search\?search=femboy$", None),
        ("gif.html", r"/gif/\d+$", None),
        ("gif_rate.json", r"/api/v1/gif/\d+/rate", None),
        ("albums_search.html", r"/albums/female-straight-uncategorized\?search=anal$", "page_12"),
        ("albums_page2.html", r"search=anal&page=2$", None),
        ("album.html", r"/album/74885811$", None),
        ("photo.html", r"/photo/830707451$", None),
        ("photo_rate.json", r"/api/v1/album/photo/\d+/rate", None),
        ("photo_favourite.json", r"/api/v1/album/photo/\d+/favourite", None),
        ("photo_favorites.html", r"/users/[^/]+/photos/favorites$", None),
        ("shorties.html", r"/shorties$", "page_24"),
        ("shorties_profile.json", r"/shorties/userProfile$", None),
        ("shorties_subscribe.json", r"/shorties/userSubscribeAdd", None),
    ],
    "www.pornhub.com-shorts-gifs-photos.salvaged.har": [
        ("shorties_tag.json", r"/shorties/tag/orgasm", None),
    ],
    # 2026-12-16 captures (named after the "missing captures" list).
    "13-model-pages-and-channel-pages.har": [
        ("model_videos.html", r"/model/[^/]+/videos\?o=mv$", None),
        ("pornstar_videos_upload.html", r"/pornstar/yasmina-khan/videos/upload$", None),
        ("channel_videos_vi.html", r"/channels/brazzers/videos\?o=vi$", None),
        ("model_gifs.html", r"/model/[^/]+/gifs$", None),
        ("pornstar_gifs_video.html", r"/pornstar/yasmina-khan/gifs/video$", None),
        ("pornstar_stream.html", r"/pornstar/yasmina-khan/stream$", None),
        ("model_achievements.html", r"/model/[^/]+/achievements$", None),
    ],
    "14-other-user-pages.har": [
        ("user_profile.html", r"/users/stuie43$", None),
        ("user_playlists.html", r"/users/stuie43/playlists$", None),
        ("user_subscriptions.html", r"/users/stuie43/subscriptions$", None),
        ("user_pornstar_subscriptions.html", r"/users/stuie43/pornstar_subscriptions$", None),
        ("user_channel_subscriptions.html", r"/users/stuie43/channel_subscriptions$", None),
    ],
    "15-comments.har": [
        ("video_comments.html", r"/view_video\.php\?viewkey=\w+$", None),
    ],
}

KEEP_SCRIPT = re.compile(r"ddSeed|GIF_VIEW|ALBUM_SHOW_IMAGE|TAGNAME\s*=|var token\s*=|playlistUpdateUrl|flashvars_\d+|WIDGET_RATINGS_LIKE_FAV|VIDEO_SHOW\s*=|WIDGET_COMMENTS|ld\+json")


def body(entry):
    c = entry["response"]["content"]
    t = c.get("text") or ""
    if c.get("encoding") == "base64":
        t = base64.b64decode(t).decode("utf-8", "replace")
    return t


def trim_html(t):
    t = re.sub(r"<!--.*?-->", "", t, flags=re.S)
    t = re.sub(r"<style\b.*?</style>", "", t, flags=re.S | re.I)
    t = re.sub(r"<svg\b.*?</svg>", "", t, flags=re.S | re.I)
    t = re.sub(r"<noscript\b.*?</noscript>", "", t, flags=re.S | re.I)

    def script(m):
        return m.group(0) if KEEP_SCRIPT.search(m.group(0)[:60000]) else ""

    t = re.sub(r"<script\b.*?</script>", script, t, flags=re.S | re.I)
    t = re.sub(r"[ \t]+", " ", t)
    t = re.sub(r"\n\s*\n+", "\n", t)
    return t


def redact(t, user_names, user_ids):
    t = re.sub(r"MTc5[A-Za-z0-9_\-]{20,}\.?", "REDACTED_TOKEN", t)
    t = re.sub(r"(?i)((?:token|hash|validto|hdnea|hmac|skey|snonce|svalue|stime|stype)(?:=|%3D|\\?\"\s*:\s*\\?\"))[^&\"'\s\\<]+",
               r"\1REDACTED", t)
    t = re.sub(r"([?&](?:amp;)?h=)[^&\"'\s\\<]+", r"\1REDACTED", t)
    t = re.sub(r"(~hmac=)[0-9a-f]+", r"\1REDACTED", t)
    t = re.sub(r"\"munged_session_id\"\s*:\s*\"[0-9a-f]+\"", "\"munged_session_id\":\"REDACTED\"", t)
    t = re.sub(r"\"watch_session\"\s*:\s*\"[0-9a-f]+\"", "\"watch_session\":\"REDACTED\"", t)
    t = re.sub(r"\brk=[0-9a-f]{32}", "rk=REDACTED", t)  # per-visitor ad key
    t = re.sub(r"(data-hb-guid=')[0-9A-F-]{36}'", r"\g<1>00000000-0000-0000-0000-000000000000'", t)
    t = re.sub(r"\b(?:\d{1,3}\.){3}\d{1,3}\b", "192.0.2.1", t)  # IPv4 (documentation range)
    t = re.sub(r"(\\?\"(?:isp|geo)\\?\"\s*:\s*\\?\")[^\"\\]*", r"\1REDACTED", t)
    t = re.sub(r"[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\.[a-z]{2,}", "user@example.invalid", t)
    for n in user_names:
        t = re.sub(re.escape(n), "testuser", t, flags=re.I)
    for uid in user_ids:
        t = t.replace(uid, "1000000001")
    # long opaque blobs (captcha keys, encrypted payloads). "/" is excluded so URL paths stay intact.
    t = re.sub(r"(?<![\w-])[A-Za-z0-9_\-+]{48,}={0,2}(?![\w-])", "REDACTED_BLOB", t)
    return t


def account_ids(entries):
    """Username from /users/<name>, numeric id from form fields and the video page tracker."""
    user_names, user_ids = set(), set()
    for e in entries:
        m = re.search(r"pornhub\.com/users/([^/?#]+)", e["request"]["url"])
        if m:
            user_names.add(urllib.parse.unquote(m.group(1)))
        # The signed-in account's own menu link, for captures without a login or profile request.
        if "html" in (e["response"]["content"].get("mimeType") or ""):
            for m in re.finditer(r'class="topUserMenu[^"]*"\s+href="/users/([^/"?#]+)', body(e)):
                user_names.add(urllib.parse.unquote(m.group(1)))
        for p in (e["request"].get("postData") or {}).get("params") or []:
            if p["name"].lower() in ("userid", "user_id") and p.get("value"):
                user_ids.add(p["value"])
        if e["request"]["url"].endswith("/front/authenticate"):
            m = re.search(r'"username"\s*:\s*"([^"]+)"', body(e))
            if m:
                user_names.add(m.group(1))
        for h in e["request"]["headers"]:
            if h["name"].lower() == "__m" and h["value"].isdigit():
                user_ids.add(h["value"])
    return user_names, user_ids


def main():
    out, hars = sys.argv[1], sys.argv[2:]
    os.makedirs(out, exist_ok=True)
    loaded = {os.path.basename(h): json.load(open(h, encoding="utf-8"))["log"]["entries"] for h in hars}
    user_names, user_ids = set(), set()
    for entries in loaded.values():
        n, i = account_ids(entries)
        user_names |= n
        user_ids |= i

    for har, entries in loaded.items():
        for name, rx, page in TARGETS.get(har, []):
            # third field: a pageref ("page_N") or a marker the body must contain
            cands = [e for e in entries if re.search(rx, e["request"]["url"]) and body(e)
                     and (page is None or e.get("pageref") == page or (not page.startswith("page_") and page in body(e)))]
            if not cands:
                print(f"!! no body for {name}")
                continue
            t = body(cands[0])
            if name.endswith(".html"):
                t = trim_html(t)
            t = redact(t, user_names, user_ids)
            with open(os.path.join(out, name), "w", encoding="utf-8") as f:
                f.write(t)
            print(f"{name:32} {len(t):>9} bytes")


if __name__ == "__main__":
    main()

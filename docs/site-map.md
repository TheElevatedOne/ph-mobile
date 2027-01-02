# Site map (reverse-engineered from HAR captures)

Sources (logged in, desktop Chromium 157 UA unless noted). Recorded on 2026-11-16: `captures/www.pornhub.com.har` (main
tour), `captures/www.pornhub.com-missing-things.har` (login, playlists, logout, recommended, channels, vertical video,
rating, comment sorting) and `captures/www.pornhub.com-mobile.har` (same flows in mobile emulation). Later captures, up to
2026-12-16, are named where they are used (§5, §11 to §13). "Live" with a date: looked at on the site itself that day.
Tooling: `python3 -I tools/har_analyze.py [--summary|--pages|--list|--show=REGEX] captures/*.har`
(cookie/token values are always redacted in its output).
Fixtures: `python3 -I tools/make_fixtures.py extractor/src/test/resources/fixtures captures/*.har`.

Everything in §15 was recorded on the live site on 2026-12-27 and wins over older sections where they differ. Its test
pages come from `tools/make_samples.py`, which replaces every word, name, number and picture.

Status legend: **✔ seen** in the HAR · **◐ partial** (endpoint seen in page JS config, request not captured)
· **✘ missing** (needs another capture, see the end of this file).

The site has a desktop and a mobile layout. Which one the app reads for what: §10.

---

## 1. Session, cookies, tokens

| Cookie | Set by | Lifetime | Meaning |
|---|---|---|---|
| `il` | `POST /front/authenticate` (Set-Cookie, HttpOnly) | ~183 days | **Login cookie.** Its presence = logged in. |
| `bs`, `bsdd` | `/get-allowed-cookies`, re-issued by login | 1 year | Browser/session id (re-keyed on login). |
| `sessid` | `/get-allowed-cookies` | 1 year | Session id. |
| `ss`, `platform` | first `GET /` | 1 year / 7 days | Visitor id, `platform=pc`. |
| `fg_<hash>` | `/get-allowed-cookies` | 30 days | Feature flags. |
| `accessAgeDisclaimerPH` | client-side JS when the 18+ modal is accepted | half a day | `2` = accepted (see §9). |
| `cookieConsent` | client-side JS | – | Answer to the cookie banner (`cookieConsentValues` in every page): `1` none yet, `2` only what the site needs, `3` everything, `10` also functional ones, `18` analytics, `34` advertising. The app's requests send `1`, the pages it shows (§7) `2`, the sign-in with Google, X or Discord `10`: the Google button does nothing with less. |

* **Per-page token.** Every HTML page embeds a short-lived anti-CSRF token. Format: base64 of
  `<unix-time><signature>` (starts with `MTc5…` = `179…`). Found in:
  `WIDGET_RATINGS_LIKE_FAV.token`, `WIDGET_COMMENTS.token`, `data-token="…"` attributes,
  `token=` in `data-subscribe-url`, `voteUrl`, `/front/menu_all_cached?token=`.
  Write actions send it either as a `token` JSON field or `?token=` query. The extractor reads it from the
  page that triggered the action (the video page for favourite/rate/watch-later; channel page for subscribe).
* **Current user:** header profile menu `#profileMenuDropdownScroll a.username@href` (`/users/<username>`), name in `.js_userName`.
* **Logged-in detection:** `<body class="logged-in">` on every HTML page; also `WIDGET_RATINGS_LIKE_FAV.loggedIn: 1`,
  `VIDEO_SHOW.isUserLogged: true`. **Session expired** = a page we fetched with an `il` cookie comes back
  without `body.logged-in` → `SessionExpired`; no `il` cookie at all → `NotLoggedIn`.
* **Cookies a page deletes.** With `cookieConsent=2` the site's own pages delete every cookie that is not on their list
  of needed ones (`bs`, `bsdd`, `__s`, `fg_*`, `sessid`, `ua`, `lvv` and others go; live, 2026-12-28). From a page it
  has shown the app therefore takes over only new and changed cookies, and of the missing ones only the login `il`
  counts.
* **Rate limiting:** `HTTP 429` with a `text/html` "Down for Maintenance 400" page
  (`fixtures/maintenance_429.html`, `#maintenancePageResponsive`). Seen on `/api/v1/video/rate` and
  `/api/v1/video/category_tracker`. → `RateLimited`.
* Headers sent by the browser for XHR: `X-Requested-With: XMLHttpRequest`, `Origin`/`Referer: https://www.pornhub.com/…`,
  plus a custom `__m: <numeric user id>` header on write actions (not needed to be reproduced — favourites
  and subscribe calls without it are not captured, so the extractor sends it when the user id is known).

## 2. Login / logout

**✔ Login request** (entry #144, from the header login modal on the homepage):

```
POST https://www.pornhub.com/front/authenticate
Content-Type: application/x-www-form-urlencoded
X-Requested-With not sent; Origin/Referer https://www.pornhub.com/
Body: redirect=<opaque, from the modal>&user_id=&intended_action=&token=<page token>
      &from=pc_login_modal_%3Aindex&email=<username or e-mail>&password=<password>
Response: 200 application/json (316 bytes) + Set-Cookie il=…, bs=…, bsdd=…
```

* **✔ Response body** (`www.pornhub.com-mobile2.har`, fixture `login_response.json`):
  `{"success":"1","message":"","redirect":"<url>","remember_me":false,"oauth_authorize":false,
  "premium_redirect_cookie":"0","showExpiredModal":false,"username":"<name>","avatar":"<url>"}`.
  The site's JS (login-form.js / signup-form.js) also handles `twoStepVerification` (shows a code form)
  and shows `message` on failure.
* **✔ `token`, `redirect` and `from`** are hidden inputs of `form.js-loginForm` in the logged-out desktop
  homepage (fixture `login_home.html`); the same values are in the `redirectFieldValue` / `token` /
  `fromValue` JSON config of the login widget.
* **Decision:** the app logs in **natively** (`SiteApi.login`): GET `/`, read the form's hidden fields, POST
  them with the credentials. `il` arrives via `Set-Cookie` into the encrypted jar. If the response asks for
  2FA/captcha, or the form can't be found, the app shows a visible WebView on the mobile `/login` page
  (mobile UA so it fits the screen), pre-filled, and copies the cookies (except `platform`) once `il` appears.
* **✔ Logout:** `GET /user/logout?token=<t>` (mobile adds `&redirect=…`) → `302 Location: /` and
  `Set-Cookie: il=; Max-Age=0`. The link is in the header profile menu: `.logOutOverlay a[href*="/user/logout"]`.
  The app calls it, then deletes the account's cookies locally.
* Google, X, Discord and a forgotten password: §15.
* Seen but not needed: `/authenticate/goToMainhub` → `pornhub.mainhub.com/authenticate/login_auto` (SSO to the
  model-signup site).

## 3. Listing pages (server-rendered HTML)

All video lists use the same item markup, so a single `VideoItemParser` handles them.

**Item:** `li.pcVideoListItem.videoblock[data-video-vkey]`

| Field | Selector |
|---|---|
| id / viewkey | `@data-video-id`, `@data-video-vkey` |
| URL | `a.linkVideoThumb@href` → `/view_video.php?viewkey=<vkey>` |
| title | `a.linkVideoThumb@title` (fallback `.title a`) |
| thumbnail | `img.js-videoThumb@src` (fallback `@data-image`); signed, see §6 |
| **preview clip** | `img.js-videoThumb@data-mediabook` (180p 225 kbps WebM, signed `hdnea`) |
| storyboard frames | `img@data-path` with `{index}`, `@data-thumbs` count |
| duration | `var.duration` (`mm:ss` or `h:mm:ss`) |
| views | `span.views var` (`1.4M`) |
| uploader | `.videoUploaderBlock .usernameWrap a` (`/model/…`, `/channels/…`, `/users/…`, `/pornstar/…`) |
| rating | not on video items (`.rating-container .value` exists only on playlist thumbs) |
| HD | `.hd-thumbnail` / `span.hd-thumbnail` (optional) |

**Containers** (choose the first that exists; header dropdowns `#hottestMenuSection`, `#recommMenuSection`
must be ignored):

| Page | URL | Container |
|---|---|---|
| Home / recommended | `GET /` | `#singleFeedSection` |
| Browse all (newest/trending…) | `GET /video?o=<o>&t=<t>&p=<p>&page=N` | `#videoCategory` |
| Category | `GET /video?c=<id>` or `/categories/<slug>` | `#videoCategory` |
| Category intersection | `GET /video/incategories/<a>/<b>?…` | `#incategoryVideos` |
| Personal recommendations | `GET /recommended?page=N` | `#recommendedListings` |
| Playlist | `GET /playlist/<id>` | `#videoPlaylist` |
| Site watch history | `GET /users/<u>/videos/recent[?search=<words>]` (+ `POST …/recent/ajax?o=mr&page=N` for more) | `#moreData` |
| Search | `GET /video/search?search=<q>&o=&t=&p=&page=N` | `#videoSearchResult` |
| Channel videos | `GET /channels/<slug>/videos?o=<vi\|ra\|da>&page=N` | `#showAllChanelVideos` |
| Pornstar/model videos | `GET /pornstar/<slug>/videos?page=N` | `#mostRecentVideosSection` (+ `#uploadedVideosSection`) |
| Favourites | `GET /users/<username>/videos/favorites` | `#moreData` |
| Liked videos | `GET /likedvideos` | `#likedVideosSection` |
| Video page – related | in `view_video.php` | `#relatedVideosListing` |
| Video page – recommended | in `view_video.php` | `#recommendedVideosListing` |

**Sort / filter parameters**

| Param | Values |
|---|---|
| `o` (browse) | *(none)*=newest/featured, `ht` hottest/trending, `mv` most viewed, `tr` top rated, `cm` newest, `lg` longest |
| `o` (search) | *(none)* relevance, `mr` most recent, `mv`, `tr`, `lg` |
| `t` (with `mv`/`tr`) | `a` all, `t` today, `w` week, `m` month, `y` year |
| `p` | *(none)*, `professional`, `homemade` |
| `min_duration` / `max_duration` | minutes (`max_duration=20` seen); `getvideocountresultfilters` returns the result count |
| `c` | category id; `exclude_category` (ids) |
| `page` | 1-based |
| `o` (channel videos) | `vi` most viewed, `ra` top rated (only these two seen; default = newest) |

`hd=1` on a text search leaves HD videos only (§15).

**Pagination:** `.pagination3 li.page_next a@href` (`li.page_current` = current page); also `<link rel="next" href>` in `<head>`. On the home page `page_next` points to `/video` without a page number, so `<link rel=next>` (`/video?page=2`) is the fallback; page 2+ of home = `/video?page=N`. No next
→ last page. Favourites and liked videos had too few items to show pagination (✘ not observed).

**Categories:** `GET /categories` → `li.catPic[data-category]`: id `@data-category`, name
`.categoryTitleWrapper strong`, link `a@href` (`/categories/<slug>` or `/video?c=<id>`), image `img@src`,
count `.videoCount var`. Separate segment pages exist: `/gayporn`, `/lesbian`, `/transgender`.

**Pornstars/models:** `GET /pornstars?page=N[&o=t|performerType=pornstar|amateur|gender=male]` →
`#popularPornstars li.performerCard`: link `a@href` (`/model/…` or `/pornstar/…`), name `.performerCardName`
(text), image `img@src`, rank `.rank_number`, counts `.videosNumber`, `.viewsNumber`.

**Channels directory:** `GET /channels?page=N` → `#allChannelsSection li.mainChannels`: link/name
`a.usernameLink[href^="/channels/"]`, avatar `.avatar img`, rank `.rank span`.

**Channels:** `GET /channels/<slug>` → title `.titleWrapper h1` (own text), subscribe button
`button[data-subscribe-url]` (`data-id`, `data-subscribed`), video list via `/channels/<slug>/videos`.


**Search autocomplete:** `GET /api/v1/video/search_autocomplete?pornstars=true&token=<t>&orientation=straight&q=<q>&alt=0`
→ JSON `{queries:[…], models:[{slug,name,…}], categorySuggestion:[], albums:[] …}` (`fixtures/search_autocomplete.json`).

## 4. Video page `GET /view_video.php?viewkey=<vkey>`

| Field | Source |
|---|---|
| streams, duration, title, vertical, thumb sprites | inline JS `var flashvars_<videoId> = {…};` (JSON object) |
| title | `h1#videoTitle span` (fallback `flashvars.video_title`) |
| views | `.ratingInfo .views .count` |
| added (relative) | `.ratingInfo .videoInfo` ; exact date: `ld+json uploadDate` |
| likes / dislikes / favourited | `WIDGET_RATINGS_LIKE_FAV` JSON: `currentUp`, `currentDown`, `isFavourite`, `token`, `isPremium` |
| categories | `.categoriesWrapper a.item` |
| tags | `.tagsWrapper a.isTag` (text), link `/video/search?search=…` |
| pornstars | `.pornstarsWrapper a.pstar-list-btn` (`data-id`, `href`, text) |
| uploader | `.video-detailed-info .userInfo .usernameWrap` (`data-type=channel\|user\|model`, `data-channelid`), name/link `a` |
| comments | `#cmtContent .commentBlock`: user `.usernameWrap a.usernameLink`, date `.date`, text `.commentMessage > span`, votes `.voteTotal` |
| comment count | `#cmtWrapper h2 span` "(N)" |
| related | `#relatedVideosListing`, `#recommendedVideosListing` (same item parser) |
| playlists with the video | `#under-player-playlists li#playlist_<id>` (up to four) |
| spoken languages | `.langSpokenWrapper a[href*=/language/]`; the site mostly doesn't know |
| heat line | `flashvars.hotspots`: how often each five seconds were watched, empty where the site shows none |
| chapters | `flashvars.actionTags` = `"Name:second,Name:second"`, empty for most amateur videos |
| closed captions | `flashvars.closedCaptionsFile` = `/video/caption/<id>?language_id=1&caption_type=0` (absent on most videos), `flashvars.captionType` (0 seen; what 1 means is not known). The file is served as `text/vtt` but is written as SRT |
| other people in it | `.pornstarsWrapper a.pstar-list-btn` (pornstars and models besides the uploader) |
| VR | `vrProps = {"enabled":true,"projection":3,"stereoSrc":true,"stereoType":1}`: projection 2 = 360°, otherwise 180°; without `stereoSrc` one picture for both eyes, else stereoType 1 and 3 = left/right, 2 and 4 = top/bottom |
| clip editor | `CLIPS_DATA = {videoId, videoTitle, videoDuration, isVertical, phIntroLength, bypassPhIntro, showClipEditor, token}`, only where the uploader allows clips (§15) |
| premium/locked | `VIDEO_SHOW.isPremium`, `VIDEO_SHOW.locked`, `flashvars.video_unavailable`, `video_unavailable_country` |

`&t=<seconds>` in the address starts the video there.

### Streams (`flashvars.mediaDefinitions`)

```json
{"group":1,"height":1080,"width":1920,"defaultQuality":false,"format":"hls","quality":"1080",
 "videoUrl":"https://hv-h.phncdn.com/hls/…/1080P_4000K_<id>.mp4/master.m3u8?h=<sig>&e=<expiry>&f=1",
 "segmentFormats":{…}}
{"format":"mp4","quality":[],"remote":true,"videoUrl":"https://www.pornhub.com/video/get_media?s=…&v=…&e=0&t=…"}
```

* One HLS entry per quality (240/480/720/1080). Each `master.m3u8` → `index-v1-a1.m3u8` → fMP4 segments
  (`init-v1-a1.mp4`, `seg-N-v1-a1.m4s`).
* **Signed and expiring:** `e` = Unix expiry = page load time + **3600 s**; `h` = signature. Expired links
  must be refreshed by re-fetching the video page (the extractor exposes `expiresAt`).
* CDN requests carry `Origin`/`Referer: https://www.pornhub.com/` and the same User-Agent. No cookies needed.
* **✔ `get_media`** (mobile capture): `GET` the `mp4` definition's `videoUrl` → JSON array
  `[{height,width,defaultQuality,format:"mp4",quality:"240",videoUrl:"https://em.phncdn.com/…/240P_1000K_<id>.mp4?validfrom=…&validto=…&ip=…&hash=…"}]`.
  These MP4 URLs are signed **and bound to the client IP**. The app uses them for downloads, for TVs and when HLS fails.
* Orientation: `flashvars.isVertical` is `"false"` on normal videos but **`null` on vertical ones** (missing-things
  page 19). The reliable signal is the definitions' `width`/`height` (1080×1920).
* **Seek-bar thumbnails:** `flashvars.thumbs` = `{samplingFrequency, urlPattern, thumbWidth, thumbHeight, format:"5x5"}`;
  `urlPattern` has `{N}` sprite placeholders, each sprite is a 5×5 grid, one frame every `samplingFrequency` s. Clips also
  carry the finished addresses in `spritePatterns`; the app takes those first.
* Watch tracking (ignored): `POST /utils/reportTimeWatched`, `flashvars.viewedRequestURL`, `/svvt/add`.

## 5. Write actions

| Action | Request | Body | Response | Status |
|---|---|---|---|---|
| Favourite toggle | `POST /video/favourite` (`Content-Type: application/json`) | `{"toggle":"0"\|"1","id":<videoId>,"token":"<t>"}` — `toggle` is the **wanted** state (`1` → add, `0` → remove; video-show-mobile.js sends `isFavourite ? "0" : "1"`) | `{"action":"add"\|"remove","success":"true",…}`: `action` is the button's NEXT action, so `remove` = now a favourite | ✔ |
| Watch later | `POST /api/v2/playlist/video_add_watchlater` (JSON) | `{"vid":"<videoId>","vtype":1,"token":"<t>"}` | `{"video_count":N,"toaster":{…}}` | ✔ |
| Rate | `POST /api/v1/video/rate?token=<t>` (JSON) | `{"id":…,"vkey":…,"current":<count>,"value":1\|0,"token":…}` | `{"id":…,"value":"<vote>\|<likes>\|<dislikes>","msg":"Thanks!"}` . Nearly every rating is answered 429 with the "Down for Maintenance" page, in a browser too, but is **taken anyway**: the video is among the liked ones afterwards (checked live). So after a 429 the app looks there; a dislike shows nowhere (`userVotedVideoDetail` stays `-1` on every page) and counts as sent | ✔ |
| Subscribe channel | `POST /channel/subscribe_add_json?id=<id>&token=<t>` / `subscribe_remove_json` | empty | `{"success":"PASS","message":…}` | ✔ |
| List favourites | `GET /users/<username>/videos/favorites` | | HTML, `#moreData` | ✔ |
| List own playlists | `GET /users/<u>/playlists` | | HTML: `ul.user-playlist[id]` sections except `#playListHeaderSection`; item `li[id^=playlist_]`, title `.thumbnail-info-wrapper .title a`, count `.playlist-videos .number span`, `#privatePlaylistSection` = private | ✔ |
| Playlist videos | `GET /playlist/<id>` | | HTML `#videoPlaylist` (also JSON `GET /api/v2/playlist/<id>/videos?token=&vid=` → `{pagination:{currentPage,nextPage},videos:[{id,vkey,title,duration,xSmallThumbNew,premium,isPaidView,…}]}`) | ✔ |
| Create playlist | `POST /api/v2/playlist/create` (JSON) | `{"title","tags":["a","b"],"description","status":"private"\|"public","token","vid":<first video>,"vtype":1}` | the new playlist `{id,title,status,videoCount,urlThumbnails,…,"success":1}` | ✔ |
| Add to playlist | `POST /api/v2/playlist/video` (JSON) | `{"pid":"<id>","vid":"<videoId>","vtype":1,"token"}` | `{"video_count":N,"toaster":{…}}` | ✔ |
| Watch later list | `GET /api/v2/playlist/videos_watchlater?token=<t>` | | same JSON as playlist videos | ✔ (mobile) |
| Remove from Watch later | `DELETE /api/v2/playlist/video_remove_watchlater?token=<t>&vid=<videoId>&vtype=1` (XHR) | – | `{"success":1,"toaster":{…}}` | ✔ (3-deleting-a-video-from-watch-later.har) |
| Unlike | `GET /likedvideos/delete?id=<videoId>&type=video` (XHR, referer `/likedvideos`; URL from `LIKED_VIDEOS.deleteLikedVideoUrl`). Rating the video again is answered 429 | – | `{"success":true}` | ✔ (4-unliking…har) |
| Remove from the watch history | `POST` the address in the video's `removeProfileItem(…)` on `/users/<u>/videos/recent`: `/api/v1/video/remove_box?vkey=<vkey>&t=p&token=<t>` | empty | not recorded, the page itself ignores it. There is no way back | ◐ |
| Edit playlist | `PUT /api/v2/playlist/<id>/update?token=<t>` (JSON), URL from the page's `playlistUpdateUrl` | always the whole form: `{"id","token","tags":"a\|b","title","description","status":"private"\|"public"}` (the desktop page also sends `videosToDelete` and `orderedItems`; the mobile drawer omits them) | `{"success":1,"message":"Success!","toaster":{…}}` | ✔ (desktop only) |
| Delete playlist | `DELETE` the page's `playlistDeleteUrl` (`/api/v1/playlist/<id>/delete?token=`), XHR | – | the page navigates away before the answer arrives | ✔ request captured (1-deleting-a-playlist.har) |
| Remove a video | `DELETE <playlistActionBaseUrl><pid>/video_remove/<vid>?token=<t>&vtype=1` (XHR) | – | `{"success":1,"toaster":{"message":"Removed from <title>"…}}` | ✔ (2-deleting-a-video-from-a-playlist.har) |
| Remove the watched videos | `DELETE` the page's `ajaxRemoveWatched` = `/api/v2/playlist/<id>/playlist_empty_watched?token=<t>` | `{"pid","token"}` | `{"success":1,…}` | ✔ (live, own private playlist) |
| Remove all videos | `DELETE` the page's `removeAllVideosFromPlaylist` = `/api/v2/playlist/<id>/playlist_empty?token=<t>` | `{"pid","token"}` | `{"success":1,…}` | ✔ (live, own private playlist) |

The site creates a playlist together with its first video, so the app creates playlists from the video page.

Editing only exists on the **desktop** playlist page (`#js-editPlaylistTitle`, `#js-editPlaylistDescription`,
`#js-status` = `private_albums`/`public_albums`; tags only in `[data-context-tag]` as `a,b`). The form is on everybody's
playlists; only the owner gets the button that opens it, `#js-editPlaylistTrigger`. The mobile site has no edit UI. The
app reads every URL from the page, never builds them itself. Watch later has its own page, `/playlist/watchlater`, with
the addresses for removing; there the body is only `{"token"}` ◐.

Playlist error codes from page config: `-13` video not active, `-14` already in playlist.
Playlist rules: title ≥ 3 chars, ≥ 2 tags of 3 to 20 chars.

### Category include / exclude filter (listing pages)

From the site's `filters_core.js` (`_appendLegacyCategories`, `_appendExcluded`, `_appendCommonParams`) and captured URLs:

* The menu is in every desktop listing page: `li.categoryItem[data-value][data-name]` (id, slug) with a `label`;
  the exclude list is `ul[data-maxcombo="10"]`. Parsed by `FilterCategoriesParser` (fixture: 116 categories).
* Two included categories → `/video/incategories/<slug>/<slug>` (captured: `/video/incategories/anal/18-25?p=homemade&max_duration=20`;
  the captured order is the order picked, not sorted). One → `/video?c=<id>`.
* Excluded → `exclude_category=<id>-<id>-…` (up to 10). The script does not add it to text searches.
* Then `p`, `o`, `t`, `min_duration`, `max_duration` as usual. `/video`, one category and several take all of them; `t`
  only counts with `o=mv` and `o=tr` (tried in the phone layout, signed out, 2026-12-28).

### Periods (`t`)

`t` today, `w` this week, `m` this month, `y` this year, `a` all time. A list without `t` has a period of its own, which the
heading of the page names (compared signed out, 2026-12-28):

| List | Without `t` | Takes |
|---|---|---|
| `/video`, a category, several: `o=mv` | this week | `t w m y a` |
| the same with `o=tr` | this month | `t w m y a` |
| `/video/search?o=mv\|tr` | all time | `t w m y a` |
| `/gifs`, `/gifs/search`: `o=mv` | this week | `t w m a`; `y` shows today's |
| the same with `o=tr` | this month | `t w m a` |
| `/playlists` (the most viewed) | this month | `t w m a`, with `o=mv` |
| `/playlists?o=tr` | all time | `t w m a` |
| `/pornstars` (the most popular) | this month | `w m a`; `a` is this **year** here |
| `/pornstars?o=mv` | all time | `t w m a` |

The site offers it for no other order.

## 6. Images and preview clips

* Thumbnails: `pix-fl.phncdn.com` / `pix-cdn77.phncdn.com` image proxy, served as **image/jxl** to Chromium
  (Accept-dependent). Android does not decode JPEG XL before API 34+ natively in all paths, so the app sends
  `Accept: image/webp,image/jpeg,*/*` for images. Signed (`hdnea=st~exp~hmac` valid 24 h, or `hash`+`validto`).
* **Preview clips (hover):** no request fires on hover for metadata; the clip URL is already in the list
  markup (`data-mediabook`), e.g. `https://kw.phncdn.com/…/180P_225K_<id>.webm?hdnea=…` (valid 1 h,
  `Cache-Control: max-age=7776000, immutable`). Hovering just loads that URL (HTTP 206 range request).
* **How long they last (2026-12-28):** the end stands in the address (`validto=` or `exp=`), 30 to 60 minutes after a
  desktop page was loaded. After it the CDN answers **472**. The **phone pages** (`data-webm`) come out of a cache of the
  site, so most addresses in them have ended before the page arrives, some by days: `/video?o=ht` 1 of 41 valid,
  `/video?page=2` 0 of 53, a category 6 of 45; Home, search and profiles were fresh. The desktop page of the same list has
  the same videos with valid addresses. So `PreviewAddresses` asks for that page (`DesktopLists`) when a preview is wanted
  whose address has ended. Home shows other videos each time; a video that is gone from it is looked up on its uploader's
  page (11 of 14 found). A video's own page doesn't name its preview.
* Avatars/static: `ei.phncdn.com`, `es.phncdn.com` (unsigned).

## 7. Filtered content (ContentFilter)

| Type | Marker | Where |
|---|---|---|
| Premium-only video | `i.premiumIcon` inside the item (`data-title="Premium Video"`) | search: 3 items in `#bottomVideos` (outside the main results); `ul.premiumStyle` row on category pages |
| Premium gateway item | `.phimage[onclick*=triggerGatewayModal]` or `[data-target=_blank]` / `rel=nofollow` on the thumb wrapper | lists |
| Premium search promo | `data-entrycode="VidPg-premVid-SearchPage"` | search |
| Paid/locked video page | `VIDEO_SHOW.isPremium==1`, `VIDEO_SHOW.locked`, `saleVideo`, `WIDGET_RATINGS_LIKE_FAV.isPremium` | video page → `PaidContent` error |
| External/affiliate link | item whose link is not on `pornhub.com` (`/view_video.php`), or links with `target=_blank` + `rel=nofollow` to other hosts (`livesex`, `Spicevids`, `mainhub`) | everywhere |
| Ads (in-list slots) | `li.js_promoItem` containing `ins.adsbytrafficjunky` (classes `tjListItem`, `videoSearchTjAd1`, `js-nativeTjVideoGrid`) — sit **inside** the result `<ul>`s, filled by JS from `/_xa/ads_batch`; the HTML only has the empty slot | all lists, related/recommended |
| Ads (player) | `flashvars.adRollGlobalConfig`, `pauseroll_url`, `postroll_url` | ignored |
| Upsell banners | `.premiumWrapper`, `.gatewayWrapper`, `#gateway-modal`, `.removeAdLink`, `.Modal_*_premium`, `a.gtm-event-header-paidtabs` | page chrome, never parsed |
| Header dropdown items | `#hottestMenuSection`, `#recommMenuSection` | ignored (not a result) |
| Fan-only / PPV | doesn't exist on this site (a separate site has it); the filter's `ppv`/`fanOnly` class hook is a harmless leftover | – |
| Ad-gate links | `a[href*="/interstitial"]` (mobile shows a full-screen ad page between video clicks), `a[href*="/_xa/"]` | lists |
| Paid items in JSON lists | `premium:"1"`, `isPaidView:1`, non-empty `showLock` | playlist / watch-later JSON |

**Pages the app shows.** Nearly everything is read and drawn by the app itself. A page of the site is shown only where
nothing else will do, in a WebView: signing in when the site asks for a code or a captcha, Google, X and Discord
(`login/`), the forgotten password, and through `ui/web/SitePage.kt` the settings behind a captcha, content preference,
voting in a contest, reporting, one's own comments, support and the legal pages. Two layers guard the WebView:
1. `WebGuard` and `RequestFilter`: only the site opens as a page, and a page loads its parts from an **allowlist** of
   hosts (`pornhub.com`, `phncdn.com`, Google reCAPTCHA hosts). While signing in with Google, X or Discord that
   company's hosts are allowed too (listed in `SignInProvider`). Everything else is blocked, including the
   ad/cam/affiliate hosts seen in the captures (`trafficjunky.*`, `adtng.com`, `tsyndicate.com`, `etahub.com`,
   `afterreel04.com`, `createporn.com`, `fancentro.com`, `mainhub.com`, `pornhubpremium.com`, analytics). The site's own
   `/_xa/`, `/_xd/`, `/interstitial`, `i.pornhub.com/_i` and similar paths are blocked too.
2. `FilterEngine`: uBlock Origin's default list set (uBO filters, privacy, badware, quick fixes, EasyList, EasyPrivacy,
   Peter Lowe), downloaded at runtime and refreshed weekly. It applies network rules and the site's cosmetic rules
   (e.g. `pornhub.com##.js_promoItem`).

`window.open` is disabled, so pop-ups and pop-unders can't open. Only the sign-in with Google, X or Discord gets its one
window, for `/sso/…` and that company's pages. The WebView sends the phone's own User-Agent without the WebView mark
(`; wv`): `/content-removal` and the other forms are laid out for a phone only with a phone browser's name (live,
2026-12-28). A page starts with the cookies of the account; what it hands back is in §1.

`data-entrycode="VidPg-premVid"` is on **every** normal item and is *not* a premium marker.

## 8. Other observed endpoints (not used)

* Ads, analytics, chrome: `/_xa/*`, `/_xd/*`, `i.pornhub.com/_i`, `/interstitial`, `/front/menu_all_cached` (header
  menu), `/manifest.json`, `/api/v1/video/category_tracker`, `/utils/reportTimeWatched`, `/shorties/analyticsData`,
  `/svvt/*`, cookie consent.
* Account and community pages the app doesn't cover: `/user/edit`, `/user/hover`, `/user/discover` (leads to the lists
  in §15), `/notifications` (the app asks `notifications_mini`), `/api/v1/stream/count_top` (how many entries are new
  since the page was opened), `/user/stream_*` (forms for a post with a video, album, playlist or GIF),
  `/user/choose_video` (the GIF maker's own list of videos), `/comment/users_lookup` (names for `@` in a comment),
  uploads, model sign-up, Premium purchase.
* Lists the app doesn't show: `/users/<name>/subscribers`, `/awards`, the
  RSS feeds `/feed/<slug>`; the site's blogs `/insights` and `/sex`. A search for playlists (`/playlists/search`) and a
  member's channels (`/users/<name>/channels`) don't exist: 404.
* Counts that add nothing: `/getvideocountresultfilters` (a bare number, 20000 in every capture),
  `/api/v1/playlist/count`, `/api/v1/comment/count` (the pages already say it).
* Like and favourite of a **clip** (`WIDGET_RATINGS_LIKE_FAV` with `controller: "compilations"`): the calls are in the page,
  their answers were never captured, so the app doesn't offer them.

## 9. 18+ disclaimer

* Shown by page JS when `#js-ageDisclaimerModal` exists and the cookie `accessAgeDisclaimerPH` is missing
  (`(document.getElementById('js-ageDisclaimerModal') && !getCookie('accessAgeDisclaimerPH'))`).
  A second variant uses `#age-verification-wrapper` + cookie `age_verified`, and `#mandatoryDobFlag`.
* No network request is tied to accepting it; it is a client-side cookie only.
* The site's own "Enter" sets the cookie to `2`. Without the cookie, **or with `1`**, the server sends the phone pages with
  `<body class="blurredAVModal">` (`filter: blur(25px); opacity: 0.6`), and with `1` its script asks nothing, so the page
  stays blurred for good (2026-12-28).
* The extractor parses HTML and never renders it, so the modal is irrelevant. For the pages it shows (§7) the app
  sets `accessAgeDisclaimerPH=2` on `.pornhub.com` before loading, only after the in-app 18+ confirmation has been given.
  Nothing of the question is hidden: if the site asks all the same, the user answers it there. (Real ID-based age
  verification is out of scope; if a region requires it, the extractor reports `GeoBlocked`.)

## 10. Desktop vs mobile

The layout follows the cookie `platform` (`pc` or `mobile`), not the User-Agent (§12). The mobile one uses different
markup: list pages have no `li.pcVideoListItem` but the items of §13, related lists are
`#relatedVideos`/`#recommendedVideos`, and there is an interstitial ad page (`/interstitial?viewkey=…`) between video
clicks. The video page still has `flashvars_<id>`. The extractor sends a desktop UA and `platform=pc`, and asks for the
mobile layout request by request:

| Layout | Read from it |
|---|---|
| mobile, the desktop page if that fails | home, browse, category, search, `/users/<name>/videos/recent` |
| mobile | hottest of a country, the subscriptions' new videos, `/playlists` and favourite playlists, GIFs, albums and photos, `/shorties` |
| desktop | video page, recommended, favourites, liked videos, own playlists and every playlist's page, pornstars and channels with their search, profiles and their tabs, clips, community, messages, contests, settings |

Mobile lists have the larger pictures (480×270); GIFs, photos and Shorts were captured there first. `get_media` (§4) and
the watch-later JSON (§5) come from the mobile capture and answer the same with `platform=pc`.

## 11. Still missing

1. Favourites/liked pagination: the account still has too few items for a second page.
2. Delete links for the user's older comments: only comments posted in the app's session carry one.
3. Answers to like / favourite of a clip, and what the site shows after a dislike (nothing found so far).

Answered by the 2026-12-16 captures: wrong password → `{"success":"0","message":"Invalid credentials."}` (the account
has no 2FA, so there is no 2FA response); GIF favourite `POST /api/v1/gif/<id>/favourite?token=` form
`toggle=<new state>` → `{"success":1,"toggle":<new state>,"toggleNew":<next>}`; only straight and gay have a feed of
Shorts, sapphic and trans a category of them (below); there are no Trans pornstar or category lists; paid / fan-only
videos don't exist on this site (a separate site has them).

### Comments (15-comments.har, 14-other-user-pages.har)

| Action | Request | Response |
|---|---|---|
| Post | `POST form#mainCommentForm[action]` = `/api/v1/comment/add?id=<videoId>&type=Video&vkey=<n>&token=` JSON `{"comment":…}` | `{"status":"PASS","id":"<uuid>","deleteLink","voteUp","voteDown",…}`, else `statusMessage` |
| Reply | the comment's Reply button `onclick="reply('/api/v1/comment/add?…&parent=<uuid>&…')"`, same body | `PASS` with `"id":0` and empty links |
| Vote | `POST <button.thumbsUp[data-ratingurl]>` JSON `{"current"?,"type":"Video","value":1\|0,"itemId":"<videoId>","token"}`; the same vote again takes it back | `{"success":1,"value":"<vote>\|<up>\|<down>"}` |
| Delete own | `DELETE <deleteLink>` JSON `{"type":"Video"}` | `{"success":1}` |
| All comments | `POST /comment/show?id=<videoId>&popular=0\|1&what=video` (XHR) | HTML with **all** comments; the video page itself holds only the first dozen. The mobile `/comment/get_comments?page=1` answers the same list, further pages only repeat it |
| Report | `POST /api/v1/comment/report` form `id=<uuid>`, `type`, `report_type`, `token`; the types are in `FLAG_COMMENT_DATA.flagCommentTypes`: 1 spam, 11 minors, 21 hate, 31 harassment, 41 terms | ◐ from the script, never sent |

GIFs, photos and playlists have comments too: `what=gif`, `photo` or `playlist` for the list (live, 2026-12-27), and
`type=Gif`, `AlbumPhoto` or `Playlist` in everything that is sent, posting with
`/api/v1/comment/add?id=<id>&type=<type>&token=` ◐. Comments on an entry of a feed: §15.

### Profiles (13-model-pages-and-channel-pages.har, 14-other-user-pages.har)

* Pornstars and models: `/videos?o=mv|tr|lg` (no `o` = most recent); channels `/videos?o=vi|ra`.
* Bio in `.aboutMeSection` (heading "About <name>"), facts in `.infoPiece` ("Gender: Female"), both on the videos
  page; channels have `.cdescriptions`.
* Plain users `/users/<name>`: name in `.profileUserName > a`, subscribers in `.subViewsInfoContainer`, subscribe
  button `button[data-subscribe-url=/user/subscribe_add_json?id=&token=]`; their list is `/users/<name>/videos/favorites`.
* Tabs used by the app: users → `/playlists` (`#publicPlaylistSection`), `/subscriptions` / `/pornstar_subscriptions` /
  `/channel_subscriptions` (`ul#moreData` cards); pornstars → `/videos/upload`, `/gifs/video` (`ul#moreData.gifs`),
  `/stream` (`section.feedItemSection`: `.feedInfo` line + videos or people); models → `/gifs`
  (`ul#fromVideosGifsSection`), `/stream`, `/achievements` (`ul.achievementsUl`, CSS-sprite badges). On the account's
  own profile `/achievements` lists all there are, its own ones are at `/myachievements`.
* The three subscription lists have orders, `?orderby=`: `recent_subscribers`, `recent_logins`, `recent_users` (members);
  `recent_subscriptions`, `alphabetical`, `number_of_videos` (pornstars); `recent_subscribers`, `channel_rank` (channels).
* A profile links exactly the pages it has, so the app's tabs follow those links (`Channel.sections`): `/videos`,
  `/videos/upload`, `/clips`, `/playlists`, `/gifs`, `/photos`, `/stream`, `/achievements`, users also `/videos/recent`.
* Clips `/clips`: `li.profileBoxClip` / `.verticalVideoBox` → `/view_clip.php?viewkey=p<hex>` (length in `.time` or
  `var.duration`). `/clips` has only its portrait clips in such boxes (about 10 of 60 on a page); the others are a plain `li`
  in a second `ul.clipsListing`, with `.clipperInfo` and an HLS preview. The clip page is a video page with its own `flashvars_` (HLS only; an earlier `flashvars_` script holds
  just `nextVideo`), `link_url` + `video_title` = the full video. Its actions belong to another controller (§8).
* Photos `/photos/public` (the plain `/photos` page mixes public, private and favourite albums): album cards as in §12;
  a pornstar without albums answers 404. `/users/<name>/videos/recent[?page=N]` = watch history, also of other users.
* Shorts of an uploader: `POST /shorties/userProfile {id, type: "Mpp"|"Cpp", token}` → `{videoList:[{title, imageUrl, link,
  duration, vkey}], subscribersNumber, videoCount, …}`. `id` = the profile's `data-user-id`, or the `data-id` of the
  subscribe button on model and user pages; channels are `Cpp`.
* Shorts uploader subscribe: `POST /shorties/userSubscribeAdd|userSubscribeRemove?id=<entityId>&token=`
  (X-Request-Token, JSON accept) → `{"success":"PASS",…}`; the item's `isSubscribed` gives the state. Items with
  `entityType: "Cpp"` belong to a channel: `channelSubscribeAdd|channelSubscribeRemove`.

### Straight / Gay / Sapphic / Trans per section

Checked live on 2026-12-23. The app loads the straight section where a part has none and says so above the page
(`Segment.supports`, `SegmentNotice`). The listing filter's categories come from `<prefix>/video`.

| | Straight | Gay | Sapphic | Trans |
|---|---|---|---|---|
| Home | `/` | `/gayporn` | `/lesbian` | `/transgender?page=N` |
| Videos, search, recommended, pornstars, categories, channels | `/…` | `/gay/…` | `/lesbian/…` | – |
| Playlists | `/playlists` | `/gay/playlists` | `/lesbian/playlists` | `/transgender/playlists` |
| GIFs | `/gifs` | `/gay/gifs` | `/lesbian/gifs` | `/transgender/gifs?page=N` (no sorting; its own "next" link wrongly leads to `/gifs`) |
| GIF search | `/gifs/search` | `/gay/gifs/search` | `/lesbian/gifs/search` | `/transgender/gifs/search` |
| Photos (browse, `?o=`, `?search=`) | `/albums/female-straight…` | `/albums/gay` (`/gay/albums` is a 404; the app starts with `/albums/gay-male`) | `/albums/female-lesbian` | `/albums/female-straight-transgender` (the app starts with `/albums/transgender`) |
| Shorts | `/shorties` | `/gay/shorties` | a category: feed `/shorties/tag/Lesbian?type=category` | a category: `/shorties/incategories/Transgender` (linked from the home page), feed `/shorties/tag/Transgender?type=category` |

## 12. GIFs, photos and Shorts

Source: `captures/shorts-gifs-photos-3.har` (re-export with the Doc filter) and, for one Shorts tag feed,
`captures/www.pornhub.com-shorts-gifs-photos.salvaged.har`. Request formats come from the captures and from the
site's own scripts (`gif-view-mobile.js`, `album-show_image-mobile.js`, `shorties-mobile-base-external-link.min.js`).

**Markup.** These pages were captured with `platform=mobile`, and the layout follows that cookie, not the user
agent (an iPhone-UA capture and a desktop-UA capture give identical markup). There is no desktop capture of the
GIF pages, so the extractor fetches these pages with `platform=mobile` (`CookieOverrideInterceptor`, marker
header `X-Phm-Platform`, rewritten in the Cookie header and never sent; `X-Phm-Country` does the same for the country of
§15). The cookie jar never stores a site-set `platform` cookie, so everything else stays on `platform=pc`.

| What | Request | Parsed from |
|---|---|---|
| GIF list | `GET /gifs[?o=mv\|tr][&t=…][&page=N]` (periods: §5) | `ul.gifs > li#gif<id> > a[href=/gif/<id>]`, clip URLs on `[data-mp4][data-webm][data-jpg]`; pages are `li.page_number` links (no `page_next`) |
| GIF search | `GET /gifs/search?search=<q>[&o=mr\|mv\|tr][&t=…]` | same list (`#gifsSearchResults`); under `/transgender` it finds the same GIFs as `/gifs/search` |
| Favourite GIFs of a member | `GET /users/<name>/gifs/favorites[?page=N]` | `ul#moreData.gifs`, desktop layout. Profiles have about 50 GIFs a page and `button#moreDataBtn` for more, on every page; after the last one there is no list (signed out, 2026-12-28) |
| GIF page | `GET /gif/<id>` | `.js-mainGif[data-mp4]`, `section.userContentInfo` (views, `#js-votePercent`, `.fromVideo` source link + `.tstamp`, `a.tagItem`, `.tagDetails` creator), `#relatedBlock a.gifItem` (empty on current pages: `#thumbSliderWrapper a.gifItem` has the related ones), `var GIF_VIEW = {favUrl, isFav, …}` |
| GIF rate | `POST <data-vote-url>` form `value=1\|0&current=<that button's data-current>` | `{"success":1,"value":"<vote>\|<likes>\|<dislikes>"}` |
| GIF favourite | `POST GIF_VIEW.favUrl` form `toggle=1\|0` (captured 2026-12-16, §11) | answer's `toggle` = new state |
| Album directory | `GET /albums`, sorts `/albums/female-straight?o=mr\|mv\|tr`; `verified=1`: only by verified members, also in a search | `li#albumphoto<id>` (mobile: `img`, `a.albumInfoTitle`, `.photos`, `.rating`; desktop: `[data-bkg]`, `.title-album`, …) |
| Photo search | `GET /albums/female-straight-uncategorized?search=<q>[&o=…]` (autocomplete-search.js) | same |
| Album | `GET /album/<id>` | `#albumWrapper`: `#pageTitle`, `a.usernameLink`, `.tagsContent .tags a`; photos `ul.albumList a.albumPictures[href=/photo/<id>][data-bkg]` |
| Photo | `GET /photo/<id>` | `.centerImage img[data-image]`, `.navArrow.arrowLeft/.arrowRight`, `#pageTitle a[href=/album/…]`, `var ALBUM_SHOW_IMAGE = {photoId, isFavorite, favoriteUrl, favoriteUrlRemove, rateUp, rateDown, currentUp, currentDown}` |
| Photo rate | `POST ALBUM_SHOW_IMAGE.rateUp` form `value&current` | as GIF rate |
| Photo favourite | empty `POST favoriteUrl` / `favoriteUrlRemove` | `{"success":1,"message":"Successfully added to favourites"}` |
| Favourite photos | `GET /users/<name>/photos/favorites` | `ul.albumList` photo tiles |
| Shorts token | `GET /shorties`: `#shorties[data-token]`, `ddSeed = N`, `ddOffset = N`; renew with `POST /shorties/token` → `{token}` (on 403) | |
| Shorts first batch | in the `/shorties` page: `JSON_SHORTIES = insertAfterNthPosition([…10 items…], …)`; the app shows these first | same items as the feed |
| Shorts feed | `GET /shorties/get?token&offset&orientation=straight&seed`, headers `Accept`/`Content-Type: application/json`, `X-Request-Token: <token>` | `{seed, offset, videos:[…5 items…]}`. `offset` moves only with every second batch (10, 10, 20, 20, 30) while the items keep changing, so an unchanged offset is not the end |
| One Short | `POST /shorties/getVideo {token, vkey}` (JSON) | the item itself |
| Comments of a Short | as for videos, `what=video` | |
| Shorts tag feed | `GET /shorties/tag/<slug>?orientation&offset&type=category\|tag&token&seed` | `{seed, offset, totalCount, shortiesWatchPageData:[…]}`; items: `videoId, vkey, videoTitle, likeNumber, dislikeNumber, isFavorite, userVoteDetail, mediaDefinitions[{format:hls, height, width, videoUrl, defaultQuality}], name, profileUrl, avatar, pillsData[{name, slug, type}], type` (`ad` items skipped) |
| Shorts rate | `POST /shorties/rate?value=1\|0&current&vkey&token`, `X-SVVT: 1`; the same value again undoes it (captured: like, unlike, dislike, undislike) | |
| Shorts favourite | `POST /shorties/favourite` multipart `toggle=1\|0, vkey, token`, `X-SVVT: 1` | |

**Photos for visitors.** Without a login `ALBUM_SHOW_IMAGE.isFavorite` is `true` for every photo, signed in it is right
(live, 2026-12-28); the app takes a visitor's photo for no favourite. `isFav` of a GIF, `isFavourite` of a video and
`isFavorite` of a Short are right for visitors too. The desktop page of a photo has no `ALBUM_SHOW_IMAGE` but `$ratingUp`,
`$ratingDown`, `currentUp` and `currentDown`.

**Shorts search.** The Shorts script has no text search; the only lookups are feeds by category and by tag. Seen on
the live site, signed out, on 2027-01-02:

* `pillsData` is gone: no Short comes with tags any more, in feeds, tag feeds or `getVideo`, so the app shows no pills.
* `totalCount` says how many Shorts a feed has, `tagName` repeats the name. A tag the site does not know answers 404,
  or `totalCount: 0` together with 24 unrelated Shorts. A small feed (`totalCount` below a batch) is padded the same
  way, and its `offset` stops moving. The app shows nothing for 0 and never more Shorts than `totalCount`.
* Category and tag are different feeds: `big-dick` is 24,531 Shorts as a category and 318,655 as a tag.
* Gay categories have their own slug, `<slug>-gay` (`massage-gay`: 9); a plain slug is the straight category even with
  `orientation=gay`. Tags are shared by both orientations.
* Transgender and Sapphic are categories (`Transgender`, `Lesbian`) and a feed takes one slug, but combined tags
  exist: `trans-feet` (117), `lesbian-massage` (475).

So the app asks, in this order, until one exists (`shortSearchTags`): Straight: category `<slug>`, tag `<slug>`. Gay:
category `<slug>-gay`, tag `<slug>`. Transgender: tag `trans-<slug>`. Sapphic: tag `lesbian-<slug>`.

**More than two included categories.** The site's sidebar stops at two, but `/video/incategories/<a>/<b>/<c>…`
accepts more (found by hand on the site); the app allows up to `MAX_INCLUDE` = 6. `exclude_category` is the
excluded categories' numeric ids joined with `-` (e.g. `13-35` = Blowjob 13, Anal 35, ids from `/categories`).


## 13. Mobile lists, segments and public playlists (2026-11-21)

**Mobile list markup.** With `platform=mobile` (marker header, see §12) the public lists use
`ul.videoList > li[data-video-vkey]` with `img.videoThumb` at `rs:fit:480:270` (desktop: 320×180). The page's main list
is the `ul.videoList` with the most direct items (others are carousels: `.scrollable`,
`.modelShorties__recent__videos`). Title `.title a`, preview `a[data-webm]`, duration `.duration .time` (`.duration`
also holds the language badge), views `.views` ("3.3K Views") or `.videoViews`, uploader
`.videoUploaderBlock a.uploaderLink` (`.verified-icon` or `.ph-icon-badge-verified`). Pagination: `link[rel=next]`, on
`/subscriptions` only `div.page_next a`. Read by `MobileVideoListParser`; for which lists, see §10. `/recommended` in
mobile markup returned a captcha page, so it stays desktop. Mobile items carry no avatars.

**Segments.** Only the URL changes, no cookie or API call; the table is in §11.

**Homemade.** `p=homemade` (listing and search) also lists videos of channels and pornstars. The app drops those by the
uploader's link (`/channels/…`, `/pornstar/…`), or keeps only verified amateurs, or shows the list as it is: a setting
(`HomemadeRule`).

The Shorts script decides the orientation as `location.href.includes("gay") ? "gay" : "straight"`
(`shorties-mobile-base-external-link.min.js`, `getUrl` / `fetchTagFeed`).

**Public playlists** (`www.pornhub.com-playlists*.har`):

| Action | Request | Response |
|---|---|---|
| Directory | `GET /playlists[?o=mv\|mr\|tr][&t=t\|w\|m\|a][&page=N]` (period with `o=mv` or `o=tr`, all segments; captured 2026-12-16); segments `/gay/playlists`, `/lesbian/playlists`, `/transgender/playlists` | cards `div.playlistWrapperUpdated` |
| Count | `GET /api/v1/playlist/count[?t=…\|segment=gay\|lesbian\|transgender]` (X-Requested-With) | `{count}` |
| One playlist | `GET /playlist/<id>` (first chunk; `var lazyloadUrl`, `"video_count"`), `GET /playlist/viewChunked?id&token&page` (the site's lazy load and the app's page 2 onwards: page 1 shows 36, each chunk 40 cards, an empty one is the end), `GET /api/v2/playlist/<id>/videos?token` (the whole playlist in one answer, without uploaders or views; the app's play queue) | HTML / `{pagination, videos}` |
| Favourite | `POST /api/v1/playlist/favourite_add` JSON `{pid, token}`, `pid` a **number** (a string → 400 "Wrong data format") | `{success, toaster}` |
| Unfavourite | `DELETE /api/v1/playlist/<id>/favourite_remove?token=…` JSON `{pid, token}`. For a playlist that is no favourite the site has taken **another** one off the list, and its page doesn't say whether it is one: the app reads the favourites first | `{success, toaster}` |
| Rate | `POST /api/v1/playlist/rate` JSON `{pid, token, value}` (true = like) | `{id, value}` |
| User's favourites | `GET /users/<u>/playlists/favorites` | same cards |

The token is the one in the page's `playlistFavouriteRemoveUrl`.

**Directories** (live, 2026-12-23): pornstars `/pornstars?performerType=pornstar|amateur&gender=female|male|m2f|f2m&o=t|mv|ms|nv|a`;
channels `/channels?o=rk|tr|mr` (`#filterChannelsSection`) and `?o=al&l=a…z|number` (`#alphabeticChannelSection`, one letter
at a time). A plain `/channels` ends after its first 36. More filters for pornstars and the search by name: §15.

## 14. Coverage (2026-12-28)

`python3 -I tools/har_analyze.py --endpoints *.har captures/*.har` lists every page and call in the HAR captures; the
recordings of 2026-12-27 are no HARs. Everything in both is either used by the app (below) or named in §8. "Live" =
checked against the real site with `LiveSiteTest` (run by hand, see its header): **R** read, **W** changed and undone
again, – only against captured answers, or never sent.

| Page or call | `SiteApi` | Screen | Live |
|---|---|---|---|
| `/`, `/gayporn`, `/lesbian`, `/transgender`, `/recommended`, `/subscriptions` | `home`, `recommended`, `subscriptionFeed` | Home, Subscriptions | R |
| `/video`, `/video?c=`, `/video/incategories/…`, `/categories` | `browse`, `categoryVideos`, `categories`, `filterCategories` | Home chips, Explore, category filter | R |
| `/video?o=ht&cc=`, `/video/random` | `hottest`, `randomVideo` | Home → Hottest, Random video on Home and in Explore → More | R |
| The tags above the videos of `/`, `/gayporn`, `/lesbian` | `homeTags` | Home → All, Home | R |
| `/video?o=bw`, `/video?p=homemade\|professional` | `categoryVideos` | Explore → More | – |
| `/popularwithwomen`, `/hd`, `/vr`, `/interactive`, `/described-video`, `/sfw`, `/language/<slug>` | `categoryVideos` | Explore → More, languages of a video | R |
| `toggle_recommendations`, `ajax_video_not_interested`, `ajax_video_interest`, `/notInterested/manage` | `personalizedRecommendations`, `setPersonalizedRecommendations`, `setNotInterested`, `notInterestedVideos` | Home, ⋮ of a video, You → Not interested | W |
| `/video/search`, `/api/v1/video/search_autocomplete`, the search box of `/categories` | `search`, `suggestions`, `trending` | Search | R |
| `/pornstars`, `/channels` with their filters, `/pornstars/search`, `/channels/search` | `performers`, `channels`, `searchPerformers`, `searchChannels` | Explore | R |
| `/pornstar/…`, `/model/…`, `/channels/…`, `/users/…` and their pages | `performer`, `channel`, `performerVideos`, `profile*`, `userPlaylists`, `userSubscriptions` | Profile and its tabs | R |
| `/pornstar/<slug>/costars`, `/clips/by-community` | `coStars`, `communityClips` | Profile: Co-stars, Clips | R |
| `/users/<name>/videos/recent`, `/api/v1/video/remove_box` | `recentlyWatched`, `forgetWatched` | History → On the site, a user's Watched tab | R, removing – |
| `/shorties/userProfile`, `/shorties/getVideo` | `uploaderShorts`, `short` | Shorts tab, Short links | R |
| `/view_video.php`, `/view_clip.php`, `/video/get_media` | `video`, `progressiveStreams` | Player, downloads, streaming | R |
| `/comment/show`, comment `add` / `rate` / `delete` | `comments`, `shortComments`, `commentsOn`, `postComment`, `postCommentOn`, `rateComment`, `deleteComment` | Comments of videos, Shorts, GIFs, photos and playlists | R, writing – |
| `/api/v1/comment/report` | `reportComment` | Comments | – |
| `/api/v1/video/rate`, `/likedvideos`, `/likedvideos/delete` | `rate`, `likedVideos`, `removeLike` | Player, Liked videos | W (dislike –) |
| `/video/favourite`, `/users/<name>/videos/favorites` | `setFavourite`, `favorites` | Player, Favourites | W |
| Watch later list, `video_add_watchlater`, `video_remove_watchlater`, `/playlist/watchlater` | `watchLaterVideos`, `addToWatchLater`, `removeFromWatchLater`, `removeWatchedFromWatchLater` | Watch later | W (the watched ones –) |
| subscribe / unsubscribe: channel, pornstar, model or user, uploader of a Short | `setSubscribed`, `setShortUploaderSubscribed` | Player, profiles, Shorts | W |
| own playlists: create, edit, add, remove one, the watched ones or all, delete | `playlists`, `createPlaylist`, `editPlaylist`, `addToPlaylist`, `removeFromPlaylist`, `emptyPlaylist`, `deletePlaylist` (`renamePlaylist`: only in tests) | Playlists, Playlist | W |
| `/playlist/<id>`, `viewChunked`, `/api/v2/playlist/<id>/videos` | `playlistDetail`, `playlistVideos`, `playlistQueue` | Playlist, play queue | R |
| `/playlists`, favourite, rate, favourites | `publicPlaylists`, `setPlaylistFavourite`, `favouritePlaylists`, `ratePlaylist` | Explore, Playlist | W (rating –) |
| `/gifs`, `/gifs/search`, `/gif/<id>`, rate, favourite, favourites | `gifs`, `searchGifs`, `gif`, `rateGif`, `setGifFavourite`, `favouriteGifs` | GIFs | W (rating –, favourites –) |
| `/albums/…`, `/album/<id>`, `/photo/<id>`, rate, favourite, favourites | `albums`, `albumTags`, `album`, `photo`, `ratePhoto`, `setPhotoFavourite`, `favouritePhotos` | Photos | W (rating –) |
| `/shorties`, `/shorties/get`, `/shorties/tag/…`, rate, favourite | `shorts`, `shortsByTag`, `rateShort`, `setShortFavourite` | Shorts | W |
| `/clips`, `/gay/clips`, `/lesbian/clips`, `/myclips` | `clips`, `myClips` | Clips | R |
| `/clips/timeline`, `/clips/create`, `/compilations/…` | `clipFrames`, `cutClip`, `setClipCover`, `publishClip`, `deleteClip` | Clip maker, My clips | – |
| `/gifgenerator`, its `uploadUrl` and `deleteLink` | `gifSource`, `makeGif`, `deleteGif` | Clip maker → GIF | – |
| `/feeds`, `/community`, `/users/<name>/stream` | `feed`, `community`, `memberFeed`, `profileStream` | Community, Activity of a profile | R |
| vote, comment, post, share and remove in a feed | `rateFeedItem`, `commentOnFeedItem`, `writePost`, `shareToStream`, `deleteFeedItem` | Community, ⋮ of a video | – |
| `/user/search`, the lists `/user/discover/…` | `searchMembers`, `memberList` | Community → Members | R |
| `/chat/index`, `listings_for_user`, `/chat/getRequests` | `inbox`, `chat`, `messageRequests` | Messages | R |
| `threads`, `listings_for_user_more`, `send`, `delete`, `delete_notification`, `video_notification/toggle`, `/chat/updateRequests`, `/user/block` | `inbox`, `olderMessages`, `sendMessage`, `deleteConversation`, `muteNotices`, `answerRequest`, `blockMember` | Messages, blocking also on a profile | – |
| `notifications_mini`, `notifications_reset` | `notifications`, `markNotificationsRead` | Notifications | R, reset – |
| `/contest_hub` and its pages | `contests`, `contestEntries`, `hallOfFame` | Contests | R |
| `/settings`, `/api/v1/settings/save` | `accountSettings`, `saveAccountSetting` | Settings → Account on the site | W |
| `delete_sessions`, `unblock_users` | `endSessions`, `unblock` | Settings → Account on the site | – |
| the header of `/categories` | `currentUser` | Sign-in, accounts | R |
| `/front/authenticate`, `/user/logout` | `login`, `logout` | Sign-in | – |

Pages of the site shown as they are (§7), without a parser. Live checks went as far as the open page; no form was sent:

| Page | App | Screen |
|---|---|---|
| `/login`, `/sso/…` with Google, X or Discord | `WebLogin`, `SignInProvider`, `SignInBrowser` | Sign-in |
| `/front/lost_password` | `ForgotPassword` | Sign-in → Forgot password |
| `/settings/password`, `/email_address`, `/username`, `/deactivate_account`, `/content_preference` | `SitePage`, `SiteForm` | Settings → Account on the site |
| a contest's page | `SitePage` | Contests → Vote |
| `/user/comments` | `SitePage` | You → Your comments |
| a single entry of a stream, `/users/<name>/stream/<table>/<id>` | `SitePage` | Notifications, links in messages and posts |
| `/content-removal`, `/support`, `/information` | `SitePage` | Report a video, Settings → About |
| `/signup` | a tab of the browser | Sign-in → Create an account |

## 15. The site on 2026-12-27

✔ = request and answer seen, or sent by the app's own client and undone. ◐ = read from the page's script and forms, never sent.

### Addresses, languages, signed out

* 15 languages, each with its own host: `www` (en), `de fr it pt es pl nl fil ar ro`, `rt` (ru), `jp` (ja), `cz` (cs), `cn` (zh).
  Paths are the same everywhere and the login counts on all of them. Titles, categories, dates and labels are translated,
  so nothing may be read by its words. Numbers are written the same way.
* Without a login everything public works: lists, search, video pages with their streams and comments, GIFs, photos, Shorts,
  clips.

### Lists

| What | Request |
|---|---|
| Hottest of a country | `GET /video?o=ht&cc=<cc>` with the cookie `overwriteCCVal=<cc>`, in which the site's own menu keeps the country (`world` for all); without both where the site sees the visitor (`.hottestInCountry .round-flag-xx`) ✔ |
| Recommended | `GET /recommended[?o=time]`; `#recommendSwitch[checked]` = personal. Switched off, the page has no list ✔ |
| Personal on/off | `GET /recommended/toggle_recommendations?hide_recommendations=0\|1` (XHR) ✔ |
| Not interested | `POST /api/v1/recommended/ajax_video_not_interested` (back: `ajax_video_interest`) with `actionType=2`, `entityType=video`, `entityId`, `token`; the list is `GET /notInterested/manage` (XHR, header `X-Token`) ✔ |
| Random video | `GET /video/random` redirects to a video ✔ |
| Tags above the front page | `ul.trendingNowWrapper li.trendingNow > a` in both layouts of `/`, `/gayporn` and `/lesbian`; `/transgender` and `/recommended` have none. Most are searches, some a pornstar or a channel; the phone layout begins with a button for Shorts. Signed out they are those of the visitor's country ✔ (2027-01-02) |
| Being watched now | `/video?o=bw`, linked only for the straight part ◐ |
| Homemade, professional | `/video?p=homemade`, `/video?p=professional`, also below `/gay` ◐ |
| Lists of their own | `/popularwithwomen`, `/hd`, `/vr`, `/interactive`, `/described-video`, `/language/<slug>` ✔ |
| HD only | `hd=1` on `/video/search` ✔ |
| Pornstars | `/pornstars?performerType=&gender=&ethnicity=&hair=&breasttype=&cup=&tattoos=yes\|no&piercings=yes\|no&o=&t=` (periods: §5); `age=` is offered and changes nothing ✔ |
| Look up a pornstar | `/pornstars/search?search=&o=mp\|mv\|nv&page=`; plain `li` with `a.title`, rank 0 = none ✔ |
| Look up a channel | `/channels/search?channelSearch=&o=rk\|sub\|mv\|nv\|tr\|mru\|mrj&page=`; `#searchChannelsSection` ✔ |
| Who made videos together | `/pornstar/<slug>/costars?page=`, 34 a page ✔ |
| Suggested searches | on every search page, `a.gtm-event-related-searches` in both layouts ✔ |
| Trending before typing | on every desktop page, JSON in `search-list[type=trending]@search-list`, people in `[type=pornstar]` ✔ |
| Own favorites in order | `/users/<name>/videos/favorites?o=oldest\|mv\|tr\|lg`, `/users/<name>/playlists/favorites?o=tr\|playlistsByTitleAsc\|playlistsByTitleDesc` ◐ (the account has none) |
| Shorts of a part | sapphic and trans have no feed of their own, only a category: `/shorties/tag/Lesbian?type=category`, `/shorties/tag/Transgender?type=category` |
| Without nudity | `/sfw` ✔ |
| Photos | `/albums/<segments>`: `female gay lesbian male misc straight transgender uncategorized`, joined with `-` in any combination ✔ |
| GIF file | `data-gif` on the GIF's page, beside the MP4 and WebM ✔ |

### The site's own list of its pages (`/sitemap`, signed out, 2027-01-02)

`div.sitemap` with lists in lists, about 3000 links. `SiteLinks` opens in the app what has a screen there:

| Destination | In the app |
|---|---|
| `/`, `/gayporn`, `/lesbian`, `/transgender`, `/recommended` | Home, in that part of the site |
| `/video`, `/gay/video`, `/lesbian/video`, `/transgender` with `c o t cc p hd min_duration max_duration` | the list |
| `/categories/<slug>`, `/language/<slug>`, `/hd`, `/vr`, `/interactive`, `/described-video`, `/popularwithwomen`, `/sfw` with `o t` | the list |
| `/video/search`, `/gifs/search`, `/albums?search=` | the search |
| `/categories`, `/pornstars`, `/channels`, `/playlists`, `/gifs`, `/albums`, `/shorties`, also below a part | the directory, without the order, period and letter of the address |
| `/clips`, `/community`, `/contest_hub`, `/contest_hub/hall-of-fame`, `/video/random` | their screens |
| `/user/discover…`, `/user/search` | the site's page; the members are under Community |
| `/pornstars?l=<letter>`, `/gifgenerator`, `/contest_hub/viewers_choice`, `/upload/…`, `/blog`, `/insights`, `/sex`, help | no screen, the site's page |

### Clips

* `GET /clips?p=&o=&page=`, also `/gay/clips` and `/lesbian/clips` (`/transgender/clips`: 404), own ones `GET /myclips` ✔. A clip has a view key and a page like a video.
* The editor on a video page (all with the header `X-Token` of that page) ◐: pictures
  `GET /clips/timeline?video_id=&start_time=&num_thumbs=`; cut `POST /clips/create`
  `{video_id, coordinate_x, coordinate_y, width, height, start_time, end_time}` → `clip_id`;
  `POST /compilations/create {clips:[id]}` → `compilation_id`; `GET /compilations/<id>?fields=title` = the title the
  site suggests; `PATCH /compilations/<id>/update` (`clips`, `title`, `thumbnail_clip_id`, `thumbnail_offset`);
  `GET /compilations/<id>/thumbnail` → `url` of the cover; `GET /compilations/<id>/complete`, then `?fields=status`
  until it is above 0. A refusal is a 4xx with `duplicate_compilation {title, url}` or `errors [..]`. At most 180 s;
  title 10 to 115 characters.
* The editor measures in its own pixels: a wide video is 1137 across, the upright strip 354 of them; `coordinate_x` is the
  strip's left edge, `coordinate_y` its right one.
* Delete: `POST /compilations/delete {id}` with the `X-Token` of `/myclips` ◐.
* Clips members made of a pornstar's videos: `/pornstar/<slug>/clips/by-community?page=` ✔.
* GIF maker: `/gifgenerator?viewkey=` holds `GIF_GENERATE` with `uploadUrl`; `POST` there `id` (view key), `duration` (1
  to 10 s), `start`, `title` (5 to 75 characters), `tags` (at least two, joined with `|`, the words of one with `+`) →
  `{status: "PASS", id, gif, gifMax, jpgMax, deleteLink}`, else `message`. The GIF is public at once; a `GET` of
  `deleteLink` deletes it ◐.

### Community

| What | Request |
|---|---|
| Feed of who one follows | `GET /feeds?section=&page=N`; page N repeats the earlier ones (15 × N entries) ✔ |
| Feed of everyone | `GET /community?order=recent&member=&section=&content=&page=N`, real pages ✔ |
| A member's own | `GET /users/<name>/stream` (also `/model/`, `/pornstar/`), cumulative ✔ |
| Vote, comment, delete | `POST /api/v1/stream/<id>/rate`, the entry's own comment address, `DELETE` its remove address ◐. Votes and comments exist only on achievements and shared videos. A comment there is voted on with a form (`current`, `type`, `value`, `token`), not with JSON |
| Post, share a video | `POST /api/v1/user/<name>/stream_submit` with the hidden fields of `form#streamSubmit` and `table=stream_posts_users`, `title`, `content` or `table=stream_posts_videos`, `attachment=<videoId>`, `caption` → `PASS`, `BLOCKED`, `BANNED_WORDS` ◐ |
| Members | `GET /user/search?username=&gender=&orientation=&relation=&age1=&age2=&o=newest\|popular&online=1&verified=1&avatar=1&videos=1&photos=1&playlists=1&page=` ✔ |
| Lists of members | `/user/discover/`: `popular_verified_members`, `most_viewed_users`, `most_subscribed_models`, `most_subscribed_users`, `highest_rated_videos`, `best_photo_albums`, `top_commenters`, `active_posters` ✔ |
| Messages | list `POST /api/v1/chat/threads?offset=&limit=`, first page in `/chat/index`; one `POST /api/v1/chat/<user>/listings_for_user`, older `…_more/<message>` ✔; `…/send`, `delete`, `delete_notification` (the notices about one person's new videos), `video_notification/toggle` ◐ |
| Requests | `GET /chat/getRequests` ✔, `POST /chat/updateRequests` ◐ |
| Notifications | `GET /api/v1/stream/notifications_mini?offset=` ✔, `POST /api/v1/stream/notifications_reset` ◐ |
| Block | `GET /user/block?…` (XHR) ◐ |
| Contests | `/contest_hub`, `/contest_hub/viewers_choice?date=`, `/contest_hub/hall-of-fame` ✔; voting only on the page |

### What is gone

* Adding to a playlist that was deleted: `400`. Its page, and taking something out of it: `404`. A deleted video: `404` ✔.
* Uploading videos and photos is only for members of the site's model and partner programs.

### Account settings

* `GET /settings` holds everything in `js_settingsData`: a tree of tabs with `{setting, label, type, value, options}`, sessions and
  blocked members; the token is `v-settings-page[token]` ✔.
* `POST /api/v1/settings/save {settings:{key:value}, token}` ✔, `/delete_sessions {sessions:[id]}`, `/unblock_users {userIds:[id]}` ◐.
* Password, e-mail, username, content preference and deactivation want a captcha: the app shows the site's own form
  (`/settings/password`, `/email_address`, `/username`, `/content_preference`, `/deactivate_account`).

### Sign-in

* Google (Identity Services button), X (`/sso/xprovider`) and Discord (`/sso/discordprovider`) open a window that hands
  its result back to the sign-in page. In the app's window the pages of `accounts.google.com`, `api.x.com` and
  `discord.com` load (live, 2026-12-28; nobody was signed in there). Forgot password: `#passwordForm`,
  `POST /front/lost_password` with a reCAPTCHA v2 ◐.

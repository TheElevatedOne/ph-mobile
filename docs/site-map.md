# Site map (reverse-engineered from HAR captures)

Sources (all recorded 2026-11-16, logged in, desktop Chromium 157 UA unless noted):
`captures/www.pornhub.com.har` (main tour), `captures/www.pornhub.com-missing-things.har` (login, playlists, logout,
recommended, channels, vertical video, rating, comment sorting) and `captures/www.pornhub.com-mobile.har`
(same flows in mobile emulation).
Tooling: `python3 -I tools/har_analyze.py [--summary|--pages|--list|--show=REGEX] captures/*.har`
(cookie/token values are always redacted in its output).
Fixtures: `python3 -I tools/make_fixtures.py extractor/src/test/resources/fixtures captures/*.har`.

Everything in §15 was recorded on the live site on 2026-12-27 and wins over older sections where they differ. Its test
pages come from `tools/make_samples.py`, which replaces every word, name, number and picture.

Status legend: **✔ seen** in the HAR · **◐ partial** (endpoint seen in page JS config, request not captured)
· **✘ missing** (needs another capture, see the end of this file).

Parsers target the **desktop** markup (see §10 for why).

---

## 1. Session, cookies, tokens

| Cookie | Set by | Lifetime | Meaning |
|---|---|---|---|
| `il` | `POST /front/authenticate` (Set-Cookie, HttpOnly) | ~183 days | **Login cookie.** Its presence = logged in. |
| `bs`, `bsdd` | `/get-allowed-cookies`, re-issued by login | 1 year | Browser/session id (re-keyed on login). |
| `sessid` | `/get-allowed-cookies` | 1 year | Session id. |
| `ss`, `platform` | first `GET /` | 1 year / 7 days | Visitor id, `platform=pc`. |
| `fg_<hash>` | `/get-allowed-cookies` | 30 days | Feature flags. |
| `accessAgeDisclaimerPH` | client-side JS when the 18+ modal is accepted | – | Suppresses the 18+ modal (see §9). |
| `cookieConsent` | client-side JS | – | Cookie banner consent (`1`). |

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
| Site watch history | `GET /users/<u>/videos/recent` (+ `POST …/recent/ajax?o=mr&page=N` for more) | `#moreData` |
| Search | `GET /video/search?search=<q>&o=&t=&p=&page=N` | `#videoSearchResult` |
| Channel videos | `GET /channels/<slug>/videos?o=<vi|ra|da>&page=N` | `#showAllChanelVideos` |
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
| uploader | `.video-detailed-info .userInfo .usernameWrap` (`data-type=channel|user|model`, `data-channelid`), name/link `a` |
| comments | `#cmtContent .commentBlock`: user `.usernameWrap a.usernameLink`, date `.date`, text `.commentMessage > span`, votes `.voteTotal` |
| comment count | `#cmtWrapper h2 span` "(N)" |
| related | `#relatedVideosListing`, `#recommendedVideosListing` (same item parser) |
| premium/locked | `VIDEO_SHOW.isPremium`, `VIDEO_SHOW.locked`, `flashvars.video_unavailable`, `video_unavailable_country` |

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
  These MP4 URLs are signed **and bound to the client IP**. The app uses them only as a fallback when HLS fails.
* Orientation: `flashvars.isVertical` is `"false"` on normal videos but **`null` on vertical ones** (missing-things
  page 19). The reliable signal is the definitions' `width`/`height` (1080×1920).
* **Seek-bar thumbnails:** `flashvars.thumbs` = `{samplingFrequency, urlPattern, thumbWidth, thumbHeight, format:"5x5"}`;
  `urlPattern` has `{N}` sprite placeholders, each sprite is a 5×5 grid, one frame every `samplingFrequency` s.
* Watch tracking (ignored): `POST /utils/reportTimeWatched`, `flashvars.viewedRequestURL`, `/svvt/add`.

## 5. Write actions

| Action | Request | Body | Response | Status |
|---|---|---|---|---|
| Favourite toggle | `POST /video/favourite` (`Content-Type: application/json`) | `{"toggle":"0"|"1","id":<videoId>,"token":"<t>"}` — `toggle` is the **wanted** state (`1` → add, `0` → remove; video-show-mobile.js sends `isFavourite ? "0" : "1"`) | `{"action":"add"|"remove","success":"true",…}`: `action` is the button's NEXT action, so `remove` = now a favourite | ✔ |
| Watch later | `POST /api/v2/playlist/video_add_watchlater` (JSON) | `{"vid":"<videoId>","vtype":1,"token":"<t>"}` | `{"video_count":N,"toaster":{…}}` | ✔ |
| Rate | `POST /api/v1/video/rate?token=<t>` (JSON) | `{"id":…,"vkey":…,"current":<count>,"value":1|0,"token":…}` | `{"id":…,"value":"<vote>|<likes>|<dislikes>","msg":"Thanks!"}` . Nearly every rating is answered 429 with the "Down for Maintenance" page, in a browser too, but is **taken anyway**: the video is among the liked ones afterwards (checked live). So after a 429 the app looks there; a dislike shows nowhere (`userVotedVideoDetail` stays `-1` on every page) and counts as sent | ✔ |
| Subscribe channel | `POST /channel/subscribe_add_json?id=<id>&token=<t>` / `subscribe_remove_json` | empty | `{"success":"PASS","message":…}` | ✔ |
| List favourites | `GET /users/<username>/videos/favorites` | | HTML, `#moreData` | ✔ |
| List own playlists | `GET /users/<u>/playlists` | | HTML: `ul.user-playlist[id]` sections except `#playListHeaderSection`; item `li[id^=playlist_]`, title `.thumbnail-info-wrapper .title a`, count `.playlist-videos .number span`, `#privatePlaylistSection` = private | ✔ |
| Playlist videos | `GET /playlist/<id>` | | HTML `#videoPlaylist` (also JSON `GET /api/v2/playlist/<id>/videos?token=&vid=` → `{pagination:{currentPage,nextPage},videos:[{id,vkey,title,duration,xSmallThumbNew,premium,isPaidView,…}]}`) | ✔ |
| Create playlist | `POST /api/v2/playlist/create` (JSON) | `{"title","tags":["a","b"],"description","status":"private"|"public","token","vid":<first video>,"vtype":1}` | the new playlist `{id,title,status,videoCount,urlThumbnails,…,"success":1}` | ✔ |
| Add to playlist | `POST /api/v2/playlist/video` (JSON) | `{"pid":"<id>","vid":"<videoId>","vtype":1,"token"}` | `{"video_count":N,"toaster":{…}}` | ✔ |
| Watch later list | `GET /api/v2/playlist/videos_watchlater?token=<t>` | | same JSON as playlist videos | ✔ (mobile) |
| Remove from Watch later | `DELETE /api/v2/playlist/video_remove_watchlater?token=<t>&vid=<videoId>&vtype=1` (XHR) | – | `{"success":1,"toaster":{…}}` | ✔ (3-deleting-a-video-from-watch-later.har) |
| Unlike | `GET /likedvideos/delete?id=<videoId>&type=video` (XHR, referer `/likedvideos`; URL from `LIKED_VIDEOS.deleteLikedVideoUrl`). Rating the video again is answered 429 | – | `{"success":true}` | ✔ (4-unliking…har) |
| Rename playlist | `PUT /api/v2/playlist/<id>/update?token=<t>` (JSON), URL from the page's `playlistUpdateUrl` | `{"id","token","tags":"a\|b","title","description","status":"private"\|"public"}` (the desktop page also sends `videosToDelete` and `orderedItems`; the mobile drawer omits them) | `{"success":1,"message":"Success!","toaster":{…}}` | ✔ (desktop only) |
| Delete playlist | `DELETE` the page's `playlistDeleteUrl` (`/api/v1/playlist/<id>/delete?token=`), XHR | – | the page navigates away before the answer arrives | ✔ request captured (1-deleting-a-playlist.har) |
| Remove a video | `DELETE <playlistActionBaseUrl><pid>/video_remove/<vid>?token=<t>&vtype=1` (XHR) | – | `{"success":1,"toaster":{"message":"Removed from <title>"…}}` | ✔ (2-deleting-a-video-from-a-playlist.har) |

The site creates a playlist together with its first video, so the app creates playlists from the video page.

Editing only exists on the **desktop** playlist page (`#js-editPlaylistTitle`, `#js-editPlaylistDescription`,
`#js-status` = `private_albums`/`public_albums`; tags only in `[data-context-tag]` as `a,b`). The mobile site has
no edit UI. The app reads every URL from the page, never builds them itself.

Playlist error codes from page config: `-13` video not active, `-14` already in playlist.
Playlist rules: title ≥ 3 chars, ≥ 2 tags, tags ≤ 20 chars.

### Category include / exclude filter (listing pages)

From the site's `filters_core.js` (`_appendLegacyCategories`, `_appendExcluded`, `_appendCommonParams`) and captured URLs:

* The menu is in every desktop listing page: `li.categoryItem[data-value][data-name]` (id, slug) with a `label`;
  the exclude list is `ul[data-maxcombo="10"]`. Parsed by `FilterCategoriesParser` (fixture: 116 categories).
* Two included categories → `/video/incategories/<slug>/<slug>` (captured: `/video/incategories/anal/18-25?p=homemade&max_duration=20`;
  the captured order is the order picked, not sorted). One → `/video?c=<id>`.
* Excluded → `exclude_category=<id>-<id>-…` (up to 10). The script does not add it to text searches.
* Then `p`, `o`, `t`, `min_duration`, `max_duration` as usual.

## 6. Images and preview clips

* Thumbnails: `pix-fl.phncdn.com` / `pix-cdn77.phncdn.com` image proxy, served as **image/jxl** to Chromium
  (Accept-dependent). Android does not decode JPEG XL before API 34+ natively in all paths, so the app sends
  `Accept: image/webp,image/jpeg,*/*` for images. Signed (`hdnea=st~exp~hmac` valid 24 h, or `hash`+`validto`).
* **Preview clips (hover):** no request fires on hover for metadata; the clip URL is already in the list
  markup (`data-mediabook`), e.g. `https://kw.phncdn.com/…/180P_225K_<id>.webm?hdnea=…` (valid 1 h,
  `Cache-Control: max-age=7776000, immutable`). Hovering just loads that URL (HTTP 206 range request).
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

**Rendered pages (login WebView only).** The native app never renders the site. The login WebView uses two layers:
1. `RequestFilter`: a host **allowlist** (`pornhub.com`, `phncdn.com`, Google reCAPTCHA hosts). Everything else is blocked,
   including the ad/cam/affiliate hosts seen in the captures (`trafficjunky.*`, `adtng.com`, `tsyndicate.com`, `etahub.com`,
   `afterreel04.com`, `createporn.com`, `fancentro.com`, `mainhub.com`, `pornhubpremium.com`, analytics). The site's own
   `/_xa/`, `/_xd/`, `/interstitial`, `i.pornhub.com/_i` and similar paths are blocked too.
2. `FilterEngine`: uBlock Origin's default list set (uBO filters, privacy, badware, quick fixes, EasyList, EasyPrivacy,
   Peter Lowe), downloaded at runtime and refreshed weekly. It applies network rules and the site's cosmetic rules
   (e.g. `pornhub.com##.js_promoItem`). `window.open` is disabled, so pop-ups and pop-unders can't open.

`data-entrycode="VidPg-premVid"` is on **every** normal item and is *not* a premium marker.

## 8. Other observed endpoints (not used)

* Ads, analytics, chrome: `/_xa/*`, `/_xd/*`, `i.pornhub.com/_i`, `/interstitial`, `/front/menu_all_cached` (header menu),
  `/api/v1/video/category_tracker`, `/utils/reportTimeWatched`, `/shorties/analyticsData`, `/svvt/*`, cookie consent.
* Account and community pages the app doesn't cover: `/settings`, `/user/edit`, `/notifications`, `/api/v1/stream/*`,
  `/chat/*`, `/api/v1/chat/*`, `/user/discover`, `/user/search`, `/user/hover`, `/community`, `/contest_hub`, `/myclips`,
  `/notInterested/manage`, `/comment/users_lookup` (names for `@` in a comment), model sign-up, Premium purchase.
* Counts that add nothing: `/getvideocountresultfilters` (a bare number, 20000 in every capture),
  `/api/v1/playlist/count`, `/api/v1/comment/count` (the pages already say it).
* Like and favourite of a **clip** (`WIDGET_RATINGS_LIKE_FAV` with `controller: "compilations"`): the calls are in the page,
  their answers were never captured, so the app doesn't offer them.

## 9. 18+ disclaimer

* Shown by page JS when `#js-ageDisclaimerModal` exists and the cookie `accessAgeDisclaimerPH` is missing
  (`(document.getElementById('js-ageDisclaimerModal') && !getCookie('accessAgeDisclaimerPH'))`).
  A second variant uses `#age-verification-wrapper` + cookie `age_verified`, and `#mandatoryDobFlag`.
* No network request is tied to accepting it; it is a client-side cookie only.
* The extractor parses HTML and never renders it, so the modal is irrelevant. For the login WebView the app
  sets `accessAgeDisclaimerPH=1` on `.pornhub.com` before loading and also hides
  `#js-ageDisclaimerModal, #age-verification-wrapper` with injected CSS — only after the in-app 18+
  confirmation has been given. (Real ID-based age verification is out of scope; if a region requires it,
  the extractor reports `GeoBlocked`.)

## 10. Desktop vs mobile

The mobile capture (`platform=mobile`) uses different markup. List pages have no `li.pcVideoListItem` (items are
loaded and rendered differently), related lists are `#relatedVideos`/`#recommendedVideos`, and there is an
interstitial ad page (`/interstitial?viewkey=…`) between video clicks. The video page still has `flashvars_<id>`.
Desktop markup has every feature, needs no interstitial, and is already covered by fixtures, so the extractor
forces `platform=pc` with a desktop UA. Two mobile-only findings are used: `get_media` (MP4 fallback) and the
watch-later JSON endpoint.

## 11. Still missing

1. Favourites/liked pagination: the account still has too few items for a second page.
2. Delete links for the user's older comments: only comments posted in the app's session carry one.
3. Answers to like / favourite of a clip, and what the site shows after a dislike (nothing found so far).

Answered by the 2026-12-16 captures: wrong password → `{"success":"0","message":"Invalid credentials."}` (the
account has no 2FA, so there is no 2FA response); GIF favourite `POST /api/v1/gif/<id>/favourite?token=` form
`toggle=<new state>` → `{"success":1,"toggle":<new state>,"toggleNew":<next>}`; Shorts exist only for straight and
gay; there are no Trans pornstar or category lists; paid / fan-only videos don't exist on this site (a separate site
has them).

### Comments (15-comments.har, 14-other-user-pages.har)

| Action | Request | Response |
|---|---|---|
| Post | `POST form#mainCommentForm[action]` = `/api/v1/comment/add?id=<videoId>&type=Video&vkey=<n>&token=` JSON `{"comment":…}` | `{"status":"PASS","id":"<uuid>","deleteLink","voteUp","voteDown",…}`, else `statusMessage` |
| Reply | the comment's Reply button `onclick="reply('/api/v1/comment/add?…&parent=<uuid>&…')"`, same body | `PASS` with `"id":0` and empty links |
| Vote | `POST <button.thumbsUp[data-ratingurl]>` JSON `{"current"?,"type":"Video","value":1\|0,"itemId":"<videoId>","token"}`; the same vote again takes it back | `{"success":1,"value":"<vote>\|<up>\|<down>"}` |
| Delete own | `DELETE <deleteLink>` JSON `{"type":"Video"}` | `{"success":1}` |
| All comments | `POST /comment/show?id=<videoId>&popular=0\|1&what=video` (XHR) | HTML with **all** comments; the video page itself holds only the first dozen. The mobile `/comment/get_comments?page=1` answers the same list, further pages only repeat it |

### Profiles (13-model-pages-and-channel-pages.har, 14-other-user-pages.har)

* Pornstars and models: `/videos?o=mv|tr|lg` (no `o` = most recent); channels `/videos?o=vi|ra`.
* Bio in `.aboutMeSection` (heading "About <name>"), facts in `.infoPiece` ("Gender: Female"), both on the videos
  page; channels have `.cdescriptions`.
* Plain users `/users/<name>`: name in `.profileUserName > a`, subscribers in `.subViewsInfoContainer`, subscribe
  button `button[data-subscribe-url=/user/subscribe_add_json?id=&token=]`; their list is `/users/<name>/videos/favorites`.
* Tabs used by the app: users → `/playlists` (`#publicPlaylistSection`), `/subscriptions` /
  `/pornstar_subscriptions` / `/channel_subscriptions` (`ul#moreData` cards); pornstars → `/videos/upload`,
  `/gifs/video` (`ul#moreData.gifs`), `/stream` (`section.feedItemSection`: `.feedInfo` line + videos or people);
  models → `/gifs` (`ul#fromVideosGifsSection`), `/stream`, `/achievements` (`ul.achievementsUl`, CSS-sprite badges).
* A profile links exactly the pages it has, so the app's tabs follow those links (`Channel.sections`): `/videos`,
  `/videos/upload`, `/clips`, `/playlists`, `/gifs`, `/photos`, `/stream`, `/achievements`, users also `/videos/recent`.
* Clips `/clips`: `li.profileBoxClip` / `.verticalVideoBox` → `/view_clip.php?viewkey=p<hex>` (length in `.time` or
  `var.duration`). The clip page is a video page with its own `flashvars_` (HLS only; an earlier `flashvars_` script holds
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
| Photos (browse, `?o=`, `?search=`) | `/albums/female-straight…` | `/albums/gay` (`/gay/albums` is a 404) | `/albums/female-lesbian` | `/albums/female-straight-transgender` |
| Shorts | `/shorties` | `/gay/shorties` | – | a category: `/shorties/incategories/Transgender` (linked from the home page), feed `/shorties/tag/Transgender?type=category` |

## 12. GIFs, photos and Shorts

Source: `captures/shorts-gifs-photos-3.har` (re-export with the Doc filter) and, for one Shorts tag feed,
`captures/www.pornhub.com-shorts-gifs-photos.salvaged.har`. Request formats come from the captures and from the
site's own scripts (`gif-view-mobile.js`, `album-show_image-mobile.js`, `shorties-mobile-base-external-link.min.js`).

**Markup.** These pages were captured with `platform=mobile`, and the layout follows that cookie, not the user
agent (an iPhone-UA capture and a desktop-UA capture give identical markup). There is no desktop capture of the
GIF pages, so the extractor fetches these pages with `platform=mobile` (`PlatformOverrideInterceptor`, marker
header `X-Phm-Platform`, rewritten in the Cookie header and never sent). The cookie jar never stores a
site-set `platform` cookie, so everything else stays on `platform=pc`.

| What | Request | Parsed from |
|---|---|---|
| GIF list | `GET /gifs[?o=mv\|tr][&page=N]` | `ul.gifs > li#gif<id> > a[href=/gif/<id>]`, clip URLs on `[data-mp4][data-webm][data-jpg]`; pages are `li.page_number` links (no `page_next`) |
| GIF search | `GET /gifs/search?search=<q>` | same list (`#gifsSearchResults`) |
| GIF page | `GET /gif/<id>` | `.js-mainGif[data-mp4]`, `section.userContentInfo` (views, `#js-votePercent`, `.fromVideo` source link + `.tstamp`, `a.tagItem`, `.tagDetails` creator), `#relatedBlock a.gifItem` (empty on current pages: `#thumbSliderWrapper a.gifItem` has the related ones), `var GIF_VIEW = {favUrl, isFav, …}` |
| GIF rate | `POST <data-vote-url>` form `value=1\|0&current=<that button's data-current>` | `{"success":1,"value":"<vote>\|<likes>\|<dislikes>"}` |
| GIF favourite | `POST GIF_VIEW.favUrl` form `toggle=1\|0` (from the script; not captured) | answer's `toggle` = new state |
| Album directory | `GET /albums`, sorts `/albums/female-straight?o=mr\|mv\|tr` | `li#albumphoto<id>` (mobile: `img`, `a.albumInfoTitle`, `.photos`, `.rating`; desktop: `[data-bkg]`, `.title-album`, …) |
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

**Shorts search.** The Shorts script has no text search; the only lookups are tag feeds. The app turns typed text
into a slug and asks `/shorties/tag/<slug>?type=tag`, then `type=category` if that is empty (a 404 there is an
empty feed, as in the site's `request()` helper).

**More than two included categories.** The site's sidebar stops at two, but `/video/incategories/<a>/<b>/<c>…`
accepts more (found by hand on the site); the app allows up to `MAX_INCLUDE` = 6. `exclude_category` is the
excluded categories' numeric ids joined with `-` (e.g. `13-35` = Blowjob 13, Anal 35, ids from `/categories`).


## 13. Mobile lists, segments and public playlists (2026-11-21)

**Mobile list markup.** With `platform=mobile` (marker header, see §12) the public lists use
`ul.videoList > li[data-video-vkey]` with `img.videoThumb` at `rs:fit:480:270` (desktop: 320×180). The page's main
list is the `ul.videoList` with the most direct items (others are carousels: `.scrollable`,
`.modelShorties__recent__videos`). Title `.title a`, preview `a[data-webm]`, duration `.duration .time` (`.duration` also holds the
language badge), views `.views` ("3.3K Views") or `.videoViews`, uploader `.videoUploaderBlock a.uploaderLink` (`.verified-icon`
or `.ph-icon-badge-verified`). Pagination: `link[rel=next]`, on `/subscriptions` only `div.page_next a`.
Used for home, browse, category, search and performer videos (`MobileVideoListParser`), with the desktop page as a
fallback. `/recommended` in mobile markup returned a captcha page, so it stays desktop. Mobile items carry no avatars.

**Segments.** Only the URL changes, no cookie or API call; the table is in §11.

**Homemade.** `p=homemade` (listing and search) also lists videos of channels and pornstars; the app drops those by the
uploader's link (`/channels/…`, `/pornstar/…`).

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

The token is the one in the page's `playlistFavouriteRemoveUrl`. The monthly period wasn't captured, so the app
offers today / this week / all time.

**Directories** (live, 2026-12-23): pornstars `/pornstars?performerType=pornstar|amateur&gender=female|male|m2f|f2m&o=t|mv|ms|nv|a`;
channels `/channels?o=rk|tr|mr` (`#filterChannelsSection`) and `?o=al&l=a…z|number` (`#alphabeticChannelSection`, one letter
at a time). A plain `/channels` ends after its first 36.

## 14. Coverage (2026-12-23)

`python3 -I tools/har_analyze.py --endpoints *.har captures/*.har` lists every page and call in the captures. All of them are
either used by the app (below) or named in §8. "Live" = checked against the real site with `LiveSiteTest` (run by hand, see
its header): **R** read, **W** changed and undone again, – only against captured answers.

| Page or call | `SiteApi` | Screen | Live |
|---|---|---|---|
| `/`, `/gayporn`, `/lesbian`, `/transgender`, `/recommended`, `/subscriptions` | `home`, `recommended`, `subscriptionFeed` | Home, Subscriptions | R |
| `/video`, `/video?c=`, `/video/incategories/…`, `/categories` | `browse`, `categoryVideos`, `categories`, `filterCategories` | Home chips, Explore, category filter | R |
| `/video/search`, `/api/v1/video/search_autocomplete` | `search`, `suggestions` | Search | R |
| `/pornstars`, `/channels` with their filters | `performers`, `channels` | Explore | R |
| `/pornstar/…`, `/model/…`, `/channels/…`, `/users/…` and their pages | `performer`, `channel`, `performerVideos`, `profile*`, `userPlaylists`, `userSubscriptions` | Profile and its tabs | R |
| `/users/<name>/videos/recent` | `recentlyWatched` | History → On the site, a user's Watched tab | R |
| `/shorties/userProfile`, `/shorties/getVideo` | `uploaderShorts`, `short` | Shorts tab, Short links | R |
| `/view_video.php`, `/view_clip.php`, `/video/get_media` | `video`, `progressiveStreams` | Player, downloads | R |
| `/comment/show`, comment `add` / `rate` / `delete` | `comments`, `shortComments`, `postComment`, `rateComment`, `deleteComment` | Comments of videos and Shorts | R, writing – |
| `/api/v1/video/rate`, `/likedvideos`, `/likedvideos/delete` | `rate`, `likedVideos`, `removeLike` | Player, Liked videos | W (dislike –) |
| `/video/favourite`, `/users/<name>/videos/favorites` | `setFavourite`, `favorites` | Player, Favourites | W |
| Watch later list, `video_add_watchlater`, `video_remove_watchlater` | `watchLaterVideos`, `addToWatchLater`, `removeFromWatchLater` | Watch later | W |
| subscribe / unsubscribe: channel, pornstar, model or user, uploader of a Short | `setSubscribed`, `setShortUploaderSubscribed` | Player, profiles, Shorts | W |
| own playlists: create, rename, add, remove, delete | `playlists`, `createPlaylist`, `renamePlaylist`, `addToPlaylist`, `removeFromPlaylist`, `deletePlaylist` | Playlists | W |
| `/playlist/<id>`, `viewChunked`, `/api/v2/playlist/<id>/videos` | `playlistVideos`, `playlistQueue` | Playlist, play queue | R |
| `/playlists`, favourite, rate, favourites | `publicPlaylists`, `setPlaylistFavourite`, `favouritePlaylists`, `ratePlaylist` | Explore, Playlist | W (rating –) |
| `/gifs`, `/gifs/search`, `/gif/<id>`, rate, favourite | `gifs`, `searchGifs`, `gif`, `rateGif`, `setGifFavourite` | GIFs | W (rating –) |
| `/albums/…`, `/album/<id>`, `/photo/<id>`, rate, favourite, favourites | `albums`, `album`, `photo`, `ratePhoto`, `setPhotoFavourite`, `favouritePhotos` | Photos | W (rating –) |
| `/shorties`, `/shorties/get`, `/shorties/tag/…`, rate, favourite | `shorts`, `shortsByTag`, `rateShort`, `setShortFavourite` | Shorts | W |
| `/front/authenticate`, `/user/logout` | `login`, `logout` | Sign-in | – |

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
| Hottest of a country | `GET /video?o=ht`; the country is the cookie `overwriteCCVal=<cc>` (`world` for all), without it where the site sees the visitor (`.hottestInCountry .round-flag-xx`) ✔ |
| Recommended | `GET /recommended[?o=time]`; `#recommendSwitch[checked]` = personal. Switched off, the page has no list ✔ |
| Personal on/off | `GET /recommended/toggle_recommendations?hide_recommendations=0\|1` (XHR) ✔ |
| Not interested | `POST /api/v1/recommended/ajax_video_not_interested` (back: `ajax_video_interest`) with `actionType=2`, `entityType=video`, `entityId`, `token`; the list is `GET /notInterested/manage` (XHR, header `X-Token`) ✔ |
| Random video | `GET /video/random` redirects to a video ✔ |
| Lists of their own | `/popularwithwomen`, `/hd`, `/vr`, `/interactive`, `/described-video`, `/language/<slug>` ✔ |
| HD only | `hd=1` on `/video/search` ✔ |
| Pornstars | `/pornstars?performerType=&gender=&ethnicity=&hair=&breasttype=&cup=&tattoos=yes\|no&piercings=yes\|no&o=&t=`; `age=` is offered and changes nothing ✔ |
| Look up a pornstar | `/pornstars/search?search=&o=mp\|mv\|nv&page=`; plain `li` with `a.title`, rank 0 = none ✔ |
| Look up a channel | `/channels/search?channelSearch=&o=rk\|sub\|mv\|nv\|tr\|mru\|mrj&page=`; `#searchChannelsSection` ✔ |
| Who made videos together | `/pornstar/<slug>/costars?page=`, 34 a page ✔ |
| Suggested searches | on every search page, `a.gtm-event-related-searches` in both layouts ✔ |
| Own favorites in order | `/users/<name>/videos/favorites?o=oldest\|mv\|tr\|lg`, `/users/<name>/playlists/favorites?o=tr\|playlistsByTitleAsc\|playlistsByTitleDesc` ◐ (the account has none) |
| Shorts of a part | sapphic and trans have no feed of their own, only a category: `/shorties/tag/Lesbian?type=category`, `/shorties/tag/Transgender?type=category` |
| Without nudity | `/sfw` ✔ |
| Photos | `/albums/<segments>`: `female gay lesbian male misc straight transgender uncategorized`, joined with `-` in any combination ✔ |
| GIF file | `data-gif` on the GIF's page, beside the MP4 and WebM ✔ |

### Clips

* `GET /clips?p=&o=&page=`, own ones `GET /myclips` ✔. A clip has a view key and a page like a video.
* The editor on a video page (all with the header `X-Token` of that page) ◐: pictures `GET /clips/timeline?video_id=&start_time=&num_thumbs=`;
  cut `POST /clips/create` `{video_id, coordinate_x, coordinate_y, width, height, start_time, end_time}` → `clip_id`; `POST
  /compilations/create {clips:[id]}` → `compilation_id`; `PATCH /compilations/<id>/update` (`title`, `thumbnail_clip_id`,
  `thumbnail_offset`); `GET /compilations/<id>/complete`, then `?fields=status` until it is above 0. A refusal is a 4xx with
  `duplicate_compilation {title, url}` or `errors [..]`. At most 180 s; title 10 to 115 characters.
* Delete: `POST /compilations/delete {id}` ◐.
* Clips members made of a pornstar's videos: `/pornstar/<slug>/clips/by-community?page=` ✔.
* GIF maker: `/gifgenerator?viewkey=` holds `GIF_GENERATE` with `uploadUrl`; `POST` there `id` (view key), `duration` (1 to 10 s),
  `start`, `title` (5 to 75 characters), `tags` (at least two, joined with `|`) → `{status: "PASS", id, gif, gifMax, jpgMax,
  deleteLink}`. The GIF is public at once ◐.

### Community

| What | Request |
|---|---|
| Feed of who one follows | `GET /feeds?section=&page=N`; page N repeats the earlier ones (15 × N entries) ✔ |
| Feed of everyone | `GET /community?order=recent&member=&section=&content=&page=N`, real pages ✔ |
| A member's own | `GET /users/<name>/stream` (also `/model/`, `/pornstar/`), cumulative ✔ |
| Vote, comment, delete | `POST /api/v1/stream/<id>/rate`, the entry's own comment address, `DELETE` its remove address ◐. Votes and comments exist only on achievements and shared videos |
| Post, share a video | `POST /api/v1/user/<name>/stream_submit` with the fields of the page's form → `PASS`, `BLOCKED`, `BANNED_WORDS` ◐ |
| Members | `GET /user/search?…`, `/user/discover/popular_verified_members`, `/user/discover/most_viewed_users` ✔ |
| Messages | list `POST /api/v1/chat/threads?offset=&limit=`, first page in `/chat/index`; one `POST /api/v1/chat/<user>/listings_for_user`, older `…_more/<message>` ✔; `…/send`, `delete`, `video_notification/toggle` ◐ |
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
* Password, e-mail, username, content preference and deactivation want a captcha: the app shows the site's own form.

### Sign-in

* Google (Identity Services button), X (`/sso/xprovider`) and Discord (`/sso/discordprovider`) open a window that hands its
  result back to the sign-in page. Forgot password: `#passwordForm`, `POST /front/lost_password` with a reCAPTCHA v2 ◐.

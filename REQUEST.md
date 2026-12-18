# Project brief: Android client for Pornhub (unofficial)

## Goal
Rebuild the discontinued official Pornhub Android app as a personal, sideloaded app.
There is no public API and existing scrapers are abandoned, so we write our own
extractor/API layer by reverse-engineering the website from HAR captures.
Personal use only. ToS/account-ban risk is accepted by the owner.

Out of scope (do NOT implement): bypassing Premium/paywalls, DRM, or any real
(ID-based) age verification a region may require. Paid and external content is
simply hidden (see "Content filtering").

## Inputs
- `captures/*.har`: HAR files recorded in Firefox DevTools while logged in, covering:
  homepage, search, category, normal video, vertical (portrait) video, channel/model page,
  favorites, playlists, add/remove favorite, create playlist, add to playlist, logout,
  hovering thumbnails (preview clips). Possibly a second set recorded in mobile-emulation mode.
- SECURITY: the HARs contain live session cookies and tokens.
  - Add `captures/` to `.gitignore` immediately. Never commit or print cookie/token values.
  - Any fixtures derived from HARs must have cookies, tokens, and account identifiers redacted.

## Phase 1: Analyse the HARs → `docs/site-map.md`
1. Write a small script (Python, stdlib only, run with `python -I`) that parses the HARs and lists:
   method, URL pattern, status, content-type, request/response size, and which page or action it belongs to.
2. For each feature below, identify and document:
   - The URL(s) and HTTP method, required headers, cookies, and tokens (CSRF etc. and where each comes from)
   - Where the data lives: server-rendered HTML (selectors), inline JS/JSON blobs, or XHR/JSON endpoints
   - Pagination scheme
   - Video stream sources: HLS/MP4 URLs, quality list, how they're obtained, and whether they expire or are signed
   - Thumbnail preview clip URLs (data attribute, JS, or a request fired on hover)
   - Login flow, session cookie names, logout, and how an expired session is detected
   - Write actions (favorite, playlist CRUD): endpoints, payloads, tokens
   - The site's 18+ disclaimer popup: how it's triggered and whether any request/cookie is tied to it
     (so the extractor can ignore it)
   - How paid/external items are marked in the markup (Premium badges, external/affiliate links, ad slots,
     promoted/sponsored entries), so they can be filtered
3. Note differences between the desktop and mobile markup, and pick whichever is more stable or complete per feature.
4. Extract redacted HTML/JSON samples into `extractor/src/test/resources/fixtures/`.

## Phase 2: Extractor library (pure Kotlin/JVM module, no Android deps)
- Module `:extractor`. Uses OkHttp + Jsoup + kotlinx.serialization.
- Interface-first design, like NewPipeExtractor: each page type has its own parser class,
  so when the site changes only that parser breaks and gets fixed.
- `CookieJar` abstraction injected by the app.
- Models: VideoSummary, VideoDetail (title, duration, views, rating, tags, uploader,
  related videos, stream variants, orientation/aspect ratio if available), Category, Channel/Model,
  Playlist, SearchFilters, Page<T>.
- Typed errors: NotLoggedIn, SessionExpired, RateLimited, ParseFailure(page, selector), GeoBlocked, NotFound.
- Unit tests against the fixtures for every parser.
- Polite defaults: one shared OkHttp client, realistic User-Agent, request throttling, retry with backoff.

### Content filtering (in the extractor)
- Drop from all results: Premium-only/paid items, links to external or paid sites,
  ads, sponsored/promoted entries, and upsell banners.
- Filtering lives in one place (e.g. `ContentFilter`) with unit tests, so new ad/paid markers are easy to add.
- Each filtered item type is listed in `docs/site-map.md` with the marker used to detect it.

## Phase 3: Android app (`:app`)
- Kotlin, Jetpack Compose, Material 3, MVVM + coroutines/Flow, Hilt or manual DI, Paging 3.
- Media3/ExoPlayer for playback (HLS + progressive). Media3 cache for previews.
- minSdk 26, target the latest stable SDK. Must build from the CLI with Gradle (no Android Studio needed).
- Target device: Xiaomi 15T Pro, sideloaded via adb (no Play Store).

### Login required + one-time 18+ confirmation
- The app is unusable without login: on launch with no valid session, show only the login flow.
- Before the first login, show the app's own 18+ confirmation screen ONCE.
  Persist the confirmation (DataStore) so it never appears again: not on relaunch, not on re-login after
  session expiry, not on account switch. It is cleared only by "Clear app data" or an explicit
  "Reset app" option in settings.
- The website's own 18+ popup must never be shown in the app. The scraped HTML is parsed, not rendered.
  If the WebView login page shows it, auto-dismiss it in the WebView (or block the script that shows it)
  once the in-app confirmation has been given.
- After login, the session cookies are persisted (encrypted), so the user stays logged in across launches
  until the session expires or they log out.

### Native login screen
- Login UI is a native Compose screen (username, password, show/hide, errors, saved accounts),
  not a visible website.
- Phase 1 must document the exact login request from the HAR: URL, method, form fields,
  hidden tokens and where they come from, cookies set on success, and how failure is reported
  (wrong password, captcha, 2FA, rate limit).
- Implementation, in order of preference:
  1. If login is a plain form POST with no captcha/JS challenge: do it directly via OkHttp
     (fetch login page → read hidden tokens → POST credentials → store session cookies).
  2. Otherwise (captcha/JS checks): use a HIDDEN WebView. Load the real login page, inject
     credentials via JavaScript, submit, detect success by the session cookie appearing,
     then copy cookies into the app's CookieJar.
- If a captcha or 2FA challenge appears, show the WebView as a bottom sheet for the user to solve
  it, then hide it and continue automatically.
- Map login errors to clear native messages. Never log or persist the password unless the user
  enables "remember password", and then store it only in Android Keystore-backed encrypted storage.

### Features (parity with the old official app, plus later additions)
- Browse: home/recommended, trending, most viewed, top rated, newest, categories, channels, models
- Search with filters/sorting (duration, date, quality, etc. as the site supports), search history
- Video page: details, tags, uploader, related videos, comments (read)
- Player:
  - Auto-orientation: fullscreen landscape for horizontal videos, portrait for vertical (use the video's dimensions)
  - Quality selector plus a default-quality setting
  - Double-tap seek, swipe for brightness/volume, seek bar thumbnails if the site provides them
  - Picture-in-picture, background-safe resume
- Hold-to-preview on thumbnails:
  - Long-press plays the muted, looping preview clip over the thumbnail; releasing stops it; a normal tap opens the video
  - ONE shared ExoPlayer instance reattached to the held thumbnail (smooth scrolling, low memory)
  - Disk cache for clips, haptic tick on start
  - Settings: autoplay-on-scroll mode, Wi-Fi-only previews
- Account:
  - Login via WebView (handles captcha), then copy cookies into the app's encrypted persistent CookieJar
  - Favorites: list/add/remove
  - Playlists: list/create/rename/delete, add/remove videos
  - Session-expiry detection → re-login prompt (no 18+ screen again); logout clears cookies
  - Support switching between multiple accounts
- Local: watch history, resume position, dark theme
- Optional later: offline downloads

## Deliverables / order of work
1. `.gitignore`, project skeleton, Gradle setup buildable from CLI
2. `docs/site-map.md` + HAR analysis script
3. `:extractor` with tests passing against fixtures (including ContentFilter)
4. App screens: 18+ confirmation → login → browse → search → video player → favorites/playlists → previews → settings
5. `README.md`: build + sideload instructions (`./gradlew assembleDebug`, `adb install`)

## Working rules
- Never hardcode or log credentials, cookies, or tokens.
- When something can't be determined from the HARs, say so and list what extra capture is needed.
  Don't guess endpoints.
- Keep parsers isolated and covered by tests so site changes are cheap to fix.

# PH Mobile

![Static Badge](https://img.shields.io/badge/CLAUDE-VIBECODED?style=for-the-badge&logo=claude&label=VIBECODED&labelColor=%23333333&color=%23de7356)

<p align="center"><img src="app/src/main/res/mipmap-xxxhdpi/ic_launcher.png" alt="PH Mobile app icon" width="128"></p>

An unofficial Android client for Pornhub. It is meant for personal use and is installed by sideloading.
The site has no public API, so the app scrapes the logged-in desktop website with its own Kotlin extractor.

> [!IMPORTANT]
> Using an unofficial client may break the site's terms of service, and your account could be banned. You need an
> account to use the app. The app hides Premium, paid and external content. It does not unlock anything.

| Part | Path | Use it for |
|---|---|---|
| Extractor | `extractor/` | Pure Kotlin/JVM library: HTTP client, page parsers, `ContentFilter`, unit tests against fixtures |
| App | `app/` | Jetpack Compose app: login, browse, search, player, previews, library, settings |
| Helper app | `stub/` | Template of the helper app behind a custom name and icon; built unsigned into the app's assets |
| HAR tools | `tools/` | `har_analyze.py` (site map from HAR captures) and `make_fixtures.py` (redacted test fixtures) |
| Site map | `docs/site-map.md` | Endpoints, selectors, tokens, filter markers, and the captures that are still missing |

![Home feed, video page, You page and the player settings sheet, shown in demo mode](docs/screenshots/overview_2026-12.png)

## Features

- **Straight / Gay / Sapphic / Trans**: the site's switch, in the top bar. Each section loads from the chosen part of the
  site when it exists there; otherwise the straight one is shown with a line saying so (sapphic has no Shorts; trans has
  its home page, Shorts, photos, GIFs and playlists, but no video, category, pornstar or channel lists).
- **Profiles**: pornstar, model, channel and user pages with Videos (Latest / Popular / Top rated / Longest), Uploads,
  Shorts, Clips, GIFs, Photos, Playlists, Watched, Subscriptions, Activity, Achievements and About, depending on what the
  site has for that profile.
- **Comments** on videos and Shorts: read all of them, post, reply and vote.
- **Clips**: short cuts other users made from a video. They play like videos and link to the full one.
- **Opening animation**: on a cold start the app plays a ~3.9 s intro redrawn in code after the site's community-upload
  intro (REC, laptop upload, play button and cursor, wordmark without the clip's "community" line). It runs at the
  same speed whatever the system animation scale. Tap to skip; turn it off under **Settings → Layout**.
  It is skipped when the app is disguised, opened from a link, or when system animations are off.

  ![The intro's stages: REC, laptop upload, play button and cursor, wordmark](docs/screenshots/intro.png)

- **YouTube-style layout** in pure AMOLED black with an orange accent (also dark grey, light, or follow system).
  Eight preset accents or a custom one from an HSL colour wheel (the last 4 custom colours are kept), with an
  optional outline for very dark accents; the bottom-bar icons follow the accent.
- **Material You style** (Settings → Appearance → Style): Material 3 instead of the app's own look. Tinted surfaces,
  a labelled bottom bar with a pill behind the selected tab, tonal chips and buttons. Colours come from the wallpaper
  (Android 12+) or are built from the accent colour; "AMOLED black" still gives a black background.
  It has a home feed with chips (For you, Home, Trending, Most viewed, Top rated, Newest, Longest), full-width
  video cards, Explore (categories, pornstars and models, channels) and a "You" page.
- **One player for the whole app**:
  - The video page shrinks into a mini player above the navigation bar in one continuous motion, so you can keep
    browsing. Drag the player down to minimize, drag the mini player up to reopen it or down to close it.
  - While a video loads, its page shows placeholder shapes instead of a spinner.
  - Picture-in-picture when you leave the app.
  - Background playback with a media notification and lock-screen controls.
- **Player options** (Morphe/ReVanced-style "patches", each one switchable in Settings):
  - Quality per network (Wi-Fi or mobile data), speed menu with remembered speed.
  - Hold the player to play faster (2× by default), double-tap to seek 5/10/15/30 s.
  - Swipe for brightness and volume, seek-bar storyboard thumbnails.
  - Loop, autoplay next, resume where you left off, fullscreen when rotated.
  - Hide comments, hide related videos.
- **Video page**:
  - Like/dislike, favorite, save to playlist (or create one), watch later, share, download.
  - Subscribe to the uploader (channel or model).
  - Comments sorted by Top or Newest.
- **Downloads**: the progressive MP4 is saved to the app's private folder and plays offline from the "You" page.
- **YouTube-style pages**: a 56 dp icon bar, a top bar that hides while scrolling, a floating mini player, channel and
  pornstar pages (banner, avatar, stats, Subscribe), a playlist page (Play all, Shuffle, Rename, Delete, remove videos),
  full History, Playlists and Downloads pages, a description sheet behind "…more", a comments sheet, an account
  switcher, pull-to-refresh, watch-progress lines under thumbnails, and settings split into categories.
  Sizes follow the current YouTube app; colours stay black and orange.
- **Player**: double-tap seek with a side overlay, an ⚙ sheet (quality, speed, loop), an autoplay switch, an "Up next"
  countdown, playlist queues with a panel on the video page, swipe up for fullscreen and swipe down to leave it, and
  brightness/volume swipes on the outer thirds in fullscreen.
- **Library actions**: every video's ⋮ menu has Save to playlist (Watch later first), Download, Copy link and Share;
  Watch later, Favorites, Liked and playlist rows can be removed, with Undo.
- **Offline-first**: favourites, Watch later, likes, playlist adds/removes and subscriptions change at once in the
  app and are sent to the site by a background queue that waits out rate limits. Favorites and Watch later keep a
  local copy that is shown when the site can't be reached.
- **Downloads**: pick quality, file-name style and metadata (title, channel, tags, pornstars, URL, video ID written
  into the MP4 without re-encoding); save to app storage or any folder you choose; downloads keep the whole video
  page so they can be watched offline with channel, comments and related videos. The app downloads by itself (not
  Android's download manager) and shows its own notification with the thumbnail, progress, size and speed, Pause /
  Resume and Cancel, then "Downloaded" (tap to play) or an error with Retry. A picked folder gets a hidden index
  (`.phmobile-downloads.json`), so after reinstalling, choosing the same folder brings the old downloads back; MP4s
  without an index entry are added too.
- **App lock**: PIN or password (only a salted PBKDF2 hash is kept, in a Keystore-encrypted file), fingerprint or face
  unlock on top with the PIN as fallback, re-lock timing, slow-down after wrong tries, optional screenshot blocking.
- **Disguise** (**Settings → Privacy → App name and icon**): show the app as Calculator, Camera, Gallery or Notes, with
  the app's own icons for each, or give it any name with an icon from an installed icon pack (ADW/Nova-style) or your
  own image. Android has no call that renames an installed app, so a custom name or icon goes on a small helper app:
  PH Mobile builds it on the phone (name, icon, a random package name), signs it with a key made on the phone, and
  asks Android to install it. Tapping it opens PH Mobile, and PH Mobile's own entry leaves the app list. To undo,
  pick a built-in icon under its own name, or uninstall the helper app; PH Mobile's entry then comes back.
- **Site links**: links to the site from other apps open in the app (videos, Shorts, GIFs, albums, photos, channels,
  performers, playlists, categories, searches). Turn it on under Settings → Privacy → Open by default.
- **Shorts** start at the action, as on the site (its `pre_seek_time`, else the hottest point, else the poster
  frame for long scenes), skip the site's 3 s intro when they loop, follow "mute by default", and have a seek bar
  (tap or drag to jump). An option lifts the Shorts / fullscreen seek bar above the phone's gesture strip.
- **Continue watching** on Home lists partly watched videos. A video leaves the row 24 hours after you last opened
  it; it stays in the watch history.
- **Fullscreen** has like / dislike / comments / save / share along the bottom and a "More videos" panel with the
  uploader and related videos; volume and brightness swipes show a level pill.
- **Per account**: everything that is data is kept separately for each account (and for signed out): watch
  history and Continue watching, favourites, Watch later, likes, subscriptions, liked / favourite playlists, search
  history, the Downloads list, saved video pages and lists, and changes waiting to sync. Only images (thumbnails,
  avatars, frames) and settings are shared. A queued change is only ever sent while the account that made it is signed in; switching accounts starts
  the app fresh.
- **Explore**: categories, pornstars and models (by popularity, views, subscribers and more; pornstars or amateurs;
  gender), channels (popular, trending, newest, A–Z), playlists, GIFs and photos.
- **History**: what you watched on this device, and in a second tab what the site itself remembers.
- **Subscriptions** (You → Subscriptions): the models, pornstars and channels you follow, and their new videos.
- **Playlists by other people**: Explore → Playlists (or a bottom-bar button), sorted by most viewed / most recent /
  top rated, with a time period on the straight site; like, dislike and favorite them; favorites are listed in the
  Library and kept on the device.
- **Sharper thumbnails**: video lists come from the site's mobile pages (480×270 instead of 320×180); watched videos
  use a frame from their middle as the thumbnail.
- **Kept on the device**: images (thumbnails, avatars) are stored under a key without the CDN's expiring signature,
  video pages and the first pages of lists are saved, so what was loaded once still shows offline; likes, favorites
  and playlist changes made offline are sent when the connection is back. Uploader avatars on cards are looked up in
  the background.
- **Category filters**: include up to 6 categories and exclude up to 10.
- **Backup**: export / import settings, history, local lists, queued changes and, encrypted with a password, accounts.
- **Diagnostics**: a small redacted log with a watchdog for a frozen UI, viewable and shareable from Settings → About.
- **18+ confirmation, once**: an in-app screen before the first login. It is stored in DataStore and cleared only by
  **Settings → Reset app** or by clearing the app's data.
- **Native login**: a Compose form posts straight to the site's sign-in endpoint, the same request the site's own
  form sends. A WebView on the site's mobile sign-in page appears only when the site asks for 2FA or a captcha. Cookies are kept in a jar encrypted with AES-GCM using a key in the Android Keystore.
  Multiple accounts are supported, and **Remember password** is off by default.
- **Search** with sort, date, production and duration filters, autocomplete and search history. **Homemade** (the filter
  or the word) leaves out videos made by channels and pornstars, which the site lists there too.
- **Hold-to-preview**: long-press a thumbnail to play its muted clip on loop. One shared player handles all
  previews, with a 256 MB disk cache. The other modes are autoplay-on-scroll, off, and Wi-Fi only.
- **No ads**: the app parses pages instead of showing them, so the site's banners, pop-unders and overlays never load.
  Premium, gateway/upsell, external (cam/affiliate) links, interstitial ad gates and in-list ad slots are dropped in one
  place, `ContentFilter`. The sign-in WebView, the only place the real site is rendered, blocks every host except the
  site, its CDN and reCAPTCHA. It also applies **uBlock Origin's default filter lists**, downloaded at runtime and
  refreshed weekly. Details are in [docs/site-map.md §7](docs/site-map.md).

## Known limitations

- **No icon until the first start.** Android 10 and later put an "App info" entry in the app list for any app that
  turns off an entry its manifest had on. For PH Mobile to leave the app list to its helper app (see Disguise), all
  its entries are off in the manifest and it turns one on when it first runs. After a fresh install, open it once
  with the installer's **Open** button or from **Settings → Apps → Pornhub → Open**; its icon then appears and stays.
  The same applies if you uninstall the helper app while PH Mobile is force-stopped.

- **A dislike can't be checked.** The site answers most ratings with an error page and takes them anyway. For a like the
  app looks at your liked videos; a dislike shows up nowhere on the site, so the app sends it once and counts it as done.
- **Cosmetic filtering is partial.** uBO scriptlets (`+js()`) and procedural cosmetic filters (`:has-text`, `:style`, …) need
  uBO's own runtime and are skipped. Network rules, exceptions and plain CSS rules are applied.
- Thumbnails: the CDN serves JPEG XL to browsers that accept it. The app asks for WebP/JPEG instead, and this is
  not yet verified on a device.

## Requirements

- JDK 21 (Gradle's daemon is pinned to 21 in `gradle/gradle-daemon-jvm.properties`)
- Android SDK with **platform 37** (`platforms;android-37.0`) and build-tools 37. The current AndroidX/Compose
  libraries need compileSdk 37.
- Device: Android 10 (API 29) or newer. Target device: Xiaomi 15T Pro.

## Building

```sh
./gradlew :extractor:test          # parser + ContentFilter tests against redacted fixtures
./gradlew :extractor:test -PfilterLists=/dir/with/lists   # also test FilterEngine against real uBO lists
./gradlew :app:testDebugUnitTest   # the app's own unit tests (helper-app template)
./gradlew assembleDebug            # app/build/outputs/apk/debug/app-debug.apk
./gradlew :app:assembleDebug -PminifyDebug   # debug build shrunk like the release (demo mode + R8 rules)
./gradlew assembleRelease          # app/build/outputs/apk/release/app-release.apk (R8-shrunk)
```

The release APK is signed with your machine's debug key. To sign it with your own key, set `PH_KEYSTORE` (path to the
keystore), `PH_KEYSTORE_PASSWORD`, `PH_KEY_ALIAS` and `PH_KEY_PASSWORD` before building, or put `storeFile`,
`storePassword`, `keyAlias` and `keyPassword` in `~/.android/ph-mobile/release.properties`.

The [Build workflow](.github/workflows/build.yml) runs the extractor tests and builds the release APK on every push.
Pushing a tag such as `1.0.0` publishes a release with the APK when the release key is stored in the repository
secrets named at the top of the workflow; the notes come from that version's section in [CHANGELOG.md](CHANGELOG.md).
Without the secrets the workflow only builds, and the APK is attached to the release by hand.

## Installing (sideload)

Download `ph-mobile-<version>.apk` from the [latest release][releases] and open it on the phone, or install it with
`adb install -r ph-mobile-<version>.apk`. Releases are signed with the same key, so a new one installs over the last.
After the first install, tap **Open** in the installer: the app's icon appears once it has run (see
[Known limitations](#known-limitations)).

Version 1.0.0 had the app ID `com.pornhub.android`. Later versions are `red.elevated.phmobile`, which Android treats
as a different app: uninstall 1.0.0 before installing a newer one.

[releases]: https://github.com/TheElevatedOne/ph-mobile/releases/latest

To install a build of your own, turn on USB debugging on the phone, then:

```sh
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

The debug build installs as `red.elevated.phmobile.debug`, so it can sit next to a release build.

The release APK (`app-release.apk`) installs the same way. A build signed with your own key does not install over a
release from this page: uninstall that one first.

## Updating the parsers when the site changes

1. Record new HAR captures (Firefox DevTools, logged in, with "Persist Logs" on) into `captures/`. This folder is git-ignored
   because HARs contain live session cookies.
2. Look at the endpoints with `python3 -I tools/har_analyze.py --summary captures/*.har`. To dump one request with
   its secrets redacted, use `--show=REGEX`. `--endpoints` lists every page and call of all captures in one table;
   [docs/site-map.md](docs/site-map.md) ("Coverage") says which part of the app uses which.
3. Add the new HAR's targets to `TARGETS` in `tools/make_fixtures.py`, then regenerate the fixtures with
   `python3 -I tools/make_fixtures.py extractor/src/test/resources/fixtures captures/*.har`.
4. Run `./gradlew :extractor:test`. `LiveSiteTest` checks the real site with your own session; it only runs when you
   ask for it (see the comment at its top). Each page type has its own parser in `extractor/src/main/kotlin/.../parser/`,
   so a failing test points to the parser that needs fixing.

## F-Droid

The app is in my own F-Droid repository, not on f-droid.org. In the F-Droid app open **Settings → Repositories → +**
and add the address shown at [droid.elevated.red](https://droid.elevated.red); PH Mobile then installs and updates
like any other F-Droid app. It serves the same APKs as the releases page, so the two update each other.

For a submission to f-droid.org itself the repository holds:

- `fastlane/metadata/android/en-US/`: the title, descriptions, icon, screenshots and per-version changelogs that
  F-Droid reads from this repository.
- [`fdroid/red.elevated.phmobile.yml`](fdroid/red.elevated.phmobile.yml): the build metadata to copy to
  `metadata/red.elevated.phmobile.yml` in a fork of [fdroiddata](https://gitlab.com/fdroid/fdroiddata). Its `commit`
  is the full hash of the release tag. It passes `fdroid lint`, `fdroid rewritemeta`, `fdroid scanner` and
  `fdroid build` for 1.2.0.

f-droid.org builds and signs the app itself, so a build from there and the APK from the releases page would not
update each other.

## License

[GPL-3.0-or-later](LICENSE). The app is not affiliated with or endorsed by Pornhub or Aylo.

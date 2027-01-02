# PH Mobile

![Static Badge](https://img.shields.io/badge/CLAUDE-VIBECODED?style=for-the-badge&logo=claude&label=VIBECODED&labelColor=%23333333&color=%23de7356)

<p align="center"><img src="app/src/main/res/mipmap-xxxhdpi/ic_launcher.png" alt="PH Mobile app icon" width="128"></p>

An unofficial Android client for Pornhub. It is meant for personal use and is installed by sideloading.
The site has no public API, so the app reads the website itself, with its own Kotlin extractor.

> [!IMPORTANT]
> Using an unofficial client may break the site's terms of service, and your account could be banned. You need an
> account to use the app. The app hides Premium and paid content. It does not unlock anything. Adults only: it shows the
> site's sexually explicit content.

| Part | Path | Use it for |
|---|---|---|
| Extractor | `extractor/` | Pure Kotlin/JVM library: HTTP client, page parsers, `ContentFilter`, unit tests against fixtures |
| App | `app/` | Jetpack Compose app: login, browse, search, player, previews, library, settings |
| Helper app | `stub/` | Template of the helper app behind a custom name and icon; built unsigned into the app's assets |
| Tools | `tools/` | `har_analyze.py` (site map from recordings of the site), `make_samples.py` and `make_fixtures.py` (test pages without anything of an account) and `fake_receivers.py` (a pretend Chromecast and DLNA TV for trying out streaming) |
| Site map | `docs/site-map.md` | Endpoints, selectors, tokens, filter markers, and the captures that are still missing |

![Home feed, video page, community and You page, with made-up videos](docs/screenshots/overview_2.0.png)

## Features

### Sections, lists and search

- **Straight / Gay / Sapphic / Trans**: the site's switch, in the top bar. Each section loads from the chosen part of the
  site when it exists there; otherwise the straight one is shown with a line saying so (trans has its home page, Shorts,
  photos, GIFs and playlists, but no video, category, pornstar or channel lists).
- **Home** has chips for the site's lists: All, Home, Hottest (in your country, in another one or worldwide), Most viewed and
  Top rated (of today, this week, this month, this year or all time), Newest and Longest. **All** is picked **For you**
  from what your account watched, or the same **For everyone**. **Continue watching** lists partly watched videos and drops
  each one 24 hours after you last opened it. A **Random video** chip opens any video, and the tags that are trending on
  the site's front page stand above the videos.
- **Explore**: categories; pornstars and models by popularity, ethnicity, hair, body, tattoos and more; channels;
  playlists; GIFs, also the most viewed and top rated of a period; photos by 8 kinds that can be combined, by tag, and by
  verified members only; a random video; lists for women, HD, VR, interactive, audio description, no nudity, homemade,
  professional, being watched now, and by spoken language. Pornstars and channels can be looked up by name.
- **Search** with sort, date, length, production and HD filters, autocomplete, history, what is trending before you type,
  and related searches above the results. **Category filters** include up to 6 categories and exclude up to 10, with the
  same date, length and production filters.
- **Marks beside a name**: a badge for verified amateurs, a TV for channels and pornstars, nothing for other models.
  **Settings → Layout** turns them off, and decides whether **Homemade** (the filter or the word) leaves out channels and
  pornstars, shows only verified amateurs, or shows everything the site lists there.
- **Not interested** in a video's ⋮ menu takes it out of all lists and tells the site; **You → Not interested** takes it
  back. **Hidden videos** (Settings) leaves words, tags, uploaders and, if you want, everything you have watched out of
  feeds and search. It also hides everything from verified amateurs, unverified amateurs, pornstars or channels, at most
  three of the four. The site is not told, and your own lists stay complete.
- **Profiles**: pornstar, model, channel and user pages with Videos, Uploads, Shorts, Clips, GIFs, Photos, Playlists,
  Watched, Subscriptions, Co-stars, Activity, Achievements and About, depending on what the site has for that profile. The ⋮
  menu leaves out their videos or blocks the member.
- **Sharing**: videos (also from the second you are at), GIFs, photos, albums, playlists and profiles.

### Player

- **One player for the whole app**: the video page shrinks into a mini player in one continuous motion, so you can keep
  browsing. Drag it down to minimize, up to reopen, down again to close. Picture-in-picture, background playback with
  lock-screen controls.
- **Gestures**: hold to play faster (2× by default), double-tap to seek 5/10/15/30 s, swipe for brightness and volume,
  swipe up for fullscreen.
- **Seek bar** with storyboard pictures, a line that shows which parts are watched most, and gaps where the site has marked
  what happens. Those marks are the video's **chapters**: the chip above the seek bar names the one that plays, and a tap
  on it opens the list with a still, the name and the time of each. A link with a start time begins there.
- **Closed captions** on the videos that have them: the CC button over the picture, or **Captions** in the ⚙ menu.
- **VR videos** (180° and 360°): drag the picture or turn the phone to look around, or switch to two pictures side by side
  for a VR headset.
- **Options**: quality per network (Wi-Fi or mobile data), speed that is remembered, loop, autoplay with an "Up next"
  countdown, a sleep timer, resume where you left off, fullscreen when rotated. With **Settings → Playback → Play a video
  when you open it** switched off, a video waits until you press play.
- **Stream to a device**: plays on a Chromecast or a DLNA TV in your Wi-Fi, and the normal controls steer the TV. Off by
  default: **Settings → Stream to a device**.
- **Shorts** start at the action, as on the site, skip the site's intro when they loop, and have a seek bar and comments.
- **Clips**: watch, sort and filter them, and cut your own out of a video (up to 3 minutes): section, shape, cover and
  title. Or make a **GIF** of 1 to 10 seconds. Both only where the uploader allows it; both are public on the site, and
  you can delete them again.
- **Below a video**: the other pornstars and models in it, related videos and, signed in, the ones recommended to you,
  the playlists that contain it, the languages spoken in it, reporting it, and hiding its uploader.
- **Hold-to-preview**: long-press a thumbnail to play its muted clip. It can also play by itself while you scroll, or be
  off, and be limited to Wi-Fi.
- **Photos and GIFs** like in a gallery: swipe to the next one of the list or album, pinch or double-tap to zoom, tap for
  the photo alone, pull it down to go back.
- **Comments** on videos, Shorts, GIFs, photos and playlists: read all of them, sort, post, reply, vote and report.

### Community

- **Your feed and everyone's**, with filters; posts with comments and votes; writing posts; sharing a video to your stream.
- **Members**: search by name, age, gender and more, and the site's lists (most viewed, top commenters and others).
- **Messages** with requests, **notifications**, **contests** and the hall of fame.
- Community and Clips are under **You** and **Explore → More**, and each can have a button in the bottom bar.

### Your account and lists

- **Sign in** with e-mail or username through the app's own form, or with Google, X or Discord through the site's page.
  A site page also appears when it asks for a code or a captcha. **Create an account** opens the site in a browser tab;
  afterwards you sign in here. **Forgot password** takes your address and shows the site's captcha in the app. Several
  accounts are supported; **Remember password** is off by default. Cookies are kept encrypted
  (AES-GCM, key in the Android Keystore).
- **Account on the site** (Settings): e-mails, who sees what, signed-in devices and blocked members. Password, e-mail
  address and username open the site's page inside the app, because it asks for a captcha.
  It looks like a browser tab but knows your account; its ⋮ menu opens the page in your browser.
- **Account pictures**: each account can have its own picture or color in the app, to tell them apart. Nothing is uploaded.
- **Library**: Favorites, Liked, Watch later, playlists (yours and others'), favorite photos and GIFs, your comments,
  subscriptions with their new videos, and history. Rows can be removed, with Undo. Favorites, Liked and Watch later play
  in one go or shuffled, like a playlist.
- **History** has two lists: what you watched on this phone, and what the site remembers. The site's list can be searched,
  and videos can be taken out of both.
- **Playlists** show their owner, description, tags, rating and comments. Of your own you can change title, tags,
  description and privacy, remove the watched videos or all of them, and delete the playlist.
- **Offline-first**: likes, favorites, Watch later, playlists and subscriptions change at once and are sent by a queue that
  waits out rate limits, also after you close the app. Each waiting change can be removed; one whose playlist or video
  was deleted meanwhile is dropped with a message.
- **Per account**: history, lists, search history, downloads and waiting changes are kept separately for each account.
  Images, settings and the rules of **Hidden videos** are shared.
- **Notifications** for new videos of your subscriptions, off by default, looked up every 3, 6, 12 or 24 hours. They name
  nobody unless you switch **Show names** on.

### Downloads

- **Videos** with a chosen quality, file name and metadata (title, channel, tags, pornstars, date, URL, video ID written into
  the MP4 without re-encoding); **photos**, whole **albums**, and **GIFs** as GIF or MP4, to swipe through offline.
- Saved in the app or in a folder you choose. A picked folder gets a hidden index (`.phmobile-downloads.json`), so after
  reinstalling, choosing the same folder brings the old downloads back.
- The app downloads by itself and shows a notification with progress, size and speed, Pause, Resume and Cancel. A
  downloaded video keeps its whole page: channel, comments and related videos.

### Privacy

- **Privacy mode**: a switch in **You** and in **Settings → Privacy**. Videos, search and lists load without your login, so
  the site logs nothing, and the phone keeps no history, position or search. Likes, favorites, playlists, subscriptions,
  comments and posts are blocked and say why. Your own lists stay readable.
- **VPN** (**Settings → VPN**, also on the sign-in page; off by default): hides your address from the site and the site from
  your internet provider. [Tor](https://www.torproject.org) is built in and needs no account; or import the WireGuard file
  of a VPN of your own. Only this app goes through it. While it is on but not connected, the app loads nothing. If your
  server is in a country where such sites must check their visitors' age or identity, or are forbidden, the app warns
  before it uses it. Tor only leaves in countries without such laws (list of December 2026, in `vpn/Countries.kt`).
- **App lock**: PIN or password (only a salted PBKDF2 hash is kept), fingerprint or face unlock, re-lock timing, optional
  screenshot blocking.
- **Disguise** (**Settings → Privacy → App name and icon**): show the app as Calculator, Camera, Gallery or Notes, or give it
  any name with an icon from an installed icon pack or your own image. Android has no call that renames an installed app,
  so a custom name or icon goes on a small helper app that PH Mobile builds and signs on the phone. To undo, pick a
  built-in icon under its own name, or uninstall the helper app.
- **No ads**: the app parses pages instead of showing them, so banners, pop-unders and overlays never load. Premium, paid,
  partner and advertising links are dropped. Where a site page is shown, it runs with **uBlock Origin's default filter
  lists**, refreshed weekly. Details are in [docs/site-map.md §7](docs/site-map.md).
- **Links**: pages of the site open in the app, others in a browser tab over it. Links to the site from other apps open in
  PH Mobile if you turn that on under **Settings → Privacy → Open by default**.

### Look and language

- **Two styles**: the app's own in pure AMOLED black with an orange accent (also dark gray, light, or follow system), or
  **Material You** with colors from the wallpaper (Android 12+) or from the accent. Eight preset accents or one of your own.
- **Languages**: the app in 16 languages (English, German, French, Italian, Portuguese, Spanish, Russian, Polish, Japanese,
  Dutch, Filipino, Arabic, Romanian, Czech, Chinese and Slovak), and titles and categories in the 15 the site has. Both
  are under **Settings → Language**.
- **Bottom bar**: up to 5 buttons of your choice, in your order.
- **Opening animation**: a ~3.9 s intro on a cold start, redrawn in code after the site's. Tap to skip; turn it off under
  **Settings → Layout**.

  ![The intro's stages: REC, laptop upload, play button and cursor, wordmark](docs/screenshots/intro.png)

- **Backup**: export and import settings, hidden videos, history, local lists, waiting changes, account pictures and,
  encrypted with a password, accounts. **Diagnostics**: a small redacted log to view and share (Settings → About).

## Known limitations

- **No icon until the first start.** Android 10 and later put an "App info" entry in the app list for any app that
  turns off an entry its manifest had on. For PH Mobile to leave the app list to its helper app (see Disguise), all
  its entries are off in the manifest and it turns one on when it first runs. After a fresh install, open it once
  with the installer's **Open** button or from **Settings → Apps → Pornhub → Open**; its icon then appears and stays.
  The same applies if you uninstall the helper app while PH Mobile is force-stopped.

- **A dislike can't be checked.** The site answers most ratings with an error page and takes them anyway. For a like the
  app looks at your liked videos; a dislike shows up nowhere on the site, so the app sends it once and counts it as done.
- **Google may refuse to sign you in** inside an app. Then use **Forgot password** to give the account a password of its own,
  and sign in with that.
- **Privacy mode hides you from the site's history, not from the network.** Your provider and the site still see your
  address, unless you switch the VPN on. A video the site only shows to signed-in members does not open.
- **Tor is slow at times.** Volunteers carry the traffic. If pages are slow or do not load, take a **New route** in
  **Settings → VPN**. Links that open in a browser tab do not go through the VPN.
- **Cosmetic filtering is partial.** uBO scriptlets (`+js()`) and procedural cosmetic filters (`:has-text`, `:style`, …) need
  uBO's own runtime and are skipped. Network rules, exceptions and plain CSS rules are applied.
- **VR view needs a phone with motion sensors** to look around by turning it; dragging works on every phone.

## Requirements

- JDK 21 (Gradle's daemon is pinned to 21 in `gradle/gradle-daemon-jvm.properties`)
- Android SDK with **platform 37.2** (`platforms;android-37.2`) and build-tools 37. The library with Tor needs
  compileSdk 37.2.
- Device: Android 10 (API 29) or newer. Target device: Xiaomi 15T Pro.

## Building

```sh
./gradlew :extractor:test          # parser + ContentFilter tests against redacted fixtures
./gradlew :extractor:test -PfilterLists=/dir/with/lists   # also test FilterEngine against real uBO lists
./gradlew :app:testDebugUnitTest   # the app's own tests: rules, texts in all languages, streaming, helper app
./gradlew assembleDebug            # app/build/outputs/apk/debug/app-debug.apk
./gradlew :app:assembleDebug -PminifyDebug   # debug build shrunk like the release
./gradlew assembleRelease          # app/build/outputs/apk/release/app-release.apk (R8-shrunk)
```

A debug build started with `adb shell am start -n red.elevated.phmobile.debug/red.elevated.phmobile.MainActivity --ez demo true`
runs in demo mode: made-up videos, no site and no account.

The release APK is signed with your machine's debug key. To sign it with your own key, set `PH_KEYSTORE` (path to the
keystore), `PH_KEYSTORE_PASSWORD`, `PH_KEY_ALIAS` and `PH_KEY_PASSWORD` before building, or put `storeFile`,
`storePassword`, `keyAlias` and `keyPassword` in `~/.android/ph-mobile/release.properties`.

The [Build workflow](.github/workflows/build.yml) runs the tests of both modules and builds the release APK, for pushes to
`master`, tags and pull requests.
Pushing a tag such as `1.0.0` publishes a release with the APK when the release key is stored in the repository
secrets named at the top of the workflow; the notes come from that version's section in [CHANGELOG.md](CHANGELOG.md).
Without the secrets the workflow only builds, and the APK is attached to the release by hand.

## Installing (sideload)

Download `ph-mobile-<version>.apk` from the [latest release][releases] and open it on the phone, or install it with
`adb install -r ph-mobile-<version>.apk`. Releases are signed with the same key, so a new one installs over the last.
On the phone the app is called **Pornhub**. After the first install, tap **Open** in the installer, or open it from
**Settings → Apps**: its icon appears once it has run (see [Known limitations](#known-limitations)).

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

1. Record the pages in a browser that is signed in, into `captures/`: a HAR file of the DevTools, or one JSON object per
   line with `type`, `url` and `body`. This folder is git-ignored, because recordings contain live session cookies.
2. Look at the endpoints with `python3 -I tools/har_analyze.py --summary captures/*.har`. To dump one request with
   its secrets redacted, use `--show=REGEX`. `--endpoints` lists every page and call in one table;
   [docs/site-map.md](docs/site-map.md) ("Coverage") says which part of the app uses which.
3. Make test pages out of them. `tools/make_samples.py` keeps only the structure of a page and makes up everything else;
   `tools/make_fixtures.py` keeps the page and takes out what is secret (then run `tools/scrub_fixtures.py` on lists of
   an account). A few lines of HTML written by hand in the test are often enough.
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

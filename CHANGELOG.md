# Changelog

## 1.2.0

- **App name and icon**: a custom name or icon is now a real entry in the app list, not a home-screen shortcut.
  The app builds a small helper app with your name and icon that opens PH Mobile, and Android asks you to install
  it; PH Mobile's own entry then leaves the app list. To undo, pick a built-in icon under its own name, or
  uninstall the helper app. A shortcut made by an older version is turned off: remove it from the home screen.
- A picked image and an adaptive icon from an icon pack now fill the launcher's icon shape.
- New permissions for this: install and remove apps (only ever the helper app, and Android asks you first).
- The app's icon now appears when it first runs. After a fresh install, open it once with the installer's **Open**
  button or from **Settings → Apps → Pornhub → Open**. If the icon is gone after updating from 1.1.0, do the same.

## 1.1.0

- The app ID is now `red.elevated.phmobile` (it was `com.pornhub.android`). Android treats it as a new app: uninstall
  1.0.0 first. To keep your data, export a backup under **Settings → Backup & restore** before you uninstall and
  restore it in the new version.
- The code is now licensed under GPL-3.0-or-later.

## 1.0.0

First release.

- Browse Home, Explore (categories, pornstars, models, channels), Shorts, GIFs, photos, playlists and search in the
  Straight, Gay, Sapphic and Trans sections.
- Video player with quality choice, mini player, fullscreen gestures, background playback and downloads.
- Your account: favourites, likes, Watch later, playlists, subscriptions, comments and watch history. Changes made
  offline are sent when the site is reachable again.
- **Continue watching** on Home: a partly watched video leaves the row 24 hours after you last opened it. It stays in
  the watch history.
- Appearance: the default look or Material You, AMOLED black, dark, light or system theme, and a custom accent.
- Privacy: app lock, custom app name and icon, ad and tracker blocking.
- Opening animation on a cold start; tap to skip, or turn it off under **Settings → Layout**.

# OnlyFy

OnlyFy is an independent Android app for Spotify's web player. It always loads Spotify with a **desktop user agent**. On phones, users can optionally enable a responsive layout without switching to Spotify's mobile website.

## Mobile layout

Tap the profile picture and switch **Mobile layout** on or off.

- **Off (default):** Spotify's original desktop layout, with no OnlyFy layout overrides.
- **On:** fits Spotify’s original desktop web controls to the phone. Use the top navigation for Home, Search and Library. Spotify’s Lyrics and Queue buttons open their panels between the navigation and player.

The preference is saved on the device. Spotify's desktop site and desktop user agent remain in use in both modes.

## Download and install

Download the single APK from the [latest GitHub release](https://github.com/gatofile/OnlyFy/releases/latest).

Android 8.0+ is required. Install over the existing app to preserve sign-in. Version 1.3.0.3 offers the upgrade in the app and opens the browser for the APK. Version 1.3.0.1 needs a manual download.

## Open shared Spotify links (1.3.4 and later)

OnlyFy supports `open.spotify.com`, `spotify.link`, `spotify.app.link` and standard `spotify:` content links, whether OnlyFy is already running or closed.

On Android 12 and newer, Spotify owns the web domains, so Android requires you to approve them manually once. The first time you open OnlyFy 1.3.4, tap **Activate links** on the one-time setup prompt to open Android's settings. You can reopen it later by long-pressing the OnlyFy icon and choosing **Settings → Open Spotify links → Activate links**. Then turn on **Open supported links** and select the available Spotify domains (on some devices: App info → Open by default). If the official Spotify app has claimed the domains, turn off its supported links first. Some apps that use their own embedded browser may require choosing Open in external app.

## Android Auto (1.4.0.0 and later)

OnlyFy exposes the native Android Auto media interface through a media browser connected to its existing Android media session. While parked, sign in to OnlyFy and start a song on your phone. Connect to Android Auto, then select OnlyFy in the car's media apps. The car can show the current track, artist and artwork and control play/pause, stop, next/previous and seeking when those actions are supported by the web player.

OnlyFy is distributed as a GitHub APK, not a Play Store automotive app. If it does not appear in the Android Auto launcher, follow Google's [developer-mode and unknown sources testing instructions](https://developer.android.com/training/cars/testing#unknown-sources) while parked, then reconnect Android Auto. Only enable the testing option for APKs you trust.

This first car integration browses the current playback session, not the complete Spotify catalog or library. A cold car connection does not launch a phone Activity, sign in, or start audio automatically; prepare music on your phone while parked first. Swiping OnlyFy away stops playback. Android Auto support is distinct from a standalone Android Automotive OS app.

## Updates in 1.3.0.4 and later

OnlyFy checks GitHub when opened or resumed, at most once every five minutes. Long-press the launcher icon and choose **Settings → Check for updates** to check immediately. Downloads stay in OnlyFy. The app verifies the checksum, package, version and signer before offering installation.

To download future updates automatically, choose **Settings → Automatic updates → Download automatically on unmetered networks**. By default the app asks first. Android may ask you to allow installations from OnlyFy and confirms the update. If you leave the app or interrupt a download, check again after reopening it.

## Features

- Persistent Spotify web sign-in
- uBlock Origin content blocking
- Background playback and Android lock-screen media controls
- Optional responsive layout switch in Spotify's profile menu
- Dark browser canvas
- Optional warning about conflicts with the official Spotify Android app
- In-app update checks from GitHub

OnlyFy uses Spotify's web player, so available streaming quality and features are subject to Spotify's web-player limits. It does not unlock Premium, offline downloads or account restrictions.

## Technical details

| Component | Technology |
| --- | --- |
| App code | Java 17 |
| Browser engine | Mozilla GeckoView 160 |
| Content blocker | uBlock Origin 1.76.0 WebExtension |
| Build system | Gradle / Android Gradle Plugin |
| Package | `app.onlyfi` |

## Build from source

Install JDK 17 or later and Android SDK Platform 37.2. Run:

```sh
./gradlew :app:assembleRelease
```

On Windows, use `gradlew.bat`.

## License

The application source is licensed under the [GNU GPL v3](LICENSE). See [Third-party notices](THIRD_PARTY_NOTICES.txt) for bundled components and their licenses.

## About

OnlyFy is an independent app, unaffiliated with Spotify.

## Experimental 1.4.1 direct browser projection

This prerelease asks the car host to launch the existing `MainActivity` as a
parked browser, using the ordinary `CAR_LAUNCHER` and `APP_BROWSER` intent
categories. The actual GeckoView and signed-in Spotify session are reused.
There is no screen capture, alternate web player, game classification, or
override of driver-distraction restrictions.

Google officially supports only games as projected parked activities on
Android Auto; web browsers are supported as parked apps on Android Automotive
OS. Therefore Android Auto may omit or reject the experimental browser entry.
Test only while parked. The existing native media integration remains available.

Install the signed prerelease manually. It does not replace the stable
automatic-update feed. Android normally prevents installing older version
codes over a newer app, so reverting to 1.4.0.08 may require uninstalling
the test build (which can remove local sign-in and settings).

## Experimental 1.4.1b — browser only

This prerelease removes the native Android Auto media-browser declaration and the background web-to-car catalog bridge. The genuine parked browser launcher is the only requested car entry. If Android Auto rejects it, OnlyFy will not appear in the car launcher at all. The phone player and Android media notification remain supported. Test only while parked.

Beta updates is an opt-in setting (off by default); when on, checks compare the newest eligible prerelease metadata with the stable update feed by Android versionCode. Turning it off leaves stable checks only, and the automatic updates setting independently controls checks on app open. The 1.4.1b test build is a prerelease, never the default stable feed.

## Experimental 1.4.1.01b — reset to native media player

This beta restores the Android Auto media service. It has only one Player entry
and the car's native Now Playing display, with real artwork, title, artist,
play/pause, next/previous and seek when supported by Spotify. No projected
browser, Home, Library, Search or catalog synchronization. Connecting the car
does not start music. Pressing Play resumes an existing track or opens the
signed-in web player privately and selects an actual song/album/playlist.
Cold starts still depend on Spotify loading and a valid signed-in account.
Only the Android Auto host controls the final layout. Use Beta updates in
OnlyFy settings to receive this prerelease; the stable feed is unchanged.

## Experimental 1.4.1.02b — Now Playing and playback modes

Removes the Player folder and active song list; the native media session
continues to supply Now Playing. A direct, playable root item is offered only
when idle as a cold-Play fallback for hosts that support it. Shuffle and Loop
(custom actions in that order) reflect and change the Spotify player controls.
Repeat cycles off, all and one. The host chooses the actual placement, order,
overflow menu and first screen. No new browse tabs or browser projection.
Beta opt-in only.


## Stable 1.5.00 — native Android Auto

Promotes the working 1.4.1.02b implementation without the 1.4.1.03b
experimental template. The phone playback and native car player are unchanged
apart from release version metadata. The newer app and extension versions allow
an in-place update from both previous stable and beta builds. Stable updates
are available even with Beta updates disabled. Android Auto still determines
which controls appear and whether it initially displays the browse surface.

## Experimental 1.5.01b — Android Auto library

Adds native browse tabs for Home, Library (playlists, artists, albums and liked songs), Search and Queue. Browsing requests read rendered Spotify web controls, with a bounded in-memory cache; the existing GeckoView player is retained. The host chooses which categories and search controls are shown. Sign in on the phone first. Catalog navigation can be slow or incomplete on cold starts or if Spotify changes its site; some content requires a page navigation and may interrupt audio. No account restrictions are changed. This build is a prerelease; enable Beta updates to opt in.

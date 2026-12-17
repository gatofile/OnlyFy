# OnlyFy

OnlyFy is an independent Android app for Spotify's web player. Version 1.1.7 is provided in two editions so you can choose the interface that works best on your phone.

## Choose your edition

- **OnlyFy 1.1.7 — Desktop:** restores Spotify's original desktop website without the experimental phone-layout CSS.
- **OnlyFy 1.1.7B — Mobile:** uses Spotify's mobile browser layout and adds a responsive native playback bar with previous, play/pause and next controls. The bar is laid out by Android and adapts to the available screen width.

The two editions use separate Android package IDs, so you can install both at the same time and compare them. They keep separate app data and sign-ins.

## Download and install

Download both APKs from the [OnlyFy 1.1.7 GitHub release](https://github.com/gatofile/OnlyFy/releases/tag/v1.1.7):

- `OnlyFy-1.1.7.apk` — desktop edition
- `OnlyFy-1.1.7B.apk` — mobile edition

Android 8.0+ is required. Open the APK, allow installation from that source if prompted, and tap Install.

## Features

- Persistent Spotify web sign-in per edition
- uBlock Origin content blocking
- Background playback and Android lock-screen media controls
- Previous, play/pause and next controls in the mobile edition
- Dark browser canvas
- Optional warning about conflicts with the official Spotify Android app

OnlyFy uses Spotify's web player, so available streaming quality and features are subject to Spotify's web-player limits. It does not unlock Premium, offline downloads or account restrictions.

## Technical details

| Component | Technology |
| --- | --- |
| App code | Java 17 |
| Browser engine | Mozilla GeckoView 160 |
| Content blocker | uBlock Origin 1.76.0 WebExtension |
| Build system | Gradle / Android Gradle Plugin |
| Desktop package | `app.onlyfi` |
| Mobile package | `app.onlyfi.mobile` |

## Build from source

Install JDK 17 or later and Android SDK Platform 37.2. Run:

```sh
./gradlew :app:assembleDesktopRelease :app:assembleMobileRelease
```

On Windows, use `gradlew.bat`.

## License

The application source is licensed under the [GNU GPL v3](LICENSE). See [Third-party notices](THIRD_PARTY_NOTICES.txt) for bundled components and their licenses.

## About

OnlyFy is an independent app, unaffiliated with Spotify.

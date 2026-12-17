# OnlyFy

OnlyFy is an independent Android app for Spotify's web player. It always loads Spotify with a **desktop user agent**. On phones, users can optionally enable a responsive layout without switching to Spotify's mobile website.

## Mobile layout

Open Spotify's profile menu using the picture in the top-right corner and switch **Mobile layout** on or off.

- **Off (default):** Spotify's original desktop layout, with no OnlyFy layout overrides.
- **On:** applies custom CSS to adapt the desktop site to a narrow portrait screen, reducing horizontal overflow and making content grids fit the available width.

The preference is saved on the device. Spotify's desktop site and desktop user agent remain in use in both modes.

## Download and install

Download the single APK from the [OnlyFy 1.1.8 GitHub release](https://github.com/gatofile/OnlyFy/releases/tag/v1.1.8).

Android 8.0+ is required. Install over OnlyFy 1.1.7 to keep the existing app identity and sign-in.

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

<p align="center">
  <img src="docs/images/banner.png" alt="OnlyFy: Spotify’s web player, made for your phone and car" width="100%">
</p>

# OnlyFy

An unofficial Android app that turns Spotify’s web player into a phone app, with its own Android Auto screens, home screen widgets, an equalizer and a sleep timer. Free and open source.

**[Download the latest APK](https://github.com/gatofile/OnlyFy/releases/latest)** · [Guide](docs/guide.md) · [Report a problem](https://github.com/gatofile/OnlyFy/issues/new/choose) · [Support on Ko-fi](https://ko-fi.com/gatofile)

<!-- Screenshots: add the files to docs/images, then remove this line and the closing line below.
<p align="center">
  <img src="docs/images/player.png" alt="Expanded player" width="24%">
  <img src="docs/images/home.png" alt="Home" width="24%">
  <img src="docs/images/widgets.png" alt="Home screen widgets" width="24%">
  <img src="docs/images/equalizer.png" alt="Equalizer" width="24%">
</p>
<p align="center">
  <img src="docs/images/android-auto.png" alt="OnlyFy in Android Auto" width="98%">
</p>
-->

## Features

- **Android Auto**: browse Home, Library and Queue, search, and control playback from the car’s own media screens.
- **Phone layout**: Spotify’s desktop page fitted to a phone, with a full-screen player, lyrics, queue and swipes.
- **Background playback**: keeps playing with the screen off, with controls on the lock screen and in notifications.
- **Five home screen widgets** that take their color from the song’s cover.
- **Equalizer** with ten bands and 21 presets, and a **sleep timer** that fades the music out.
- **Your look**: black theme and your own accent color.
- **Ad blocking** with uBlock Origin built in, which you can turn off.
- **32 languages**, the same ones as Spotify.

The [guide](docs/guide.md) explains every feature and setting.

## Install

1. Download OnlyFy from the latest GitHub release. Use the **standard APK** if you’re unsure which to pick. The **ARM64 APK** is smaller and requires an ARM64 Android device, but updates inside the app always download the standard APK.
2. Open the APK and follow Android’s installation prompts. You may need to allow installs from the app that opened the APK.
3. Open OnlyFy and sign in to Spotify. Install updates over the existing copy to keep your sign-in and settings.

**Requirements** — Android 8.0 or newer, an internet connection, and a Spotify account.

**Updates**: OnlyFy checks GitHub for new versions and asks before downloading one. You can also follow the releases with [Obtainium](https://github.com/ImranR98/Obtainium): add `https://github.com/gatofile/OnlyFy` and pick the standard APK.

**Android Auto**: sign in on the phone first, then pick **OnlyFy** from the car’s media apps. If it isn’t listed, see [Android Auto in the guide](docs/guide.md#android-auto).

## Help and ideas

Found a bug? Use **OnlyFy settings → Report a problem** in the app, or [open an issue](https://github.com/gatofile/OnlyFy/issues/new/choose). Questions and ideas are welcome in [Discussions](https://github.com/gatofile/OnlyFy/discussions). If you like OnlyFy, a star helps other people find it.

## Spotify account and playback

OnlyFy is unaffiliated with Spotify. Your Spotify account determines access to content and features, and audio quality follows Spotify’s web player. Premium features require the corresponding Spotify subscription. The app includes the uBlock Origin WebExtension and stores your Spotify sign-in in its local browser profile.

## Build and license

The app uses Java 17, Gradle, and Mozilla GeckoView. Its Android package is `app.onlyfi`. For the version shipped in a GitHub release, check out that release’s tag.

Install JDK 17 and Android SDK Platform 37.2, then run `./gradlew :app:assembleRelease`. On Windows, run `.\gradlew.bat :app:assembleRelease`. The local release APK is unsigned by default.

[GNU GPL v3](LICENSE) · [Third-party notices](THIRD_PARTY_NOTICES.txt)

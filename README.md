# OnlyFy

OnlyFy is an Android browser that opens Spotify's desktop web player with a responsive phone layout. It includes uBlock Origin, keeps you signed in between sessions, and supports background audio with silent lock-screen media controls. It also warns about possible conflicts with the official Spotify Android app.

## Download and install

**[Download OnlyFy v1.1.5 for Android](https://github.com/gatofile/OnlyFy/releases/download/v1.1.5/OnlyFy-1.1.3.apk)** · Android 8.0+ · 255 MB

1. Download the APK to your Android device and open it.
2. If Android asks for permission, enable **Allow from this source** for the app that opened the APK.
3. Tap **Install**, then open OnlyFy.

If you have OnlyFy 1.1.0, install 1.1.1 manually and sign in once. The apps can sit side by side. For later versions, long-press the OnlyFy launcher icon, choose **Settings**, and tap **Check for updates**.

See [GitHub Releases](https://github.com/gatofile/OnlyFy/releases) for the APK and its SHA-256 checksum.

## Technical details

| Component | Technology |
| --- | --- |
| App code | Java 17 |
| Bundled dependencies | Kotlin standard library |
| Browser engine | Mozilla GeckoView 160 |
| Content blocker | uBlock Origin 1.76.0 WebExtension |
| Build system | Gradle 9.3.1, Android Gradle Plugin 9.1.1, Android SDK 37 |
| Android package | `app.onlyfi` |

## Build from source

Install JDK 17 or later, Android SDK Platform 37 and Android Build Tools
36.0.0. Set `ANDROID_HOME` to your SDK directory and run the Gradle wrapper
from the repository root.

```sh
./gradlew :app:assembleDebug
```

On Windows, run `gradlew.bat :app:assembleDebug`. Gradle writes the APK to
`app/build/outputs/apk/debug/`. See the [app notes](README.txt) for release
signing and device tests.

## License

The application source is licensed under the [GNU GPL v3](LICENSE).
See [Third-party notices](THIRD_PARTY_NOTICES.txt) for bundled components and
their licenses.

## Build and release

With JDK 17 or newer and Android SDK Platform 37.2 installed, run
`./gradlew :app:assembleDebug` to build a debug APK. See [RELEASING.md](RELEASING.md)
for release signing and the update feed.

## About

OnlyFy is an independent app, unaffiliated with Spotify or OnlyFans.

# OnlyFy

OnlyFy is an Android browser that opens the desktop Spotify web player. It includes uBlock Origin, keeps you signed in between sessions, and supports background audio with silent lock-screen media controls.

## Download and install

**[Download OnlyFy v1.1.0 for Android](https://github.com/gatofile/OnlyFy/releases/download/OnlyFy-1.1.0/OnlyFy-1.1.0.apk)** · Android 8.0+ · 255 MB

1. Download the APK to your Android device and open it.
2. If Android asks for permission, enable **Allow from this source** for the app that opened the APK.
3. Tap **Install**, then open OnlyFy.

See [GitHub Releases](https://github.com/gatofile/OnlyFy/releases) for the APK and its SHA-256 checksum.

## Technical details

| Component | Technology |
| --- | --- |
| App code | Java 17 |
| Bundled dependencies | Kotlin standard library |
| Browser engine | Mozilla GeckoView 160 |
| Content blocker | uBlock Origin 1.76.0 WebExtension |
| Build system | Gradle 9.3.1, Android Gradle Plugin 9.1.1, Android SDK 37 |
| Android package | `app.onlyfy` |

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

## About

OnlyFy is an independent app, unaffiliated with Spotify or OnlyFans.

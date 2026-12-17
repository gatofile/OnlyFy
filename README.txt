OnlyFy 1.3.0.6

Independent Android 8.0+ browser dedicated to https://open.spotify.com/ with a desktop user agent. Turn on Mobile layout in the profile menu to use the phone viewport and use the bottom navigation to switch between Home, Search and Library. Tap the current track to open Now Playing and access Lyrics and Queue. Includes uBlock Origin, persistent sign-in, a dark startup with a blue Spotify-style icon and OnlyFy wordmark, background audio and silent Android media-session controls. Separate application ID app.onlyfi; installs alongside OnlyTube.

Spotify playback uses the device's Widevine DRM through GeckoView. Protected-content permission is allowed only for Spotify player/account origins. This app does not unlock Premium, downloads or bypass Spotify account restrictions. Blocking effectiveness and Spotify browser compatibility may change. Login is retained until logout, clearing data, uninstall or server session expiry. Some third-party login providers may restrict embedded browsers; use Spotify email sign-in if needed.

Press Home or lock the screen for background audio. One silent media notification exposes track metadata and artwork when supplied, play/pause/stop and next/previous/seek when supported by the website. No general notification permission prompt. Recents dismissal stops playback and closes the app. PiP is disabled. Long-press the launcher icon for Settings or Spotify home.

Checks GitHub for updates when opened, with a five-minute cooldown during quick app switching. Downloads verified APKs in the app. Select Automatic updates in Settings to download on unmetered networks. Android confirms installation. Install over this app to preserve login. The release feed becomes active when the public GitHub release is published. The APK includes ARM64, ARMv7 and x86-64. A real Spotify account and DRM-capable phone are required for end-to-end Spotify music playback; the emulator test exercises local media, background audio and Android media controls without an account.

Build with JDK 17+, Android SDK 37.2 and Build Tools 36.0.0: ./gradlew :app:assembleDebug. Release builds use ONLYFY_KEYSTORE and ONLYFY_KEY_PASSWORD, alias onlyfy. Signing secrets are supplied externally and never included in this source archive.

Independent project, not affiliated with Spotify or OnlyFans. App source GPLv3. GeckoView MPL2; uBlock Origin GPLv3; bundled Montserrat and Damion font outlines OFL1.1. See THIRD_PARTY_NOTICES.txt and bundled license texts.

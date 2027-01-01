# OnlyFy

OnlyFy is an independent Android app that runs Spotify’s desktop web player in GeckoView. It adds a phone-friendly layout, background playback with Android media controls, home screen widgets, a sleep timer, an equalizer, your own accent color, and a native Android Auto interface. It speaks all 32 languages of Spotify. Sign in with your existing Spotify account.

[Download the latest stable APK](https://github.com/gatofile/OnlyFy/releases/latest) · [Browse all releases](https://github.com/gatofile/OnlyFy/releases) · [Report an issue](https://github.com/gatofile/OnlyFy/issues) · [Support on Ko-fi](https://ko-fi.com/gatofile)

## Install

1. Download OnlyFy from the latest GitHub release. Use the **standard APK** if you’re unsure which to pick. The **ARM64 APK** is smaller and requires an ARM64 Android device, but updates inside the app always download the standard APK.
2. Open the APK and follow Android’s installation prompts. You may need to allow installs from the app that opened the APK.
3. Open OnlyFy and sign in to Spotify. Install updates over the existing copy to keep your sign-in and settings.

**Requirements** — Android 8.0 or newer, an internet connection, and a Spotify account.

## Phone player

- **Startup progress** shows Spotify page loading and when OnlyFy is preparing the player. A page that is already visible opens even if it is slow to finish. If loading stalls, the screen offers **Tap to retry**, and OnlyFy tries again by itself when a lost connection returns.
- **Mobile layout** is on by default. It fits Spotify’s desktop web controls to a phone and keeps Home, Library, Search, Lyrics, and Queue accessible. It cannot be zoomed, so the page never shifts by accident. Turn it off in **OnlyFy settings** to use the desktop layout, where you can zoom.
- **Expanded player** opens when you tap the artwork, song title, or artist in the bottom player. It includes the larger cover, playback controls, progress bar, a song-options menu, and a **sleep timer**.
- **Choose a device**: when Spotify shows the **Playing on …** bar, tap it to pick where the music plays. It is under the small player and in the expanded player.
- **Sleep timer** has a wheel for hours and one for minutes, up to 24 hours, and can also stop at the end of the song. It fades the music out over the last 30 seconds and remembers the last time you used. Closing OnlyFy from Recents turns it off.
- **Back** closes an open menu first, then returns to the screen or page you came from.
- **Library menus**: every playlist, artist, album and folder in the library has a three-dot button with Spotify’s own menu for it.
- **Swipes**: left or right on the big cover in the expanded player changes the song. Down closes the expanded player, Lyrics or Queue.
- **Home screen widgets** show and control the current song. Your phone’s widget list has five: **OnlyFy player**, **OnlyFy large player**, **OnlyFy cover**, **OnlyFy buttons** and **OnlyFy play button**. They take their color from the song’s cover. If OnlyFy is closed, play starts the music in the background without opening the app. With **YeatiFy** on, the widgets themselves say YeatiFy.
- **No ads**: ads are taken out of the list of songs before Spotify’s player gets to them, and uBlock Origin blocks the rest. If the music stops by itself, OnlyFy starts it again, loading the player again if needed. The ad blocker’s switch is in **More settings**.
- **Background playback** works with the screen off or while using another app. Use Android’s lock-screen media controls or notification shade to control playback. Without music, the page goes to sleep after about half a minute in the background to save battery; Play wakes it. After a phone call the music goes on, unless you paused it yourself. Swiping OnlyFy away from Recents ends phone playback when Android Auto is disconnected. If OnlyFy was the last player you used, Play on your car, headphones or watch starts the music again, also when OnlyFy is closed.
- **Language** follows Spotify, or the one you choose in **More settings**. It applies to the phone, the car and the widgets. The phone layout, the menus and Android Auto recognize Spotify’s buttons in all 32 languages. The notes in What’s new are in English.
- **Equalizer** in **More settings** has ten bars and 21 presets. It changes only the sound of OnlyFy; on Android 8 it switches off while another app plays.
- **Black theme** and **Accent color** in **More settings** change the look of Spotify’s page, its pop-up messages and OnlyFy’s menus.
- **App icon shortcuts**: hold the OnlyFy icon for Continue playing, Search, Liked Songs, Library, Home and Settings. They and Spotify links open without stopping the music, and Search opens ready to type. Many phones show only the first four.
- **Animations** move the expanded player, Lyrics, Queue, menus and pop-ups. Turn them off in **More settings**.
- **What’s new** in OnlyFy settings lists the changes in each version, also offline and for versions whose release was deleted. A **Betas** tab appears next to **Stable** when **Beta updates** is on.
- **More settings** includes the update options, background playback and audio quality information, Spotify app conflict help, a switch for the ad blocker, uBlock Origin settings, freeing up space, player reload, **Restore defaults**, and the optional **YeatiFy** phone name, icon, and splash screen.

To use OnlyFy for shared Spotify links, open **OnlyFy settings → Configure links**, then enable **Open supported links** for the Spotify domains Android lists. If the official Spotify app opens those links instead, disable its supported-link handling in Android settings. OnlyFy also handles standard `spotify:` content links.

## Android Auto

1. While parked, sign in to Spotify in OnlyFy on your phone.
2. Connect your phone to Android Auto and select **OnlyFy** from the car’s media apps.
3. Use **Home** for recommendations, **Library** for your saved items in one list, and **Queue** for upcoming tracks, which stays empty when nothing is queued. The search icon opens the car's keyboard to find anything. Long lists have Android Auto’s own letters to jump to, in cars that support them. Open **Now Playing** for the current song, artwork, and playback controls, including **Shuffle** and **Loop** where supported. **For you**, beside the map, shows playlists, albums and artists from your Home page and Library.

OnlyFy uses Android Auto’s own screens, so it has the same tabs and lists in every car. The car still decides colors, sizes and where its buttons and artwork go. Once you’re signed in, the phone app can stay closed while you browse and control playback from the car. A cold start can take longer: if Spotify is slow, Home first shows its lists from last time. If there is no internet yet, or Spotify misses the first Play, OnlyFy tries again by itself. If a page still fails to load, reopen OnlyFy on the phone and check that Spotify is still signed in.

The **Safety pause** message comes from Android Auto itself, after a lot of scrolling or tapping while driving. OnlyFy cannot turn it off; the letters and the search icon need less scrolling.

**OnlyFy settings → Android Auto** has these options:

- **List size** sets how many songs load before a playlist, album or artist opens: 10 to 100, or the whole list, which is the default. The rest of the songs join the same page a little later. If a very long playlist takes too long to open, choose a smaller size: its first songs then show sooner.
- **Wake up with your car’s Bluetooth** lets Android start OnlyFy when your car’s Bluetooth connects, and again when its sound connects, so that it is ready for Android Auto. It is on, but needs the **Nearby devices** permission, which OnlyFy asks for once, when you open it. OnlyFy does not search for devices, and any Bluetooth device you connect wakes it, without starting the browser or the music. Some cars press Play by themselves when they connect; the music then starts, as with other players. Without Bluetooth, such as a screen that only uses a cable or Wi-Fi, Android Auto has to start OnlyFy by itself. Android 11 and older need no permission for this.
- **Sleep when Android Auto ends** stops the music and takes OnlyFy off the screen when you leave the car, but keeps it ready in the background, so it starts fast the next time. It is on by default.
- **Close app when Android Auto ends** replaces sleeping: OnlyFy ends completely, so it uses no battery between drives, but starts slower. With both off, OnlyFy stays open.
- **Turn on Autostart** only appears on Xiaomi, Redmi and POCO phones that have Autostart off for OnlyFy, which can stop it from opening in the car. The button opens the phone's page for it. OnlyFy also asks once when you open it, and when you choose to close the app after a drive.
- **If OnlyFy still doesn’t start** is a last resort. It opens the phone’s battery settings, where you can choose the option without restrictions.

OnlyFy is distributed through GitHub. If Android Auto hides the app, its **Unknown sources** developer option can help. This feature uses phone-based Android Auto. [Android Auto testing instructions](https://developer.android.com/training/cars/testing#unknown-sources)

## Updates

Open **OnlyFy settings** from Spotify’s profile menu, then **More settings**. Someone on a beta also gets the next stable release.

| Setting | Default | What it does |
| --- | --- | --- |
| **Automatic check** | On | Checks GitHub during startup. If an update is ready when loading finishes, OnlyFy offers it then. A slow result can be shown at the next launch. |
| **Beta updates** | Off | Includes GitHub pre-releases when enabled. Stable releases remain available with this setting off. |
| **Check for updates** | Manual | Checks the selected channel even when automatic checks are off. |

A blue dot on your profile picture shows that an update is waiting. You find it at the top of OnlyFy settings. A download that loses its connection continues where it stopped.

Updates use the standard APK; the smaller ARM64 file stays on the release page for anyone who wants it. OnlyFy asks before downloading, shows what’s new, verifies the APK’s checksum, package, version, and signing certificate, then hands installation to Android for confirmation.

### Version numbers

A version such as `1.6.20270101.003` has three parts:

| Part | Meaning |
| --- | --- |
| `1.6` | The version of OnlyFy |
| `20270101` | The date: year, month, day |
| `003` | The number of the release on that day, starting at `000` |

A `b` at the end, as in `1.6.20270101.003b`, means a beta version. A stable release can have the same number as the beta it was made from. Versions up to 1.5.49.52b used the old numbering.

## Report a problem

**OnlyFy settings → Report a problem** collects the app version, phone model, settings, recent crashes and a log of what OnlyFy did. Tap **What is in the report** to read all of it. The log stays on your phone and holds no names of songs or lists, searches, links or accounts. Nothing is sent until you choose where:

- **Save to Downloads** puts the report with the whole log in a `.txt` file in the Downloads folder. On Android 8 and 9 you choose the folder.
- **Share** sends the report with another app. Very long logs are cut to the newest part.
- **Open GitHub** starts a public issue, for which you need a free GitHub account.

## Spotify account and playback

OnlyFy is unaffiliated with Spotify. Your Spotify account determines access to content and features, and audio quality follows Spotify’s web player. Premium features require the corresponding Spotify subscription. The app includes the uBlock Origin WebExtension and stores your Spotify sign-in in its local browser profile.

## Build and license

The app uses Java 17, Gradle, and Mozilla GeckoView. Its Android package is `app.onlyfi`. For the version shipped in a GitHub release, check out that release’s tag.

Install JDK 17 and Android SDK Platform 37.2, then run `./gradlew :app:assembleRelease`. On Windows, run `.\gradlew.bat :app:assembleRelease`. The local release APK is unsigned by default.

[GNU GPL v3](LICENSE) · [Third-party notices](THIRD_PARTY_NOTICES.txt)

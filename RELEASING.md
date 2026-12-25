# Publishing an OnlyFy update

The 1.3.0.8 workflow builds and publishes the signed APK and update.json
on the first push of its workflow file to main. It targets the triggering
commit, checks the package and version, and verifies the signing certificate.
It tests an in-place upgrade from the previous signed APK on an Android 15 emulator before publishing and verifies the latest feed afterward. It will not overwrite a published release.

Versions are named <version>.<yyyymmdd>.<number of the day>, such as
1.6.20261223.000, with a b at the end for a beta. The extension version in both
manifest.json files leaves out the b and leading zeros (1.6.20261223.0).
Phones only replace the extension when that version differs, so a stable release
with the number of its beta gets a 0 behind it: 1.6.20261225.011b has 1.6.20261225.11
and 1.6.20261225.011 has 1.6.20261225.110.

For a new version, increment versionCode, set versionName in app/build.gradle
and update the About title. When changing the appearance extension, also bump
its version in manifest.json and FyApp.java so installed copies are refreshed.
Write release-notes/<version>.txt, then run scripts/update-history.py <version>
to save the notes in the app; What's new keeps them when a release is deleted.
Prepare a workflow for the new version and check the version, paths and
release notes before pushing to main. Update the previous APK URL, digest and upgrade assertions for each release. Never commit signing material.

Run Mobile web layout to test the signed-out site and simulated player
controls. OnlyFy phone layout visual test enables Mobile layout in a debug
build on an Android emulator. Production builds keep the saved preference.

The app reads /releases/latest/download/update.json. Users on 1.3.0.1 need
to install the new APK manually because that build checks a fixed URL.

OnlyFy 1.1.1 introduced the current signing key and app ID. Install that
version or a later stable release manually when switching from 1.1.0.

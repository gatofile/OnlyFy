# OnlyFy: rules for Claude

OnlyFy is an Android app (Java, GeckoView) that runs Spotify's web player with a phone layout, widgets and Android Auto.
See `README.md` for what it does and `RELEASING.md` for how releases work.

This repo is public. Never commit personal details, passwords or signing files. The signing key and its password are
GitHub Actions secrets (`ONLYFY_RELEASE_KEYSTORE_B64`, `ONLYFY_RELEASE_KEYSTORE_PASSWORD`); the release build signs the app with them.

## Talking to the owner

- Short, direct answers in plain words.
- Send the link of the build when it starts, and say when the version is published.
- Ask for testing only after the version is published.
- Publish only when asked to. Before deleting releases, list them and ask.

## Product decisions

- Android Auto uses only its own built-in media screens (`CarMediaService`), so it looks the same in every car.
  Do not add car templates (`CarAppService`) or other custom car screens.
- Android Auto tabs are Home, Library and Queue, plus the search icon. No Browse tab and no custom letter list.
- In-app updates offer only the normal APK. The smaller ARM64 APK is just a file on the release page.
- Pop-up messages show one at a time, at the bottom, and a new one replaces the old one.
- Back returns to the screen or page the user came from.

## Version numbers

- `1.6.<yyyymmdd>.<number of the day>`, starting at `000`. A `b` at the end means beta: `1.6.20261225.011b`.
- Always raise `versionCode`, for stable releases too. Updates are offered by `versionCode`, so this is what lets beta users move to a stable release.
- The page extension has its own version, without the `b` and leading zeros (`1.6.20261225.11`). Phones load the new page files only
  when it changes. A stable release with the number of its beta gets a `0` behind it (`1.6.20261225.110`).

## Making a release

Change all of these:

1. `app/build.gradle`: `versionCode` and `versionName`.
2. `APP_VERSION` in `app/src/main/assets/appearance/mobile-layout.js`.
3. The extension version in `app/src/main/assets/appearance/manifest.json` and `app/src/debug/assets/appearance/manifest.json`.
4. `release-notes/<version>.txt`, under 1500 characters (the update message cuts off the rest), and the same notes as the first entry
   in `app/src/main/assets/whats-new.json`. Notes for a stable release cover everything since the last stable one,
   and leave out things that were added and removed again in between.
5. `docs/guide.md` when features changed, and `README.md` when the change matters for its short feature list.
6. A new `.github/workflows/build-release-<version>.yml`. Pushing it to `main`, or merging a PR that contains it, builds, tests and publishes the release.

For the workflow:

- Copy the newest one of the same kind: `build-release-1.6.20261225.011b.yml` or later for a beta, `build-release-1.6.20261225.011.yml` or later for a stable release.
- Replace every form of the old version: the name, `versionCode N`, the paths and the group.
- In the upgrade matrix (`previous`), use only releases that still exist: the last stable, and the last beta if there is one.
  All releases before 1.6.20261226.002 were deleted; their tags remain.
- A beta's last step checks that `releases/latest` is still the last stable. Update that tag.
- `1.6.20261225.011`, `1.6.20261226.002`, `1.6.20261228.002`, `1.6.20261230.006` and `1.6.20270101.003` have the number of their beta, so they add the `0` to the extension version (`.\10/` in the upgrade job, and a case in `tests/catalog-car.py`).
  A beta with the number of a stable release that is already out does the same: `1.6.20261231.001b` came after `1.6.20261231.001`.
  A release with a new number uses the normal rule, `.\1/`, as in the `011b` workflow.
- Keep every test. `publish` needs `phone-review`, `app-tests`, `release` and `upgrade`. Do not add `needs` to `release`; it runs beside the tests to save time.
- A newer push of the same workflow cancels the running one. Never overwrite a published release.

A build takes about 10 to 15 minutes. Check it about every minute and start fixing at the first failed job, without waiting for the rest.
Afterwards check that the release has both APKs and `update.json`, and that `update.json` has the new `versionCode`.

## Tests

Run what the change touches before pushing. GitHub runs everything again, including the Android emulator tests.

- Page tests: install `playwright-core` with `npm install --no-save --no-package-lock playwright-core`, then
  `CHROME=<path to Chrome> node tests/mobile-layout.cjs`. The same way: `languages.cjs`, `car-player.cjs`, `car-shuffle.cjs`, `car-catalog.cjs`,
  `car-catalog-dom.cjs`, `phone-performance.cjs`, `all-languages.cjs`.
- Version and Android Auto rules: `python3 tests/catalog-car.py`.
- Java tests (`tests/*Test.java`): compiled with plain `javac`; copy the commands from the newest release workflow.
- App tests on an emulator: `scripts/ci-app-tests.sh` and `scripts/ci-upgrade.sh`.
- The tests use imitation Spotify pages, not a signed-in account. Say so when something could only be confirmed in the real app or a real car.
- Every text shown in the app needs its translations; `tests/languages.cjs` checks this.
- Never look for Spotify's controls by English words alone: use `named(...)`, `says(...)` or `mentions(...)` from `spotify-labels.js`,
  which is written by `scripts/spotify-labels.py`. `tests/all-languages.cjs` checks them in every language.

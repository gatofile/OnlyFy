#!/usr/bin/env bash
# Updates the previous release to the new one on GitHub's emulator, and then tests it.
# One part per emulator: screens or music. Both do the update first.
set -e
part="$1"
# A step that never answers says which one it was, instead of using up the time of the whole job.
adb() {
  local status=0
  timeout "${ADB_LIMIT:-400}" adb "$@" || status=$?
  if [ "$status" = 124 ]; then echo "::error::No answer from: adb $*" >&2; fi
  return "$status"
}
adb shell settings put global hide_error_dialogs 1 && sleep 1
adb install previous.apk
adb shell dumpsys package app.onlyfi | grep -F "versionName=$PREVIOUS_VERSION"
adb logcat -c
adb shell am start -W -n app.onlyfi/app.onlyfy.MainActivity
for attempt in $(seq 15); do adb logcat -d -s OnlyFy:I | grep -F 'Started extension: appearance' && break; sleep 2; done
adb logcat -d -s OnlyFy:I | grep -F 'Started extension: appearance'
adb install -r "OnlyFy-$NEW_VERSION.apk"
adb shell dumpsys package app.onlyfi | grep -F "versionName=$NEW_VERSION"
adb logcat -c
adb shell am start -W -n app.onlyfi/app.onlyfy.MainActivity
for attempt in $(seq 30); do adb logcat -d -s OnlyFy:I | grep -F "Started extension: appearance $EXPECTED_EXTENSION_VERSION" && break; sleep 2; done
adb logcat -d -s OnlyFy:I | grep -F "Started extension: appearance $EXPECTED_EXTENSION_VERSION" || { adb logcat -d -s OnlyFy:V AndroidRuntime:E GeckoView:V; adb logcat -d -b crash; exit 1; }
adb shell pidof app.onlyfi
adb shell am force-stop app.onlyfi
adb shell cmd package query-services --brief -a android.media.browse.MediaBrowserService -p app.onlyfi | tee car-services.txt
grep -F 'app.onlyfi' car-services.txt
# Only Android Auto's own screens: a version that still had OnlyFy's leaves none behind.
if adb shell cmd package query-services --brief -a androidx.car.app.CarAppService -p app.onlyfi | grep -F 'app.onlyfi/'; then exit 1; fi
adb install update-ui-test.apk
case "$part" in
  screens)
    adb shell am instrument -w -e updatePrompt true app.onlyfi.test/app.onlyfy.SmokeInstrumentation | tee update-ui.txt
    if grep -F 'FAIL:' update-ui.txt; then adb logcat -d -s OnlyFyTest:I; adb shell dumpsys window | grep -F mCurrentFocus || true; echo "::error::$(grep -F -m1 'FAIL:' update-ui.txt | head -c 600)"; exit 1; fi
    grep -F 'PASS: update prompt layout and actions.' update-ui.txt
    grep -F 'PASS: startup update timing, no late popup, and reuse on next launch.' update-ui.txt
    grep -F 'PASS: startup progress and retry states.' update-ui.txt
    grep -F 'PASS: OnlyFy settings, automatic updates off, manual check and links.' update-ui.txt
    adb shell am force-stop app.onlyfi
    adb shell am instrument -w -e dialogLayout true app.onlyfi.test/app.onlyfy.SmokeInstrumentation | tee dialog-layout.txt
    if grep -F 'FAIL:' dialog-layout.txt; then echo "::error::$(grep -F -m1 'FAIL:' dialog-layout.txt | head -c 600)"; exit 1; fi
    grep -F 'PASS: GeckoView dialog layout and actions.' dialog-layout.txt
    adb shell am force-stop app.onlyfi
    # Again with animations, which the first round runs without.
    adb shell settings put global animator_duration_scale 1
    adb shell am instrument -w -e dialogLayout true app.onlyfi.test/app.onlyfy.SmokeInstrumentation | tee dialog-motion.txt
    if grep -F 'FAIL:' dialog-motion.txt; then echo "::error::$(grep -F -m1 'FAIL:' dialog-motion.txt | head -c 600)"; exit 1; fi
    grep -F 'PASS: GeckoView dialog layout and actions.' dialog-motion.txt
    adb shell settings put global animator_duration_scale 0
    adb shell am force-stop app.onlyfi
    adb shell pm set-app-links-allowed --user 0 --package app.onlyfi true
    adb shell pm set-app-links-user-selection --user 0 --package app.onlyfi true open.spotify.com spotify.link spotify.app.link
    adb shell pm get-app-links --user 0 app.onlyfi
    adb shell am instrument -w -e spotifyLinks true app.onlyfi.test/app.onlyfy.SmokeInstrumentation | tee spotify-links.txt
    if grep -F 'FAIL:' spotify-links.txt; then echo "::error::$(grep -F -m1 'FAIL:' spotify-links.txt | head -c 600)"; exit 1; fi
    grep -F 'PASS: Spotify links on cold and warm starts.' spotify-links.txt
    adb shell am force-stop app.onlyfi
    adb shell am start -W -a android.intent.action.VIEW -c android.intent.category.BROWSABLE -d https://open.spotify.com/track/4cOdK2wGLETKBW3PvgPWqT | tee link-launch.txt
    grep -F 'Activity: app.onlyfi/app.onlyfy.MainActivity' link-launch.txt
    adb shell am force-stop app.onlyfi
    ;;
  music)
    adb logcat -c
    adb shell am instrument -w -e phoneMedia true app.onlyfi.test/app.onlyfy.SmokeInstrumentation | tee phone-media.txt
    if grep -F 'FAIL:' phone-media.txt; then echo "::error::$(grep -F -m1 'FAIL:' phone-media.txt | head -c 600)"; exit 1; fi
    grep -F 'PASS: phone browser playback, Android player pause/resume, background playback and notification cleanup.' phone-media.txt || { adb logcat -d -b crash; adb logcat -d -s OnlyFy:V AndroidRuntime:E GeckoView:V; adb shell dumpsys notification | grep -F -C 4 app.onlyfi || true; adb shell dumpsys activity services app.onlyfi; exit 1; }
    adb shell am force-stop app.onlyfi
    adb logcat -c
    adb shell am instrument -w -e carEnd true app.onlyfi.test/app.onlyfy.SmokeInstrumentation | tee car-end.txt
    if grep -F 'FAIL:' car-end.txt; then echo "::error::Closing test: $(head -c 600 car-end.txt | tr '\n' ' ')"; exit 1; fi
    adb logcat -d -s OnlyFyCarTest:I | grep -F 'Leaving the car'
    grep -F 'PASS: OnlyFy sleeps after a drive and is ready for the next one.' car-end.txt || { adb logcat -d -b crash; adb logcat -d -s OnlyFy:V OnlyFyCar:V OnlyFyCarTest:V AndroidRuntime:E; exit 1; }
    test "$(adb logcat -d -s OnlyFyCar:I | grep -cF 'Sleeping after Android Auto')" = 2
    if adb shell dumpsys notification --noredact | grep -F 'NotificationRecord(' | grep -F 'pkg=app.onlyfi '; then echo 'The player is still shown'; exit 1; fi
    if adb logcat -d -b crash | grep -F 'app.onlyfi'; then exit 1; fi
    # If chosen, it ends completely, and the car's Bluetooth starts it again.
    adb shell am force-stop app.onlyfi
    adb shell pm grant app.onlyfi android.permission.BLUETOOTH_CONNECT
    adb logcat -c
    adb shell am instrument -w -e carEnd true -e closeCompletely true app.onlyfi.test/app.onlyfy.SmokeInstrumentation | tee car-end-completely.txt
    if grep -F 'FAIL:' car-end-completely.txt; then echo "::error::Complete closing test: $(head -c 600 car-end-completely.txt | tr '\n' ' ')"; exit 1; fi
    adb logcat -d -s OnlyFyCarTest:I | grep -F 'Leaving the car'
    adb logcat -d -s OnlyFyCar:I | grep -F 'Closing completely after Android Auto'
    sleep 5
    if adb shell pidof app.onlyfi; then echo '::error::OnlyFy is still running after the drive'; exit 1; fi
    if adb shell dumpsys notification --noredact | grep -F 'NotificationRecord(' | grep -F 'pkg=app.onlyfi '; then echo 'The player is still shown'; exit 1; fi
    if adb logcat -d -b crash | grep -F 'app.onlyfi'; then exit 1; fi
    # The way Android's Bluetooth sends it: as its own user, and only to apps with the permission.
    adb root
    adb wait-for-device
    adb shell su 1002 am broadcast --user 0 --receiver-include-background --receiver-permission android.permission.BLUETOOTH_CONNECT -a android.bluetooth.device.action.ACL_CONNECTED
    for attempt in $(seq 15); do adb logcat -d -s OnlyFyCar:I | grep -F 'A Bluetooth device connected' && break; sleep 2; done
    adb logcat -d -s OnlyFyCar:I | grep -F 'A Bluetooth device connected' || { echo '::error::The Bluetooth of the car did not start OnlyFy'; adb logcat -d | grep -F 'ACL_CONNECTED' | tail -20; exit 1; }
    adb shell pidof app.onlyfi
    if adb shell ps -A -o NAME | grep -F 'app.onlyfi:'; then echo '::error::Bluetooth also started the browser'; exit 1; fi
    # The sound of the car connects on its own too. Only once it is connected does it count.
    adb shell 'kill -9 $(pidof app.onlyfi)'
    sleep 3
    adb logcat -c
    for state in 1 2; do
      if adb logcat -d -s OnlyFyCar:I | grep -F 'for its sound'; then echo '::error::Sound that still connects counted as connected'; exit 1; fi
      adb shell su 1002 am broadcast --user 0 --receiver-include-background --receiver-permission android.permission.BLUETOOTH_CONNECT -a android.bluetooth.a2dp.profile.action.CONNECTION_STATE_CHANGED --ei android.bluetooth.profile.extra.STATE "$state"
      sleep 3
    done
    for attempt in $(seq 15); do adb logcat -d -s OnlyFyCar:I | grep -F 'for its sound' && break; sleep 2; done
    adb logcat -d -s OnlyFyCar:I | grep -F 'for its sound' || { echo '::error::The sound of the car did not start OnlyFy'; adb logcat -d | grep -F 'a2dp.profile' | tail -20; exit 1; }
    adb shell pidof app.onlyfi
    ;;
  *) echo "Unknown part: $part"; exit 1 ;;
esac

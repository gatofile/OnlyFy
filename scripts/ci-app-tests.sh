#!/usr/bin/env bash
# Tests of the debug app on GitHub's emulator, one part per emulator: car or start.
set -e
part="$1"
adb shell settings put global hide_error_dialogs 1
adb install app/build/outputs/apk/debug/app-debug.apk
adb install app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
adb logcat -c
case "$part" in
  car)
    adb shell am instrument -w -e carBrowse true app.onlyfi.test/app.onlyfy.SmokeInstrumentation | tee car-browse.txt
    grep -F 'PASS: Android Auto browse, playlist selection, shuffle/loop, real metadata, pause/resume and no phone Activity.' car-browse.txt || { echo "::error::Car test: $(head -c 600 car-browse.txt | tr '\n' ' ')"; adb logcat -d -b crash; adb logcat -d -b all | grep -Ei 'lmkd|lowmemorykiller|am_kill|am_low_memory|am_proc_start|am_proc_died|Killing [0-9]+:' | tail -40; adb logcat -d | grep -Ei 'OnlyFy|GeckoConsole|GeckoView|geckoview|androidruntime|native messag|extension|127.0.0.1' | grep -v 'handleMessage GeckoView:WebExtension:Message' | tail -250; exit 1; }
    ;;
  start)
    adb shell am instrument -w -e carStart true app.onlyfi.test/app.onlyfy.SmokeInstrumentation | tee car-start.txt
    grep -F 'PASS: Android Auto starts without internet and gets there by itself.' car-start.txt || { echo "::error::Car start test: $(head -c 600 car-start.txt | tr '\n' ' ')"; adb logcat -d -b crash; adb logcat -d -s OnlyFy:V OnlyFyCar:V OnlyFyCarTest:V AndroidRuntime:E; exit 1; }
    adb shell am force-stop app.onlyfi
    adb shell am instrument -w -e adBlocker true app.onlyfi.test/app.onlyfy.SmokeInstrumentation | tee ad-blocker-1.txt
    grep -F 'PASS: the ad blocker turns off, stays off for the next start and turns on again.' ad-blocker-1.txt || { echo "::error::Ad blocker test: $(head -c 600 ad-blocker-1.txt | tr '\n' ' ')"; adb logcat -d -b crash; adb logcat -d -s OnlyFy:V OnlyFyCarTest:V AndroidRuntime:E; exit 1; }
    adb shell am force-stop app.onlyfi
    adb shell am instrument -w -e adBlocker true app.onlyfi.test/app.onlyfy.SmokeInstrumentation | tee ad-blocker-2.txt
    grep -F 'PASS: the ad blocker turns off, stays off for the next start and turns on again.' ad-blocker-2.txt || { echo "::error::Ad blocker test: $(head -c 600 ad-blocker-2.txt | tr '\n' ' ')"; adb logcat -d -b crash; adb logcat -d -s OnlyFy:V OnlyFyCarTest:V AndroidRuntime:E; exit 1; }
    adb shell am force-stop app.onlyfi
    adb shell am instrument -w -e failedPage true app.onlyfi.test/app.onlyfy.SmokeInstrumentation | tee failed-page.txt
    grep -F 'PASS: error pages of Spotify stay hidden and are loaded again.' failed-page.txt || { echo "::error::Error page test: $(head -c 600 failed-page.txt | tr '\n' ' ')"; adb logcat -d -b crash; adb logcat -d -s OnlyFy:V OnlyFyCarTest:V AndroidRuntime:E; exit 1; }
    adb shell am force-stop app.onlyfi
    adb shell am instrument -w -e widgetStart true app.onlyfi.test/app.onlyfy.SmokeInstrumentation | tee widget-start.txt
    grep -F 'PASS: a widget starts, pauses and resumes the music without opening OnlyFy.' widget-start.txt || { echo "::error::Widget test: $(head -c 600 widget-start.txt | tr '\n' ' ')"; adb logcat -d -b crash; adb logcat -d -b all | grep -Ei 'lmkd|lowmemorykiller|am_kill|am_low_memory|Killing [0-9]+:' | tail -40; adb logcat -d | grep -Ei 'OnlyFy|androidruntime|127.0.0.1' | tail -250; exit 1; }
    ;;
  *) echo "Unknown part: $part"; exit 1 ;;
esac

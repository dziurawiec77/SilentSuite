#!/usr/bin/env bash
# Use on a fresh AVD. Never clear data, uninstall apps or touch a user's installation.
set -euo pipefail
cd "$(dirname "$0")/.."
serial=${1:?Pass a fresh emulator serial, e.g. emulator-5554}
device=(adb -s "$serial")
[[ $serial =~ ^emulator-[0-9]+$ ]] || { echo "Only a dedicated AVD is supported by this helper."; exit 2; }
api=$("${device[@]}" shell getprop ro.build.version.sdk | tr -d '\r')
[[ $api = 33 || $api = 35 ]] || { echo "Expected API 33 or 35, found $api"; exit 2; }
[[ $("${device[@]}" shell getprop sys.boot_completed | tr -d '\r') = 1 ]] || { echo "Finish booting the emulator first"; exit 2; }
existing=$("${device[@]}" shell pm list packages com.silentpocket.app | tr -d '\r')
[[ -z $existing ]] || { echo "Use a new AVD. Existing packages left untouched."; exit 2; }
debug=app/build/outputs/apk/debug/app-debug.apk
tests=app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
[[ -s $debug && -s $tests ]] || { echo "Build :app:assembleDebug and :app:assembleDebugAndroidTest first."; exit 2; }
"${device[@]}" install -t "$debug"
"${device[@]}" install -t "$tests"
report=$(mktemp)
trap 'rm -f "$report"' EXIT
"${device[@]}" shell am instrument -w -r com.silentpocket.app.test/androidx.test.runner.AndroidJUnitRunner | tee "$report"
python3 tools/device_results.py all "$report" "$api"

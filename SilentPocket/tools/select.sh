#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
serial=${1:?Pass serial of a fresh AVD}
[[ "$serial" =~ ^emulator-[0-9]+$ ]]
function atdCommand(){ adb -s "$serial" "$@"; }
api=$(atdCommand shell getprop ro.build.version.sdk|tr -d '\r')
[[ "$api" == 33 || "$api" == 35 ]]
test "$(atdCommand shell getprop sys.boot_completed | tr -d '\r')" = 1
if [[ $2 = install ]]; then
  packages=$(atdCommand shell pm list packages com.silentpocket.app | tr -d '\r')
  [[ -z "$packages" ]] || { echo 'Existing package. Use a fresh AVD.'; exit 2; }
  atdCommand install -t app/build/outputs/apk/debug/app-debug.apk
  atdCommand install -t app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
  exit
fi
for pair in com.silentpocket.app:debug/app-debug.apk com.silentpocket.app.test:androidTest/debug/app-debug-androidTest.apk; do
  path=$(atdCommand shell pm path "${pair%:*}" | tr -d '\r' | sed -n 's/^package:\(.*\/base.apk\)$/\1/p')
  [[ "$path" = /data/app/*/base.apk && "$path" != *$'\n'* ]]
  digest=$(atdCommand shell sha256sum "$path" | cut -d' ' -f1)
  [[ "$digest" == "$(sha256sum "app/build/outputs/apk/${pair#*:}" | cut -d' ' -f1)" ]]
done
mkdir -p logs
classes=$(python3 tools/device_results.py "$2")
out=$(mktemp "logs/shard-$api-$2-XXXXXXXX.log")
echo "$(date +%T) start $api $2"
atdCommand shell am instrument -w -r -e authWaitMs 900000 -e class "$classes" com.silentpocket.app.test/androidx.test.runner.AndroidJUnitRunner >"$out" 2>&1
python3 tools/device_results.py "$2" "$out" "$api"

#!/usr/bin/env bash
set -euo pipefail
variant=$1
id=pl.silentnote.debug
args=()
if [[ "$variant" = release ]]; then
    id=pl.silentnote
    args=(-PprobeRelease)
fi
./gradlew "${args[@]}" "assemble${variant^}" "assemble${variant^}AndroidTest"
apk=app/build/outputs/apk/$variant/app-$variant.apk
python3 ci/check.py "$apk" "$variant"
export PATH="$ANDROID_HOME/emulator:$ANDROID_HOME/platform-tools:$PATH"
image="system-images;android-$2;google_apis;x86_64"
sdkmanager "emulator" "$image"
echo no | avdmanager create avd --force -n trial -k "$image"
sudo setfacl -m u:"$USER":rw /dev/kvm
emulator -avd trial -no-window -no-audio -no-snapshot -gpu swiftshader_indirect -no-boot-anim >/dev/null 2>&1 &
trap 'adb emu kill || true' EXIT
timeout 300 adb wait-for-device
timeout 360 bash -c 'until adb shell getprop sys.boot_completed | grep -q 1; do sleep 3; done'
adb shell input keyevent 82
adb install "$apk"
adb install -t app/build/outputs/apk/androidTest/$variant/*androidTest.apk
adb shell am instrument -w "$id.test/pl.silentnote.Probe" | tee probe.txt
grep -q '^INSTRUMENTATION_RESULT: silentnote=PASS' probe.txt

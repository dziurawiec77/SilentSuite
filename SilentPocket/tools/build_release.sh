#!/usr/bin/env bash
# Execute from any directory. No signing material is written to the source tree.
set -euo pipefail
cd "$(dirname "$0")/.."
SDK=${SP_SDK:-37}
[[ "$SDK" == 37 ]] || { echo "This beta requires SP_SDK=37" >&2; exit 2; }
if [[ -x ./gradlew ]]; then runner=./gradlew; else runner=gradle; fi
if ! command -v "$runner" >/dev/null; then echo 'Missing Gradle 9.5.0 or Gradle wrapper' >&2; exit 127; fi
if [[ -n "${SP_KEYSTORE:-}" ]]; then
    : "${SP_STORE_PASSWORD:?Missing SP_STORE_PASSWORD}" "${SP_KEY_ALIAS:?Missing SP_KEY_ALIAS}" "${SP_KEY_PASSWORD:?Missing SP_KEY_PASSWORD}"
    [[ "$SP_KEYSTORE" = /* && -f "$SP_KEYSTORE" ]] || { echo 'Set an absolute keystore path' >&2; exit 2; }
    case "$(realpath "$SP_KEYSTORE")" in "$PWD"/*) echo 'Keep the keystore outside this project' >&2; exit 2;; esac
fi
build=("$runner" --no-daemon "-PsilentPocketSdk=$SDK")
"${build[@]}" clean :app:testDebugUnitTest :app:testReleaseUnitTest :app:assembleDebugAndroidTest :app:lintDebug :app:lintRelease :app:assembleDebug :app:assembleRelease :app:bundleRelease
for variant in debug release; do
    path=$(find app/build/intermediates -type f -path "*/merged_manifests/$variant/*/AndroidManifest.xml" -print -quit)
    [[ -n "$path" ]] || { echo "No merged manifest for $variant" >&2; exit 1; }
    python3 tools/verify_project.py --merged "$path"
done
output=$(mktemp -d "dist-1.0.4-beta1-XXXXXXXX")
prefix=SilentPocket-1.0.4-beta1
"${build[@]}" :app:dependencies --configuration releaseRuntimeClasspath > "$output/dependencies.txt"
if grep -Eq 'FAILED|[Uu]nresolved|com\.google\.firebase|com\.facebook\.android|play-services-(ads|measurement)|crashlytics' "$output/dependencies.txt"; then
    echo "Dependency review required" >&2
    exit 1
fi
cp app/build/outputs/apk/debug/app-debug.apk "$output/$prefix-debug.apk"
bundle=app/build/outputs/bundle/release/app-release.aab
if [[ -n "${SP_KEYSTORE:-}" ]]; then
    verifier=${APKSIGNER:-${ANDROID_HOME:?Set ANDROID_HOME}/build-tools/37.0.0/apksigner}
    "$verifier" verify --verbose app/build/outputs/apk/release/app-release.apk
    APKSIGNER="$verifier" python3 tools/verify_apk.py app/build/outputs/apk/release/app-release.apk
    jarsigner -J-Duser.language=en -verify "$bundle" | grep 'jar verified'
    cp app/build/outputs/apk/release/app-release.apk "$output/$prefix-release.apk"
    cp "$bundle" "$output/$prefix.aab"
else
    cp "$bundle" "$output/$prefix-unsigned.aab"
    echo "No production key configured. Bundle is unsigned."
fi
(cd "$output" && sha256sum ./*.apk ./*.aab > SHA256SUMS && sha256sum -c SHA256SUMS)
echo "Files: $output"

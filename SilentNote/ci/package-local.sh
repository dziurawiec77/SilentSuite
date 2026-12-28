#!/usr/bin/env bash
# Package the local application (and optionally its instrumentation APK).
# This script never signs or publishes the production package.
set -euo pipefail
umask 077
: "${ANDROID_HOME:?Ustaw ANDROID_HOME}"
export PATH="$ANDROID_HOME/cmdline-tools/latest/bin:$ANDROID_HOME/build-tools/36.0.0:$PATH"
read -r version code < <(python3 ci/version.py)
app=${1:-app/build/outputs/apk/release/app-release-unsigned.apk}
testApk=${2:-}
out="$PWD/build/local"
tmp=$(mktemp -d)
trap 'rm -rf "$tmp"' EXIT
mkdir -p "$out"
[[ "$(apkanalyzer manifest application-id "$app")" == pl.silentnote.local ]]
if [[ -n "$testApk" ]]; then
    [[ "$(apkanalyzer manifest application-id "$testApk")" == pl.silentnote.local.test ]]
fi
if [[ -z "${LOCAL_KEYSTORE:-}" ]]; then
    echo "Podpis jednorazowy. Klucz nie zostanie zachowany." >&2
    export LOCAL_PASSWORD=$(openssl rand -hex 24)
    LOCAL_KEYSTORE="$tmp/local.p12"
    LOCAL_ALIAS=local
    keytool -genkeypair -alias "$LOCAL_ALIAS" -dname CN=SilentNoteLocal -keyalg RSA -keysize 3072 \
        -keystore "$LOCAL_KEYSTORE" -storetype PKCS12 -storepass:env LOCAL_PASSWORD -validity 10000
else
    : "${LOCAL_ALIAS:?Ustaw LOCAL_ALIAS}" "${LOCAL_PASSWORD:?Ustaw LOCAL_PASSWORD}"
fi
sign_local_apk() {
    apksigner sign --ks "$LOCAL_KEYSTORE" --ks-key-alias "$LOCAL_ALIAS" \
        --ks-pass env:LOCAL_PASSWORD --key-pass env:LOCAL_PASSWORD --out "$2" "$1"
    zipalign -c -P 16 4 "$2"
    apksigner verify "$2"
}
apk="SilentNote-$version.apk"
sign_local_apk "$app" "$tmp/$apk"
python3 ci/check.py "$tmp/$apk" local
if [[ -n "$testApk" ]]; then
    sign_local_apk "$testApk" "$tmp/probe.apk"
    cp "$tmp/probe.apk" "$out/SilentNote-$version-androidTest.apk"
fi
cp "$tmp/$apk" "$out/$apk"
(cd "$out" && sha256sum "$apk" | tee "$apk.sha256")

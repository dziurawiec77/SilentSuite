#!/usr/bin/env bash
set -euo pipefail
umask 077
key=$(mktemp)
trap 'rm -f "$key"' EXIT
: "${SIGNING_KEYSTORE_BASE64:?}" "${SIGNING_STORE_PASSWORD:?}" "${SIGNING_KEY_PASSWORD:?}" "${SIGNING_KEY_ALIAS:?}" "${CERT_SHA256:?}"
printf '%s' "$SIGNING_KEYSTORE_BASE64" | base64 --decode >"$key"
read -r version code < <(python3 ci/version.py)
apk="SilentNote-$version-release.apk"
apksigner sign --ks "$key" --ks-key-alias "$SIGNING_KEY_ALIAS" --ks-pass env:SIGNING_STORE_PASSWORD --key-pass env:SIGNING_KEY_PASSWORD --out "$apk" unsigned/app-release-unsigned.apk
python3 ci/check.py "$apk" release
actual=$(apksigner verify --print-certs "$apk" | sed -n 's/^Signer #1 certificate SHA-256 digest: //p')
[[ "$actual" == "$CERT_SHA256" ]]
sha256sum "$apk" >"$apk.sha256"

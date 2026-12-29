#!/bin/bash
set -eu
cd "$(dirname "$0")"
mkdir -p out
apk=${1:-SilentGallery-1.0-beta1.apk}
"$SG/bt/apksigner" verify --verbose --print-certs "$apk"
"$SG/bt/zipalign" -c 4 "$apk"
"$SG/bt/aapt" dump permissions "$apk" >out/permissions
cat out/permissions
if grep -q 'permission' out/permissions; then exit 1;fi
"$SG/bt/aapt" dump badging "$apk" | head -6
unzip -Z1 "$apk"
unzip -p "$apk" classes.dex | strings >out/dex.txt
if grep -E 'Ljava/net/|Landroid/(telephony|location|webkit)|https?://|firebase|crashlytics|appsflyer|doubleclick' out/dex.txt;then exit 2;fi
sha256sum "$apk"
for api in 33 35 37; do
 "$SG/bt/apksigner" verify --min-sdk-version "$api" --max-sdk-version "$api" "$apk"
 echo "PASS signature for API $api"
done
"$SG/bt/aapt2" dump xmltree "$apk" --file AndroidManifest.xml > out/manifest-compiled.txt
grep -E 'allowBackup|usesCleartextTraffic|excludeFromRecents|enableOnBackInvokedCallback|exported|versionName|targetSdkVersion|minSdkVersion' out/manifest-compiled.txt
unzip -tqq "$apk"
"$SG/bt/dexdump" -c "$apk"

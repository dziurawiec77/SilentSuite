#!/bin/bash
set -eu
cd "$(dirname "$0")"
: "${SG:?Set SG to toolchain directory}"
b=$SG/bt
android=$SG/android-35/android.jar
libs=$SG/kotlin/kotlin-stdlib-2.1.21.jar:$SG/jsoup.jar
compile(){ java -cp "$SG/kotlin/*" org.jetbrains.kotlin.cli.jvm.K2JVMCompiler -no-stdlib -no-reflect -jvm-target 1.8 "$@"; }
rm -rf out
mkdir -p out
compile -classpath "$libs:$android" src/*.kt -d out/app.jar
"$b/aapt2" compile --dir res -o out/res.zip
"$b/aapt2" link -I "$android" --manifest AndroidManifest.xml -o out/base.apk out/res.zip
java -Xmx1800m -cp "$b/lib/d8.jar" com.android.tools.r8.R8 --release --min-api 31 --lib "$android" --output out --pg-conf rules.pro out/app.jar "$SG/jsoup.jar" "$SG/kotlin/kotlin-stdlib-2.1.21.jar"
(cd out && zip -q base.apk classes*.dex)
"$b/zipalign" -f 4 out/base.apk out/aligned.apk
version=1.0-alpha2
apk="SilentNews-$version"
# Default output is unsigned: never silently generate a different signing identity.
cp out/aligned.apk "$apk-unsigned.apk"
if [ -n "${SIGNING_KEYSTORE:-}" ]; then
 : "${SIGNING_ALIAS:?Set existing signing alias}"
 : "${SIGNING_PASSWORD:?Set signing password via environment}"
 "$b/apksigner" sign --ks "$SIGNING_KEYSTORE" --ks-key-alias "$SIGNING_ALIAS" --ks-pass env:SIGNING_PASSWORD --out out/signed.apk "$apk-unsigned.apk"
 "$b/apksigner" verify --verbose --print-certs out/signed.apk > out/signing.txt
 cat out/signing.txt
 expected=b5c9a182f68e031d35470da9b040883c27c6bcacc75a16f1d4a3133be3ba5e6b
 if ! grep -Fq "certificate SHA-256 digest: $expected" out/signing.txt; then
  echo "Signing certificate differs from the fixed release identity. Rejecting output." >&2
  rm -f out/signed.apk
  exit 2
 fi
 mv out/signed.apk "$apk.apk"
fi
"$b/aapt" dump permissions "$apk-unsigned.apk"

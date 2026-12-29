#!/bin/bash
set -eu
cd "$(dirname "$0")"
: "${SG:?Set SG to toolchain directory}"
b=$SG/bt
android=$SG/android-37.0/android.jar
libs=$SG/kotlin/kotlin-stdlib-2.1.21.jar:$SG/bc.jar:$SG/tink.jar
compile(){ java -cp "$SG/kotlin/*" org.jetbrains.kotlin.cli.jvm.K2JVMCompiler -no-stdlib -no-reflect -jvm-target 1.8 "$@"; }
mkdir -p out
if [ "${1:-}" = test ]; then
 compile -classpath "$libs" src/Vault.kt src/Gallery.kt tests/*.kt -d out/tests.jar
 exec java -cp "out/tests.jar:$libs" pl.silentgallery.test.TestKt
fi
compile -classpath "$libs:$android" src/*.kt -d out/app.jar
if [ "${1:-}" = compile ]; then exit 0; fi
rm -f out/classes*.dex out/base.apk out/res.zip
"$b/aapt2" compile --dir res -o out/res.zip
"$b/aapt2" link -I "$android" --manifest AndroidManifest.xml -o out/base.apk out/res.zip
java -Xmx1800m -cp "$b/lib/d8.jar" com.android.tools.r8.R8 --release --min-api 31 --lib "$android" --output out --pg-conf rules.pro out/app.jar "$SG"/{bc,tink}.jar "$SG/kotlin/kotlin-stdlib-2.1.21.jar"
(cd out && zip -q base.apk classes*.dex)
"$b/zipalign" -f 4 out/base.apk out/aligned.apk
# Production signing is strictly local. Never put private signing files in the repository.
if [[ -n "${SIGNING_KEYSTORE:-}" ]]; then
 : "${SIGNING_PASSWORD_FILE:?Set SIGNING_PASSWORD_FILE to the private password file}"
 apk=SilentGallery-1.0-beta1-release.apk
 signer=(--ks "$SIGNING_KEYSTORE" --ks-key-alias silentgallery-release --ks-pass "file:$SIGNING_PASSWORD_FILE")
else
 if [ ! -e "$SG/test.p12" ]; then
  keytool -genkeypair -keystore "$SG/test.p12" -storepass android -alias test -keyalg RSA -keysize 3072 -validity 3650 -dname "CN=SilentGallery Beta 1 Test"
 fi
 apk=SilentGallery-1.0-beta1.apk
 signer=(--ks "$SG/test.p12" --ks-key-alias test --ks-pass pass:android)
fi
"$b/apksigner" sign "${signer[@]}" --out "$apk" out/aligned.apk
"$b/apksigner" verify --verbose --print-certs "$apk" > out/signature.txt
cat out/signature.txt
if [[ -n "${SIGNING_KEYSTORE:-}" ]]; then
 grep -Fiq 'certificate SHA-256 digest: f66d3747792f50b1af12f754577fd217ae78e854a7ff2f3397ae3a6847f984a1' out/signature.txt || { rm -f "$apk"; echo 'Incorrect release certificate' >&2; exit 1; }
fi
"$b/aapt" dump permissions "$apk"

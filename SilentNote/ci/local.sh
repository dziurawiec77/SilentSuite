#!/usr/bin/env bash
set -euo pipefail
: "${ANDROID_HOME:?Ustaw ANDROID_HOME}"
export PATH="$ANDROID_HOME/build-tools/36.0.0:$PATH"
tmp=$(mktemp -d)
trap 'rm -rf "$tmp"' EXIT
out="$PWD/build/local"
mkdir -p "$out" "$tmp/classes" "$tmp/dex" "$tmp/k"
root=$PWD
read -r version code < <(python3 ci/version.py)
cd "$tmp/k"
if [[ -n "${JARS_DIR:-}" ]]; then
  while read -r hash f; do cp "$JARS_DIR/$f" .; done < "$root/ci/jvm.sha256"
else
curl -fsSLO https://repo.maven.apache.org/maven2/org/jetbrains/kotlin/kotlin-compiler-embeddable/2.2.21/kotlin-compiler-embeddable-2.2.21.jar
curl -fsSLO https://repo.maven.apache.org/maven2/org/jetbrains/kotlinx/kotlinx-coroutines-core-jvm/1.8.0/kotlinx-coroutines-core-jvm-1.8.0.jar
curl -fsSLO https://repo.maven.apache.org/maven2/org/jetbrains/kotlin/kotlin-script-runtime/2.2.21/kotlin-script-runtime-2.2.21.jar
curl -fsSLO https://repo.maven.apache.org/maven2/org/jetbrains/annotations/13.0/annotations-13.0.jar
curl -fsSLO https://repo.maven.apache.org/maven2/org/hamcrest/hamcrest-core/1.3/hamcrest-core-1.3.jar
curl -fsSLO https://repo.maven.apache.org/maven2/org/jetbrains/kotlin/kotlin-stdlib/2.2.21/kotlin-stdlib-2.2.21.jar
curl -fsSLO https://repo.maven.apache.org/maven2/junit/junit/4.13.2/junit-4.13.2.jar
curl -fsSLO https://repo.maven.apache.org/maven2/org/jetbrains/kotlin/kotlin-reflect/1.6.10/kotlin-reflect-1.6.10.jar
curl -fsSLO https://repo.maven.apache.org/maven2/org/bouncycastle/bcprov-jdk18on/1.87/bcprov-jdk18on-1.87.jar
fi
sha256sum -c "$root/ci/jvm.sha256"
cd "$root"
android=$ANDROID_HOME/platforms/android-36/android.jar
bc=$tmp/k/bcprov-jdk18on-1.87.jar
std=$(echo $tmp/k/kotlin-stdlib*)
cp=$std:$bc:$android:$tmp/k/junit-4.13.2.jar:$tmp/k/hamcrest-core-1.3.jar
compile() { java -cp "$tmp/k/*" org.jetbrains.kotlin.cli.jvm.K2JVMCompiler -no-stdlib -no-reflect -classpath "$cp:$tmp/classes" -jvm-target 17 -d $tmp/classes "$@"; }
mkdir -p $tmp/gen
aapt2 compile --dir app/src/main/res -o $tmp/res.zip
sed 's/<manifest /<manifest package="pl.silentnote" /' app/src/main/AndroidManifest.xml >$tmp/AndroidManifest.xml
aapt2 link -I "$android" --min-sdk-version 33 --target-sdk-version 36 --version-code "$code" --version-name "$version" --rename-manifest-package pl.silentnote.local --java $tmp/gen --manifest $tmp/AndroidManifest.xml $tmp/res.zip -o $tmp/base.apk
java com.sun.tools.javac.Main -cp "$android" -d $tmp/classes $tmp/gen/pl/silentnote/R.java
compile app/src/main/java
(cd "$tmp/classes" && zip -qr "$tmp/code.jar" pl)
mapfile -t tests < <(find app/src/test/java -name '*Test.kt' | sed 's@^app/src/test/java/@@;s@/@.@g;s/\.kt$//' | sort)
compile -Xfriend-paths="$tmp/classes" app/src/test
java -cp "$tmp/classes:$cp" org.junit.runner.JUnitCore "${tests[@]}" | tee "$out/JVM.txt"
compile app/src/androidTest
d8 --min-api 33 --lib "$android" --output $tmp/dex "$bc" "$std"
mkdir -p "$tmp/main-dex"
cd $tmp
d8 --min-api 33 --lib "$android" --classpath "$std" --classpath "$bc" --output $tmp/main-dex code.jar
i=2; for file in dex/*.dex; do cp "$file" "main-dex/classes$i.dex"; i=$((i+1)); done
zip -qj base.apk main-dex/*.dex
zipalign -f 4 base.apk aligned.apk
cd "$root"
bash ci/package-local.sh "$tmp/aligned.apk"

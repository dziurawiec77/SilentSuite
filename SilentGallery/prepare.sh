#!/bin/bash
set -eu
here=$(cd "$(dirname "$0")" && pwd)
: "${SG:?Set SG to an empty tools directory}"
mkdir -p "$SG/kotlin"
cd "$SG"
artifact(){
  url=https://repo.maven.apache.org/maven2/$1/$2/$3/$2-$3.jar
  curl -fsSL --retry 2 "$url" -o "${4:-kotlin/$2-$3.jar}"
}
artifact com/google/crypto/tink tink-android 1.24.0 tink.jar
artifact org/bouncycastle bcprov-jdk18on 1.87 bc.jar
artifact org/jetbrains annotations 13.0
artifact org/jetbrains/intellij/deps trove4j 1.0.20200330
artifact org/jetbrains/kotlinx kotlinx-coroutines-core-jvm 1.8.0
artifact org/jetbrains/kotlin kotlin-reflect 1.6.10
for lib in stdlib compiler-embeddable daemon-embeddable script-runtime; do
 artifact org/jetbrains/kotlin kotlin-$lib 2.1.21
done
for file in platform-37.0_r02.zip build-tools_r37_linux.zip; do
 curl -fsSL --retry 2 "https://dl.google.com/android/repository/$file" -o "$file"
done
sha256sum -c "$here/dependencies.sha256"
unzip -qo platform-37.0_r02.zip
unzip -qo build-tools_r37_linux.zip -d build-tools
ln -sfn build-tools/android-37.0 bt

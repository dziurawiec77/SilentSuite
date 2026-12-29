#!/bin/bash
set -eu
cd "$(dirname "$0")"
test -e out/tests.jar || { echo "Run bash build.sh test first.";exit 1; }
java -Xmx192m -cp "out/tests.jar:$SG/bc.jar:$SG/tink.jar:$SG/kotlin/kotlin-stdlib-2.1.21.jar" pl.silentgallery.test.LargeMedia

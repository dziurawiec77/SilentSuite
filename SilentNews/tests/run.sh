#!/bin/bash
set -eu
cd "$(dirname "$0")"
cp=.:../out/app.jar:$SG/kotlin/kotlin-stdlib-2.1.21.jar:$(find "$PWD" -maxdepth 1 -name '*.jar' ! -name 'android-all-13*' | paste -sd:)
java -cp "$cp" com.sun.tools.javac.Main -proc:none NewsTest.java
java --add-opens java.base/java.io=ALL-UNNAMED -Xmx1100m -Drobolectric.usePreinstrumentedJars=false -Drobolectric.dependency.dir="$PWD" -Drobolectric.offline=true -cp "$cp" org.junit.runner.JUnitCore NewsTest

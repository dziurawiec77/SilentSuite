#!/usr/bin/env bash
set -euo pipefail
export JAVA_HOME=$JAVA_HOME_17_X64
echo "JAVA_HOME=$JAVA_HOME" >> "$GITHUB_ENV"
echo "$JAVA_HOME/bin" >> "$GITHUB_PATH"
echo "$ANDROID_HOME/build-tools/36.0.0" >> "$GITHUB_PATH"
echo "$ANDROID_HOME/cmdline-tools/latest/bin" >> "$GITHUB_PATH"
"$ANDROID_HOME/cmdline-tools/latest/bin/sdkmanager" "platforms;android-36" "build-tools;35.0.0" "build-tools;36.0.0"
sha256sum -c ci/wrapper.sha256
read -r version code < <(python3 ci/version.py)
echo "SN_VERSION=$version" >> "$GITHUB_ENV"
chmod +x gradlew

#!/usr/bin/env bash
# Builds the Android app's release bundle, unsigned, for the job build of .github/workflows/play.yml,
# which holds no secret: play.yml's sign job signs it with the upload key, and its upload job puts
# it on Play's internal testing track. The JDK and the Android SDK are the pinned ones of
# tools/install-jdk.sh and tools/install-android-sdk.sh, never the runner's, so the bundle comes
# from the same tools on Actions as on the box, and the build's dependencies are pinned by
# android/app/gradle/verification-metadata.xml.
# The Maps key that play.yml passes as MAPS_API_KEY is not read yet: the app has no Google map.
# Usage: ci/android-bundle.sh <versionCode> <file>, the file being an absolute path that does not
# exist yet.
set -euo pipefail

[ $# -eq 2 ] || { echo "usage: ci/android-bundle.sh <versionCode> <file>" >&2; exit 2; }
version_code=$1
out=$2
[[ $version_code =~ ^[1-9][0-9]{0,8}$ ]] || { echo "the versionCode is not a number from 1 to 999999999" >&2; exit 2; }
[[ $out == /* ]] || { echo "$out is not an absolute path" >&2; exit 2; }
[ ! -e "$out" ] || { echo "$out exists already" >&2; exit 2; }
[ -d "$(dirname "$out")" ] || { echo "$(dirname "$out") is not a directory" >&2; exit 2; }

cd "$(dirname "$0")/.."
tools/install-jdk.sh >/dev/null
tools/install-android-sdk.sh >/dev/null
JAVA_HOME="$(tools/install-jdk.sh --path)"
ANDROID_HOME="$(tools/install-android-sdk.sh --path)"
export JAVA_HOME ANDROID_HOME
# A runner also names its own SDK and NDKs. The Android Gradle plugin refuses a second SDK path,
# and nothing of the runner's SDK is to reach the build.
unset ANDROID_SDK_ROOT ANDROID_NDK ANDROID_NDK_HOME ANDROID_NDK_LATEST_HOME ANDROID_NDK_ROOT

# A bundle left by an earlier build must not be taken for this one.
bundle=android/app/build/outputs/bundle/release/app-release.aab
rm -f "$bundle"
android/logic/gradlew -p android/app --no-daemon --console=plain \
  -Pspeedtrack.versionCode="$version_code" bundleRelease
[ -f "$bundle" ] || { echo "the build left no $bundle" >&2; exit 1; }
cp "$bundle" "$out"

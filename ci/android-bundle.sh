#!/usr/bin/env bash
# Builds the Android app's release bundle, unsigned, for the job build of .github/workflows/play.yml,
# which holds no secret: play.yml's sign job signs it with the upload key, and its upload job puts
# it on Play's internal testing track. The JDK and the Android SDK are the pinned ones of
# tools/install-jdk.sh and tools/install-android-sdk.sh, never the runner's, which
# ci/android-gradle.sh sets up, so the bundle comes from the same tools on Actions as on the box,
# and the build's dependencies are pinned by android/app/gradle/verification-metadata.xml.
# It reads the Maps key of Google's map from MAPS_API_KEY, which play.yml sets from the repository
# variable that Marc sets: empty or unset, the bundle has no key and shows the built-in outlines in
# place of Google's map, which is a valid build, and anything else that is not a Maps key fails it.
# The key is no credential, because every installed copy of the app carries it, but it is printed
# nowhere all the same: one line says whether it is set, and the build alone gets it, as
# SPEEDTRACK_MAPS_API_KEY, for the meta-data com.google.android.geo.API_KEY of the app's manifest.
# Play refuses a bundle whose 64-bit native libraries, MapLibre's, do not suit phones with 16 KB
# memory pages, so ci/check-native-alignment.py checks the bundle before it is handed on.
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
# The pattern of a Maps key, matched byte by byte, which no locale's ranges may widen, and the same
# as android/app/build.gradle.kts checks. White space around it, as a paste into the variable can
# bring, is no part of a key.
maps_key=${MAPS_API_KEY-}
maps_key=${maps_key#"${maps_key%%[![:space:]]*}"}
maps_key=${maps_key%"${maps_key##*[![:space:]]}"}
if [ -z "$maps_key" ]; then
  echo "Maps key: not set, so the bundle shows the built-in outlines in place of Google's map"
elif (LC_ALL=C; [[ $maps_key =~ ^AIza[0-9A-Za-z_-]{35}$ ]]); then
  echo "Maps key: set"
else
  echo "MAPS_API_KEY is neither empty nor a Maps key" >&2
  exit 2
fi

cd "$(dirname "$0")/.."
. ci/android-gradle.sh

# A bundle left by an earlier build must not be taken for this one.
bundle=android/app/build/outputs/bundle/release/app-release.aab
rm -f "$bundle"
SPEEDTRACK_MAPS_API_KEY="$maps_key" gradlew -p android/app -Pspeedtrack.versionCode="$version_code" bundleRelease
[ -f "$bundle" ] || { echo "the build left no $bundle" >&2; exit 1; }
python3 -I ci/check-native-alignment.py "$bundle"
cp "$bundle" "$out"

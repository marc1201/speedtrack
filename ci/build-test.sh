#!/usr/bin/env bash
# Compile the app, run the unit tests on a simulator and archive the Release device build, which the
# tests never compile. Needs no Apple account and no secret.
set -euo pipefail
cd "$(dirname "$0")/.."

# Settings links files of this repository on main, such as the privacy policy, which App Review
# requires. A renamed file would leave its link dead. ci/check-store.sh does the same for the listing.
pages="$(grep -ohE 'blob/main/[A-Za-z0-9._/-]+' App/*.swift | sed 's|^blob/main/||' | sort -u)"
test -n "$pages"
for page in $pages; do
  test -f "$page" || { echo "A link names $page, which is not in the repository" >&2; exit 1; }
done

# The store job's checks on store/listing.json, as its workflow file runs them.
ci/check-store.sh

xcodebuild -version

# Xcode Cloud takes packages only as the committed Package.resolved pins them, and so does every
# command here.
xcodebuild -resolvePackageDependencies -project SpeedTrack.xcodeproj -scheme SpeedTrack \
  -disableAutomaticPackageResolution

# Xcode Cloud finds the products it can build with this same command.
xcodebuild -project SpeedTrack.xcodeproj -describeAllArchivableProducts -json \
  -disableAutomaticPackageResolution

simulator="$(ci/pick-simulator.sh)"
results="${RUNNER_TEMP:?}/SpeedTrack.xcresult"
status=0
xcodebuild test -quiet \
  -project SpeedTrack.xcodeproj \
  -scheme SpeedTrack \
  -destination "id=$simulator" \
  -resultBundlePath "$results" \
  -disableAutomaticPackageResolution \
  CODE_SIGNING_ALLOWED=NO || status=$?

# -quiet hides the test count, which the qa gate needs from the log, and what each failed test
# says, which only the result bundle holds: without it a red run names its tests and not why.
if [ "$status" -eq 0 ]; then
  xcrun xcresulttool get test-results summary --path "$results"
else
  xcrun xcresulttool get test-results summary --path "$results" || true
  # Indented, so that no line of a message reads as a command to the runner.
  xcrun xcresulttool get test-results tests --path "$results" \
    | jq -r '.. | objects | select(.nodeType? == "Failure Message") | .name' \
    | sed 's/^/  /' || true
  exit "$status"
fi

archive="${RUNNER_TEMP:?}/SpeedTrack.xcarchive"
xcodebuild archive -quiet \
  -project SpeedTrack.xcodeproj \
  -scheme SpeedTrack \
  -destination generic/platform=iOS \
  -archivePath "$archive" \
  -disableAutomaticPackageResolution \
  CODE_SIGNING_ALLOWED=NO
app="$archive/Products/Applications/SpeedTrack.app"

# Without this file in the app, App Store Connect can refuse the build for using UserDefaults.
test -f "$app/PrivacyInfo.xcprivacy"
# MapLibre declares its own required-reason APIs (file timestamps, boot time, UserDefaults) in its
# own manifest. A version that dropped it would get the upload refused.
test -f "$app/Frameworks/MapLibre.framework/PrivacyInfo.xcprivacy"

# Without these files a map would be empty or have no names, and the app would not say so: the
# outlines, the list of countries, MapLibre itself and all 256 ranges of its label font, which the
# map looks for at the top of the app. The licences must ship too.
test -f "$app/OverviewMap.dat"
test -f "$app/CountryMaps.json"
test -x "$app/Frameworks/MapLibre.framework/MapLibre"
test "$(find "$app" -maxdepth 1 -name 'NotoSans-*.pbf' | wc -l)" -eq 256
test -f "$app/OFL.txt"
test -f "$app/MapLibreLicense.txt"
test -f "$app/ICULicense.txt"

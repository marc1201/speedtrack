#!/usr/bin/env bash
# The fast loop on the VPS, before a push spends a compile on Actions. A Linux Swift toolchain
# cannot see SwiftUI, CoreLocation or CoreMotion, so this parses every Swift file and runs the tests
# of the pure logic only, then the tests of its Kotlin port in android/logic, which check the same
# golden vectors in spec/, then the Android app in android/app: its unit tests, its release bundle
# and lint. Actions stays the compiler that counts for iOS. Run it capped (see CLAUDE.md).
# Usage: ci/local-check.sh [options for swift test, such as --filter MapZoomVectorTests]
# With WRITE_SPEC=1 the Swift vector tests write spec/ instead of checking it.
set -euo pipefail
cd "$(dirname "$0")/.."
repo="$(pwd)"

# One run at a time on the box, because two would share android/logic/build and the box's memory.
# The lock lies outside the tree, so that every checkout and session shares it, and it ends when the
# last process of the run does, however the run ends. The Gradle commands of PORTING.md in
# android/logic take the same lock; never run this script under it: it would wait for itself.
lock="$HOME/.cache/speedtrack-heavy.lock"
mkdir -p "$HOME/.cache"
exec 9>>"$lock"
if ! flock -n 9; then
  echo "waiting for another run, which holds $lock" >&2
  flock -w 900 9 || { echo "$lock is still held after 15 minutes" >&2; exit 1; }
fi

swift_home="$HOME/.local/share/swift"
bin="$swift_home/swift-6.4.2-RELEASE-ubuntu26.04/usr/bin"
[ -x "$bin/swiftc" ] || { echo "no Swift toolchain in $swift_home" >&2; exit 1; }

for file in App/*.swift Tests/*.swift; do
  "$bin/swiftc" -frontend -parse "$file"
done

package="$(mktemp -d)"
trap 'rm -rf "$package"' EXIT
mkdir -p "$package/Sources/SpeedTrack" "$package/Tests/SpeedTrackTests"
cp App/CountryMap.swift App/Journey.swift App/LibreStyle.swift App/LocationAccess.swift App/MapZoom.swift \
  App/OverviewMap.swift App/RouteTrack.swift App/SpeedReading.swift App/StillnessDetector.swift \
  App/TravelInstruments.swift "$package/Sources/SpeedTrack/"
cp Tests/*.swift "$package/Tests/SpeedTrackTests/"
cat > "$package/Package.swift" <<'EOF'
// swift-tools-version:5.10
import PackageDescription

let package = Package(
    name: "SpeedTrack",
    targets: [
        .target(name: "SpeedTrack"),
        .testTarget(name: "SpeedTrackTests", dependencies: ["SpeedTrack"]),
    ]
)
EOF

# The box has no gcc or ld: $swift_home/bin wraps the toolchain's lld, gcc-runtime is libgcc-15-dev
# unpacked without root, and only the native build system passes this environment on to clang.
cd "$package"
PATH="$swift_home/bin:$bin:$PATH" \
  CCC_OVERRIDE_OPTIONS="+--gcc-install-dir=$swift_home/gcc-runtime/usr/lib/gcc/x86_64-linux-gnu/15" \
  CCC_QUIET=1 \
  SPEC_DIR="$repo/spec" \
  "$bin/swift" test --build-system native "$@"

# The Kotlin port, with the JDK that tools/install-jdk.sh pins. --rerun runs the tests even when
# nothing changed, as the Swift tests above run every time.
jdk="$("$repo/tools/install-jdk.sh" --path)"
[ -x "$jdk/bin/java" ] || { echo "no JDK in $jdk: tools/install-jdk.sh installs it" >&2; exit 1; }
cd "$repo/android/logic"
JAVA_HOME="$jdk" ./gradlew --no-daemon --console=plain --quiet test --rerun

# The Android app, with the SDK that tools/install-android-sdk.sh pins and the wrapper of
# android/logic. Lint reads the app's code against every Android version it runs on.
sdk="$("$repo/tools/install-android-sdk.sh" --path)"
[ -d "$sdk/platforms" ] || { echo "no Android SDK in $sdk: tools/install-android-sdk.sh installs it" >&2; exit 1; }
cd "$repo"
JAVA_HOME="$jdk" ANDROID_HOME="$sdk" android/logic/gradlew -p android/app --no-daemon --console=plain --quiet \
  testDebugUnitTest --rerun bundleRelease lintRelease

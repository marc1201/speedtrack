#!/usr/bin/env bash
# The Android app's check on Actions, which .github/workflows/android.yml runs in a job that holds
# no secret. It runs the JVM tests of android/logic and android/app and builds the debug APK and
# the APK of its emulator test, android/app/src/androidTest. Then, where /dev/kvm can be opened, it
# runs that test in a headless emulator of Android 16: a train ride, a flight and a tracked journey,
# one fix a second, each checked on the screen and recorded as a video. The videos, the text
# summary, the emulator's log and the device's logcat go to android/app/build/emulator-test, which
# the workflow keeps as an artifact. The log shows the summary too, for gh-runs, which reads no
# artifact: each scenario's lines once it ends, and after one that failed the window in front, what
# the location service holds of the app and the device's errors. The rides are synthetic.
# The box has no KVM, so there it stops after the APKs. It takes no lock, so run it there behind
# flock on ~/.cache/speedtrack-heavy.lock and capped at 3G, as the Gradle commands of
# android/logic/PORTING.md run.
# Usage: ci/android-build-test.sh
set -euo pipefail
cd "$(dirname "$0")/.."

# The app's package name, from the one line of android/app/build.gradle.kts that sets it, read
# before the build so that a run on the box checks it too. Only a package name passes, because the
# device's shell reads it as part of a command line.
app="$(sed -n 's/^ *applicationId = "\([^"]*\)"$/\1/p' android/app/build.gradle.kts)"
if [[ ! $app =~ ^[A-Za-z][A-Za-z0-9_]*(\.[A-Za-z][A-Za-z0-9_]*)+$ ]]; then
  echo "android/app/build.gradle.kts does not set one applicationId" >&2
  exit 1
fi
# The scenarios of EmulatorTest.kt, each run on its own and recorded as a video of its name.
scenarios=(train flight tracking)

. ci/android-gradle.sh

jvm_tests assembleDebug assembleDebugAndroidTest

if [ ! -r /dev/kvm ] || [ ! -w /dev/kvm ]; then
  # On Actions the workflow lets the runner's user open it before this step.
  if [ "${GITHUB_ACTIONS:-}" = true ]; then
    echo "/dev/kvm cannot be opened, so the emulator test cannot run" >&2
    exit 1
  fi
  echo "No KVM here: the emulator test runs on Actions only."
  exit 0
fi

tools/install-android-sdk.sh --emulator >/dev/null
adb="$ANDROID_HOME/platform-tools/adb"
out=android/app/build/emulator-test
rm -rf "$out"
mkdir -p "$out"
out="$(cd "$out" && pwd)"
summary="$out/summary.txt"
work="$(mktemp -d)"
emulator=""
stop() {
  if [ -n "$emulator" ]; then
    # The device's log, here so that it is kept also when the step runs out of time, and within a
    # minute, so that a device that hangs does not hold up the end.
    timeout 60 "$adb" logcat -d > "$out/logcat.txt" 2>&1 || true
    "$adb" emu kill >/dev/null 2>&1 || true
    for _ in $(seq 30); do kill -0 "$emulator" 2>/dev/null || break; sleep 1; done
    kill "$emulator" 2>/dev/null || true
  fi
  "$adb" kill-server >/dev/null 2>&1 || true
  rm -rf "$work"
}
trap stop EXIT

# The device, as avdmanager would write it, which is not installed: Android 16 without Google's
# apps, and a phone's 411 by 914 dp at few pixels, so that the software renderer keeps up.
mkdir "$work/speedtrack.avd"
printf '%s\n' avd.ini.encoding=UTF-8 "path=$work/speedtrack.avd" target=android-36 > "$work/speedtrack.ini"
cat > "$work/speedtrack.avd/config.ini" <<'EOF'
avd.ini.encoding=UTF-8
image.sysdir.1=system-images/android-36/default/x86_64/
tag.id=default
abi.type=x86_64
hw.cpu.arch=x86_64
hw.cpu.ncore=4
hw.ramSize=4096
disk.dataPartition.size=4G
hw.lcd.width=720
hw.lcd.height=1600
hw.lcd.density=280
hw.gps=yes
hw.keyboard=no
hw.sdCard=no
hw.camera.back=none
hw.camera.front=none
EOF

# adb's server first: it writes the key that the emulator lets in.
"$adb" start-server
ANDROID_AVD_HOME="$work" "$ANDROID_HOME/emulator/emulator" -avd speedtrack -no-window -no-audio \
  -no-boot-anim -no-snapshot -no-metrics -gpu swiftshader_indirect > "$out/emulator.log" 2>&1 &
emulator=$!
# adb answers with an error until the device is there.
deadline=$((SECONDS + 600))
until [ "$("$adb" shell getprop sys.boot_completed 2>/dev/null | tr -d '\r')" = 1 ]; do
  if [ "$SECONDS" -ge "$deadline" ] || ! kill -0 "$emulator" 2>/dev/null; then
    echo "the emulator did not boot; the end of its log:" >&2
    tail -n 30 "$out/emulator.log" >&2
    exit 1
  fi
  sleep 5
done

# No animations, so that the screen settles at once; the screen on and unlocked; location on.
for scale in window_animation_scale transition_animation_scale animator_duration_scale; do
  "$adb" shell settings put global "$scale" 0
done
"$adb" shell svc power stayon true
"$adb" shell input keyevent KEYCODE_WAKEUP
"$adb" shell wm dismiss-keyguard
"$adb" shell cmd location set-location-enabled true

"$adb" install -r android/app/build/outputs/apk/debug/app-debug.apk
"$adb" install -r android/app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
# What a user allows: precise location and notifications. The app-op mock_location lets the test's
# fixes in, as a developer who picks a mock location app does.
for permission in ACCESS_FINE_LOCATION ACCESS_COARSE_LOCATION POST_NOTIFICATIONS; do
  "$adb" shell pm grant "$app" "android.permission.$permission"
done
"$adb" shell appops set "$app" android:mock_location allow

{
  echo "Emulator test of $(git rev-parse HEAD), $(date -u '+%F %H:%M') UTC"
  echo "Device: $("$adb" shell getprop ro.build.display.id | tr -d '\r'), 720 by 1600 pixels at 280 dpi"
} | tee "$summary"
status=0
for scenario in "${scenarios[@]}"; do
  # The device's time, from which the log of a failure takes the device's errors.
  since="$(timeout 30 "$adb" shell "date '+%m-%d %H:%M:%S.000'" | tr -d '\r' || true)"
  video="/data/local/tmp/$scenario.mp4"
  "$adb" shell screenrecord --bit-rate 2000000 "$video" &
  recorder=$!
  sleep 2
  report="$(timeout 300 "$adb" shell am instrument -w -e scenario "$scenario" \
    "$app.test/speedtrack.app.EmulatorTest" 2>&1 | tr -d '\r' || true)"
  printf '%s\n' "$report" | tee -a "$summary"
  if ! grep -qx "$scenario: passed, [0-9]* checks" <<<"$report"; then
    status=1
    # What the log shows of a failure besides the screen, each part within 30 seconds. The device's
    # errors are those since the scenario began, or its last 500 lines where its time was not read.
    if [ -n "$since" ]; then window=(-T "$since"); else window=(-t 500); fi
    {
      echo "the device after $scenario:"
      timeout 30 "$adb" shell dumpsys window | grep -E 'mCurrentFocus|mFocusedApp' || true
      timeout 30 "$adb" shell dumpsys location | grep -F "$app" | tail -n 40 || true
      timeout 30 "$adb" logcat -d -v time "${window[@]}" -s AndroidRuntime:E ActivityManager:W \
        ActivityTaskManager:I LocationManagerService:I System.err:W | tail -n 60 || true
    } 2>&1 | tr -d '\r' | sed 's/^/  | /' | tee -a "$summary"
  fi
  "$adb" shell pkill -INT screenrecord || true
  wait "$recorder" || true
  if ! "$adb" pull "$video" "$out/$scenario.mp4" >/dev/null 2>&1; then
    echo "No video of $scenario" | tee -a "$summary"
    status=1
  fi
done

result=passed
[ "$status" -eq 0 ] || result=failed
echo "Emulator test: $result. Videos: ${scenarios[*]/%/.mp4}" | tee -a "$summary"
# The run's page shows it too.
if [ -n "${GITHUB_STEP_SUMMARY:-}" ]; then
  { echo '```'; cat "$summary"; echo '```'; } >> "$GITHUB_STEP_SUMMARY"
fi
exit "$status"

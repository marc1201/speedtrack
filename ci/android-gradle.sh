# Sourced, from the repository's top, by the scripts that run the Gradle builds of android/:
# ci/local-check.sh, ci/android-bundle.sh and ci/android-build-test.sh. It installs the JDK and the
# Android SDK that tools/install-jdk.sh and tools/install-android-sdk.sh pin, where they are
# missing, and points JAVA_HOME and ANDROID_HOME at them, never at a runner's, so a build on Actions
# uses the same tools as on the box. The build's dependencies are pinned by the verification
# metadata of android/logic and android/app.
tools/install-jdk.sh >/dev/null
tools/install-android-sdk.sh >/dev/null
JAVA_HOME="$(tools/install-jdk.sh --path)"
ANDROID_HOME="$(tools/install-android-sdk.sh --path)"
export JAVA_HOME ANDROID_HOME
# A runner also names its own SDK and NDKs. The Android Gradle plugin refuses a second SDK path,
# and nothing of the runner's SDK is to reach the build.
unset ANDROID_SDK_ROOT ANDROID_NDK ANDROID_NDK_HOME ANDROID_NDK_LATEST_HOME ANDROID_NDK_ROOT

# The wrapper of android/logic, which android/app runs with too. No daemon stays behind, so nothing
# outlives a capped run.
gradlew() {
  android/logic/gradlew --no-daemon --console=plain "$@"
}

# The JVM tests of android/logic and android/app, then the app's further tasks [$@] in the same run.
# --rerun runs the tests even when nothing changed.
jvm_tests() {
  gradlew -p android/logic --quiet test --rerun
  gradlew -p android/app --quiet testDebugUnitTest --rerun "$@"
}

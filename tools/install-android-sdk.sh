#!/usr/bin/env bash
# Installs the two packages of the Android SDK that the Gradle build of android/app needs: the
# platform android-37.1, which it compiles against because Compose 1.13 asks for it, and the build tools
# 36.0.0. On the box they serve ci/local-check.sh, on Actions ci/android-bundle.sh and
# ci/android-build-test.sh. With --emulator, which only ci/android-build-test.sh passes, and only
# where it can run an emulator, it also installs what that needs, about 1.2 GB that the box never
# fetches: platform-tools for adb, the emulator 37.3.10, and the system image of Android 16 (API 36)
# for x86_64 without Google's apps, the "default" one, because the app uses no Play services.
# Marc allowed Google's servers for the Android build on 2026-12-21, so all come from Google's
# repository at dl.google.com, over HTTPS only, each pinned by the SHA-256 of its archive and
# checked before anything is unpacked. Google publishes a SHA-1 of each in
# https://dl.google.com/android/repository/repository2-3.xml, and of the system image in
# https://dl.google.com/android/repository/sys-img/android/sys-img2-3.xml. On 2026-12-21 the first
# two archives matched their SHA-1 there, and on 2026-12-22 the other three, and these SHA-256 were
# taken from them then.
# They go to ~/.local/share/android-sdk, which is ANDROID_HOME for the build, and need no root. A
# package already there is left alone. Google's sdkmanager, which is not used here, writes a
# package.xml into each package from that repository file; the Android Gradle plugin finds a
# package by it, so this writes the same from the fixed text below. A new version of a package
# changes its line in the lists below, its text in describe(), whose revision is that version, and
# the version named above, where there is one.
# `tools/install-android-sdk.sh --path` prints the SDK's directory and installs nothing.
# Usage: tools/install-android-sdk.sh [--emulator] [an empty directory for the download]
set -euo pipefail

sdk="$HOME/.local/share/android-sdk"
url=https://dl.google.com/android/repository
# archive under $url, its SHA-256, the one directory it holds, where that goes in the SDK
packages=(
  "platform-37.1_r01.zip cadf0a541847820ea3d8ffc5c192562a18376cf9ba510bf9659c772f9a442184 android-37.1 platforms/android-37.1"
  "build-tools_r36_linux.zip 5d9ac77fb6ff43d9da518a337b4fcf8f9097113df531d99ccefe80ef7ce8250b android-16 build-tools/36.0.0"
)
emulator_packages=(
  "platform-tools_r37.0.3-linux.zip 214548146cadb2ca3508143d8a1d4be4c59de5bb837253e3ede89ed74cf450d1 platform-tools platform-tools"
  "emulator-linux_x64-16970787.zip a4405349d8a9c52136ab7861e5331dc40e85574bd91cb8889a298a2ff4c52e26 emulator emulator"
  "sys-img/android/x86_64-36_r02.zip e1b9d9fb665001ef27b16e57d8762a2d54aec6bff617e17506edb8676667b9da x86_64 system-images/android-36/default/x86_64"
)

# Each package's description, as repository2-3.xml gives it.
describe() {
  case "$1" in
    platforms/android-37.1)
      cat <<'EOF'
<localPackage path="platforms;android-37.1" obsolete="false">
<type-details xsi:type="sdk:platformDetailsType"><api-level>37.1</api-level><codename></codename><extension-level>23</extension-level><base-extension>true</base-extension><layoutlib api="15"/></type-details>
<revision><major>1</major></revision>
<display-name>Android SDK Platform 37.1</display-name>
</localPackage>
EOF
      ;;
    build-tools/36.0.0)
      cat <<'EOF'
<localPackage path="build-tools;36.0.0" obsolete="false">
<type-details xsi:type="generic:genericDetailsType"/>
<revision><major>36</major><minor>0</minor><micro>0</micro></revision>
<display-name>Android SDK Build-Tools 36</display-name>
</localPackage>
EOF
      ;;
    platform-tools)
      cat <<'EOF'
<localPackage path="platform-tools" obsolete="false">
<type-details xsi:type="generic:genericDetailsType"/>
<revision><major>37</major><minor>0</minor><micro>3</micro></revision>
<display-name>Android SDK Platform-Tools</display-name>
</localPackage>
EOF
      ;;
    emulator)
      cat <<'EOF'
<localPackage path="emulator" obsolete="false">
<type-details xsi:type="generic:genericDetailsType"/>
<revision><major>37</major><minor>3</minor><micro>10</micro></revision>
<display-name>Android Emulator</display-name>
</localPackage>
EOF
      ;;
    system-images/android-36/default/x86_64)
      cat <<'EOF'
<localPackage path="system-images;android-36;default;x86_64" obsolete="false">
<type-details xmlns:sys-img="http://schemas.android.com/sdk/android/repo/sys-img2/03" xsi:type="sys-img:sysImgDetailsType"><api-level>36</api-level><extension-level>17</extension-level><base-extension>true</base-extension><tag><id>default</id><display>Default Android System Image</display></tag><abi>x86_64</abi></type-details>
<revision><major>2</major></revision>
<display-name>Intel x86_64 Atom System Image</display-name>
</localPackage>
EOF
      ;;
    *)
      echo "no description for $1" >&2
      return 1
      ;;
  esac
}

if [ "${1:-}" = --path ]; then
  echo "$sdk"
  exit 0
fi
if [ "${1:-}" = --emulator ]; then
  packages+=("${emulator_packages[@]}")
  shift
fi

missing=()
for package in "${packages[@]}"; do
  read -r _ _ _ target <<<"$package"
  [ -f "$sdk/$target/source.properties" ] && [ -f "$sdk/$target/package.xml" ] || missing+=("$package")
done
if [ ${#missing[@]} -eq 0 ]; then
  echo "$sdk is installed"
  exit 0
fi
[ "$(uname -sm)" = "Linux x86_64" ] || { echo "the pinned build tools are for Linux on x86_64" >&2; exit 1; }

download="${1:-}"
if [ -z "$download" ]; then
  download="$(mktemp -d)"
  trap 'rm -rf "$download"' EXIT
fi
[ -d "$download" ] && [ -z "$(ls -A "$download")" ] || { echo "$download is not an empty directory" >&2; exit 1; }

for package in "${missing[@]}"; do
  read -r archive sha256 top target <<<"$package"
  file="$download/${archive##*/}"
  curl -fsSL --proto '=https' --proto-redir '=https' --tlsv1.2 -o "$file" "$url/$archive"
  echo "$sha256  $file" | sha256sum --check --quiet
  # Every entry lies inside the one directory, with no absolute path, no ".." and no link. The
  # lists are read whole, not through a pipe that a grep could end early.
  names="$(unzip -Z1 "$file")"
  while IFS= read -r name; do
    [[ $name == "$top/"* ]] || { echo "$archive holds more than $top/" >&2; exit 1; }
    [[ /$name/ != */../* ]] || { echo "$archive holds a path with .." >&2; exit 1; }
  done <<<"$names"
  entries="$(unzip -Z "$file")"
  [[ $'\n'$entries != *$'\n'l* ]] || { echo "$archive holds a link" >&2; exit 1; }
  mkdir "$download/unpacked"
  unzip -q "$file" -d "$download/unpacked"
  [ -f "$download/unpacked/$top/source.properties" ] || { echo "$archive holds no $top/source.properties" >&2; exit 1; }
  {
    echo '<?xml version="1.0" encoding="UTF-8" standalone="yes"?>'
    echo '<common:repository xmlns:common="http://schemas.android.com/repository/android/common/02" xmlns:generic="http://schemas.android.com/repository/android/generic/02" xmlns:sdk="http://schemas.android.com/sdk/android/repo/repository2/03" xmlns:xsi="http://www.w3.org/2001/XMLSchema-instance">'
    describe "$target"
    echo '</common:repository>'
  } > "$download/unpacked/$top/package.xml"
  mkdir -p "$(dirname "$sdk/$target")"
  rm -rf "${sdk:?}/$target"
  mv "$download/unpacked/$top" "$sdk/$target"
  rm -rf "$download/unpacked" "$file"
  echo "installed $target"
done

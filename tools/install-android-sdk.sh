#!/usr/bin/env bash
# Installs the two packages of the Android SDK that the Gradle build of android/app needs: the
# platform android-37.1, which it compiles against because Compose 1.13 asks for it, and the build tools
# 36.0.0. On the box they serve ci/local-check.sh, on Actions ci/android-bundle.sh. Marc allowed
# Google's servers for the Android build on 2026-12-21, so both come from Google's repository at
# dl.google.com, over HTTPS only, each pinned by the SHA-256 of its archive and checked before
# anything is unpacked. Google publishes a SHA-1 of each in
# https://dl.google.com/android/repository/repository2-3.xml. On 2026-12-21 both archives matched
# it, and these SHA-256 were taken from them then.
# They go to ~/.local/share/android-sdk, which is ANDROID_HOME for the build, and need no root. A
# package already there is left alone. Google's sdkmanager, which is not used here, writes a
# package.xml into each package from that repository file; the Android Gradle plugin finds a
# package by it, so this writes the same from the fixed text below.
# `tools/install-android-sdk.sh --path` prints the SDK's directory and installs nothing.
# Usage: tools/install-android-sdk.sh [an empty directory for the download]
set -euo pipefail

sdk="$HOME/.local/share/android-sdk"
url=https://dl.google.com/android/repository
# archive, its SHA-256, the one directory it holds, where that goes in the SDK
packages=(
  "platform-37.1_r01.zip cadf0a541847820ea3d8ffc5c192562a18376cf9ba510bf9659c772f9a442184 android-37.1 platforms/android-37.1"
  "build-tools_r36_linux.zip 5d9ac77fb6ff43d9da518a337b4fcf8f9097113df531d99ccefe80ef7ce8250b android-16 build-tools/36.0.0"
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
  curl -fsSL --proto '=https' --proto-redir '=https' --tlsv1.2 -o "$download/$archive" "$url/$archive"
  echo "$sha256  $download/$archive" | sha256sum --check --quiet
  # Every entry lies inside the one directory, with no absolute path, no ".." and no link. The
  # lists are read whole, not through a pipe that a grep could end early.
  names="$(unzip -Z1 "$download/$archive")"
  while IFS= read -r name; do
    [[ $name == "$top/"* ]] || { echo "$archive holds more than $top/" >&2; exit 1; }
    [[ /$name/ != */../* ]] || { echo "$archive holds a path with .." >&2; exit 1; }
  done <<<"$names"
  entries="$(unzip -Z "$download/$archive")"
  [[ $'\n'$entries != *$'\n'l* ]] || { echo "$archive holds a link" >&2; exit 1; }
  mkdir "$download/unpacked"
  unzip -q "$download/$archive" -d "$download/unpacked"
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
  rm -rf "$download/unpacked" "${download:?}/$archive"
  echo "installed $target"
done

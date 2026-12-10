#!/usr/bin/env bash
# Installs the JDK that runs the Gradle build of android/logic on the box, for ci/local-check.sh:
# Eclipse Temurin from Adoptium's releases on GitHub, pinned by version and by the SHA-256 that
# Adoptium publishes beside the archive and in api.adoptium.net. It goes to
# ~/.local/share/jdk/jdk-<version> and needs no root. A JDK already there is left alone.
# Run it by hand. `tools/install-jdk.sh --path` prints where the pinned JDK lives and installs nothing.
# Usage: tools/install-jdk.sh [an empty directory for the download]
set -euo pipefail

version=21.0.13.1+2
archive=OpenJDK21U-jdk_x64_linux_hotspot_21.0.13.1_2.tar.gz
sha256=bb8a93f9ae6e7a693b2b721e85dbeff26ae1a77447985a8d7afcdd9c7cf6222e
url="https://github.com/adoptium/temurin21-binaries/releases/download/jdk-${version/+/%2B}/$archive"
home="$HOME/.local/share/jdk"
jdk="$home/jdk-$version"

if [ "${1:-}" = --path ]; then
  echo "$jdk"
  exit 0
fi
if [ -x "$jdk/bin/java" ]; then
  echo "$jdk is installed"
  exit 0
fi
[ "$(uname -sm)" = "Linux x86_64" ] || { echo "the pinned archive is for Linux on x86_64" >&2; exit 1; }

download="${1:-}"
if [ -z "$download" ]; then
  download="$(mktemp -d)"
  trap 'rm -rf "$download"' EXIT
fi
[ -d "$download" ] && [ -z "$(ls -A "$download")" ] || { echo "$download is not an empty directory" >&2; exit 1; }

curl -fL --proto '=https' --tlsv1.2 -o "$download/$archive" "$url"
echo "$sha256  $download/$archive" | sha256sum --check --quiet
mkdir "$download/unpacked"
tar -xzf "$download/$archive" -C "$download/unpacked"
[ -x "$download/unpacked/jdk-$version/bin/java" ] || { echo "the archive holds no jdk-$version" >&2; exit 1; }
mkdir -p "$home"
mv "$download/unpacked/jdk-$version" "$jdk"
"$jdk/bin/java" -version

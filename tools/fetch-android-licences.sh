#!/usr/bin/env bash
# Fetches the licences that the Android app ships besides its own code, each pinned by SHA-256 and
# checked before anything is written, into android/app/src/main/assets/licences, from where its
# Licences page shows them:
# - The Apache License 2.0, under which come Kotlin's standard library, AndroidX and Jetpack
#   Compose, with the libraries they depend on.
# LicencesTest pins the same hashes. Run it by hand on the box, never in CI.
set -euo pipefail
cd "$(dirname "$0")/.."

apache=https://www.apache.org/licenses/LICENSE-2.0.txt
apache_sha256=cfc7749b96f63bd31c3c42b5c471bf756814053e847c10f3eb003417bc523d30

download="$(mktemp -d)"
trap 'rm -rf "$download"' EXIT
curl -fsS --proto '=https' -o "$download/Apache-2.0.txt" "$apache"
echo "$apache_sha256  $download/Apache-2.0.txt" | sha256sum --check --quiet

mkdir -p android/app/src/main/assets/licences
cp "$download/Apache-2.0.txt" android/app/src/main/assets/licences/

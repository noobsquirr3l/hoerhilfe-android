#!/bin/bash
# Legt zur Version aus app/build.gradle.kts den Tag v… und einen dauerhaften Download auf GitHub an, falls es sie noch nicht gibt.
# Aufruf (macht GitHub selbst, siehe .github/workflows/fdroid.yml): festhalten.sh <Ordner mit dem APK>
set -euo pipefail
FOLDER=$1
VERSION=$(sed -nE 's/^ *versionName = "([^"]+)".*/\1/p' app/build.gradle.kts)
CODE=$(sed -nE 's/^ *versionCode = ([0-9]+).*/\1/p' app/build.gradle.kts)
APK="$FOLDER/tabletop-hearing-$VERSION.apk"
[ -n "$CODE" ] && [ -f "$APK" ] || { echo "::error::Kein passendes APK für Version $VERSION"; exit 1; }
if gh release view "v$VERSION" > /dev/null 2>&1; then
  echo "v$VERSION gibt es schon und bleibt, wie es ist."
  exit 0
fi
gh release create "v$VERSION" "$APK" --target "$GITHUB_SHA" --title "Tabletop Hearing $VERSION" \
  --notes-file "fastlane/metadata/android/en-US/changelogs/$CODE.txt"

#!/bin/sh
# Builds the signed APK, commits + tags the version and publishes it as a GitHub release.
# The app's update button picks the APK up from the latest release.
#   sh scripts/release.sh 2026120103 "Was ist neu …"
set -e
cd "$(dirname "$0")/.."
CODE="$1"; NOTES="${2:-}"
[ -n "$CODE" ] || { echo "Aufruf: sh scripts/release.sh <versionCode yyyymmddNN> [\"Notizen\"]"; exit 1; }
REPO=rolfwalker71-commits/AndroidSchichtplaner

sh scripts/build-apk.sh "$CODE"
NAME=$(sed -n 's/.*versionName = "\(.*\)".*/\1/p' app/build.gradle.kts)
TAG="v$NAME-$CODE"
APK="../androidShiftplanner-$NAME-$CODE.apk"

# Latest APK also lives in the repo (apk/), older ones are removed. icon.png (1024 px, from the iOS app) is in the root.
mkdir -p apk && rm -f apk/*.apk && cp "$APK" apk/

git add -A
git diff --cached --quiet || git commit -m "Release $NAME ($CODE)"
git tag -a "$TAG" -m "Shiftplanner $NAME ($CODE)"
git push origin HEAD "$TAG"

[ -n "$NOTES" ] || NOTES="Shiftplanner $NAME, Build $CODE. Installation: APK herunterladen und öffnen. Bestehende Installationen aktualisieren sich über Mehr → App-Update."
# App-Icon als icon.png mitliefern, damit die Download-Seite (repohub) es anzeigt.
ICON=icon.png
gh release create "$TAG" "$APK" "$ICON" -R "$REPO" --title "Shiftplanner $NAME ($CODE)" --notes "$NOTES"
echo "Release $TAG veröffentlicht."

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

git add -A
git diff --cached --quiet || git commit -m "Release $NAME ($CODE)"
git tag -a "$TAG" -m "Shiftplanner $NAME ($CODE)"
git push origin HEAD "$TAG"

[ -n "$NOTES" ] || NOTES="Shiftplanner $NAME, Build $CODE. Installation: APK herunterladen und öffnen. Bestehende Installationen aktualisieren sich über Mehr → App-Update."
# App-Icon als icon.png mitliefern, damit die Download-Seite (repohub) es anzeigt.
ICON="$(mktemp -d)/icon.png"
cp app/src/main/res/mipmap-xxxhdpi/ic_launcher.png "$ICON"
gh release create "$TAG" "$APK" "$ICON" -R "$REPO" --title "Shiftplanner $NAME ($CODE)" --notes "$NOTES"
echo "Release $TAG veröffentlicht."

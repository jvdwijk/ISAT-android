#!/usr/bin/env bash
# Build a signed release APK and publish it as a GitHub release (tag v<versionName>), which the
# in-app updater (Updater.kt) then offers. Port of Omori Dual Space's tools/release.sh. Run from
# anywhere:
#   tools/release.sh               # notes = the "## [<versionName>]" section of CHANGELOG.md
#   tools/release.sh notes.md      # notes from another file instead
# Needs: App/keystore.properties (release key, not in git), gh signed in, a clean tree that's pushed.
set -euo pipefail
cd "$(dirname "$0")/../App"

[ -f keystore.properties ] || { echo "App/keystore.properties missing: no release key"; exit 1; }
[ -z "$(git status --porcelain)" ] || { echo "Uncommitted changes: commit first"; exit 1; }
git fetch -q origin
[ "$(git rev-parse HEAD)" = "$(git rev-parse origin/master)" ] || { echo "master isn't pushed (or is behind)"; exit 1; }

v=$(sed -n 's/.*versionName = "\([^"]*\)".*/\1/p' app/build.gradle.kts)

mkdir -p build
if [ $# -ge 1 ]; then
  notes="$1"
else
  # Lines after "## [<v>]" up to the next "## " heading, outer blank lines trimmed.
  notes="build/notes-v$v.md"
  awk -v head="## [$v]" '
    index($0, head) == 1 { on = 1; next }
    on && /^## / { exit }
    on { print }
  ' ../CHANGELOG.md | tr -d '\r' | sed -e '/./,$!d' | sed -e ':a' -e '/^\n*$/{$d;N;ba' -e '}' > "$notes"
  [ -s "$notes" ] || { echo "CHANGELOG.md has no notes under \"## [$v]\": rename \"## Unreleased\" to \"## [$v] - $(date +%F)\" first"; exit 1; }
fi

./gradlew.bat assembleRelease -q
apk="build/ISAT-android-v$v.apk"
cp app/build/outputs/apk/release/app-release.apk "$apk"
# recompa.json (repo root): the recompa.app catalog reads it from each release.
gh release create "v$v" "$apk" ../recompa.json --repo jvdwijk/ISAT-android --target master --title "v$v" --notes-file "$notes"
echo "Released v$v"

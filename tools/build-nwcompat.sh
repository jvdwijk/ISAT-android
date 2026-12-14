#!/usr/bin/env bash
# Builds vendor/nwcompat (MIT, vendored copy, committed as plain files) into vendor/nwcompat/dist/bundle.js.
# Uses nwcompat's own pnpm lockfile, so builds are reproducible. The app's Gradle
# build copies the result into APK assets (task copyNwcompat).
set -euo pipefail
cd "$(dirname "$0")/../vendor/nwcompat"
npx -y pnpm@10.8.0 install --frozen-lockfile
node build.mjs
ls -l dist/bundle.js

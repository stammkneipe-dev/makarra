#!/usr/bin/env bash
# Issue #204: runs the accessibility audit UI tests (MakarraUITests) on a named simulator. The app
# launches offline with MAKARRA_DEMO, so no server or account is needed. check.sh runs it last (about
# 2.5 minutes); alone it reruns only the UI tests. Extra arguments go to xcodebuild, for example
# `scripts/a11y.sh -only-testing:MakarraUITests/AccessibilityAuditTests/testLogin`.
set -euo pipefail

cd "$(dirname "$0")/.."

DEVICE_NAME="${MAKARRA_SIMULATOR:-Makarra Check iPhone 17}"
DERIVED_DATA="build/DerivedData"
RESULT_BUNDLE="build/MakarraUITests.xcresult"

DEVICE_ID="$(xcrun simctl list devices available --json | /usr/bin/python3 -c '
import json, sys
name = sys.argv[1]
ids = [d["udid"] for ds in json.load(sys.stdin)["devices"].values() for d in ds if d["name"] == name]
print(ids[0] if ids else "")
' "$DEVICE_NAME")"
[ -n "$DEVICE_ID" ] || { echo "a11y.sh: no simulator '$DEVICE_NAME'; run scripts/check.sh once to create it" >&2; exit 1; }

xcodegen generate --spec project.yml --quiet
rm -rf "$RESULT_BUNDLE"

status=0
xcodebuild test \
  -project Makarra.xcodeproj \
  -scheme MakarraUITests \
  -configuration Debug \
  -destination "platform=iOS Simulator,id=$DEVICE_ID" \
  -derivedDataPath "$DERIVED_DATA" \
  -resultBundlePath "$RESULT_BUNDLE" \
  -quiet "$@" || status=$?

xcrun xcresulttool get test-results summary --path "$RESULT_BUNDLE" --compact \
  | /usr/bin/python3 -c '
import json, sys
s = json.load(sys.stdin)
print("a11y.sh: MakarraUITests %s: %d passed, %d failed, %d skipped, %d total" % (
    s["result"], s["passedTests"], s["failedTests"], s["skippedTests"], s["totalTestCount"]))
sys.exit(0 if s["result"] == "Passed" else 1)
' || status=1
exit "$status"

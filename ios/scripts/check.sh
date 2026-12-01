#!/usr/bin/env bash
# Gate for the iOS client (ADR-003): generate the project, build, run the unit tests on a named
# simulator. Works from a clean checkout; needs Xcode with an iOS simulator runtime and XcodeGen.
set -euo pipefail

cd "$(dirname "$0")/.."

DEVICE_NAME="${MAKARRA_SIMULATOR:-Makarra Check iPhone 17}"
DEVICE_TYPE="${MAKARRA_SIMULATOR_TYPE:-com.apple.CoreSimulator.SimDeviceType.iPhone-17}"
DERIVED_DATA="build/DerivedData"
RESULT_BUNDLE="build/MakarraTests.xcresult"

command -v xcodegen >/dev/null || { echo "check.sh: xcodegen not found (brew install xcodegen)" >&2; exit 1; }

# Newest installed iOS runtime; the app still targets iOS 26.0.
RUNTIME="$(xcrun simctl list runtimes --json | /usr/bin/python3 -c '
import json, sys
runtimes = [r for r in json.load(sys.stdin)["runtimes"] if r["platform"] == "iOS" and r["isAvailable"]]
runtimes.sort(key=lambda r: [int(p) for p in r["version"].split(".")])
print(runtimes[-1]["identifier"] if runtimes else "")
')"
[ -n "$RUNTIME" ] || { echo "check.sh: no iOS simulator runtime installed" >&2; exit 1; }

# A dedicated, named device so the gate never depends on whatever simulators happen to exist.
DEVICE_ID="$(xcrun simctl list devices --json | /usr/bin/python3 -c '
import json, sys
name, runtime = sys.argv[1], sys.argv[2]
devices = json.load(sys.stdin)["devices"].get(runtime, [])
print(next((d["udid"] for d in devices if d["name"] == name and d["isAvailable"]), ""))
' "$DEVICE_NAME" "$RUNTIME")"
if [ -z "$DEVICE_ID" ]; then
  DEVICE_ID="$(xcrun simctl create "$DEVICE_NAME" "$DEVICE_TYPE" "$RUNTIME")"
  echo "check.sh: created simulator '$DEVICE_NAME' ($DEVICE_ID)"
fi

xcodegen generate --spec project.yml --quiet

rm -rf "$RESULT_BUNDLE"

# Simulator builds sign ad hoc; no certificate or provisioning profile is needed or created.
xcodebuild test \
  -project Makarra.xcodeproj \
  -scheme Makarra \
  -configuration Debug \
  -destination "platform=iOS Simulator,id=$DEVICE_ID" \
  -derivedDataPath "$DERIVED_DATA" \
  -resultBundlePath "$RESULT_BUNDLE" \
  -quiet

xcrun xcresulttool get test-results summary --path "$RESULT_BUNDLE" --compact \
  | /usr/bin/python3 -c '
import json, sys
s = json.load(sys.stdin)
print("check.sh: %s: %d passed, %d failed, %d skipped, %d total" % (
    s["result"], s["passedTests"], s["failedTests"], s["skippedTests"], s["totalTestCount"]))
sys.exit(0 if s["result"] == "Passed" else 1)
'

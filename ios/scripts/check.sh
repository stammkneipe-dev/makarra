#!/usr/bin/env bash
# Gate for the iOS client (ADR-003): generate the project, build, run the iOS and watch unit tests on
# named simulators. Works from a clean checkout; needs Xcode with iOS and watchOS runtimes and XcodeGen.
set -euo pipefail

cd "$(dirname "$0")/.."

DEVICE_NAME="${MAKARRA_SIMULATOR:-Makarra Check iPhone 17}"
DEVICE_TYPE="${MAKARRA_SIMULATOR_TYPE:-com.apple.CoreSimulator.SimDeviceType.iPhone-17}"
DERIVED_DATA="build/DerivedData"
RESULT_BUNDLE="build/MakarraTests.xcresult"
WATCH_NAME="${MAKARRA_WATCH_SIMULATOR:-Makarra Check Watch 46mm}"
WATCH_TYPE="${MAKARRA_WATCH_SIMULATOR_TYPE:-com.apple.CoreSimulator.SimDeviceType.Apple-Watch-Series-11-46mm}"
WATCH_RESULT_BUNDLE="build/MakarraWatchTests.xcresult"

command -v xcodegen >/dev/null || { echo "check.sh: xcodegen not found (brew install xcodegen)" >&2; exit 1; }

# Newest installed runtime per platform that can run the device type; the apps still target iOS
# and watchOS 26.0. Xcode can ship a device-specific runtime of the same version (e.g.
# iOS-27-2-iPhone19-4 for one model only), which would otherwise win the sort and fail to create
# the simulator.
newest_runtime() {
  xcrun simctl list runtimes --json | /usr/bin/python3 -c '
import json, sys
platform, device_type = sys.argv[1], sys.argv[2]
runtimes = [
    r for r in json.load(sys.stdin)["runtimes"]
    if r["platform"] == platform and r["isAvailable"]
    and any(t["identifier"] == device_type for t in r.get("supportedDeviceTypes", []))
]
runtimes.sort(key=lambda r: [int(p) for p in r["version"].split(".")])
print(runtimes[-1]["identifier"] if runtimes else "")
' "$1" "$2"
}

# A dedicated, named device so the gate never depends on whatever simulators happen to exist.
named_device() {
  local name="$1" type="$2" runtime="$3" id
  id="$(xcrun simctl list devices --json | /usr/bin/python3 -c '
import json, sys
name, runtime = sys.argv[1], sys.argv[2]
devices = json.load(sys.stdin)["devices"].get(runtime, [])
print(next((d["udid"] for d in devices if d["name"] == name and d["isAvailable"]), ""))
' "$name" "$runtime")"
  if [ -z "$id" ]; then
    id="$(xcrun simctl create "$name" "$type" "$runtime")"
    echo "check.sh: created simulator '$name' ($id)" >&2
  fi
  echo "$id"
}

RUNTIME="$(newest_runtime iOS "$DEVICE_TYPE")"
[ -n "$RUNTIME" ] || { echo "check.sh: no iOS simulator runtime for $DEVICE_TYPE installed" >&2; exit 1; }
WATCH_RUNTIME="$(newest_runtime watchOS "$WATCH_TYPE")"
[ -n "$WATCH_RUNTIME" ] || { echo "check.sh: no watchOS simulator runtime for $WATCH_TYPE installed" >&2; exit 1; }
DEVICE_ID="$(named_device "$DEVICE_NAME" "$DEVICE_TYPE" "$RUNTIME")"
WATCH_ID="$(named_device "$WATCH_NAME" "$WATCH_TYPE" "$WATCH_RUNTIME")"

xcodegen generate --spec project.yml --quiet

rm -rf "$RESULT_BUNDLE" "$WATCH_RESULT_BUNDLE"

# Simulator builds sign ad hoc; no certificate or provisioning profile is needed or created.
run_tests() {
  local scheme="$1" destination="$2" bundle="$3"
  xcodebuild test \
    -project Makarra.xcodeproj \
    -scheme "$scheme" \
    -configuration Debug \
    -destination "$destination" \
    -derivedDataPath "$DERIVED_DATA" \
    -resultBundlePath "$bundle" \
    -quiet

  xcrun xcresulttool get test-results summary --path "$bundle" --compact \
    | /usr/bin/python3 -c '
import json, sys
s = json.load(sys.stdin)
print("check.sh: %s %s: %d passed, %d failed, %d skipped, %d total" % (
    sys.argv[1], s["result"], s["passedTests"], s["failedTests"], s["skippedTests"], s["totalTestCount"]))
sys.exit(0 if s["result"] == "Passed" else 1)
' "$scheme"
}

run_tests Makarra "platform=iOS Simulator,id=$DEVICE_ID" "$RESULT_BUNDLE"
# Issue #52: a literal the code gained or lost must be in the String Catalogs before it ships.
scripts/strings-sync.sh --check
run_tests MakarraWatch "platform=watchOS Simulator,id=$WATCH_ID" "$WATCH_RESULT_BUNDLE"
# Issue #204: the accessibility audit of the main screens, offline; about 2.5 minutes.
MAKARRA_SIMULATOR="$DEVICE_NAME" scripts/a11y.sh

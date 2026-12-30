#!/usr/bin/env bash
# Runs Makarra's UI tests on the allowlisted physical TEST iPhone. Never installs or drives any
# other device; fails closed unless --udid is explicit and allowed.
set -euo pipefail

script_dir="$(cd "$(dirname "$0")" && pwd)"
ios_dir="$(cd "$script_dir/.." && pwd)"
default_allowlist="$script_dir/device_udids.allowlist"
allowlist_file="${MAKARRA_DEVICE_UDID_ALLOWLIST:-$default_allowlist}"
allowed_env="${MAKARRA_DEVICE_ALLOWED_UDIDS:-}"
allow_provisioning_updates="${MAKARRA_DEVICE_ALLOW_PROVISIONING_UPDATES:-0}"

udid=""
only_testing=()

usage() {
    cat <<'EOF'
Usage: ios/scripts/device_uitests.sh --udid <UDID> [--only-testing <Target/Class[/test]>]... [--allow-provisioning-updates]

Runs xcodebuild test with scheme MakarraDeviceUITests and configuration DeviceTest on the
explicitly allowed physical iPhone. Each run has its own results in ios/build/ios-device/<timestamp>/.
DeviceTest reuses ios/build/ios-device/DerivedData/ in this worktree.
EOF
}

die() {
    echo "device_uitests.sh: $*" >&2
    exit 1
}

while [ "$#" -gt 0 ]; do
    case "$1" in
        --udid)
            [ "$#" -ge 2 ] || die "--udid needs a value"
            udid="$2"
            shift 2
            ;;
        --udid=*)
            udid="${1#*=}"
            shift
            ;;
        --only-testing|-only-testing)
            [ "$#" -ge 2 ] || die "$1 needs a value"
            only_testing+=("$2")
            shift 2
            ;;
        --only-testing=*|-only-testing=*)
            only_testing+=("${1#*=}")
            shift
            ;;
        -only-testing:*|--only-testing:*)
            only_testing+=("${1#*:}")
            shift
            ;;
        --allow-provisioning-updates)
            allow_provisioning_updates=1
            shift
            ;;
        -h|--help)
            usage
            exit 0
            ;;
        *)
            die "unknown argument: $1"
            ;;
    esac
done

[ -n "$udid" ] || die "explicit --udid is required"
[[ "$udid" =~ ^[0-9A-Fa-f]{8}-[0-9A-Fa-f]{16}$ ]] || die "not a device UDID: $udid"
udid="$(printf '%s' "$udid" | tr '[:lower:]' '[:upper:]')"

allowed=0
if [ -f "$allowlist_file" ]; then
    while IFS= read -r line || [ -n "$line" ]; do
        line="${line%%#*}"
        line="$(printf '%s' "$line" | tr -d '[:space:]' | tr '[:lower:]' '[:upper:]')"
        [ -n "$line" ] || continue
        if [ "$line" = "$udid" ]; then
            allowed=1
        fi
    done < "$allowlist_file"
fi
if [ -n "$allowed_env" ]; then
    for entry in $(printf '%s' "$allowed_env" | tr ',;' '  '); do
        entry="$(printf '%s' "$entry" | tr '[:lower:]' '[:upper:]')"
        if [ "$entry" = "$udid" ]; then
            allowed=1
        fi
    done
fi
[ "$allowed" -eq 1 ] || die "UDID $udid is not in the allowlist ($allowlist_file or MAKARRA_DEVICE_ALLOWED_UDIDS); refusing"

command -v xcodegen >/dev/null || die "xcodegen not found"
command -v xcrun >/dev/null || die "xcrun not found"
command -v xcodebuild >/dev/null || die "xcodebuild not found"

cd "$ios_dir"
source scripts/test-lock.sh
exec 9>>"${TMPDIR:-/tmp}/makarra-iphone-$udid.lock"
/usr/bin/lockf -st 0 9 || die "test iPhone busy, check the existing run"

tmp="$(mktemp -d "${TMPDIR:-/tmp}/makarra-device-check.XXXXXX")"
trap 'rm -rf "$tmp"' EXIT

xcrun devicectl list devices --timeout 30 --json-output "$tmp/list.json" >/dev/null \
    || die "xcrun devicectl list devices failed; cannot verify paired state"
xcrun devicectl device info details --device "$udid" --timeout 30 --json-output "$tmp/details.json" >/dev/null \
    || die "xcrun devicectl device info details failed; cannot verify Developer Mode"
[ -s "$tmp/list.json" ] || die "devicectl returned no device list"
[ -s "$tmp/details.json" ] || die "devicectl returned no device details"

/usr/bin/python3 - "$udid" "$tmp/list.json" "$tmp/details.json" <<'PY'
import json
import sys

udid, list_path, detail_path = sys.argv[1:4]
udid = udid.upper()

def load(path):
    with open(path, encoding="utf-8") as handle:
        return json.load(handle)

def walk(value):
    if isinstance(value, dict):
        for key, child in value.items():
            if not isinstance(child, (dict, list)):
                yield key, child
            yield from walk(child)
    elif isinstance(value, list):
        for child in value:
            yield from walk(child)

def values_for(root, *names):
    wanted = {name.lower() for name in names}
    return [str(value) for key, value in walk(root) if key.lower() in wanted and value is not None]

try:
    listed = load(list_path)
    details = load(detail_path)
except Exception as error:
    sys.exit(f"device_uitests.sh: invalid devicectl JSON: {error}")

devices = listed.get("result", {}).get("devices", []) if isinstance(listed, dict) else []
device = None
for candidate in devices:
    ids = values_for(candidate, "identifier", "udid")
    if any(value.upper() == udid for value in ids):
        device = candidate
        break
if device is None:
    sys.exit(f"device_uitests.sh: device {udid} is not known to devicectl (not connected or not paired)")

pair_states = values_for(device, "pairingState") + values_for(details, "pairingState")
if not any(value.lower() == "paired" for value in pair_states):
    sys.exit(f"device_uitests.sh: device {udid} is not paired (pairingState={pair_states or 'missing'})")

developer_modes = values_for(details, "developerModeStatus") + values_for(device, "developerModeStatus")
if not any(value.lower() == "enabled" for value in developer_modes):
    sys.exit(f"device_uitests.sh: Developer Mode is not enabled on {udid} (developerModeStatus={developer_modes or 'missing'})")
print(f"device_uitests.sh: device {udid} is paired and Developer Mode is enabled")
PY

xcodegen generate --spec project.yml --quiet

stamp="$(date +%Y%m%d-%H%M%S)"
run_dir="$ios_dir/build/ios-device/$stamp"
if [ -e "$run_dir" ]; then
    run_dir="$run_dir-$$"
fi
mkdir -p "$run_dir"
derived_data="$ios_dir/build/ios-device/DerivedData"
result_bundle="$run_dir/MakarraDeviceUITests.xcresult"
attachments="$run_dir/attachments"
echo "device_uitests.sh: artifacts in $run_dir"

cmd=(
    xcodebuild test
    -project Makarra.xcodeproj
    -scheme MakarraDeviceUITests
    -configuration DeviceTest
    -destination "id=$udid"
    -parallel-testing-enabled NO
    -derivedDataPath "$derived_data"
    -resultBundlePath "$result_bundle"
)
if [ "$allow_provisioning_updates" = "1" ]; then
    cmd+=(-allowProvisioningUpdates)
fi
if [ "${#only_testing[@]}" -gt 0 ]; then
    for target in "${only_testing[@]}"; do
        cmd+=("-only-testing:$target")
    done
fi

set +e
/usr/bin/python3 -B scripts/xcode_test.py "${cmd[@]}"
status=$?
set -e

if [ "$status" -eq 124 ]; then exit "$status"; fi
if [ ! -d "$result_bundle" ]; then
    die "xcodebuild produced no xcresult (exit $status)"
fi

summary="$(xcrun xcresulttool get test-results summary --path "$result_bundle" --compact 2>/dev/null || true)"
if [ -n "$summary" ]; then
    printf '%s\n' "$summary"
fi
if [ "$status" -eq 0 ] && [ -z "$summary" ]; then
    die "xcresulttool returned no test summary"
fi
if [ "$status" -eq 0 ]; then
    printf '%s' "$summary" | /usr/bin/python3 -c '
import json, sys
try:
    summary = json.load(sys.stdin)
except Exception:
    sys.exit(1)
print("device_uitests.sh: %s passed, %s failed, %s skipped" % (
    summary.get("passedTests", 0), summary.get("failedTests", 0), summary.get("skippedTests", 0)))
sys.exit(0 if summary.get("result") == "Passed" and summary.get("passedTests", 0) > 0 else 1)
' || status=1
fi

if [ "$status" -ne 0 ]; then
    mkdir -p "$attachments"
    if xcrun xcresulttool export attachments --path "$result_bundle" --output-path "$attachments" --only-failures; then
        echo "device_uitests.sh: failure attachments in $attachments"
    else
        echo "device_uitests.sh: failed to export failure attachments" >&2
    fi
fi

if [ "$status" -ne 0 ]; then
    exit "$status"
fi

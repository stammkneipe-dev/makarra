#!/usr/bin/python3
"""Exercise the gate without a simulator, Xcode or a signing identity."""

import fcntl
import json
import os
from pathlib import Path
import shutil
import subprocess
import tempfile
import time
import unittest


class GateTests(unittest.TestCase):
    def setUp(self):
        temp = tempfile.TemporaryDirectory()
        self.addCleanup(temp.cleanup)
        self.root = Path(temp.name)
        self.scripts = self.root / "scripts"
        self.scripts.mkdir()
        for name in ("check.sh", "a11y.sh", "simulator_tests.py", "xcode_test.py", "test-lock.sh", "device_uitests.sh"):
            shutil.copy(Path(__file__).with_name(name), self.scripts)
        self.env = {k: v for k, v in os.environ.items() if not k.startswith("MAKARRA_")}
        self.env["TMPDIR"] = str(self.root)
        self.env["PATH"] = f"{self.root}:/usr/bin:/bin"
        for name, body in {
            "xcodegen": ":",
            "scripts/strings-sync.sh": 'test "$1" = --check',
            "xcrun": r'''
case "$1 $2 $3" in
  'devicectl list devices'|'devicectl device info')
    echo '{"result":{"devices":[{"udid":"00000000-0000000000000000","pairingState":"paired","developerModeStatus":"enabled"}]}}' > "${!#}" ;;
  'simctl list runtimes') echo '{"runtimes":[
    {"platform":"iOS","isAvailable":true,"version":"27.2","identifier":"phone","supportedDeviceTypes":[{"identifier":"com.apple.CoreSimulator.SimDeviceType.iPhone-17"}]},
    {"platform":"iOS","isAvailable":true,"version":"27.3","identifier":"wrong","supportedDeviceTypes":[]},
    {"platform":"watchOS","isAvailable":true,"version":"27.2","identifier":"watch","supportedDeviceTypes":[{"identifier":"com.apple.CoreSimulator.SimDeviceType.Apple-Watch-Series-11-46mm"}]}]}' ;;
  'simctl list devices') if [ -n "$DEVICES" ]; then echo "$DEVICES"; else echo '{"devices":{}}'; fi ;;
  'simctl create '*) echo "$5-id" ;;
  'simctl shutdown '*|'simctl delete '*) : ;;
  'xcresulttool get test-results') printf '{"result":"Passed","passedTests":%s,"failedTests":0,"skippedTests":0,"totalTestCount":%s}\n' "${PASSED:-1}" "${PASSED:-1}" ;;
  *) exit 99 ;;
esac
''',
            "xcodebuild": r'''
while [ "$#" -gt 0 ]; do
  case "$1" in
    -resultBundlePath) mkdir -p "$2" ;;
    -scheme) suite="$2" ;;
  esac
  shift
done
if [ "$suite" = "${STALL:-}" ]; then
  (trap '' INT TERM; exec sleep 15) &
  echo "$!" > child
  wait
fi
if [ "$suite" = "${FAIL:-}" ]; then exit 65; fi
''',
        }.items():
            path = self.root / name
            path.write_text('#!/bin/bash\necho "${0##*/} $*" >> calls\n' + body + "\n")
            path.chmod(0o755)

    def invoke(self, script="check.sh", *args, **env):
        return subprocess.run([self.scripts / script, *args], env={**self.env, **env},
                              cwd=self.root, capture_output=True, text=True, timeout=14)

    def calls(self):
        return (self.root / "calls").read_text().splitlines()

    def test_full_gate(self):
        result = self.invoke()
        self.assertEqual(result.returncode, 0, result.stderr)
        calls = self.calls()
        builds = [line for line in calls if line.startswith("xcodebuild ")]
        self.assertEqual(len(builds), 3)
        for build, scheme, destination in zip(builds, ("Makarra", "MakarraWatch", "MakarraUITests"),
                                              ("phone-id", "watch-id", "phone-id")):
            self.assertIn(f"-scheme {scheme} ", build)
            self.assertIn(f"id={destination}", build)
            self.assertNotIn("-only-testing", build)
        self.assertLess(calls.index(builds[0]), calls.index("strings-sync.sh --check"))
        self.assertLess(calls.index("strings-sync.sh --check"), calls.index(builds[1]))
        self.assertEqual(sum(line.startswith("xcodegen ") for line in calls), 1)
        self.assertEqual(sum(line.startswith("xcrun xcresulttool ") for line in calls), 3)
        self.assertEqual(len(list(self.root.rglob("*.xcresult"))), 3)

    def test_device_all_and_subset(self):
        udid = "00000000-0000000000000000"
        (self.scripts / "device_udids.allowlist").write_text(udid + "\n")
        option = "-only-testing:MakarraDeviceUITests/NavigationUITests"
        for count, args in enumerate(([], [option]), start=1):
            result = self.invoke("device_uitests.sh", "--udid", udid, *args)
            self.assertEqual(result.returncode, 0, result.stderr)
            builds = [line for line in self.calls() if line.startswith("xcodebuild ")]
            self.assertEqual(len(builds), count, result.stderr)
            self.assertIn("-scheme MakarraDeviceUITests -configuration DeviceTest", builds[-1])
            self.assertIn("ios-device/DerivedData ", builds[-1])
            self.assertEqual(option in builds[-1], bool(args))
        self.assertEqual(len(list(self.root.rglob("MakarraDeviceUITests.xcresult"))), 2)

    def test_focused_ui(self):
        devices = {"devices": {"com.apple.CoreSimulator.SimRuntime.iOS-27-2": [{"name": "Mine", "udid": "existing", "isAvailable": True}]}}
        option = "-only-testing:MakarraUITests/AccessibilityAuditTests/testLogin"
        result = self.invoke("a11y.sh", option, MAKARRA_SIMULATOR="Mine", DEVICES=json.dumps(devices))
        self.assertEqual(result.returncode, 0, result.stderr)
        builds = [line for line in self.calls() if line.startswith("xcodebuild ")]
        self.assertEqual(len(builds), 1)
        self.assertIn(option, builds[0])
        self.assertIn("id=existing", builds[0])
        self.assertFalse(any("simctl delete" in line for line in self.calls()))

    def test_ui_keeps_both_runs_and_rejects_empty_summaries(self):
        for passed, expected in (("1", 0), ("0", 1)):
            result = self.invoke("a11y.sh", PASSED=passed)
            self.assertEqual(result.returncode, expected, result.stderr)
        self.assertEqual(len(list(self.root.rglob("MakarraUITests.xcresult"))), 2)

    def test_existing_simulator_state(self):
        for state in ("Booted", "Shutdown"):
            devices = {"devices": {"com.apple.CoreSimulator.SimRuntime.iOS-27-2": [
                {"name": "Mine", "udid": state, "state": state}]}}
            result = self.invoke("a11y.sh", MAKARRA_SIMULATOR="Mine", DEVICES=json.dumps(devices))
            self.assertEqual(result.returncode, 0, result.stderr)
            self.assertEqual(f"xcrun simctl shutdown {state}" in self.calls(), state == "Shutdown")
            self.assertNotIn(f"xcrun simctl delete {state}", self.calls())

    def test_ambiguous_simulator(self):
        devices = {"devices": {"com.apple.CoreSimulator.SimRuntime.iOS-27-2": [
            {"name": "Mine", "udid": "a"}, {"name": "Mine", "udid": "b"}]}}
        result = self.invoke("a11y.sh", MAKARRA_SIMULATOR="Mine", DEVICES=json.dumps(devices))
        self.assertNotEqual(result.returncode, 0)
        self.assertIn("ambiguous", result.stderr)
        self.assertFalse(any("xcodebuild" in line for line in self.calls()))

    def test_reject_gate_filter_and_destination_override(self):
        self.assertNotEqual(self.invoke("check.sh", "-only-testing:MakarraTests").returncode, 0)
        self.assertNotEqual(self.invoke("a11y.sh", "-destination", "id=other").returncode, 0)
        self.assertFalse((self.root / "calls").exists())

    def test_idle_limit(self):
        result = self.invoke("a11y.sh", STALL="MakarraUITests", MAKARRA_XCODE_IDLE_TIMEOUT="1")
        self.assertEqual(result.returncode, 124, result.stderr)
        self.assertIn("MAKARRA_XCODE_IDLE_TIMEOUT", result.stderr)
        self.assertIn("xcrun simctl delete phone-id", self.calls())

    def test_keep_build_failure(self):
        result = self.invoke(FAIL="Makarra")
        self.assertEqual(result.returncode, 65, result.stderr)
        self.assertFalse(any("MakarraWatch" in line for line in self.calls()))

    def test_lock_before_generation(self):
        (self.root / "build").mkdir()
        with (self.root / "build/.test.lock").open("w") as lock:
            fcntl.flock(lock, fcntl.LOCK_EX)
            result = self.invoke()
        self.assertNotEqual(result.returncode, 0)
        self.assertIn("busy", result.stderr)
        self.assertFalse((self.root / "calls").exists())

    def test_stalled_process_group(self):
        started = time.monotonic()
        result = self.invoke(STALL="Makarra", MAKARRA_IOS_TIMEOUT="1")
        self.assertEqual(result.returncode, 124, result.stderr)
        self.assertIn("Makarra", result.stderr)
        self.assertLess(time.monotonic() - started, 12)
        with self.assertRaises(ProcessLookupError):
            os.kill(int((self.root / "child").read_text()), 0)
        self.assertIn("xcrun simctl shutdown phone-id", self.calls())


if __name__ == "__main__":
    unittest.main()

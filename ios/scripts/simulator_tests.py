#!/usr/bin/python3 -B
"""Generate once, keep incremental builds in this checkout, and isolate test results."""

from contextlib import ExitStack
import fcntl
import json
import os
from pathlib import Path
import signal
import subprocess
import sys
import tempfile

import xcode_test


def simctl(*args):
    return subprocess.check_output(["xcrun", "simctl", *args], text=True, timeout=60).strip()


def simulator(watch, cleanup):
    platform = "watchOS" if watch else "iOS"
    key = "MAKARRA_WATCH_SIMULATOR" if watch else "MAKARRA_SIMULATOR"
    name = os.environ.get(key)
    model = "Apple-Watch-Series-11-46mm" if watch else "iPhone-17"
    kind = os.environ.get(key + "_TYPE", "com.apple.CoreSimulator.SimDeviceType." + model)
    if name:
        devices = json.loads(simctl("list", "devices", "available", "--json"))["devices"]
        matches = [d for runtime, entries in devices.items()
                   if f".{platform}-" in runtime
                   for d in entries if d["name"] == name]
        if len(matches) > 1:
            sys.exit(f"{key}={name!r} is ambiguous, choose a unique simulator name")
        if matches:
            prior = matches[0]
            return prior["udid"], prior.get("state") == "Shutdown"

    # A newer device-specific runtime may not support this model.
    compatible = [r for r in json.loads(simctl("list", "runtimes", "--json"))["runtimes"]
                  if r["platform"] == platform and r["isAvailable"]
                  and any(t["identifier"] == kind for t in r.get("supportedDeviceTypes", []))]
    if not compatible:
        sys.exit(f"No installed {platform} simulator runtime supports {kind}")
    runtime = max(compatible, key=lambda r: tuple(map(int, r["version"].split("."))))
    label = name or f"Makarra {Path.cwd().parent.name} {platform} {os.getpid()}"
    udid = simctl("create", label, kind, runtime["identifier"])
    print(f"check.sh: created simulator '{label}' ({udid})", flush=True)
    if not name:
        cleanup.callback(simctl, "delete", udid)
    return udid, True


def test(scheme, udid, shutdown, directory, args):
    platform = "watchOS" if scheme == "MakarraWatch" else "iOS"
    bundle = directory / (scheme + ("Tests" if not scheme.endswith("Tests") else "") + ".xcresult")
    command = [
        "xcodebuild", "test", "-project", "Makarra.xcodeproj", "-scheme", scheme,
        "-configuration", "Debug", "-destination", f"platform={platform} Simulator,id={udid}",
        "-parallel-testing-enabled", "NO", "-derivedDataPath", "build/DerivedData",
        "-resultBundlePath", str(bundle), *args,
    ]
    try:
        code = xcode_test.run(command)
    finally:
        if shutdown:
            # A build failure can leave the simulator already shut down.
            subprocess.run(["xcrun", "simctl", "shutdown", udid], timeout=60)
    if code:
        sys.exit(code)
    summary = json.loads(subprocess.check_output([
        "xcrun", "xcresulttool", "get", "test-results", "summary", "--path", bundle, "--compact",
    ], timeout=60))
    label = "a11y.sh" if scheme == "MakarraUITests" else "check.sh"
    print(f"{label}: {scheme} " + ("{result}: {passedTests} passed, {failedTests} failed, "
          "{skippedTests} skipped, {totalTestCount} total").format(**summary), flush=True)
    if summary["result"] != "Passed" or not summary["passedTests"]:
        sys.exit(1)


def main():
    os.chdir(Path(__file__).resolve().parent.parent)
    suites = ("Makarra", "MakarraWatch", "MakarraUITests")
    if len(sys.argv) < 2:
        sys.exit("Usage: simulator_tests.py Makarra|MakarraWatch|MakarraUITests [-only-testing:…]")
    selection, *args = sys.argv[1:]
    if selection == "check":
        if args:
            sys.exit("check.sh always runs the full gate; use simulator_tests.py for focused tests")
    elif selection in suites:
        suites = (selection,)
    else:
        sys.exit("Expected Makarra, MakarraWatch or MakarraUITests")
    if any(arg in {"-destination", "-scheme", "-derivedDataPath", "-resultBundlePath", "-project"}
           for arg in args):
        sys.exit("The simulator runner selects the destination, scheme, project and output paths")
    Path("build").mkdir(exist_ok=True)
    with open("build/.test.lock", "w") as lock, ExitStack() as cleanup:
        try:
            fcntl.flock(lock, fcntl.LOCK_EX | fcntl.LOCK_NB)
        except BlockingIOError:
            sys.exit("iOS test gate busy in this worktree. Check the existing log.")
        directory = Path(tempfile.mkdtemp(prefix="tests-", dir="build")).resolve()
        print(f"check.sh: results in {directory}", flush=True)
        subprocess.run(["xcodegen", "generate", "--spec", "project.yml", "--quiet"],
                       check=True, timeout=120)
        devices = {}
        for scheme in suites:
            watch = scheme == "MakarraWatch"
            if watch not in devices:
                devices[watch] = simulator(watch, cleanup)
            udid, shutdown = devices[watch]
            test(scheme, udid, shutdown, directory, args)
            if scheme == "Makarra":
                subprocess.run(["scripts/strings-sync.sh", "--check"], check=True, timeout=120)


if __name__ == "__main__":
    signal.signal(signal.SIGTERM, xcode_test.cancel)
    signal.signal(signal.SIGINT, xcode_test.cancel)
    try:
        main()
    except (OSError, subprocess.SubprocessError, ValueError) as error:
        sys.exit(f"iOS tests: {error}")

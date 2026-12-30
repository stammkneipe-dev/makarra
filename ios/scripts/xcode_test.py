"""Wall and inactivity limits for a single xcodebuild test invocation."""

import os
from pathlib import Path
import signal
import subprocess
import sys
import time


def seconds(key, default):
    value = os.environ.get(key, str(default))
    if not value.isdecimal() or int(value) < 1:
        sys.exit(f"{key} must be a positive number of seconds")
    return int(value)


def stop(process):
    # XCTest helpers can outlive xcodebuild. Signal only our new process group.
    try:
        os.killpg(process.pid, signal.SIGINT)
        try:
            process.wait(timeout=5)
        except subprocess.TimeoutExpired:
            pass
        os.killpg(process.pid, signal.SIGKILL)
    except ProcessLookupError:
        pass
    process.wait(timeout=5)


def run(command):
    scheme = command[command.index("-scheme") + 1]
    bundle = Path(command[command.index("-resultBundlePath") + 1])
    log = bundle.with_suffix(".log")
    key, default = {
        "Makarra": ("MAKARRA_IOS_TIMEOUT", 900),
        "MakarraWatch": ("MAKARRA_WATCH_TIMEOUT", 900),
        "MakarraUITests": ("MAKARRA_UI_TIMEOUT", 3600),
        "MakarraDeviceUITests": ("MAKARRA_DEVICE_TIMEOUT", 3600),
    }[scheme]
    limit = seconds(key, default)
    idle = seconds("MAKARRA_XCODE_IDLE_TIMEOUT", 360)
    print(f"{scheme}: timeout {limit}s, idle {idle}s. Follow: tail -f '{log}'", flush=True)
    start = progress = time.monotonic()
    size = 0
    with log.open("xb") as output:
        process = subprocess.Popen(command, stdout=output, stderr=subprocess.STDOUT,
                                   start_new_session=True)
        try:
            while True:
                now = time.monotonic()
                written = os.fstat(output.fileno()).st_size
                if written != size:
                    size, progress = written, now
                remaining = min(start + limit, progress + idle) - now
                if remaining <= 0:
                    if process.poll() is not None:
                        code = process.returncode
                        break
                    reason = key if now >= start + limit else "MAKARRA_XCODE_IDLE_TIMEOUT"
                    print(f"{scheme}: timeout ({reason}), {now-start:.0f}s elapsed, "
                          f"{now-progress:.0f}s idle. Log: {log}, results: {bundle}",
                          file=sys.stderr)
                    stop(process)
                    return 124
                try:
                    code = process.wait(timeout=min(60, remaining))
                    break
                except subprocess.TimeoutExpired:
                    print(f"{scheme}: {time.monotonic()-start:.0f}s elapsed, "
                          f"{os.fstat(output.fileno()).st_size} bytes logged", flush=True)
        except BaseException:
            stop(process)
            raise
    print(f"{scheme}: xcodebuild exit {code} after {time.monotonic()-start:.1f}s", flush=True)
    if code:
        subprocess.run(["tail", "-40", str(log)], stderr=sys.stderr, stdout=sys.stderr)
    return code if code >= 0 else 128 - code


def cancel(signum, _frame):
    sys.exit(128 + signum)


if __name__ == "__main__":
    signal.signal(signal.SIGTERM, cancel)
    signal.signal(signal.SIGINT, cancel)
    sys.exit(run(sys.argv[1:]))

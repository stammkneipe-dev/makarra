"""Bounded host-side coordinator; does not build, configure, or relaunch apps."""

import argparse
import math
import os
import signal
import shlex
import subprocess
import tempfile
import time
from dataclasses import dataclass
from pathlib import Path
from typing import BinaryIO, Sequence


class CaptureError(RuntimeError):
    pass


@dataclass
class Worker:
    name: str
    process: subprocess.Popen[bytes]
    log: BinaryIO


class CaptureCoordinator:
    """One deadline includes setup, workers, and cleanup. Use as a context manager."""

    def __init__(self, work: Path, artifacts: Path, seconds: float = 120):
        if not math.isfinite(seconds) or not 0 < seconds <= 120:
            raise ValueError("capture budget must be finite and within (0, 120]")
        self.work = work.resolve(strict=True)
        artifacts.mkdir(parents=True, exist_ok=True)
        self.stage = Path(tempfile.mkdtemp(prefix="watch-capture-", dir=artifacts))
        self.end = time.monotonic() + seconds
        self.deadline = self.end - min(5, seconds / 4)
        self.workers: list[Worker] = []
        self.cleanup_commands: list[Sequence[str]] = []
        self.cleanup_errors: list[str] = []
        self.previous_handlers = {}
        self.closed = False
        self.cancelled = None

    def __enter__(self):
        self.previous_handlers = {
            signum: signal.getsignal(signum) for signum in (signal.SIGTERM, signal.SIGINT)
        }
        for signum in self.previous_handlers:
            signal.signal(signum, self._cancel)
        return self

    def __exit__(self, exc_type, exc_value, traceback):
        try:
            self.close()
        finally:
            for signum, handler in self.previous_handlers.items():
                signal.signal(signum, handler)
        if exc_type is None and self.cleanup_errors:
            raise CaptureError("cleanup failed: " + "; ".join(self.cleanup_errors))
        if exc_type is None and self.cancelled is not None:
            raise CaptureError(f"capture cancelled by signal {self.cancelled}")

    def _cancel(self, signum, frame):
        # Defer raising until every Popen has been registered for cleanup.
        self.cancelled = signum

    def _remaining(self):
        if self.cancelled is not None:
            raise CaptureError(f"capture cancelled by signal {self.cancelled}")
        remaining = self.deadline - time.monotonic()
        if remaining <= 0:
            raise CaptureError("absolute capture deadline exceeded")
        return remaining

    def _check_exits(self):
        for worker in self.workers:
            code = worker.process.poll()
            if code is not None and code != 0:
                raise CaptureError(f"{worker.name} exited {code}; see {self.stage}")

    def start(self, name: str, command: Sequence[str]) -> Worker:
        if self.closed:
            raise CaptureError("coordinator already closed")
        self._remaining()
        self._check_exits()
        if not name or not name.replace("-", "").isalnum():
            raise ValueError("worker name must be alphanumeric with optional hyphens")
        if any(worker.name == name for worker in self.workers):
            raise ValueError("worker names must be unique")
        if not command:
            raise ValueError("command must contain an executable")
        log = (self.stage / (name + ".log")).open("xb")
        try:
            process = subprocess.Popen(
                command,
                cwd=self.work,
                env={**os.environ, "MAKARRA_WATCH_CAPTURE_STAGE": str(self.stage)},
                stdin=subprocess.DEVNULL,
                stdout=log,
                stderr=subprocess.STDOUT,
                start_new_session=True,
            )
        except BaseException:
            log.close()
            raise
        worker = Worker(name, process, log)
        self.workers.append(worker)
        return worker

    def _wait(self, complete):
        while True:
            remaining = self._remaining()
            self._check_exits()
            if complete():
                return
            time.sleep(min(0.02, remaining))

    def setup(self, name: str, command: Sequence[str]):
        worker = self.start(name, command)
        self._wait(lambda: worker.process.poll() == 0)

    def marker(self, name: str) -> Path:
        if Path(name).name != name or name in ("", ".", ".."):
            raise ValueError("marker must be a filename in this run's directory")
        return self.stage / name

    def wait_marker(self, name: str):
        marker = self.marker(name)

        def ready():
            if marker.is_file():
                return True
            if self.workers and all(worker.process.poll() is not None for worker in self.workers):
                raise CaptureError(f"workers exited without marker {name}")
            return False

        self._wait(ready)

    def wait_all(self):
        self._wait(lambda: all(worker.process.poll() == 0 for worker in self.workers))

    def require_markers(self, names: Sequence[str]):
        self._remaining()
        self._check_exits()
        for name in names:
            if not self.marker(name).is_file():
                raise CaptureError(f"missing completion marker {name}")

    def capture_pair(self, phone: Sequence[str], watch: Sequence[str], ready: str,
                     required: Sequence[str]):
        self.start("phone", phone)
        self.wait_marker(ready)
        self.start("watch", watch)
        self.wait_all()
        self.require_markers(required)

    def cleanup(self, command: Sequence[str]):
        """Register only commands targeting resources owned by this capture."""
        self.cleanup_commands.append(tuple(command))

    def _signal_group(self, worker: Worker, signum: int):
        worker.process.poll()
        try:
            os.killpg(worker.process.pid, signum)
        except ProcessLookupError:
            pass
        except OSError as error:
            self.cleanup_errors.append(f"{worker.name} group signal: {type(error).__name__}")

    def _stop(self, workers: Sequence[Worker]):
        # A leader may have exited while its descendants still own the group.
        for worker in workers:
            self._signal_group(worker, signal.SIGTERM)
        if workers:
            time.sleep(min(0.1, max(0, self.end - time.monotonic())))
        for worker in workers:
            self._signal_group(worker, signal.SIGKILL)
        for worker in workers:
            try:
                worker.process.wait(timeout=max(0, self.end - time.monotonic()))
            except subprocess.TimeoutExpired:
                self.cleanup_errors.append(worker.name + " could not be reaped within budget")
            finally:
                worker.log.close()

    def close(self):
        if self.closed:
            return
        self.closed = True
        self._stop(self.workers)
        for index, command in enumerate(self.cleanup_commands):
            remaining = self.end - time.monotonic()
            if remaining <= 0:
                self.cleanup_errors.append("resource cleanup budget exhausted")
                break
            log = (self.stage / f"cleanup-{index}.log").open("xb")
            worker = None
            try:
                worker = Worker(
                    f"cleanup-{index}",
                    subprocess.Popen(command, cwd=self.work, stdin=subprocess.DEVNULL, stdout=log,
                                     stderr=subprocess.STDOUT, start_new_session=True),
                    log,
                )
                code = worker.process.wait(timeout=max(0, remaining - min(0.2, remaining / 2)))
                if code != 0:
                    self.cleanup_errors.append(f"cleanup-{index} exited {code}")
            except (OSError, subprocess.TimeoutExpired) as error:
                self.cleanup_errors.append(f"cleanup-{index}: {type(error).__name__}")
            finally:
                if worker is not None:
                    self._stop([worker])
                else:
                    log.close()


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--work", required=True, type=Path)
    parser.add_argument("--artifacts", required=True, type=Path)
    parser.add_argument("--seconds", type=float, default=120)
    parser.add_argument("--phone-command", required=True, type=shlex.split)
    parser.add_argument("--watch-command", required=True, type=shlex.split)
    parser.add_argument("--setup-command", action="append", type=shlex.split, default=[])
    parser.add_argument("--cleanup-command", action="append", type=shlex.split, default=[])
    parser.add_argument("--ready-marker", default="phone-ready.txt")
    parser.add_argument("--required-marker", action="append", required=True)
    args = parser.parse_args()
    capture = None
    try:
        with CaptureCoordinator(args.work, args.artifacts, args.seconds) as capture:
            print("CAPTURE_STAGE", capture.stage, flush=True)
            for command in args.cleanup_command:
                capture.cleanup(command)
            for index, command in enumerate(args.setup_command):
                capture.setup(f"setup-{index}", command)
            capture.capture_pair(args.phone_command, args.watch_command,
                                 args.ready_marker, args.required_marker)
    except (CaptureError, OSError, ValueError) as error:
        print("CAPTURE_FAIL", type(error).__name__, str(error), flush=True)
        if capture is not None:
            for error in capture.cleanup_errors:
                print("CLEANUP_FAIL", error, flush=True)
        return 1
    print("CAPTURE_PASS", flush=True)
    return 0


if __name__ == "__main__":
    raise SystemExit(main())

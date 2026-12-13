"""Offline subprocess regressions; no simulator, account, or xcodebuild access."""

import os
import signal
import subprocess
import sys
import tempfile
import time
import unittest
from pathlib import Path

from watch_capture import CaptureCoordinator, CaptureError


TEMP = Path("/private/var/folders/23/tg_nxvb56ybfx4bqy70w6rjm0000gn/T/opencode")


def python(source):
    return [sys.executable, "-c", source]


def running(pid):
    result = subprocess.run(["ps", "-o", "stat=", "-p", str(pid)],
                            capture_output=True, text=True, timeout=1)
    return result.returncode == 0 and not result.stdout.strip().startswith("Z")


class CoordinatorTests(unittest.TestCase):
    def setUp(self):
        self.directory = tempfile.TemporaryDirectory(prefix="watch-coordinator-test-", dir=TEMP)
        self.root = Path(self.directory.name)

    def tearDown(self):
        self.directory.cleanup()

    def coordinator(self, seconds=2):
        return CaptureCoordinator(self.root, self.root, seconds)

    def test_failed_phone_aborts_readiness(self):
        started = time.monotonic()
        with self.assertRaisesRegex(CaptureError, "phone exited 7"):
            with self.coordinator() as capture:
                phone = capture.start("phone", python("raise SystemExit(7)"))
                self.assertEqual(phone.process.wait(timeout=1), 7)
                capture.wait_marker("phone-ready.txt")
        self.assertLess(time.monotonic() - started, 0.8)

    def test_phone_failure_observed_while_watch_runs(self):
        with self.assertRaisesRegex(CaptureError, "phone exited 9"):
            with self.coordinator() as capture:
                phone = capture.start("phone", python("import time; time.sleep(.1); raise SystemExit(9)"))
                watch = capture.start("watch", python("import time; time.sleep(30)"))
                capture.wait_all()
        self.assertIsNotNone(phone.process.poll())
        self.assertIsNotNone(watch.process.poll())

    def test_watch_failure_observed_during_marker_wait(self):
        with self.assertRaisesRegex(CaptureError, "watch exited 8"):
            with self.coordinator() as capture:
                capture.start("phone", python("import time; time.sleep(30)"))
                capture.start("watch", python("raise SystemExit(8)"))
                capture.wait_marker("watch-ready.txt")

    def test_setup_failure_prevents_workers(self):
        with self.assertRaisesRegex(CaptureError, "setup exited 6"):
            with self.coordinator() as capture:
                capture.setup("setup", python("raise SystemExit(6)"))
                capture.start("phone", python("raise SystemExit(0)"))
        self.assertEqual([worker.name for worker in capture.workers], ["setup"])

    def test_setup_and_pair_share_absolute_deadline(self):
        started = time.monotonic()
        with self.assertRaisesRegex(CaptureError, "absolute capture deadline"):
            with self.coordinator(seconds=0.7) as capture:
                capture.setup("setup", python("import time; time.sleep(.2)"))
                capture.start("phone", python("import time; time.sleep(30)"))
                capture.start("watch", python("import time; time.sleep(30)"))
                capture.wait_all()
        self.assertLess(time.monotonic() - started, 0.95)

    def test_unique_markers_do_not_accept_previous_run(self):
        with self.coordinator() as first:
            first.marker("phone-ready.txt").touch()
        with self.assertRaisesRegex(CaptureError, "workers exited without marker"):
            with self.coordinator() as second:
                self.assertNotEqual(first.stage, second.stage)
                second.start("phone", python("pass"))
                second.wait_marker("phone-ready.txt")

    def test_success_and_required_completion_markers(self):
        with self.coordinator() as capture:
            phone = python(
                "import os,pathlib; p=pathlib.Path(os.environ['MAKARRA_WATCH_CAPTURE_STAGE']); "
                "(p/'phone-ready.txt').touch(); (p/'phone-discarded.txt').touch()")
            capture.capture_pair(phone, python("pass"), "phone-ready.txt", ["phone-discarded.txt"])
            self.assertEqual([worker.name for worker in capture.workers], ["phone", "watch"])
        self.assertTrue(all(worker.log.closed for worker in capture.workers))

    def test_missing_completion_marker_fails(self):
        with self.assertRaisesRegex(CaptureError, "missing completion marker"):
            with self.coordinator() as capture:
                capture.require_markers(["phone-discarded.txt"])

    def test_marker_does_not_hide_failed_partner(self):
        with self.assertRaisesRegex(CaptureError, "phone exited 7"):
            with self.coordinator() as capture:
                capture.marker("phone-ready.txt").touch()
                worker = capture.start("phone", python("raise SystemExit(7)"))
                worker.process.wait(timeout=1)
                capture.wait_marker("phone-ready.txt")

    def test_spawn_failure_still_cleans_resources(self):
        flag = self.root / "cleaned"
        with self.assertRaises(FileNotFoundError):
            with self.coordinator() as capture:
                capture.cleanup(python(f"from pathlib import Path; Path({str(flag)!r}).touch()"))
                capture.start("phone", [str(self.root / "missing-executable")])
        self.assertTrue(flag.exists())
        self.assertEqual(capture.workers, [])

    def test_child_group_stopped_even_after_parent_exits(self):
        pid = None
        try:
            with self.coordinator() as capture:
                worker = capture.start("parent", python(
                    "import subprocess,sys,os,pathlib; "
                    "child=subprocess.Popen([sys.executable,'-c',"
                    "'import signal,time; signal.signal(signal.SIGTERM,signal.SIG_IGN); time.sleep(30)']); "
                    "p=pathlib.Path(os.environ['MAKARRA_WATCH_CAPTURE_STAGE']); "
                    "(p/'child.txt').write_text(str(child.pid))"))
                capture.wait_marker("child.txt")
                pid = int(capture.marker("child.txt").read_text())
                self.assertEqual(worker.process.wait(timeout=1), 0)
                self.assertTrue(running(pid))
            limit = time.monotonic() + 1
            while running(pid) and time.monotonic() < limit:
                time.sleep(0.02)
            self.assertFalse(running(pid))
        finally:
            if pid is not None and running(pid):
                os.kill(pid, signal.SIGKILL)

    def test_exception_cleanup_stops_both_groups_and_runs_resource_cleanup(self):
        flag = self.root / "cleaned"
        with self.assertRaisesRegex(RuntimeError, "abort"):
            with self.coordinator() as capture:
                capture.cleanup(python(f"from pathlib import Path; Path({str(flag)!r}).touch()"))
                capture.start("phone", python("import time; time.sleep(30)"))
                capture.start("watch", python("import time; time.sleep(30)"))
                raise RuntimeError("abort")
        self.assertTrue(flag.exists())
        self.assertTrue(all(worker.process.poll() is not None for worker in capture.workers))

    def test_sigterm_cleanup_and_handler_restoration(self):
        previous = signal.getsignal(signal.SIGTERM)
        with self.assertRaisesRegex(CaptureError, "cancelled by signal"):
            with self.coordinator() as capture:
                worker = capture.start("phone", python("import time; time.sleep(30)"))
                os.kill(os.getpid(), signal.SIGTERM)
                capture.wait_all()
        self.assertIsNotNone(worker.process.poll())
        self.assertEqual(signal.getsignal(signal.SIGTERM), previous)

    def test_cleanup_failure_and_hang_are_bounded_and_reported(self):
        started = time.monotonic()
        with self.assertRaisesRegex(CaptureError, "cleanup failed"):
            with self.coordinator(seconds=0.7) as capture:
                capture.cleanup(python("raise SystemExit(4)"))
                capture.cleanup(python("import time; time.sleep(30)"))
        self.assertLess(time.monotonic() - started, 0.95)
        self.assertTrue(capture.cleanup_errors)

    def test_rejects_invalid_budgets_and_marker_traversal(self):
        for seconds in (0, -1, 121, float("inf"), float("nan")):
            with self.assertRaises(ValueError):
                self.coordinator(seconds)
        with self.coordinator() as capture:
            with self.assertRaises(ValueError):
                capture.marker("../phone-ready.txt")

    def test_cli_setup_failure_never_launches_phone(self):
        import shlex

        command = [sys.executable, str(Path(__file__).with_name("watch_capture.py")),
                   "--work", str(self.root), "--artifacts", str(self.root), "--seconds", "2",
                   "--setup-command", shlex.join(python("raise SystemExit(5)")),
                   "--phone-command", shlex.join(python("pass")),
                   "--watch-command", shlex.join(python("pass")),
                   "--required-marker", "phone-discarded.txt"]
        result = subprocess.run(command, capture_output=True, text=True, timeout=3)
        self.assertEqual(result.returncode, 1, result.stdout + result.stderr)
        self.assertIn("setup-0 exited 5", result.stdout)
        self.assertEqual(list(self.root.glob("*/phone.log")), [])


if __name__ == "__main__":
    unittest.main()

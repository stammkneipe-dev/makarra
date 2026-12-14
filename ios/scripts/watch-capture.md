# Bounded Watch process coordination

For marketing images, use [the screenshot guide](../../docs/ios/screenshots.md) and `watch_screenshots.py`. It renders the real views with demo snapshots, without accounts or Health. Do not rebuild paired UI tests to capture static images.

`watch_capture.py` is a host-side process coordinator for real integration work. It does not verify WatchConnectivity by itself and does not contain a phone/Watch UI-test target.

## Offline verification

```sh
PYTHONDONTWRITEBYTECODE=1 python3 -W error::ResourceWarning ios/scripts/watch_capture_test.py -v
mise run check
```

Tests run actual subprocesses, including an exited parent with a live child. They use the system temporary directory by default. Set `MAKARRA_WATCH_CAPTURE_TEST_TMPDIR` to an existing temporary directory when required.

## Paired XCTest startup

Build, install and boot the owned simulator pair before starting the proof. Do not place those operations inside the short tick/acknowledgement deadline.

Start both XCTest runners concurrently with `CaptureCoordinator.start`. `capture_pair` and the generic CLI start the Watch worker after the phone-ready marker; that sequence is unsuitable for slow XCTest bootstrap. It previously left about4seconds for Watch startup. Keep those helpers for short workers whose delayed startup is intentional.

```python
with CaptureCoordinator(work, artifacts, seconds=120) as capture:
    capture.start("phone", phone_command)
    capture.start("watch", watch_command)
    capture.wait_marker("phone-runner-ready.txt")
    capture.wait_marker("watch-runner-ready.txt")
    capture.wait_marker("phone-ready.txt")
    capture.wait_marker("watch-set-ready.txt")
    capture.marker("proof-go.txt").write_text("go")
    capture.wait_all()
    capture.require_markers(["phone-set1-ok.txt", "phone-discarded.txt"])
```

Workers mark runner readiness before app launch, prepare their UI concurrently and wait for `proof-go.txt` before the set tick. Set explicit startup/preparation cutoffs within the overall deadline. The short proof window cannot extend the120-second command budget.

`xcodebuild` does not automatically forward host environment variables into XCTest apps. Forward the unique stage directory through the test-runner configuration and assert it arrived. Never reuse markers from a previous run.

## Failure and cleanup

Each worker must signal failure and cooperate with unsaved-workout discard. Save direct Watch PNGs/hierarchies before the failure marker: XCTest result packaging can continue long after a failed test. After discard, abort both owned process groups rather than waiting for packaging until timeout.

The coordinator observes nonzero exits, uses one monotonic deadline and reserves cleanup time. Its context manager signals owned process groups, including descendants of an exited leader, reaps direct children and closes logs. Registered cleanup commands share the remaining deadline; failures return nonzero. SIGINT/SIGTERM trigger cleanup, SIGKILL cannot. Children deliberately leaving their group are outside this ownership model.

Register shutdown/clipboard cleanup only for resources owned by this run. Keep secrets in memory, not commands, files, screenshots or logs. Uninstalling does not reliably clear keychain state.

For Health selectors and the observed write/read flow, read the screenshot guide's real-sync section. Assert that authorization closed and the actual set screen is visible. A matching “Erledigt” label alone is not proof. Keep individual UI waits at most3seconds and diagnostic work to two small reproductions. Do not call a selector failure a production sync defect.

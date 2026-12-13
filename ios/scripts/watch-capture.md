# Run a bounded Watch capture

Do not use the retained `watch-run.py` or `watch-locales-run.py` for another retry.
Those scripts ignore failed partners, reset long timeouts, and leave child commands alive.
`watch_capture.py` replaces their host-side coordination, not the missing Watch UI tests.
It does not fix or establish a production WatchConnectivity defect.

## Verify the coordinator offline

Run these commands from the repository root:

```sh
PYTHONDONTWRITEBYTECODE=1 python3 -W error::ResourceWarning ios/scripts/watch_capture_test.py -v
mise run check
```

The Python tests execute real subprocesses, including an exited parent with a live child.
They do not access simulators, accounts, or Xcode.
Tests use the system temporary directory by default.
Set `MAKARRA_WATCH_CAPTURE_TEST_TMPDIR` to select an existing temporary directory.

## Prepare one live proof

1. Restore the temporary phone and Watch UI-test sources before another live attempt.
2. Configure those tests to use the unique directory in `MAKARRA_WATCH_CAPTURE_STAGE`.
   `xcodebuild` does not automatically forward host environment variables into XCTest apps.
   Pass the directory through your test-runner configuration and confirm both tests use it.
   Do not reuse a fixed locale directory or accept markers from an earlier run.
3. Build the test bundles as a separate bounded step, only if necessary.
   If the build cannot fit a 120-second command budget, report the blocker.
4. Use only a simulator pair you own. Keep the demo account signed in.
   Do not uninstall apps to reset credentials. Keychain values can survive uninstall.
5. Complete Watch Health authorization in the foreground.
   Assert that the actual authorization sheet is absent and the expected set screen is visible.
   A matching "Erledigt" label alone does not prove that the sheet closed.
6. Limit every UI wait to three seconds. Keep one continuous Watch process for all screens.
   Do not relaunch the Watch app for the final screenshot.
7. Make the phone test discard the unsaved capture workout.
   Require `phone-set1-ok.txt` and `phone-discarded.txt` before declaring success.

The surviving de-DE stage contains `phone-live.txt`, `phone-ready.txt`, `phone-reps.txt`, and `sheet.txt`.
Those files do not prove the Health sheet closed or that the capture workout was discarded.
The exact Health selector and the removed tests remain the blocker.

## Run the pair

After those prerequisites pass, set `WATCH_CAPTURE_WORK`, `WATCH_CAPTURE_ARTIFACTS`,
`WATCH_PHONE_TEST_COMMAND`, and `WATCH_TEST_COMMAND` to the owned paths and prebuilt test commands.
Each command string is parsed into arguments. No shell evaluates the string.
Both tests must use the stage directory described above.

```sh
python3 ios/scripts/watch_capture.py \
  --work "$WATCH_CAPTURE_WORK" \
  --artifacts "$WATCH_CAPTURE_ARTIFACTS" \
  --seconds 120 \
  --phone-command "$WATCH_PHONE_TEST_COMMAND" \
  --watch-command "$WATCH_TEST_COMMAND" \
  --required-marker phone-set1-ok.txt \
  --required-marker phone-discarded.txt \
  --cleanup-command "xcrun simctl pbcopy $WATCH_CAPTURE_PHONE" \
  --cleanup-command "xcrun simctl shutdown $WATCH_CAPTURE_PHONE" \
  --cleanup-command "xcrun simctl shutdown $WATCH_CAPTURE_WATCH"
```

Set `WATCH_CAPTURE_PHONE` and `WATCH_CAPTURE_WATCH` to UUIDs of the owned simulator pair.
The clipboard cleanup receives EOF on stdin and clears the phone clipboard.
Register required setup commands with repeated `--setup-command` arguments.
A failed setup command prevents phone and Watch tests from starting.
Keep credentials in memory or the environment. Never put credentials in commands or logs.

The coordinator prints `CAPTURE_STAGE` before setup and retains logs in that new directory.
It starts the Watch test only after `phone-ready.txt` appears.
Both workers must exit zero and all required markers must exist for `CAPTURE_PASS`.
The coordinator does not export, replace, or upload screenshot assets.
No command here submits a release or changes production data.

## Stop within the proof budget

The single monotonic deadline covers setup and both workers.
Up to five seconds of the 120-second budget are reserved for cleanup.
Every exit path attempts to stop owned process groups, reap direct children, and close logs.
The coordinator signals groups even after their parent exits.
Cleanup commands share the remaining deadline. Cleanup failures produce a nonzero result.
SIGINT and SIGTERM trigger cleanup. SIGKILL cannot run cleanup.
Children that deliberately leave their process group are outside this ownership model.

Limit live work to two small reproductions and 120 seconds total.
If the Health state cannot be asserted, stop before launching another capture.
The next proof is one locale, one foreground Watch launch, one set tick, phone acknowledgement,
and unsaved-workout discard. Do not start a locale loop before that proof passes.

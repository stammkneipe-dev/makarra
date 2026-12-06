# Android: native app implementation

Labels: `area:android`, `priority:high`

Tracking issue. One pull request per box, in this order. Do not start a box before its dependencies are merged. Blocked boxes wait for Henry.

Plan: `docs/android/PLAN.md`. Decisions: ADR-020, ADR-021, ADR-022, ADR-023. Plan pull request: https://github.com/henrysachs/makarra/pull/120.

The GitHub token on the agent that wrote the plan could not create issues (`metadata=read`, HTTP 403). The bodies are the files in this directory. File them with `docs/android/file-issues.sh` from a token that has `issues:write`, then replace the checklist comments in `docs/android/PLAN.md` with the issue URLs.

## Order

| #   | File                      | Phase | Depends on                       | Blocked |
| --- | ------------------------- | ----- | -------------------------------- | ------- |
| 1   | `01-static-analysis.md`   | 1     | —                                | no      |
| 2   | `02-domain-rules.md`      | 1     | 1                                | no      |
| 3   | `03-reducer.md`           | 1     | 2                                | no      |
| 4   | `04-serialization.md`     | 2     | 1–3                              | no      |
| 5   | `05-http-client.md`       | 2     | 4                                | no      |
| 6   | `06-room.md`              | 3     | 4                                | no      |
| 7   | `07-sync.md`              | 3     | 5, 6                             | no      |
| 8   | `08-shell.md`             | 4     | 7                                | no      |
| 9   | `09-auth.md`              | 4     | 5, 8                             | no      |
| 10  | `10-catalog.md`           | 5     | 7, 8                             | no      |
| 11  | `11-live-workout.md`      | 5     | 3, 6, 8, 10                      | no      |
| 12  | `12-rest.md`              | 5     | 11                               | no      |
| 13  | `13-stopwatch.md`         | 5     | 11, 12                           | no      |
| 14  | `14-supersets-warmups.md` | 5     | 2, 11                            | no      |
| 15  | `15-finish.md`            | 5     | 5, 7, 11, 12                     | no      |
| 16  | `16-plans.md`             | 6     | 7, 11, 15                        | no      |
| 17  | `17-programs.md`          | 6     | 5, 16                            | no      |
| 18  | `18-tracking.md`          | 7     | 5, 8                             | no      |
| 19  | `19-bodyweight.md`        | 7     | 5, 8                             | no      |
| 20  | `20-stats.md`             | 7     | 5, 8                             | no      |
| 21  | `21-settings.md`          | 7     | 5, 9                             | no      |
| 22  | `22-health-write.md`      | 8     | 15, 18, 19                       | no      |
| 23  | `23-health-read.md`       | 8     | 18, 19, 22                       | no      |
| 24  | `24-datalayer.md`         | 9     | 3, 11                            | no      |
| 25  | `25-wear-ui.md`           | 9     | 12, 24                           | no      |
| 26  | `26-tile.md`              | 9     | 20, 25                           | no      |
| 27  | `27-widgets.md`           | 10    | 19, 20                           | no      |
| 28  | `28-share.md`             | 10    | 15, 20                           | no      |
| 29  | `29-client-android.md`    | 4     | Henry confirms question 3        | yes     |
| 30  | `30-ci.md`                | 1     | Henry confirms question 4, and 1 | yes     |

29 and 30 are the only blocked units. The app can be built and tested against MockWebServer without them. Production handoff needs 29. GitHub Actions needs 30.

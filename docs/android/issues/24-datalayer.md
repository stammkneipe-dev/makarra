# Android: phone and watch data layer

Labels: `area:android`, `area:wear`, `phase:9`, `priority:high`

## Goal

Sync `WatchContext` and the watch command outbox between phone and watch with the Data Layer. The watch still has no UI in this issue beyond what the module needs to compile. Prefer the phone-side client and a JVM test of the codec.

## Prerequisites

- `03-reducer.md` (`WatchSnapshot`, `WatchCommand`)
- `11-live-workout.md`

Follows ADR-021. No open question. `MessageClient` is a wake-up only.

## Files

- `android/settings.gradle.kts` — `include(":wear")` when the wear module is created here
- `android/wear/build.gradle.kts` — `applicationId` `dev.stammkneipe.makarra`, `minSdk` 34, `targetSdk` 36, `compileSdk` 37, `play-services-wearable` 20.0.1. No OkHttp.
- `android/app/src/main/kotlin/dev/stammkneipe/makarra/wear/PhoneWatchLink.kt`
- `android/wear/src/main/kotlin/dev/stammkneipe/makarra/wear/WatchOutbox.kt`
- Codec tests on the JVM or Robolectric

## Types and signatures

```kotlin
class PhoneWatchLink(
    private val drafts: DraftStore,
    private val reducer: WorkoutReducer,
    private val clock: () -> Instant,
) {
    suspend fun publish(draft: WorkoutDraft?)
    suspend fun apply(commands: List<WatchCommand>)
}

class WatchOutbox {
    fun enqueue(command: WatchCommand)
    fun pending(): List<WatchCommand>
    fun dropApplied(ids: List<String>)
}
```

Data item paths: `/makarra/snapshot`, `/makarra/outbox`.

## Steps

1. `publish` writes a `WatchContext`. Null draft writes `WatchContext.Idle`. A draft writes `Workout` with `WatchFlow.snapshot`. `applied` is the ids this phone has applied, capped at 128.
2. `apply` ignores an id already in the ledger. For each new id, in list order, map `WatchCommand.Action` onto `WorkoutCommand.CompleteSet`, `EditSet`, or `SkipRest`, and call `reduce` with `sentAt` as `at`. Then save the draft and add the id.
3. The watch stores the outbox locally and puts the whole list in `/makarra/outbox` on every change. `dropApplied` removes ids listed in the latest snapshot.
4. After writing a data item, send an empty `MessageClient` message to the peer if a node is connected. Ignore `TARGET_NODE_NOT_CONNECTED`.
5. Both manifests use `applicationId` `dev.stammkneipe.makarra`. Wear sets `com.google.android.wearable.standalone` to false.

## Edge cases

- Duplicate command id: apply once.
- More than 128 applied ids: drop the oldest.
- Snapshot `steps` already capped at 60 by `WatchFlow`. Do not add a second cap that drops the next set.
- Commands that arrive while no draft exists: keep them in the ledger as ignored and do not crash. Do not create a draft from a watch command.

## What not to do

- Do not put a token or OkHttp on the watch.
- Do not use `MessageClient` as the only channel.
- Do not give the wear module a different application id.
- Do not finish the workout from the watch.

## Acceptance criteria

- [ ] A command applied twice changes the draft once
- [ ] Publish of a draft round-trips through JSON to the same `WatchSnapshot`
- [ ] `:wear` dependencies do not include OkHttp
- [ ] `./gradlew :app:testDebugUnitTest :wear:assembleDebug` is green

## Verification

```bash
cd android && ./gradlew :app:testDebugUnitTest :wear:assembleDebug --stacktrace
```

Expected: `BUILD SUCCESSFUL`.

## References

`docs/android/PLAN.md` section 8. ADR-021. `ios/Shared/WatchProtocol.swift`, `ios/Makarra/Services/PhoneWatchLink.swift`. [Data Layer](https://developer.android.com/training/wearables/data/overview). PR https://github.com/henrysachs/makarra/pull/120.

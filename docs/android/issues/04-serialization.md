# Android: serialize the domain model and lock it to openapi.json

Labels: `area:android`, `phase:2`, `priority:high`

## Goal

Add kotlinx.serialization to the model types and a test that fails when `openapi.json` drops a path or a required field the app decodes.

## Prerequisites

- Phase 1 issues `01`–`03`

Follows ADR-020. No open question. Handwritten models, not a generator.

## Files

- `android/settings.gradle.kts` — `include(":core:network")`
- `android/core/network/build.gradle.kts` — JVM, serialization plugin, no Android
- `android/core/model/build.gradle.kts` — add `kotlinx-serialization-json` 1.9.0
- Existing model files — `@Serializable` and `@SerialName` only. Do not rename properties.
- `android/core/network/src/test/kotlin/dev/stammkneipe/makarra/network/OpenApiLockTest.kt`
- `android/core/network/src/test/kotlin/dev/stammkneipe/makarra/network/UnknownEnumTest.kt`

## Types and signatures

Serial names are the JSON names in `src/types.ts` and `openapi.json`. Examples:

```kotlin
@Serializable
data class SetEntry(
    val id: String,
    @SerialName("set_number") val setNumber: Int,
    val reps: Int,
    @SerialName("weight_kg") val weightKg: Double,
    @SerialName("duration_s") val durationS: Int?,
    @SerialName("distance_m") val distanceM: Int?,
    val level: Int?,
    val warmup: Boolean,
)
```

`Session` is a sealed interface. Discriminator JSON key is `type` with values `strength`, `bike`, `swim`. `Progression.kind`, `ProgressionRule.kind`, `Entitlement.tier`, and `CodeRedemption.kind` are the other discriminators. Use `@JsonClassDiscriminator` or a custom serializer. Do not change the Kotlin type names.

## Steps

1. Annotate every API data class. Timestamps stay `String`. `CalendarDate` serializes as the ISO string.
2. Unknown enum in a list: drop that element. Unknown `equipment` becomes null. A missing `measure` means `Reps`. One bad row must not fail the document.
3. `OpenApiLockTest` reads `../../openapi.json` from the module (repo root `openapi.json`). It asserts these paths exist: `/api/profile`, `/api/exercises`, `/api/sessions`, `/api/plans`, `/api/templates`, `/api/programs`, `/api/program-runs`, `/api/bodyweight`, `/api/bodyweight/trend`, `/api/stats/weeks`, `/api/stats/progression`, `/api/stats/muscles`, `/api/tokens`, `/api/export`, `/api/account`, `/api/entitlement`, `/api/codes/redeem`, `/auth/app/exchange`. It asserts required properties of `Session` variants, `Exercise`, `Plan`, `Template`, `Program`, `ProgramRun`, `Profile`, `Bodyweight`, and `ErrorBody` still exist.
4. `UnknownEnumTest` decodes two exercises, the second with `"kind": "future"`, and expects a one-element list.

## Edge cases

- `client_request_id` is not in the required list of `StrengthSession` in OpenAPI. Decode it as null when absent.
- `Entitlement` with only `{"tier":"none"}` is `Entitlement.None`. A paid tier without `proof` fails that object, not the process.

## What not to do

- Do not add an OpenAPI generator.
- Do not put OkHttp in this change. That is issue 05.
- Do not fail a whole exercise list because one kind is unknown.

## Acceptance criteria

- [ ] Round-trip a strength session, a bike session, a swim session, a plan, and an entitlement of tier none
- [ ] The unknown-kind test passes
- [ ] Deleting a required property name from a fixture copied out of `openapi.json` fails `OpenApiLockTest` (cover this by asserting the live file, not by editing `openapi.json`)

## Verification

```bash
cd android && ./gradlew :core:network:check :core:model:check --stacktrace
```

Expected: `BUILD SUCCESSFUL`.

## References

`docs/android/PLAN.md` section 6. ADR-020. `openapi.json`. PR https://github.com/henrysachs/makarra/pull/120.

# Android: HTTP client for /api

Labels: `area:android`, `phase:2`, `priority:high`

## Goal

Implement `MakarraApi` with OkHttp. Map errors. Honor idempotent replay.

## Prerequisites

- `04-serialization.md`

Follows ADR-020 and ADR-023. The client calls the handoff URL even though production does not accept `client=android` yet. Tests use MockWebServer.

## Files

- `android/core/network/src/main/kotlin/dev/stammkneipe/makarra/network/OkHttpMakarraApi.kt`
- `android/core/network/src/test/kotlin/dev/stammkneipe/makarra/network/OkHttpMakarraApiTest.kt`

Constructor:

```kotlin
class OkHttpMakarraApi(
    private val baseUrl: String,
    private val token: suspend () -> String?,
    private val locale: suspend () -> String,
    private val client: OkHttpClient = OkHttpClient(),
) : MakarraApi
```

## Types and signatures

Implement every method on `MakarraApi` in `Ports.kt`. Do not add methods. `exchangeHandoff` posts `/auth/app/exchange` with `{"code","device_name"}` and no Authorization header.

## Steps

1. Prefix paths with `baseUrl`. No trailing slash on the base.
2. Send `Authorization: Bearer` from `token` on every `/api` call. If `token` returns null, throw `ApiFailure.Unauthorized(null)` without a request.
3. Send `Accept-Language` from `locale`. On `exercises`, `exercise`, `programs`, and `program`, also set query `locale` to that code.
4. Non-2xx: decode `ErrorBody` when the body is JSON. `401` → `Unauthorized`. `409` → `Conflict`. `403` with code `forbidden` → `Forbidden`. `404` → `NotFound`. `400` → `Validation`. `503` → `Unavailable` and parse `Retry-After` seconds when it is an integer. Anything else → `Http`.
5. Transport failures → `Network`.
6. `200` or `201` with header `X-Idempotent-Replay: true` sets `Idempotent.replayed` on create methods. Absent header means `replayed = false`.
7. `createStrength` posts `{"type":"strength",...}`. Bike and swim set their `type`. Do not send exercise rows for bike or swim.

## Edge cases

- A 200 replay must not be treated as a new id. Return the decoded body and `replayed = true`.
- `deleteAccount` sends `{"email":"<email>"}`.
- `updatePlanStatus` patches `status` and, when non-null, `session_id`.
- `currentProgramRun` returns null on 204 or on a JSON null. If the server returns 404, return null. Do not throw `NotFound` for "no active run".

## What not to do

- Do not store the token in this module.
- Do not retry inside the client. The outbox retries.
- Do not log the bearer or the handoff code.
- Do not add Retrofit or Ktor.

## Acceptance criteria

- [ ] MockWebServer tests cover 200, replay header, 401, 409 with `details.id`, 503 with `Retry-After`, and a connection failure
- [ ] `exchangeHandoff` request has no Authorization header
- [ ] `./gradlew :core:network:check` is green

## Verification

```bash
cd android && ./gradlew :core:network:check --stacktrace
```

Expected: `BUILD SUCCESSFUL`.

## References

`docs/android/PLAN.md` sections 6 and 10. ADR-020, ADR-023. `src/routes/app-login.ts`. PR https://github.com/henrysachs/makarra/pull/120.

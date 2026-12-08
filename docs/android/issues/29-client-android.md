# Android: add client=android to the login handoff

Labels: `area:android`, `phase:4`, `priority:high`

Blocked on Henry's open question 3 in `docs/android/PLAN.md`. Do not start until he confirms the recommendation: add `android` and keep the redirect `makarra://auth/finish`.

## Goal

Let the Android app use the same one-time code exchange as iOS.

## Prerequisites

- Henry confirms question 3
- The Android client in `09-auth.md` can land before this. Production handoff cannot.

Follows ADR-023. This is the one backend change in the Android plan.

## Files

- `src/schemas.ts` — `loginClientSchema`
- `src/routes/login-finish.ts` — treat `android` like `ios`
- `src/openapi-parts` and regenerate `openapi.json` with the repo's OpenAPI script
- `migrations/00xx_android_client.sql` — new migration. Do not edit `migrations/0006_app_login.sql`
- `test/app-login.spec.ts` — the test that expects 404 for `client=android` must expect the handoff instead

## Types and signatures

No Kotlin. The query enum becomes `"web" | "ios" | "android"`.

`login-finish.ts` today:

```ts
if (client === "ios") {
  headers.set("location", await appHandoffRedirect(db, userId, nowIso));
}
```

Change the condition so `android` uses `appHandoffRedirect` too. Do not change `APP_FINISH_URL`.

## Steps

1. Add `android` to the Zod enum and the OpenAPI enum.
2. SQLite cannot alter the CHECK on `login_transactions.client`. Add a new migration that rebuilds the table so the check is `client IN ('web', 'ios', 'android')`. Follow the style of later migrations that rebuild tables. Do not edit `0006`.
3. Update the test that currently asserts `GET /auth/oidc/test/start?client=android` is 404.
4. Add a test that a finished `android` login redirects to `makarra://auth/finish?code=` and `POST /auth/app/exchange` with `device_name` returns an `ft_` token. The default name when `device_name` is omitted stays `iPhone` so old iOS builds are unchanged.
5. Run `mise run check`.

## Edge cases

- `client=android` with an unknown provider is still 404.
- A code is still single-use and expires in 60 seconds. Do not change `HANDOFF_TTL_MS`.
- Existing `ios` tests still pass.

## What not to do

- Do not accept Hydra access tokens on `/api`.
- Do not add a new redirect URL.
- Do not edit migration `0006`.
- Do not deploy.

## Acceptance criteria

- [ ] `client=android` completes the handoff in the test
- [ ] `client=ios` still redirects to the same URL
- [ ] `mise run check` is green
- [ ] OpenAPI enum lists `android`

## Verification

```bash
mise run check
```

Expected: the gate exits 0. The app-login test for `client=android` passes.

## References

`docs/android/PLAN.md` sections 10, 16, and 19. ADR-023. ADR-004. `src/routes/app-login.ts`, `src/schemas.ts`, `test/app-login.spec.ts`. PR https://github.com/henrysachs/makarra/pull/120.

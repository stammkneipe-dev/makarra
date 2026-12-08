# Android: login, token store, and 401

Labels: `area:android`, `phase:4`, `priority:high`

## Goal

Store the API token in a Keystore-backed file, accept paste, and open the handoff in a Custom Tab. A 401 signs out.

## Prerequisites

- `08-shell.md`
- `05-http-client.md`

Follows ADR-023. Assumes the recommended option: opaque `ft_` via the worker handoff, not a Hydra access token. Production handoff waits on issue 29. This issue is not blocked. Tests use MockWebServer and paste.

## Files

- `android/core/data/src/main/kotlin/dev/stammkneipe/makarra/data/KeystoreTokenStore.kt`
- `android/app/src/main/kotlin/dev/stammkneipe/makarra/ui/login/LoginScreen.kt`
- `android/app/src/main/kotlin/dev/stammkneipe/makarra/auth/Handoff.kt`
- `android/app/src/main/AndroidManifest.xml` — scheme `makarra`, host `auth`, path `/finish`
- Tests for the token shape and for 401

## Types and signatures

```kotlin
class KeystoreTokenStore(context: Context) : TokenStore

object TokenShape {
    fun accept(raw: String): String?
}

object Handoff {
    fun startUrl(baseUrl: String): String
    fun codeFrom(uri: Uri): String?
}
```

`accept` returns the trimmed token when it is `ft_` plus 43 base64url characters, or `stk_v1_` with total length 16 to 256. Otherwise null.

`startUrl` is `{base}/auth/oidc/ory/start?client=android`.

`codeFrom` returns the `code` query when scheme is `makarra`, host is `auth`, and path is `/finish`. Otherwise null.

## Steps

1. AES-GCM key in `AndroidKeyStore`, alias `makarra.token`. DataStore file holds the ciphertext. `load` returns null when there is no file. Do not use `EncryptedSharedPreferences`.
2. Login screen: primary button opens a Custom Tab (`androidx.browser`) to `startUrl`. A collapsed section "Mit API-Token anmelden" pastes a token. Reject shapes that `accept` refuses, with the German string "Token ungültig".
3. On callback, call `api.exchangeHandoff(code, deviceName)` then `GET` profile through `api.profile()`. Save the token only after profile returns. `deviceName` is `Build.MODEL`, truncated to 80 characters. It is never empty.
4. Any `ApiFailure.Unauthorized` clears the token, the draft, the mirror, and the outbox, then shows login. Do not revoke the token on the server.
5. Cold start with a stored token calls `profile`. Network failure stays signed in and shows the mirror. 401 signs out.

## Edge cases

- A second callback with the same code gets 401 from the server. Show "Code ungültig oder abgelaufen" and stay on login. Do not save.
- Paste of `ft_` with the wrong length does not call the network.
- The activity is recreated during the Custom Tab. The token save is idempotent.

## What not to do

- Do not add AppAuth, Credential Manager, or a Hydra token endpoint call.
- Do not log the token or the code.
- Do not put the token in Room or in logcat.
- Do not change the worker in this issue.

## Acceptance criteria

- [ ] Shape tests for `ft_`, `stk_v1_`, and a rejected string
- [ ] MockWebServer: exchange then profile saves; 401 clears
- [ ] Manifest has the `makarra` intent filter
- [ ] `./gradlew :app:testDebugUnitTest :core:data:testDebugUnitTest` is green

## Verification

```bash
cd android && ./gradlew :app:testDebugUnitTest :core:data:testDebugUnitTest --stacktrace
```

Expected: `BUILD SUCCESSFUL`.

## References

`docs/android/PLAN.md` section 10. ADR-023. `ios/Makarra/App/AppLogin.swift`, `ios/Makarra/Models/APIToken.swift`. PR https://github.com/henrysachs/makarra/pull/120.

# Android: settings, export, account deletion, and codes

Labels: `area:android`, `phase:7`, `priority:high`

## Goal

Profile edit, token list and revoke, JSON export, account deletion, code redeem, tier display, and the Sunday reminder.

## Prerequisites

- `09-auth.md`
- `05-http-client.md`

Follows ADR-020 and ADR-023. Gold pack download is out (open question 6, recommendation: do not build it). This issue shows the tier and redeems codes. It does not download fonts.

## Files

- `android/app/src/main/kotlin/dev/stammkneipe/makarra/ui/settings/SettingsScreen.kt`
- `ReminderScheduler.kt`
- Strings in de, en, es

## Types and signatures

```kotlin
class SettingsViewModel(
    private val api: MakarraApi,
    private val tokens: TokenStore,
    private val onSignedOut: suspend () -> Unit,
) : ViewModel() {
    suspend fun saveProfile(patch: ProfilePatch)
    suspend fun revoke(id: String)
    suspend fun export(): String
    suspend fun deleteAccount(email: String)
    suspend fun redeem(code: String): CodeRedemption
}

class ReminderScheduler(private val context: Context) {
    fun scheduleSunday(enabled: Boolean)
}
```

## Steps

1. Profile fields: display name, height cm, weekly strength target 1…14. PATCH only the changed fields.
2. Token list from `api.tokens()`. Swipe revoke calls `revokeToken`. Creating a token opens `https://makarra.stammkneipe.dev/dashboard` in a Custom Tab. Do not mint a token in the app.
3. Export calls `exportJson()` and shares the string with `Intent.ACTION_SEND`. Do not upload it.
4. Delete asks the user to type the account email. Then `deleteAccount`. On success, `onSignedOut` clears token, draft, mirror, and outbox.
5. Redeem calls `redeemCode`. `CodeRedemption.Program` refreshes programs. `Link` opens the URL only when it is `https`.
6. Show `Entitlement.tier`. Do not call `GET /api/entitlement/assets/gold`.
7. Reminder: a switch, default off. When on, schedule a local notification for the next Sunday 18:00 `Europe/Berlin`. The notification text says the strength target is still open. Cancel when the switch is off. Do not contact the server to decide the text. If you cannot know the target offline, use the last `Profile.weeklyStrengthTarget` in the mirror and the last `WeeksResponse` if present. If the mirror has no week, still notify. The copy is the German string "Kraftziel diese Woche prüfen" and the en/es equivalents.

## Edge cases

- Delete with the wrong email: the server returns validation. Show `error.message`. Do not sign out.
- Revoking the token this device is using: the next call 401s and signs out. That is correct.
- `stk` and `ft` rows both appear. Show `kind` as a caption.

## What not to do

- Do not add a language picker or alternate icons.
- Do not download the Gold pack.
- Do not put the export on a server you control.
- Do not schedule the reminder with exact alarms. Use `WorkManager` only if `AlarmManager` inexact cannot hit Sunday. Prefer `AlarmManager.setAndAllowWhileIdle` inexact, or a single scheduled notification. Do not add the WorkManager dependency if inexact alarms work. The catalog does not include WorkManager. Keep it that way.

## Acceptance criteria

- [ ] Delete sends the typed email and signs out only on success
- [ ] Redeem of a non-https link does not open a browser
- [ ] Target stepper refuses 0 and 15
- [ ] No reference to `/api/entitlement/assets/gold`

## Verification

```bash
cd android && ./gradlew :app:testDebugUnitTest --stacktrace
```

Expected: `BUILD SUCCESSFUL`.

## References

`docs/android/PLAN.md` sections 2, 10, and 16 question 6. `ios/Makarra/Features/Einstellungen/SettingsView.swift`. ADR-018, ADR-020, ADR-023. PR https://github.com/henrysachs/makarra/pull/120.

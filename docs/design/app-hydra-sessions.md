# App-Sessions über Hydra-JWT-Access-Tokens

Status: Entwurf nach Review von PR #265. Bezug [#176](https://github.com/stammkneipe-dev/makarra/issues/176), Eltern [#81](https://github.com/stammkneipe-dev/makarra/issues/81). Kein Code, keine Prod-Änderung. Ergebnis ist die Vorlage für einen ADR.

## Kontext

iOS und Android melden sich heute über einen Worker-Handoff an und bekommen danach einen langlebigen opaken Token. Ziel ist eine App-Session aus kurzlebigen Hydra-JWT-Access-Tokens plus Refresh-Token, damit die Apps Standard-OAuth2 sprechen und der Worker Access-Tokens lokal prüfen kann, ohne Talos oder D1 pro Request zu fragen.

Im Scope: Apps (iOS, Android), ein Worker-JWT-Pfad für `/api/*`, Koexistenz mit den heutigen Tokens.

Nicht im Scope: `stk_` für Coach-Agent, MCP und API-Keys bleibt ([#176](https://github.com/stammkneipe-dev/makarra/issues/176)); Web-Login und Session-Cookie bleiben; Android-Plan [#120](https://github.com/stammkneipe-dev/makarra/issues/120); `/mcp` (siehe unten).

## Ist-Zustand

| Teil             | Heute                                                                                                                                                                                                          | Evidenz                                                                                                      |
| ---------------- | -------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- | ------------------------------------------------------------------------------------------------------------ |
| App-Login        | App öffnet `/auth/oidc/ory/start?client=ios\|android`, Callback leitet auf `makarra://auth/finish?code=…`, App tauscht den Code bei `POST /auth/app/exchange`                                                  | `src/routes/login-finish.ts:36`, `src/routes/app-login.ts:30`, `src/routes/app-login.ts:90`                  |
| App-Credential   | iOS bekommt ein `ft_`-Token in D1, Android einen `stk_v1_`-Schlüssel aus Talos                                                                                                                                 | `src/routes/app-login.ts:50`, `src/routes/app-login.ts:69`, `docs/decisions/ADR-023-android-auth.md`         |
| Bearer-Prüfung   | Nur `ft_` (D1) und `stk_` (Talos über das Identity-Gate), keine JWT- oder JWKS-Prüfung im Bearer-Pfad                                                                                                          | `src/bearer.ts:77`, `src/bearer.ts:91`                                                                       |
| `stk_`-Cache     | D1, 10 Minuten frisch, 24 Stunden Fallback bei Gate-Ausfall                                                                                                                                                    | `src/bearer.ts:18`                                                                                           |
| OIDC im Worker   | Authorization Code + PKCE gegen Hydra; das ID-Token wird über `openid-client`-Discovery und die echte Hydra-JWKS geprüft                                                                                       | `src/oidc.ts:187`, `src/oidc.ts:252`                                                                         |
| Identität        | Login ist `(issuer, subject)` → Makarra-User; Kontoanlage nur im Login-Pfad                                                                                                                                    | `src/identity.ts:87`, `src/db/users.ts:139`                                                                  |
| `sub` bei Hydra  | Hydra setzt die Kratos-Identity-ID in `sub`, also denselben Wert wie `auth_identities.subject`                                                                                                                 | `src/db/ory-identity.ts:6`                                                                                   |
| Hydra            | Issuer `https://auth.stammkneipe.dev`; JWT-Access-Tokens sind **schon global an** (`access_token: jwt`), TTL Access 1h / Refresh 720h, PKCE global erzwungen, Scope-Modus `exact`, Subject-Identifier `public` | `wrangler.jsonc` (`OIDC_ORY_ISSUER`), `identity/config/hydra/hydra.yaml:47`, `:48`, `:51`, `:58`, `:65`      |
| iOS-Speicher     | Ein Keychain-Item, generisches Passwort, `AfterFirstUnlockThisDeviceOnly`, nicht synchronisiert, keine Access-Group                                                                                            | `ios/Makarra/Services/TokenStore.swift:22`, `ios/Shared/AppIdentifiers.swift:9`                              |
| iOS-Tokenzugriff | `TokenSource` ist synchron; `APIClient.makeRequest` liest den Token synchron                                                                                                                                   | `ios/Makarra/Services/TokenStore.swift:4`, `ios/Makarra/Services/APIClient.swift:149`                        |
| iOS-Fehler       | Jeder `401` löscht den Token und meldet ab                                                                                                                                                                     | `ios/Makarra/App/LoginState.swift:165`                                                                       |
| Android-Speicher | Ein AES-GCM-File, Key im Android Keystore                                                                                                                                                                      | `android/core/data/src/main/kotlin/dev/stammkneipe/makarra/data/KeystoreTokenStore.kt:33`                    |
| Android-Session  | Ein Token; `401` meldet ab und löscht lokale Daten; Offline behält den Token                                                                                                                                   | `android/app/src/main/kotlin/dev/stammkneipe/makarra/auth/Session.kt:59`, `Session.kt:100`, `Session.kt:161` |
| Keto             | Nur für Freigaben zwischen Nutzern, nie für den eigenen Bearer                                                                                                                                                 | `src/keto.ts:6`                                                                                              |
| Widgets/Watch    | Sehen den Token nie; die Watch spiegelt über das Telefon                                                                                                                                                       | `ios/Shared/AppIdentifiers.swift:9`, `ios/Makarra/Services/PhoneWatchLink.swift`                             |

Hydra gibt Access-Tokens als JWT aus; was fehlt, sind öffentliche App-Clients, Audience-Allowlists und Scope-Einträge. Das ist keine globale Umschaltung mehr.

## Zielbild

### Flow: Authorization Code + PKCE

1. Die App baut die Authorize-URL: `https://auth.stammkneipe.dev/oauth2/auth` mit
   `client_id=makarra-ios|makarra-android`, `redirect_uri=makarra://auth/oauth`,
   `response_type=code`, `scope=openid offline_access makarra.api`,
   `audience=makarra-api`, `code_challenge_method=S256`, `code_challenge`, `state`.
   Kein `nonce` nötig: Es gibt kein ID-Token, das die App prüft.
2. Die App öffnet die URL in `ASWebAuthenticationSession` (iOS, `ios/Makarra/App/AppLogin.swift:58`) bzw. im Custom Tab (Android, `android/app/src/main/kotlin/dev/stammkneipe/makarra/auth/Handoff.kt:9`). Kratos-Login läuft in Ory Elements, der Hydra-Consent in der eigenen Next.js-UI (`identity/ui`).
3. Hydra leitet mit `code` und `state` auf das eigene URL-Schema zurück. `state` wird gegen den gespeicherten Wert geprüft.
4. Die App tauscht den Code bei `POST /oauth2/token`:
   `grant_type=authorization_code`, `code`, `code_verifier`, `client_id`, `redirect_uri=makarra://auth/oauth`.
   `redirect_uri` ist Pflicht, weil Schritt 1 eine gesendet hat (Fosite `flow_authorize_code_token.go:79-81`, sonst `invalid_grant`). Kein Secret.
5. Jeder API-Aufruf geht mit `Authorization: Bearer <access>` an `/api/*`.
6. Erneuern: `grant_type=refresh_token`, `refresh_token`, `client_id` (sonst nichts).
7. Abmelden: Refresh-Token bei `/oauth2/revoke` widerrufen (best effort), dann lokal löschen.

Die Apps sind öffentliche Clients ohne Secret. Der Worker ist für Apps nicht mehr Teil des Tokenaustauschs.

### Redirect-URI

`makarra://auth/oauth`, damit der heutige Handoff-Pfad `makarra://auth/finish` unverändert weiterläuft. Das Schema-Risiko ist dasselbe wie in `docs/decisions/ADR-004-app-login.md`: Ein fremder Prozess kann den Code abfangen, aber ohne `code_verifier` nicht einlösen. Universal Links bzw. App Links bleiben eine spätere Verbesserung; Android App Links bräuchten `assetlinks.json` vom Worker.

### Consent

Die neuen Clients bekommen wie `makarra-web` `skip_consent: true` und `metadata.first_party: true` (`identity/deploy/clients/makarra-web.json:10`). Die Consent-Seite akzeptiert First-Party- oder `skip`-Requests sofort (`identity/ui/app/consent/page.tsx:27`). Zusätzlich bekommt `makarra.api` einen Eintrag in `scopeText` (`identity/ui/lib/consent.ts:69`), damit ein trotzdem angezeigter Consent keine rohe Scope-Zeichenkette zeigt.

Wichtig: Die Consent-UI übernimmt die angeforderte Audience unverändert (`identity/ui/lib/consent.ts:47`). Ohne `audience`-Parameter im Authorize-Request ist die Audience leer, und der Verifier würde jeden Token ablehnen.

### Lebensdauer, Rotation, Erneuerung

Hydra läuft global mit Access 1h und Refresh 720h (30 Tage, gleitend) (`identity/config/hydra/hydra.yaml:65`). Die Apps bekommen ihre Lifespans per Client explizit gesetzt (`authorization_code_grant_access_token_lifespan`, Refresh-Lifespan in Hydra v26.2.0), damit eine spätere globale Änderung sie nicht still verschiebt. `makarra-web` und `stammkneipe-billing` bleiben bei der globalen 1h.

| Wert          | Entscheidung                                      | Begründung                                                                                |
| ------------- | ------------------------------------------------- | ----------------------------------------------------------------------------------------- |
| Access-Token  | 1 Stunde, global und per Client explizit          | Entspricht der heutigen Hydra-Global-TTL; Offline-Training bleibt über die Outbox nutzbar |
| Refresh-Token | 720h gleitend, per Client explizit                | Jede Nutzung setzt `now + lifespan` (Fosite `flow_refresh.go:115-117`)                    |
| Rotation      | bei jeder Nutzung, strikt einfach (Hydra-Default) | Grace Period ist `0s`; Reuse widerruft die Token-Familie                                  |
| Leeway Server | 60 Sekunden                                       | `exp`, `nbf`, `iat`                                                                       |

Die Rotation braucht keine neue Konfiguration. Zwei Regeln für die Apps: das neue Refresh-Token speichern, **bevor** der neue Access-Token benutzt wird; und bei mobilen Rennen nicht sofort die Grace Period hochdrehen, denn während sie aktiv ist, ist Reuse Detection ausgesetzt (Ory warnt davor; maximal 5 Minuten ohne Reuse-Zählung). Besser Single-Flight und ein Test gegen strikte Wiederverwendung.

Erneuerung passiert bei App-Start/Vordergrund, vor einem Request mit Restlaufzeit unter 60 Sekunden und genau einmal nach `401`. Gespeichert wird `expiresAt` aus der Token-Antwort; die Geräteuhr entscheidet nur über proaktives Erneuern, der `401` ist die Wahrheit.

Offline: Ein Refresh braucht Netz. Die App öffnet weiter im Offline-Zustand (`ios/Makarra/App/LoginState.swift:88`, `Session.kt:116`). Training funktioniert offline über die Outbox unabhängig vom Token weiter (`android/core/data/src/main/kotlin/dev/stammkneipe/makarra/data/OutboxFlusher.kt`); auf iOS gibt es keinen API-Outbox. Nach Ablauf der 1h wird beim nächsten Resume oder Flush erneuert (`MakarraApp.kt:137-140`, `session.reconnect()`) und die Outbox danach geflusht. Was ein `401` oder ein gescheiterter Refresh auslöst, regelt der nächste Abschnitt.

### Sitzungsende ohne Datenverlust

Garantie: **Kein `401`, kein Refresh-Ergebnis und kein Upgrade löscht lokale Daten.** Drafts, Mirror und Outbox (Android) sowie die Draft-Datei (iOS) überleben jedes Sitzungsende, das der Nutzer nicht selbst ausgelöst hat. Heute ist das anders: Android löscht beim einzigen Sign-out Token, Drafts, Mirror und Outbox (`Session.kt:59-68`, `AppGraph.kt:114-118`), und `OutboxFlusher` ruft bei `Unauthorized` diesen Sign-out (`OutboxFlusher.kt:84-86`, `AppGraph.kt:134`).

Lokale Daten werden nur in drei Fällen gelöscht:

1. Der Nutzer tippt „Abmelden" (`SettingsView.swift:93`, Android-Einstellungen).
2. Der Nutzer löscht sein Konto auf diesem Gerät (`LoginState.deleteAccount`, `LoginState.swift:77`).
3. Ein Re-Login landet in einem **anderen** Makarra-Konto als dem gespeicherten.

Neuer Zustand auf beiden Plattformen, additiv, nichts umbenannt:

- **Android:** `SessionState.ReauthRequired` neben `Offline` (`Session.kt:19-37`).
- **iOS:** `LoginState.State.reauthRequired` neben `.offline` (`LoginState.swift:9-18`).

`reauthRequired` heißt: die gespeicherte Anmeldung trägt nicht mehr, die App öffnet trotzdem wie im Offline-Zustand, ein Draft bleibt erreichbar, und ein Banner bietet „Erneut anmelden" an (derselbe Authorize-Flow wie oben, mit SSO meist ein Tipp). Android-Schreibvorgänge landen weiter in der Outbox; deren Zeilen warten (`RowOutcome.Hold`, siehe [Android-Fehlerpfade](#android-fehlerpfade)). iOS hat keine API-Outbox; ein Aufruf scheitert sichtbar, die Draft-Datei bleibt (`TrainingModel.signedOut`, `TrainingModel.swift:590`).

Übergänge nach `reauthRequired`:

| Auslöser                                                                                         | Beispiele                                                                           |
| ------------------------------------------------------------------------------------------------ | ----------------------------------------------------------------------------------- |
| Token-Endpoint antwortet beim Refresh `invalid_grant` oder `invalid_client`                      | Refresh 720h ungenutzt, Familie widerrufen, Consent widerrufen, Client neu angelegt |
| `401` auf einen Access-Token, für den kein Refresh-Token existiert                               | Legacy-`ft_`/`stk_` widerrufen oder Konto anderswo gelöscht                         |
| `401` mit Konto-`details.reason` (`account_disabled`, `app_sessions_revoked`) nach einem Refresh | Sperre, „Alle App-Anmeldungen abmelden"                                             |

Der `code` bleibt `unauthorized`; die Unterscheidung steht wie bei `identity_unavailable` in `details.reason` (`src/http.ts:15-22`), damit installierte Builds keinen neuen Code kennen müssen.

Kein Übergang, sondern Wiederholen (`Retry`/`.transport`): Netzfehler, `5xx`, `503 unavailable`, Token-Endpoint nicht erreichbar, und ein `401` direkt nach einem erfolgreichen Refresh ohne Konto-`reason`. Ein Hydra-`200` belegt, dass die Familie lebt; ein `401` darauf ist ein Server- oder Konfigurationsfehler und wird geloggt, nicht als Sitzungsende behandelt.

**Konto-Bindung.** `GET /api/profile` bekommt das additive Feld `account_id` (Makarra-`users.id`, `src/types.ts:93`; alte Apps ignorieren es). Das Session-JSON speichert es nach jedem erfolgreichen Profilabruf. Nach dem Re-Login vergleicht die App die neue `account_id` mit der gespeicherten:

- gleich → `signedIn`, die Outbox läuft weiter;
- verschieden → lokale Daten löschen (Fall 3), dann `signedIn`;
- keine gespeichert (Gerät seit dem Update nie online) → Daten bleiben und gehören dem angemeldeten Konto. Das ist der einzige Restfall.

Verglichen wird die `account_id`, nie `sub`: Nach Löschung und Neuanlage bleibt `sub` gleich, das Konto ist ein anderes. Die `account_id` liegt zusätzlich bei den lokalen Daten (Android: eine Metadaten-Zeile in der Room-Datenbank; iOS: neben der Draft-Datei), damit die Bindung den Verlust des Token-Speichers übersteht.

**Gespeicherte Form** als Union, damit „abgelaufen" kein halbleeres Objekt ist:

```text
StoredSession =
  | Active   { v, access, refresh, accessExpiresAt, issuer, clientId, accountId? }
  | Expired  { v, issuer, clientId, accountId? }   // reauthRequired, keine Tokens
  | Legacy   { token }                              // ft_/stk_, bis Q10
```

Der Übergang nach `Expired` schreibt das JSON neu, ohne Tokens. Ein Lesefehler beim Restore führt nach `SignedOut(LoginError.Storage)` ohne `signOutAll()`; die Datenbank bleibt.

### Speicherung

- **iOS:** Ein Keychain-Item mit versioniertem JSON (`StoredSession`, siehe [Sitzungsende ohne Datenverlust](#sitzungsende-ohne-datenverlust)) statt eines nackten Strings. Gleiche Attribute wie heute (`ios/Makarra/Services/TokenStore.swift:55`), keine Access-Group, kein Widget-/Watch-Zugriff.
  `TokenSource` bleibt synchron für das Lesen des Access-Tokens. Der Review-Einwand stimmt: „Refresher davor, Schnittstelle bleibt" funktioniert nicht, weil ein Refresh ein Netzwerkaufruf ist. Stattdessen besitzt `APIClient.send` den Refresh-Retry: bei `401` einmal über einen `SessionRefresher`-Actor erneuern, Request neu bauen, einmal wiederholen, dann erst `401` weiterreichen. Zusätzlich proaktiver Refresh im Vordergrund.
  `LoginState.restore()` (`LoginState.swift:91`) und `APIToken` (`ios/Makarra/Models/APIToken.swift:9`) dürfen das Session-JSON nicht mehr als „kein Token" verwerfen: erst Session-JSON parsen, dann Legacy-`ft_`/`stk_` prüfen, Shape-Checks nur für eingefügte Tokens.
- **Android:** `KeystoreTokenStore` speichert dasselbe versionierte JSON im bestehenden AES-GCM-File (`KeystoreTokenStore.kt:44`), Key-Alias bleibt. `Session.restore()` (`Session.kt:102`) muss zuerst Session-JSON lesen und nur bei Legacy-Werten `TokenShape.accept` anwenden. Heute löscht ein unbekannter Wert über `signOutAll()` auch Drafts, Mirror und Outbox (`Session.kt:59`); ein Upgrade darf so keine lokalen Daten verlieren. `TokenShape` prüft weiterhin nur eingefügte `ft_`/`stk_`-Werte (`android/app/src/main/kotlin/dev/stammkneipe/makarra/auth/TokenShape.kt:10`).
- Der OkHttp-Token-Lambda liest pro Request (`android/core/network/src/main/kotlin/dev/stammkneipe/makarra/network/OkHttpMakarraApi.kt:361`, DI in `AppGraph.kt:102`), sieht aber nie einen Status. Der Refresh-Retry gehört deshalb in `OkHttpMakarraApi.call` (siehe [Android-Fehlerpfade](#android-fehlerpfade)).
- Kein Store löscht auf einen `401` hin; ein endgültiges Sitzungsende schreibt `Expired` (siehe [Sitzungsende ohne Datenverlust](#sitzungsende-ohne-datenverlust)). Nur „Abmelden", Kontolöschung und ein Kontowechsel leeren Store und lokale Daten. Tokens werden nie geloggt; der Worker loggt nur Pfade (`src/identity-gate.ts:33`).

### Android-Fehlerpfade

Heute endet jeder Auth-Fehler im Wipe-Sign-out: ein `null`-Token wirft `ApiFailure.Unauthorized(null)` ohne Request (`OkHttpMakarraApi.kt:361`), `Session.restore` ruft bei `Refused` und bei fehlendem Wert `signOutAll()` (`Session.kt:100-118`), `outcomeOf` macht aus `Unauthorized` `RowOutcome.SignOut` (`RowOutcome.kt:52`), und rund 20 ViewModel-Aufrufe melden über `signedIn` ab (`ui/planning/PlanningCalls.kt:136-144`, Callbacks in `AppGraph.kt:131`, `:134`, `:144`, `:184`, `:199`). Eine Hydra-Fehlerantwort ist kein `ErrorBody`, `failure()` machte daraus `Http(400)` und damit `Park` für jede Zeile (`OkHttpMakarraApi.kt:406-419`, `RowOutcome.kt:57-58`).

Regeln (additiv; `android/core/model` benennt nichts um):

1. **Retry in `call`.** `OkHttpMakarraApi.call` (`:356-383`) ist die einzige Stelle, die den Status sieht. Bei `401` auf einer Bearer-Route ruft sie einmal `refresher.refresh(failedAccess)`, baut den Request neu und wiederholt ihn einmal. Der Kommentar „No retries" (`:74`) wird zu „genau ein Auth-Retry, kein Transport-Retry".
2. **Bearer-Provider.** Liefert `null` nur, wenn nichts gespeichert ist. Scheitert ein proaktiver Refresh mit `Unavailable`, sendet er den alten Access-Token; offline wird daraus `Network` → `Retry`. Er wirft nur `ApiFailure`, sodass `OutboxFlusher.attempt` (`OutboxFlusher.kt:64-72`) jeden Fehler fängt.
3. **Token-Endpoint eigen.** Antworten von `/oauth2/token` laufen nie durch `failure()`. Der Refresher liefert `Refreshed | Rejected | Unavailable`: `invalid_grant`/`invalid_client` → `Rejected`; Netz, `5xx`, unlesbarer Body → `Unavailable`.
4. **Neues `ApiFailure.ReauthRequired`** (`Ports.kt:262`). `call` wirft es bei `Rejected`, bei einem `401` auf einen Legacy-Token ohne Refresh-Token und bei einem `401` mit Konto-`details.reason` nach dem Retry. Ein `401` nach erfolgreichem Refresh ohne Konto-`reason` wird `ApiFailure.Unavailable(null)` und geloggt.
5. **Neues `RowOutcome.Hold`.** `Unauthorized` und `ReauthRequired` → `Hold`: Flush stoppen, keinen Versuch zählen (`markAttempt` bleibt aus, `OutboxFlusher.kt:81`), keine Zeile parken oder löschen. Der Flusher meldet `onReauthRequired` statt `onUnauthorized` (`OutboxFlusher.kt:37`, `:84-86`). `RowOutcome.SignOut` hat damit keine Zelle mehr und entfällt.
6. **Session.** `Session.markReauthRequired()` setzt `SessionState.ReauthRequired` und schreibt `Expired`; es ruft nie `signOutAll()`. Alle `signedIn`-/`authorized`-Callbacks bekommen diese Funktion statt `session.signOut()`. `restore()`: `Refused` → `ReauthRequired`, nichts gespeichert → `SignedOut` ohne Wipe. `signOut()` bleibt nur für den Abmelden-Knopf (`AppGraph.kt:216`).
7. **Ein Refresher pro Prozess**, in `AppGraph`, nie für `apiWith` (`AppGraph.kt:125`). `refresh(failedAccess)`: weicht der gespeicherte Access-Token von `failedAccess` ab, gibt er den gespeicherten zurück; sonst startet oder teilt er den einen POST, speichert das Paar und gibt es zurück. Er liest das Refresh-Token innerhalb seines Locks, ruft nie `Session` (deren `Mutex` hält `restore()` über `check(api)`, `Session.kt:100-118`) und nie den Outbox-Lock. Scheitert das Speichern nach einem `200` (`KeystoreTokenStore.kt:61-72` wirft), bleibt das neue Paar im Speicher, das Speichern wird wiederholt, das alte Refresh-Token wird nie wieder benutzt.
8. Nach dem Re-Login mit gleicher `account_id` flusht die App sofort; gehaltene Zeilen gehen in Reihenfolge raus.

`426 client_outdated` ist kein Sitzungsende. Den Mindestversions-Gate baut der Branch `feat/client-version-gate` (ADR-027, dort `ApiFailure.ClientOutdated` → `Retry`); dieses Design setzt nur voraus, dass er vor der Handoff-Abschaltung live ist.

### iOS-Fehlerpfade

Heute geht jeder Aufruf durch `LoginState.send` (`LoginState.swift:65-74`); `handle` meldet bei `.unauthorized` ab (`:166-168`), `restore()` bei `.rejected` (`:97`). `signOut()` löscht den Keychain-Eintrag und leert Katalog, Maschinen-Einstellungen und Entitlements (`:157-163`); die Draft-Datei bleibt (`TrainingModel.swift:590`). iOS verliert also keine Trainingsdaten, aber die Anmeldung. Eine Hydra-Fehlerantwort wäre `.unexpectedStatus(400, …)` (`APIClient.swift:103-110`): keine Abmeldung, aber ein Refresh bei jedem Aufruf.

Regeln, dieselben wie Android:

1. **Retry in `APIClient.send`**: bei `401` einmal über den `SessionRefresher` erneuern, Request neu bauen, einmal wiederholen. Proaktiver Refresh in `send` vor `makeRequest` (`APIClient.swift:149`); bei `Unavailable` den alten Token senden.
2. **Token-Endpoint eigen**: eigener Decoder, nie `APIClient.send`. `Rejected` / `Unavailable` wie Android.
3. **Neuer Fall `APIError.reauthRequired`** (`ios/Makarra/Models/ErrorBody.swift:37-57`), additiv, für dieselben drei Auslöser wie `ApiFailure.ReauthRequired`. Ein `401` nach erfolgreichem Refresh ohne Konto-`reason` wird `.transport`, geloggt.
4. **`LoginState.handle`**: `.reauthRequired` und `.unauthorized` → `markReauthRequired()`: Zustand `.reauthRequired`, Keychain auf `Expired`, Stores bleiben. `restore()`: `.rejected` → `.reauthRequired`. `signOut()` bleibt nur für „Abmelden" (`SettingsModel.swift:107`) und Kontolöschung (`LoginState.swift:85`).
5. **Ein Refresher pro Prozess**, Besitzer `LoginState`, über `makeClient` injiziert; `APIClient` wird pro Zugriff neu gebaut (`LoginState.swift:55`), ein Refresher darin dedupliziert nichts. Nie für `FixedToken` (`:111`, `:181`). Der Refresh-POST läuft in `beginBackgroundTask`, damit eine Suspendierung die Antwort nicht verliert. Gleiche `refresh(failedAccess)`-Regel wie Android, auch für `BGAppRefreshTask` (`ios/Shared/AppIdentifiers.swift:11`).

## Worker: JWT-Prüfung

Neues Modul, Vorschlag `src/hydra-jwt.ts` (Prüfung) und `src/jwks.ts` (Schlüssel holen und cachen).

### JWKS

`jwks_uri` ist `https://auth.stammkneipe.dev/.well-known/jwks.json` (aus der Live-Discovery) und öffentlich über den Hydra-Router erreichbar (`identity/compose.prod.yaml`, `identity-hydra`). Der Worker nutzt globales `fetch`, kein mTLS-Gate.

Die Antwort trägt `cache-control: private, no-cache, no-store, must-revalidate`; es gibt kein `max-age`. Also: fester Isolate-TTL von 5 Minuten, Timeout 5 Sekunden, Schlüssel nur im Isolate-Speicher.

Regel: **Ein `401` heißt „dieser Token ist ungültig", nie „der Worker kann es gerade nicht prüfen".** Die Schlüsselauflösung hat genau drei Ergebnisse:

| Lage                                                                                                       | Ergebnis      | HTTP                           |
| ---------------------------------------------------------------------------------------------------------- | ------------- | ------------------------------ |
| `kid` im Cache (frisch oder veraltet bis 24h, wie der `stk_`-Fallback `src/bearer.ts:18`)                  | Schlüssel     | weiter mit Signatur und Claims |
| `kid` unbekannt, Refetch in **diesem** Request erfolgreich, `kid` nicht im frischen Satz                   | `kid_unknown` | `401`                          |
| `kid` unbekannt, Refetch im Cooldown, fehlgeschlagen oder abgelaufen; Cache leer und JWKS nicht erreichbar | `unavailable` | `503` + `Retry-After`          |

Refetch bei unbekannter `kid`: Single-Flight pro Isolate, danach 30 Sekunden Cooldown. Wartende Requests teilen das Ergebnis des laufenden Refetch. Liegt der letzte erfolgreiche Abruf älter als 24 Stunden, ist der Cache abgelaufen und der Verifier antwortet `unavailable`, bis ein Abruf gelingt.

Weitere `unavailable`-Fälle mit derselben Begründung: `iat` oder `nbf` mehr als 60 Sekunden in der Zukunft (Uhrdrift zwischen Hydra und Worker, kein Tokenfehler) und `APP_JWT_AUTH=off` bei einem JWT-förmigen Bearer.

`unavailable` läuft über die bestehende `BearerAuth`-Union (`src/bearer.ts:10-13`), die `requireUser` auf `503` mit `Retry-After` abbildet (`src/routes/training-support.ts:34-38`). Body wie `unavailableBody()` (`src/http.ts:15`), `code: internal`, neue `details.reason: "jwks_unavailable"`.

Apps behandeln `503` immer als Wiederholen: Android `ApiFailure.Unavailable` → `RowOutcome.Retry` (`RowOutcome.kt:51`), iOS `.server`/`.unexpectedStatus(503)` → kein `handle`-Sign-out (`LoginState.swift:166-168`). Ein `503` löst weder Refresh noch `reauthRequired` aus.

Live gibt es zwei RS256-Schlüssel (ID-Token- und Access-Token-Satz). Der Verifier matcht ausschließlich über `kid`, nie über Position.

### Claims

- **Signatur:** Nur `RS256`, `alg`-Allowlist, `kid` Pflicht. Kein `none`, kein `HS*`.
- **Claims:** `iss === OIDC_ORY_ISSUER`; `aud` enthält `makarra-api`; `exp`/`nbf`/`iat` mit Leeway (`nbf` ist vorhanden, solange `oauth2.exclude_not_before_claim` nicht gesetzt ist); `sub` nicht leer.
- **Scopes:** Hydra schreibt standardmäßig `scp` als Liste, nicht `scope` (`strategies.jwt.scope_claim` default `list`, Fosite `claims_jwt.go`). Der Verifier liest `scp` (Array) und akzeptiert defensiv zusätzlich `scope` als String. Er verlangt `makarra.api`.
- **ID-Token ausschließen:** Das `aud`-Check reicht. ID-Tokens tragen `aud = client_id` (Fosite `handler.go:1444`), Access-Tokens die gewährte Audience. `typ` wird nur geprüft, wenn Hydra es setzt.
- **Kein `client_id`-Fallback:** Nicht nötig, nachdem Audience und Scope belegt sind; der Claim ist im Access-Token nicht garantiert.
- **Mapping und Denylist:** `findIdentity(db, issuer, sub)` (`src/db/users.ts:139`) wird um einen Join auf `users.disabled_at` erweitert. Unbekannt oder `disabled_at` gesetzt → `401`; ein deaktivierter Nutzer bekommt nie einen gültigen Bearer. Im Bearer-Pfad wird nie ein Konto angelegt, anders als im Login (`src/identity.ts:104`).

### Einbau

- JWT nur in `bearerAuth` (`src/bearer.ts:92`), also für `/api/*` über `requireUser`. **Nicht** in `apiKeyAuth`: die Funktion wird auch von der MCP-Token-Validierung aufgerufen (`src/worker.ts:37`), und App-JWTs sollen `/mcp` nicht stillschweigend öffnen. `/mcp` bleibt bei `ft_`/`stk_`/MCP-OAuth, eigene Entscheidung später.
- Reihenfolge: zuerst Präfixe `ft_`/`stk_`, dann kompakter JWT (drei Segmente). MCP-OAuth-Tokens sind `userId:grantId:secret` und kollidieren nicht (`src/worker.ts:28`).
- Flag `APP_JWT_AUTH=off|on` (normale Var, kein Secret) und `APP_JWT_AUDIENCE=makarra-api`, `APP_JWT_SCOPE=makarra.api`, `APP_JWT_NOT_BEFORE` (Unix-Sekunden, leer = aus; siehe [Notfall: alle App-Sessions beenden](#notfall-alle-app-sessions-beenden)). `requireUser` reicht heute nur `DB` und Gate (`src/routes/training-support.ts:30`); die JWT-Konfiguration kommt als ein Objekt dazu, statt die Signatur um viele Einzelwerte zu erweitern.
- Keine neue Abhängigkeit: Web Crypto (`crypto.subtle.importKey` mit JWK, `verify`) plus Zod reicht, wie im Test-Provider (`test/oidc-provider.ts:113`). `jose` bräuchte einen ADR und eine Zeile in `docs/dependencies.md` (`AGENTS.md`).

Ehrliche Einschränkung: Die Signaturprüfung ist zustandslos, das `sub`-Mapping ist eine indizierte D1-Lesung pro Request. Der Vorteil „kein D1-Lookup" gilt nur gegenüber Talos, nicht vollständig. Ein Isolate-Cache (60 Sekunden) ist optional und verzögert Kontolöschungen um seine TTL.

### Audience und Scopes

- `audience=makarra-api` im Authorize-Request **und** `makarra-api` in der Audience-Allowlist der Clients. Beides ist Pflicht: die Consent-UI gewährt die angeforderte Audience (`identity/ui/lib/consent.ts:47`), und der Refresh validiert sie erneut gegen die Allowlist (Fosite `flow_refresh.go:105-107`).
- Kein RFC 8707 `resource=`: OSS v26.2.0 kann es nicht (`docs/decisions/ADR-015-ory-identity.md:35`). `audience` ist der Mechanismus dieser Version.
- Scopes: `openid` für den Login, `offline_access` für den Refresh-Token, `makarra.api` für die Ressource. Der Client-`scope`-String muss `makarra.api` enthalten; `strategies.scope: exact` heißt keine Hierarchie (`hydra.yaml:48`). Ein Scope für alle App-Routen reicht; feinere Scopes sind später.
- Die Apps dürfen weder den `makarra-web`-Client noch ein Secret benutzen.

## Widerruf und Abmelden

Ein JWT ist bis `exp` nicht widerrufbar. Die Begrenzung ist die Access-TTL.

- **App-Abmeldung (App besitzt es):** Refresh-Token bei `/oauth2/revoke` widerrufen (public client: `client_id` im Body, `token_endpoint_auth_method: none`; in Phase 1 gegen die Live-Instanz verifizieren), Access-Token lokal löschen, Session-JSON entfernen. Der Access-Token lebt höchstens bis `exp`.
- **Worker-Widerruf (Worker besitzt es):** bei Kontolöschung und bei Sperre/Denylist widerruft der Worker über die Hydra-Admin-API die Consent-Sessions des Subjekts **je App-Client** (`DELETE …/sessions/consent?subject=<sub>&client=makarra-ios`, dann `client=makarra-android`) und die Login-Sessions des Subjekts. Nie `all=true`: das träfe auch `makarra-web` und `stammkneipe-billing` (Hydra v26.2.0 `consent/handler.go`, `revokeOAuth2ConsentSessions`). Der Consent-Widerruf löscht die Refresh-Tokens des Clients, holt aber keine bereits ausgegebenen JWTs zurück; dafür sorgen `disabled_at` und `app_sessions_revoked_at` im Verifier.
- **„Alle App-Anmeldungen abmelden" (Nutzer besitzt es):** Ersatz für den heutigen Einzelwiderruf eines Geräte-Tokens (`src/dashboard/tokens.ts:33-38`, `src/routes/token-forms.ts:49`), der für JWT-Sessions entfällt, weil sie in keiner Token-Liste stehen. Ablauf:
  1. Dashboard-Formular `POST /app-sessions/revoke`, gleiche Cookie-Session und gleicher Formularschutz wie die Token-Formulare (`src/routes/token-forms.ts`).
  2. Der Worker ruft über die Gate-Route je App-Client einmal `DELETE consent?subject=<sub>&client=<id>` (`makarra-ios`, `makarra-android`). Der Aufruf ist idempotent.
  3. Erst nach zwei `2xx` setzt er `users.app_sessions_revoked_at = now` (Unix-Sekunden). Gate oder Hydra nicht erreichbar → `503`, nichts gesetzt, das Dashboard meldet „nicht abgemeldet, bitte erneut versuchen". Nie „erledigt" ohne beide Widerrufe.
  4. Der Verifier lehnt im selben `findIdentity`-Join (`src/db/users.ts:139`) jeden App-JWT mit `iat <= users.app_sessions_revoked_at` ab: `401`, `details.reason: "app_sessions_revoked"`. Die Sperre wirkt sofort, nicht erst nach `exp`.
  5. Jedes App-Gerät des Nutzers geht beim nächsten Aufruf nach `reauthRequired`: der Refresh scheitert mit `invalid_grant`, lokale Daten bleiben, ein Re-Login stellt die Session wieder her.

  Umfang: alle App-Geräte eines Nutzers, nicht ein einzelnes Gerät; Web-Login und API-Keys bleiben. Der Knopf beendet App-Anmeldungen, nicht die Ory-Anmeldung: ein Gerät mit gültiger Kratos-Session kann sich danach mit einem Tipp neu anmelden. Einzelgeräte-Widerruf ist eine spätere Option (Hydra v26.2.0 widerruft auch je `consent_request_id`).

- **Zugriffsweg für Hydra Admin:** Heute ist Hydra Admin (`:4445`) nirgends geroutet (`identity/compose.prod.yaml`; das Gate bedient nur Talos und Keto). Phase 1 legt im Identity-Repo einen engen Gate-Router an: `Host(gate.auth.stammkneipe.dev)`, `X-Identity-Gate`-Header, `identity-gate-mtls@file`, Pfad `/hydra-admin/oauth2/auth/sessions/{consent,login}` nur mit `DELETE`, per `ReplacePathRegex` auf `/admin/oauth2/auth/sessions/...` abgebildet, Service `identity-hydra:4445`. Der Worker nutzt die bestehende `IDENTITY_GATE`-mTLS-Bindung und `IDENTITY_GATE_SECRET`, kein neues Secret. Der Admin-Port bleibt sonst unerreichbar.
- **Kontolöschung:** `src/routes/account.ts:70` löscht D1 und widerruft best effort Talos-Keys und Keto-Tupel. Neu: vor dem Löschen das Subjekt lesen (`findOryIdentityId`, `src/db/ory-identity.ts:15`), weil die Kaskade `auth_identities` entfernt; danach den Hydra-Widerruf in dasselbe `Promise.all`. Ohne Widerruf bleibt das Refresh-Token gültig, und eine spätere Neuanlage derselben Ory-Identität (`src/identity.ts:104`) würde das alte Gerät ohne Login wieder einloggen. Scheitert der Widerruf, ist das ein geloggter Restfall, kein stiller Erfolg.
- **Sperre/Denylist:** `users.disabled_at` (Migration, eine Spalte) wird vom Verifier gejoint und fail-closed geprüft. Das Setzen ist eine Admin-Aktion (SQL/Skript oder Admin-Route) und stößt denselben Hydra-Widerruf an. Der Verifier widerruft nicht pro Request; er antwortet `401` mit `details.reason: "account_disabled"`. Admin-Widerruf allein verkürzt das JWT nicht.

### Notfall: alle App-Sessions beenden

„Bis `exp` nicht widerrufbar" gilt nur auf Hydra-Seite; der Worker kann jeden Token ablehnen. Der globale Hebel ist die Var `APP_JWT_NOT_BEFORE` (Unix-Sekunden). Ist sie gesetzt, lehnt der Verifier jeden App-JWT mit `iat < APP_JWT_NOT_BEFORE` mit `401` ab, `details.reason: "app_sessions_revoked"`. Leer heißt aus. Der Wert wird beim Start geparst; ein unlesbarer Wert ist ein Konfigurationsfehler, und der Verifier antwortet `unavailable`, statt den Hebel still zu ignorieren.

Es ist das globale Gegenstück zu `users.app_sessions_revoked_at` (oben), nur für alle Nutzer. Der Nutzer-Stempel vergleicht mit `<=`, weil ein Token aus derselben Sekunde vor dem Widerruf ausgestellt sein kann; der globale Wert wird vor dem Deploy gesetzt, `<` reicht. Wirkung auf die Apps: Der erste `401` löst einen Refresh aus; der neue Token hat `iat >= APP_JWT_NOT_BEFORE` und läuft. Kein Nutzer verliert Daten, keiner muss sich neu anmelden, solange die Refresh-Familie lebt.

| Lage                                      | Schritte                                                                                            | Wirkung auf Apps                         |
| ----------------------------------------- | --------------------------------------------------------------------------------------------------- | ---------------------------------------- |
| Access-Tokens dürfen nicht mehr gelten    | `APP_JWT_NOT_BEFORE=<jetzt>`, Deploy                                                                | ein Refresh je App                       |
| zusätzlich Refresh-Tokens ungültig machen | wie oben, dann App-Clients per Hydra-Admin löschen und neu anlegen (Kaskade in Phase 1 belegen, K6) | einmal `reauthRequired`, Daten bleiben   |
| Signierschlüssel ersetzen                 | neuen Access-Token-Key anlegen, alten löschen, Worker neu deployen (leert die Isolate-Caches)       | ein Refresh je App                       |
| Verifier fehlerhaft                       | `APP_JWT_AUTH=off`                                                                                  | `503`, Apps wiederholen, keine Abmeldung |

Jede dieser Aktionen ist eine Prod-Änderung und braucht Henrys Freigabe. Der Hebel wird nach dem Ereignis nicht zurückgesetzt; ein alter Wert schadet nicht, weil neue Tokens später ausgestellt sind.

## Koexistenz und Migration

`ft_` und `stk_` bleiben dauerhaft für API-Keys, Coach-Agent und MCP und sind nicht deprecated (`docs/decisions/ADR-015-ory-identity.md:23`). Nur App-Sessions wechseln auf JWT; die Abschaltung des App-Handoffs ist davon getrennt (Q10).

- **Flag** `APP_JWT_AUTH=off|on`. Kein `shadow`: In der geplanten Reihenfolge gäbe es vor den App-Releases keine JWTs zu beobachten, ein JWT-only-Request würde im Shadow-Modus aber trotzdem `401` bekommen. Staging gegen echtes Hydra und der Flag-Rollback decken mehr ab. Ein wiederverwendbarer Handoff-Fallback in der App darf kein stiller Downgrade-Loop werden: nur bei expliziter Nicht-Unterstützung (z. B. `invalid_client`) oder während einer befristeten Übergangszeit, und immer geloggt.
- **Alte App-Builds** nutzen weiter `client=ios|android`, Handoff und Exchange. Die Routen bleiben, bis eine Mindestversion erreicht ist. Die Mindestversion setzt der Client-Version-Gate durch (`426 client_outdated`, ADR-027, Branch `feat/client-version-gate`); er ist nicht Teil dieses Designs.
- **Umfang der Migration:** Die Builds laufen in der Praxis nur bei TestFlight-Testern. Deshalb reicht eine kurze Umstellung: ein Tipp „Anmeldung erneuern" im neuen Build, eine kurze Frist, danach Abschaltung (Q10). Keine lange Koexistenz, kein Shadow-Modus.
- **Rollback:** Flag `off`, alte Tokens unberührt.
- **Daten:** Eine Migration ergänzt `users.disabled_at` (nullable, Default NULL) für die Denylist und `users.app_sessions_revoked_at` (nullable INTEGER, Unix-Sekunden) für „Alle App-Anmeldungen abmelden". Keine neue Tabelle.
- **OpenAPI:** `bearerAuth` beschreibt weiter den Header; `bearerFormat` wird `opaque or JWT`, kein neues Security-Schema.
- **Reihenfolge:** Identity-Repo (Clients, Audience, Scopes, Consent, Lifespans), dann Worker-Verifier, dann Apps. Keine Prod-Änderung ohne Henrys Freigabe.

## Keto-Rolle

Keto bleibt aus dem Bearer-Pfad. Es beantwortet nur Freigaben auf fremde Daten (`src/keto.ts:6`), mit Makarra-`user_id` als Objekt und `viewers` als Relation.

Rollen gehören nicht in JWT-Claims: Ein Claim überlebt einen Widerruf bis `exp`, eine Keto-`check`-Antwort nicht. Wenn später eine Rolle (z. B. Admin, Support) nötig ist, entscheidet Keto sie serverseitig im Worker, nicht das Token. Das `sub` aus dem JWT wird ausschließlich auf den Makarra-`user_id` abgebildet; die Kratos-Identität taucht in Keto-Tupeln nicht auf.

## Testplan

Jede Garantie dieses Designs hat einen benannten Test. Ebene: **U** Unit, **I** Integration (Workers-Vitest-Pool gegen D1, Doubles aus `test/`), **E** End-to-End (Gerät oder echtes Hydra). Neue Dateien sind markiert.

Voraussetzungen der Doubles: `test/oidc-provider.ts` signiert heute mit einem `KID` (`:118`) und bekommt einen zweiten Schlüssel, einen Abschalter für `/jwks` und einen Abrufzähler (Muster `test/identity-gate.ts:11-12`). `test/identity-gate.ts` (`:48-60`) bekommt die Hydra-Admin-Route und protokolliert Pfad und Query jedes Aufrufs.

### Sitzungsende ohne Datenverlust (1.1)

| Garantie                                                    | Test                                                    | Ebene | Datei                                                          |
| ----------------------------------------------------------- | ------------------------------------------------------- | ----- | -------------------------------------------------------------- |
| `Refused` beim Restore löscht nichts                        | `refusedRestoreGoesToReauthRequiredAndKeepsTheDatabase` | U     | `android/app/src/test/…/auth/SessionTest.kt`                   |
| Unlesbarer Token-Speicher löscht nichts                     | `unreadableTokenFileSignsOutWithoutWipe`                | U     | `android/app/src/test/…/auth/SessionTest.kt`                   |
| Re-Login gleiches Konto behält, anderes Konto löscht        | `reloginKeepsDataForSameAccountAndWipesForAnother`      | U     | `android/app/src/test/…/auth/SessionTest.kt`                   |
| Legacy-`ft_`, Session-JSON und `Expired` restoren ohne Wipe | `restoresEveryStoredSessionShapeWithoutWipe`            | U     | `android/core/data/src/test/…/KeystoreTokenStoreTest.kt`       |
| iOS: `.rejected` beim Restore → `.reauthRequired`           | `rejectedRestoreGoesToReauthRequiredAndKeepsTheDraft`   | U     | `ios/MakarraTests/LoginStateTests.swift`                       |
| iOS: anderes Konto beim Re-Login leert lokale Stores        | `reloginWithAnotherAccountIdResetsLocalState`           | U     | `ios/MakarraTests/LoginStateTests.swift`                       |
| `/api/profile` liefert `account_id`                         | `it("profile carries the account id")`                  | I     | `test/api-read-models.spec.ts`                                 |
| Offline-Zeile überlebt Sitzungsende und Re-Login            | `heldRowFlushesAfterRelogin`                            | E     | `android/app/src/androidTest/…/ReauthKeepsOutboxTest.kt` (neu) |

### JWKS und `unavailable` (1.2)

| Garantie                                            | Test                                                                | Ebene | Datei                                                     |
| --------------------------------------------------- | ------------------------------------------------------------------- | ----- | --------------------------------------------------------- |
| `kid` fehlt im frischen Satz → `401`                | `it("answers 401 for a kid missing from a fresh JWKS")`             | I     | `test/app-jwt.spec.ts` (neu)                              |
| `kid` unbekannt im Cooldown → `503`                 | `it("answers 503 for an unknown kid while the refetch cools down")` | I     | `test/app-jwt.spec.ts`                                    |
| Refetch scheitert → `503` + `Retry-After`           | `it("answers 503 when the JWKS refetch fails")`                     | I     | `test/app-jwt.spec.ts`                                    |
| Parallele unbekannte `kid` → ein Abruf              | `it("shares one JWKS fetch across parallel requests")`              | I     | `test/app-jwt.spec.ts`                                    |
| Cache älter als 24h und JWKS weg → `503`            | `it("stops trusting a cached JWKS after 24 hours")`                 | I     | `test/app-jwt.spec.ts`                                    |
| `iat`/`nbf` über Leeway in der Zukunft → `503`      | `it("answers 503 for a token issued in the future")`                | I     | `test/app-jwt.spec.ts`                                    |
| JWT-Absage nur als `401`, nie `400`/`403`           | `it("rejects a bad JWT only with 401")`                             | I     | `test/app-jwt.spec.ts`                                    |
| Android: `503` → `Retry` für jede Art, kein Refresh | `unavailableRetriesWithoutRefresh`                                  | U     | `android/core/network/src/test/…/OkHttpMakarraApiTest.kt` |
| iOS: `503` behält die Session                       | `serviceUnavailableKeepsTheSession`                                 | U     | `ios/MakarraTests/LoginStateTests.swift`                  |

### Notfall-Hebel (1.3)

| Garantie                                                  | Test                                                         | Ebene | Datei                                                     |
| --------------------------------------------------------- | ------------------------------------------------------------ | ----- | --------------------------------------------------------- |
| `iat < APP_JWT_NOT_BEFORE` → `401` `app_sessions_revoked` | `it("rejects tokens issued before APP_JWT_NOT_BEFORE")`      | I     | `test/app-jwt.spec.ts`                                    |
| `iat >= APP_JWT_NOT_BEFORE` und leerer Wert → angenommen  | `it("accepts tokens issued at or after APP_JWT_NOT_BEFORE")` | I     | `test/app-jwt.spec.ts`                                    |
| Unlesbarer Wert → `503`, nie still aus                    | `it("answers 503 for an unreadable APP_JWT_NOT_BEFORE")`     | I     | `test/app-jwt.spec.ts`                                    |
| App übersteht den Hebel mit einem Refresh                 | `notBeforeRejectionRefreshesOnceAndSucceeds`                 | U     | `android/core/network/src/test/…/OkHttpMakarraApiTest.kt` |

### App-Fehlerpfade (1.4)

| Garantie                                                      | Test                                             | Ebene | Datei                                                     |
| ------------------------------------------------------------- | ------------------------------------------------ | ----- | --------------------------------------------------------- |
| `401` → ein Refresh → ein Retry; zweiter `401` kommt durch    | `unauthorizedRefreshesOnceAndRetriesOnce`        | U     | `android/core/network/src/test/…/OkHttpMakarraApiTest.kt` |
| Refresh `invalid_grant` → `ReauthRequired`, nie `Http(400)`   | `refreshRejectedRaisesReauthRequired`            | U     | `android/core/network/src/test/…/OkHttpMakarraApiTest.kt` |
| Refresh nicht erreichbar → alter Token, `Network`             | `refreshUnavailableSendsTheOldToken`             | U     | `android/core/network/src/test/…/OkHttpMakarraApiTest.kt` |
| `401` nach erfolgreichem Refresh → `Unavailable`              | `unauthorizedAfterRefreshIsUnavailable`          | U     | `android/core/network/src/test/…/OkHttpMakarraApiTest.kt` |
| Neues Refresh-Token gespeichert, bevor der Access-Token läuft | `persistsTheNewPairBeforeUsingIt`                | U     | `android/core/network/src/test/…/OkHttpMakarraApiTest.kt` |
| Speicherfehler nach `200` nutzt das alte Refresh-Token nie    | `saveFailureKeepsTheNewPairInMemory`             | U     | `android/core/network/src/test/…/OkHttpMakarraApiTest.kt` |
| 5 parallele `401` → ein Token-POST                            | `parallelUnauthorizedShareOneRefresh`            | U     | `android/core/network/src/test/…/OkHttpMakarraApiTest.kt` |
| `Unauthorized`/`ReauthRequired` → `Hold` für jede Art         | `authFailuresHoldForEveryKind`                   | U     | `android/core/data/src/test/…/RowOutcomeTest.kt`          |
| `Hold` stoppt, zählt nichts, parkt nichts, ruft kein Sign-out | `holdStopsWithoutAttemptParkOrSignOut`           | U     | `android/core/data/src/test/…/OutboxFlusherTest.kt`       |
| Verlorene Refresh-Antwort → `Hold`, alle Zeilen da            | `lostRefreshResponseHoldsEveryRow`               | U     | `android/core/data/src/test/…/OutboxFlusherTest.kt`       |
| ViewModel-`401` → `ReauthRequired`, kein Wipe                 | `signedInCallOnUnauthorizedMarksReauthRequired`  | U     | `android/app/src/test/…/auth/SessionTest.kt`              |
| iOS: `401` → ein Refresh → ein Retry                          | `unauthorizedRefreshesOnceAndRetriesOnce`        | U     | `ios/MakarraTests/APIClientTests.swift`                   |
| iOS: Hydra-`400` → `.reauthRequired`, nie `.unexpectedStatus` | `refreshRejectedIsReauthRequired`                | U     | `ios/MakarraTests/APIClientTests.swift`                   |
| iOS: parallele `401` aus zwei Clients → ein POST              | `refresherOwnedByLoginStateDedupesAcrossClients` | U     | `ios/MakarraTests/LoginStateTests.swift`                  |
| iOS: `handle(.unauthorized)` behält Draft und Stores          | `unauthorizedMarksReauthRequiredWithoutSignOut`  | U     | `ios/MakarraTests/LoginStateTests.swift`                  |
| Strikte Rotation hält zwei echte parallele Requests aus       | K2 in `identity/scripts/smoke.sh`                | E     | Identity-Repo                                             |

### „Alle App-Anmeldungen abmelden" (1.5)

| Garantie                                                        | Test                                                             | Ebene | Datei                                    |
| --------------------------------------------------------------- | ---------------------------------------------------------------- | ----- | ---------------------------------------- |
| Ein `DELETE` je App-Client, nie `all=true`, nie ohne `client`   | `it("revokes consent once per app client")`                      | I     | `test/app-sessions-revoke.spec.ts` (neu) |
| Stempel erst nach zwei `2xx`; Gate weg → `503`, kein Stempel    | `it("stamps app_sessions_revoked_at only after both revokes")`   | I     | `test/app-sessions-revoke.spec.ts`       |
| Formular braucht Cookie-Session und Formularschutz              | `it("refuses the revoke form without a session")`                | I     | `test/app-sessions-revoke.spec.ts`       |
| `iat <= app_sessions_revoked_at` → `401` `app_sessions_revoked` | `it("rejects app tokens issued at or before the user's revoke")` | I     | `test/app-jwt.spec.ts`                   |
| Neuer Token nach dem Stempel → angenommen                       | `it("accepts an app token issued after the user's revoke")`      | I     | `test/app-jwt.spec.ts`                   |
| Kontolöschung und Sperre widerrufen je Client, nie `all=true`   | `it("revokes consent per app client on account deletion")`       | I     | `test/api-account.spec.ts`               |
| `makarra-web`-Refresh überlebt den App-Widerruf                 | K4 in `identity/scripts/smoke.sh`                                | E     | Identity-Repo                            |

## Risiken

| Risiko                             | Wirkung                              | Gegenmaßnahme                                                                                   |
| ---------------------------------- | ------------------------------------ | ----------------------------------------------------------------------------------------------- |
| Audience/Scope falsch konfiguriert | Verifier lehnt jeden Token ab        | Phase-1-Smoke mit echtem Token: `aud`, `scp`, `nbf`, `kid`                                      |
| Falscher Scope-Claim gelesen       | kein Token passt                     | `scp`-Liste lesen, `scope` defensiv akzeptieren                                                 |
| Kein Widerruf bis `exp`            | gesperrtes Konto arbeitet weiter     | 1h-TTL, `disabled_at`, `app_sessions_revoked_at`, `APP_JWT_NOT_BEFORE`                          |
| Sitzungsende löscht lokale Daten   | ungesyncte Trainings weg             | `reauthRequired`, `RowOutcome.Hold`; Wipe nur bei Abmelden, Löschung, Kontowechsel              |
| Verifier kann gerade nicht prüfen  | Massen-Abmeldung                     | `unavailable` → `503`, Apps wiederholen; `401` nur für ungültige Tokens                         |
| Gerät verloren                     | Session bleibt angemeldet            | „Alle App-Anmeldungen abmelden" im Dashboard                                                    |
| Refresh-Token nach Löschung        | altes Gerät kommt ins neue Konto     | Worker widerruft Consent-/Login-Sessions bei der Löschung                                       |
| Hydra-Admin-Route zu breit         | Admin-API exponiert                  | enge Gate-Route, nur `DELETE` auf zwei Session-Pfaden, mTLS + Header                            |
| Refresh-Token-Diebstahl            | dauerhafter Zugriff                  | Rotation, Reuse Detection, Keychain/Keystore, kein Log                                          |
| Doppelter Refresh (Race)           | Token-Familie widerrufen             | ein Refresher pro Prozess, `refresh(failedAccess)`; Folge ist ein Re-Login ohne Datenverlust    |
| Offline-Regression                 | nach 1h keine API-Aufrufe ohne Netz  | Training läuft über die Outbox weiter; bei Reconnect refreshen und flushen; iOS ohne API-Outbox |
| Uhrzeit auf dem Gerät              | falsches proaktives Refresh          | `401` als Wahrheit, `expiresAt` aus der Antwort                                                 |
| D1-Mapping pro Request             | kein vollständig zustandsloser Pfad  | akzeptieren oder kurzer Isolate-Cache                                                           |
| Custom Scheme abgefangen           | Code landet bei fremder App          | PKCE, `state`, kurze Code-Lebensdauer                                                           |
| Consent-Screen pro Login           | schlechte UX                         | `skip_consent` + `first_party`, `scopeText`                                                     |
| Altes Keychain-/Keystore-Item      | Update meldet aus oder löscht Drafts | Session-JSON zuerst parsen, Legacy weiter lesen                                                 |
| Per-Client-TTL falsch              | Apps laufen zu lange oder zu kurz    | Lifespan nur für die neuen Clients, `makarra-web` unberührt                                     |

## Phasenplan

0. **Entscheidungen festhalten** (dieser Entwurf → ADR): die getroffenen Entscheidungen unten; offen bleibt nur Q10.
1. **Identity-Repo** (eigener PR, außerhalb dieses Repos): öffentliche Clients `makarra-ios`/`makarra-android` mit `token_endpoint_auth_method: none`, Redirect-URI `makarra://auth/oauth`, `audience`-Allowlist `makarra-api`, `scope` inkl. `makarra.api`, `skip_consent` + `first_party`, `scopeText` für `makarra.api`, Per-Client-Lifespans explizit (1h Access, 720h Refresh), enge Gate-Route für Hydra-Admin (Consent-/Login-Sessions, nur `DELETE`). Die globale JWT-Strategie bleibt unangetastet.
2. **Worker-Verifier:** `src/jwks.ts`, `src/hydra-jwt.ts`, Einbau nur in `src/bearer.ts`, Flag `off`, Konfiguration durch `requireUser` (`src/routes/training-support.ts:30`). Migration `users.disabled_at` und `users.app_sessions_revoked_at`, Join in `findIdentity`, `APP_JWT_NOT_BEFORE`, `account_id` in `/api/profile`, Hydra-Widerruf je App-Client bei Löschung über das Gate, Dashboard-Formular „Alle App-Anmeldungen abmelden". Tests gegen den lokalen OIDC-Provider, der Access-Tokens mit `aud`, `scp`, `nbf` und zwei `kid`s signiert (`test/oidc-provider.ts`). `mise run check` grün.
3. **Staging gegen echtes Hydra** (nach Freigabe): Phase-1-Smoke-Checkliste, kein Prod-Verhaltenswechsel.
4. **iOS-Client:** Token-Endpoint, PKCE, Refresh-Actor im Besitz von `LoginState`, Refresh-Retry in `APIClient.send`, `APIError.reauthRequired`, Zustand `.reauthRequired`, Session-JSON im Keychain, `LoginState.restore()`/`APIToken`-Bypass, alter Token weiter lesbar. Unit-Tests mit Stub-Transport.
5. **Android-Client:** dasselbe auf `Session`/`KeystoreTokenStore`, `restore()`-Shape-Gate, 401-Retry in `OkHttpMakarraApi.call`, `ApiFailure.ReauthRequired`, `RowOutcome.Hold`, `SessionState.ReauthRequired`, ein Refresher in `AppGraph`.
6. **Rollout:** Beta-Builds, dann `APP_JWT_AUTH=on`; Handoff bleibt befristeter Fallback.
7. **Aufräumen:** Handoff für Apps nach Mindestversion entfernen; OpenAPI und `docs/ios/plan.md`/`docs/android/PLAN.md` nachziehen.

Jede Phase ist ein eigener PR. Dieser PR enthält nur das Design.

## Entscheidungen

Aus den offenen Fragen des ersten Entwurfs, mit Evidenz:

- **Access-TTL und Refresh (Q1):** Access 1h, Refresh 720h gleitend, beides per Client explizit gesetzt. Deckt sich mit der globalen Hydra-Konfiguration (`hydra.yaml:65`); Offline-Training läuft über die Outbox weiter, bei Reconnect wird erneuert und geflusht.
- **Refresh-TTL und Rotation (Q2):** bleiben Hydra-Default. Global 720h gleitend (`hydra.yaml:65`), strikte Einmal-Rotation, Grace `0s`, Reuse widerruft die Familie.
- **Audience und Custom Scope (Q3):** möglich, mit drei Bedingungen: Client-Allowlist, `audience` im Authorize-Request, Consent gewährt sie (`identity/ui/lib/consent.ts:47`). Ein `client_id`-Fallback entfällt.
- **Bedeutung von `sub` (Q4):** gleich der Kratos-Identity-ID und damit `auth_identities.subject` (`src/db/ory-identity.ts:6`). Das Mapping ist belegt.
- **Clients (Q5):** getrennt pro Plattform (`makarra-ios`, `makarra-android`) wegen eigener Namen, Allowlists, Lifespans und Widerrufe; ein zusätzliches JSON in `identity/deploy/clients/`.
- **Redirect-URI (Q6):** Custom Scheme jetzt, Universal/App Links später (Android bräuchte `assetlinks.json` vom Worker).
- **Denylist (Q7):** ja, sofort. `users.disabled_at`, gejoint in der bestehenden `findIdentity`-Lesung (kein zusätzlicher Roundtrip), fail-closed im JWT-Verifier; das Setzen widerruft Hydra-Consent und -Sessions.
- **Hydra-Admin bei Löschung (Q8):** heute nicht über das Gate erreichbar (`identity/compose.prod.yaml`, nur Talos/Keto). Die App-Abmeldung nutzt den öffentlichen `/oauth2/revoke`; der Löschungs-Widerruf braucht die neue Gate-Route aus Phase 1.
- **OAuth-Bibliothek (Q9):** handgeschrieben auf beiden Plattformen. iOS verbietet Drittpakete ohne ADR (`docs/decisions/ADR-003-ios-client.md`); Android bräuchte sonst eine Zeile in `docs/android/dependencies.md`. Custom Tab existiert, der Token-POST ist ein OkHttp-Formular, die Endpunkte stehen fest.

## Offene Fragen

1. **Handoff-Abschaltung (Q10):** ab welcher Mindestversion wird `client=ios|android` entfernt? Die JWT-Umstellung und die Abschaltung sind getrennte Schritte.

## Evidenz

- Worker: `src/bearer.ts`, `src/oidc.ts`, `src/identity.ts`, `src/db/users.ts`, `src/db/ory-identity.ts`, `src/routes/app-login.ts`, `src/routes/login-finish.ts`, `src/routes/training-support.ts`, `src/routes/account.ts`, `src/worker.ts`, `src/identity-gate.ts`, `src/keto.ts`, `wrangler.jsonc`, `migrations/`
- iOS: `ios/Makarra/App/AppLogin.swift`, `ios/Makarra/App/LoginState.swift`, `ios/Makarra/Models/APIToken.swift`, `ios/Makarra/Services/APIClient.swift`, `ios/Makarra/Services/TokenStore.swift`, `ios/Shared/AppIdentifiers.swift`, `docs/ios/plan.md` (Abschnitt 2)
- Android: `android/app/src/main/kotlin/dev/stammkneipe/makarra/auth/*.kt`, `android/app/src/main/kotlin/dev/stammkneipe/makarra/AppGraph.kt`, `android/core/network/src/main/kotlin/dev/stammkneipe/makarra/network/OkHttpMakarraApi.kt`, `android/core/data/src/main/kotlin/dev/stammkneipe/makarra/data/KeystoreTokenStore.kt`, `docs/android/PLAN.md`
- Identity-Repo: `identity/config/hydra/hydra.yaml`, `identity/deploy/clients/makarra-web.json`, `identity/ui/lib/consent.ts`, `identity/ui/app/consent/page.tsx`, `identity/compose.prod.yaml`
- Entscheidungen: `docs/decisions/ADR-002-oidc-multi-user.md`, `ADR-003-ios-client.md`, `ADR-004-app-login.md`, `ADR-015-ory-identity.md`, `ADR-023-android-auth.md`
- Tests: `test/oidc-provider.ts`, `test/auth.spec.ts`
- Hydra v26.2.0 Quellcode (Fosite): `strategy_jwt.go`, `claims_jwt.go`, `audience_strategy.go`, `authorize_request_handler.go`, `flow_refresh.go`, `flow_authorize_code_token.go`, `handler.go`

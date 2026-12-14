# App-Sessions über Hydra-JWT-Access-Tokens

Status: Entwurf, offen. Bezug [#176](https://github.com/stammkneipe-dev/makarra/issues/176), Eltern [#81](https://github.com/stammkneipe-dev/makarra/issues/81). Kein Code, keine Prod-Änderung. Ergebnis ist die Vorlage für einen ADR.

## Kontext

iOS und Android melden sich heute über einen Worker-Handoff an und bekommen danach einen langlebigen opaken Token. Ziel ist eine App-Session aus kurzlebigen Hydra-JWT-Access-Tokens plus Refresh-Token, damit die Apps Standard-OAuth2 sprechen und der Worker Access-Tokens lokal prüfen kann, ohne Talos oder D1 pro Request zu fragen.

Im Scope: Apps (iOS, Android), ein Worker-JWT-Pfad, Koexistenz mit den heutigen Tokens.

Nicht im Scope: `stk_` für Coach-Agent, MCP und API-Keys bleibt ([#176](https://github.com/stammkneipe-dev/makarra/issues/176)); Web-Login und Session-Cookie bleiben; Android-Plan [#120](https://github.com/stammkneipe-dev/makarra/issues/120).

## Ist-Zustand

| Teil             | Heute                                                                                                                                                         | Evidenz                                                                                              |
| ---------------- | ------------------------------------------------------------------------------------------------------------------------------------------------------------- | ---------------------------------------------------------------------------------------------------- |
| App-Login        | App öffnet `/auth/oidc/ory/start?client=ios\|android`, Callback leitet auf `makarra://auth/finish?code=…`, App tauscht den Code bei `POST /auth/app/exchange` | `src/routes/login-finish.ts:36`, `src/routes/app-login.ts:30`, `src/routes/app-login.ts:90`          |
| App-Credential   | iOS bekommt ein `ft_`-Token in D1, Android einen `stk_v1_`-Schlüssel aus Talos                                                                                | `src/routes/app-login.ts:50`, `src/routes/app-login.ts:69`, `docs/decisions/ADR-023-android-auth.md` |
| Bearer-Prüfung   | Nur `ft_` (D1) und `stk_` (Talos über das Identity-Gate), keine JWT- oder JWKS-Prüfung                                                                        | `src/bearer.ts:77`, `src/bearer.ts:91`                                                               |
| `stk_`-Cache     | D1, 10 Minuten frisch, 24 Stunden Fallback bei Gate-Ausfall                                                                                                   | `src/bearer.ts:18`                                                                                   |
| OIDC im Worker   | Authorization Code + PKCE gegen Hydra, geprüft wird nur das ID-Token (`iss`, `sub`, `email`)                                                                  | `src/oidc.ts:187`, `src/oidc.ts:205`                                                                 |
| Identität        | Login ist `(issuer, subject)` → Makarra-User; Kontoanlage nur im Login-Pfad                                                                                   | `src/identity.ts:87`, `src/db/users.ts:139`                                                          |
| Hydra            | Issuer `https://auth.stammkneipe.dev`, vertraulicher Web-Client `makarra-web`                                                                                 | `wrangler.jsonc` (`OIDC_ORY_ISSUER`), `docs/decisions/ADR-015-ory-identity.md`                       |
| iOS-Speicher     | Ein Keychain-Item, generisches Passwort, `AfterFirstUnlockThisDeviceOnly`, nicht synchronisiert, keine Access-Group                                           | `ios/Makarra/Services/TokenStore.swift:22`, `ios/Shared/AppIdentifiers.swift:9`                      |
| iOS-Fehler       | Jeder `401` löscht den Token und meldet ab                                                                                                                    | `ios/Makarra/App/LoginState.swift:165`                                                               |
| Android-Speicher | Ein AES-GCM-File, Key im Android Keystore                                                                                                                     | `android/core/data/src/main/kotlin/dev/stammkneipe/makarra/data/KeystoreTokenStore.kt:33`            |
| Android-Session  | Ein Token, `401` meldet ab, Offline-Zustand behält den Token                                                                                                  | `android/app/src/main/kotlin/dev/stammkneipe/makarra/auth/Session.kt:100`, `Session.kt:161`          |
| Keto             | Nur für Freigaben zwischen Nutzern, nie für den eigenen Bearer                                                                                                | `src/keto.ts:6`                                                                                      |
| Widgets/Watch    | Sehen den Token nie; die Watch spiegelt über das Telefon                                                                                                      | `ios/Shared/AppIdentifiers.swift:9`, `ios/Makarra/Services/PhoneWatchLink.swift`                     |

Hydra gibt Access-Tokens standardmäßig opak aus; für JWTs braucht es `strategies.access_token: jwt` ([#176](https://github.com/stammkneipe-dev/makarra/issues/176)). JWKS gibt es im Worker bisher nur im Test-Provider (`test/oidc-provider.ts:104`, `test/oidc-provider.ts:113`).

## Zielbild

### Flow: Authorization Code + PKCE

1. Die App baut die Authorize-URL: `https://auth.stammkneipe.dev/oauth2/auth` mit
   `client_id=makarra-ios|makarra-android`, `redirect_uri=makarra://auth/oauth`,
   `response_type=code`, `scope=openid offline_access makarra.api`,
   `code_challenge_method=S256`, `code_challenge`, `state`.
   Kein `nonce` nötig: Es gibt kein ID-Token, das die App prüft.
2. Die App öffnet die URL in `ASWebAuthenticationSession` (iOS, `ios/Makarra/App/AppLogin.swift:58`) bzw. im Custom Tab (Android, `android/app/src/main/kotlin/dev/stammkneipe/makarra/auth/Handoff.kt:9`). Kratos-Login und Hydra-Consent laufen in Ory Elements ([#81](https://github.com/stammkneipe-dev/makarra/issues/81)).
3. Hydra leitet mit `code` und `state` auf das eigene URL-Schema zurück. `state` wird gegen den gespeicherten Wert geprüft.
4. Die App tauscht den Code bei `POST /oauth2/token` (`grant_type=authorization_code`, `code`, `code_verifier`, `client_id`, kein Secret) gegen Access- und Refresh-Token.
5. Jeder API-Aufruf geht mit `Authorization: Bearer <access>` an `/api/*`.
6. Vor Ablauf (oder bei `401`) erneuert die App über `grant_type=refresh_token`.
7. Abmelden: Refresh-Token bei `/oauth2/revoke` widerrufen (best effort), dann lokal löschen.

Die Apps sind öffentliche Clients ohne Secret. Der Worker ist nicht mehr Teil des Tokenaustauschs für Apps.

### Redirect-URI

Vorschlag `makarra://auth/oauth`, damit der heutige Handoff-Pfad `makarra://auth/finish` unverändert weiterläuft. Das Schema-Risiko ist dasselbe wie in `docs/decisions/ADR-004-app-login.md`: Ein fremder Prozess kann den Code abfangen, aber ohne `code_verifier` nicht einlösen. Universal Links bzw. App Links bleiben eine spätere Verbesserung, wie dort festgehalten.

### Lebensdauer, Rotation, Erneuerung

| Wert          | Vorschlag                          | Begründung                                                        |
| ------------- | ---------------------------------- | ----------------------------------------------------------------- |
| Access-Token  | 15 Minuten                         | Kurzes Widerrufsfenster; die Obergrenze bestimmt den Offline-Fall |
| Refresh-Token | 30 Tage, gleitend                  | Nutzer soll nicht jede Woche neu anmelden                         |
| Rotation      | bei jeder Nutzung, Reuse Detection | Gestohlenes Refresh-Token wird beim zweiten Gebrauch ungültig     |
| Leeway Server | 60 Sekunden                        | `exp`, `nbf`, `iat`                                               |

Erneuerung passiert bei App-Start/Vordergrund, vor einem Request mit Restlaufzeit unter 60 Sekunden und genau einmal nach `401`. Ein Single-Flight (iOS `actor`, Android `Mutex` wie in `Session.kt:91`) verhindert parallele Refreshes. Gespeichert wird `expiresAt` aus der Token-Antwort; die Geräteuhr entscheidet nur über proaktives Erneuern, der `401` ist die Wahrheit.

Offline: Ein Refresh braucht Netz. Nach Ablauf des Access-Tokens schlagen API-Aufrufe fehl, die App öffnet aber weiter im Offline-Zustand (`ios/Makarra/App/LoginState.swift:88`, `Session.kt:116`). Das ist eine Verschlechterung gegenüber dem heutigen `ft_` ohne Ablauf und muss in der Entscheidung bewusst akzeptiert oder über eine längere Access-TTL gemildert werden. Es gibt heute keinen iOS-Outbox; Android hat einen (`android/core/data/src/main/kotlin/dev/stammkneipe/makarra/data/OutboxFlusher.kt`).

### Speicherung

- **iOS:** Ein Keychain-Item mit versioniertem JSON `{v, access, refresh, expiresAt, issuer, clientId}` statt eines nackten Strings. Gleiche Attribute wie heute (`ios/Makarra/Services/TokenStore.swift:55`), keine Access-Group, kein Widget-/Watch-Zugriff. `TokenSource` bleibt die Schnittstelle; ein Refresher davor liefert den gültigen Access-Token. Ein alter gespeicherter `ft_`/`stk_`-Wert wird weiter gelesen (Migration ohne Zwangs-Logout).
- **Android:** `KeystoreTokenStore` speichert künftig dasselbe versionierte JSON im bestehenden AES-GCM-File (`KeystoreTokenStore.kt:44`). Der Key-Alias bleibt. `TokenShape` prüft weiterhin nur eingefügte `ft_`/`stk_`-Werte (`android/app/src/main/kotlin/dev/stammkneipe/makarra/auth/TokenShape.kt:10`); ein gespeichertes Session-JSON ist kein Bearer.
- Beide Stores löschen bei `401` (nach einem Refresh-Versuch) wie heute. Tokens werden nie geloggt; der Worker loggt nur Pfade (`src/identity-gate.ts:33`).

## Worker: JWT-Prüfung

Neues Modul, Vorschlag `src/hydra-jwt.ts` (Prüfung) und `src/jwks.ts` (Schlüssel holen und cachen).

- **JWKS:** `jwks_uri` aus der Discovery des `OIDC_ORY_ISSUER` oder fest `/.well-known/jwks.json`. Modul-Cache pro Isolate mit `max-age` aus der Antwort, Refetch nur bei unbekannter `kid` mit Single-Flight und Cooldown. Timeout 5 Sekunden. Fällt der Abruf aus und ist kein Schlüssel gecacht: `unavailable` → `503`, nie `401` (gleiche Regel wie `src/identity-gate.ts:3`).
- **Signatur:** Nur `RS256` (Hydra-Standard), `alg`-Allowlist, `kid` Pflicht. Kein `none`, kein `HS*`.
- **Claims:** `iss === OIDC_ORY_ISSUER`, `aud` enthält `makarra-api`, `exp`/`nbf`/`iat` mit Leeway, `scope` enthält `makarra.api`, `sub` nicht leer. `typ` nur prüfen, wenn Hydra es setzt.
- **Mapping:** `findIdentity(db, issuer, sub)` (`src/db/users.ts:139`). Unbekannt → `401`. Im Bearer-Pfad wird nie ein Konto angelegt, anders als im Login (`src/identity.ts:104`).
- **Einbau:** In `bearerAuth`/`apiKeyAuth` zuerst die Präfixe `ft_`/`stk_`, dann ein kompakter JWT (drei Segmente). MCP-OAuth-Tokens sind `userId:grantId:secret` und kollidieren nicht (`src/worker.ts:28`).
- **Keine neue Abhängigkeit:** Web Crypto (`crypto.subtle.importKey` mit JWK, `verify`) plus Zod reicht. `jose` wäre eine neue Laufzeitbibliothek und bräuchte einen ADR plus Zeile in `docs/dependencies.md` (`AGENTS.md`).

Ehrliche Einschränkung: Die Signaturprüfung ist zustandslos, das `sub`-Mapping ist eine indizierte D1-Lesung pro Request. Der Vorteil „kein D1-Lookup" gilt also nur gegenüber Talos, nicht vollständig. Ein Isolate-Cache (60 Sekunden) ist optional; er verzögert Kontolöschungen um seine TTL.

### Audience und Scopes

- `aud` `makarra-api`: in Hydra am Client erlauben und beim Authorize-Request anfordern. Ob OSS das für öffentliche Clients zuverlässig in den Access-Token schreibt, ist früh zu prüfen. Fallback: `client_id`-Claim plus Scope, falls `aud` nicht konfigurierbar ist.
- `openid` für den Login, `offline_access` für das Refresh-Token, `makarra.api` für die Ressource. Ein Scope für alle App-Routen reicht; feinere Scopes (read/write) sind eine spätere Entscheidung. Keto regelt Freigaben, nicht Scopes.
- Die Apps dürfen keinen `makarra-web`-Client und kein Secret benutzen.

## Widerruf und Abmelden

Ein JWT ist bis `exp` nicht widerrufbar. Die Begrenzung ist die Access-TTL.

- **App-Abmeldung:** Refresh-Token widerrufen (public client: `client_id` im Body), Access-Token lokal löschen, Session-JSON entfernen. Der Access-Token lebt höchstens bis `exp`.
- **Kontolöschung:** Die `auth_identities`-Zeile fällt mit der Kaskade weg (`docs/decisions/ADR-002-oidc-multi-user.md`). `findIdentity` findet nichts mehr, jeder weitere API-Aufruf ist `401`, obwohl Hydra noch ein gültiges Token ausstellen könnte. Zusätzlich best effort widerrufen.
- **Sperre/deaktivierte Kratos-Identität:** Das Mapping bleibt, der Token funktioniert bis `exp`. Optionen: TTL akzeptieren und Hydra-Session serverseitig beenden, oder eine D1-Denylist pro `sub` (wieder eine D1-Lesung). Vorschlag: TTL plus Admin-Widerruf, Denylist erst bei echtem Bedarf.
- **Dashboard-Abmeldung:** betrifft nur `ft_session`; App-Tokens bleiben. „Alle Geräte abmelden" wäre eine Hydra-Admin-Operation durch das Identity-Gate und ist eigene Arbeit.

## Koexistenz und Migration

`ft_` und `stk_` bleiben dauerhaft für API-Keys, Coach-Agent und MCP (`docs/decisions/ADR-015-ory-identity.md:23`). Die App-Umstellung ersetzt nur den App-Handoff.

- **Worker-Flag** `APP_JWT_AUTH=off|shadow|on` (normale Var, kein Secret). `shadow` prüft das JWT und loggt nur Abweichungen, authentifiziert aber weiter über den alten Pfad.
- **Alte App-Builds** nutzen weiter `client=ios|android`, Handoff und Exchange. Die Routen bleiben, bis eine Mindestversion erreicht ist.
- **Neue Builds** versuchen den direkten Hydra-Flow und fallen bei Fehler auf den Handoff zurück (pädagogischer Übergang).
- **Rollback:** Flag `off`, alte Tokens unberührt.
- **Daten:** Für v1 keine neue Tabelle nötig. Optional später `jwt_denylist` oder ein Isolate-Cache.
- **OpenAPI:** `bearerAuth` beschreibt weiterhin den Header; `bearerFormat` wird `opaque or JWT`, kein neues Security-Schema.
- **Reihenfolge:** Hydra-Konfiguration im Repo `henrysachs/identity` (eigener PR, nicht hier), dann Worker-Verifier, dann Apps. Keine Prod-Änderung ohne Henrys Freigabe.

## Keto-Rolle

Keto bleibt aus dem Bearer-Pfad. Es beantwortet nur Freigaben auf fremde Daten (`src/keto.ts:6`), mit Makarra-`user_id` als Objekt und `viewers` als Relation.

Rollen gehören nicht in JWT-Claims: Ein Claim überlebt einen Widerruf bis `exp`, eine Keto-`check`-Antwort nicht. Wenn später eine Rolle (z. B. Admin, Support) nötig ist, entscheidet Keto sie serverseitig im Worker, nicht das Token. Das `sub` aus dem JWT wird ausschließlich auf den Makarra-`user_id` abgebildet, die Kratos-Identität taucht in Keto-Tupeln nicht auf.

## Risiken

| Risiko                              | Wirkung                              | Gegenmaßnahme                                                    |
| ----------------------------------- | ------------------------------------ | ---------------------------------------------------------------- |
| Hydra auf JWT umstellen             | betrifft alle Apps derselben Instanz | eigene Änderung im Identity-Repo, mit anderen Clients abgestimmt |
| Kein Widerruf bis `exp`             | gesperrtes Konto arbeitet weiter     | kurze TTL, Admin-Session-Widerruf, Kontolöschung über Mapping    |
| Refresh-Token-Diebstahl             | dauerhafter Zugriff                  | Rotation, Reuse Detection, Keychain/Keystore, kein Log           |
| Offline-Regression                  | nach TTL keine API-Aufrufe ohne Netz | bewusst entscheiden; längere TTL oder Outbox                     |
| Uhrzeit auf dem Gerät               | falsches proaktives Refresh          | `401` als Wahrheit, `expiresAt` aus der Antwort                  |
| D1-Mapping pro Request              | kein vollständig zustandsloser Pfad  | akzeptieren oder kurzer Isolate-Cache                            |
| `aud`/Scope nicht wie erwartet      | Verifier passt nicht zu Hydra        | früh gegen echte Hydra-Konfiguration testen                      |
| Custom Scheme abgefangen            | Code landet bei fremder App          | PKCE, `state`, kurze Code-Lebensdauer                            |
| Zwei Prozesse erneuern gleichzeitig | Rotation verliert ein Token          | Single-Flight; Widgets/Watch haben keinen Token                  |
| Altes Keychain-Item                 | Update meldet Nutzer aus             | alten `ft_`/`stk_`-Wert weiter lesen                             |

## Phasenplan

0. **Entscheidungen festhalten** (dieser Entwurf → ADR): TTLs, Rotation, Audience, Redirect-URI, Offline-Verhalten, Denylist ja/nein.
1. **Identity-Repo** (eigener PR, außerhalb dieses Repos): `strategies.access_token: jwt`, öffentliche Clients `makarra-ios`/`makarra-android`, Redirect-URIs, erlaubte Scopes/Audience, TTLs, Rotation, Consent-UI.
2. **Worker-Verifier:** `src/jwks.ts`, `src/hydra-jwt.ts`, Einbau in `src/bearer.ts`, Flag `off`. Tests gegen den lokalen OIDC-Provider, der Access-Tokens mit `aud`/`scope` signiert (`test/oidc-provider.ts`). `mise run check` grün.
3. **Shadow-Modus** in Produktion nach Henrys Freigabe: nur Beobachtung, keine Verhaltensänderung.
4. **iOS-Client:** Token-Endpoint, PKCE, Refresh, Session-JSON im Keychain, alter Token weiter lesbar. Unit-Tests mit Stub-Transport.
5. **Android-Client:** dasselbe auf `Session`/`KeystoreTokenStore`, Single-Flight, Outbox-Zusammenspiel.
6. **Rollout:** Beta-Builds, dann `APP_JWT_AUTH=on`; Handoff bleibt Fallback.
7. **Aufräumen:** Handoff für Apps erst nach Mindestversion entfernen; OpenAPI und `docs/ios/plan.md`/`docs/android/PLAN.md` nachziehen.

Jede Phase ist ein eigener PR. Dieser PR enthält nur das Design.

## Offene Fragen

1. Access-TTL 15 oder 60 Minuten; wie lange darf Offline-Schreiben scheitern?
2. Refresh-TTL und Rotationseinstellung in der gepinnten Hydra-Version?
3. Kann Hydra OSS `aud=makarra-api` und einen Custom-Scope in Access-Tokens öffentlicher Clients schreiben?
4. Ist der Access-Token-`sub` identisch mit dem Kratos-Identity-ID, die heute in `auth_identities.subject` steht?
5. Eigene Clients pro Plattform oder ein gemeinsamer nativer Client?
6. `makarra://auth/oauth` jetzt, oder sofort Universal/App Links?
7. Denylist für Sperren, oder reicht TTL plus Admin-Widerruf?
8. Wer widerruft Refresh-Tokens bei Kontolöschung, und ist die Hydra-Admin-API über das Gate erreichbar?
9. AppAuth (Android-Bibliothek) oder handgeschriebener Client? iOS verbietet Drittpakete ohne ADR (`docs/decisions/ADR-003-ios-client.md`).
10. Wann wird `client=ios|android` im Handoff abgeschaltet?

## Evidenz

- Worker: `src/bearer.ts`, `src/oidc.ts`, `src/identity.ts`, `src/db/users.ts`, `src/routes/app-login.ts`, `src/routes/login-finish.ts`, `src/worker.ts`, `src/identity-gate.ts`, `src/keto.ts`, `wrangler.jsonc`
- iOS: `ios/Makarra/App/AppLogin.swift`, `ios/Makarra/App/LoginState.swift`, `ios/Makarra/Services/APIClient.swift`, `ios/Makarra/Services/TokenStore.swift`, `ios/Shared/AppIdentifiers.swift`, `docs/ios/plan.md` (Abschnitt 2)
- Android: `android/app/src/main/kotlin/dev/stammkneipe/makarra/auth/*.kt`, `android/core/data/src/main/kotlin/dev/stammkneipe/makarra/data/KeystoreTokenStore.kt`, `docs/android/PLAN.md`
- Entscheidungen: `docs/decisions/ADR-002-oidc-multi-user.md`, `ADR-003-ios-client.md`, `ADR-004-app-login.md`, `ADR-015-ory-identity.md`, `ADR-023-android-auth.md`
- Tests: `test/oidc-provider.ts`, `test/auth.spec.ts`

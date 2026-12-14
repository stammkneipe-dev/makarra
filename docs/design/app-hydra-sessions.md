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
   `client_id=makarra-ios|makarra-android`, `redirect_uri=https://makarra.stammkneipe.dev/auth/app/oauth`,
   `response_type=code`, `scope=offline_access makarra.api`,
   `audience=makarra-api`, `code_challenge_method=S256`, `code_challenge`, `state`.
   Kein `openid`: Die App prüft kein ID-Token, also stellt Hydra keins aus, und es gibt nichts, was die App speichern oder loggen könnte. Ohne ID-Token entfällt `nonce`.
2. Die App öffnet die URL in `ASWebAuthenticationSession` (iOS, `ios/Makarra/App/AppLogin.swift:58`) bzw. im Custom Tab (Android, `android/app/src/main/kotlin/dev/stammkneipe/makarra/auth/Handoff.kt:9`). Kratos-Login läuft in Ory Elements, der Hydra-Consent in der eigenen Next.js-UI (`identity/ui`).
3. Hydra leitet mit `code` und `state` auf die https-Redirect-URI zurück; das Betriebssystem liefert sie an die App (siehe [Redirect-URI](#redirect-uri)). `state` wird gegen den gespeicherten Wert geprüft.
4. Die App tauscht den Code bei `POST /oauth2/token`:
   `grant_type=authorization_code`, `code`, `code_verifier`, `client_id`, `redirect_uri=https://makarra.stammkneipe.dev/auth/app/oauth`.
   `redirect_uri` ist Pflicht, weil Schritt 1 eine gesendet hat (Fosite `flow_authorize_code_token.go:79-81`, sonst `invalid_grant`). Kein Secret.
5. Jeder API-Aufruf geht mit `Authorization: Bearer <access>` an `/api/*`.
6. Erneuern: `grant_type=refresh_token`, `refresh_token`, `client_id` (sonst nichts).
7. Abmelden: Refresh-Token bei `/oauth2/revoke` widerrufen (best effort), dann lokal löschen.

Die Apps sind öffentliche Clients ohne Secret. Der Worker ist für Apps nicht mehr Teil des Tokenaustauschs.

### Redirect-URI

Regel: **Die App-Clients haben genau eine Redirect-URI, `https://makarra.stammkneipe.dev/auth/app/oauth`, die das Betriebssystem nur an die signierte Makarra-App ausliefert.** Kein eigenes URL-Schema für die neuen Clients. Der Handoff-Pfad `makarra://auth/finish` bleibt für alte Builds unverändert (`AndroidManifest.xml:41-50`, `Handoff.kt:9-13`), bis Q10 ihn abschaltet. Grundlage: RFC 8252 §7.2 und §8.6; ADR-004 hatte Universal Links für den Zeitpunkt vorgesehen, an dem die App öffentlich wird (`docs/decisions/ADR-004-app-login.md`, „Abgelehnt"). Die Plattformen erlauben es: iOS-Ziel 26.0 (`ios/project.yml:5`), Android `minSdk = 34` (`android/app/build.gradle.kts:26`).

**Domain:** `makarra.stammkneipe.dev`, die einzige Custom Domain des Workers (`wrangler.jsonc`, `routes`). Nicht `auth.stammkneipe.dev`: Die Domain gehört Hydra und Ory, und eine Verknüpfung dort würde jede stammkneipe-App betreffen.

**iOS:**

- Entitlement `com.apple.developer.associated-domains` mit `webcredentials:makarra.stammkneipe.dev` und `applinks:makarra.stammkneipe.dev` in `ios/Makarra/Support/Makarra.entitlements` (heute nur HealthKit und App Group).
- `ASWebAuthenticationSession(url:callback: .https(host: "makarra.stammkneipe.dev", path: "/auth/app/oauth"))` statt `.customScheme` (`ios/Makarra/App/AppLogin.swift:79`). `.https` verlangt die `webcredentials`-Verknüpfung; ohne sie startet die Session nicht.
- App-ID `NFA76YYT27.dev.stammkneipe.makarra` (Team `ios/project.yml:14`, Bundle `:43`). Widgets und Watch bekommen keine Verknüpfung.

**Android:**

- Login über Auth Tab (`AuthTabIntent.launch(launcher, authorizeUri, host, path)`, `androidx.browser` 1.10.0 ist schon im Katalog, `android/gradle/libs.versions.toml:21`). Chrome prüft vor der Rückgabe die Digital Asset Links und liefert das Ergebnis per Callback, nicht per Intent; `RESULT_VERIFICATION_FAILED` ist ein Login-Fehler, kein Fallback auf ein Schema.
- Für Browser ohne Auth Tab fällt `AuthTabIntent` auf einen Custom Tab zurück. Dafür bekommt `MakarraActivity` einen zweiten `VIEW`-Filter mit `android:autoVerify="true"`, `scheme="https"`, `host="makarra.stammkneipe.dev"`, `path="/auth/app/oauth"` (`AndroidManifest.xml:32-51`). Ein nicht verifizierter Link öffnet den Browser, nicht die App.
- Package `dev.stammkneipe.makarra` (`android/app/build.gradle.kts:25`), ohne Debug-Suffix.

**Worker liefert beide Dateien**, als Route in einem neuen Modul `src/routes/app-links.ts`, nicht als Static Asset: `public/_headers` setzt global `Cache-Control: public, max-age=86400` (`public/_headers:2`), und die Inhalte hängen an der Umgebung.

| Pfad                                      | Content-Type       | Inhalt                                                                                                                                                                                 |
| ----------------------------------------- | ------------------ | -------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| `/.well-known/apple-app-site-association` | `application/json` | `{"webcredentials":{"apps":["NFA76YYT27.dev.stammkneipe.makarra"]},"applinks":{"details":[{"appIDs":["NFA76YYT27.dev.stammkneipe.makarra"],"components":[{"/":"/auth/app/oauth"}]}]}}` |
| `/.well-known/assetlinks.json`            | `application/json` | `[{"relation":["delegate_permission/common.handle_all_urls"],"target":{"namespace":"android_app","package_name":"dev.stammkneipe.makarra","sha256_cert_fingerprints":[…]}}]`           |

Regeln für beide: `200` ohne Redirect (Apple und Google folgen keinem), keine Cookie- oder Auth-Prüfung, `Cache-Control: public, max-age=3600`, keine Dateiendung beim AASA. Die `applinks`-Komponente nennt nur `/auth/app/oauth`, damit kein anderer Worker-Pfad die App öffnet.

**Android-Fingerprints** (`sha256_cert_fingerprints`, Doppelpunkt-Hex in Großbuchstaben), als Var `ANDROID_CERT_SHA256` (kommagetrennt, kein Secret; Fingerprints sind öffentlich):

| Schlüssel            | Fingerprint                                                                                       | Wo                           |
| -------------------- | ------------------------------------------------------------------------------------------------- | ---------------------------- |
| Release (Upload-Key) | `4D:84:C2:AD:92:57:9F:DA:B2:A0:31:A8:A9:0B:CF:B8:C5:C4:DA:82:51:F9:CD:7E:B0:F7:7B:47:68:1C:D2:9B` | Prod                         |
| Play App Signing     | aus der Play Console, sobald die App über Play verteilt wird                                      | Prod, zusätzlich zum Release |
| Debug                | Fingerprint des lokalen Debug-Keystores                                                           | nur Nicht-Prod-Deployments   |

Der Debug-Fingerprint steht nie in der Prod-Konfiguration (`wrangler.jsonc`): Der Debug-Keystore liegt ungeschützt auf dem Entwicklerrechner. Prod hat heute keine zweite Umgebung (`wrangler.jsonc` hat keinen `env`-Block), und die Verifikation braucht eine öffentlich erreichbare https-Domain. Bis ein Dev-Deployment existiert, melden sich Debug-Builds per API-Key-Paste an; Unit-Tests der Login-Strecke laufen über die Seams (iOS `WebAuthenticator`, `AppLogin.swift:50-54`; Android ein injizierter Auth-Tab-Launcher).

**Hydra:** `redirect_uris: ["https://makarra.stammkneipe.dev/auth/app/oauth"]` für `makarra-ios` und `makarra-android`, je genau ein Eintrag, nur `https`. Fosite vergleicht exakt; eine zweite, breitere URI wird nie registriert, auch nicht lokal. Ein Code ist 10 Minuten gültig (`ttl.auth_code`, `identity/config/hydra/hydra.yaml:68`) und nur mit dem `code_verifier` einlösbar.

**Worker-Fallback-Seite** `GET /auth/app/oauth`: Öffnet ein Browser die URL statt der App (App nicht installiert, Verknüpfung noch nicht geladen), zeigt der Worker eine statische Seite „In der Makarra-App öffnen" ohne `code` im HTML, mit `Cache-Control: no-store` und `Referrer-Policy: no-referrer`. Er löst den Code nie ein und loggt die Query nicht.

**Callback-Regeln in beiden Apps:** Ein Callback zählt nur, solange ein Login läuft; `state` wird zeitkonstant verglichen; das ausstehende Paar `(state, code_verifier)` ist einmalig und wird bei jedem Callback gelöscht, auch bei `error`. Android hält das Paar über einen Prozess-Neustart hinweg (Custom Tabs überleben den Prozess oft); während `SignedIn`/`Offline` werden Callbacks ignoriert wie heute (`Session.kt:139`).

### Consent

Regel: **Consent wird nur übersprungen, wenn der Client vertraulich ist oder jede seiner Redirect-URIs `https` auf einer verifizierten App-Domain ist.** Für alle anderen Clients zeigt die Consent-UI den Bildschirm mit Client-Namen, auch bei `skip_consent` oder `first_party`. Das entspricht Hydras eigener Regel für öffentliche Clients (v26.2.0 `consent/strategy_default.go`, RFC 8252 §8.6), die die UI heute über `isFirstParty` übergeht (`identity/ui/lib/consent.ts:12-23`, `identity/ui/app/consent/page.tsx:27`).

Umsetzung im Identity-Repo:

- `isFirstParty(request)` gibt für einen Client mit `token_endpoint_auth_method: none` nur dann `true` zurück, wenn jede URI in `client.redirect_uris` mit `https://` beginnt und ihr Host in einer festen Allowlist steht (`makarra.stammkneipe.dev`). Die Allowlist ist Code, keine Client-Metadaten.
- `request.skip === true` (gemerkter Consent) gilt für öffentliche Clients nur unter derselben Bedingung.
- Die neuen Clients bekommen `skip_consent: true` und `metadata.first_party: true` wie `makarra-web` (`identity/deploy/clients/makarra-web.json:10-11`); die Regel oben macht das sicher, weil ihre einzige Redirect-URI die verifizierte https-URI ist.

`makarra.api` bekommt einen Eintrag in `scopeText` (`identity/ui/lib/consent.ts:69`), damit ein angezeigter Consent keine rohe Scope-Zeichenkette zeigt.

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

| Auslöser                                                                                                     | Beispiele                                                                           |
| ------------------------------------------------------------------------------------------------------------ | ----------------------------------------------------------------------------------- |
| Token-Endpoint antwortet beim Refresh `invalid_grant` oder `invalid_client`                                  | Refresh 720h ungenutzt, Familie widerrufen, Consent widerrufen, Client neu angelegt |
| `401` auf einen Access-Token, für den kein Refresh-Token existiert                                           | Legacy-`ft_`/`stk_` widerrufen oder Konto anderswo gelöscht                         |
| `401` mit Widerrufs-`details.reason` (`app_sessions_revoked`, `session_predates_account`) nach einem Refresh | „Alle App-Anmeldungen abmelden", Notfall-Hebel, Konto neu angelegt                  |

Kontofälle (`403 no_account`, `403 account_disabled`) sind kein Sitzungsende: Der Token gilt, das Konto fehlt oder ist gesperrt (siehe [Antworten des Verifiers](#antworten-des-verifiers)). Die Daten bleiben in beiden Fällen.

Der `code` bleibt `unauthorized`; die Unterscheidung steht wie bei `identity_unavailable` in `details.reason` (`src/http.ts:15-22`), damit installierte Builds keinen neuen Code kennen müssen.

Kein Übergang, sondern Wiederholen (`Retry`/`.transport`): Netzfehler, `5xx`, `503 unavailable`, Token-Endpoint nicht erreichbar, und ein `401` direkt nach einem erfolgreichen Refresh ohne Widerrufs-`reason`. Ein Hydra-`200` belegt, dass die Familie lebt; ein `401` darauf ist ein Server- oder Konfigurationsfehler und wird geloggt, nicht als Sitzungsende behandelt.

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
4. **Neues `ApiFailure.ReauthRequired`** (`Ports.kt:262`). `call` wirft es bei `Rejected`, bei einem `401` auf einen Legacy-Token ohne Refresh-Token und bei einem `401` mit Widerrufs-`details.reason` nach dem Retry. Ein `401` nach erfolgreichem Refresh ohne Widerrufs-`reason` wird `ApiFailure.Unavailable(null)` und geloggt.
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
3. **Neuer Fall `APIError.reauthRequired`** (`ios/Makarra/Models/ErrorBody.swift:37-57`), additiv, für dieselben drei Auslöser wie `ApiFailure.ReauthRequired`. Ein `401` nach erfolgreichem Refresh ohne Widerrufs-`reason` wird `.transport`, geloggt.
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
- **Client:** `client_id` ist Pflicht und muss exakt in `APP_JWT_CLIENTS` stehen (Var, Default `makarra-ios,makarra-android`). Hydra v26.2.0 schreibt `client_id` in jedes JWT-Access-Token und behandelt ihn als reservierten Claim, den Consent-Extras nicht überschreiben (`oauth2/session.go`, `GetJWTClaims`). Fehlt er oder steht ein anderer Client darin → `401`. Damit gilt der App-Pfad nur für die beiden App-Clients, auch wenn später ein weiterer Client `makarra-api` in seine Audience-Allowlist bekommt.
- **Token-Art:** `aud` ∋ `makarra-api`, `scp` ∋ `makarra.api` und `client_id` ∈ `APP_JWT_CLIENTS` zusammen trennen App-Access-Tokens von ID-Tokens und allen anderen JWTs aus derselben JWKS. ID-Tokens tragen `aud = [client_id]` und kein `scp` (Fosite `handler.go:1444`). `typ` wird nicht verlangt; Hydra setzt kein `at+jwt`.
- **Format:** genau drei Segmente, striktes base64url, Header und Payload per Zod gelesen, Länge vor jeder Kryptografie auf 8 KB begrenzt. `alg` ist im Code fest `RS256`, nie aus dem Header gelesen; `jku`, `x5u`, `jwk`, `x5c` werden ignoriert, `crit` wird abgelehnt. `exp` ist Pflicht, und `exp - iat <= 3600 + 60`, damit eine falsch konfigurierte Lifespan sichtbar scheitert.
- **Kontogeneration:** `ext.consent_at` (Unix-Sekunden) ist Pflicht; fehlt er → `401` `invalid_token`. Ist `consent_at < auth_identities.linked_at - 60` → `401`, `details.reason: "session_predates_account"`. Begründung und Herkunft: [Kontogeneration](#kontogeneration).
- **Konto-Zuordnung:** Neue Lesung `findBearerUser(db, issuer, sub)` in `src/db/users.ts`, eine indizierte Abfrage `auth_identities JOIN users`, Ergebnis als Union `{kind:"user", userId, linkedAt, disabledAt, appSessionsRevokedAt} | {kind:"unknown"}`. `findIdentity` (`src/db/users.ts:139-153`) bleibt unverändert für den Login (`src/identity.ts:93`, `:116`); der Login prüft `disabled_at` selbst (siehe [Sperre](#sperre-alle-zugänge)). Im Bearer-Pfad wird nie ein Konto angelegt.

### Antworten des Verifiers

Die Apps verzweigen nur über Status und `details.reason`. Der Vertrag:

| Fall                                                                                            | Antwort                                                                        | App                                                                |
| ----------------------------------------------------------------------------------------------- | ------------------------------------------------------------------------------ | ------------------------------------------------------------------ |
| Token ungültig: `exp`, Signatur, `iss`, `aud`, `scp`, `client_id`, `kid` fehlt im frischen Satz | `401` + `WWW-Authenticate: Bearer error="invalid_token"`                       | einmal Refresh, einmal Retry                                       |
| Token älter als ein Widerruf: `APP_JWT_NOT_BEFORE`, `app_sessions_revoked_at`, Kontogeneration  | `401`, `details.reason` `app_sessions_revoked` oder `session_predates_account` | nach Refresh `reauthRequired`                                      |
| `sub` ohne Makarra-Konto                                                                        | `403` `forbidden`, `details.reason: "no_account"`                              | Kontoseite (siehe [Erste Anmeldung](#erste-anmeldung-aus-der-app)) |
| Konto gesperrt (`disabled_at`)                                                                  | `403` `forbidden`, `details.reason: "account_disabled"`                        | „Konto gesperrt", Outbox hält, kein Retry                          |
| Prüfung gerade nicht möglich                                                                    | `503` + `Retry-After`                                                          | wiederholen                                                        |

`403` statt `401` für Kontofälle: Der Token ist gültig, ein Refresh ändert nichts, und ein `401` würde einen Refresh-Kreis auslösen. Installierte Builds senden keine JWTs, sie sehen diese Antworten nie.

Neue Fehlerfälle in den Apps, additiv: Android `ApiFailure.AccountBlocked(reason: AccountBlock)` mit `enum class AccountBlock { NoAccount, Disabled }` (`Ports.kt:262`), gebaut in `failure()` aus `403` + `details.reason` (`OkHttpMakarraApi.kt:406-419`); `outcomeOf` → `RowOutcome.Hold`. iOS `APIError.accountBlocked(AccountBlock)` in `APIError.init(_:)` (`ios/Makarra/Models/ErrorBody.swift:65-75`). Ein `403` ohne diese `reason` bleibt `Forbidden`/`.forbidden` wie heute (Tier, ADR-018).

### Erste Anmeldung aus der App

Regel: **Makarra-Konten entstehen nur im Worker-Login, mit denselben Prüfungen wie im Web.** Der App-Flow läuft an Hydra direkt und erreicht den Worker erst mit dem ersten `/api/*`-Aufruf. Ein `sub` ohne Konto bekommt `403 no_account`; die App führt dann einen einmaligen Kontoschritt im Worker aus.

Ablauf:

1. Nach dem Code-Tausch ruft die App `GET /api/profile`. `403 no_account` → Android `SessionState.AccountMissing`, iOS `LoginState.State.accountMissing`. Das Session-JSON bleibt `Active`; lokale Daten bleiben.
2. Die App öffnet im selben Login-Browser (`ASWebAuthenticationSession` nicht ephemeral, `AppLogin.swift:88`; Auth Tab teilt die Chrome-Cookies) `https://makarra.stammkneipe.dev/auth/oidc/ory/start?client=app_account`, Callback `https://makarra.stammkneipe.dev/auth/app/account-ready`. Die Ory-Session aus dem gerade beendeten Login macht den Schritt meist zu einem Tipp (in Phase 3 auf beiden Plattformen belegen).
3. Der Worker führt den bestehenden Login unverändert aus (`completeCallback`, `src/routes/login-callback.ts:21-56`): Browserbindung über `stateBoundToBrowser` (`:33`), einmalige Transaktion (`:38`), verifiziertes ID-Token des vertraulichen `makarra-web`-Clients (`:43`, `src/oidc.ts:252`), dann `resolveUserIdentity` (`src/identity.ts:87-108`):
   - bekannte Identität → Konto;
   - `requireEmailVerified` und `email_verified !== true` → Abbruch `email_not_verified` (`src/identity.ts:97-101`; `email_verified` kommt nur aus der verifizierten Kratos-Adresse, `identity/ui/lib/consent.ts:25-34`);
   - Legacy-Übernahme nach ADR-015 über `takeOverLegacy` (`src/identity.ts:48-81`): nur mit verifizierter E-Mail (`:54`), nur bei genau einem nicht verknüpften Treffer (`:60-70`);
   - sonst Bestätigungsseite „Neues Konto anlegen" (`askBeforeSignup`, `src/routes/signup.ts:24-51`), `POST /auth/signup` → `confirmSignup` (`src/identity.ts:110-125`).
4. `finishLogin` (`src/routes/login-finish.ts:22-54`) bekommt einen Zweig `app_account`: kein Session-Cookie, kein Handoff-Code, kein Credential; `302` auf `/auth/app/account-ready`. Abbrüche mit bekanntem Client gehen auf `/auth/app/account-ready?error=<reason>` statt `/login?error=…` (`src/http.ts:62-72`). Abbrüche vor dem Lesen der Transaktion (`state`, `expired`) bleiben bei `/login?error=…`; die App sieht dann einen abgebrochenen Schritt und bietet ihn erneut an.
5. Die App startet danach genau einen neuen Authorize-Flow (über die Ory-Session ohne Eingabe), weil der erste Token vor dem Konto ausgestellt wurde (siehe [Kontogeneration](#kontogeneration)), und ruft `GET /api/profile`. Erfolg → `signedIn`, `account_id` speichern (Regeln aus [Sitzungsende ohne Datenverlust](#sitzungsende-ohne-datenverlust)). Weiter `403 no_account` → Meldung „Anmeldung und Konto passen nicht zusammen", Login erneut anbieten; keine Schleife.

Daten: `client=app_account` kommt in `loginClientSchema` (`src/schemas.ts:10`); eine Migration baut `login_transactions.client` und `pending_signups.client` mit dem neuen Wert neu, wie `migrations/0027_android_login_client.sql`. `pending_signups.client` trägt den Wert durch die Bestätigung (`src/routes/signup.ts:38`, `:71`). AASA-`components` und der Android-Filter nennen `/auth/app/account-ready` zusätzlich zu `/auth/app/oauth`.

### Kontogeneration

Regel: **Ein App-Token gilt nur für das Konto, das zum Zeitpunkt seines Consents mit `sub` verknüpft war.** Nach Löschung und Neuanlage mit demselben `sub` (die Kratos-Identität überlebt das Makarra-Konto) gelten weder alte JWTs noch Tokens aus alten Refresh-Ketten für das neue Konto.

Gewählt: **Generation über den Consent-Zeitpunkt**, kein Tombstone.

- Die Consent-UI setzt in `acceptConsent` zusätzlich `session.access_token = { consent_at: <Unix-Sekunden> }` (`identity/ui/lib/consent.ts:43-51`, heute nur `id_token`). Hydra spiegelt das als `ext.consent_at` in jedes Access-Token und übernimmt die Session bei jedem Refresh (Fosite `flow_refresh.go`, `SetSession(originalRequest.GetSession().Clone())`). Jedes Token einer Kette trägt also den Zeitpunkt ihres Consents.
- Der Worker vergleicht mit `auth_identities.linked_at` (`migrations/0001_init.sql:12`, gesetzt bei Kontoanlage `src/db/users.ts:173` und Legacy-Übernahme `src/db/legacy-link.ts:84`), gelesen in `findBearerUser`. Eine Neuanlage schreibt eine neue Zeile mit neuem `linked_at`; jede ältere Kette fällt durch.
- 60 Sekunden Toleranz gegen Uhrdrift zwischen Identity-Host und Worker. Der Kontoschritt aus [Erste Anmeldung](#erste-anmeldung-aus-der-app) startet deshalb einen neuen Authorize-Flow, statt den ersten Token weiter zu nutzen.

Warum kein Tombstone (`deleted_identities(issuer, subject_hash, deleted_at)` plus `iat <= deleted_at`): Ein Refresh stellt Tokens mit frischem `iat` aus, also träfe der Vergleich nur JWTs, die vor der Löschung ausgestellt wurden, nicht die Kette dahinter. Er bräuchte außerdem eine neue Tabelle mit einem Kennzeichen der gelöschten Person. Die Generation braucht keine neue Tabelle, behält nach der Löschung nichts über die Person und deckt beide Fälle ab. Sie kostet eine Zeile im Identity-Repo und macht `consent_at` zur Pflicht: Der Identity-PR muss live sein, bevor `APP_JWT_AUTH=on` geht.

Die Generation ergänzt den Hydra-Widerruf bei der Löschung ([Kontolöschung](#kontolöschung)); sie ersetzt ihn nicht. Der Widerruf beendet die Ketten bei Hydra, die Generation macht ihr Fortleben für den Worker wirkungslos. Dass Hydra v26.2.0 `ext.consent_at` über Refreshes trägt, belegt der Identity-Smoke (K9) vor dem Worker-PR.

### Einbau

- JWT nur in `bearerAuth` (`src/bearer.ts:92`), also für `/api/*` über `requireUser`. **Nicht** in `apiKeyAuth`: die Funktion wird auch von der MCP-Token-Validierung aufgerufen (`src/worker.ts:37`), und App-JWTs sollen `/mcp` nicht stillschweigend öffnen. `/mcp` bleibt bei `ft_`/`stk_`/MCP-OAuth, eigene Entscheidung später.
- Reihenfolge: zuerst Präfixe `ft_`/`stk_`, dann kompakter JWT (drei Segmente). MCP-OAuth-Tokens sind `userId:grantId:secret` und kollidieren nicht (`src/worker.ts:28`).
- Flag `APP_JWT_AUTH=off|on` (normale Var, kein Secret) und `APP_JWT_AUDIENCE=makarra-api`, `APP_JWT_SCOPE=makarra.api`, `APP_JWT_NOT_BEFORE` (Unix-Sekunden, leer = aus; siehe [Notfall: alle App-Sessions beenden](#notfall-alle-app-sessions-beenden)), `APP_JWT_CLIENTS=makarra-ios,makarra-android`. Eine leere oder unlesbare Client-Liste ist ein Konfigurationsfehler → `unavailable`, nie „alle Clients". `requireUser` reicht heute nur `DB` und Gate (`src/routes/training-support.ts:30`); die JWT-Konfiguration kommt als ein Objekt dazu, statt die Signatur um viele Einzelwerte zu erweitern.
- Keine neue Abhängigkeit: Web Crypto (`crypto.subtle.importKey` mit JWK, `verify`) plus Zod reicht, wie im Test-Provider (`test/oidc-provider.ts:113`). `jose` bräuchte einen ADR und eine Zeile in `docs/dependencies.md` (`AGENTS.md`).

Ehrliche Einschränkung: Die Signaturprüfung ist zustandslos, das `sub`-Mapping ist eine indizierte D1-Lesung pro Request. Der Vorteil „kein D1-Lookup" gilt nur gegenüber Talos, nicht vollständig. Kein Isolate-Cache für die Konto-Zuordnung: Die Lesung ist ein Primärschlüssel-Zugriff, und Sperre, Löschung und Widerruf sollen mit dem nächsten Request wirken.

### Audience und Scopes

- `audience=makarra-api` im Authorize-Request **und** `makarra-api` in der Audience-Allowlist der Clients. Beides ist Pflicht: die Consent-UI gewährt die angeforderte Audience (`identity/ui/lib/consent.ts:47`), und der Refresh validiert sie erneut gegen die Allowlist (Fosite `flow_refresh.go:105-107`).
- Kein RFC 8707 `resource=`: OSS v26.2.0 kann es nicht (`docs/decisions/ADR-015-ory-identity.md:35`). `audience` ist der Mechanismus dieser Version.
- Scopes: `openid` für den Login, `offline_access` für den Refresh-Token, `makarra.api` für die Ressource. Der Client-`scope`-String muss `makarra.api` enthalten; `strategies.scope: exact` heißt keine Hierarchie (`hydra.yaml:48`). Ein Scope für alle App-Routen reicht; feinere Scopes sind später.
- Die Apps dürfen weder den `makarra-web`-Client noch ein Secret benutzen.

## Widerruf und Abmelden

Ein JWT ist bis `exp` nicht widerrufbar. Die Begrenzung ist die Access-TTL.

- **App-Abmeldung (App besitzt es):** Refresh-Token bei `/oauth2/revoke` widerrufen (public client: `client_id` im Body, `token_endpoint_auth_method: none`; in Phase 1 gegen die Live-Instanz verifizieren), Access-Token lokal löschen, Session-JSON entfernen. Der Access-Token lebt höchstens bis `exp`. „Abmelden" beendet nicht die Ory-Anmeldung im Browser (`prefersEphemeralWebBrowserSession = false`, `AppLogin.swift:88`; Auth Tab teilt Chrome-Cookies); der nächste Login ist deshalb meist ein Tipp.
- **Worker-Widerruf (Worker besitzt es):** bei Kontolöschung und bei Sperre/Denylist widerruft der Worker über die Hydra-Admin-API die Consent-Sessions des Subjekts **je App-Client** (`DELETE …/sessions/consent?subject=<sub>&client=makarra-ios`, dann `client=makarra-android`). Kein Login-Session-Widerruf: Er widerruft keine Tokens und beendet die Kratos-Session nicht, würde aber das Subjekt aus jeder stammkneipe-App abmelden (Hydra v26.2.0 `RevokeSubjectLoginSession`, `persistence/sql/persister_consent.go`). Nie `all=true`: das träfe auch `makarra-web` und `stammkneipe-billing` (Hydra v26.2.0 `consent/handler.go`, `revokeOAuth2ConsentSessions`). Der Consent-Widerruf löscht die Refresh-Tokens des Clients, holt aber keine bereits ausgegebenen JWTs zurück; dafür sorgen `disabled_at`, `app_sessions_revoked_at` und die Kontogeneration im Verifier. Das Gate gibt nur `204` als Erfolg weiter; jede andere Antwort ist `unavailable` (Ablauf je Auslöser: [Kontolöschung](#kontolöschung), [Sperre](#sperre-alle-zugänge), „Alle App-Anmeldungen abmelden" unten).
- **„Alle App-Anmeldungen abmelden" (Nutzer besitzt es):** Ersatz für den heutigen Einzelwiderruf eines Geräte-Tokens (`src/dashboard/tokens.ts:33-38`, `src/routes/token-forms.ts:49`), der für JWT-Sessions entfällt, weil sie in keiner Token-Liste stehen. Ablauf:
  1. Dashboard-Formular `POST /app-sessions/revoke`, gleiche Cookie-Session und gleicher Formularschutz wie die Token-Formulare (`src/routes/token-forms.ts`).
  2. Der Worker ruft über die Gate-Route je App-Client einmal `DELETE consent?subject=<sub>&client=<id>` (`makarra-ios`, `makarra-android`). Der Aufruf ist idempotent.
  3. Erst nach zwei `2xx` setzt er `users.app_sessions_revoked_at = now` (Unix-Sekunden). Gate oder Hydra nicht erreichbar → `503`, nichts gesetzt, das Dashboard meldet „nicht abgemeldet, bitte erneut versuchen". Nie „erledigt" ohne beide Widerrufe.
  4. Der Verifier lehnt in derselben `findBearerUser`-Lesung jeden App-JWT mit `iat <= users.app_sessions_revoked_at` ab: `401`, `details.reason: "app_sessions_revoked"`. Die Sperre wirkt sofort, nicht erst nach `exp`.
  5. Jedes App-Gerät des Nutzers geht beim nächsten Aufruf nach `reauthRequired`: der Refresh scheitert mit `invalid_grant`, lokale Daten bleiben, ein Re-Login stellt die Session wieder her.

  Umfang: alle App-Geräte eines Nutzers, nicht ein einzelnes Gerät; Web-Login und API-Keys bleiben. Der Knopf beendet App-Anmeldungen, nicht die Ory-Anmeldung: ein Gerät mit gültiger Kratos-Session kann sich danach mit einem Tipp neu anmelden. Einzelgeräte-Widerruf ist eine spätere Option (Hydra v26.2.0 widerruft auch je `consent_request_id`).

- **Zugriffsweg für Hydra Admin:** Heute ist Hydra Admin (`:4445`) nirgends geroutet (`identity/compose.prod.yaml`; das Gate bedient nur Talos und Keto). Phase 1 legt im Identity-Repo einen engen Gate-Router an: `Host(gate.auth.stammkneipe.dev)`, `X-Identity-Gate`-Header, `identity-gate-mtls@file`, Pfad `/hydra-admin/oauth2/auth/sessions/consent` nur mit `DELETE`, per `ReplacePathRegex` auf `/admin/oauth2/auth/sessions/...` abgebildet, Service `identity-hydra:4445`. Der Worker nutzt die bestehende `IDENTITY_GATE`-mTLS-Bindung und `IDENTITY_GATE_SECRET`, kein neues Secret. Der Admin-Port bleibt sonst unerreichbar.

### Kontolöschung

Regel: **Der Hydra-Widerruf läuft vor `deleteUser`. Scheitert er, wird nichts gelöscht.** Heute löscht `DELETE /api/account` zuerst D1 und widerruft danach Talos und Keto best effort (`src/routes/account.ts:70-75`). Für Talos und Keto bleibt das richtig: Ein Talos-Key ohne D1-Nutzer bekommt `401` (`src/bearer.ts:72-73`), ein verwaistes Keto-Tupel gewährt nichts. Eine Hydra-Kette hängt dagegen an `sub`, und `sub` überlebt das Makarra-Konto.

Ablauf in `DELETE /api/account` (`src/routes/account.ts:51-78`):

1. Body und E-Mail prüfen wie heute (`:53-68`).
2. Subjekt lesen: `findOryIdentityId(db, OIDC_ORY_ISSUER, userId)` (`src/db/ory-identity.ts:10-24`), vor der Kaskade, die `auth_identities` entfernt. Zod-Parse als UUID; die Query entsteht über `URLSearchParams`, nie per String-Verkettung. Kein Subjekt (nie über Ory angemeldet) → weiter mit Schritt 4.
3. Hydra-Widerruf je App-Client über das Gate (`gateSend("DELETE", …)`, `src/identity-gate.ts:95-108`). Hydra antwortet `204` auch ohne passende Zeilen, der Aufruf ist idempotent. Jede andere Antwort oder ein Timeout → `503` + `Retry-After` mit `unavailableBody()` (`src/http.ts:15`), D1 bleibt unverändert, geloggt nur Methode, Pfad ohne Query und Status (`logPath`, `src/identity-gate.ts:33-36`).
4. `deleteUser` (`src/db/account.ts:102-104`).
5. Talos und Keto best effort wie heute (`src/routes/account.ts:72-75`).

Die Apps verhalten sich schon richtig: Android meldet nur bei Erfolg ab (`SettingsViewModel.deleteAccount`, `SettingsViewModel.kt:116-121`), iOS nur nach `send` ohne Fehler (`LoginState.deleteAccount`, `LoginState.swift:77-86`). Ein `503` zeigt „Konto nicht gelöscht, bitte später erneut"; Konto und lokale Daten bleiben.

Restfall: Widerruf erfolgreich, `deleteUser` scheitert. Dann sind nur die App-Anmeldungen beendet; die Geräte gehen nach `reauthRequired`, das Konto bleibt, und ein erneuter Löschversuch ist sicher. Die [Kontogeneration](#kontogeneration) deckt jede Kette ab, die Hydra trotzdem weiterführt.

Andere Geräte des gelöschten Kontos: Ihr JWT bekommt `403 no_account`, ihr Refresh `invalid_grant`. Legt der Nutzer dort ein neues Konto an, ist die `account_id` eine andere, und die App löscht die alten lokalen Daten (Fall 3 in [Sitzungsende ohne Datenverlust](#sitzungsende-ohne-datenverlust)).

Die Löschung wirkt mit dem nächsten Request; die Konto-Zuordnung hat keinen Cache.

### Sperre: alle Zugänge

Regel: **Ein gesperrtes Konto (`users.disabled_at` gesetzt) hat keinen gültigen Zugang, egal welcher Art, und `disableUser()` widerruft jeden Zugang.** Zwei Ebenen:

1. **Prüfung an jeder Nutzer-Auflösung**, im selben Query wie die Auflösung (`JOIN users`), sofort wirksam, egal wie `disabled_at` gesetzt wurde.
2. **Widerruf** über den Dienst `disableUser(deps, userId, nowIso)` in `src/services/account-lock.ts` (kein Hono, Regel `services-not-http`). Er ist idempotent und setzt zum Schluss `users.credentials_revoked_at = now`. Damit ist ein Entsperren keine stille Rückkehr alter Zugänge: Nach dem Entsperren meldet sich der Nutzer neu an und legt Keys neu an.

| Zugang                               | Auflösung heute                                                                                                   | Prüfung (neu)                                                                                              | Antwort bei Sperre                                                        | Widerruf in `disableUser()`                                                                                                                 |
| ------------------------------------ | ----------------------------------------------------------------------------------------------------------------- | ---------------------------------------------------------------------------------------------------------- | ------------------------------------------------------------------------- | ------------------------------------------------------------------------------------------------------------------------------------------- |
| App-JWT                              | neu, `bearerAuth` (`src/bearer.ts:92-101`)                                                                        | `findBearerUser` liest `disabled_at`                                                                       | `403` `account_disabled`                                                  | Hydra-Consent je App-Client über das Gate; `app_sessions_revoked_at = now`                                                                  |
| `ft_` (auch iOS-App, `source='app'`) | `apiTokenUser` (`src/auth.ts:246-262`), `findApiToken` (`src/db/users.ts:259-283`)                                | `findApiToken` joint `users`                                                                               | `403` `account_disabled`                                                  | `api_tokens.revoked_at = now` für alle offenen Tokens des Nutzers                                                                           |
| `stk_` (Talos)                       | `talosKeyAuth` (`src/bearer.ts:32-74`), Cache `talos_key_cache` (`migrations/0017_identity.sql:7-14`)             | Cache-Treffer und Talos-Pfad prüfen den aufgelösten `userId`                                               | `403` `account_disabled`                                                  | `revokeAllTalosKeys` (`src/api-keys.ts:105-118`); `talos_key_cache.revoked_at = now` für die Zeilen des Nutzers (`src/db/talos-keys.ts:82`) |
| Dashboard-Cookie                     | `readSession` (`src/auth.ts:175-188`), über `sessionUser` (`:201-206`)                                            | `findSession` (`src/db/users.ts:203`) joint `users`                                                        | wie keine Session; Login zeigt „Konto gesperrt"                           | `DELETE FROM sessions WHERE user_id = ?`                                                                                                    |
| MCP-OAuth                            | `validateMcpToken` (`src/worker.ts:35-57`), Tokens `userId:grantId:secret`                                        | nach `validateToken` eine Lesung von `disabled_at` für `props.userId`                                      | `401` (MCP-Vertrag)                                                       | `listUserGrants` + `revokeGrant` je Grant (`oauthHelpers`, `src/oauth.ts:68`; wie `src/routes/connections.ts:16`, `:64`)                    |
| `ft_`/`stk_` an `/mcp`               | `apiKeyAuth` (`src/worker.ts:36-41`)                                                                              | wie die Zeilen `ft_`/`stk_`                                                                                | `401` (MCP-Vertrag)                                                       | wie oben                                                                                                                                    |
| Offener Handoff-Code (alte Builds)   | `login_handoffs` (`migrations/0006_app_login.sql:6-12`), `POST /auth/app/exchange` (`src/routes/app-login.ts:90`) | Exchange prüft `disabled_at`                                                                               | `403` `account_disabled`                                                  | `DELETE FROM login_handoffs WHERE user_id = ? AND consumed_at IS NULL`                                                                      |
| Neuer Login                          | `resolveUserIdentity` (`src/identity.ts:87-108`), `confirmSignup` (`:110-125`), `takeOverLegacy` (`:48-81`)       | neuer Fall `IdentityResolution` `account_disabled`, auch wenn die Übernahme auf ein gesperrtes Konto zeigt | `/login?error=account_disabled` (`LoginErrorReason`, `src/http.ts:62-68`) | entfällt                                                                                                                                    |

`BearerAuth` (`src/bearer.ts:10-13`) bekommt den Fall `{ kind: "disabled" }`; `requireUser` (`src/routes/training-support.ts:27-40`) bildet ihn auf `403` ab. Installierte Builds sehen `403` als `Forbidden` (Android `OkHttpMakarraApi.kt:412-415` → `Park`, Zeilen bleiben gespeichert, `RowOutcome.kt:57`) bzw. `.forbidden` (iOS, kein Sign-out, `LoginState.swift:166-168`); keiner löscht Daten.

**Auslöser.** Setzen und Aufheben sind Prod-Datenänderungen mit Henrys Freigabe, nie über eine `/api/*`-Route oder einen Nutzer-Bearer. `disableUser()` läuft im Cron (`src/index.ts:28`, `runRoutines`, `wrangler.jsonc` `0 3 * * *`): Er widerruft für jeden Nutzer mit `disabled_at IS NOT NULL` und `credentials_revoked_at IS NULL OR credentials_revoked_at < disabled_at`. Der Cron bekommt dafür `env` statt nur `env.DB`. Scheitert ein Widerruf (Gate weg), bleibt `credentials_revoked_at` alt und der nächste Lauf versucht es erneut; die Prüfung aus Ebene 1 sperrt in der Zwischenzeit.

**Entsperren** setzt `disabled_at = NULL` nur, wenn `credentials_revoked_at >= disabled_at`. Davor würde jeder noch nicht widerrufene Zugang wieder gelten.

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

- **Flag** `APP_JWT_AUTH=off|on`. Kein `shadow`: In der geplanten Reihenfolge gäbe es vor den App-Releases keine JWTs zu beobachten, ein JWT-only-Request würde im Shadow-Modus aber trotzdem `401` bekommen. Staging gegen echtes Hydra und der Flag-Rollback decken mehr ab.
- **Kein Handoff in neuen Builds.** Ein Build mit OAuth-Login enthält den Worker-Handoff nicht mehr: kein `client=ios|android`-Start, kein `makarra://auth/finish`-Filter, kein `POST /auth/app/exchange` als Rückfall. Scheitert der OAuth-Login, zeigt die App den Fehler und bietet erneut „Anmelden" an; sie fällt nie still auf einen anderen Login-Weg zurück. Eine Hydra-Fehlerseite statt eines Redirects (z. B. bei unbekanntem Client) sieht die App nur als geschlossenen Login (`LoginState.swift:131-133`, `.cancelled`); deshalb gibt es keinen Auslöser, an dem ein Rückfall sicher hängen könnte.
- **Ausweg API-Key.** „Mit API-Token anmelden" bleibt in beiden Apps (`LoginState.signIn(pasted:)`, `LoginState.swift:109-123`; `Session.signInWithToken`, `Session.kt:120-130`). Ein eingefügter `ft_`/`stk_` wird als `Legacy` gespeichert und läuft über den bestehenden Bearer-Pfad. Er ist der dokumentierte Weg, wenn der Browser-Login nicht geht, und der Weg für Debug-Builds ohne Dev-Deployment.
- **Alte App-Builds** nutzen weiter `client=ios|android`, Handoff und Exchange. Die Routen bleiben, bis eine Mindestversion erreicht ist. Die Mindestversion setzt der Client-Version-Gate durch (`426 client_outdated`, ADR-027, Branch `feat/client-version-gate`); er ist nicht Teil dieses Designs.
- **Umfang der Migration:** Die Builds laufen in der Praxis nur bei TestFlight-Testern. Deshalb reicht eine kurze Umstellung: ein Tipp „Anmeldung erneuern" im neuen Build, eine kurze Frist, danach Abschaltung (Q10). Keine lange Koexistenz, kein Shadow-Modus.
- **Rollback:** Flag `off`, alte Tokens unberührt.
- **Daten:** Eine Migration ergänzt in `users` drei nullable Spalten: `disabled_at` (Sperre), `credentials_revoked_at` (letzter vollständiger Widerruf durch `disableUser()`) und `app_sessions_revoked_at` (INTEGER, Unix-Sekunden, „Alle App-Anmeldungen abmelden"). Eine zweite baut `login_transactions.client` und `pending_signups.client` mit `app_account` neu (Muster `migrations/0027_android_login_client.sql`). Keine neue Tabelle.
- **OpenAPI:** `bearerAuth` beschreibt weiter den Header; `bearerFormat` wird `opaque or JWT`, kein neues Security-Schema.
- **Reihenfolge:** Identity-Repo (Clients, Audience, Scopes, Consent, Lifespans), dann Worker-Verifier, dann Apps. Keine Prod-Änderung ohne Henrys Freigabe.

## Keto-Rolle

Keto bleibt aus dem Bearer-Pfad. Es beantwortet nur Freigaben auf fremde Daten (`src/keto.ts:6`), mit Makarra-`user_id` als Objekt und `viewers` als Relation.

Rollen gehören nicht in JWT-Claims: Ein Claim überlebt einen Widerruf bis `exp`, eine Keto-`check`-Antwort nicht. Wenn später eine Rolle (z. B. Admin, Support) nötig ist, entscheidet Keto sie serverseitig im Worker, nicht das Token. Das `sub` aus dem JWT wird ausschließlich auf den Makarra-`user_id` abgebildet; die Kratos-Identität taucht in Keto-Tupeln nicht auf.

## Testplan

Jede Garantie dieses Designs hat einen benannten Test. Ebene: **U** Unit, **I** Integration (Workers-Vitest-Pool gegen D1, Doubles aus `test/`), **E** End-to-End (Gerät oder echtes Hydra). Neue Dateien sind markiert.

Voraussetzungen der Doubles: `test/oidc-provider.ts` signiert heute mit einem `KID` (`:118`) und bekommt einen zweiten Schlüssel, einen Abschalter für `/jwks` und einen Abrufzähler (Muster `test/identity-gate.ts:11-12`). `test/identity-gate.ts` (`:48-60`) bekommt die Hydra-Admin-Route und protokolliert Pfad und Query jedes Aufrufs.

### Sitzungsende ohne Datenverlust (1.1)

| Garantie                                                             | Test                                                      | Ebene | Datei                                                          |
| -------------------------------------------------------------------- | --------------------------------------------------------- | ----- | -------------------------------------------------------------- |
| `Refused` beim Restore löscht nichts                                 | `refusedRestoreGoesToReauthRequiredAndKeepsTheDatabase`   | U     | `android/app/src/test/…/auth/SessionTest.kt`                   |
| Unlesbarer Token-Speicher löscht nichts                              | `unreadableTokenFileSignsOutWithoutWipe`                  | U     | `android/app/src/test/…/auth/SessionTest.kt`                   |
| Re-Login gleiches Konto behält, anderes Konto löscht                 | `reloginKeepsDataForSameAccountAndWipesForAnother`        | U     | `android/app/src/test/…/auth/SessionTest.kt`                   |
| Legacy-`ft_`, Session-JSON und `Expired` restoren ohne Wipe          | `restoresEveryStoredSessionShapeWithoutWipe`              | U     | `android/core/data/src/test/…/KeystoreTokenStoreTest.kt`       |
| iOS: `.rejected` beim Restore → `.reauthRequired`                    | `rejectedRestoreGoesToReauthRequiredAndKeepsTheDraft`     | U     | `ios/MakarraTests/LoginStateTests.swift`                       |
| iOS: anderes Konto beim Re-Login leert lokale Stores                 | `reloginWithAnotherAccountIdResetsLocalState`             | U     | `ios/MakarraTests/LoginStateTests.swift`                       |
| `/api/profile` liefert `account_id` = `users.id`, stabil über Logins | `it("profile carries the account id")`                    | I     | `test/api-read-models.spec.ts`                                 |
| `account_id` ist additiv und optional im OpenAPI-Vertrag             | `it("documents account_id as an optional profile field")` | I     | `test/openapi.spec.ts`                                         |
| Android: Profil mit und ohne `account_id` dekodiert                  | `profileDecodesWithAndWithoutAccountId`                   | U     | `android/core/network/src/test/…/OpenApiLockTest.kt`           |
| iOS: Profil mit und ohne `account_id` dekodiert                      | `decodesProfileWithAndWithoutAccountId`                   | U     | `ios/MakarraTests/DecodingTests.swift`                         |
| Profilabruf speichert `account_id` in Session und lokalen Daten      | `profileStoresAccountIdWithSessionAndDatabase`            | U     | `android/app/src/test/…/auth/SessionTest.kt`                   |
| iOS: Profilabruf speichert `account_id` neben der Draft-Datei        | `profileStoresAccountIdNextToTheDraft`                    | U     | `ios/MakarraTests/LoginStateTests.swift`                       |
| Offline-Zeile überlebt Sitzungsende und Re-Login                     | `heldRowFlushesAfterRelogin`                              | E     | `android/app/src/androidTest/…/ReauthKeepsOutboxTest.kt` (neu) |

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

| Garantie                                                                                     | Test                                             | Ebene | Datei                                                     |
| -------------------------------------------------------------------------------------------- | ------------------------------------------------ | ----- | --------------------------------------------------------- |
| `401` → ein Refresh → ein Retry; zweiter `401` kommt durch                                   | `unauthorizedRefreshesOnceAndRetriesOnce`        | U     | `android/core/network/src/test/…/OkHttpMakarraApiTest.kt` |
| Refresh `invalid_grant` → `ReauthRequired`, nie `Http(400)`                                  | `refreshRejectedRaisesReauthRequired`            | U     | `android/core/network/src/test/…/OkHttpMakarraApiTest.kt` |
| Refresh nicht erreichbar → alter Token, `Network`                                            | `refreshUnavailableSendsTheOldToken`             | U     | `android/core/network/src/test/…/OkHttpMakarraApiTest.kt` |
| `401` nach erfolgreichem Refresh → `Unavailable`                                             | `unauthorizedAfterRefreshIsUnavailable`          | U     | `android/core/network/src/test/…/OkHttpMakarraApiTest.kt` |
| Neues Refresh-Token gespeichert, bevor der Access-Token läuft                                | `persistsTheNewPairBeforeUsingIt`                | U     | `android/core/network/src/test/…/OkHttpMakarraApiTest.kt` |
| Speicherfehler nach `200` nutzt das alte Refresh-Token nie                                   | `saveFailureKeepsTheNewPairInMemory`             | U     | `android/core/network/src/test/…/OkHttpMakarraApiTest.kt` |
| 5 parallele `401` → ein Token-POST                                                           | `parallelUnauthorizedShareOneRefresh`            | U     | `android/core/network/src/test/…/OkHttpMakarraApiTest.kt` |
| `Unauthorized`/`ReauthRequired` → `Hold` für jede Art                                        | `authFailuresHoldForEveryKind`                   | U     | `android/core/data/src/test/…/RowOutcomeTest.kt`          |
| `RowOutcome.SignOut` entfällt: jede Zelle ist `Retry`, `Hold`, `Drop`, `Rewrite` oder `Park` | `everyCellIsRetryHoldDropRewriteOrPark`          | U     | `android/core/data/src/test/…/RowOutcomeTest.kt`          |
| Der Flusher hat keinen Sign-out-Callback mehr                                                | `flushNeverSignsOutOnAnyFailure`                 | U     | `android/core/data/src/test/…/OutboxFlusherTest.kt`       |
| `Hold` stoppt, zählt nichts, parkt nichts, ruft kein Sign-out                                | `holdStopsWithoutAttemptParkOrSignOut`           | U     | `android/core/data/src/test/…/OutboxFlusherTest.kt`       |
| Verlorene Refresh-Antwort → `Hold`, alle Zeilen da                                           | `lostRefreshResponseHoldsEveryRow`               | U     | `android/core/data/src/test/…/OutboxFlusherTest.kt`       |
| ViewModel-`401` → `ReauthRequired`, kein Wipe                                                | `signedInCallOnUnauthorizedMarksReauthRequired`  | U     | `android/app/src/test/…/auth/SessionTest.kt`              |
| iOS: `401` → ein Refresh → ein Retry                                                         | `unauthorizedRefreshesOnceAndRetriesOnce`        | U     | `ios/MakarraTests/APIClientTests.swift`                   |
| iOS: Hydra-`400` → `.reauthRequired`, nie `.unexpectedStatus`                                | `refreshRejectedIsReauthRequired`                | U     | `ios/MakarraTests/APIClientTests.swift`                   |
| iOS: parallele `401` aus zwei Clients → ein POST                                             | `refresherOwnedByLoginStateDedupesAcrossClients` | U     | `ios/MakarraTests/LoginStateTests.swift`                  |
| iOS: `handle(.unauthorized)` behält Draft und Stores                                         | `unauthorizedMarksReauthRequiredWithoutSignOut`  | U     | `ios/MakarraTests/LoginStateTests.swift`                  |
| Strikte Rotation hält zwei echte parallele Requests aus                                      | K2 in `identity/scripts/smoke.sh`                | E     | Identity-Repo                                             |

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

### Redirect und Consent (2.1)

| Garantie                                                                                  | Test                                                                                                           | Ebene | Datei                                                                                |
| ----------------------------------------------------------------------------------------- | -------------------------------------------------------------------------------------------------------------- | ----- | ------------------------------------------------------------------------------------ |
| AASA: `200`, `application/json`, kein Redirect, App-ID und nur die zwei App-Pfade         | `it("serves the apple-app-site-association for the app paths only")`                                           | I     | `test/app-links.spec.ts` (neu)                                                       |
| `assetlinks.json`: Package und jeder Fingerprint aus `ANDROID_CERT_SHA256`                | `it("serves assetlinks.json with every configured fingerprint")`                                               | I     | `test/app-links.spec.ts`                                                             |
| Prod-Fingerprints in `wrangler.jsonc` sind genau die freigegebenen (Release, später Play) | `it("pins the production fingerprints in wrangler.jsonc")`                                                     | U     | `test/app-links.spec.ts`                                                             |
| Beide Dateien ohne Cookie, ohne Auth, `max-age=3600`                                      | `it("serves app link files without a session")`                                                                | I     | `test/app-links.spec.ts`                                                             |
| Fallback-Seite enthält den Code nicht, `no-store`, `no-referrer`                          | `it("never echoes the code on the app redirect fallback page")`                                                | I     | `test/app-links.spec.ts`                                                             |
| App-Clients haben genau eine https-Redirect-URI, kein Secret                              | K10 in `identity/scripts/smoke.sh`: Client-JSON lesen, `redirect_uris` und `token_endpoint_auth_method` prüfen | E     | Identity-Repo                                                                        |
| Consent-Skip nur für vertrauliche oder https-allowlisted Clients                          | `consent.test.ts`: `public client with non-https redirect shows consent`                                       | U     | `identity/ui/lib/consent.test.ts` (neu, Identity-Repo)                               |
| Gemerkter Consent eines öffentlichen Nicht-https-Clients zeigt den Bildschirm             | `consent.test.ts`: `remembered consent of a public scheme client is not skipped`                               | U     | `identity/ui/lib/consent.test.ts`                                                    |
| iOS nutzt `.https`-Callback auf Host und Pfad der Redirect-URI                            | `browserLoginUsesTheHttpsCallback`                                                                             | U     | `ios/MakarraTests/AppLoginTests.swift`                                               |
| Callback nur bei laufendem Login, `state` passt, Paar einmalig                            | `callbackIsIgnoredWithoutAPendingLoginAndClearedAfterUse`                                                      | U     | `ios/MakarraTests/AppLoginTests.swift`                                               |
| Android: Callback-Paar überlebt Prozessende, wird bei `error` gelöscht                    | `pendingLoginSurvivesProcessDeathAndClearsOnError`                                                             | U     | `android/app/src/test/…/auth/SessionTest.kt`                                         |
| Android: `RESULT_VERIFICATION_FAILED` ist ein Login-Fehler, kein Rückfall                 | `authTabVerificationFailureIsALoginError`                                                                      | U     | `android/app/src/test/…/auth/SessionTest.kt`                                         |
| Authorize-URL ohne `openid`, mit `audience`, S256                                         | `authorizeUrlRequestsOnlyApiScopes`                                                                            | U     | `ios/MakarraTests/AppLoginTests.swift`, `android/app/src/test/…/auth/HandoffTest.kt` |
| Gerät liefert die https-Redirect-URI an die App                                           | `appLinkOpensTheApp` (TestFlight- bzw. interner Build gegen Prod)                                              | E     | Phase-3-Checkliste                                                                   |

### Client-Bindung (2.2)

| Garantie                                                        | Test                                                        | Ebene | Datei                  |
| --------------------------------------------------------------- | ----------------------------------------------------------- | ----- | ---------------------- |
| `client_id` fehlt oder steht nicht in `APP_JWT_CLIENTS` → `401` | `it("rejects tokens of clients outside APP_JWT_CLIENTS")`   | I     | `test/app-jwt.spec.ts` |
| `makarra-ios` und `makarra-android` werden angenommen           | `it("accepts both app clients")`                            | I     | `test/app-jwt.spec.ts` |
| Leere Client-Liste → `503`, nie „alle Clients"                  | `it("answers 503 for an empty APP_JWT_CLIENTS")`            | I     | `test/app-jwt.spec.ts` |
| ID-Token desselben Issuers wird nie als Bearer angenommen       | `it("rejects an ID token as a bearer")`                     | I     | `test/app-jwt.spec.ts` |
| Header-`alg`, `jku`, `jwk`, `crit` ändern nichts am Ergebnis    | `it("verifies with the pinned key and algorithm only")`     | I     | `test/app-jwt.spec.ts` |
| Token über 8 KB → `401` ohne Kryptografie                       | `it("rejects oversized tokens before verifying")`           | I     | `test/app-jwt.spec.ts` |
| `exp - iat` über 1h + 60 s → `401`                              | `it("rejects tokens with a lifetime above one hour")`       | I     | `test/app-jwt.spec.ts` |
| Gültiger App-JWT an `/mcp` → `401`                              | `it("does not open /mcp for app tokens")`                   | I     | `test/mcp.spec.ts`     |
| Hydra-Token trägt `client_id`                                   | K1 in `identity/scripts/smoke.sh` (Schlüsselnamen ausgeben) | E     | Identity-Repo          |

### Kein Handoff in neuen Builds (2.3)

| Garantie                                                    | Test                                                                               | Ebene | Datei                                                                 |
| ----------------------------------------------------------- | ---------------------------------------------------------------------------------- | ----- | --------------------------------------------------------------------- |
| Gescheiterter OAuth-Login startet keinen Handoff            | `failedBrowserLoginNeverStartsTheHandoff`                                          | U     | `ios/MakarraTests/LoginStateTests.swift`                              |
| Android: kein `client=android`-Start, kein `/finish`-Filter | `newBuildHasNoHandoffEntryPoint`                                                   | U     | `android/app/src/test/…/auth/HandoffTest.kt`                          |
| Eingefügter `ft_`/`stk_` meldet an und wird `Legacy`        | `pastedKeyIsStoredAsLegacySession`                                                 | U     | `LoginStateTests.swift`, `android/app/src/test/…/auth/SessionTest.kt` |
| Handoff-Routen für alte Builds unverändert                  | bestehende `test/app-login.spec.ts`, `test/app-login-android.spec.ts` bleiben grün | I     | `test/`                                                               |

### Erste Anmeldung (3.1)

| Garantie                                                                      | Test                                                                 | Ebene | Datei                                                                                          |
| ----------------------------------------------------------------------------- | -------------------------------------------------------------------- | ----- | ---------------------------------------------------------------------------------------------- |
| Unbekanntes `sub` → `403 no_account`, kein Konto angelegt                     | `it("answers 403 no_account and creates nothing")`                   | I     | `test/app-jwt.spec.ts`                                                                         |
| `client=app_account`: kein Cookie, kein Handoff, Redirect auf `account-ready` | `it("finishes an app account login without a credential")`           | I     | `test/app-account.spec.ts` (neu)                                                               |
| Unverifizierte E-Mail → kein Konto, `account-ready?error=email_not_verified`  | `it("refuses an app account signup without a verified email")`       | I     | `test/app-account.spec.ts`                                                                     |
| Legacy-Übernahme wie im Web, auch nach Bestätigung                            | `it("takes over a legacy account through the app account step")`     | I     | `test/app-account.spec.ts`                                                                     |
| Bestätigungsseite trägt `app_account` bis `POST /auth/signup`                 | `it("keeps the app_account client through the signup confirmation")` | I     | `test/app-account.spec.ts`                                                                     |
| Android: `403 no_account` → `AccountMissing`, Daten bleiben, `Hold`           | `noAccountOpensTheAccountStepAndHoldsRows`                           | U     | `android/app/src/test/…/auth/SessionTest.kt`, `android/core/data/src/test/…/RowOutcomeTest.kt` |
| iOS: `403 no_account` → `.accountMissing`, danach genau ein neuer Login       | `noAccountRunsTheAccountStepThenOneFreshLogin`                       | U     | `ios/MakarraTests/LoginStateTests.swift`                                                       |
| Kein Kreis: zweites `no_account` zeigt die Meldung                            | `secondNoAccountStopsWithAMessage`                                   | U     | `LoginStateTests.swift`, `SessionTest.kt`                                                      |
| `403` ohne Konto-`reason` bleibt `Forbidden` (Tier)                           | `tierForbiddenStaysForbidden`                                        | U     | `android/core/network/src/test/…/OkHttpMakarraApiTest.kt`                                      |
| Kontoschritt ohne zweite Passwort-Eingabe                                     | Phase-3-Smoke auf iOS und Android                                    | E     | Phase-3-Checkliste                                                                             |

### Kontogeneration (3.2)

| Garantie                                                       | Test                                                               | Ebene | Datei                             |
| -------------------------------------------------------------- | ------------------------------------------------------------------ | ----- | --------------------------------- |
| `consent_at < linked_at - 60` → `401 session_predates_account` | `it("rejects tokens consented before the account was linked")`     | I     | `test/app-jwt.spec.ts`            |
| Gelöscht, neu angelegt, gleiches `sub`: alter Token gilt nicht | `it("does not carry tokens across a re-signup with the same sub")` | I     | `test/app-jwt.spec.ts`            |
| Token ohne `ext.consent_at` → `401`                            | `it("requires consent_at")`                                        | I     | `test/app-jwt.spec.ts`            |
| Uhrdrift bis 60 s nimmt den Token an                           | `it("accepts consent_at within the leeway")`                       | I     | `test/app-jwt.spec.ts`            |
| `acceptConsent` setzt `access_token.consent_at`                | `consent.test.ts`: `accept stamps consent_at`                      | U     | `identity/ui/lib/consent.test.ts` |
| `ext.consent_at` bleibt nach Refresh gleich                    | K9 in `identity/scripts/smoke.sh`                                  | E     | Identity-Repo                     |

### Kontolöschung (3.3)

| Garantie                                                   | Test                                                  | Ebene | Datei                                                                                                   |
| ---------------------------------------------------------- | ----------------------------------------------------- | ----- | ------------------------------------------------------------------------------------------------------- |
| Hydra-`DELETE` je App-Client vor `deleteUser`              | `it("revokes app consents before deleting the user")` | I     | `test/api-account.spec.ts`                                                                              |
| Gate weg → `503` + `Retry-After`, Nutzer und Daten bleiben | `it("keeps the account when the Hydra revoke fails")` | I     | `test/api-account.spec.ts`                                                                              |
| Subjekt als UUID geparst, Query nur über `URLSearchParams` | `it("sends exactly subject and client to the gate")`  | I     | `test/api-account.spec.ts`                                                                              |
| Konto ohne Ory-Identität wird ohne Hydra-Aufruf gelöscht   | `it("deletes an account without an Ory identity")`    | I     | `test/api-account.spec.ts`                                                                              |
| Log enthält weder Subjekt noch Query                       | `it("logs the revoke path without its query")`        | I     | `test/identity-gate.spec.ts`                                                                            |
| Apps: `503` beim Löschen meldet nicht ab                   | `failedAccountDeletionKeepsTheSession`                | U     | `android/app/src/test/…/ui/settings/SettingsViewModelTest.kt`, `ios/MakarraTests/LoginStateTests.swift` |

### Sperre (3.4)

| Garantie                                                                                  | Test                                                                    | Ebene | Datei                                                                                      |
| ----------------------------------------------------------------------------------------- | ----------------------------------------------------------------------- | ----- | ------------------------------------------------------------------------------------------ |
| Gesperrt: App-JWT → `403 account_disabled`                                                | `it("answers 403 account_disabled for an app token")`                   | I     | `test/app-jwt.spec.ts`                                                                     |
| Gesperrt: `ft_` und `stk_` an `/api/*` → `403`                                            | `it("refuses every api key kind of a disabled user")`                   | I     | `test/account-lock.spec.ts` (neu)                                                          |
| Gesperrt: `stk_` aus dem frischen Cache → `403`                                           | `it("refuses a cached talos key of a disabled user")`                   | I     | `test/account-lock.spec.ts`                                                                |
| Gesperrt: Dashboard-Cookie gilt nicht                                                     | `it("ignores the session cookie of a disabled user")`                   | I     | `test/account-lock.spec.ts`                                                                |
| Gesperrt: MCP-OAuth und `ft_`/`stk_` an `/mcp` → `401`                                    | `it("refuses /mcp for a disabled user")`                                | I     | `test/account-lock.spec.ts`                                                                |
| Gesperrt: Login und Bestätigung → `account_disabled`, auch über die Legacy-Übernahme      | `it("refuses login and signup confirmation for a disabled user")`       | I     | `test/account-lock.spec.ts`                                                                |
| Gesperrt: offener Handoff-Code tauscht nicht                                              | `it("refuses the handoff exchange for a disabled user")`                | I     | `test/account-lock.spec.ts`                                                                |
| `disableUser()` widerruft `ft_`, Talos, Cookies, MCP-Grants, Handoffs, Hydra und stempelt | `it("revokes every credential kind and stamps credentials_revoked_at")` | I     | `test/account-lock.spec.ts`                                                                |
| Gate weg → kein Stempel, nächster Cron-Lauf wiederholt                                    | `it("retries the revoke on the next cron run")`                         | I     | `test/account-lock.spec.ts`                                                                |
| `disableUser()` zweimal = einmal                                                          | `it("is idempotent")`                                                   | I     | `test/account-lock.spec.ts`                                                                |
| Entsperren nur nach vollständigem Widerruf                                                | `it("refuses to unlock before every credential is revoked")`            | I     | `test/account-lock.spec.ts`                                                                |
| Keine `/api/*`-Route setzt oder löscht `disabled_at`                                      | `it("exposes no route that changes disabled_at")`                       | I     | `test/account-lock.spec.ts`                                                                |
| Apps: `403 account_disabled` → Meldung, `Hold`, kein Wipe                                 | `disabledAccountHoldsRowsAndShowsTheMessage`                            | U     | `android/core/data/src/test/…/RowOutcomeTest.kt`, `ios/MakarraTests/LoginStateTests.swift` |

## Risiken

| Risiko                             | Wirkung                              | Gegenmaßnahme                                                                                   |
| ---------------------------------- | ------------------------------------ | ----------------------------------------------------------------------------------------------- |
| Audience/Scope falsch konfiguriert | Verifier lehnt jeden Token ab        | Phase-1-Smoke mit echtem Token: `aud`, `scp`, `nbf`, `kid`                                      |
| Falscher Scope-Claim gelesen       | kein Token passt                     | `scp`-Liste lesen, `scope` defensiv akzeptieren                                                 |
| Kein Widerruf bis `exp`            | gesperrtes Konto arbeitet weiter     | 1h-TTL, `disabled_at`, `app_sessions_revoked_at`, `APP_JWT_NOT_BEFORE`                          |
| Sitzungsende löscht lokale Daten   | ungesyncte Trainings weg             | `reauthRequired`, `RowOutcome.Hold`; Wipe nur bei Abmelden, Löschung, Kontowechsel              |
| Verifier kann gerade nicht prüfen  | Massen-Abmeldung                     | `unavailable` → `503`, Apps wiederholen; `401` nur für ungültige Tokens                         |
| Gerät verloren                     | Session bleibt angemeldet            | „Alle App-Anmeldungen abmelden" im Dashboard                                                    |
| Refresh-Token nach Löschung        | altes Gerät kommt ins neue Konto     | Hydra-Widerruf vor `deleteUser`, Kontogeneration (`consent_at` vs. `linked_at`), `account_id`   |
| Erste Anmeldung aus der App        | Konto ohne Prüfungen angelegt        | Konto nur im Worker-Login, `403 no_account` → bestehender Login mit allen Prüfungen             |
| Sperre nur für JWTs                | gesperrtes Konto arbeitet weiter     | `disableUser()` widerruft jede Zugangsart, Prüfung an jeder Nutzer-Auflösung                    |
| Hydra-Admin-Route zu breit         | Admin-API exponiert                  | enge Gate-Route, nur `DELETE` auf zwei Session-Pfaden, mTLS + Header                            |
| Refresh-Token-Diebstahl            | dauerhafter Zugriff                  | Rotation, Reuse Detection, Keychain/Keystore, kein Log                                          |
| Doppelter Refresh (Race)           | Token-Familie widerrufen             | ein Refresher pro Prozess, `refresh(failedAccess)`; Folge ist ein Re-Login ohne Datenverlust    |
| Offline-Regression                 | nach 1h keine API-Aufrufe ohne Netz  | Training läuft über die Outbox weiter; bei Reconnect refreshen und flushen; iOS ohne API-Outbox |
| Uhrzeit auf dem Gerät              | falsches proaktives Refresh          | `401` als Wahrheit, `expiresAt` aus der Antwort                                                 |
| D1-Mapping pro Request             | kein vollständig zustandsloser Pfad  | akzeptiert; eine PK-Lesung, kein Cache                                                          |
| Redirect an falsche App            | Code landet nicht bei Makarra        | eine https-Redirect-URI, AASA/`assetlinks.json`, PKCE, `state`, Code 10 min                     |
| Consent ohne Bildschirm            | Grant ohne sichtbaren Client-Namen   | Skip nur für vertrauliche Clients oder verifizierte https-Redirects                             |
| Consent-Screen pro Login           | schlechte UX                         | `skip_consent` + `first_party`, `scopeText`                                                     |
| Altes Keychain-/Keystore-Item      | Update meldet aus oder löscht Drafts | Session-JSON zuerst parsen, Legacy weiter lesen                                                 |
| Per-Client-TTL falsch              | Apps laufen zu lange oder zu kurz    | Lifespan nur für die neuen Clients, `makarra-web` unberührt                                     |

## Phasenplan

0. **Entscheidungen festhalten** (dieser Entwurf → ADR): die getroffenen Entscheidungen unten; offen bleibt nur Q10.
1. **Identity-Repo** (eigener PR, außerhalb dieses Repos): öffentliche Clients `makarra-ios`/`makarra-android` mit `token_endpoint_auth_method: none`, einziger Redirect-URI `https://makarra.stammkneipe.dev/auth/app/oauth`, `audience`-Allowlist `makarra-api`, `scope` `offline_access makarra.api`, `skip_consent` + `first_party`, Consent-Regel in `isFirstParty` (nur vertraulich oder verifizierte https-Redirects), `scopeText` für `makarra.api`, kein Secret für `none`-Clients in `deploy/clients.sh`, Per-Client-Lifespans explizit (1h Access, 720h Refresh), enge Gate-Route für Hydra-Admin (nur Consent-Sessions, nur `DELETE`, nur App-Clients), `consent_at` in `acceptConsent`, AASA- und Asset-Links-Werte abgestimmt. Die globale JWT-Strategie bleibt unangetastet.
2. **Worker-Verifier:** `src/jwks.ts`, `src/hydra-jwt.ts`, Einbau nur in `src/bearer.ts`, Flag `off`, Konfiguration durch `requireUser` (`src/routes/training-support.ts:30`). Migration `users.disabled_at` und `users.app_sessions_revoked_at`, Join in `findIdentity`, `APP_JWT_NOT_BEFORE`, `account_id` in `/api/profile`, Hydra-Widerruf je App-Client bei Löschung über das Gate, Dashboard-Formular „Alle App-Anmeldungen abmelden". Tests gegen den lokalen OIDC-Provider, der Access-Tokens mit `aud`, `scp`, `nbf` und zwei `kid`s signiert (`test/oidc-provider.ts`). `mise run check` grün.
3. **Staging gegen echtes Hydra** (nach Freigabe): Phase-1-Smoke-Checkliste, kein Prod-Verhaltenswechsel.
4. **iOS-Client:** Token-Endpoint, PKCE, Refresh-Actor im Besitz von `LoginState`, Refresh-Retry in `APIClient.send`, `APIError.reauthRequired`, Zustand `.reauthRequired`, Session-JSON im Keychain, `LoginState.restore()`/`APIToken`-Bypass, alter Token weiter lesbar. Unit-Tests mit Stub-Transport.
5. **Android-Client:** dasselbe auf `Session`/`KeystoreTokenStore`, `restore()`-Shape-Gate, 401-Retry in `OkHttpMakarraApi.call`, `ApiFailure.ReauthRequired`, `RowOutcome.Hold`, `SessionState.ReauthRequired`, ein Refresher in `AppGraph`.
6. **Rollout:** Identity-PR live, Worker mit `APP_JWT_AUTH=off` deployen, dann `on` (sicher ohne App-Release: kein heutiger Client sendet einen JWT-förmigen Bearer, `APIToken.swift:11`, `TokenShape.kt:16`), Prod-Smoke mit Testkonto, dann TestFlight bzw. interner Track. Neue Builds haben keinen Handoff; alte behalten ihn bis Q10.
7. **Aufräumen:** Handoff für Apps nach Mindestversion entfernen; OpenAPI und `docs/ios/plan.md`/`docs/android/PLAN.md` nachziehen.

Jede Phase ist ein eigener PR. Dieser PR enthält nur das Design.

## Entscheidungen

Aus den offenen Fragen des ersten Entwurfs, mit Evidenz:

- **Access-TTL und Refresh (Q1):** Access 1h, Refresh 720h gleitend, beides per Client explizit gesetzt. Deckt sich mit der globalen Hydra-Konfiguration (`hydra.yaml:65`); Offline-Training läuft über die Outbox weiter, bei Reconnect wird erneuert und geflusht.
- **Refresh-TTL und Rotation (Q2):** bleiben Hydra-Default. Global 720h gleitend (`hydra.yaml:65`), strikte Einmal-Rotation, Grace `0s`, Reuse widerruft die Familie.
- **Audience und Custom Scope (Q3):** möglich, mit drei Bedingungen: Client-Allowlist, `audience` im Authorize-Request, Consent gewährt sie (`identity/ui/lib/consent.ts:47`). Zusätzlich pinnt der Verifier `client_id` auf die App-Clients (`APP_JWT_CLIENTS`).
- **Bedeutung von `sub` (Q4):** gleich der Kratos-Identity-ID und damit `auth_identities.subject` (`src/db/ory-identity.ts:6`). Das Mapping ist belegt.
- **Clients (Q5):** getrennt pro Plattform (`makarra-ios`, `makarra-android`) wegen eigener Namen, Allowlists, Lifespans und Widerrufe; ein zusätzliches JSON in `identity/deploy/clients/`.
- **Redirect-URI (Q6):** Universal Links (iOS) und App Links (Android) ab v1, `https://makarra.stammkneipe.dev/auth/app/oauth`; AASA und `assetlinks.json` liefert der Worker. Kein Custom Scheme für die neuen Clients.
- **Denylist (Q7):** ja, sofort, für jede Zugangsart. `users.disabled_at`, geprüft in jeder Nutzer-Auflösung (JWT, `ft_`, `stk_`, Cookie, MCP-OAuth, Login) im selben Query; `disableUser()` widerruft alle Zugänge und stempelt `credentials_revoked_at` (siehe [Sperre: alle Zugänge](#sperre-alle-zugänge)).
- **Hydra-Admin bei Löschung (Q8):** heute nicht über das Gate erreichbar (`identity/compose.prod.yaml`, nur Talos/Keto). Die App-Abmeldung nutzt den öffentlichen `/oauth2/revoke`; der Löschungs-Widerruf braucht die neue Gate-Route aus Phase 1.
- **OAuth-Bibliothek (Q9):** handgeschrieben auf beiden Plattformen. iOS verbietet Drittpakete ohne ADR (`docs/decisions/ADR-003-ios-client.md`); Android bräuchte sonst eine Zeile in `docs/android/dependencies.md`. Custom Tab existiert, der Token-POST ist ein OkHttp-Formular, die Endpunkte stehen fest.

## Offene Fragen

1. **Handoff-Abschaltung (Q10):** ab welcher Mindestversion wird `client=ios|android` entfernt? Die JWT-Umstellung und die Abschaltung sind getrennte Schritte.

## Evidenz

- Worker: `src/bearer.ts`, `src/auth.ts`, `src/oidc.ts`, `src/identity.ts`, `src/db/users.ts`, `src/db/account.ts`, `src/db/ory-identity.ts`, `src/db/talos-keys.ts`, `src/api-keys.ts`, `src/oauth.ts`, `src/http.ts`, `src/schemas.ts`, `src/scheduled.ts`, `src/routes/app-login.ts`, `src/routes/login-callback.ts`, `src/routes/login-finish.ts`, `src/routes/signup.ts`, `src/routes/connections.ts`, `src/routes/training-support.ts`, `src/routes/account.ts`, `src/worker.ts`, `src/identity-gate.ts`, `src/keto.ts`, `public/_headers`, `wrangler.jsonc`, `migrations/`
- iOS: `ios/project.yml`, `ios/Makarra/Support/Makarra.entitlements`, `ios/Makarra/App/AppLogin.swift`, `ios/Makarra/App/LoginState.swift`, `ios/Makarra/Models/APIToken.swift`, `ios/Makarra/Models/ErrorBody.swift`, `ios/Makarra/Services/APIClient.swift`, `ios/Makarra/Services/TokenStore.swift`, `ios/Shared/AppIdentifiers.swift`, `docs/ios/plan.md` (Abschnitt 2)
- Android: `android/app/src/main/kotlin/dev/stammkneipe/makarra/auth/*.kt`, `android/app/src/main/kotlin/dev/stammkneipe/makarra/AppGraph.kt`, `android/core/network/src/main/kotlin/dev/stammkneipe/makarra/network/OkHttpMakarraApi.kt`, `android/core/data/src/main/kotlin/dev/stammkneipe/makarra/data/KeystoreTokenStore.kt`, `docs/android/PLAN.md`
- Identity-Repo: `identity/config/hydra/hydra.yaml`, `identity/deploy/clients/makarra-web.json`, `identity/ui/lib/consent.ts`, `identity/ui/app/consent/page.tsx`, `identity/compose.prod.yaml`
- Entscheidungen: `docs/decisions/ADR-002-oidc-multi-user.md`, `ADR-003-ios-client.md`, `ADR-004-app-login.md`, `ADR-015-ory-identity.md`, `ADR-023-android-auth.md`
- Tests: `test/oidc-provider.ts`, `test/auth.spec.ts`
- Hydra v26.2.0 Quellcode (Fosite): `strategy_jwt.go`, `claims_jwt.go`, `audience_strategy.go`, `authorize_request_handler.go`, `flow_refresh.go`, `flow_authorize_code_token.go`, `handler.go`; Hydra: `oauth2/session.go`, `consent/handler.go`, `consent/strategy_default.go`, `persistence/sql/persister_consent.go`
- Plattformen: Apple `ASWebAuthenticationSession.Callback.https(host:path:)` (verlangt `webcredentials`), Android Auth Tab (`AuthTabIntent`, https-Redirect mit Digital Asset Links), RFC 8252 §7.2 und §8.6

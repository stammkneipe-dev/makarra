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

| Pfad                                      | Content-Type       | Inhalt                                                                                                                                                                                                                 |
| ----------------------------------------- | ------------------ | ---------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| `/.well-known/apple-app-site-association` | `application/json` | `{"webcredentials":{"apps":["NFA76YYT27.dev.stammkneipe.makarra"]},"applinks":{"details":[{"appIDs":["NFA76YYT27.dev.stammkneipe.makarra"],"components":[{"/":"/auth/app/oauth"},{"/":"/auth/app/account-ready"}]}]}}` |
| `/.well-known/assetlinks.json`            | `application/json` | `[{"relation":["delegate_permission/common.handle_all_urls"],"target":{"namespace":"android_app","package_name":"dev.stammkneipe.makarra","sha256_cert_fingerprints":[…]}}]`                                           |

Regeln für beide: `200` ohne Redirect (Apple und Google folgen keinem), keine Cookie- oder Auth-Prüfung, `Cache-Control: public, max-age=3600`, keine Dateiendung beim AASA. Die `applinks`-Komponenten nennen genau `/auth/app/oauth` und `/auth/app/account-ready`, damit kein anderer Worker-Pfad die App öffnet.

**Android-Fingerprints** (`sha256_cert_fingerprints`, Doppelpunkt-Hex in Großbuchstaben), als Var `ANDROID_CERT_SHA256` (kommagetrennt, kein Secret; Fingerprints sind öffentlich):

| Schlüssel                                                           | Fingerprint                                                                                                                                                        | Wo                                                                                                                 |
| ------------------------------------------------------------------- | ------------------------------------------------------------------------------------------------------------------------------------------------------------------ | ------------------------------------------------------------------------------------------------------------------ |
| Release (Upload-Key; signiert auch die APKs für GitHub und F-Droid) | `4D:84:C2:AD:92:57:9F:DA:B2:A0:31:A8:A9:0B:CF:B8:C5:C4:DA:82:51:F9:CD:7E:B0:F7:7B:47:68:1C:D2:9B`                                                                  | Prod                                                                                                               |
| Play App Signing                                                    | alle SHA-256-Fingerprints unter „App signing key" in der Play Console (bei quantum-ready Signatur drei Schlüssel; Quelle: das Asset-Links-Snippet derselben Seite) | Prod, zusätzlich zum Release, bevor sich die erste Installation aus einem Play-Track anmeldet (auch interner Test) |
| Debug                                                               | Fingerprint des lokalen Debug-Keystores                                                                                                                            | nur Nicht-Prod-Deployments                                                                                         |

Regel: **F-Droid veröffentlicht nur die mit dem Release-Schlüssel signierte APK** (reproduzierbarer Build mit `Binaries` und `AllowedAPKSigningKeys`). Eine von F-Droid selbst signierte APK hat einen anderen Fingerprint, ihr Auth Tab meldet `RESULT_VERIFICATION_FAILED`, und die Anmeldung scheitert. Internal App Sharing signiert mit einem eigenen Test-Zertifikat; der Login-Test `appLinkOpensTheApp` läuft über den internen Test-Track.

Der Debug-Fingerprint steht nie in der Prod-Konfiguration (`wrangler.jsonc`): Der Debug-Keystore liegt ungeschützt auf dem Entwicklerrechner. Prod hat heute keine zweite Umgebung (`wrangler.jsonc` hat keinen `env`-Block), und die Verifikation braucht eine öffentlich erreichbare https-Domain. Bis ein Dev-Deployment existiert, melden sich Debug-Builds per API-Key-Paste an; Unit-Tests der Login-Strecke laufen über die Seams (iOS `WebAuthenticator`, `AppLogin.swift:50-54`; Android ein injizierter Auth-Tab-Launcher).

**Hydra:** `redirect_uris: ["https://makarra.stammkneipe.dev/auth/app/oauth"]` für `makarra-ios` und `makarra-android`, je genau ein Eintrag, nur `https`. Fosite vergleicht exakt; eine zweite, breitere URI wird nie registriert, auch nicht lokal. Ein Code ist 10 Minuten gültig (`ttl.auth_code`, `identity/config/hydra/hydra.yaml:68`) und nur mit dem `code_verifier` einlösbar.

**Worker-Fallback-Seite** `GET /auth/app/oauth`: Öffnet ein Browser die URL statt der App (App nicht installiert, Verknüpfung noch nicht geladen), zeigt der Worker eine statische Seite „In der Makarra-App öffnen" ohne `code` im HTML, mit `Cache-Control: no-store` und `Referrer-Policy: no-referrer`. Er löst den Code nie ein und loggt die Query nicht.

**Callback-Regeln in beiden Apps:** Ein Callback zählt nur, solange ein Login läuft; `state` wird zeitkonstant verglichen; das ausstehende Paar `(state, code_verifier)` ist einmalig und wird bei jedem Callback gelöscht, auch bei `error`. Android hält das Paar über einen Prozess-Neustart hinweg (Custom Tabs überleben den Prozess oft); während `SignedIn`/`Offline` werden Callbacks ignoriert wie heute (`Session.kt:139`).

### Consent

Regel: **Consent wird nur übersprungen, wenn der Client vertraulich ist oder jede seiner Redirect-URIs `https` auf einer verifizierten App-Domain ist.** Für alle anderen Clients zeigt die Consent-UI den Bildschirm mit Client-Namen, auch bei `skip_consent` oder `first_party`. Hydra v26.2.0 entscheidet `skip_consent` nicht selbst: Jeder Flow geht an die Consent-UI, und `skip` meldet nur einen gemerkten Consent; für öffentliche Clients ohne `https`-Redirect ist er immer `false` (`consent/strategy_default.go:509-617`, RFC 8252 §8.6). Die Regel oben ist strenger: Sie prüft jede registrierte Redirect-URI und verlangt einen Host aus der Allowlist. Heute übergeht die UI beides über `isFirstParty` (`identity/ui/lib/consent.ts:12-23`, `identity/ui/app/consent/page.tsx:27`); `isFirstParty` ist damit die einzige Stelle, die die Regel durchsetzt.

Umsetzung im Identity-Repo:

- `isFirstParty(request)` gibt für einen Client mit `token_endpoint_auth_method: none` nur dann `true` zurück, wenn jede URI in `client.redirect_uris` mit `https://` beginnt und ihr Host in einer festen Allowlist steht (`makarra.stammkneipe.dev`). Die Allowlist ist Code, keine Client-Metadaten.
- `request.skip === true` (gemerkter Consent) gilt für öffentliche Clients nur unter derselben Bedingung.
- Die neuen Clients bekommen `skip_consent: true` und `metadata.first_party: true` wie `makarra-web` (`identity/deploy/clients/makarra-web.json:10-11`); die Regel oben macht das sicher, weil ihre einzige Redirect-URI die verifizierte https-URI ist.

`makarra.api` bekommt einen Eintrag in `scopeText` (`identity/ui/lib/consent.ts:69`), damit ein angezeigter Consent keine rohe Scope-Zeichenkette zeigt.

Regel: **Jeder angezeigte Consent, der einem Dienst außerhalb der Makarra-Apps Zugriff gibt, nennt Trainings- und Körpergewichtsdaten und dass sie an diesen Dienst gehen.** Diese Daten können Gesundheitsdaten sein; „Erlauben" ist die ausdrückliche Einwilligung nach Art. 9 Abs. 2 lit. a DSGVO, auf die sich die Datenschutzerklärung stützt (`PRIVACY_URL`, `src/dashboard/site.ts:15`, Abschnitt „Rechtsgrundlage"). Das gilt für die MCP-OAuth-Seite des Workers (`consentPage`, `src/dashboard/consent.ts:44-64`; heute nur „Lesen und Schreiben: Trainings, Pläne, Vorlagen, Gewicht.") und für den `scopeText` von `makarra.api` in der Consent-UI. Der Text nennt den Dienst, die Datenarten, dass der Dienst sie in eigener Verantwortung verarbeitet, und wo der Zugang widerrufen wird. Die Makarra-Apps selbst überspringen den Bildschirm (Regel oben); ihre Daten gehen an keinen Dritten.

Wichtig: Die Consent-UI übernimmt die angeforderte Audience unverändert (`identity/ui/lib/consent.ts:47`). Ohne `audience`-Parameter im Authorize-Request ist die Audience leer, und der Verifier würde jeden Token ablehnen.

### Lebensdauer, Rotation, Erneuerung

Hydra läuft global mit Access 1h und Refresh 720h (30 Tage, gleitend) (`identity/config/hydra/hydra.yaml:65`). Die App-Clients bekommen ihre Lifespans explizit, damit eine spätere globale Änderung sie nicht still verschiebt. Hydra v26.2.0 liest die `authorization_code_grant_*`-Werte nur für den Code-Tausch; jeder Refresh liest `refresh_token_grant_*` und fällt sonst auf den globalen Wert zurück (`client/client.go` `GetEffectiveLifespan`, Fosite `flow_refresh.go`). Deshalb alle vier:

| Client-Feld                                       | Wert   |
| ------------------------------------------------- | ------ |
| `authorization_code_grant_access_token_lifespan`  | `1h`   |
| `authorization_code_grant_refresh_token_lifespan` | `720h` |
| `refresh_token_grant_access_token_lifespan`       | `1h`   |
| `refresh_token_grant_refresh_token_lifespan`      | `720h` |

`makarra-web` und `stammkneipe-billing` bleiben bei den globalen Werten.

**Client-Konfiguration lokal:** `identity/deploy/clients.sh` spricht heute nur per SSH mit dem Prod-Host (`clients.sh:11`, `:54-66`) und erzeugt für jeden Client ein Secret (`:64-72`). Zwei Änderungen im Identity-Repo:

- `clients.sh --local` schickt dieselben JSON-Dateien aus `deploy/clients/` an den lokalen Admin `http://127.0.0.1:4445` (`compose.local.yaml:32`), ohne SSH, mit denselben Upsert-Regeln (`clients.sh:32-47`). Die lokalen Dateien ersetzen nur Issuer-abhängige Werte, nie Lifespans, Scopes oder Audience. Der Worker zeigt mit `.dev.vars` auf den lokalen Issuer `http://localhost:4455` (`config/hydra/hydra.local.yaml:6`).
- Für Clients mit `token_endpoint_auth_method: none` erzeugt das Skript kein Secret, schreibt keine Secret-Datei und gibt keinen Hinweis auf ein Client-Secret aus.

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
- **Kontofälle, beide Plattformen:** Android `SessionState.AccountMissing` und `SessionState.AccountDisabled`, iOS `LoginState.State.accountMissing` und `.accountDisabled`. Beide behalten das Session-JSON `Active` und alle lokalen Daten und refreshen nicht. Ein erfolgreicher Aufruf (etwa `GET /api/profile` beim Wechsel in den Vordergrund) führt zurück nach `signedIn`. Aus `accountMissing` führt der Kontoschritt ([Erste Anmeldung](#erste-anmeldung-aus-der-app)).

`reauthRequired` heißt: die gespeicherte Anmeldung trägt nicht mehr, die App öffnet trotzdem wie im Offline-Zustand, ein Draft bleibt erreichbar, und ein Banner bietet „Erneut anmelden" an (derselbe Authorize-Flow wie oben, mit SSO meist ein Tipp). Android-Schreibvorgänge landen weiter in der Outbox; deren Zeilen warten (`RowOutcome.Hold`, siehe [Android-Fehlerpfade](#android-fehlerpfade)). iOS hat keine API-Outbox; ein Aufruf scheitert sichtbar, die Draft-Datei bleibt (`TrainingModel.signedOut`, `TrainingModel.swift:590`).

Übergänge nach `reauthRequired`:

| Auslöser                                                                                                     | Beispiele                                                                           |
| ------------------------------------------------------------------------------------------------------------ | ----------------------------------------------------------------------------------- |
| Token-Endpoint antwortet beim Refresh `invalid_grant` oder `invalid_client`                                  | Refresh 720h ungenutzt, Familie widerrufen, Consent widerrufen, Client neu angelegt |
| `401` auf einen Access-Token, für den kein Refresh-Token existiert                                           | Legacy-`ft_`/`stk_` widerrufen oder Konto anderswo gelöscht                         |
| `401` mit Widerrufs-`details.reason` (`app_sessions_revoked`, `session_predates_account`) nach einem Refresh | „Alle App-Anmeldungen abmelden", Notfall-Hebel, Konto neu angelegt                  |

Kontofälle (`403 no_account`, `403 account_disabled`) sind kein Sitzungsende: Der Token gilt, das Konto fehlt oder ist gesperrt (siehe [Antworten des Verifiers](#antworten-des-verifiers)). Die Daten bleiben in beiden Fällen.

Der `code` bleibt `unauthorized`; die Unterscheidung steht wie bei `identity_unavailable` in `details.reason` (`src/http.ts:15-22`), damit installierte Builds keinen neuen Code kennen müssen.

Kein Übergang, sondern Wiederholen (`Retry`/`.transport`): Netzfehler, `5xx`, `503 unavailable`, Token-Endpoint nicht erreichbar, und ein `401` direkt nach einem erfolgreichen Refresh ohne Widerrufs-`reason`. Ein Hydra-`200` belegt, dass die Familie lebt; ein `401` darauf ist ein Server- oder Konfigurationsfehler und wird geloggt, nicht als Sitzungsende behandelt. Ein solcher Token löst keinen weiteren Refresh aus: Der Refresher merkt sich den Access-Token, den er zuletzt ausgestellt hat und der danach einen `401` ohne Widerrufs-`reason` bekam. `refresh(failedAccess)` mit genau diesem Token gibt ohne POST `Unavailable` zurück. Der nächste Refresh läuft erst proaktiv vor `accessExpiresAt` oder nach einem Neustart der App. So entsteht höchstens ein Refresh je Access-Lebensdauer und Gerät.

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
- Kein Store löscht auf einen `401` hin; ein endgültiges Sitzungsende schreibt `Expired` (siehe [Sitzungsende ohne Datenverlust](#sitzungsende-ohne-datenverlust)). Nur „Abmelden", Kontolöschung und ein Kontowechsel leeren Store und lokale Daten. Tokens werden nie geloggt (Regeln: [Redaktion](#redaktion)).

### Android-Fehlerpfade

Heute endet jeder Auth-Fehler im Wipe-Sign-out: ein `null`-Token wirft `ApiFailure.Unauthorized(null)` ohne Request (`OkHttpMakarraApi.kt:361`), `Session.restore` ruft bei `Refused` und bei fehlendem Wert `signOutAll()` (`Session.kt:100-118`), `outcomeOf` macht aus `Unauthorized` `RowOutcome.SignOut` (`RowOutcome.kt:52`), und rund 20 ViewModel-Aufrufe melden über `signedIn` ab (`ui/planning/PlanningCalls.kt:136-144`, Callbacks in `AppGraph.kt:131`, `:134`, `:144`, `:184`, `:199`). Eine Hydra-Fehlerantwort ist kein `ErrorBody`, `failure()` machte daraus `Http(400)` und damit `Park` für jede Zeile (`OkHttpMakarraApi.kt:406-419`, `RowOutcome.kt:57-58`).

Regeln (additiv; `android/core/model` benennt nichts um):

1. **Retry in `call`.** `OkHttpMakarraApi.call` (`:356-383`) ist die einzige Stelle, die den Status sieht. Bei `401` auf einer Bearer-Route ruft sie einmal `refresher.refresh(failedAccess)`, baut den Request neu und wiederholt ihn einmal. Der Kommentar „No retries" (`:74`) wird zu „genau ein Auth-Retry, kein Transport-Retry".
2. **Bearer-Provider.** Liefert `null` nur, wenn nichts gespeichert ist. Scheitert ein proaktiver Refresh mit `Unavailable`, sendet er den alten Access-Token; offline wird daraus `Network` → `Retry`. Er wirft nur `ApiFailure`, sodass `OutboxFlusher.attempt` (`OutboxFlusher.kt:64-72`) jeden Fehler fängt.
3. **Token-Endpoint eigen.** Antworten von `/oauth2/token` laufen nie durch `failure()`. Der Refresher liefert `Refreshed | Rejected | Unavailable`: `invalid_grant`/`invalid_client` → `Rejected`; Netz, `5xx`, unlesbarer Body → `Unavailable`.
4. **Neues `ApiFailure.ReauthRequired`** (`Ports.kt:262`). `call` wirft es bei `Rejected`, bei einem `401` auf einen Legacy-Token ohne Refresh-Token und bei einem `401` mit Widerrufs-`details.reason` nach dem Retry. Ein `401` nach erfolgreichem Refresh ohne Widerrufs-`reason` wird `ApiFailure.Unavailable(null)` und geloggt.
5. **Neues `RowOutcome.Hold`.** `Unauthorized` und `ReauthRequired` → `Hold`: Flush stoppen, keinen Versuch zählen (`markAttempt` bleibt aus, `OutboxFlusher.kt:81`), keine Zeile parken oder löschen. Der Flusher meldet einen `Hold` je nach Fehler: `AccountBlocked(block)` → `onAccountBlocked(block)`, sonst `onReauthRequired` (`OutboxFlusher.kt:37`, `:84-86`); `onUnauthorized` entfällt. `RowOutcome.SignOut` hat damit keine Zelle mehr und entfällt.
6. **Session.** `Session.markReauthRequired()` setzt `SessionState.ReauthRequired` und schreibt `Expired`; es ruft nie `signOutAll()`. Alle `signedIn`-/`authorized`-Callbacks bekommen diese Funktion statt `session.signOut()`. `restore()`: `Refused` → `ReauthRequired`, nichts gespeichert → `SignedOut` ohne Wipe. `signOut()` bleibt nur für den Abmelden-Knopf (`AppGraph.kt:216`). `Session.markAccountBlocked(block)`: `NoAccount` → `AccountMissing`, `Disabled` → `AccountDisabled`; schreibt nichts, ruft nie `signOutAll()` oder `markReauthRequired()`. Die `signedIn`-/`authorized`-Callbacks rufen es bei `ApiFailure.AccountBlocked`.
7. **Ein Refresher pro Prozess**, in `AppGraph`, nie für `apiWith` (`AppGraph.kt:125`). `refresh(failedAccess)`: weicht der gespeicherte Access-Token von `failedAccess` ab, gibt er den gespeicherten zurück; ist `failedAccess` der zuletzt ausgestellte und schon nach dem Refresh abgelehnte Token (siehe [Übergänge](#sitzungsende-ohne-datenverlust)), startet er keinen POST; sonst startet oder teilt er den einen POST, speichert das Paar und gibt es zurück. Er liest das Refresh-Token innerhalb seines Locks, ruft nie `Session` (deren `Mutex` hält `restore()` über `check(api)`, `Session.kt:100-118`) und nie den Outbox-Lock. Scheitert das Speichern nach einem `200` (`KeystoreTokenStore.kt:61-72` wirft), bleibt das neue Paar im Speicher, das Speichern wird wiederholt, das alte Refresh-Token wird nie wieder benutzt.
8. Nach dem Re-Login mit gleicher `account_id` flusht die App sofort; gehaltene Zeilen gehen in Reihenfolge raus.

`426 client_outdated` ist kein Sitzungsende. Den Mindestversions-Gate baut der Branch `feat/client-version-gate` (ADR-027, dort `ApiFailure.ClientOutdated` → `Retry`); dieses Design setzt ihn nicht voraus; die Handoff-Abschaltung nutzt ihn, wenn er live ist.

### iOS-Fehlerpfade

Heute geht jeder Aufruf durch `LoginState.send` (`LoginState.swift:65-74`); `handle` meldet bei `.unauthorized` ab (`:166-168`), `restore()` bei `.rejected` (`:97`). `signOut()` löscht den Keychain-Eintrag und leert Katalog, Maschinen-Einstellungen und Entitlements (`:157-163`); die Draft-Datei bleibt (`TrainingModel.swift:590`). iOS verliert also keine Trainingsdaten, aber die Anmeldung. Eine Hydra-Fehlerantwort wäre `.unexpectedStatus(400, …)` (`APIClient.swift:103-110`): keine Abmeldung, aber ein Refresh bei jedem Aufruf.

Regeln, dieselben wie Android:

1. **Retry in `APIClient.send`**: bei `401` einmal über den `SessionRefresher` erneuern, Request neu bauen, einmal wiederholen. Proaktiver Refresh in `send` vor `makeRequest` (`APIClient.swift:149`); bei `Unavailable` den alten Token senden.
2. **Token-Endpoint eigen**: eigener Decoder, nie `APIClient.send`. `Rejected` / `Unavailable` wie Android.
3. **Neuer Fall `APIError.reauthRequired`** (`ios/Makarra/Models/ErrorBody.swift:37-57`), additiv, für dieselben drei Auslöser wie `ApiFailure.ReauthRequired`. Ein `401` nach erfolgreichem Refresh ohne Widerrufs-`reason` wird `.transport`, geloggt.
4. **`LoginState.handle`**: `.reauthRequired` und `.unauthorized` → `markReauthRequired()`: Zustand `.reauthRequired`, Keychain auf `Expired`, Stores bleiben. `restore()`: `.rejected` → `.reauthRequired`. `signOut()` bleibt nur für „Abmelden" (`SettingsModel.swift:107`) und Kontolöschung (`LoginState.swift:85`). `.accountBlocked(.noAccount)` → `.accountMissing`, `.accountBlocked(.disabled)` → `.accountDisabled`; der Keychain-Eintrag bleibt `Active`, die Stores bleiben, kein Refresh, kein `signOut()`.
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

- **Signatur:** Header-`alg` muss genau `RS256` sein, sonst `401`; geprüft wird immer mit fest `RS256` und dem Schlüssel zur `kid`, nie mit einem Wert aus dem Header. `kid` ist Pflicht.
- **Claims:** `iss === OIDC_ORY_ISSUER`; `aud` enthält `makarra-api`; `exp`/`nbf`/`iat` mit Leeway (`nbf` ist vorhanden, solange `oauth2.exclude_not_before_claim` nicht gesetzt ist); `sub` nicht leer.
- **Scopes:** Hydra schreibt standardmäßig `scp` als Liste, nicht `scope` (`strategies.jwt.scope_claim` default `list`, Fosite `claims_jwt.go`). Der Verifier liest `scp` (Array); nur wenn `scp` fehlt, liest er `scope` (String, durch Leerzeichen getrennt). Er verlangt `makarra.api`.
- **Client:** `client_id` ist Pflicht und muss exakt in `APP_JWT_CLIENTS` stehen (Var, Default `makarra-ios,makarra-android`). Hydra v26.2.0 schreibt `client_id` in jedes JWT-Access-Token und behandelt ihn als reservierten Claim, den Consent-Extras nicht überschreiben (`oauth2/session.go`, `GetJWTClaims`). Fehlt er oder steht ein anderer Client darin → `401`. Damit gilt der App-Pfad nur für die beiden App-Clients, auch wenn später ein weiterer Client `makarra-api` in seine Audience-Allowlist bekommt.
- **Token-Art:** `aud` ∋ `makarra-api`, `scp` ∋ `makarra.api` und `client_id` ∈ `APP_JWT_CLIENTS` zusammen trennen App-Access-Tokens von ID-Tokens und allen anderen JWTs aus derselben JWKS. ID-Tokens tragen `aud = [client_id]` und kein `scp` (Fosite `handler.go:1444`). `typ` wird nicht verlangt; Hydra setzt kein `at+jwt`.
- **Format:** genau drei Segmente, striktes base64url, Header und Payload per Zod gelesen, Länge vor jeder Kryptografie auf 8 KB begrenzt. `jku`, `x5u`, `jwk`, `x5c` werden ignoriert, `crit` wird abgelehnt. `iat` und `exp` sind Pflicht, und `0 < exp - iat <= 3600 + 60`, damit eine falsch konfigurierte Lifespan sichtbar scheitert.
- **Kontogeneration:** `ext.consent_at` (ganze Unix-Sekunden) ist Pflicht; fehlt er → `401` `invalid_token`. Ist `consent_at < auth_identities.linked_at - 60` → `401`, `details.reason: "session_predates_account"`. Die Zeile wird per Zod gelesen; `linkedAt` ist dort schon Unix-Sekunden (`linked_at` ist ISO-Text). Begründung und Herkunft: [Kontogeneration](#kontogeneration).
- **Konto-Zuordnung:** Neue Lesung `findBearerUser(db, issuer, sub)` in `src/db/users.ts`, eine indizierte Abfrage `auth_identities JOIN users`, Ergebnis als Union `{kind:"user", userId, linkedAt, disabledAt, appSessionsRevokedAt} | {kind:"unknown"}`. `findIdentity` (`src/db/users.ts:139-153`) bleibt unverändert für den Login (`src/identity.ts:93`, `:116`); der Login prüft `disabled_at` selbst (siehe [Sperre](#sperre-alle-zugänge)). Im Bearer-Pfad wird nie ein Konto angelegt.

### Reihenfolge der Prüfung

Regel: **Der Verifier prüft in dieser Reihenfolge; die erste scheiternde Zeile bestimmt die Antwort.** Sie gilt für jeden Bearer ohne `ft_`/`stk_`-Präfix mit genau drei Segmenten. Jeder `401` trägt `WWW-Authenticate: Bearer error="invalid_token"`, jeder `503` trägt `Retry-After` und den Body aus [JWKS](#jwks).

| #   | Prüfung                                                                                                                                                                   | Scheitert →      | `details.reason`           | Telemetrie `reason`                               |
| --- | ------------------------------------------------------------------------------------------------------------------------------------------------------------------------- | ---------------- | -------------------------- | ------------------------------------------------- |
| 1   | `APP_JWT_AUTH=on`; `APP_JWT_CLIENTS` lesbar und nicht leer; `APP_JWT_NOT_BEFORE` leer oder lesbar                                                                         | `503`            | wie [JWKS](#jwks)          | `config`                                          |
| 2   | ≤ 8 KB, striktes base64url, Header und Payload per Zod                                                                                                                    | `401`            | —                          | `too_large`, `format`                             |
| 3   | Header: `alg` = `RS256`, `kid` vorhanden, kein `crit`                                                                                                                     | `401`            | —                          | `format`                                          |
| 4   | Schlüssel zur `kid` (Tabelle in [JWKS](#jwks))                                                                                                                            | `401` bzw. `503` | — bzw. wie [JWKS](#jwks)   | `kid_unknown`; `kid_cooldown`, `jwks_unavailable` |
| 5   | RS256-Signatur mit diesem Schlüssel                                                                                                                                       | `401`            | —                          | `signature`                                       |
| 6   | `iss`; `aud` ∋ `makarra-api`; `scp` ∋ `makarra.api`; `client_id` ∈ `APP_JWT_CLIENTS`; `sub` nicht leer; `iat`, `exp`, `0 < exp − iat ≤ 3660`; `ext.consent_at` ganze Zahl | `401`            | —                          | `issuer`, `audience`, `scope`, `client`, `format` |
| 7   | `exp + 60 > jetzt`                                                                                                                                                        | `401`            | —                          | `expired`                                         |
| 8   | `iat ≤ jetzt + 60` und `nbf ≤ jetzt + 60`                                                                                                                                 | `503`            | wie [JWKS](#jwks)          | `clock_ahead`                                     |
| 9   | `findBearerUser` antwortet (kein D1-Fehler)                                                                                                                               | `503`            | wie [JWKS](#jwks)          | `account_lookup`                                  |
| 10  | Konto vorhanden                                                                                                                                                           | `403`            | `no_account`               | —                                                 |
| 11  | `disabled_at` leer                                                                                                                                                        | `403`            | `account_disabled`         | —                                                 |
| 12  | `iat ≥ APP_JWT_NOT_BEFORE`, falls gesetzt                                                                                                                                 | `401`            | `app_sessions_revoked`     | —                                                 |
| 13  | `ext.consent_at > app_sessions_revoked_at + 60`, falls gesetzt                                                                                                            | `401`            | `app_sessions_revoked`     | —                                                 |
| 14  | `ext.consent_at ≥ linked_at − 60`                                                                                                                                         | `401`            | `session_predates_account` | —                                                 |

Die Signatur kommt vor jedem Claim, also geht ein `503` wegen Uhrdrift (Zeile 8) nur an einen signierten, sonst gültigen Token. Kontofakten (10, 11) kommen vor beiden Widerrufsgrenzen (12, 13): Ein gesperrtes oder fehlendes Konto bekommt immer seinen `403`, egal wann der Cron lief oder ob `APP_JWT_NOT_BEFORE` gesetzt ist. Das kostet bei global widerrufenen Tokens eine D1-Lesung.

`BearerAuth` (`src/bearer.ts:10-13`) bekommt dafür `{ kind: "no_account" }` und `{ kind: "revoked", reason: "app_sessions_revoked" | "session_predates_account" }` zusätzlich zu `disabled` ([Sperre](#sperre-alle-zugänge)) und `unavailable`. `requireUser` bildet genau diese Tabelle ab.

### Antworten des Verifiers

Die Apps verzweigen nur über Status und `details.reason`. Beide legt [Reihenfolge der Prüfung](#reihenfolge-der-prüfung) fest; diese Tabelle sagt nur, was die App daraus macht:

| Fall                                                                                            | Antwort                                                                        | App                                                                                                                                    |
| ----------------------------------------------------------------------------------------------- | ------------------------------------------------------------------------------ | -------------------------------------------------------------------------------------------------------------------------------------- |
| Token ungültig: `exp`, Signatur, `iss`, `aud`, `scp`, `client_id`, `kid` fehlt im frischen Satz | `401` + `WWW-Authenticate: Bearer error="invalid_token"`                       | einmal Refresh, einmal Retry                                                                                                           |
| Token älter als ein Widerruf: `APP_JWT_NOT_BEFORE`, `app_sessions_revoked_at`, Kontogeneration  | `401`, `details.reason` `app_sessions_revoked` oder `session_predates_account` | einmal Refresh, einmal Retry; scheitert der Refresh (`Rejected`) oder kommt danach wieder `401` mit dieser `reason` → `reauthRequired` |
| `sub` ohne Makarra-Konto                                                                        | `403` `forbidden`, `details.reason: "no_account"`                              | Kontoseite (siehe [Erste Anmeldung](#erste-anmeldung-aus-der-app))                                                                     |
| Konto gesperrt (`disabled_at`)                                                                  | `403` `forbidden`, `details.reason: "account_disabled"`                        | „Konto gesperrt", Outbox hält, kein Retry                                                                                              |
| Prüfung gerade nicht möglich                                                                    | `503` + `Retry-After`                                                          | wiederholen                                                                                                                            |

`403` statt `401` für Kontofälle: Der Token ist gültig, ein Refresh ändert nichts, und ein `401` würde einen Refresh-Kreis auslösen. Installierte Builds senden keine JWTs, sie sehen diese Antworten nie.

Neue Fehlerfälle in den Apps, additiv: Android `ApiFailure.AccountBlocked(reason: AccountBlock)` mit `enum class AccountBlock { NoAccount, Disabled }` (`Ports.kt:262`), gebaut in `failure()` aus `403` + `details.reason` (`OkHttpMakarraApi.kt:406-419`); `outcomeOf` → `RowOutcome.Hold`. iOS `APIError.accountBlocked(AccountBlock)` in `APIError.init(_:)` (`ios/Makarra/Models/ErrorBody.swift:65-75`). Ein `403` ohne diese `reason` bleibt `Forbidden`/`.forbidden` wie heute (Tier, ADR-018).

### Erste Anmeldung aus der App

Regel: **Makarra-Konten entstehen nur im Worker-Login, mit denselben Prüfungen wie im Web.** Der App-Flow läuft an Hydra direkt und erreicht den Worker erst mit dem ersten `/api/*`-Aufruf. Ein `sub` ohne Konto bekommt `403 no_account`; die App führt dann einen einmaligen Kontoschritt im Worker aus.

Ablauf:

1. Nach dem Code-Tausch ruft die App `GET /api/profile`. `403 no_account` → Android `SessionState.AccountMissing`, iOS `LoginState.State.accountMissing`. Das Session-JSON bleibt `Active`; lokale Daten bleiben.
2. Die App öffnet im selben Login-Browser (`ASWebAuthenticationSession` nicht ephemeral, `AppLogin.swift:88`; Auth Tab teilt die Chrome-Cookies) `https://makarra.stammkneipe.dev/auth/oidc/ory/start?client=app_account`, Callback `https://makarra.stammkneipe.dev/auth/app/account-ready`. Die Ory-Session aus dem gerade beendeten Login macht den Schritt meist zu einem Tipp (K13).
3. Der Worker führt den bestehenden Login unverändert aus (`completeCallback`, `src/routes/login-callback.ts:21-56`): Browserbindung über `stateBoundToBrowser` (`:33`), einmalige Transaktion (`:38`), verifiziertes ID-Token des vertraulichen `makarra-web`-Clients (`:43`, `src/oidc.ts:252`), dann `resolveUserIdentity` (`src/identity.ts:87-108`):
   - bekannte Identität → Konto;
   - `requireEmailVerified` und `email_verified !== true` → Abbruch `email_not_verified` (`src/identity.ts:97-101`; `email_verified` kommt nur aus der verifizierten Kratos-Adresse, `identity/ui/lib/consent.ts:25-34`);
   - Legacy-Übernahme nach ADR-015 über `takeOverLegacy` (`src/identity.ts:48-81`): nur mit verifizierter E-Mail (`:54`), nur bei genau einem nicht verknüpften Treffer (`:60-70`);
   - sonst Bestätigungsseite „Neues Konto anlegen" (`askBeforeSignup`, `src/routes/signup.ts:24-51`), `POST /auth/signup` → `confirmSignup` (`src/identity.ts:110-125`).
4. `finishLogin` (`src/routes/login-finish.ts:22-54`) bekommt einen Zweig `app_account`: kein Session-Cookie, kein Handoff-Code, kein Credential; `302` auf `/auth/app/account-ready`. Abbrüche mit bekanntem Client gehen auf `/auth/app/account-ready?error=<reason>` statt `/login?error=…` (`src/http.ts:62-72`). Abbrüche vor dem Lesen der Transaktion (`state`, `expired`) bleiben bei `/login?error=…`; die App sieht dann einen abgebrochenen Schritt und bietet ihn erneut an.
5. Die App startet danach genau einen neuen Authorize-Flow (über die Ory-Session ohne Eingabe), weil der erste Token vor dem Konto ausgestellt wurde (siehe [Kontogeneration](#kontogeneration)), und ruft `GET /api/profile`. Die App ersetzt dabei das Session-JSON samt Refresh-Token aus dem ersten Login; die erste Kette wird nicht weiter refresht. Erfolg → `signedIn`, `account_id` speichern (Regeln aus [Sitzungsende ohne Datenverlust](#sitzungsende-ohne-datenverlust)). Weiter `403 no_account` → Meldung „Anmeldung und Konto passen nicht zusammen", Login erneut anbieten; keine Schleife.

Daten: `client=app_account` kommt in `loginClientSchema` (`src/schemas.ts:10`); eine Migration baut `login_transactions.client` und `pending_signups.client` mit dem neuen Wert neu, wie `migrations/0027_android_login_client.sql`. `pending_signups.client` trägt den Wert durch die Bestätigung (`src/routes/signup.ts:38`, `:71`). AASA-`components` und der Android-Filter nennen `/auth/app/account-ready` zusätzlich zu `/auth/app/oauth`.

### Kontogeneration

Regel: **Ein App-Token gilt nur für das Konto, das zum Zeitpunkt seines Consents mit `sub` verknüpft war.** Nach Löschung und Neuanlage mit demselben `sub` (die Kratos-Identität überlebt das Makarra-Konto) gelten weder alte JWTs noch Tokens aus alten Refresh-Ketten für das neue Konto.

Gewählt: **Generation über den Consent-Zeitpunkt**, kein Tombstone.

- Die Consent-UI setzt in `acceptConsent` zusätzlich `session.access_token = { consent_at: <Unix-Sekunden> }` (`identity/ui/lib/consent.ts:43-51`, heute nur `id_token`). Hydra spiegelt das als `ext.consent_at` in jedes Access-Token und übernimmt die Session bei jedem Refresh (Fosite `flow_refresh.go`, `SetSession(originalRequest.GetSession().Clone())`). Jedes Token einer Kette trägt also den Zeitpunkt ihres Consents. `ext` entsteht nur mit `oauth2.mirror_top_level_claims: true` (v26.2.0-Default); die Identity-Konfiguration setzt den Wert nie auf `false`, K9 liest `ext.consent_at`.
- Der Worker vergleicht mit `auth_identities.linked_at` (`migrations/0001_init.sql:12`, gesetzt bei Kontoanlage `src/db/users.ts:173` und Legacy-Übernahme `src/db/legacy-link.ts:84`), gelesen in `findBearerUser`. Eine Neuanlage schreibt eine neue Zeile mit neuem `linked_at`; jede ältere Kette fällt durch.
- 60 Sekunden Toleranz gegen Uhrdrift zwischen Identity-Host und Worker. Der Kontoschritt aus [Erste Anmeldung](#erste-anmeldung-aus-der-app) startet deshalb einen neuen Authorize-Flow, statt den ersten Token weiter zu nutzen. Folge der Toleranz: Ein Consent bis 60 s vor `linked_at` zählt zum neuen Konto; wer innerhalb dieser 60 s löscht und neu anlegt, behält einen Access-Token der alten Kette höchstens bis `exp`, ihr Refresh ist durch den Hydra-Widerruf schon tot.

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
- Scopes der App-Clients: `offline_access` für den Refresh-Token, `makarra.api` für die Ressource; kein `openid` (siehe Ablauf Schritt 1). Der Client-`scope`-String muss `makarra.api` enthalten; `strategies.scope: exact` heißt keine Hierarchie (`hydra.yaml:48`). Ein Scope für alle App-Routen reicht; feinere Scopes sind später.
- Die Apps dürfen weder den `makarra-web`-Client noch ein Secret benutzen.

### API-Keys ausstellen

Regel: **Ein langlebiger `stk_`-Key entsteht nur nach einer frischen Anmeldung im Browser, nie mit einem App-JWT.** Ein App-JWT lebt eine Stunde; ein daraus ausgestellter Key würde diese Grenze aufheben.

Heute stellen zwei Wege Keys aus, beide über `createApiToken` → `issueTalosKey` (`src/api-keys.ts:73-84`, `src/talos.ts:127-150`):

| Weg                                                      | Heute                                              | Neu                                                                                    |
| -------------------------------------------------------- | -------------------------------------------------- | -------------------------------------------------------------------------------------- |
| Dashboard-Formular `POST /tokens`                        | Cookie-Session (`src/routes/token-forms.ts:27-46`) | Cookie-Session **und** frische Anmeldung (unten)                                       |
| `POST /api/tokens` mit App-JWT                           | —                                                  | `403` `forbidden`, `details.reason: "fresh_login_required"`                            |
| `POST /api/tokens` mit `ft_`/`stk_`                      | `requireUser` (`src/routes/api.ts:59-75`)          | unverändert: dokumentierter API-Vertrag, der Aufrufer hält schon einen langlebigen Key |
| `GET /api/tokens`, `DELETE /api/tokens/{id}` mit App-JWT | —                                                  | erlaubt (Liste und Widerruf in den Apps, `OpenApiLockTest.kt:137-138`)                 |

Dafür trägt `BearerAuth` die Zugangsart: `{ kind: "user", userId, via: "jwt" | "ft" | "stk" }` (`src/bearer.ts:10-13`), und `requireUser` setzt sie in den Kontext. Die Apps verlieren nichts: Beide öffnen zum Anlegen das Dashboard im Browser (`ios/Makarra/Features/Einstellungen/ApiTokensView.swift:26`, `android/…/ui/settings/SettingsRoute.kt:105`).

**Frisch** heißt: Die Ory-Anmeldung dieser Browser-Session liegt höchstens 10 Minuten zurück, gemessen an `auth_time` aus dem ID-Token, nicht am Zeitpunkt des Worker-Logins.

- `sessions` bekommt `authenticated_at` (ISO, nullable). `issueSession` (`src/auth.ts:208`) schreibt `auth_time` aus dem geprüften ID-Token; `IdentityClaims` (`src/oidc.ts:26-38`) liest `auth_time` als optionale Zahl. Fehlt sie, ist die Session nie frisch.
- Ist die Session nicht frisch, leitet `POST /tokens` auf `/auth/oidc/ory/start?client=web&fresh=1` um. Der Start setzt im Authorize-Request `prompt=login` und `max_age=600` (`OidcClient.authorizationUrl`, `src/oidc.ts:187-202`) und merkt `max_age` in `login_transactions` (neue Spalte). Der Callback prüft mit `openid-client` `maxAge` (`authorizationCodeGrant`, `src/oidc.ts:205`), dass `auth_time` vorhanden und jünger als 600 Sekunden ist; sonst `/login?error=fresh_login_required`. Danach landet der Nutzer wieder im Dashboard und sendet das Formular erneut.
- Identity-UI: Bei `prompt=login` oder `max_age` erzwingt die Login-Seite eine erneute Eingabe über Kratos `refresh=true` (`identity/ui/lib/ory.ts:89` reicht `refresh` schon durch). `auth_time` muss diese Eingabe abbilden, nicht nur den Zeitpunkt, zu dem Hydra den Login übernimmt; das belegt der Smoke K11, bevor der Worker-PR die Regel scharf schaltet.

## Widerruf und Abmelden

Ein JWT ist bis `exp` nicht widerrufbar. Die Begrenzung ist die Access-TTL.

- **App-Abmeldung (App besitzt es):** Refresh-Token bei `/oauth2/revoke` widerrufen (public client: `client_id` im Body, `token_endpoint_auth_method: none`; K3), Access-Token lokal löschen, Session-JSON entfernen. Der Access-Token lebt höchstens bis `exp`. „Abmelden" beendet nicht die Ory-Anmeldung im Browser (`prefersEphemeralWebBrowserSession = false`, `AppLogin.swift:88`; Auth Tab teilt Chrome-Cookies); der nächste Login ist deshalb meist ein Tipp.
- **Worker-Widerruf (Worker besitzt es):** bei Kontolöschung und bei Sperre/Denylist widerruft der Worker über die Hydra-Admin-API die Consent-Sessions des Subjekts **je App-Client** (ein POST an die [Gate-Route](#gate-route-für-den-app-session-widerruf), die beide App-Clients widerruft). Kein Login-Session-Widerruf: Er widerruft keine Tokens und beendet die Kratos-Session nicht, würde aber das Subjekt aus jeder stammkneipe-App abmelden (Hydra v26.2.0 `RevokeSubjectLoginSession`, `persistence/sql/persister_consent.go`). Nie `all=true`: das träfe auch `makarra-web` und `stammkneipe-billing` (Hydra v26.2.0 `consent/handler.go`, `revokeOAuth2ConsentSessions`). Der Consent-Widerruf löscht die Refresh-Tokens des Clients, holt aber keine bereits ausgegebenen JWTs zurück; dafür sorgen `disabled_at`, `app_sessions_revoked_at` und die Kontogeneration im Verifier. Erfolg ist eine `2xx`-Antwort der Gate-Route (`gateSend`, `src/identity-gate.ts:95-108`; der Endpunkt antwortet nur `204`); jede andere Antwort, auch Traefiks `404`, ist `unavailable` (Ablauf je Auslöser: [Kontolöschung](#kontolöschung), [Sperre](#sperre-alle-zugänge), „Alle App-Anmeldungen abmelden" unten).
- **„Alle App-Anmeldungen abmelden" (Nutzer besitzt es):** Ersatz für den heutigen Einzelwiderruf eines Geräte-Tokens (`src/dashboard/tokens.ts:33-38`, `src/routes/token-forms.ts:49`), der für JWT-Sessions entfällt, weil sie in keiner Token-Liste stehen. Ablauf:
  1. Dashboard-Formular `POST /app-sessions/revoke`, gleiche Cookie-Session und gleicher Formularschutz wie die Token-Formulare (`src/routes/token-forms.ts`).
  2. Der Worker ruft einmal die [Gate-Route](#gate-route-für-den-app-session-widerruf). Der Aufruf ist idempotent.
  3. Erst wenn die Gate-Route mit `2xx` antwortet (sie antwortet nur `204`, und nur nach beiden Widerrufen), liest der Worker die Uhr und setzt `users.app_sessions_revoked_at = <jetzt in Unix-Sekunden, aufgerundet>`; die Zeit wird nie vor dem Widerruf gelesen. Gate oder Hydra nicht erreichbar, eine andere Antwort, ein Timeout oder ein D1-Fehler beim Setzen → `503`, das Dashboard meldet „nicht abgemeldet, bitte erneut versuchen". Nie „erledigt" ohne Widerruf und Stempel; ein erneuter Versuch ist sicher.
  4. Der Verifier lehnt in derselben `findBearerUser`-Lesung jeden App-JWT mit `ext.consent_at <= users.app_sessions_revoked_at + 60` ab: `401`, `details.reason: "app_sessions_revoked"`. Verglichen wird der Consent der Kette, nicht `iat`: Auch eine Kette, die der Hydra-Widerruf verfehlt hat, bleibt gesperrt (Begründung wie [Kontogeneration](#kontogeneration)). Die 60 s decken Uhrdrift zwischen Identity-Host und Worker; eine neue App-Anmeldung in der ersten Minute nach dem Abmelden gilt deshalb noch als widerrufen, und das Dashboard sagt „Abgemeldet. Neu anmelden ist in einer Minute möglich." Die Sperre wirkt sofort, nicht erst nach `exp`.
  5. Jedes App-Gerät des Nutzers geht beim nächsten Aufruf nach `reauthRequired`: der Refresh scheitert mit `invalid_grant`, lokale Daten bleiben, ein Re-Login stellt die Session wieder her.

  Umfang: alle App-Geräte eines Nutzers, nicht ein einzelnes Gerät; Web-Login und API-Keys bleiben. Der Knopf beendet App-Anmeldungen, nicht die Ory-Anmeldung: ein Gerät mit gültiger Kratos-Session kann sich danach mit einem Tipp neu anmelden. Einzelgeräte-Widerruf ist eine spätere Option (Hydra v26.2.0 widerruft auch je `consent_request_id`).

- **Zugriffsweg für Hydra Admin:** siehe [Gate-Route für den App-Session-Widerruf](#gate-route-für-den-app-session-widerruf).

### Gate-Route für den App-Session-Widerruf

Heute ist Hydra Admin (`:4445`) nirgends geroutet; das Gate bedient nur Talos und Keto (`identity/compose.prod.yaml:66-100`). Das bleibt so: Hydra Admin hat keine eigene Authentifizierung, und eine Traefik-Regel auf Query-Parameter legt den Client nicht verlässlich fest (Traefik prüft bei doppelten Schlüsseln jeden Wert, Hydra liest den ersten). Deshalb steht die Client-Liste im Code eines eigenen Endpunkts.

Regel: **Das Gate erlaubt genau eine Operation: die App-Sessions eines Subjekts für `makarra-ios` und `makarra-android` widerrufen.** Die Client-Liste steht im Code von `identity/ui`, nicht im Request. Es gibt keinen Weg zu `all`, `consent_request_id`, Login-Sessions oder anderen Clients. Der Widerruf trifft Tokens: Hydra löscht Access- und Refresh-Zeilen der betroffenen Consents in einer Transaktion (`persistence/sql/persister_consent.go`).

**Endpunkt in `identity/ui`:** `POST /internal/makarra/app-sessions/revoke`, Body `{"subject":"<uuid>"}`, Route `ui/app/internal/makarra/app-sessions/revoke/route.ts`, Logik in `ui/lib/app-sessions.ts`.

- `subject` muss eine UUID in Kleinbuchstaben sein, sonst `400`. Ein anderer Body → `400`.
- Für jeden Client aus der festen Liste `["makarra-ios", "makarra-android"]` ein Aufruf `oauth2.revokeOAuth2ConsentSessions({ subject, client })` über den bestehenden Admin-Client (`identity/ui/lib/ory.ts:46`). Hydra antwortet `204` auch ohne passende Zeilen; der Aufruf ist idempotent.
- `204` nur, wenn beide Aufrufe gelingen; sonst `503`. Ein Teilerfolg ist ein Fehler, der Worker wiederholt den ganzen Aufruf.
- Der Handler prüft zusätzlich, dass der `Host` `gate.auth.stammkneipe.dev` ist, sonst `404`.
- Kein Log mit `subject`; nur Status.

**Traefik (`identity/compose.prod.yaml`, Labels von `identity-ui`):**

- Neuer Router `identity-gate-ui`: `Host(gate.auth.stammkneipe.dev) && Header(X-Identity-Gate, ${GATE_SECRET}) && Method(POST) && Path(/internal/makarra/app-sessions/revoke)`, `tls.options: identity-gate-mtls@file`, `middlewares: identity-gate-strip`, Service `identity-ui`. Fehlt eine der beiden Zeilen, darf der Deploy nicht durchlaufen; jeder Router auf dem Gate-Host braucht die mTLS-Option (`compose.prod.yaml:25-26`).
- Der öffentliche Router `identity-ui` wird `Host(auth.stammkneipe.dev) && !PathPrefix(/internal/)`. Damit ist `/internal/` nur über das Gate erreichbar.

**Worker (`src/hydra-admin.ts`):** `gateSend(gate, "POST", "/internal/makarra/app-sessions/revoke", JSON.stringify({ subject }))` (`src/identity-gate.ts:95-108`). `subject` kommt aus `findOryIdentityId` (`src/db/ory-identity.ts:10-24`) und wird per Zod als UUID geparst. Nur `2xx` ist Erfolg; Traefiks `404` ist ein Fehler, nie „nichts zu widerrufen". Das Subjekt steht nur im Body, nie in Pfad oder Query, also nie im Log (`logPath`, `src/identity-gate.ts:33-36`) oder in einer Trace-URL ([Redaktion](#redaktion)).

**Test-Double:** `test/identity-gate.ts` bekommt die Regel (`POST` + exakter Pfad → `identity-ui`) und einen Double, der jeden Body protokolliert.

**Deploy-Probe** in `identity/deploy/deploy.sh` neben `check_gate_mtls` (`:70-77`), Teil von K7:

- ohne Client-Zertifikat → TLS-Fehler, kein HTTP-Status;
- `POST https://auth.stammkneipe.dev/internal/makarra/app-sessions/revoke` (öffentlicher Host) → `404`;
- mit Zertifikat und Header: `GET` auf den Pfad → `404`; `POST` mit `{"subject":"x"}` → `400`;
- mit Zertifikat und Header, Test-Subjekt mit Consents für `makarra-ios` und `makarra-web` → `204`, danach lebt der `makarra-web`-Consent noch.

### Kontolöschung

Regel: **Der Hydra-Widerruf läuft vor `deleteUser`. Scheitert er, wird nichts gelöscht.** Heute löscht `DELETE /api/account` zuerst D1 und widerruft danach Talos und Keto best effort (`src/routes/account.ts:70-75`). Für Talos und Keto bleibt das richtig: Ein Talos-Key ohne D1-Nutzer bekommt `401` (`src/bearer.ts:72-73`), ein verwaistes Keto-Tupel gewährt nichts. Eine Hydra-Kette hängt dagegen an `sub`, und `sub` überlebt das Makarra-Konto.

Ablauf in `DELETE /api/account` (`src/routes/account.ts:51-78`):

1. Body und E-Mail prüfen wie heute (`:53-68`).
2. Subjekt lesen: `findOryIdentityId(db, OIDC_ORY_ISSUER, userId)` (`src/db/ory-identity.ts:10-24`), vor der Kaskade, die `auth_identities` entfernt. Zod-Parse als UUID; das Subjekt geht nur in den JSON-Body. Kein Subjekt (nie über Ory angemeldet) → weiter mit Schritt 4.
3. App-Session-Widerruf über die [Gate-Route](#gate-route-für-den-app-session-widerruf) (`gateSend("POST", …)`, `src/identity-gate.ts:95-108`). Der Endpunkt antwortet `204` auch ohne passende Consents; der Aufruf ist idempotent. Jede andere Antwort oder ein Timeout → `503` + `Retry-After` mit `unavailableBody()` (`src/http.ts:15`), D1 bleibt unverändert, geloggt nur Methode, Pfad und Status (`logPath`, `src/identity-gate.ts:33-36`).
4. `deleteUser` (`src/db/account.ts:102-104`).
5. Talos und Keto best effort wie heute (`src/routes/account.ts:72-75`).

Die Apps verhalten sich schon richtig: Android meldet nur bei Erfolg ab (`SettingsViewModel.deleteAccount`, `SettingsViewModel.kt:116-121`), iOS nur nach `send` ohne Fehler (`LoginState.deleteAccount`, `LoginState.swift:77-86`). Ein `503` zeigt „Konto nicht gelöscht, bitte später erneut"; Konto und lokale Daten bleiben.

Restfall: Widerruf erfolgreich, `deleteUser` scheitert. Dann sind nur die App-Anmeldungen beendet; die Geräte gehen nach `reauthRequired`, das Konto bleibt, und ein erneuter Löschversuch ist sicher. Die [Kontogeneration](#kontogeneration) deckt jede Kette ab, die Hydra trotzdem weiterführt.

Andere Geräte des gelöschten Kontos: Ihr JWT bekommt `403 no_account`, ihr Refresh `invalid_grant`. Legt der Nutzer dort ein neues Konto an, ist die `account_id` eine andere, und die App löscht die alten lokalen Daten (Fall 3 in [Sitzungsende ohne Datenverlust](#sitzungsende-ohne-datenverlust)).

Die Löschung wirkt mit dem nächsten Request; die Konto-Zuordnung hat keinen Cache.

### Sperre: alle Zugänge

Regel: **Ein gesperrtes Konto (`users.disabled_at` gesetzt) hat keinen gültigen Zugang, egal welcher Art, und `disableUser()` widerruft jeden Zugang.** Zwei Ebenen:

1. **Prüfung an jeder Nutzer-Auflösung**, im selben Query wie die Auflösung (`JOIN users`), sofort wirksam, egal wie `disabled_at` gesetzt wurde.
2. **Widerruf** über den Dienst `disableUser(deps, userId, nowSeconds)` in `src/services/account-lock.ts` (kein Hono, Regel `services-not-http`). Er ist idempotent und setzt zum Schluss `users.credentials_revoked_at = now`. `disableUser()` liefert `GateResult<true>`. Jeder Schritt meldet sein Ergebnis; nur wenn alle gelingen, setzt er `credentials_revoked_at`. Die bestehenden Best-effort-Helfer der Kontolöschung (`revokeAllTalosKeys`) nutzt er nicht. Damit ist ein Entsperren keine stille Rückkehr alter Zugänge: Nach dem Entsperren meldet sich der Nutzer neu an und legt Keys neu an.

Je Zugangsart: Auflösung heute, Prüfung, Antwort bei Sperre, Widerruf in `disableUser()`.

- **App-JWT.** Heute: neu, `bearerAuth` (`src/bearer.ts:92-101`). Prüfung: `findBearerUser` liest `disabled_at`. Bei Sperre: `403` `account_disabled`. Widerruf: [Gate-Route](#gate-route-für-den-app-session-widerruf), danach (erst nach `2xx`) `app_sessions_revoked_at` wie in „Alle App-Anmeldungen abmelden".
- **`ft_` (auch iOS-App, `source='app'`).** Heute: `apiTokenUser` (`src/auth.ts:246-262`), `findApiToken` (`src/db/users.ts:259-283`). Prüfung: `findApiToken` joint `users`. Bei Sperre: `403` `account_disabled`. Widerruf: `api_tokens.revoked_at = now` für alle offenen Tokens des Nutzers (neue Abfrage `WHERE user_id = ? AND revoked_at IS NULL` neben `revokeApiToken`, `src/db/users.ts:290-300`).
- **`stk_` (Talos).** Heute: `talosKeyAuth` (`src/bearer.ts:32-74`), Cache `talos_key_cache` (`migrations/0017_identity.sql:7-14`). Prüfung: `findCachedTalosKey` (`src/db/talos-keys.ts:22`) joint `users` und liefert `disabledAt`; das deckt Cache-Treffer und den 24h-Fallback ab. Nach einem Talos-Verify liest `cacheVerifiedTalosKey` (`:52-68`) `disabled_at` im selben Statement. Bei Sperre: `403` `account_disabled`. Widerruf: eine neue Variante von `revokeAllTalosKeys` (`src/api-keys.ts:105-118`), die `GateResult<true>` liefert: `unavailable`, sobald die Liste oder ein einzelner Widerruf scheitert; danach `talos_key_cache.revoked_at = now` für alle Zeilen des Nutzers (neue Abfrage `WHERE user_id = ?`, neben `markTalosKeyRevoked`, `src/db/talos-keys.ts:75-82`).
- **Dashboard-Cookie.** Heute: `readSession` (`src/auth.ts:175-188`), über `sessionUser` (`:201-206`). Prüfung: `findSession` (`src/db/users.ts:203`) joint `users`. Bei Sperre: wie keine Session; Login zeigt „Konto gesperrt". Widerruf: `DELETE FROM sessions WHERE user_id = ?`.
- **MCP-OAuth.** Heute: `validateMcpToken` (`src/worker.ts:35-57`), Tokens `userId:grantId:secret`. Prüfung: nach `validateToken` eine Lesung von `disabled_at` für `props.userId`. Bei Sperre: `401` (MCP-Vertrag). Widerruf: `listUserGrants` über alle Seiten (`cursor`), dann `revokeGrant` je Grant (`oauthHelpers`, `src/oauth.ts:68`; wie `src/routes/connections.ts:16`, `:64`); eine Ausnahme ist ein gescheiterter Schritt.
- **`ft_`/`stk_` an `/mcp`.** Heute: `apiKeyAuth` (`src/worker.ts:36-41`). Prüfung und Widerruf wie bei `ft_` und `stk_`. Bei Sperre: `401` (MCP-Vertrag).
- **Offener Handoff-Code (alte Builds).** Heute: `login_handoffs` (`migrations/0006_app_login.sql:6-12`), `POST /auth/app/exchange` (`src/routes/app-login.ts:90`). Prüfung: Exchange prüft `disabled_at`. Bei Sperre: `403` `account_disabled`. Widerruf: `DELETE FROM login_handoffs WHERE user_id = ? AND consumed_at IS NULL`.
- **Neuer Login.** Heute: `resolveUserIdentity` (`src/identity.ts:87-108`), `confirmSignup` (`:110-125`), `takeOverLegacy` (`:48-81`). Prüfung: neuer Fall `IdentityResolution` `account_disabled`, auch wenn die Übernahme auf ein gesperrtes Konto zeigt. Bei Sperre: `/login?error=account_disabled` (`LoginErrorReason`, `src/http.ts:62-68`). Widerruf: entfällt.

`BearerAuth` (`src/bearer.ts:10-13`) bekommt den Fall `{ kind: "disabled" }`; `requireUser` (`src/routes/training-support.ts:27-40`) bildet ihn auf `403` ab. Installierte Builds sehen `403` als `Forbidden` (Android `OkHttpMakarraApi.kt:412-415` → `Park`, Zeilen bleiben gespeichert, `RowOutcome.kt:57`) bzw. `.forbidden` (iOS, kein Sign-out, `LoginState.swift:166-168`); keiner löscht Daten.

**Auslöser.** Setzen und Aufheben sind Prod-Datenänderungen mit Henrys Freigabe, nie über eine `/api/*`-Route oder einen Nutzer-Bearer. `disableUser()` läuft im Cron (`src/index.ts:28`, `runRoutines`, `wrangler.jsonc` `0 3 * * *`): Er widerruft für jeden Nutzer mit `disabled_at IS NOT NULL` und `credentials_revoked_at IS NULL OR credentials_revoked_at < disabled_at`. Der Cron bekommt dafür `env` statt nur `env.DB`. Scheitert ein Widerruf (Gate weg), bleibt `credentials_revoked_at` alt und der nächste Lauf versucht es erneut; die Prüfung aus Ebene 1 sperrt in der Zwischenzeit.

**Entsperren** setzt `disabled_at = NULL` nur, wenn `credentials_revoked_at >= disabled_at`. Davor würde jeder noch nicht widerrufene Zugang wieder gelten.

### Notfall: alle App-Sessions beenden

„Bis `exp` nicht widerrufbar" gilt nur auf Hydra-Seite; der Worker kann jeden Token ablehnen. Der globale Hebel ist die Var `APP_JWT_NOT_BEFORE` (Unix-Sekunden). Ist sie gesetzt, lehnt der Verifier jeden App-JWT mit `iat < APP_JWT_NOT_BEFORE` mit `401` ab, `details.reason: "app_sessions_revoked"`. Leer heißt aus. Der Wert wird beim Start geparst; ein unlesbarer Wert ist ein Konfigurationsfehler, und der Verifier antwortet `unavailable`, statt den Hebel still zu ignorieren.

Es ist das globale Gegenstück zu `users.app_sessions_revoked_at` (oben), nur für alle Nutzer. Der Nutzer-Stempel vergleicht `consent_at` mit 60 s Drift-Puffer, weil er Ketten beendet; der globale Wert vergleicht `iat`, weil er nur Access-Tokens beendet und die Familie überleben soll; er wird vor dem Deploy gesetzt, `<` reicht. Wirkung auf die Apps: Der erste `401` löst einen Refresh aus; der neue Token hat `iat >= APP_JWT_NOT_BEFORE` und läuft. Kein Nutzer verliert Daten, keiner muss sich neu anmelden, solange die Refresh-Familie lebt.

Der Hebel trifft nur Access-Tokens; ein Refresh nach dem gesetzten Zeitpunkt erzeugt gültige Tokens. Sollen auch die Refresh-Ketten enden, gilt die Reihenfolge: App-Clients löschen und neu anlegen, dann `APP_JWT_NOT_BEFORE` auf einen Zeitpunkt nach Abschluss der Löschung setzen (plus 60 Sekunden Leeway), dann Deploy.

| Lage                                      | Schritte                                                                                                                                                      | Wirkung auf Apps                         |
| ----------------------------------------- | ------------------------------------------------------------------------------------------------------------------------------------------------------------- | ---------------------------------------- |
| Access-Tokens dürfen nicht mehr gelten    | `APP_JWT_NOT_BEFORE=<jetzt>`, Deploy                                                                                                                          | ein Refresh je App                       |
| zusätzlich Refresh-Tokens ungültig machen | zuerst App-Clients per Hydra-Admin löschen und neu anlegen (Kaskade: K6), danach `APP_JWT_NOT_BEFORE` auf den Abschluss der Löschung plus 60 Sekunden, Deploy | einmal `reauthRequired`, Daten bleiben   |
| Signierschlüssel ersetzen                 | neuen Access-Token-Key anlegen, alten löschen, Worker neu deployen (leert die Isolate-Caches)                                                                 | ein Refresh je App                       |
| Verifier fehlerhaft                       | `APP_JWT_AUTH=off`                                                                                                                                            | `503`, Apps wiederholen, keine Abmeldung |

Jede dieser Aktionen ist eine Prod-Änderung und braucht Henrys Freigabe. Der Hebel wird nach dem Ereignis nicht zurückgesetzt; ein alter Wert schadet nicht, weil neue Tokens später ausgestellt sind.

## Koexistenz und Migration

`ft_` und `stk_` bleiben dauerhaft für API-Keys, Coach-Agent und MCP und sind nicht deprecated (`docs/decisions/ADR-015-ory-identity.md:23`). Nur App-Sessions wechseln auf JWT; die Abschaltung des App-Handoffs ist davon getrennt (Q10).

- **Flag** `APP_JWT_AUTH=off|on`. Kein `shadow`: In der geplanten Reihenfolge gäbe es vor den App-Releases keine JWTs zu beobachten, ein JWT-only-Request würde im Shadow-Modus aber trotzdem `401` bekommen. Staging gegen echtes Hydra und der Flag-Rollback decken mehr ab.
- **Kein Handoff in neuen Builds.** Ein Build mit OAuth-Login enthält den Worker-Handoff nicht mehr: kein `client=ios|android`-Start, kein `makarra://auth/finish`-Filter, kein `POST /auth/app/exchange` als Rückfall. Scheitert der OAuth-Login, zeigt die App den Fehler und bietet erneut „Anmelden" an; sie fällt nie still auf einen anderen Login-Weg zurück. Eine Hydra-Fehlerseite statt eines Redirects (z. B. bei unbekanntem Client) sieht die App nur als geschlossenen Login (`LoginState.swift:131-133`, `.cancelled`); deshalb gibt es keinen Auslöser, an dem ein Rückfall sicher hängen könnte.
- **Ausweg API-Key.** „Mit API-Token anmelden" bleibt in beiden Apps (`LoginState.signIn(pasted:)`, `LoginState.swift:109-123`; `Session.signInWithToken`, `Session.kt:120-130`). Ein eingefügter `ft_`/`stk_` wird als `Legacy` gespeichert und läuft über den bestehenden Bearer-Pfad. Er ist der dokumentierte Weg, wenn der Browser-Login nicht geht, und der Weg für Debug-Builds ohne Dev-Deployment.
- **Alte App-Builds** nutzen weiter `client=ios|android`, Handoff und Exchange. Die Routen bleiben bis zum Stichtag der [Handoff-Abschaltung](#handoff-abschaltung-q10). Ist der Client-Version-Gate (`426 client_outdated`, ADR-027, Branch `feat/client-version-gate`) dann live, setzt er im selben Deploy die Mindestversion; er ist nicht Teil dieses Designs.
- **Umfang der Migration:** Die Builds laufen in der Praxis nur bei TestFlight-Testern. Deshalb reicht eine kurze Umstellung: ein Tipp „Anmeldung erneuern" im neuen Build ([Umstieg](#umstieg-bestehender-app-anmeldungen)), eine kurze Frist, danach Abschaltung ([Handoff-Abschaltung](#handoff-abschaltung-q10)). Keine lange Koexistenz, kein Shadow-Modus.
- **Rollback:** `APP_JWT_AUTH=off`. JWT-förmige Bearer bekommen `503` und die Apps wiederholen ([JWKS](#jwks)); niemand wird abgemeldet, keine lokalen Daten gehen verloren. Legacy-Tokens bleiben unberührt.
- **Daten:** Eine Migration ergänzt in `users` drei nullable INTEGER-Spalten in Unix-Sekunden: `disabled_at` (Sperre), `credentials_revoked_at` (letzter vollständiger Widerruf durch `disableUser()`) und `app_sessions_revoked_at` („Alle App-Anmeldungen abmelden"). Alle Vergleiche sind Zahlen. Eine zweite baut `login_transactions.client` und `pending_signups.client` mit `app_account` neu (Muster `migrations/0027_android_login_client.sql`) und ergänzt `login_transactions.max_age`; eine dritte ergänzt `sessions.authenticated_at` ([API-Keys ausstellen](#api-keys-ausstellen)). Keine neue Tabelle.
- **OpenAPI:** `bearerAuth` beschreibt weiter den Header; `bearerFormat` wird `opaque or JWT`, kein neues Security-Schema.
- **Reihenfolge:** Identity-Repo (Clients, Audience, Scopes, Consent, Lifespans), dann Worker-Verifier, dann Apps. Keine Prod-Änderung ohne Henrys Freigabe.

### Umstieg bestehender App-Anmeldungen

Regel: **Bestehende App-Anmeldungen wechseln nicht still.** Ein stiller Wechsel geht nicht: Hydra v26.2.0 hat keinen Token-Exchange (RFC 8693), RFC 7523 liefert kein Refresh-Token, und ein Worker, der Logins selbst bestätigt, wäre Identity-Provider für alle Clients.

Ablauf in einem neuen Build, der ein `Legacy`-Token gespeichert hat:

1. Ein nicht blockierendes Banner „Anmeldung erneuern" startet den normalen OAuth-Flow. Die App läuft bis dahin mit dem Legacy-Token weiter.
2. Nach dem Code-Tausch ruft die App `GET /api/profile` und wendet die [Konto-Bindung](#sitzungsende-ohne-datenverlust) an. Erst dann schreibt sie `Active` und löscht den Legacy-Token aus dem Speicher.
3. Scheitert der Profilabruf mit `503` oder Netzfehler, bleibt `Legacy` gespeichert und das Banner bleibt.

Den Legacy-Token auf dem Server beendet der Bulk-Widerruf nach dem Stichtag ([Handoff-Abschaltung](#handoff-abschaltung-q10)). Wer beim Erneuern in einem anderen Konto landet, durchläuft Fall 3 der Konto-Bindung (lokale Daten werden gelöscht), wie bei jedem Re-Login in ein anderes Konto.

### Downgrade

Ein Build vor diesem Design kennt das Session-JSON nicht. iOS behandelt es als „kein Token" und meldet ab, die Draft-Datei bleibt (`LoginState.swift:52`, `:91-94`). Android verwirft es über `TokenShape.accept` und ruft `signOutAll()`, das Drafts, Mirror und Outbox löscht (`Session.kt:100-106`, `:59-68`). Ein Downgrade ist nur für Tester möglich (TestFlight, interner Track); sie syncen vorher oder akzeptieren den Verlust. Die Regel „kein Upgrade löscht lokale Daten" gilt vorwärts, nicht rückwärts.

### Handoff-Abschaltung (Q10)

Regel: **Der Handoff geht an einem festen Stichtag aus, den Henry den Testern vorher ankündigt.** Mehr Nutzer als die TestFlight- und internen Tester gibt es nicht.

Beleg: Jeder bekannte Tester hat bestätigt, dass er einen JWT-Build nutzt und „Anmeldung erneuern" getippt hat. Die Liste führt Henry außerhalb des Repos. Builds vor dem Client-Version-Gate senden keinen `X-Makarra-Client`-Header (ADR-027) und sind in den Logs nicht erkennbar; deshalb zählt die Bestätigung.

Abschaltung, ein Deploy und eine Datenänderung:

1. **Handoff zu:** `/auth/oidc/ory/start?client=ios|android` antwortet mit einer statischen Seite „Bitte App aktualisieren"; `POST /auth/app/exchange` antwortet `410`. Ist der Client-Version-Gate live, bekommt er im selben Deploy die erste JWT-Version als `minimum` (`426 client_outdated`). Rückweg: vorherige Version deployen.
2. **Bulk-Widerruf:** `UPDATE api_tokens SET revoked_at = ? WHERE source = 'app' AND revoked_at IS NULL`. Prod-Datenänderung mit Henrys ausdrücklicher Freigabe, erst nach Schritt 1 und dem Beleg. Ein noch installierter alter Build meldet sich beim nächsten `401` ab: iOS behält die Draft-Datei, ein alter Android-Build löscht Drafts, Mirror und Outbox (`Session.kt:155-168`).

Android-App-Keys (`stk_`) sind von Coach-Keys nicht zu unterscheiden und gehören nicht zum Bulk-Widerruf; sie stehen in der Token-Liste und werden dort widerrufen.

## Betrieb

### Auth-Telemetrie

Regel: **Jede Bearer-Prüfung auf `/api/*` schreibt genau eine Zeile mit festen Feldern, ohne Token und ohne Personendaten.** Ohne diese Zeile ist die Umstellung blind: `bearerAuth` loggt heute nichts (`src/bearer.ts:77-101`). Logs sind an, Sampling 1 (`wrangler.jsonc:11-20`); nur `console.warn` und `console.error` sind erlaubt (`oxlint.config.ts:69`).

Ein Modul `src/auth-telemetry.ts` mit einer Funktion `logBearer(event: BearerEvent)`; `requireUser` (`src/routes/training-support.ts:27-40`) ruft sie einmal pro Request. Ausgabe als eine Zeile `console.warn("auth bearer", JSON.stringify(event))`.

| Feld      | Typ                                                                                                                                    | Herkunft                                  |
| --------- | -------------------------------------------------------------------------------------------------------------------------------------- | ----------------------------------------- |
| `kind`    | `jwt` \| `ft` \| `stk` \| `none` \| `malformed`                                                                                        | Präfix bzw. JWT-Form                      |
| `outcome` | `ok` \| `invalid_token` \| `app_sessions_revoked` \| `session_predates_account` \| `no_account` \| `account_disabled` \| `unavailable` | Ergebnis der Prüfung                      |
| `reason`  | `JwtRejection`-Enum: Spalte „Telemetrie" in [Reihenfolge der Prüfung](#reihenfolge-der-prüfung)                                        | nur bei `invalid_token` und `unavailable` |
| `client`  | `makarra-ios` \| `makarra-android` \| `other`                                                                                          | `client_id` nach Prüfung gegen die Liste  |
| `kid`     | `SafeKid` oder `"invalid"`                                                                                                             | Header-`kid`, siehe Redaktion             |
| `ms`      | Zahl                                                                                                                                   | Dauer der Prüfung                         |

Der JWKS-Abruf schreibt eine eigene Zeile `console.warn("auth jwks", JSON.stringify({ status, ms, keys }))` mit HTTP-Status oder `unreachable` und der Zahl der Schlüssel.

Auswertung für den Rollout (Workers Logs, Query nach `auth bearer`):

- Beta: `kid_unknown`, `kid_cooldown`, `jwks_unavailable`, `clock_ahead`, `account_lookup` und `config` bleiben bei null.
- Refresh-Fehler sieht der Worker nie (die Apps sprechen Hydra direkt). In der Beta prüft der Betrieb täglich die Zahl der `4xx` auf `/oauth2/token` im Hydra-Log; ein Anstieg zeigt einen Fehler im Single-Flight. Zusätzlich die Zahl der `200` dort gegen die Zahl aktiver App-Geräte: mehr als etwa ein Refresh pro Stunde und Gerät zeigt einen dauerhaften `401` im Worker.

### Redaktion

Regel: **Kein Token, kein Tokenteil und keine Kennung einer Person erscheint in einem Log, einer Antwort oder einem Fehlertext.** Das gilt für Worker, Apps und Identity-UI.

Worker, durch Typen erzwungen:

- `logBearer` nimmt nur `BearerEvent`; alle Felder sind Enums, Zahlen oder `SafeKid`. Ein `string` passt typseitig nicht hinein.
- `SafeKid` ist ein Zod-Brand: `z.string().regex(/^[\w.:-]{1,64}$/u).brand<"SafeKid">()`; alles andere wird `"invalid"`.
- Verboten in Logs: `Authorization`-Header, Token und Tokenteile (auch Header- oder Payload-Segmente), `sub`, `jti`, `email`, `consent_at`, Fehlerobjekte aus der Prüfung (eine Exception kann den Token im Text tragen; Gegenbeispiel `src/program-row-schemas.ts:24`), Query-Strings von Gate-Pfaden (`logPath`, `src/identity-gate.ts:33-36`).
- Antworten nennen nur `code`, `message` und `details.reason`, nie Claims.
- Workers-Traces sind an (`wrangler.jsonc:17-20`) und speichern die volle URL samt Query jedes Requests und Subrequests. Deshalb trägt keine URL, die der Worker baut, eine Kennung einer Person; Kennungen gehen im JSON-Body. Eingehende URLs mit `code` und `state` (`/auth/app/oauth`) stehen im Trace; das ist hingenommen, weil der `code` einmalig ist und ohne `code_verifier` nichts taugt.

Apps:

- Kein HTTP-Logging mit Headern oder Bodies, in keinem Build: kein `HttpLoggingInterceptor` über `BASIC`, kein Dump von `URLSession`-Anfragen, keine `print`/`os_log`/`Log.*` mit `Authorization`, Token-Antworten, `code`, `code_verifier` oder Session-JSON.
- Das Session-JSON und das ausstehende Paar `(state, code_verifier)` liegen nur im Keychain bzw. im verschlüsselten Keystore-File, nie in `UserDefaults`, App-Group-Container, `SharedPreferences`, Room, Widget-, Watch- oder `savedInstanceState`-Daten.
- Ein Debug-Build, der Nutzer-CAs vertraut (`android/app/src/debug/AndroidManifest.xml:4`, iOS `MAKARRA_LOOPBACK_HTTP` in `Info.plist`), zeigt nie auf Prod-Hydra mit einem echten Konto.

Worker und Identity-UI: Die Fallback-Seite `/auth/app/oauth` (Worker) und die Consent-UI (`identity/ui`) geben weder `code` noch `state` aus.

### Schlüsselrotation

Regel: **Eine geplante Rotation meldet niemanden ab; ein Isolate antwortet höchstens 30 Sekunden lang `503`.** Heute gibt es kein Runbook; das Identity-Repo rotiert nur Talos-JWKS, Client-Secrets und den Gate-Header, und der Restore-Check prüft nur, dass die Live-`kid`s wiederkommen (`identity/deploy/backup/restore-checks.sh:62-68`).

**Access-Token-Schlüssel (`hydra.jwt.access-token`), geplant:**

1. Auf dem Host einen neuen RS256-Schlüssel im Satz `hydra.jwt.access-token` über Hydra Admin anlegen (`POST /admin/keys/hydra.jwt.access-token`, `alg: RS256`, `use: sig`). Dass Hydra v26.2.0 ab dann mit dem neuesten Schlüssel signiert und die JWKS beide Schlüssel zeigt, belegt K5.
2. Worker: nichts tun. Die neue `kid` löst den Refetch aus; ein Isolate im 30-Sekunden-Cooldown antwortet so lange `503`, nie `401` ([JWKS](#jwks)). Telemetrie: kurz `kid_cooldown`, dann nichts.
3. Alten Schlüssel frühestens **1h + 60 s** nach Schritt 1 löschen (`DELETE /admin/keys/hydra.jwt.access-token/{kid}`): Bis dahin sind alle damit signierten Access-Tokens abgelaufen. Zu früh gelöscht kostet je App einen Refresh (`401` → Refresh → neuer Token), keine Abmeldung.
4. Nach dem Löschen verschwindet die alte `kid` aus jedem Isolate-Cache spätestens mit dem nächsten erfolgreichen Abruf nach 5 Minuten TTL. Der 24h-Fallback gilt nur, solange die JWKS nicht erreichbar ist.

**Access-Token-Schlüssel, kompromittiert:** neuen Schlüssel anlegen, alten sofort löschen, Worker neu deployen (leert die Isolate-Caches, auch den 24h-Fallback). Danach scheitert jeder Token mit der alten `kid` an der Signaturprüfung (`401`, `kid_unknown`); jede App refresht einmal, keine Abmeldung.

**ID-Token-Schlüssel (`hydra.openid.id-token`):** betrifft nur den Web-Login des Workers (`openid-client`, `src/oidc.ts:252`) und andere Clients, nicht den App-Verifier. Getrennt rotieren, gleiche Wartezeit von 1h + 60 s.

**`secrets.system`:** Refresh-Tokens sind opake HMAC-Werte über `secrets.system`, und Hydra verschlüsselt die privaten JWKs in der Datenbank damit. Eine JWK-Rotation lässt Sessions also intakt. `secrets.system` wird nur als `[neu, alt]` rotiert, das alte Secret bleibt mindestens 720h und so lange, bis die JWKs mit dem neuen Secret neu geschrieben sind. Ohne das alte Secret sind alle Refresh-Tokens aller Clients ungültig, `makarra-web` eingeschlossen, und die gespeicherten Schlüssel nicht mehr lesbar. Den genauen Ablauf in v26.2.0 belegt K12, bevor jemand rotiert.

Jede Rotation ist eine Prod-Änderung mit Henrys Freigabe.

## Keto-Rolle

Keto bleibt aus dem Bearer-Pfad. Es beantwortet nur Freigaben auf fremde Daten (`src/keto.ts:6`), mit Makarra-`user_id` als Objekt und `viewers` als Relation.

Rollen gehören nicht in JWT-Claims: Ein Claim überlebt einen Widerruf bis `exp`, eine Keto-`check`-Antwort nicht. Wenn später eine Rolle (z. B. Admin, Support) nötig ist, entscheidet Keto sie serverseitig im Worker, nicht das Token. Das `sub` aus dem JWT wird ausschließlich auf den Makarra-`user_id` abgebildet. In Makarras Namespaces (`MakarraTrainingLog`, `MakarraBodyweight`) sind Objekt und Subjekt Makarra-`user_id`s, nie Kratos-IDs. Die gemeinsamen Namespaces `Tier` und `Role` führen Kratos-IDs (stammkneipe-billing); prüft Makarra dort später eine Rolle, liest der Worker die Kratos-ID über `findOryIdentityId` (`src/db/ory-identity.ts:10-24`), nie aus einem Claim.

## Testplan

Jede Garantie dieses Designs hat einen benannten Test. Ebene: **U** Unit, **I** Integration (Workers-Vitest-Pool gegen D1, Doubles aus `test/`), **E** End-to-End (Gerät oder echtes Hydra). Neue Dateien sind markiert.

Voraussetzungen der Doubles: `test/oidc-provider.ts` signiert heute mit einem `KID` (`:118`) und bekommt einen zweiten Schlüssel, einen Abschalter für `/jwks` und einen Abrufzähler (Muster `test/identity-gate.ts:11-12`). `test/identity-gate.ts` (`:48-60`) bekommt die Regel der [Gate-Route](#gate-route-für-den-app-session-widerruf) und protokolliert Pfad und Body jedes Aufrufs. Jede Plattform hat ihren eigenen Testnamen; derselbe Name steht nie in zwei Dateien. Bewusst ohne eigenen Test: die Speicherorte aus [Redaktion](#redaktion) außer Keychain/Keystore (durch die beiden Speicher-Tests abgedeckt) und der Kontoschritt-Abbruch vor dem Lesen der Transaktion (bestehender Login-Pfad).

### Tests: Sitzungsende ohne Datenverlust

- `Refused` beim Restore löscht nichts: `refusedRestoreGoesToReauthRequiredAndKeepsTheDatabase` (U, `android/app/src/test/…/auth/SessionTest.kt`)
- Unlesbarer Token-Speicher löscht nichts: `unreadableTokenFileSignsOutWithoutWipe` (U, `android/app/src/test/…/auth/SessionTest.kt`)
- Re-Login gleiches Konto behält, anderes Konto löscht: `reloginKeepsDataForSameAccountAndWipesForAnother` (U, `android/app/src/test/…/auth/SessionTest.kt`)
- Legacy-`ft_`, Session-JSON und `Expired` restoren ohne Wipe: `restoresEveryStoredSessionShapeWithoutWipe` (U, `android/core/data/src/test/…/KeystoreTokenStoreTest.kt`)
- iOS: `.rejected` beim Restore → `.reauthRequired`: `rejectedRestoreGoesToReauthRequiredAndKeepsTheDraft` (U, `ios/MakarraTests/LoginStateTests.swift`)
- iOS: `restore()` und `APIToken` lesen Legacy, Session-JSON und `Expired` ohne Verwerfen: `restoreKeepsEveryStoredSessionShape` (U, `ios/MakarraTests/LoginStateTests.swift`)
- Keine gespeicherte `account_id` beim Re-Login → Daten bleiben beim angemeldeten Konto: `reloginWithoutStoredAccountIdKeepsTheData` (U, `android/app/src/test/…/auth/SessionTest.kt`)
- iOS: keine gespeicherte `account_id` beim Re-Login → Draft bleibt: `reloginWithoutStoredAccountIdKeepsTheDraft` (U, `ios/MakarraTests/LoginStateTests.swift`)
- Session-JSON und `(state, code_verifier)` nur im Keychain bzw. Keystore-File: `pendingLoginAndSessionLiveOnlyInTheKeystoreFile` (U, `android/app/src/test/…/auth/SessionTest.kt`)
- iOS: Session-JSON und `(state, code_verifier)` nur im Keychain: `pendingLoginAndSessionLiveOnlyInTheKeychain` (U, `ios/MakarraTests/AppLoginTests.swift`)
- App-Abmeldung widerruft das Refresh-Token bei `/oauth2/revoke`, dann lokal löschen: `signOutRevokesTheRefreshTokenThenClears` (U, `android/app/src/test/…/auth/SessionTest.kt`)
- iOS: App-Abmeldung widerruft das Refresh-Token bei `/oauth2/revoke`: `signOutRevokesTheRefreshTokenFirst` (U, `ios/MakarraTests/LoginStateTests.swift`)
- iOS: anderes Konto beim Re-Login leert lokale Stores: `reloginWithAnotherAccountIdResetsLocalState` (U, `ios/MakarraTests/LoginStateTests.swift`)
- `/api/profile` liefert `account_id` = `users.id`, stabil über Logins: `it("profile carries the account id")` (I, `test/api-read-models.spec.ts`)
- `account_id` ist additiv und optional im OpenAPI-Vertrag: `it("documents account_id as an optional profile field")` (I, `test/openapi.spec.ts`)
- Android: Profil mit und ohne `account_id` dekodiert: `profileDecodesWithAndWithoutAccountId` (U, `android/core/network/src/test/…/OpenApiLockTest.kt`)
- iOS: Profil mit und ohne `account_id` dekodiert: `decodesProfileWithAndWithoutAccountId` (U, `ios/MakarraTests/DecodingTests.swift`)
- Profilabruf speichert `account_id` in Session und lokalen Daten: `profileStoresAccountIdWithSessionAndDatabase` (U, `android/app/src/test/…/auth/SessionTest.kt`)
- iOS: Profilabruf speichert `account_id` neben der Draft-Datei: `profileStoresAccountIdNextToTheDraft` (U, `ios/MakarraTests/LoginStateTests.swift`)
- Offline-Zeile überlebt Sitzungsende und Re-Login: `heldRowFlushesAfterRelogin` (E, `android/app/src/androidTest/…/ReauthKeepsOutboxTest.kt` (neu))

### Tests: JWKS, `unavailable` und Antworten des Verifiers

- `kid` fehlt im frischen Satz → `401`: `it("answers 401 for a kid missing from a fresh JWKS")` (I, `test/app-jwt.spec.ts` (neu))
- `kid` unbekannt im Cooldown → `503`: `it("answers 503 for an unknown kid while the refetch cools down")` (I, `test/app-jwt.spec.ts`)
- Refetch scheitert → `503` + `Retry-After`: `it("answers 503 when the JWKS refetch fails")` (I, `test/app-jwt.spec.ts`)
- Parallele unbekannte `kid` → ein Abruf: `it("shares one JWKS fetch across parallel requests")` (I, `test/app-jwt.spec.ts`)
- Cache älter als 24h und JWKS weg → `503`: `it("stops trusting a cached JWKS after 24 hours")` (I, `test/app-jwt.spec.ts`)
- Ungültiger Token nur als `401` mit `WWW-Authenticate`, nie `400`; `403` nur für Kontofälle: `it("rejects a bad JWT only with 401 and invalid_token")` (I, `test/app-jwt.spec.ts`)
- Tokens beider `kid`s werden angenommen, Zuordnung nur über `kid`: `it("verifies tokens from either of two kids")` (I, `test/app-jwt.spec.ts`)
- Falscher `iss`, `aud` ohne `makarra-api`, `scp` ohne `makarra.api` → `401`; `scope`-String mit Leerzeichen passt: `it("checks issuer, audience and scope")` (I, `test/app-jwt.spec.ts`)
- `exp` 59 s abgelaufen angenommen, 61 s → `401`; `nbf`/`iat` 59 s voraus angenommen, 61 s → `503`: `it("applies 60 seconds of leeway")` (I, `test/app-jwt.spec.ts`)
- JWKS-Cache 5 Minuten, Abruf-Timeout 5 Sekunden: `it("refetches the JWKS after five minutes and gives up after five seconds")` (I, `test/app-jwt.spec.ts`)
- Gesperrter Nutzer mit `consent_at <= app_sessions_revoked_at` → `403 account_disabled`: `it("answers 403 account_disabled before app_sessions_revoked")` (I, `test/app-jwt.spec.ts`)
- Schlechte Signatur oder falscher `iss` mit `iat` in der Zukunft → `401`, nie `503`: `it("answers 401 for a bad signature or issuer even when iat is ahead")` (I, `test/app-jwt.spec.ts`)
- Leeres `sub`, fehlende `kid`, fehlendes `iat` → `401`: `it("rejects an empty sub, a missing kid and a missing iat")` (I, `test/app-jwt.spec.ts`)
- `consent_at` keine ganze Zahl → `401`: `it("rejects a non-integer consent_at")` (I, `test/app-jwt.spec.ts`)
- D1-Fehler in `findBearerUser` → `503` `account_lookup`: `it("answers 503 when the account lookup fails")` (I, `test/app-jwt.spec.ts`)
- Unlesbares `APP_JWT_CLIENTS` → `503`: `it("answers 503 for an unreadable APP_JWT_CLIENTS")` (I, `test/app-jwt.spec.ts`)
- `scp` vorhanden → `scope` wird nicht gelesen: `it("reads scp before scope")` (I, `test/app-jwt.spec.ts`)
- `APP_JWT_AUTH=off`: JWT-förmiger Bearer → `503`, Legacy unverändert: `it("answers 503 for app tokens while the flag is off")` (I, `test/app-jwt.spec.ts`)
- JWT-förmiger Bearer fällt nie auf die API-Key-Prüfung zurück: `it("never looks up a JWT-shaped bearer as an api key")` (I, `test/app-jwt.spec.ts`)
- `ft_`, `stk_` und MCP-OAuth unverändert: bestehende `test/auth.spec.ts`, `test/talos-keys.spec.ts`, `test/oauth.spec.ts` bleiben grün (I, `test/`)
- Android: `503` → `Retry` für jede Art, kein Refresh: `unavailableRetriesWithoutRefresh` (U, `android/core/network/src/test/…/OkHttpMakarraApiTest.kt`)
- iOS: `503` behält die Session: `serviceUnavailableKeepsTheSession` (U, `ios/MakarraTests/LoginStateTests.swift`)

### Tests: Notfall-Hebel

- `iat < APP_JWT_NOT_BEFORE` → `401` `app_sessions_revoked`: `it("rejects tokens issued before APP_JWT_NOT_BEFORE")` (I, `test/app-jwt.spec.ts`)
- `iat >= APP_JWT_NOT_BEFORE` und leerer Wert → angenommen: `it("accepts tokens issued at or after APP_JWT_NOT_BEFORE")` (I, `test/app-jwt.spec.ts`)
- Unlesbarer Wert → `503`, nie still aus: `it("answers 503 for an unreadable APP_JWT_NOT_BEFORE")` (I, `test/app-jwt.spec.ts`)
- App übersteht den Hebel mit einem Refresh: `notBeforeRejectionRefreshesOnceAndSucceeds` (U, `android/core/network/src/test/…/OkHttpMakarraApiTest.kt`)

### Tests: App-Fehlerpfade

- `401` → ein Refresh → ein Retry; zweiter `401` kommt durch: `unauthorizedRefreshesOnceAndRetriesOnce` (U, `android/core/network/src/test/…/OkHttpMakarraApiTest.kt`)
- Access läuft in unter 60 s ab → proaktiver Refresh vor dem Request: `refreshesProactivelyBeforeExpiry` (U, `android/core/network/src/test/…/OkHttpMakarraApiTest.kt`)
- Refresh `invalid_grant` → `ReauthRequired`, nie `Http(400)`: `refreshRejectedRaisesReauthRequired` (U, `android/core/network/src/test/…/OkHttpMakarraApiTest.kt`)
- Refresh nicht erreichbar → alter Token, `Network`: `refreshUnavailableSendsTheOldToken` (U, `android/core/network/src/test/…/OkHttpMakarraApiTest.kt`)
- `401` nach erfolgreichem Refresh → `Unavailable`: `unauthorizedAfterRefreshIsUnavailable` (U, `android/core/network/src/test/…/OkHttpMakarraApiTest.kt`)
- Neues Refresh-Token gespeichert, bevor der Access-Token läuft: `persistsTheNewPairBeforeUsingIt` (U, `android/core/network/src/test/…/OkHttpMakarraApiTest.kt`)
- Speicherfehler nach `200` nutzt das alte Refresh-Token nie: `saveFailureKeepsTheNewPairInMemory` (U, `android/core/network/src/test/…/OkHttpMakarraApiTest.kt`)
- 5 parallele `401` → ein Token-POST: `parallelUnauthorizedShareOneRefresh` (U, `android/core/network/src/test/…/OkHttpMakarraApiTest.kt`)
- `Unauthorized`/`ReauthRequired` → `Hold` für jede Art: `authFailuresHoldForEveryKind` (U, `android/core/data/src/test/…/RowOutcomeTest.kt`)
- `RowOutcome.SignOut` entfällt: jede Zelle ist `Retry`, `Hold`, `Drop`, `Rewrite` oder `Park`: `everyCellIsRetryHoldDropRewriteOrPark` (U, `android/core/data/src/test/…/RowOutcomeTest.kt`)
- Der Flusher hat keinen Sign-out-Callback mehr: `flushNeverSignsOutOnAnyFailure` (U, `android/core/data/src/test/…/OutboxFlusherTest.kt`)
- `Hold` stoppt, zählt nichts, parkt nichts, ruft kein Sign-out: `holdStopsWithoutAttemptParkOrSignOut` (U, `android/core/data/src/test/…/OutboxFlusherTest.kt`)
- Verlorene Refresh-Antwort → `Hold`, alle Zeilen da: `lostRefreshResponseHoldsEveryRow` (U, `android/core/data/src/test/…/OutboxFlusherTest.kt`)
- ViewModel-`401` → `ReauthRequired`, kein Wipe: `signedInCallOnUnauthorizedMarksReauthRequired` (U, `android/app/src/test/…/auth/SessionTest.kt`)
- iOS: `401` → ein Refresh → ein Retry: `sendRefreshesOnceAndRetriesOnce` (U, `ios/MakarraTests/APIClientTests.swift`)
- iOS: Hydra-`400` → `.reauthRequired`, nie `.unexpectedStatus`: `refreshRejectedIsReauthRequired` (U, `ios/MakarraTests/APIClientTests.swift`)
- iOS: parallele `401` aus zwei Clients → ein POST: `refresherOwnedByLoginStateDedupesAcrossClients` (U, `ios/MakarraTests/LoginStateTests.swift`)
- iOS: `handle(.unauthorized)` behält Draft und Stores: `unauthorizedMarksReauthRequiredWithoutSignOut` (U, `ios/MakarraTests/LoginStateTests.swift`)
- Zweiter `401` nach Refresh ohne `reason` → kein weiterer Refresh bis `accessExpiresAt`: `rejectedFreshTokenDoesNotRefreshAgain` (U, `android/core/network/src/test/…/OkHttpMakarraApiTest.kt`)
- iOS: zweiter `401` nach Refresh ohne `reason` → kein weiterer Refresh bis `accessExpiresAt`: `rejectedFreshTokenSkipsTheNextRefresh` (U, `ios/MakarraTests/APIClientTests.swift`)
- iOS: neues Paar im Keychain, bevor der Retry läuft: `storesTheNewPairBeforeTheRetry` (U, `ios/MakarraTests/APIClientTests.swift`)
- iOS: Keychain-Fehler nach `200` nutzt das alte Refresh-Token nie: `failedKeychainWriteNeverReusesTheOldRefresh` (U, `ios/MakarraTests/APIClientTests.swift`)
- `AccountBlocked`-`Hold` meldet `onAccountBlocked`, nie `onReauthRequired`: `accountBlockedHoldReportsAccountBlocked` (U, `android/core/data/src/test/…/OutboxFlusherTest.kt`)
- `markAccountBlocked` → `AccountMissing`/`AccountDisabled`, Session-JSON bleibt `Active`: `accountBlockedKeepsTheSessionActive` (U, `android/app/src/test/…/auth/SessionTest.kt`)
- iOS: `.accountBlocked` in `handle` → `.accountMissing`/`.accountDisabled`, Keychain bleibt `Active`: `accountBlockedKeepsTheKeychainActive` (U, `ios/MakarraTests/LoginStateTests.swift`)
- Hydra-Verhalten bei doppeltem und parallelem Refresh ist belegt, auf dem die Single-Flight-Regel aufbaut: K2 in `identity/scripts/smoke.sh` (E, Identity-Repo)

### Tests: „Alle App-Anmeldungen abmelden"

- Ein Aufruf der Gate-Route, Subjekt nur im Body: `it("calls the gate route once with the subject in the body")` (I, `test/app-sessions-revoke.spec.ts` (neu))
- Stempel erst nach `2xx`; Gate weg, andere Antwort oder D1-Fehler → `503`, kein Stempel: `it("stamps app_sessions_revoked_at only after the revoke")` (I, `test/app-sessions-revoke.spec.ts`)
- Uhr erst nach dem Widerruf gelesen: Token aus einer Kette, die während des verzögerten `204` entstand → `401`: `it("reads the clock only after the revoke")` (I, `test/app-sessions-revoke.spec.ts`)
- Formular braucht Cookie-Session und Formularschutz: `it("refuses the revoke form without a session")` (I, `test/app-sessions-revoke.spec.ts`)
- `consent_at <= app_sessions_revoked_at + 60` → `401` `app_sessions_revoked`: `it("rejects app tokens consented at or before the user's revoke")` (I, `test/app-jwt.spec.ts`)
- Consent mehr als 60 s nach dem Stempel → angenommen: `it("accepts an app token consented after the user's revoke")` (I, `test/app-jwt.spec.ts`)
- `makarra-web`-Refresh überlebt den App-Widerruf: K4 in `identity/scripts/smoke.sh` (E, Identity-Repo)

### Tests: Redirect und Consent

- AASA: `200`, `application/json`, kein Redirect, App-ID und nur die zwei App-Pfade: `it("serves the apple-app-site-association for the app paths only")` (I, `test/app-links.spec.ts` (neu))
- `assetlinks.json`: Package und jeder Fingerprint aus `ANDROID_CERT_SHA256`: `it("serves assetlinks.json with every configured fingerprint")` (I, `test/app-links.spec.ts`)
- Prod-Fingerprints in `wrangler.jsonc` sind genau die freigegebenen (Release, später alle Play-Fingerprints): `it("pins the production fingerprints in wrangler.jsonc")` (U, `test/app-links.spec.ts`)
- Beide Dateien ohne Cookie, ohne Auth, `max-age=3600`: `it("serves app link files without a session")` (I, `test/app-links.spec.ts`)
- Fallback-Seite enthält den Code nicht, `no-store`, `no-referrer`: `it("never echoes the code on the app redirect fallback page")` (I, `test/app-links.spec.ts`)
- App-Clients haben genau eine https-Redirect-URI, kein Secret: K10 in `identity/scripts/smoke.sh`: Client-JSON lesen, `redirect_uris` und `token_endpoint_auth_method` prüfen (E, Identity-Repo)
- Consent-Skip nur für vertrauliche oder https-allowlisted Clients: `consent.test.ts`: `public client with non-https redirect shows consent` (U, `identity/ui/lib/consent.test.ts` (neu, Identity-Repo))
- Gemerkter Consent eines öffentlichen Nicht-https-Clients zeigt den Bildschirm: `consent.test.ts`: `remembered consent of a public scheme client is not skipped` (U, `identity/ui/lib/consent.test.ts`)
- `skip_consent` mit https-Redirect außerhalb der Allowlist zeigt den Bildschirm: `consent.test.ts`: `public client with skip_consent and a non-allowlisted https redirect shows consent` (U, `identity/ui/lib/consent.test.ts`)
- `makarra.api` hat einen `scopeText`, der Trainings- und Körpergewichtsdaten und den Empfänger nennt: `consent.test.ts`: `scope text names training and bodyweight data` (U, `identity/ui/lib/consent.test.ts`)
- MCP-Consent nennt Trainings- und Körpergewichtsdaten, den Dienst als Empfänger und den Widerruf: `it("names health-relevant data and the recipient on the consent page")` (I, `test/oauth.spec.ts`)
- iOS nutzt `.https`-Callback auf Host und Pfad der Redirect-URI: `browserLoginUsesTheHttpsCallback` (U, `ios/MakarraTests/AppLoginTests.swift`)
- Callback nur bei laufendem Login, `state` passt, Paar einmalig: `callbackIsIgnoredWithoutAPendingLoginAndClearedAfterUse` (U, `ios/MakarraTests/AppLoginTests.swift`)
- Android: Callback-Paar überlebt Prozessende, wird bei `error` gelöscht: `pendingLoginSurvivesProcessDeathAndClearsOnError` (U, `android/app/src/test/…/auth/SessionTest.kt`)
- Android: `RESULT_VERIFICATION_FAILED` ist ein Login-Fehler, kein Rückfall: `authTabVerificationFailureIsALoginError` (U, `android/app/src/test/…/auth/SessionTest.kt`)
- iOS: Authorize-URL ohne `openid`, mit `audience`, S256: `authorizeUrlRequestsOnlyApiScopes` (U, `ios/MakarraTests/AppLoginTests.swift`)
- Android: Authorize-URL ohne `openid`, mit `audience`, S256: `authorizeUriRequestsOnlyApiScopes` (U, `android/app/src/test/…/auth/HandoffTest.kt`)
- Gerät liefert die https-Redirect-URI an die App: `appLinkOpensTheApp` (TestFlight- bzw. interner Build gegen Prod, Rollout-Schritt Prod-Smoke) (E, Rollout-Checkliste)

### Tests: Client-Bindung und Token-Format

- `client_id` fehlt oder steht nicht in `APP_JWT_CLIENTS` → `401`: `it("rejects tokens of clients outside APP_JWT_CLIENTS")` (I, `test/app-jwt.spec.ts`)
- `makarra-ios` und `makarra-android` werden angenommen: `it("accepts both app clients")` (I, `test/app-jwt.spec.ts`)
- Leere Client-Liste → `503`, nie „alle Clients": `it("answers 503 for an empty APP_JWT_CLIENTS")` (I, `test/app-jwt.spec.ts`)
- ID-Token desselben Issuers wird nie als Bearer angenommen: `it("rejects an ID token as a bearer")` (I, `test/app-jwt.spec.ts`)
- Header-`jku`, `x5u`, `jwk`, `x5c` ändern nichts; `alg` ≠ `RS256` oder `crit` → `401`: `it("verifies with the pinned key and algorithm only")` (I, `test/app-jwt.spec.ts`)
- Token über 8 KB → `401` ohne Kryptografie: `it("rejects oversized tokens before verifying")` (I, `test/app-jwt.spec.ts`)
- `exp - iat` über 1h + 60 s → `401`: `it("rejects tokens with a lifetime above one hour")` (I, `test/app-jwt.spec.ts`)
- Gültiger App-JWT an `/mcp` → `401`: `it("does not open /mcp for app tokens")` (I, `test/mcp.spec.ts`)
- Hydra-Token trägt `client_id`: K1 in `identity/scripts/smoke.sh` (Schlüsselnamen ausgeben) (E, Identity-Repo)

### Tests: Kein Handoff in neuen Builds

- Gescheiterter OAuth-Login startet keinen Handoff: `failedBrowserLoginNeverStartsTheHandoff` (U, `ios/MakarraTests/LoginStateTests.swift`)
- Android: kein `client=android`-Start, kein `/finish`-Filter: `newBuildHasNoHandoffEntryPoint` (U, `android/app/src/test/…/auth/HandoffTest.kt`)
- Android: eingefügter `ft_`/`stk_` meldet an und wird `Legacy`: `pastedKeyIsStoredAsLegacySession` (U, `android/app/src/test/…/auth/SessionTest.kt`)
- iOS: eingefügter `ft_`/`stk_` meldet an und wird `Legacy`: `pastedKeyBecomesALegacySession` (U, `ios/MakarraTests/LoginStateTests.swift`)
- Handoff-Routen für alte Builds unverändert: bestehende `test/app-login.spec.ts`, `test/app-login-android.spec.ts` bleiben grün (I, `test/`)

### Tests: Erste Anmeldung

- Unbekanntes `sub` → `403 no_account`, kein Konto angelegt: `it("answers 403 no_account and creates nothing")` (I, `test/app-jwt.spec.ts`)
- `client=app_account`: kein Cookie, kein Handoff, Redirect auf `account-ready`: `it("finishes an app account login without a credential")` (I, `test/app-account.spec.ts` (neu))
- Unverifizierte E-Mail → kein Konto, `account-ready?error=email_not_verified`: `it("refuses an app account signup without a verified email")` (I, `test/app-account.spec.ts`)
- Legacy-Übernahme wie im Web, auch nach Bestätigung: `it("takes over a legacy account through the app account step")` (I, `test/app-account.spec.ts`)
- Bestätigungsseite trägt `app_account` bis `POST /auth/signup`: `it("keeps the app_account client through the signup confirmation")` (I, `test/app-account.spec.ts`)
- Android: `403 no_account` → `AccountMissing`, Daten bleiben: `noAccountOpensTheAccountStep` (U, `android/app/src/test/…/auth/SessionTest.kt`)
- Android: `AccountBlocked` → `Hold` für jede Art: `accountBlockedHoldsForEveryKind` (U, `android/core/data/src/test/…/RowOutcomeTest.kt`)
- iOS: `403 no_account` → `.accountMissing`, danach genau ein neuer Login, erste Kette ersetzt: `noAccountRunsTheAccountStepThenOneFreshLogin` (U, `ios/MakarraTests/LoginStateTests.swift`)
- Android: zweites `no_account` zeigt die Meldung, kein Kreis: `secondNoAccountStopsWithAMessage` (U, `android/app/src/test/…/auth/SessionTest.kt`)
- iOS: zweites `no_account` zeigt die Meldung, kein Kreis: `secondNoAccountShowsTheMismatchMessage` (U, `ios/MakarraTests/LoginStateTests.swift`)
- `403` ohne Konto-`reason` bleibt `Forbidden` (Tier): `tierForbiddenStaysForbidden` (U, `android/core/network/src/test/…/OkHttpMakarraApiTest.kt`)
- Kontoschritt ohne zweite Passwort-Eingabe: K13 auf iOS-Simulator und Android-Emulator (E, Identity-Repo)

### Tests: Kontogeneration

- `consent_at < linked_at - 60` → `401 session_predates_account`: `it("rejects tokens consented before the account was linked")` (I, `test/app-jwt.spec.ts`)
- Gelöscht, neu angelegt, gleiches `sub`: alter Token gilt nicht: `it("does not carry tokens across a re-signup with the same sub")` (I, `test/app-jwt.spec.ts`)
- Token ohne `ext.consent_at` → `401`: `it("requires consent_at")` (I, `test/app-jwt.spec.ts`)
- Uhrdrift bis 60 s nimmt den Token an: `it("accepts consent_at within the leeway")` (I, `test/app-jwt.spec.ts`)
- `acceptConsent` setzt `access_token.consent_at`: `consent.test.ts`: `accept stamps consent_at` (U, `identity/ui/lib/consent.test.ts`)
- `ext.consent_at` bleibt nach Refresh gleich: K9 in `identity/scripts/smoke.sh` (E, Identity-Repo)

### Tests: Kontolöschung

- App-Session-Widerruf über die Gate-Route vor `deleteUser`: `it("revokes app consents before deleting the user")` (I, `test/api-account.spec.ts`)
- Gate weg → `503` + `Retry-After`, Nutzer und Daten bleiben: `it("keeps the account when the Hydra revoke fails")` (I, `test/api-account.spec.ts`)
- Konto ohne Ory-Identität wird ohne Gate-Aufruf gelöscht: `it("deletes an account without an Ory identity")` (I, `test/api-account.spec.ts`)
- Android: `503` beim Löschen meldet nicht ab: `failedAccountDeletionKeepsTheSession` (U, `android/app/src/test/…/ui/settings/SettingsViewModelTest.kt`)
- iOS: `503` beim Löschen meldet nicht ab: `failedAccountDeletionKeepsTheKeychain` (U, `ios/MakarraTests/LoginStateTests.swift`)

### Tests: Sperre

- Gesperrt: App-JWT → `403 account_disabled`: `it("answers 403 account_disabled for an app token")` (I, `test/app-jwt.spec.ts`)
- Gesperrt: `ft_` und `stk_` an `/api/*` → `403`: `it("refuses every api key kind of a disabled user")` (I, `test/account-lock.spec.ts` (neu))
- Gesperrt: `stk_` aus dem frischen Cache → `403`: `it("refuses a cached talos key of a disabled user")` (I, `test/account-lock.spec.ts`)
- Gesperrt: Dashboard-Cookie gilt nicht: `it("ignores the session cookie of a disabled user")` (I, `test/account-lock.spec.ts`)
- Gesperrt: MCP-OAuth und `ft_`/`stk_` an `/mcp` → `401`: `it("refuses /mcp for a disabled user")` (I, `test/account-lock.spec.ts`)
- Gesperrt: Login und Bestätigung → `account_disabled`, auch über die Legacy-Übernahme: `it("refuses login and signup confirmation for a disabled user")` (I, `test/account-lock.spec.ts`)
- Gesperrt: offener Handoff-Code tauscht nicht: `it("refuses the handoff exchange for a disabled user")` (I, `test/account-lock.spec.ts`)
- `disableUser()` widerruft `ft_`, Talos, Cookies, MCP-Grants (alle Seiten), Handoffs, Hydra und stempelt: `it("revokes every credential kind and stamps credentials_revoked_at")` (I, `test/account-lock.spec.ts`)
- Talos, Gate-Route oder MCP-Grant-Widerruf scheitert → kein Stempel, nächster Cron-Lauf wiederholt: `it.each(["talos", "gate-route", "mcp-grant"])("leaves credentials_revoked_at unset when %s fails")` (I, `test/account-lock.spec.ts`)
- `disableUser()` zweimal = einmal: `it("disableUser is idempotent")` (I, `test/account-lock.spec.ts`)
- Entsperren nur nach vollständigem Widerruf; Vergleich in Unix-Sekunden: `it("refuses to unlock before every credential is revoked")` (I, `test/account-lock.spec.ts`)
- Keine `/api/*`-Route setzt oder löscht `disabled_at`: `it("exposes no route that changes disabled_at")` (I, `test/account-lock.spec.ts`)
- Android: `403 account_disabled` → `AccountDisabled`, Meldung sichtbar, kein Wipe: `disabledAccountShowsTheMessage` (U, `android/app/src/androidTest/…/AccountDisabledMessageTest.kt` (neu))
- iOS: `403 account_disabled` → `.accountDisabled`, Meldung, kein Wipe: `disabledAccountShowsTheMessageAndKeepsTheDraft` (U, `ios/MakarraTests/LoginStateTests.swift`)

### Tests: Gate-Route

- Worker sendet nur `POST /internal/makarra/app-sessions/revoke` mit `{"subject":<uuid>}`; keine Kennung in Pfad, Query oder Log: `it("sends only the app-session revoke to the gate")` (I, `test/hydra-admin.spec.ts` (neu))
- Gate-Double lehnt anderen Pfad, `GET` und öffentlichen Host ab: `it("mirrors the Traefik rule for the revoke route")` (I, `test/identity-gate.spec.ts`)
- Nur `2xx` ist Erfolg; `404` vom Gate ist ein Fehler: `it("treats a gate 404 as unavailable")` (I, `test/hydra-admin.spec.ts`)
- Ein Subjekt ohne UUID-Form erreicht das Gate nie: `it("refuses a subject that is not a uuid")` (U, `test/hydra-admin.spec.ts`)
- `identity-ui` widerruft nur `makarra-ios` und `makarra-android`, `204` nur nach beiden, `400` für kaputten Body, `404` für fremden Host: `node --test ui/lib/app-sessions.test.ts` (U, Identity-Repo)
- Prod: mTLS, öffentlicher Host `404`, `GET` `404`, kaputter Body `400`, `makarra-web` bleibt: K7 in `identity/deploy/deploy.sh`-Probe (E, Identity-Repo)

### Tests: API-Keys ausstellen

- `POST /api/tokens` mit App-JWT → `403 fresh_login_required`, kein Talos-Aufruf: `it("refuses to mint a key with an app token")` (I, `test/app-jwt.spec.ts`)
- `GET`/`DELETE /api/tokens` mit App-JWT erlaubt: `it("lists and revokes keys with an app token")` (I, `test/app-jwt.spec.ts`)
- `POST /api/tokens` mit `ft_`/`stk_` unverändert: bestehende `test/talos-keys.spec.ts` bleibt grün (I, `test/`)
- Dashboard: Session älter als 10 min → Umleitung mit `prompt=login`, `max_age=600`: `it("asks for a fresh login before minting a key")` (I, `test/dashboard-token-form.spec.ts`)
- Dashboard: frische Session stellt aus: `it("mints a key after a fresh login")` (I, `test/dashboard-token-form.spec.ts`)
- Callback ohne `auth_time` oder zu alt → kein frischer Login: `it("refuses a fresh login without a recent auth_time")` (I, `test/auth-ory.spec.ts`)
- `prompt=login` verlangt erneute Eingabe, `auth_time` folgt ihr: K11 in `identity/scripts/smoke.sh` (E, Identity-Repo)

### Tests: Umstieg und Abschaltung

- Android: Banner nur mit `Legacy`; nach Erneuern `Active`, Legacy-Token gelöscht, Konto-Bindung angewendet; `503` behält `Legacy`: `legacySessionOffersRenewalOnce` (U, `android/app/src/test/…/auth/SessionTest.kt`)
- iOS: dasselbe für Keychain und Draft-Datei: `legacySessionRenewsIntoAnActiveSession` (U, `ios/MakarraTests/LoginStateTests.swift`)
- Handoff zu: Start zeigt Update-Seite, Exchange `410`: `it("closes the handoff after the cutoff")` (I, `test/app-login.spec.ts`)

### Tests: Betrieb

- Jede Bearer-Prüfung schreibt genau eine `auth bearer`-Zeile mit den Feldern: `it("logs one auth line per bearer check")` (I, `test/auth-telemetry.spec.ts` (neu))
- Keine Log-Zeile enthält Token, Tokenteil, `sub`, `jti` oder E-Mail: `it("never logs token material or personal ids")` (prüft jede `console`-Ausgabe aller Verifier-Fälle gegen die Testwerte) (I, `test/auth-telemetry.spec.ts`)
- Ein `kid` außerhalb des Musters wird `"invalid"`: `it("logs an unsafe kid as invalid")` (U, `test/auth-telemetry.spec.ts`)
- `logBearer` nimmt typseitig keinen `string`: `// @ts-expect-error` mit Begründung in `test/auth-telemetry.spec.ts`, geprüft vom Typecheck (U, `test/auth-telemetry.spec.ts`)
- Android loggt keine Token-Endpoint-Bodies und keine `Authorization`-Header: `tokenEndpointCallsAreNeverLogged` (U, `android/core/network/src/test/…/OkHttpMakarraApiTest.kt`)
- iOS loggt keine Token-Endpoint-Bodies und keine `Authorization`-Header: `tokenRequestsNeverReachTheLog` (U, `ios/MakarraTests/APIClientTests.swift`)
- OpenAPI: `bearerAuth` mit `bearerFormat: opaque or JWT`, kein neues Schema: `it("documents bearerAuth as opaque or JWT")` (I, `test/openapi.spec.ts`)
- Neue `kid` nach Rotation: Cooldown `503`, danach `200`, nie `401`: `it("survives a key rotation without a 401")` (I, `test/app-jwt.spec.ts`)
- Alter Schlüssel gelöscht: Token mit alter `kid` → `401` nach frischem Abruf: `it("rejects a removed kid after a fresh fetch")` (I, `test/app-jwt.spec.ts`)
- App-Clients haben alle vier Lifespans: K10 in `identity/scripts/smoke.sh` (E, Identity-Repo)
- `clients.sh --local` legt dieselben Clients lokal an, ohne Secret für `none`: K0 (Vorbedingung des Smoke) (E, Identity-Repo)

### Smoke gegen Hydra v26.2.0

Jede Annahme dieses Designs über Hydra-Verhalten, die noch nicht belegt ist, steht hier; bis zum Lauf gilt jede als unbelegt. Drei Gruppen:

- **Lokal (K0–K6, K8–K12):** gegen den lokalen Stack (`identity/compose.local.yaml`, Issuer `http://localhost:4455`, Admin `127.0.0.1:4445`) als Erweiterung von `identity/scripts/smoke.sh`, mit den App-Clients aus K0 und einem Test-Subjekt. K8 und K11 laufen durch die Seiten von `identity/ui`, nicht über die Admin-API, weil sie deren Logik prüfen. Kein lokaler Schritt berührt Prod. Sie laufen in Phase 1 vor dem Merge des Identity-PRs; K1 liefert die Fixtures für Phase 2.
- **Deploy-Probe (K7):** gegen den Prod-Host, als Teil des Identity-Deploys (`identity/deploy/deploy.sh`), nicht lokal.
- **Mit App-Build (K13, K14):** lokal mit Simulator bzw. Emulator gegen den lokalen Stack, in Phase 4 und 5; der Prod-Teil (Universal Link bzw. App Link mit TestFlight- bzw. release-signiertem Build aus dem internen Track) ist `appLinkOpensTheApp` in Phase 6.

- **K0** `clients.sh --local` legt `makarra-ios`/`makarra-android` aus `deploy/clients/` an. Erwartet: beide Clients da, kein Secret, keine Secret-Datei. Für: alle weiteren Schritte.
- **K1** Code-Flow mit PKCE, `audience=makarra-api`, Scope `offline_access makarra.api`; Payload-Schlüssel ausgeben (`jq keys`). Erwartet: `aud` ∋ `makarra-api`, `scp` ∋ `makarra.api`, `client_id`, `nbf`, `kid` ∈ JWKS, `expires_in` = 3600, kein `id_token`. Für: Verifier-Fixtures, [Claims](#claims).
- **K2** Refresh-Token zweimal einlösen; zwei parallele Refreshes mit demselben Refresh-Token. Erwartet: zweites Einlösen `invalid_grant`, Nachfolger ebenfalls tot; parallel: Antwort des Verlierers und Zustand des Gewinner-Nachfolgers (lebt oder tot) protokollieren. Für: [Lebensdauer](#lebensdauer-rotation-erneuerung), Single-Flight der Apps.
- **K3** `/oauth2/revoke` mit nur `client_id` im Body. Erwartet: Refresh-Token danach `invalid_grant`. Für: App-Abmeldung.
- **K4** `POST /internal/makarra/app-sessions/revoke` an `identity-ui`, vorher Consents für `makarra-ios`, `makarra-android` und `makarra-web`, ein App-Client mit `skip_consent`. Erwartet: beide App-Refreshes `invalid_grant`, `makarra-web`-Refresh lebt; `204` auch ohne passende Zeilen. Für: [Gate-Route](#gate-route-für-den-app-session-widerruf), Löschung, Sperre.
- **K5** neuer Schlüssel in `hydra.jwt.access-token`. Erwartet: JWKS zeigt alten und neuen `kid`; der nächste Token trägt den neuen; nach Löschen des alten nur noch der neue. Für: [Schlüsselrotation](#schlüsselrotation).
- **K6** App-Client löschen und neu anlegen. Erwartet: alte Refresh-Tokens `invalid_grant` (Kaskade). Für: [Notfall](#notfall-alle-app-sessions-beenden).
- **K7** Gate-Route auf dem Prod-Host (Deploy-Probe): ohne Zertifikat, öffentlicher Host, `GET`, kaputter Body, Widerruf mit `makarra-web`-Consent. Erwartet: TLS-Fehler bzw. `404`/`400`; `204`; `makarra-web`-Consent bleibt. Für: [Gate-Route](#gate-route-für-den-app-session-widerruf).
- **K8** Consent-Seiten von `identity/ui` für öffentlichen Client mit Nicht-https-Redirect, für einen mit Nicht-Allowlist-https-Redirect und für die App-Clients. Erwartet: Bildschirm bzw. Skip wie in [Consent](#consent). Für: Consent-Regel.
- **K9** `access_token.consent_at` im Consent setzen, dann Refresh. Erwartet: `ext.consent_at` unverändert im neuen Access-Token. Für: [Kontogeneration](#kontogeneration).
- **K10** Client-JSON der App-Clients lesen. Erwartet: eine https-Redirect-URI, `token_endpoint_auth_method: none`, alle vier Lifespans, Scope exakt. Für: [Lebensdauer](#lebensdauer-rotation-erneuerung), [Redirect-URI](#redirect-uri).
- **K11** Authorize mit `prompt=login` und `max_age=600` bei bestehender Kratos-Session, Login über die Seiten von `identity/ui`. Erwartet: erneute Eingabe verlangt; `auth_time` im ID-Token = Zeitpunkt dieser Eingabe. Für: [API-Keys ausstellen](#api-keys-ausstellen).
- **K12** `secrets.system` als `[neu, alt]` rotieren, Hydra neu starten, dann Refresh und JWKS. Erwartet: alte Refresh-Tokens laufen, JWKS unverändert lesbar; ohne `alt`: alles tot (Gegenprobe). Für: [Schlüsselrotation](#schlüsselrotation).
- **K13** Re-Login nach App-Abmeldung bei bestehender Kratos-Session, im Simulator bzw. Emulator mit Auth Tab. Erwartet: kein Passwort, ein Tipp; gleiches für den Kontoschritt `client=app_account`. Für: [Erste Anmeldung](#erste-anmeldung-aus-der-app), Umstieg.
- **K14** Authorize mit unbekanntem `client_id` und mit falscher Redirect-URI. Erwartet: Hydra zeigt seine Fehlerseite, kein Redirect zur App; die App sieht einen abgebrochenen Login. Für: [Kein Handoff in neuen Builds](#koexistenz-und-migration).

Ergebnisse gehen als Kommentar in den Identity-PR (K13, K14 in den App-PR); ein abweichendes Ergebnis ändert dieses Design vor der nächsten Phase.

## Risiken

| Risiko                             | Wirkung                                                   | Gegenmaßnahme                                                                                                              |
| ---------------------------------- | --------------------------------------------------------- | -------------------------------------------------------------------------------------------------------------------------- |
| Audience/Scope falsch konfiguriert | Verifier lehnt jeden Token ab                             | Smoke K1 mit echtem Token: `aud`, `scp`, `client_id`, `nbf`, `kid`                                                         |
| Falscher Scope-Claim gelesen       | kein Token passt                                          | `scp`-Liste lesen, `scope` nur wenn `scp` fehlt                                                                            |
| Kein Widerruf bis `exp`            | gesperrtes Konto arbeitet weiter                          | 1h-TTL, `disabled_at`, `app_sessions_revoked_at`, `APP_JWT_NOT_BEFORE`                                                     |
| Sitzungsende löscht lokale Daten   | ungesyncte Trainings weg                                  | `reauthRequired`, `RowOutcome.Hold`; Wipe nur bei Abmelden, Löschung, Kontowechsel                                         |
| Verifier kann gerade nicht prüfen  | Massen-Abmeldung                                          | `unavailable` → `503`, Apps wiederholen; `401` nur für ungültige Tokens                                                    |
| Gerät verloren                     | Session bleibt angemeldet                                 | „Alle App-Anmeldungen abmelden" im Dashboard                                                                               |
| Refresh-Token nach Löschung        | altes Gerät kommt ins neue Konto                          | Hydra-Widerruf vor `deleteUser`, Kontogeneration (`consent_at` vs. `linked_at`), `account_id`                              |
| Erste Anmeldung aus der App        | Konto ohne Prüfungen angelegt                             | Konto nur im Worker-Login, `403 no_account` → bestehender Login mit allen Prüfungen                                        |
| Sperre nur für JWTs                | gesperrtes Konto arbeitet weiter                          | `disableUser()` widerruft jede Zugangsart, Prüfung an jeder Nutzer-Auflösung                                               |
| Refresh-Token außerhalb der App    | Session lebt ohne das Gerät weiter                        | Rotation, Reuse Detection, Keychain/Keystore, kein Log, „Alle App-Anmeldungen abmelden"                                    |
| Doppelter Refresh (Race)           | Token-Familie widerrufen                                  | ein Refresher pro Prozess, `refresh(failedAccess)`; Folge ist ein Re-Login ohne Datenverlust                               |
| Offline-Regression                 | nach 1h keine API-Aufrufe ohne Netz                       | Training läuft über die Outbox weiter; bei Reconnect refreshen und flushen; iOS ohne API-Outbox                            |
| Uhrzeit auf dem Gerät              | falsches proaktives Refresh                               | `401` als Wahrheit, `expiresAt` aus der Antwort                                                                            |
| D1-Mapping pro Request             | kein vollständig zustandsloser Pfad                       | akzeptiert; eine PK-Lesung, kein Cache                                                                                     |
| Redirect an falsche App            | Code landet nicht bei Makarra                             | eine https-Redirect-URI, AASA/`assetlinks.json`, PKCE, `state`, Code 10 min                                                |
| Consent ohne Bildschirm            | Grant ohne sichtbaren Client-Namen                        | Skip nur für vertrauliche Clients oder verifizierte https-Redirects                                                        |
| Consent-Screen pro Login           | schlechte UX                                              | `skip_consent` + `first_party`, `scopeText`                                                                                |
| Altes Keychain-/Keystore-Item      | Update meldet aus oder löscht Drafts                      | Session-JSON zuerst parsen, Legacy weiter lesen                                                                            |
| Per-Client-TTL falsch              | Apps laufen zu lange oder zu kurz                         | alle vier Lifespans je App-Client (K10), `exp - iat`-Grenze im Verifier, `makarra-web` unberührt                           |
| Gate-Route zu breit                | Widerruf trifft andere Clients oder Hydra Admin ist offen | fester Pfad, Client-Liste im Code von `identity/ui`, öffentlicher Router ohne `/internal/`, mTLS + Header; Deploy-Probe K7 |
| Kennung einer Person in URLs       | Kennung in Logs und Traces                                | Subjekt nur im JSON-Body; keine Kennung in einer URL, die der Worker baut                                                  |
| Langlebiger Key aus kurzem Token   | Zugang überlebt die Session                               | `POST /api/tokens` nicht mit App-JWT; Dashboard nur nach frischer Anmeldung                                                |
| Dauerhafter `401` nach Refresh     | ein Refresh je API-Aufruf                                 | abgelehnter frischer Token löst keinen weiteren Refresh aus; `200`-Zahl am Token-Endpoint                                  |
| Tokens im Log                      | Zugang aus Logdaten                                       | `BearerEvent` nur aus Enums und `SafeKid`, Test über alle Verifier-Fälle                                                   |
| Schlüsselrotation                  | Massen-`401`                                              | Cooldown-`503`, alter Schlüssel erst nach 1h + 60 s weg, `secrets.system` nur `[neu, alt]`                                 |

## Phasenplan

Prod gibt es nur in einer Umgebung (`wrangler.jsonc` ohne `env`); „Staging" heißt `wrangler dev` gegen den lokalen Stack, iOS-Simulator mit `MAKARRA_SERVER=loopback`, Android mit `-Pmakarra.baseUrl`. Jede Prod-Änderung braucht Henrys Freigabe; sie steht als **Henry** bei der Phase.

0. **ADR** (Doku-PR): die [Entscheidungen](#entscheidungen) unten als ADR. Prüfung: `mise run check`. **Henry:** ADR freigeben.
1. **Identity-Repo** (PR im Identity-Repo): öffentliche Clients `makarra-ios`/`makarra-android` mit `token_endpoint_auth_method: none`, einziger Redirect-URI `https://makarra.stammkneipe.dev/auth/app/oauth`, `audience`-Allowlist `makarra-api`, `scope` `offline_access makarra.api`, `skip_consent` + `first_party`, Consent-Regel in `isFirstParty`, `scopeText` für `makarra.api` (Art.-9-Text, [Consent](#consent)), kein Secret für `none`-Clients in `deploy/clients.sh`, alle vier Per-Client-Lifespans explizit (1h Access, 720h Refresh), `clients.sh --local`, `consent_at` in `acceptConsent`, Endpunkt und Router der [Gate-Route](#gate-route-für-den-app-session-widerruf), öffentlicher Router ohne `/internal/`, Deploy-Probe. Die globale JWT-Strategie bleibt unangetastet. Prüfung: lokaler [Smoke](#smoke-gegen-hydra-v2620) K0–K6 und K8–K12 grün vor dem Merge, Ergebnisse als PR-Kommentar; K7 beim Deploy. Rückweg: vorherigen Identity-Deploy zurückspielen; die neuen Clients haben noch keine Nutzer. **Henry:** PR (Zugriffsänderung, `CODEOWNERS`) und Deploy.
2. **Worker-Verifier** (PR): `src/jwks.ts`, `src/hydra-jwt.ts` mit der [Reihenfolge der Prüfung](#reihenfolge-der-prüfung), `BearerAuth`-Fälle, Einbau nur in `src/bearer.ts`, Konfiguration durch `requireUser` (`src/routes/training-support.ts:30`), `APP_JWT_*`-Vars, `src/auth-telemetry.ts`, `account_id` in `/api/profile`, OpenAPI `bearerFormat`, `src/routes/app-links.ts` mit AASA, `assetlinks.json` und Fallback-Seite. Flag `off`. Tests gegen den lokalen OIDC-Provider mit `aud`, `scp`, `nbf`, `ext.consent_at` und zwei `kid`s (`test/oidc-provider.ts`), Claims nach den K1-Fixtures. Prüfung: `mise run check`. Rückweg: vorherige Version deployen; mit `off` ändert sich für installierte Builds nichts. **Henry:** Deploy.
3. **Worker-Kontolebenszyklus** (PR, nach Phase 1 live): Migrationen (drei INTEGER-Spalten in `users`, `app_account` und `max_age` in `login_transactions`/`pending_signups`, `sessions.authenticated_at`), `findBearerUser`, Prüfungen und `disableUser()` mit Cron aus [Sperre](#sperre-alle-zugänge), `src/hydra-admin.ts` mit Widerruf bei Löschung und Formular „Alle App-Anmeldungen abmelden", Kontoschritt `app_account`, Ausstellungsregel aus [API-Keys ausstellen](#api-keys-ausstellen), MCP-Consent-Text ([Consent](#consent)). Prüfung: `mise run check`. Rückweg: vorherige Version deployen; die Migrationen sind additiv und bleiben. **Henry:** `wrangler d1 migrations apply makarra --remote` und Deploy.
4. **iOS-Client** (PR): Token-Endpoint, PKCE, `.https`-Callback, Associated Domains, Refresh-Actor im Besitz von `LoginState` mit der Regel für abgelehnte frische Tokens, Refresh-Retry in `APIClient.send`, `APIError.reauthRequired`/`.accountBlocked`, Zustände `.reauthRequired`/`.accountMissing`/`.accountDisabled`, Session-JSON im Keychain, `restore()`/`APIToken` ohne Verwerfen, Banner „Anmeldung erneuern". Prüfung: `ios/scripts/check.sh`; K13 und K14 im Simulator. Rückweg: Build nicht ausliefern; der Worker ist unberührt. **Henry:** Associated-Domains-Capability der App-ID, TestFlight-Upload.
5. **Android-Client** (PR): dasselbe auf `Session`/`KeystoreTokenStore`, Auth Tab, `restore()`-Shape-Gate, 401-Retry in `OkHttpMakarraApi.call`, `ApiFailure.ReauthRequired`/`AccountBlocked`, `RowOutcome.Hold`, `SessionState.ReauthRequired`/`AccountMissing`/`AccountDisabled`, ein Refresher in `AppGraph`. Prüfung: `cd android && ./gradlew check` und `./gradlew connectedCheck` (die `androidTest`-Tests laufen nur dort); K13 und K14 im Emulator. Rückweg: Build nicht ausliefern. **Henry:** Release-Signatur, F-Droid-Build mit Release-Signatur, Upload in den internen Track.
6. **Rollout** (Betrieb, kein PR): Worker `APP_JWT_AUTH=on` (sicher ohne App-Release: kein heutiger Client sendet einen JWT-förmigen Bearer, `APIToken.swift:11`, `TokenShape.kt:16`). Prod-Smoke mit Testkonto auf einem TestFlight-Build bzw. internem Track-Build, den zuerst nur Henry bekommt (`appLinkOpensTheApp`), dann Freigabe an alle Tester. Prüfung: Telemetrie-Regel aus [Auth-Telemetrie](#auth-telemetrie). Rückweg: `APP_JWT_AUTH=off`. **Henry:** jeder Schritt.
7. **Aufräumen** (PR nach Betrieb): [Handoff-Abschaltung](#handoff-abschaltung-q10) mit einem Deploy und einer Datenänderung, danach Handoff-Code und Routen entfernen; OpenAPI und `docs/ios/plan.md`/`docs/android/PLAN.md` nachziehen. Prüfung: `mise run check`. Rückweg: vorherige Version deployen; der Bulk-Widerruf ist nicht umkehrbar. **Henry:** Stichtag, Deploy, Bulk-Widerruf.

Dieser PR enthält nur das Design.

## Entscheidungen

Aus den offenen Fragen des ersten Entwurfs, mit Evidenz:

- **Access-TTL und Refresh (Q1):** Access 1h, Refresh 720h gleitend, beides per Client explizit gesetzt. Deckt sich mit der globalen Hydra-Konfiguration (`hydra.yaml:65`); Offline-Training läuft über die Outbox weiter, bei Reconnect wird erneuert und geflusht.
- **Rotation (Q2):** Hydra-Default: strikte Einmal-Rotation, Grace `0s`, Reuse widerruft die Familie. Die Apps teilen deshalb einen Refresh pro Prozess.
- **Audience und Custom Scope (Q3):** möglich, mit drei Bedingungen: Client-Allowlist, `audience` im Authorize-Request, Consent gewährt sie (`identity/ui/lib/consent.ts:47`). Zusätzlich pinnt der Verifier `client_id` auf die App-Clients (`APP_JWT_CLIENTS`).
- **Bedeutung von `sub` (Q4):** gleich der Kratos-Identity-ID und damit `auth_identities.subject` (`src/db/ory-identity.ts:6`). Das Mapping ist belegt.
- **Clients (Q5):** getrennt pro Plattform (`makarra-ios`, `makarra-android`) wegen eigener Namen, Allowlists, Lifespans und Widerrufe; ein zusätzliches JSON in `identity/deploy/clients/`.
- **Redirect-URI (Q6):** Universal Links (iOS) und App Links (Android) ab v1, `https://makarra.stammkneipe.dev/auth/app/oauth`; AASA und `assetlinks.json` liefert der Worker. Kein Custom Scheme für die neuen Clients.
- **Denylist (Q7):** ja, sofort, für jede Zugangsart. `users.disabled_at`, geprüft in jeder Nutzer-Auflösung (JWT, `ft_`, `stk_`, Cookie, MCP-OAuth, Login) im selben Query; `disableUser()` widerruft alle Zugänge und stempelt `credentials_revoked_at` (siehe [Sperre: alle Zugänge](#sperre-alle-zugänge)).
- **Hydra-Admin bei Löschung (Q8):** heute nicht über das Gate erreichbar (`identity/compose.prod.yaml`, nur Talos/Keto). Die App-Abmeldung nutzt den öffentlichen `/oauth2/revoke`; der Löschungs-Widerruf braucht die neue Gate-Route aus Phase 1.
- **OAuth-Bibliothek (Q9):** handgeschrieben auf beiden Plattformen. iOS verbietet Drittpakete ohne ADR (`docs/decisions/ADR-003-ios-client.md`); Android bräuchte sonst eine Zeile in `docs/android/dependencies.md`. Custom Tab existiert, der Token-POST ist ein OkHttp-Formular, die Endpunkte stehen fest.

- **Handoff-Abschaltung (Q10):** fester, angekündigter Stichtag, belegt durch die Bestätigung jedes bekannten Testers; dann ein Deploy (Handoff zu) und ein Bulk-Widerruf der `source='app'`-Tokens mit Henrys Freigabe (siehe [Handoff-Abschaltung](#handoff-abschaltung-q10)).
- **Umstieg (M3):** ein Tipp „Anmeldung erneuern"; der Legacy-Token wird auf dem Gerät gelöscht und nach dem Stichtag per Bulk-Widerruf beendet; kein `retire`-Endpunkt, kein stiller Wechsel (siehe [Umstieg](#umstieg-bestehender-app-anmeldungen)).
- **Umfang der Migration:** nur TestFlight- und interne Tester; keine lange Koexistenz, kein Shadow-Modus (siehe [Koexistenz und Migration](#koexistenz-und-migration)).
- **Konto fehlt (`403 no_account`):** Konten entstehen nur im Worker-Login; die App öffnet die Kontoseite des Workers (`client=app_account`) und startet danach genau einen neuen Login (siehe [Erste Anmeldung](#erste-anmeldung-aus-der-app)).
- **Kontogeneration:** ein App-Token gilt nur, wenn sein `ext.consent_at` nicht vor `linked_at − 60` liegt; kein Tombstone (siehe [Kontogeneration](#kontogeneration)).
- **Reihenfolge der Prüfung:** eine Tabelle mit 14 Zeilen, Kontofakten vor Widerrufsgrenzen (siehe [Reihenfolge der Prüfung](#reihenfolge-der-prüfung)).
- **Widerruf aller App-Anmeldungen eines Nutzers:** Gate-Route mit festem Pfad zu einem Endpunkt in `identity/ui`, Client-Liste im Code, Subjekt im Body, öffentlicher Router ohne `/internal/`; Stempel erst nach dem Widerruf, Vergleich über `consent_at` mit 60 s (siehe [Gate-Route](#gate-route-für-den-app-session-widerruf)).
- **Sperre:** `disableUser()` widerruft jede Zugangsart und stempelt nur, wenn jeder Schritt gelingt (siehe [Sperre](#sperre-alle-zugänge)).
- **`stk_` ausstellen:** nur nach einer Browser-Anmeldung, deren `auth_time` höchstens 10 Minuten zurückliegt; nie mit einem App-JWT (siehe [API-Keys ausstellen](#api-keys-ausstellen)).
- **Consent-Text:** Ein angezeigter Consent für einen Dienst außerhalb der Makarra-Apps nennt Trainings- und Körpergewichtsdaten und den Empfänger; „Erlauben" ist die Einwilligung nach Art. 9 DSGVO (siehe [Consent](#consent)).
- **F-Droid:** nur mit Release-Schlüssel signierte APKs (siehe [Redirect-URI](#redirect-uri)).

## Offene Punkte

Nur was eine Entscheidung von Henry oder einen Smoke-Lauf braucht.

**Henry:**

1. Erledigt (2026-12-14): Design freigegeben, auch der Schnitt von `retire` und die Q10-Abschaltung per Stichtag.
2. Associated-Domains-Capability für `NFA76YYT27.dev.stammkneipe.makarra` im Apple-Developer-Konto einschalten und das Provisioning-Profil erneuern.
3. Erledigt: `4D:84:…:D2:9B` ist der Release-Keystore aus ADR-026 (GitHub-Secrets `MAKARRA_KEYSTORE_*`). F-Droid veröffentlicht mit dieser Signatur (reproduzierbarer Build, `AllowedAPKSigningKeys`).
4. Alle Play-App-Signing-Fingerprints nachtragen, bevor sich die erste Play-Track-Installation anmeldet.
5. Liste der bekannten Tester führen, Stichtag ankündigen, Bestätigungen einholen ([Handoff-Abschaltung](#handoff-abschaltung-q10)).
6. Erledigt: Android-App-Keys (`stk_`) bleiben außerhalb des Bulk-Widerrufs; die Tester widerrufen sie in der Token-Liste.
7. Erledigt: Workers-Traces bleiben an, mit der URL-Regel aus [Redaktion](#redaktion).

**Smoke:** K0–K14 aus [Smoke](#smoke-gegen-hydra-v2620); bis zum Lauf ist jede dort genannte Annahme unbelegt. Ebenfalls offen: wie ein laufender Refresh gegen den Hydra-Widerruf auf der Datenbank des Identity-Hosts ausgeht (die Stempel-Regel deckt den Access-Token ab), und dass die Consent-UI `skip_consent` nur über `isFirstParty` liest (Identity-Repo nicht gelesen).

## Evidenz

- Worker: `src/bearer.ts`, `src/auth.ts`, `src/oidc.ts`, `src/identity.ts`, `src/db/users.ts`, `src/db/account.ts`, `src/db/ory-identity.ts`, `src/db/talos-keys.ts`, `src/api-keys.ts`, `src/oauth.ts`, `src/http.ts`, `src/schemas.ts`, `src/scheduled.ts`, `src/routes/app-login.ts`, `src/routes/login-callback.ts`, `src/routes/login-finish.ts`, `src/routes/signup.ts`, `src/routes/connections.ts`, `src/routes/token-forms.ts`, `src/routes/api.ts`, `src/routes/training-support.ts`, `src/routes/account.ts`, `src/talos.ts`, `src/db/handoffs.ts`, `src/worker.ts`, `src/identity-gate.ts`, `src/keto.ts`, `public/_headers`, `wrangler.jsonc`, `migrations/`
- iOS: `ios/project.yml`, `ios/Makarra/Support/Makarra.entitlements`, `ios/Makarra/App/AppLogin.swift`, `ios/Makarra/App/LoginState.swift`, `ios/Makarra/Models/APIToken.swift`, `ios/Makarra/Models/ErrorBody.swift`, `ios/Makarra/Services/APIClient.swift`, `ios/Makarra/Services/TokenStore.swift`, `ios/Shared/AppIdentifiers.swift`, `docs/ios/plan.md` (Abschnitt 2)
- Android: `android/app/src/main/kotlin/dev/stammkneipe/makarra/auth/*.kt`, `android/app/src/main/kotlin/dev/stammkneipe/makarra/AppGraph.kt`, `android/core/network/src/main/kotlin/dev/stammkneipe/makarra/network/OkHttpMakarraApi.kt`, `android/core/data/src/main/kotlin/dev/stammkneipe/makarra/data/KeystoreTokenStore.kt`, `docs/android/PLAN.md`
- Identity-Repo: `identity/config/hydra/hydra.yaml`, `identity/config/hydra/hydra.local.yaml`, `identity/deploy/clients/makarra-web.json`, `identity/deploy/clients.sh`, `identity/deploy/deploy.sh`, `identity/deploy/backup/restore-checks.sh`, `identity/ui/lib/consent.ts`, `identity/ui/lib/ory.ts`, `identity/ui/app/consent/page.tsx`, `identity/compose.prod.yaml`, `identity/compose.local.yaml`
- Client-Version-Gate: `docs/decisions/ADR-027-client-version-gate.md` auf Branch `feat/client-version-gate`
- Entscheidungen: `docs/decisions/ADR-002-oidc-multi-user.md`, `ADR-003-ios-client.md`, `ADR-004-app-login.md`, `ADR-015-ory-identity.md`, `ADR-023-android-auth.md`
- Tests: `test/oidc-provider.ts`, `test/auth.spec.ts`
- Hydra v26.2.0 Quellcode (Fosite): `strategy_jwt.go`, `claims_jwt.go`, `audience_strategy.go`, `authorize_request_handler.go`, `flow_refresh.go`, `flow_authorize_code_token.go`, `handler.go`; Hydra: `oauth2/session.go`, `consent/handler.go`, `consent/strategy_default.go`, `persistence/sql/persister_consent.go`
- Plattformen: Apple `ASWebAuthenticationSession.Callback.https(host:path:)` (verlangt `webcredentials`), Android Auth Tab (`AuthTabIntent`, https-Redirect mit Digital Asset Links), RFC 8252 §7.2 und §8.6

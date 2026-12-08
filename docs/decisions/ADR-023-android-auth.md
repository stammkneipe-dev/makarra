# ADR-023 Android meldet sich über den bestehenden App-Handoff an

## Kontext

`/api/*` akzeptiert undurchsichtige Bearer `ft_` und `stk_v1_` (`src/bearer.ts`). OIDC-Access-Tokens von Hydra sind kein API-Credential. Die iOS-App öffnet `GET /auth/oidc/ory/start?client=ios`, fängt `makarra://auth/finish?code=…` und tauscht den Code bei `POST /auth/app/exchange` gegen ein `ft_`-Token (ADR-004, ADR-015). `client=android` ist heute ungültig und liefert 404 (`src/schemas.ts`, `test/app-login.spec.ts`). Issue #81 beschreibt Apps als öffentliche OIDC-Clients von Hydra. ADR-015 hat Hydra-Tokens in der App ausdrücklich nicht gebaut, weil der API-Weg der opake Token bleibt.

## Entscheidung

- **Dieselbe Übergabe wie iOS.** Custom Tab auf `/auth/oidc/ory/start?client=android`. Der Worker macht PKCE gegen Hydra. Die App fängt `makarra://auth/finish?code=…` und tauscht den Code. Der Body ist `{ "code", "device_name" }`. `device_name` ist Pflicht aus der App, sonst hieße das Token „iPhone“ (`src/routes/app-login.ts`). Henry hat das am 2026-12-06 bestätigt.
- **Das Credential der App ist ein `stk_v1_`-Schlüssel von Talos.** Die App schickt ihn als Bearer. `src/bearer.ts` löst `stk_v1_` über Talos auf, Hydra-JWTs nicht. Die Form steht in `talosKeySchema` (`src/talos.ts`). Heute gibt `POST /auth/app/exchange` für jeden Client `ft_` aus `mintApiToken()` zurück. Für `client=android` gibt der Exchange einmalig den Schlüssel aus `issueTalosKey` zurück. Der iOS-Zweig bleibt bei `mintApiToken()`. Die App speichert das Ergebnis der Übergabe nur, wenn es `talosKeySchema` erfüllt.
- **Einfügen bleibt der Rückfall**, eingeklappt, wie auf iOS. Gespeichert wird nur, was `src/bearer.ts` als Bearer annimmt (`ft_` oder `stk_v1_`). Jeder `401` löscht den Token und zeigt die Anmeldung. Ablage: AES-GCM, Schlüssel im Android Keystore, Datei in DataStore. Nicht `EncryptedSharedPreferences`. Die App sieht keinen Hydra-Refresh-Token.
- **Sign in with Google und Passkey** laufen auf der Ory-Seite im Custom Tab, nicht über den Credential Manager in der App. Ein Google-Token an der App vorbei würde die Kontoverknüpfung in Kratos umgehen.
- **Bis [#173](https://github.com/henrysachs/makarra/issues/173) in Produktion ist,** funktioniert nur das Einfügen. Der Client und seine Tests laufen gegen MockWebServer.

## Abgelehnt

- **Hydra-Access-Token als Bearer.** `bearerAuth` prüft ihn nicht. Ein zweiter Token-Typ in der App, Refresh, Audience und Uhrzeit, ohne dass der Worker mitzieht.
- **AppAuth.** Die App spricht nicht mit dem Token-Endpoint. Ein Custom Tab auf den bestehenden Start reicht.
- **Eigene App-Session neben dem opaken Bearer.** ADR-004 hat das für iOS abgelehnt. Widerruf läuft über die vorhandene Token-Liste. `stk_` ist dieser Bearer, ausgestellt von Talos, kein zweiter Sitzungstyp.
- **App Link statt Schema, in v1.** Sicherer gegen eine fremde App mit demselben Schema. ADR-004 hat das Risiko angenommen, weil der Code einmalig und 60 Sekunden gültig ist. Dieselbe Grenze. Ein App Link kann später dazukommen, ohne den Token-Typ zu ändern.
- **Credential Manager für Google.** Die Login-UI ist Ory Elements, gemeinsam für alle stammkneipe-Apps (#81).

## Folgen

- Backend ist [#173](https://github.com/henrysachs/makarra/issues/173), von Henry am 2026-12-06 freigegeben, eigener PR, nicht dieser Plan-PR: `android` in `loginClientSchema`, in der CHECK-Constraint von `login_transactions.client` (neue Migration, `0006` nicht anfassen) und im OpenAPI-Enum. `login-finish.ts` behandelt `android` wie `ios` und leitet auf dieselbe `makarra://auth/finish`. Der Exchange für `android` ruft `issueTalosKey` auf. Der Exchange für `ios` bleibt `mintApiToken()`.
- Die App registriert das Schema `makarra`, Host `auth`, Pfad `/finish`.
- Spätere Überlegung, keine Arbeit in diesem Plan: App-Sessions auf iOS und Android können gemeinsam auf kurzlebige Hydra-JWT-Access-Tokens mit Refresh umgestellt werden. `stk_` bleibt der langlebige Schlüssel für Agenten und MCP. Das ersetzt dieses ADR nicht, solange niemand es neu entscheidet.

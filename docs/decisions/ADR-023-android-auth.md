# ADR-023 Android meldet sich über den bestehenden App-Handoff an

## Kontext

`/api/*` akzeptiert undurchsichtige Bearer `ft_` und `stk_v1_` (`src/bearer.ts`). OIDC-Access-Tokens von Hydra sind kein API-Credential. Die iOS-App öffnet `GET /auth/oidc/ory/start?client=ios`, fängt `makarra://auth/finish?code=…` und tauscht den Code bei `POST /auth/app/exchange` gegen ein `ft_`-Token (ADR-004, ADR-015). `client=android` ist heute ungültig und liefert 404 (`src/schemas.ts`, `test/app-login.spec.ts`). Issue #81 beschreibt Apps als öffentliche OIDC-Clients von Hydra. ADR-015 hat Hydra-Tokens in der App ausdrücklich nicht gebaut, weil der API-Weg der opake Token bleibt.

## Entscheidung

- **Dieselbe Übergabe wie iOS.** Custom Tab auf `/auth/oidc/ory/start?client=android`. Der Worker macht PKCE gegen Hydra. Die App fängt `makarra://auth/finish?code=…` und tauscht den Code. Der Body ist `{ "code", "device_name" }`. `device_name` ist Pflicht aus der App, sonst hieße das Token „iPhone“ (`src/routes/app-login.ts`).
- **Der API-Token bleibt opak.** Gespeichert wird nur dieser Bearer, verschlüsselt mit AES-GCM, Schlüssel im Android Keystore, Datei in DataStore. Nicht `EncryptedSharedPreferences`. Nicht der Refresh-Token von Hydra, den die App nie sieht.
- **Einfügen bleibt der Rückfall**, eingeklappt, wie auf iOS. Ein Token, der nicht `ft_` (43 Zeichen nach dem Präfix) oder `stk_v1_` (Länge 16 bis 256) ist, wird nicht gespeichert. Jeder `401` löscht den Token und zeigt die Anmeldung.
- **Sign in with Google und Passkey** laufen auf der Ory-Seite im Custom Tab, nicht über den Credential Manager in der App. Ein Google-Token an der App vorbei würde die Kontoverknüpfung in Kratos umgehen.
- **Bis das Backend `android` kennt,** funktioniert nur das Einfügen. Der Client und seine Tests laufen gegen MockWebServer und brauchen den Produktionsserver dafür nicht.

## Abgelehnt

- **Hydra-Access-Token als Bearer.** `bearerAuth` prüft ihn nicht. Ein zweiter Token-Typ in der App, Refresh, Audience und Uhrzeit, ohne dass der Worker mitzieht.
- **AppAuth.** Die App spricht nicht mit dem Token-Endpoint. Ein Custom Tab auf den bestehenden Start reicht.
- **Eigene App-Session neben `ft_`.** ADR-004 hat das für iOS abgelehnt. Widerruf läuft über die vorhandene Token-Liste.
- **App Link statt Schema, in v1.** Sicherer gegen eine fremde App mit demselben Schema. ADR-004 hat das Risiko angenommen, weil der Code einmalig und 60 Sekunden gültig ist. Dieselbe Grenze. Ein App Link kann später dazukommen, ohne den Token-Typ zu ändern.
- **Credential Manager für Google.** Die Login-UI ist Ory Elements, gemeinsam für alle stammkneipe-Apps (#81).

## Folgen

- Backend, getrennt und nur nach Henrys Freigabe: `android` in `loginClientSchema`, in der CHECK-Constraint von `login_transactions.client` (neue Migration, `0006` nicht anfassen) und im OpenAPI-Enum. `login-finish.ts` behandelt `android` wie `ios` und leitet auf dieselbe `makarra://auth/finish`. Der Exchange-Endpunkt bleibt.
- Die App registriert das Schema `makarra`, Host `auth`, Pfad `/finish`.
- Wer später doch Hydra-Tokens an `/api` will, ersetzt dieses ADR. Die Phasen davor bauen den Handoff.

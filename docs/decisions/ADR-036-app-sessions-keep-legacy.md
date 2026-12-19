# ADR-036 Bestehende App-Anmeldungen bleiben beim Wechsel auf JWT

## Kontext

`docs/design/app-hydra-sessions.md` (#176) stellt App-Sessions auf Hydra-JWT-Access-Tokens mit Refresh um. Der freigegebene Entwurf sah für bestehende Anmeldungen ein Banner „Anmeldung erneuern", einen angekündigten Stichtag und danach einen Bulk-Widerruf aller `source='app'`-Tokens vor. Begründung war, dass die Apps nur bei TestFlight-Testern laufen. Das stimmt nicht mehr: iOS ist im App Store, Android auf GitHub/Obtainium.

Ein stiller Wechsel eines bestehenden Tokens nach JWT geht nicht: Hydra v26.2.0 hat keinen Token-Exchange (RFC 8693), RFC 7523 liefert kein Refresh-Token, und ein Worker, der Logins selbst bestätigt, wäre Identity-Provider für alle Clients.

Die App-Tokens sind dieselben Formate, die der Worker ohnehin dauerhaft annimmt: iOS bekommt beim Login `ft_` (ADR-004, ADR-015), Android `stk_v1_` (ADR-023). Beide prüft `src/bearer.ts` für API-Keys, Coach-Agent und MCP weiter. Eine App-Anmeldung mit diesen Tokens ist kein zweiter Prüfpfad.

## Entscheidung

- Bestehende App-Anmeldungen laufen weiter, solange ihr Token gilt. Kein Banner, kein Stichtag, kein Bulk-Widerruf.
- Neue Anmeldungen in Builds mit JWT-Unterstützung bekommen JWT plus Refresh. Dazu zählt jede Anmeldung nach „Abmelden" oder nach einem `401`.
- iOS-`ft_` läuft nicht ab. Android-`stk_` läuft nach einem Jahr ab (ADR-015); danach führt der `401` zur Anmeldung, und die ist in einem neuen Build JWT.
- Der Handoff (`client=ios|android`, `POST /auth/app/exchange`) bleibt für alte Builds offen.
- Ein noch gespeicherter Legacy-Token wird erst nach einem erfolgreichen JWT-Login und der Konto-Bindung vom Gerät gelöscht und über die Token-Liste beendet.
- Einzelne Tokens widerruft der Nutzer in der Token-Liste. Sperre und Löschung beenden alle Zugänge über `disableUser()`.

## Folgen

- Der Worker trägt JWT- und `ft_`/`stk_`-App-Sessions dauerhaft nebeneinander. Das ist kein Zusatzaufwand, weil `ft_`/`stk_` für API-Keys ohnehin bleiben.
- Lange laufende iOS-Anmeldungen haben weiter keinen Refresh und tragen kein `sub`. Die Konto-ID für lokale Daten kommt deshalb weiter aus `GET /api/profile` (`id`, PR #407).
- Eine spätere Mindestversion über den Client-Version-Gate (ADR-027) kann alte Builds ausschließen. Das ist eine eigene Entscheidung.

## Abgelehnt

- **Stichtag mit Bulk-Widerruf:** meldet öffentliche Nutzer ohne Not ab; ein alter Android-Build löscht dabei Drafts, Mirror und Outbox (`Session.kt`).
- **Pflicht-Banner „Anmeldung erneuern":** Aufwand für jeden Nutzer ohne Sicherheitsgewinn, solange `ft_`/`stk_` ohnehin gültige Bearer bleiben.

# ADR-008 MCP-Server für Agenten

## Kontext

Agenten wie Grok Bot, Claude oder ChatGPT sollen Makarra direkt nutzen, ohne eigenen Client für die REST-API. Grok Bot bindet Remote-MCP-Server per URL ein, mit OAuth-Connect-Card oder mit einem API-Key-Header ([Anleitung](https://composio.dev/content/how-to-add-mcp-servers-to-grok-bot)). Der Bot läuft in der Cloud, ein lokaler stdio-Server reicht also nicht. Issue #63.

## Entscheidung

- **Transport:** Streamable HTTP unter `/mcp`, zustandslos. Pro Request baut der Worker einen frischen `McpServer` für genau einen Nutzer. Kein Durable Object, keine MCP-Session. 2025er-Clients laufen über den stateless Legacy-Pfad des SDK, `GET` und `DELETE` auf `/mcp` sind `405`.
- **SDK:** `@modelcontextprotocol/server` 2.4.0 mit seinem eigenen `createMcpHandler`. Das Paket `agents` ist nicht dabei. Gemessen: `agents` 0.34.1 zieht 52 Pakete (93 MB in `node_modules`, darunter Babel-Plugins und Rolldown), sein `createMcpHandler` ist ein dünner Wrapper um denselben SDK-Handler und brachte im Bundle-Test 8 KB mehr. Was der Wrapper zusätzlich tut, die Origin-Prüfung, erledigt hier `originValidationResponse` aus dem SDK. Den Nutzer reicht `src/worker.ts` als Closure in die Server-Fabrik, `getMcpAuthContext` wird nicht gebraucht.
- **Tools:** dünne Schicht über `src/db`, `src/domain` und `src/services`, kein HTTP-Selbstaufruf. `src/mcp` importiert nichts aus `src/routes`. Was REST und MCP teilen (Prüfen, Anlegen, Lesemodelle), liegt in `src/services`, ohne Hono; die Routen lesen dort nur HTTP ein und schreiben die Antwort (#131). Eingaben nutzen die Zod-Schemas der REST-Routen (`sessionListQuerySchema`, `planListQuerySchema`, `planExerciseCreateSchema`, `templateCreateSchema`, `bodyweightCreateSchema`, `profilePatchSchema`), Schreib-Tools laufen durch dieselben Prüfungen (`preparePlan`, `prepareTemplateExercises`, `dateTaken`). So können MCP und REST nicht auseinanderlaufen. Ergebnis ist `structuredContent` plus eine kurze Zusammenfassung und dasselbe JSON als Text.
  - Lesen (`readOnlyHint: true`): `get_profile`, `search_exercises`, `list_sessions`, `get_session`, `get_exercise_progression`, `get_personal_best`, `get_week_stats`, `get_progression`, `get_bodyweight_trend`, `get_muscle_volume` (ADR-011), `list_plans`, `list_templates`, `list_programs`, `get_program_progress`, `get_exercise_settings` (#94; `get_session` liefert bei eigenen Sessions die Einstellungen je Übung mit).
  - Schreiben (`readOnlyHint: false`): `create_plan` (aus Vorlage oder Übungsliste), `create_template` (aus Übungsliste oder aus einer Kraft-Session), `log_bodyweight`, `update_profile`, `log_strength_session` (#284), `start_program`, `create_program` (ADR Trainingspläne), `create_exercise` (ADR-013). `delete_plan` trägt zusätzlich `destructiveHint: true`.
  - **Schreibregeln:** Löschen nur für Pläne. Sessions, Sätze und Gewichtseinträge löscht ein Agent nicht. Keine Tools für Konto, Tokens oder Export.
- **Auth, zwei Token-Arten auf `/mcp`:**
  - `ft_`-API-Token aus dem Dashboard, für Grok Bots Header-Variante (`Authorization: Bearer ft_…`). Erkannt am Präfix, geprüft mit `apiTokenUser` aus `src/auth.ts`, also SHA-256 und dieselbe Tabelle wie `/api/*`.
  - OAuth-Access-Token von `@cloudflare/workers-oauth-provider` 1.4.0. Der Worker ist selbst Authorization Server (RFC 8414, Dynamic Client Registration nach RFC 7591, PKCE S256) und Protected Resource (RFC 9728). Diese Tokens haben die Form `userId:grantId:secret` und beginnen nie mit `ft_`. Geprüft werden sie im Validator von `OAuthResourceServer` über `OAuthAuthorizationServer.validateToken`, inklusive Audience `…/mcp`.
  - Kein Token oder ein ungültiger: `401` mit `WWW-Authenticate: Bearer realm="OAuth", resource_metadata=".../.well-known/oauth-protected-resource/mcp"`.
  - `/api/*` bleibt bei `ft_`-Tokens. Ein OAuth-Token bekommt dort `401`.
- **Rollen statt `OAuthProvider`:** `src/worker.ts` leitet `/mcp` und `/.well-known/oauth-protected-resource*` an einen `OAuthResourceServer`, `/.well-known/oauth-authorization-server`, `/oauth/token` und `/oauth/register` an einen `OAuthAuthorizationServer`, alles andere an die Hono-App wie bisher. Der kombinierte `OAuthProvider` hätte `ft_`-Tokens nur über `resolveExternalToken` angenommen, das die Bibliothek als Kompatibilitätspfad für Fremd-Tokens beschreibt. Mit den Rollen ist der Validator unsere eigene Funktion und beide Token-Arten sind gleichrangig.
- **`/oauth/authorize`:** eigene Seite in Hono. Ohne `ft_session` landet die Anfrage im Cookie `ft_oauth` (HttpOnly, SameSite=Lax, 10 Minuten), und der Browser geht durch den bestehenden OIDC-Login. Der Callback springt danach immer nach `/oauth/authorize` mit der neu kodierten Query zurück. Ein fremdes Ziel ist nicht möglich, und `parseAuthRequest` prüft die Anfrage erneut. Die Consent-Seite (deutsch, Papier-Look, `noindex`, `no-store`, `frame-ancestors 'none'`) zeigt den Namen des Clients, den Host der Redirect-URI und „Lesen und Schreiben: Trainings, Pläne, Vorlagen, Gewicht". Der POST braucht den Bindungs-Cookie der Bibliothek und ein CSRF-Feld, das aus dem Session-Token und dem Handle abgeleitet ist. Bei „Erlauben" ruft die Seite `completeAuthorization` mit `props: { userId }` auf.
- **Registrierung offen, aber begrenzt (#132):** `POST /oauth/register` braucht kein Initial Access Token, sonst funktionieren die Connect-Karten von Claude und Grok nicht. Bedrohung: Fremde legen massenhaft Clients an und füllen `OAUTH_KV`. Eine Registrierung allein gibt keinen Zugriff, erst die Consent-Seite mit Login erteilt eine Freigabe. Gegenmittel: das Rate-Limit-Binding `OAUTH_REGISTER_LIMIT` erlaubt 10 Registrierungen pro Minute und Client-IP (`CF-Connecting-IP`), darüber `429` mit `temporarily_unavailable` und `Retry-After: 60`, bevor etwas in KV landet. Ungenutzte Clients verfallen nach der Registrierungs-TTL der Bibliothek (90 Tage, bei Nutzung verlängert). Das Limit ist pro Cloudflare-Standort und nicht exakt; gegen verteilte Angriffe bleibt eine WAF-Regel die nächste Stufe.
- **Scopes:** keine. Eine Freigabe liest und schreibt, wie ein `ft_`-Token, und die Consent-Seite sagt das.
- **Cloudflare Access bleibt Login-Provider.** Access meldet nur den Menschen an. Die Redirect-URIs fremder Clients gehen an unseren Authorization Server, nicht an Access. Ein Wechsel des OIDC-Providers ist nicht nötig.

## Abgelehnt

- **Eigene JSON-RPC-Schicht:** Protokollversionen, Legacy-Fallback und Transport-Details selbst nachzuziehen lohnt nicht.
- **`McpAgent` mit Durable Objects:** laut Cloudflare deprecated. Die Daten liegen ohnehin in D1, eine MCP-Session braucht kein Tool.
- **`agents` als Wrapper:** siehe oben, viele Abhängigkeiten für dasselbe Verhalten.
- **OAuth auf D1 selbst bauen:** Registrierung, PKCE, Refresh-Rotation und Metadaten sind in der Bibliothek geprüft. Ihre Tokens liegen nur gehasht in KV.

## Folgen

- Neues KV-Binding `OAUTH_KV` (id `1a39bf3605c541be84a17c8fa11cdcdc`) und die Variable `OAUTH_ISSUER` in `wrangler.jsonc`. Lokal und im Test-Pool ist sie `http://localhost:8787`.
- Bundle von `wrangler deploy --dry-run`: vorher 1152,93 KiB (gzip 195,44 KiB), nachher 1888,65 KiB (gzip 349,18 KiB). Den größten Teil bringt das MCP-SDK mit.
- Das Dashboard zeigt die MCP-URL und die OAuth-Freigaben des Nutzers, jede mit „Widerrufen" (`revokeGrant`). Die API-Tokens bleiben, wie sie sind.
- Die SDK-Typen nennen `Buffer` aus Node. `src/mcp/server.ts` deklariert ein leeres `Buffer`-Interface, damit der Worker ohne `@types/node` typprüft.
- Neue Tools brauchen eine Zeile in dieser Liste und einen Test in `test/mcp.spec.ts`.

## Ergänzung: Trainer (ADR-033)

`list_athletes` nennt eingehende Freigaben. `list_plans`, `create_plan` und `delete_plan` akzeptieren `owner`. Für fremde Konten gilt dieselbe Prüfung wie im Dashboard und in REST: Keto-Recht `edit` und nur eigene Trainerpläne. Ohne `owner` bleibt der eigene Datenbestand maßgeblich.

## Ergänzung: Kraft-Session loggen (#284)

`log_strength_session` legt eine beendete Kraft-Session an. Es nutzt denselben Pfad wie `POST /api/sessions`: `logSession` und `prepareSession` liegen in `src/services/sessions.ts`, prüfen `client_request_id` (Replay), die Übungen und jeden Satz je Übungsart (`entryKinds`, `checkEntries`, `loggedSet`) und schreiben erst dann. Ein optionales `plan_id` markiert den Plan als erledigt (`status` done, `session_id` der neuen Session) und ruft danach `afterProgramPlan`, genau wie die App nach einem fertigen Training `PATCH /api/plans/:id` sendet; ein fremder Plan ist `not_found`, und der eindeutige `plan_id` in `program_run_sessions` zählt den Lauf nur einmal. Ohne `plan_id` ist die Session frei stehend. Ein Tool zum Löschen gibt es weiterhin nicht: eine falsche Session wird in der App entfernt. Trainingsdaten bleiben dabei hinter den Freigaben aus ADR-033: `owner` gibt es hier nicht, denn dieses Tool schreibt nur in den eigenen Datenbestand.

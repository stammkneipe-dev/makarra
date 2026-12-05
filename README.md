# Makarra

Trainingslog fürs Studio: eine iPhone-App und ein Cloudflare Worker als Backend. Kostenlos, ohne Abo, ohne Werbung.

- **Website:** <https://makarra.stammkneipe.dev/> ist die öffentliche Landingpage.
- **iOS-App:** liegt in `ios/`. Die öffentliche Beta läuft über TestFlight: <https://testflight.apple.com/join/Rd5jsHt7>. Nach dem Release im App Store wird der Download-Link in `src/dashboard/site.ts` (`DOWNLOAD_URL`) auf die App-Store-URL mit Kampagnenparametern umgestellt (`src/dashboard/app-store.ts`).
- **Worker:** Hono, Zod und D1 auf `makarra.stammkneipe.dev` (`wrangler.jsonc`). Er speichert Nutzer, Trainings, Pläne und Körpergewicht und stellt die JSON-API unter `/api/` bereit.

## Seiten

| Pfad                          | Inhalt                                                                                     |
| ----------------------------- | ------------------------------------------------------------------------------------------ |
| `/`                           | Landingpage, öffentlich und cachebar. Eingeloggte sehen zusätzlich „Zum Dashboard“.        |
| `/impressum`                  | Impressum                                                                                  |
| `/datenschutz`, `/support`    | 301 auf <https://privacy.stammkneipe.dev/makarra/> und `…/makarra/support/`                |
| `/robots.txt`, `/sitemap.xml` | Crawler-Regeln und Sitemap                                                                 |
| `/login`                      | Anmeldung per OIDC über das stammkneipe-Konto (Ory, ADR-015), `noindex`                    |
| `/dashboard`                  | API-Tokens für Coach oder KI-Agent anlegen. Session nötig, `noindex`, `no-store`           |
| `/api/health`                 | Einziger öffentlicher API-Endpunkt. Alles andere unter `/api/` braucht einen Bearer-Token. |
| `/mcp`                        | MCP-Server für KI-Agenten, siehe unten                                                     |
| `/oauth/*`, `/.well-known/*`  | OAuth für MCP-Clients: Anmeldung, Freigabe, Token, Registrierung, Metadaten                |

Favicon, OG-Bild und Screenshots liegen in `public/` und laufen über Workers Static Assets, ohne den Worker.

## MCP

Agenten wie Claude, ChatGPT oder Grok Bot binden Makarra als Remote-MCP-Server an: `https://makarra.stammkneipe.dev/mcp` (Streamable HTTP). Zwei Wege zur Anmeldung:

- **OAuth:** Der Client registriert sich selbst, der Nutzer meldet sich an und bestätigt die Freigabe. Freigaben stehen im Dashboard und lassen sich dort widerrufen.
- **API-Token:** Header `Authorization: Bearer stk_v1_…` mit einem Token aus dem Dashboard (ältere `ft_…`-Tokens gelten weiter).

Die Tools lesen Trainings, Statistiken, Pläne, Vorlagen und Trainingspläne und legen Pläne, Vorlagen, Trainingspläne und Gewichtseinträge an; sie starten auch einen Trainingsplan. Löschen dürfen sie nur Pläne. Die Liste steht in [ADR-008](docs/decisions/ADR-008-mcp-server.md).

```bash
npx -y @modelcontextprotocol/inspector --cli https://makarra.stammkneipe.dev/mcp \
  --method tools/list --header "Authorization: Bearer $MAKARRA_TOKEN"
```

## Entwicklung

```bash
mise run install
mise run dev
mise run check
```

Der Vertrag für die Umsetzung steht in [PLAN.md](PLAN.md), die Auth-Entscheidung in [docs/decisions/ADR-002-oidc-multi-user.md](docs/decisions/ADR-002-oidc-multi-user.md). Regeln für Agenten stehen in [AGENTS.md](AGENTS.md). Das Gate ist `mise run check`.

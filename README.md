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

## Cursor-Plugin

Dieses Repository ist ein einzelnes Cursor-Plugin und liegt deshalb im Repository-Root. Es gibt kein `.cursor-plugin/marketplace.json`: den braucht nur ein Marketplace mit mehreren Plugins ([plugin-template](https://github.com/cursor/plugin-template)). Worker, iOS und Android bleiben, wo sie sind. Sie sind keine weiteren Plugins.

Das Plugin startet keinen lokalen Prozess. `mcp.json` zeigt auf den bestehenden Remote-Server.

|                     |                                                                                 |
| ------------------- | ------------------------------------------------------------------------------- |
| Endpunkt            | `https://makarra.stammkneipe.dev/mcp`                                           |
| Transport           | Streamable HTTP                                                                 |
| Anmeldung           | OAuth, dynamische Client-Registrierung, PKCE S256. Cursor öffnet die Anmeldung. |
| Variablen           | keine. `mcp.json` enthält kein Token und kein Client-Secret.                    |
| Datenschutz         | <https://privacy.stammkneipe.dev/makarra/> (`/datenschutz` leitet dorthin)      |
| Nutzungsbedingungen | <https://privacy.stammkneipe.dev/nutzungsbedingungen/>                          |
| Impressum           | <https://makarra.stammkneipe.dev/impressum>                                     |

Ein API-Token aus dem Dashboard bleibt der Weg für Clients, die nur einen Bearer-Header können. Dieses Plugin benutzt ihn nicht.

Komponenten: `.cursor-plugin/plugin.json` (Manifest), `mcp.json` (Server) und drei Skills unter `skills/` (Wochenauswertung, Loggen, Pläne). Der Text steht in `scripts/plugin-prompts.ts` und wird für Cursor, Claude und ChatGPT gleich gehalten. Das Logo ist `brand/makarra-icon-1024.png`.

### Einrichten und prüfen

1. Plugin aus diesem Repository installieren. Nach der Freigabe im Marketplace reicht ein Klick. Vorher geht der Checkout als lokales Plugin.
2. Beim Verbinden bei Makarra anmelden und die Freigabe erlauben. Sie liest und schreibt Trainings, Pläne, Vorlagen und Gewicht. Widerruf steht im Dashboard unter verbundene Apps.
3. Den Agenten bitten: „Lies mit den Makarra-Werkzeugen meine Trainingsstatistik dieser Woche. Ändere keine Daten.“ Eine Verbindung gilt erst, wenn ein Makarra-Werkzeug aufgerufen wurde.

Ohne Anmeldung antwortet `POST /mcp` mit `401` und `WWW-Authenticate`. Die Metadaten liegen unter `/.well-known/oauth-protected-resource/mcp`, der Authorization Server unter `/.well-known/oauth-authorization-server` (Registrierung `POST /oauth/register`).

## Entwicklung

```bash
mise run install
mise run dev
mise run check
```

Der Vertrag für die Umsetzung steht in [PLAN.md](PLAN.md), die Auth-Entscheidung in [docs/decisions/ADR-002-oidc-multi-user.md](docs/decisions/ADR-002-oidc-multi-user.md). Regeln für Agenten stehen in [AGENTS.md](AGENTS.md). Das Gate ist `mise run check`.

## Lizenz

Das Repository folgt [REUSE](https://reuse.software). Welche Lizenz für welche Datei gilt, steht in [REUSE.toml](REUSE.toml), die Texte liegen in [LICENSES/](LICENSES).

- Code, Doku und Daten: [MIT](LICENSE).
- Logo, App-Icons und Website-Bilder: [CC BY 4.0](LICENSES/CC-BY-4.0.txt), Namensnennung „Henry Sachs, Makarra“. Das Logo in mehreren Größen liegt in [brand/](brand).
- Übungskatalog aus [free-exercise-db](https://github.com/yuhonas/free-exercise-db): Unlicense.
- Gradle-Wrapper: Apache-2.0. Die eingebundenen Lint-Regeln behalten ihre MIT-Lizenz und ihr Copyright.

Die Lizenzen erlauben die Nutzung von Code und Bildern, aber nicht von „Makarra“ als Name oder Marke. Wer den Code für ein eigenes Projekt nutzt, gibt ihm einen anderen Namen und ein eigenes Logo.

`mise x pipx:reuse@6.3.0 -- reuse lint` prüft die Angaben.

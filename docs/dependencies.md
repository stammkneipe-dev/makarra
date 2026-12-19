# Abhängigkeiten

Neue Pakete nur mit ADR. Versionen sind exakt gepinnt.

| Paket                              | Rolle                                                                                                                    | ADR     |
| ---------------------------------- | ------------------------------------------------------------------------------------------------------------------------ | ------- |
| hono                               | HTTP-Router für den Worker. Phase 1 setzt ihn ein.                                                                       | ADR-001 |
| zod                                | Validierung an der JSON-, Formular- und D1-Grenze. Mindestens 4.5.                                                       | ADR-001 |
| openai                             | `runTools` für native Werkzeugaufrufe am konfigurierten Gateway.                                                         | ADR-040 |
| openid-client                      | OIDC-Autorisierungscode-Flow mit PKCE gegen die Login-Provider. Phase 3 setzt ihn ein. Gleiche Version wie im Voltonaut. | ADR-002 |
| wrangler                           | Lokale D1, Typen, Deploy.                                                                                                | ADR-001 |
| typescript                         | Typecheck. 6.0.3 wie im Voltonaut. dependency-cruiser 18.8 liest TypeScript 7.0 nicht.                                   | ADR-001 |
| vitest                             | Tests. 4.1, weil das Workers-Plugin diese Major verlangt.                                                                | ADR-001 |
| @cloudflare/vitest-plugin          | Tests im Workers-Runtime mit D1.                                                                                         | ADR-001 |
| oxlint                             | Linter.                                                                                                                  | ADR-001 |
| @oxlint/plugins                    | Lädt das vendored anti-slop-Plugin. Dieselbe Version wie oxlint.                                                         | ADR-001 |
| oxlint-tsgolint                    | Typbewusstes Oxlint.                                                                                                     | ADR-001 |
| oxfmt                              | Formatter.                                                                                                               | ADR-001 |
| dependency-cruiser                 | Modulgrenzen.                                                                                                            | ADR-001 |
| @modelcontextprotocol/server       | MCP-Server unter `/mcp`, zustandslos über `createMcpHandler`. 2.4.0, braucht zod ab 4.2.                                 | ADR-008 |
| @cloudflare/workers-oauth-provider | OAuth-Authorization-Server und Protected Resource für MCP-Clients, Tokens gehasht in KV (`OAUTH_KV`). 1.4.0.             | ADR-008 |
| @types/node                        | Typen für Guard und Vitest-Konfiguration.                                                                                | ADR-001 |

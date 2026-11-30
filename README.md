# Fitness-Tracker

Grundgerüst für ein Multi-User-Trainingslog. Die App ist noch nicht gebaut.

Der Vertrag für die Umsetzung steht in [PLAN.md](PLAN.md), die Auth-Entscheidung in [docs/decisions/ADR-002-oidc-multi-user.md](docs/decisions/ADR-002-oidc-multi-user.md). Regeln für Agenten stehen in [AGENTS.md](AGENTS.md). Das Gate ist `mise run check`.

`src/index.ts` antwortet auf jeden Pfad mit `501`. OIDC-Login, Sessions, API-Tokens, das Dashboard und der Seed-Import fehlen.

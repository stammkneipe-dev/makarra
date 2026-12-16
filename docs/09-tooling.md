# Tooling

Ein Befehl prüft das Repo, lokal und in CI: `mise run check`. Die Entscheidung steht in [ADR-001](decisions/ADR-001-leitplanken.md). Vorlage ist [voltonaut](https://github.com/henrysachs/voltonaut), angepasst auf einen einzelnen Worker.

## Werkzeuge

| Zweck               | Werkzeug                                                | Festlegung                                                                                                                                          |
| ------------------- | ------------------------------------------------------- | --------------------------------------------------------------------------------------------------------------------------------------------------- |
| Versionen und Tasks | mise                                                    | Node `24.22.3`, pnpm `10.33.0`                                                                                                                      |
| Pakete              | pnpm                                                    | ein Paket, kein Workspace. `save-exact`, `engine-strict`, `strict-peer-dependencies`. Install-Skripte nur für `esbuild` und `workerd`               |
| Lint                | Oxlint `1.78.0` und `@oxlint/plugins` `1.78.0`          | Warnungen sind Fehler. Vendored anti-slop, Effect-Regeln nicht aktiv                                                                                |
| Typbewusstes Lint   | oxlint-tsgolint `7.0.2007`                              | läuft im selben `oxlint --type-aware`                                                                                                               |
| Format              | Oxfmt `0.79.0`                                          | `printWidth` 100                                                                                                                                    |
| Typen               | TypeScript `6.0.3`                                      | `tsconfig.json` ist der Worker. `tsconfig.scripts.json` ist der Guard. Getrennt, weil Worker-Typen und `@types/node` dieselben Globals deklarieren. |
| Grenzen             | dependency-cruiser `18.8.0`                             | `.dependency-cruiser.cjs`                                                                                                                           |
| Tests               | Vitest `4.1.12` und `@cloudflare/vitest-plugin` `1.9.2` | Phase 1 hängt den Pool an D1. Bis dahin `vitest run --passWithNoTests`                                                                              |
| CI                  | GitHub Actions                                          | `.github/workflows/check.yml` führt nur `mise run check` aus                                                                                        |

## anti-slop

Die Regeln liegen unter `tools/oxlint/anti-slop/` und stammen aus [dmmulroy/anti-slop](https://github.com/dmmulroy/anti-slop), Commit `13909c9e07590f5a85d93c62712259fe14a883f7`. Herkunft und Abweichungen stehen in `tools/oxlint/anti-slop/UPSTREAM.md`. Alle generischen Regeln sind `error`. Effect-Regeln sind im Baum, aber nicht registriert.

Rohdaten (JSON, Formular, D1-Zeile) an einer Grenze mit Zod parsen. Danach konkrete Typen. `// SAFETY:` nur dort, wo ein `as` sich nicht durch eine Prüfung ersetzen lässt.

`worker-configuration.d.ts` ist generiert. Oxlint und der Guard ignorieren die Datei. Nicht von Hand ändern. Nach einer Bindungsänderung `pnpm exec wrangler types` neu laufen lassen.

## Guard

`scripts/guard.mjs` bricht ab bei `@ts-ignore`, `@ts-nocheck`, `eslint-disable`, `as any`, `as unknown as`, einer Non-null-Assertion, einem `oxlint-disable` ohne `-- Begründung` und bei Git-Konfliktmarkern in versionierten Textdateien (ADR-024). Er prüft, dass `tsconfig.base.json` nicht aufweicht, dass Oxlint die anti-slop-Regeln enthält, dass dependency-cruiser die neun Grenzregeln enthält, und dass jede Abhängigkeit in `docs/dependencies.md` steht.

In CI setzt das Workflow `GUARD_DIFF_BASE`. Eine geschützte Datei im Diff braucht einen ADR im selben Diff.

## Locale

`test/locale-required.spec.ts` verbietet `locale: Locale =` und ein Sprachliteral (`"en"`, `"de"`, `"es"`, `"pt"`, `"uk"`, `"ar"`) als Argument. Die Sprache kommt von `c.get("locale")` hinter `requireUser`, von `ToolContext.locale` in einem Tool, oder von `requestLocale()` an einer Kante ohne Nutzer-Middleware (Export-Seite, MCP-Handler, Cron). `test/entry-display-names.spec.ts` lässt `requestLocale()` in den Routen nur in `requireUser` und auf der Export-Seite zu.

## Modulgrenzen

| Regel                   | Inhalt                                                                         |
| ----------------------- | ------------------------------------------------------------------------------ |
| `domain-pure`           | `src/domain` importiert kein Hono, kein `src/db`, keine Routen, kein Dashboard |
| `db-not-http`           | `src/db` importiert kein Hono, keine Routen, kein Dashboard                    |
| `dashboard-not-storage` | `src/dashboard` importiert kein D1-Modul und kein Hono                         |
| `mcp-not-routes`        | `src/mcp` importiert nicht `src/routes` (ADR-025)                              |
| `services-not-http`     | `src/services` importiert kein Hono und keine Routen (ADR-025)                 |
| `no-circular`           | keine Zyklen                                                                   |
| `no-orphans`            | jedes Modul außer `src/index.ts` wird importiert                               |
| `not-to-dev-dep`        | `src/` importiert keine devDependency                                          |
| `not-to-unresolvable`   | jeder Import löst auf                                                          |

Der einzige erlaubte `import/no-default-export: off` gilt für `src/index.ts`, `vitest.config.ts` und `oxlint.config.ts`.

# ADR-001 Leitplanken vom Voltonaut übernehmen

## Kontext

Henry will im Fitness-Tracker dieselben Agentenregeln wie in [voltonaut](https://github.com/henrysachs/voltonaut). Voltonaut ist ein pnpm-Workspace mit three.js, Bluetooth, Engine und NestJS. Dieses Repo ist ein Cloudflare Worker mit D1.

## Entscheidung

`mise run check` ist das einzige Gate. Oxlint 1.78.0, das vendored anti-slop-Plugin, Oxfmt, die strenge `tsconfig.base.json`, dependency-cruiser und `scripts/guard.mjs` kommen mit. CI führt denselben Befehl aus.

Angepasst, weil hier kein Spiel und kein Monorepo liegt:

- Ein Paket, kein `pnpm-workspace.yaml`. Der Guard liest nur die Root-`package.json`.
- Grenzregeln heißen `domain-pure`, `db-not-http` und `dashboard-not-storage`. Die Voltonaut-Regeln `no-cross-app`, `engine-pure`, `ble-isolated`, `three-only-in-render` und `server-no-browser` gibt es nicht.
- `src/index.ts` darf ein Default-Export sein. Die Workers-Runtime verlangt das. Dieselbe Oxlint-Ausnahme gilt für die beiden Konfigurationsdateien, die Vitest und Oxlint als Default exportieren.
- Vitest bleibt auf 4.1.12. `@cloudflare/vitest-plugin` 1.9.2 verlangt das. Voltonaut pinnt Vitest 5.
- TypeScript ist 6.0.3, wie im Voltonaut. anti-slop testet upstream gegen 7.0.2. dependency-cruiser 18.8 kann die TypeScript-7.0-API nicht lesen, und 7.1 ist nicht veröffentlicht. Die anti-slop-Regeln sind AST-Regeln und hängen nicht an 7.0.2.
- Wrangler ist 4.168.0, die Version, mit der die Worker-Typen erzeugt wurden.
- Kein Playwright, kein Stryker, kein Asset-Task. Der Check endet bei Format, Lint, Typen, Grenzen, Guard und Vitest.
- `worker-configuration.d.ts` ist generiert und enthält ein `eslint-disable`. Guard und Oxlint überspringen die Datei.
- Die D1-Zeile ist die Rohdatengrenze, an der Stelle, die im Voltonaut der BLE-Parser ist. `as any` bleibt verboten. Ein `as` in `src/db/rows.ts` wäre nur mit Kommentar erlaubt. Besser ist Zod.
- `PLAN.md` bleibt Englisch. Es ist der Umsetzungsvertrag. Agentenregeln, Tooling und ADR sind Deutsch, wie im Voltonaut. Die README der fertigen App wird Deutsch.
- `decisions.tsv` bleibt versioniert. Voltonaut ignoriert die Datei. Hier ist sie das Protokoll der Planungsrunde.

Hono 4.13.22 und Zod 4.6.7 sind die genehmigten Laufzeitbibliotheken. Sie sind schon installiert, auch solange der Stub sie nicht importiert.

## Folgen

Wer eine Regel auf `warn` oder `off` setzt, außer der einen dokumentierten Default-Export-Zeile, lässt den Guard rot werden. Neue Pakete ohne Zeile in `docs/dependencies.md` ebenfalls.

# ADR-025 MCP importiert keine Routen

## Kontext

ADR-008 legt fest: `src/mcp` ist eine dünne Schicht über `src/db`, `src/domain` und `src/services` und importiert nichts aus `src/routes`. Was REST und MCP teilen, liegt in `src/services`, ohne Hono.

Bis `27222b1` (PR #181) haben die Tools die Routen selbst importiert. In `src/mcp/plan-tools.ts` stand `import { preparePlan } from "../routes/plans"`, und dieselbe Form in den anderen Tool-Dateien. #181 hat die Funktionen nach `src/services` verschoben. dependency-cruiser hat die Grenze nicht geprüft, also wäre der nächste Import aus `src/routes` grün durch `mise run check` gelaufen. Issue #200.

## Entscheidung

Zwei Regeln, beide mit `severity: "error"`:

- `mcp-not-routes`: `src/mcp` importiert nicht `src/routes`. Die gemeinsame Funktion gehört nach `src/services`.
- `services-not-http`: `src/services` importiert weder `src/routes` noch `hono`. HTTP bleibt in `src/routes`.

`mise run depcruise` druckt die Regel mit `--output-type err-long`, damit die Meldung sagt, wohin der Import gehört.

## Abgelehnt

- `src/mcp` von `src/db` abschneiden. ADR-008 lässt die dünne Schicht über `src/db` zu.
- Nur einen Regex im Test. Die anderen Modulgrenzen stehen in dependency-cruiser; diese auch.

## Folgen

Ein Tool, das eine Route importiert, oder ein Service, der Hono oder eine Route importiert, macht `mise run check` rot. Die Meldung nennt `src/services` bzw. `src/routes` als den Ort, der den Import haben darf.

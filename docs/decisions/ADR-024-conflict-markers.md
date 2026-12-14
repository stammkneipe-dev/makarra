# ADR-024 Keine Git-Konfliktmarker

## Kontext

PR #116 landete als `3408e22` mit unaufgelösten Konfliktmarkern in `vitest.config.ts` und `test/env.d.ts`. PR #117 (`fix: conflict markers in test config`) hat sie entfernt. Der Check hat sie nicht gesehen: Oxlint und die Tests liefen gegen eine Datei, die syntaktisch schon vorher brach, aber niemand hat die Marker selbst verboten. Ein Force-Push hat sie auf `main` gebracht.

## Entscheidung

`scripts/guard.mjs` liest jede versionierte Textdatei und bricht ab, wenn eine Zeile ein Standard-Konfliktmarker von Git ist:

- Anfang: sieben `<`, dann ein Leerzeichen (`<<<<<<< HEAD`)
- Ende: sieben `>`, dann ein Leerzeichen
- Basis im diff3-Stil: sieben `|`, dann ein Leerzeichen
- Trenner: eine Zeile, die nur aus sieben `=` besteht, und nur dann, wenn dieselbe Datei einen Anfangsmarker hat

Eine Markdown-Überschrift aus `=======` bleibt erlaubt. Die Meldung sagt, was zu tun ist: die Markerzeilen löschen und eine Seite behalten.

## Abgelehnt

- Jede Zeile aus sieben `=` verbieten. Setext-Überschriften in Markdown sind genau das.
- Nur `vitest.config.ts` prüfen. Die Marker standen auch in `test/env.d.ts` und können in jeder Textdatei landen.

## Folgen

CI führt denselben Guard aus wie lokal (`mise run check`). Ein Commit mit Markern wird rot, bevor er `main` erreicht.

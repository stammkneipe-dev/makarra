# ADR-031: Ein Prompt für alle Plugins

Status: angenommen, 2026-12-14

## Kontext

Makarra hat drei Plugins für denselben MCP-Server: Cursor (Repository-Root), Claude Code (`claude-plugin/`) und ChatGPT (`plugins/chatgpt/`). Ihre Skills beschrieben dasselbe Produkt dreimal unterschiedlich: lange deutsche Schema-Listen, kurze deutsche Absätze und eine englische Übersicht. Wenn sich ein MCP-Tool ändert, liefen die Texte auseinander, und keine Prüfung bemerkte es.

## Entscheidung

- `scripts/plugin-prompts.ts` ist die einzige Quelle für die Skill-Texte aller drei Plugins. Jedes Plugin behält die Skill-Namen, die es schon veröffentlicht hat.
- Die Skills sind englisch. Die Beispiel-Prompts von ChatGPT bleiben deutsch, weil Nutzer sie so eintippen.
- Der Guard ruft `pluginPromptFindings` auf und schlägt fehl, wenn eine committete `SKILL.md` von der Quelle abweicht. Ein Test in `scripts/guard/tests.ts` prüft dasselbe.
- Die Skills nennen nur Regeln, die ein Agent leicht falsch macht: vor dem Schreiben bestätigen, ein Gewichtseintrag pro Tag, `client_request_id` für sichere Wiederholungen, `401` heißt neu verbinden. Wertebereiche bleiben in den Zod-Schemas der MCP-Tools, damit es dafür nur einen Besitzer gibt.

## Abgelehnt

- Drei getrennte Texte pflegen: Sie laufen auseinander, sobald sich ein Tool ändert.
- Die Skills aus den Tool-Schemas generieren: Die Schemas sagen nicht, wann welcher Skill passt und welche Regeln ein Agent falsch macht.

## Folgen

- `scripts/guard/main.ts` und `scripts/guard/tests.ts` bekommen eine neue Prüfung. Es wird keine Regel gelockert.
- Wer einen Skill ändert, ändert `scripts/plugin-prompts.ts` und schreibt die `SKILL.md`-Dateien neu. Sonst ist `mise run check` rot.
- Ein neues MCP-Tool wie `log_strength_session` (#284) ändert die Quelle einmal für alle drei Plugins.

# ADR-019 Übungskatalog in weiteren Sprachen

## Kontext

Issue #52: Die App gibt es auf Deutsch, Englisch und Spanisch. Der Katalog hat Englisch (`name`, `instructions` aus free-exercise-db) und Deutsch (`name_de`, `instructions_de`, Migrationen 0004, 0005, 0008). Die API liefert beides nebeneinander, auch als `exercise_name` und `exercise_name_de` in Sessions, Plänen, Vorlagen, Programmen und Statistik. Die App nimmt `nameDE ?? name`. Spanisch fehlt. Installierte Apps lesen die `_de`-Felder weiter (AGENTS.md, Regel 6).

## Entscheidung

- **Tabelle `exercise_translations (exercise_id, locale, name, instructions)`** (Migration 0021), Primärschlüssel `(exercise_id, locale)`. Englisch bleibt in `exercises.name`, Deutsch in `name_de`. Jede weitere Sprache ist eine Zeile je Übung. `instructions` ist ein JSON-Array mit einem Schritt je englischem Schritt, oder `[]`, solange nur der Name übersetzt ist. Migration 0034 erweitert den CHECK auf `es`, `pt`, `uk` und `ar`; 0035 bis 0037 füllen die Namen aus `data/exercises.pt.json`, `.ar.json` und `.uk.json`.
- **Sprache der Anfrage**: `?locale=` gewinnt, sonst die erste passende Sprache aus `Accept-Language`, sonst Englisch. Unterstützt sind `en`, `de`, `es`, `pt`, `uk`, `ar`; Regionen zählen nicht (`es-MX` ist `es`, `pt-BR` ist `pt`, `uk-UA` ist `uk`, `ar-SA` ist `ar`). Eine Sprache ohne Zeilen in `exercise_translations` fällt auf den englischen Namen zurück. Reine Funktion in `src/domain/locale.ts`.
- **Neue Felder** auf `Exercise`: `display_name` und `display_instructions` in der Sprache der Anfrage. Fehlt die Übersetzung, fällt `display_name` auf Englisch zurück; eigene Übungen zeigen immer ihren eigenen Namen. Alle alten Felder bleiben unverändert. Die Einträge in Sessions, Plänen, Vorlagen und Programmen behalten `exercise_name` und `exercise_name_de`; ein `exercise_display_name` dort folgt in einem eigenen Schritt.
- **Daten**: `data/exercises.<locale>.json` hat die Form von `data/exercises.de.json` (`id`, `name_<locale>`, `instructions_<locale>`). `scripts/seed-exercise-translations.mjs <ziel> [es|pt|uk|ar]` erzeugt daraus eine Migration mit `INSERT … ON CONFLICT DO UPDATE`; leere Namen überspringt es. Spanisch wird über Arbeitsdateien übersetzt (`scripts/i18n-export-exercises.mjs`, `scripts/i18n-import-exercises.mjs`). Für `pt`, `uk` und `ar` sind bis jetzt nur die Namen übersetzt (`instructions` bleibt `[]`, die Schritte fallen auf Englisch zurück); die Schritte folgen in eigenen Datenlieferungen.
- **Programme** (Migration 0023): Titel und Beschreibung eingebauter Programme stehen deutsch in `programs` und `program_workouts`, weitere Sprachen (`en`, `es`) in `program_translations` und `program_workout_translations`. `GET /api/programs` und `GET /api/programs/{id}` liefern zusätzlich `display_title`, `display_description` und je Workout `display_title`; ohne Übersetzung und bei eigenen Programmen der gespeicherte Text.
- **iOS** schickt `Accept-Language` mit der App-Sprache und zeigt `displayName` vor `nameDE ?? name`. Die Übungsdetails zeigen Schritte nur in der ausgewählten App-Sprache und Englisch; andere Katalogsprachen erscheinen dort nie (auch Android zeigt nur diese beiden).

## Abgelehnt

- **Spalten `name_es` und `instructions_es`**: jede Sprache wäre eine Migration an `exercises` und neue Felder in jeder Antwort. `exercises` neu zu bauen ist teuer (0007, `exercise_settings` hängt daran).
- **`_de` in die neue Tabelle verschieben**: installierte Apps lesen `name_de`. Doppelt gehalten wird nichts; Deutsch hat weiter genau einen Besitzer.
- **Übersetzung nur in der App**: Coach-Bot (MCP) und Dashboard sehen den Katalog ebenfalls.

## Folgen

- Ein `Exercise` hat zwei Felder mehr. Alte Apps ignorieren unbekannte Felder.
- Antworten hängen von der Sprache ab; der Worker setzt `Vary: Accept-Language` auf die Übungsrouten.
- Die erste spanische Seed-Migration kommt, sobald `data/exercises.es.json` gefüllt ist. Bis dahin ist die Tabelle leer und alle sehen Englisch, wenn sie Spanisch wollen.

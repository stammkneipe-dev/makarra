# Lokalisierung (Issue #52)

Die App spricht Deutsch (Quellsprache), Englisch, Spanisch, Portugiesisch (`pt`, brasilianische Formulierung), Ukrainisch (`uk`) und Arabisch (`ar`, Hocharabisch/Modern Standard Arabic, rechtsläufig). Sie folgt der Gerätesprache. Das API-Format (`YYYY-MM-DD`, Zahlen in JSON) bleibt gleich.

## Dateien

| Datei                                          | Inhalt                                                       |
| ---------------------------------------------- | ------------------------------------------------------------ |
| `ios/Shared/Localizable.xcstrings`             | Alle UI-Texte von App, Widgets, Live Activity und Watch      |
| `ios/Makarra/Resources/AppShortcuts.xcstrings` | Siri- und Kurzbefehl-Phrasen                                 |
| `ios/Makarra/Support/InfoPlist.xcstrings`      | Berechtigungstexte (Health, Kamera, Fotos) der App           |
| `ios/MakarraWatch/Support/InfoPlist.xcstrings` | Berechtigungstexte der Watch                                 |
| `ios/i18n-pending.json`                        | Schlüssel, denen noch `en`, `es`, `pt`, `uk` oder `ar` fehlt |

## Regeln im Code

- SwiftUI-Literale (`Text("…")`, `Button("…")`) landen von selbst im Katalog.
- Ein `String`, den die App selbst baut, geht über `String(localized: "…")`. Kein Zusammensetzen mit `+`; der ganze Satz mit Interpolation ist ein Schlüssel.
- Mengen stehen als Plural im Katalog (`"%lld Sätze"` mit `one` und `other`), nicht als `count == 1 ? … : …`.
- Daten und Zahlen formatieren mit `Locale.current`. `CalendarDate.name()` nimmt die Wörter von Foundation.
- Die Notiz „Routine“, die der Server in Routinenpläne schreibt, zeigt `Plan.displayNotes` übersetzt an.

## Ablauf

1. Nach einer Änderung an Texten: `ios/scripts/check.sh` baut und ruft `ios/scripts/strings-sync.sh --check` auf. Schlägt der Check fehl, `ios/scripts/strings-sync.sh` ausführen und die Kataloge committen.
2. `node scripts/i18n-export.mjs <dir>` schreibt jeden Schlüssel ohne `en`, `es`, `pt`, `uk` oder `ar` in Arbeitsdateien `ios-<n>.json` (höchstens 150 Einträge) und aktualisiert `ios/i18n-pending.json`.
3. Übersetzer füllen `en`, `es`, `pt`, `uk` und `ar` in den Arbeitsdateien. Arabische Pluralformen haben sechs Kategorien (`zero`, `one`, `two`, `few`, `many`, `other`); die anderen Sprachen `one` und `other`, Ukrainisch `one`, `few`, `many`, `other`.
4. `node scripts/i18n-import.mjs <dir>` prüft Platzhalter und Form, schreibt die Übersetzungen mit `state: translated` in die Kataloge und kürzt `ios/i18n-pending.json`.

`LocalizationTests` in `MakarraTests` scheitert, sobald ein Schlüssel ohne `en`, `es`, `pt`, `uk` oder `ar` nicht in `ios/i18n-pending.json` steht, und auch, wenn dort ein schon übersetzter Schlüssel steht. Die Liste wird also nur kürzer. Ist sie leer, muss jeder neue Text übersetzt sein, bevor der Check grün ist.

Die Tests laufen auf Deutsch (`language: de` im Schema), weil sie die deutschen Quelltexte prüfen.

## Übungskatalog

Namen und Schritte in weiteren Sprachen liegen in `exercise_translations` (ADR-019). Der Worker liefert `display_name` und `display_instructions` nach `?locale=` oder `Accept-Language`; die App schickt `Accept-Language` und zeigt `displayName`. Die Übungsdetails zeigen Schritte nur in der ausgewählten App-Sprache und Englisch (`ExerciseHowTo.languages`), nie alle anderen Katalogsprachen.

1. `node scripts/i18n-export-exercises.mjs <dir>` schreibt Übungen ohne spanischen Namen in `ex-<n>.json` (höchstens 100 Einträge).
2. Übersetzer füllen `es_name` und jeden Schritt in `es_instructions`.
3. `node scripts/i18n-import-exercises.mjs <dir>` schreibt sie in `data/exercises.es.json`.
4. `node scripts/seed-exercise-translations.mjs migrations/NNNN_catalog_es.sql` erzeugt die Seed-Migration. Das Skript spielt vorher alle Migrationen in einer SQLite im Speicher ab und prüft die Fremdschlüssel.
5. Dieselbe Seed-Migration für die weiteren Katalogsprachen: `node scripts/seed-exercise-translations.mjs migrations/NNNN_catalog_pt.sql pt` (ebenso `uk`, `ar`) liest `data/exercises.<locale>.json`. Namen ohne vollständige Schritte bekommen `instructions = []` und fallen auf die englischen Schritte zurück.

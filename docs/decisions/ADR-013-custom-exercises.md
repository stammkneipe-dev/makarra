# ADR-013 Eigene Übungen

## Kontext

Der Katalog hat 746 Übungen. Nutzer vermissen trotzdem Studiogeräte und Varianten. Die API kann eigene Übungen seit der ersten Version (`exercises.user_id`), es fehlen aber UI, Archiv, Duplikatschutz und eine Muskel-Zuordnung, die ADR-011 zählen kann. Eine benutzte Übung lässt sich heute gar nicht entfernen, weil `DELETE` sie mit 409 ablehnt. Issue #76.

## Entscheidung

- Eigene Übungen bleiben Zeilen in `exercises` mit `user_id`. Jede Abfrage filtert `user_id IS NULL OR user_id = ?`, fremde IDs sind 404, in REST und MCP.
- Kraftübungen brauchen genau einen Primärmuskel aus `MUSCLES` (ADR-011), dazu höchstens 3 sekundäre. `muscle_group` leitet der Server ab, wer nur `muscle_group` sendet, bekommt `muscles` über `fallbackMuscle`. Beim Schreiben ist `muscle_group` einer der 7 Katalogwerte, ein anderer Wert ist 400. Beim Lesen bleibt es `string`.
- Eine vom Client gewählte `id` beim Anlegen bleibt erlaubt, für idempotente Wiederholungen von App und Agenten.
- Neue Spalten: `equipment` (8 feste Werte, optional), `notes` (500 Zeichen) und `archived_at`. Katalogzeilen behalten `NULL`, ein CHECK verhindert, dass sie archiviert werden.
- Archivieren blendet aus Listen und Pickern aus. Die ID bleibt für Sessions, Pläne, Vorlagen und Programme gültig, Statistik und Bestleistung zählen weiter. `DELETE` geht nur, solange die Übung nirgends vorkommt, sonst 409 `in_use`.
- Duplikate: Ein normalisiert gleicher Name wie im Katalog (`name`, `name_de`) oder wie bei einer eigenen Übung ist 409 mit der ID. Übungen anderer Nutzer zählen nicht.
- MCP bekommt `create_exercise`, kein Bearbeiten oder Archivieren. `search_exercises` zeigt eigene zuerst und keine archivierten.
- iOS lädt den Katalog einmal pro Anmeldung in einen Store, den alle Picker teilen.

## Abgelehnt

- Eigene Tabelle `custom_exercises`: Alle Fremdschlüssel zeigen auf `exercises(id)`, Sessions müssten zwei Ziele kennen.
- Weiches Löschen über `DELETE`: Agenten erwarten, dass `DELETE` löscht. Archivieren ist eine eigene, umkehrbare Handlung.
- Muskelgruppe als Freitext: ADR-011 könnte die Sätze nicht zuordnen. In Produktion gab es vor der Migration keine eigenen Übungen, also auch keine Freitext-Zeilen.
- Bild-Upload: braucht Speicher pro Nutzer, Moderation und Löschpfade im öffentlichen Bucket. Nicht in v1.
- Unique-Index auf Namen: SQLite faltet Umlaute und Satzzeichen nicht wie `nameKey`. Zwei gleichzeitige Anfragen können deshalb zwei Zeilen anlegen.

## Folgen

- Eine Migration mit `ADD COLUMN` und einem Backfill von `muscles` für bestehende eigene Kraftübungen (`chest`, `back`, `shoulders`, `core`).
- Der Worker muss vor dem App-Build live sein, weil ein alter Worker die neuen Felder im Body ablehnt.
- OpenAPI, ADR-008, `docs/agent-prompt.md`, `docs/coach-agent.md` und PLAN.md beschreiben das.

## Addendum (2026-12-14, #275): Katalog bekommt `equipment`

Die Entscheidung „Katalogzeilen behalten `NULL`" ist aufgehoben. Grund: Die Hantelscheiben-Anzeige (ADR-029) braucht das Gerät auch für Katalogübungen; nur eigene Übungen zu zeigen wäre für die meisten Kraftübungen nutzlos.

Migration `0029_catalog_equipment.sql` füllt `equipment` der Katalogzeilen (`user_id IS NULL`) aus dem `equipment`-Feld desselben free-exercise-db-Snapshots, aus dem der Katalog geseedet wurde (`stammkneipe-dev/free-exercise-db @ fe40028d`, `dist/exercises.json`). Abbildung auf unsere acht Werte:

| Snapshot | Unser Wert |
| --- | --- |
| `barbell` | `barbell` |
| `dumbbell` | `dumbbell` |
| `cable` | `cable` |
| `machine` | `machine` |
| `body only` | `bodyweight` |
| `kettlebells` | `kettlebell` |
| `bands` | `band` |
| `other` | `other` |
| `e-z curl bar`, `medicine ball`, `exercise ball`, `foam roll`, fehlt | `NULL` |

Unbekannte Werte bleiben `NULL` statt geraten zu werden (eine EZ-Stange ist keine 20-kg-Langhantel). Nur Zeilen mit `equipment IS NULL` werden gesetzt; eigene Übungen bleiben unangetastet. Die Bike-Zeile (`bike`, handgeschrieben) und Katalogzeilen ohne Snapshot-Treffer behalten `NULL`.

Folgen: Katalogübungen zeigen ihr Gerät jetzt in Listen (z. B. „Langhantel"); Sitzungs- und Planeinträge führen `exercise_equipment` (ADR-029) und damit auch für Katalog-Langhanteln. Ein Neu-Seed des Katalogs über `scripts/seed-exercises.mjs` erzeugt wieder `NULL`-Zeilen; der Backfill muss dann erneut laufen (die Abbildung oben ist die Quelle dafür). Archivieren bleibt eigenen Übungen vorbehalten (CHECK unverändert).

## Addendum (2026-12-22, #436): Korrekturen und `equipment_free`

Migration `0051_catalog_equipment_corrections.sql`, erzeugt aus `data/catalog-equipment-corrections.json`, korrigiert 35 globale Katalogzeilen anhand von Quelle, Anleitung und geprüftem Bedarf: neun EZ-Stangen-Übungen werden grob `barbell` (feiner Bedarf `ez_bar` oder `barbell`, plus Bank/Band wo nötig), dreizehn Übungen mit Gymnastikball `other` (Bedarf `exercise_ball`), dreizehn reine Boden-/Körpergewichtsübungen `bodyweight`. Medizinball-, Faszienrollen-, Wand-/Stuhl-/Partner- und Maschinen-Cardio-Zeilen ohne passende feine Id bleiben `NULL` und werden nicht geraten.

`equipment_free` ist ein additives optionales Boolean an `Exercise` und `ExerciseSummary` (und damit an Detail-, Similar-, Session-Proposal- und MCP-Suchergebnissen). Es ist nur `true` bei explizitem `equipment = bodyweight`, `kind = strength` und leerem gemapptem Bedarf; `NULL`/unbekannt, Cardio/Bike, nicht zuordenbare Zeilen und Körpergewichtsübungen mit Gerät (Klimmzugstange, Bank, Dip-Barren) sind `false`. Alte Clients ignorieren das Feld, fehlt es, gilt `false`.

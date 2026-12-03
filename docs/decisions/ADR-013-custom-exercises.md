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

# ADR-006 Vorlagen und Routinen

## Kontext

Ohne Agent kann Henry nur ein leeres freies Training starten. Er will:

- Trainings aus Vorlagen planen, etwa Ganzkörper A, Oberkörper B oder Beine.
- „Letztes Training wiederholen".
- Jedes Training als Vorlage speichern.
- Ein Training als Routine an festen Wochentagen planen, zum Beispiel jeden Montag.

Die Gewichte sollen standardmäßig mit dem letzten Training mitwachsen. Das soll sich pro Routine abschalten lassen. Plant der Agent am selben Tag etwas, sollen beide Pläne entstehen (Henry, 02.12.2026).

## Entscheidung

- **Vorlagen liegen auf dem Server** in `templates`, `template_exercises` und `template_sets`. Sie haben dieselbe Form wie Pläne, aber ohne Datum und Status. Der Agent kann sie lesen und anlegen. Endpunkte: `GET/POST /api/templates`, `GET/PATCH/DELETE /api/templates/{id}` und `POST /api/sessions/{id}/template`, das eine Vorlage aus einem Training macht.
- **Eine Routine ist eine Vorlage mit Wochentagen.** `templates.weekdays` ist ein JSON-Array von 1 bis 7 (ISO, 1 = Montag), leer heißt keine Routine. `templates.weights` ist `progressive` (Standard) oder `fixed`. `templates.paused` schaltet eine Routine aus, ohne sie zu löschen.
- **Ein Cron-Trigger einmal am Tag** legt für jede aktive Routine die Pläne der nächsten 7 Tage an. Jeder Plan hat `client_request_id = "routine:{template_id}:{date}"`. Ein zweiter Lauf am selben Tag erzeugt deshalb nichts doppelt. Wer einen Plan aus einer Routine löscht, bekommt ihn nicht zurück: Der Cron merkt sich erzeugte Tage in `routine_runs (template_id, planned_on)`.
- **Gewichte bei `progressive`:** Der Cron nimmt pro Übung das schwerste Gewicht des letzten Trainings, in dem die Übung vorkam, und die Wiederholungen der Vorlage. Ohne Verlauf bleibt das Gewicht der Vorlage stehen. Ausdauer-Sätze übernehmen Dauer und Stufe aus der Vorlage.
- **Agent und Routine am selben Tag:** Beide Pläne entstehen. Henry startet einen und kann den anderen überspringen oder löschen.
- **„Training planen" in der App** ersetzt „Freies Training". Ein Formular fragt nach Vorlage oder „Letztes Training" oder „Leer", danach nach dem Datum (heute, ein Datum oder jede Woche an bestimmten Tagen). „Ohne Plan starten" bleibt als kleiner Nebenknopf.
- **Startvorlagen:** Wer noch keine Vorlage hat, bekommt beim ersten Öffnen drei Vorschläge aus dem Katalog (Ganzkörper A, Oberkörper B, Beine). Sie werden erst gespeichert, wenn er einen davon wählt.

## Abgelehnt

- **Vorlagen nur auf dem Gerät:** Der Agent sähe sie nicht, und der Cron bräuchte sie auf dem Server ohnehin.
- **Pläne beim Ändern der Routine rückwirkend anpassen:** Bereits erzeugte Pläne gehören dann dem Nutzer. Sie lassen sich einzeln ändern oder löschen.
- **Einen Plan pro Tag erzwingen:** Henry will zwei Trainings am selben Tag erlauben.

## Folgen

- Migration 0009 legt die Tabellen an. `wrangler.jsonc` bekommt `triggers.crons = ["0 3 * * *"]` (03:00 UTC, vor dem Morgen in Berlin).
- OpenAPI, `docs/agent-prompt.md` und `docs/coach-agent.md` beschreiben Vorlagen und Routinen.
- Der Worker bekommt neben `fetch` einen `scheduled`-Handler. Er bleibt im selben Modul, weil die Runtime nur einen Default-Export erlaubt.

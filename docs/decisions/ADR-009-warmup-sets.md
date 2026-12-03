# ADR-009 Aufwärmsätze und Pause pro Übung

## Kontext

Leute im Studio wärmen mit leichteren Sätzen auf, etwa leere Stange, dann 50, 70 und 85 % des Arbeitsgewichts. In Makarra ist bisher jeder Satz gleichwertig. Ein Aufwärmsatz würde Bestleistung, Progression (`repeat` wegen gemischter Gewichte), Routinen-Gewichte und „t bewegt" verfälschen. Installierte Apps dekodieren unbekannte Schlüssel stillschweigend und würden ein neues Flag in `sets` übersehen (AGENTS.md Regel 6). Pausen pro Satz (`rest_seconds`) gibt es schon in Plänen und Vorlagen, die App kann sie aber nicht einstellen. Issue #67.

## Entscheidung

- `sets`, `plan_sets` und `template_sets` bekommen `warmup INTEGER NOT NULL DEFAULT 0` (Migration `0010_warmup_sets.sql`). Nur Kraftsätze dürfen Aufwärmsätze sein. Ein Cardio-Satz mit `warmup` ist `400`, denn die Cardio-Übung ist schon das Aufwärmen (ADR-005).
- Die API liefert Aufwärmsätze getrennt in `warmup_sets`, `sets` enthält nur Arbeitssätze. `set_number` zählt weiter alle Sätze der Übung, Aufwärmsätze zuerst. Alte Apps sehen Aufwärmsätze nicht und können sie nicht als Arbeitssätze weiterverwenden.
- Statistiken lesen nur `e.kind = 'strength' AND s.warmup = 0` (`src/db/work-sets.ts`). Das Wochenziel zählt eine Session nicht, wenn sie Sätze hat und alle Aufwärmsätze sind. Health und Trainingsdauer bleiben unverändert. Progression nummeriert ihre Ausgabe über Arbeitssätze ab 1.
- Aufwärmsätze haben 60 s Pause als Standard. Routinen übernehmen sie unverändert, auch bei `progressive`.
- `PATCH /api/templates/{id}` ohne `warmup_sets` an irgendeiner Übung kommt von einer alten App. Der Worker behält dann die gespeicherten Aufwärmsätze, zugeordnet über `exercise_id` und das wievielte Vorkommen (`src/domain/template-carry.ts`). Neue Apps senden den Schlüssel immer und können mit `[]` leeren. `PATCH /api/sets/{id}` ohne `warmup` behält die Rolle.
- Die Aufwärmrampe ist ein Vorschlag in der App: 20 kg × 10, 50 % × 5, 70 % × 3, 85 % × 1, auf 2,5 kg gerundet. Der Schalter „Aufwärmsätze vorschlagen" ist standardmäßig aus, weil der Katalog kein Equipment kennt.
- Pause pro Übung: Die App stellt `rest_seconds` der Arbeitssätze einer Übung im Plan-Editor und im Live-Training ein. Kein neues Feld, kein Server-Change.

## Abgelehnt

- **Flag in `sets` ohne eigenes Array:** Alte Apps würden Aufwärmsätze als Arbeitssätze in Pläne und Sessions kopieren.
- **Aufwärmen als eigene Übung:** Zerreißt die Übung im Verlauf und in der Progression.
- **Rampe auf dem Server:** Sie hängt vom Gerät ab und ist ein Vorschlag, kein Fakt.

## Folgen

- Eine Migration mit `ADD COLUMN`, ohne Tabellen-Neubau. Bestehende Zeilen sind Arbeitssätze.
- OpenAPI, `docs/agent-prompt.md`, `docs/coach-agent.md` und `PLAN.md` (Domain rules) beschreiben `warmup_sets`. ADR-008 bleibt bei 16 Tools.
- Alte Apps zeigen den ersten Arbeitssatz nach Aufwärmsätzen als „Satz 3". Rein kosmetisch.
- Der Worker muss vor dem App-Build ausgerollt sein: Ein alter Worker lehnt `warmup_sets` in Bodies als unbekannten Schlüssel ab.

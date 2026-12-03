# ADR-012 Supersätze

## Kontext

Leute im Studio trainieren zwei bis vier Übungen im Wechsel: Bankdrücken, Rudern, Pause, Bankdrücken, Rudern, Pause. Makarra kennt bisher nur „Pause nach jedem Satz". Viele Apps verlangen dafür ein Abo. Pläne, Vorlagen und Programme (ADR-010) müssen die Gruppe tragen, und installierte Apps dürfen nichts kaputt machen (AGENTS.md Regel 6). Issue #67, Schritte 4 und 5.

## Entscheidung

- `session_exercises`, `plan_exercises`, `template_exercises` und `program_exercises` bekommen `superset INTEGER NULL CHECK (superset BETWEEN 1 AND 15)` (Migration `0014_supersets.sql`). Benachbarte Übungen mit gleicher Zahl bilden eine Gruppe, die Reihenfolge ist `position`.
- Erlaubt sind 2 bis 4 Kraftübungen. Cardio mit Zahl oder mehr als 4 am Stück ist `400` mit Pfad `exercises.<n>.superset` (`src/domain/supersets.ts`). Eine Zahl allein oder gleiche Zahlen mit Abstand sind erlaubt und gelten als normale Übungen. So bleiben zwei nacheinander gesendete `PATCH /api/session-exercises/{id}` zum Verbinden ohne Zwischenfehler.
- Programm-Läufe kopieren die Zahlen beim Start in `workouts[].supersets`, parallel zu `exercise_ids`. Läufe von vor 0014 lesen sich ohne Gruppen.
- Den Ablauf bestimmt die App (`ios/Shared/WorkoutFlow.swift`): erst die Aufwärmsätze der Gruppe, dann Runden A1, B1, A2, B2. Die Pause startet, wenn in der Runde kein Satz mehr offen ist, mit `rest_seconds` des Satzes, der die Runde schließt. Zwischen Mitgliedern gibt es keinen Countdown, keinen Gong und keine Mitteilung.
- `PATCH /api/templates/{id}` ohne `superset` und `warmup_sets` an jeder Übung kommt von einer alten App. Der Worker behält dann die gespeicherten Gruppen wie die Aufwärmsätze (`src/domain/template-carry.ts`).

## Abgelehnt

- **Eigene Tabelle `superset_groups`:** Zweite Reihenfolge neben `position`, eigene Endpunkte, für eine Zahl pro Zeile.
- **Gruppenpause als eigenes Feld:** `rest_seconds` am Satz reicht und gilt schon für Pläne und Vorlagen.
- **Supersätze mit Cardio (Zirkel):** Später, wenn jemand sie braucht.

## Folgen

- Eine Migration mit `ADD COLUMN`, ohne Tabellen-Neubau. Bestehende Zeilen haben keine Gruppe.
- Alte Apps sehen Supersätze als normale Übungen nacheinander. Eine Session aus einer alten App hat keine Gruppen.
- OpenAPI, `docs/agent-prompt.md`, `docs/coach-agent.md` und `PLAN.md` beschreiben `superset`. ADR-008 bleibt bei 16 Tools.
- Der Worker muss vor dem App-Build ausgerollt sein: Ein alter Worker lehnt `superset` in Bodies als unbekannten Schlüssel ab.

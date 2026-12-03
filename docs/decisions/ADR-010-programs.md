# ADR-010 Trainingspläne

Nummer vorläufig; sie wird beim Merge vergeben. Issue #68.

## Kontext

Henry will Trainingspläne über mehrere Wochen: mehrere Trainings im Wechsel, Progression pro Übung, optionale Deload-Woche, festes Ende mit Auswertung. Eingebaute Pläne von Makarra und eigene. Ein verpasster Tag soll nichts kaputt machen. Bisher gibt es nur einzelne Pläne (0003) und Routinen an Wochentagen (ADR-006), ohne Zustand über mehrere Einheiten. Die Progression in `src/domain/progression.ts` ist nur ein Vorschlag ohne gespeicherte Regel.

## Entscheidung

- **Programm** (`programs`, `program_workouts`, `program_exercises`): eingebaute mit `user_id IS NULL` und Slug-Id per Migration, eigene pro Nutzer. Eine Übung hat einheitliche Sätze und eine Progressionsregel als JSON (`none`, `linear`, `double`), mit Zod an der Grenze gelesen.
- **Lauf** (`program_runs`, `program_run_exercises`): ein gestartetes Programm mit eigener Kopie der Trainings, Ziele und Regeln. Ändern oder Löschen von Vorlage oder Programm berührt einen Lauf nicht.
- **Höchstens ein aktiver Lauf pro Nutzer** (partieller Unique-Index), damit es ein „Nächstes Training“ und einen Zustand pro Übung gibt. Ein zweiter Start ist `409`, mit `replace: true` endet der alte.
- **Reihenfolge statt Kalender:** Einheit `n` ist Training `(n − 1) mod Anzahl`, die Woche ist `ceil(n / Einheiten pro Woche)`, das Ende sind `Wochen × Einheiten` erledigte Einheiten. Nichts gilt als verpasst.
- **Gezählt wird beim Plan-Abschluss:** `PATCH /api/plans/:id` auf `done` an einem Plan mit `program_run_id` eines aktiven Laufs. Alte Apps und Agenten bringen den Lauf so ohne Änderung weiter. `program_run_sessions` (eindeutige `plan_id`) macht das Zählen idempotent.
- **Wochentage** nutzen den Cron und den 7-Tage-Horizont aus ADR-006. Offene Programm-Pläne bekommen nach jeder Änderung die nächsten Nummern und aktuellen Gewichte. Ohne Wochentage legt `POST /api/program-runs/:id/next-plan` den Plan des Tages an. `program_run_days` hält gelöschte Pläne gelöscht.
- **Progression** standardmäßig an, pro Lauf abschaltbar. Regeln in `src/domain/program-progression.ts`: linear und doppelt, Deload nach `deload_after` Fehlversuchen, Deload-Woche als Programmfeld.
- **Aufwärmsätze** (ADR-009): Programm-Übungen tragen `warmup_sets` als Ziele, aus Vorlagen übernommen. Pläne bekommen sie unverändert, auch in der Deload-Woche. Für Ergebnis, Progression und Volumen zählen nur Arbeitssätze; nur Aufwärmsätze heißen „nicht trainiert“.
- **Kurzhantel-Gewichte** gelten pro Hantel. Kurzhantel-Übungen steigern um 2 kg (Henry, 03.12.2026).
- **Routinen** laufen neben einem Programm weiter. Pausieren geht über das bestehende `PATCH /api/templates/:id {paused: true}`; die App bietet es an, standardmäßig aus.
- **MCP:** `list_programs`, `get_program_progress`, `start_program`, `create_program` über dieselben Funktionen wie REST.

## Abgelehnt

- **Programm als Liste von Vorlagen-Referenzen:** Eine bearbeitete oder gelöschte Vorlage würde einen laufenden Plan ändern oder zerstören.
- **Mehrere aktive Programme:** zwei „Nächste Trainings“ und zwei Zustände für dieselbe Übung.
- **Kalender-Programm mit festen Daten:** verpasste Tage wären verpasst, das widerspricht der Anforderung.
- **Zählen über jede Kraft-Session:** freie Trainings und Routinen würden das Programm ungewollt weiterbringen, und ohne Plan wäre unklar, welches Training gemeint war.
- **Eingebaute Programme nur in der App** (wie `Starters.swift`): Agenten sähen sie nicht, und der Server braucht sie für Start und Cron.

## Folgen

- Eine Migration mit sechs Tabellen, zwei Spalten an `plans` und fünf eingebauten Programmen. `Plan` bekommt `program_run_id` und `program_session`.
- Neue Routen unter `/api/programs` und `/api/program-runs`, OpenAPI-Teile, vier MCP-Tools, Export um `programs` und `program_runs` erweitert.
- Der Cron plant zusätzlich Programm-Tage. `PATCH` und `DELETE` an Plänen verteilen offene Programm-Pläne neu.
- Widgets, Live Activity und Health bleiben unverändert: ein Programm-Plan ist ein normaler Plan.

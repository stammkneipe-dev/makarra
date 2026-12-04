# ADR-017 Schwimmen als eigenes Training

## Kontext

Issue #99: Henry will Schwimmen tracken wie Radfahren, aus Apple Health und von Hand, mit Wochenwerten und Pace pro 100 m. ADR-016 ist schon vergeben (Zeitsätze), daher diese Nummer.

Die installierten Apps (main und die TestFlight-Builds aus demselben Code) dekodieren Trainings so:

- `WorkoutList` (`GET /api/sessions`) liest über `KnownElements<Workout>` und überspringt unbekannte `type`-Werte. Das gilt seit #49 (02.12.). Builds davor (TestFlight gibt es seit 01.12.) dekodierten `[Workout]` direkt: ein unbekannter `type` lässt dort die ganze Liste scheitern.
- Auch mit `KnownElements` hält `WorkoutHistory` eine Seite mit weniger als 30 Einträgen für die letzte. Eine übersprungene Schwimmeinheit beendet das Nachladen im Verlauf zu früh.
- `GET /api/sessions/{id}` dekodiert genau ein `Workout`; ein unbekannter `type` ist ein Fehler. Alte Apps holen aber nur ids aus Listen.
- `GET /api/stats/weeks` dekodiert `WeekStat` ohne Prüfung zusätzlicher Felder. Neue Felder sind harmlos.
- `GET /api/export` liest nur `user`.

## Entscheidung

- **Typ `swim`** in `sessions_data` mit `duration_min` (Pflicht), `distance_m` (ganze Meter), `pool_length_m` (Bahnlänge, `null` im Freiwasser), `kcal`, `notes`. Kein `distance_km`, keine Übungen. Bahnen und Pace rechnet der Client, Pace ist Minuten pro 100 m.
- **Migration 0020** baut `sessions_data` neu, weil SQLite den CHECK nicht ändern kann. `DROP TABLE` würde über `ON DELETE CASCADE` Einträge und Sätze löschen und `plans.session_id` sowie `program_run_sessions.session_id` leeren. Deshalb bekommen alle ids vorher ein Präfix: Die Kinder zeigen ins Leere, `DROP` löscht nichts, auf das jemand zeigt, und die Kopie setzt die alten ids wieder ein. `defer_foreign_keys` prüft erst beim Commit.
- **Gemischte Listen nur auf Wunsch:** `GET /api/sessions` und `/api/users/{id}/sessions` ohne `type` lassen `swim` weg, außer mit `include=swim`. Die neue App sendet `include=swim`. Mit `type=swim` kommt Schwimmen immer. So brechen auch die ältesten TestFlight-Builds nicht. MCP `list_sessions` liefert Schwimmen immer, ein Agent liest JSON.
- **Export** enthält alles; alte Apps lesen dort nur `user`.
- **Wochen:** `swim_sessions`, `swim_minutes`, `swim_distance_m` kommen hinzu. Schwimmen zählt nicht zum Kraft-Wochenziel, nicht zu Bestleistungen oder Volumen.
- **MCP:** `log_swim` legt ein Schwimmtraining an, mit Pace in der Antwort.
- **Health:** Die App importiert `.swimming`-Workouts mit Dauer, `distanceSwimming`, Energie, `HKMetadataKeyLapLength` und `HKMetadataKeySwimmingLocationType`. Eigene Proben überspringt sie.

## Abgelehnt

- **Schwimmen als `bike` mit Notiz:** Wochen und Pace wären falsch, der Import müsste raten.
- **Header statt Query-Parameter:** Ein Parameter ist im Log und in curl sichtbar und braucht keine CORS-Regel.
- **Alte Apps erzwingen:** TestFlight-Tester aktualisieren nicht sofort; Felder kommen nur hinzu (AGENTS.md).

## Folgen

- OpenAPI: `SwimSession`, `type=swim`, `include`, drei neue `WeekStat`-Felder.
- Ein alter Client sieht Schwimmen nur, wenn er `type=swim` fragt, was er nicht tut.

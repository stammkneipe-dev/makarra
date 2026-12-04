# ADR-016 Zeitsätze für Halteübungen

## Kontext

Issue #93: Bei Plank standen „30 WH“, gemeint waren 30 Sekunden. Cardio-Sätze (ADR-005) zählen schon in `duration_s`, Kraftübungen nur in Wiederholungen.

## Entscheidung

- **`exercises.measure`**: `reps` (Standard) oder `time`, nur bei `kind = strength`. Migration 0018 setzt `time` für die Halteübungen des Katalogs: `plank`, `side-bridge`, `crucifix`, `plate-pinch`, `isometric-chest-squeezes`, `isometric-neck-exercise-front-and-back`, `isometric-neck-exercise-sides`. Eigene Übungen wählen es beim Anlegen; ändern geht nur, solange die Übung nirgends benutzt ist.
- **Ein Zeitsatz** hat `duration_s` (gehaltene Sekunden), `reps = 1`, `weight_kg` optional (0 ohne Scheibe), kein `distance_m` und kein `level`. Pläne, Vorlagen, Programme und MCP tragen `duration_s` als Zielzeit.
- **Alte Apps** senden bei Plank Wiederholungen. Fehlt `duration_s`, liest der Worker `reps` über 1 als Sekunden, 1 WH als 30 s (so planten die eingebauten Programme und Startvorlagen Plank). Sie sehen `reps: 1` und das Gewicht; das ist falsch dargestellt, aber nicht kaputt.
- **Statistik**: Bestleistung `best_duration` = längste Zeit, bei Gleichstand das höhere Gewicht. Kein e1RM, keine Tonnage. Das Muskelvolumen zählt den Satz als harten Satz. Progression: `repeat` mit `duration_s` + 5 s je Satz, gleiches Gewicht; mehr Gewicht schlägt sie nicht vor. Programme vergeben für Zeitübungen nur die Regel `none`.
- **Migration**: Bestehende Sätze, Vorlagen, offene Pläne und Programme auf Zeitübungen bekommen dieselbe Regel: `duration_s = reps` bei `reps > 1`, sonst 30 s, dazu `reps = 1`. Die eingebauten Programme planen Plank damit mit 30 s.

## Abgelehnt

- **Eigene Art `hold` neben `strength`**: Halteübungen fielen aus Muskelvolumen, Supersätzen und Aufwärmsätzen; jede Kraft-Abfrage bräuchte die zweite Art.
- **Zeit in `reps` speichern**: Bestleistung und e1RM würden Sekunden als Wiederholungen werten.

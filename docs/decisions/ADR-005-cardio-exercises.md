# ADR-005 Ausdauer-Übungen im Krafttraining

## Kontext

Henry wärmt sich vor dem Krafttraining 5 Minuten auf dem Rudergerät auf. Bisher steht das nur in den Notizen. Der Katalog kennt nur `strength` (Sätze mit Wiederholungen und Gewicht) und `bike` (eigenständige Radfahrt). Henry will das Aufwärmen als echte Übung in Plänen, Vorlagen und Trainings, also Rudergerät, Ergometer, Laufband und Ähnliches.

## Entscheidung

- **Neue Übungsart `cardio`.** Eine Cardio-Übung ist Teil eines Krafttrainings oder Plans, genau wie eine Kraftübung. Sie wird nicht in Wiederholungen gemessen, sondern in Dauer.
- **Ein Satz einer Cardio-Übung ist ein Intervall.** `sets` bekommt die optionalen Spalten `duration_s`, `distance_m` und `level`. Bei Cardio ist `duration_s` Pflicht, `reps` ist 1 und `weight_kg` 0. Ein einzelnes Aufwärmen ist ein Satz, Intervalle sind mehrere. So bleiben eine Tabelle, eine Reihenfolge und dieselben Endpunkte bestehen, und das Bearbeiten im Verlauf funktioniert ohne Sonderweg.
- **Plan-Sätze** bekommen dieselben optionalen Felder `duration_s`, `distance_m` und `level` als Zielwerte.
- **Der Worker prüft die Art an der Grenze:** Eine Cardio-Übung ohne `duration_s` ergibt `400`, ebenso eine Kraftübung mit `duration_s`.
- **Statistiken zählen nur Kraft:** Bestleistung, Progression und das Wochenziel betreffen nur `strength`. Cardio-Übungen fehlen dort, Wochen und Verlauf zeigen sie aber.
- **Katalog:** Migration 0008 legt sechs globale Cardio-Übungen an: `rowing-machine` (Rudergerät), `stationary-bike` (Fahrradergometer), `treadmill` (Laufband), `elliptical` (Crosstrainer), `stair-climber` (Stepper) und `jump-rope` (Seilspringen). Sie haben keine Bilder.
- **Health:** Die Dauer der Cardio-Sätze zählt in die Gesamtdauer des Krafttrainings. Eigene Health-Workouts pro Aufwärmen gibt es nicht.
- **`bike`-Sessions bleiben unverändert.** Eine Zwift-Fahrt ist ein eigenes Training, kein Aufwärmen.

## Abgelehnt

- **Eigene Tabelle `cardio_entries`:** zweite Reihenfolge neben `session_exercises` und eigene Endpunkte zum Bearbeiten. Mehr Code für dasselbe Ergebnis.
- **Aufwärmen als `bike`-Session vor dem Krafttraining:** zwei Trainings statt einem, Wochenring und Verlauf zählen doppelt.

## Folgen

- Migrationen 0007 (Spalten, Art `cardio`) und 0008 (Katalog).
- OpenAPI: `kind` um `cardio` erweitert, `Set` und `PlanSet` um `duration_s`, `distance_m` und `level`.
- Die App zeigt bei Cardio „5:00 · Stufe 3" statt „8 × 60 kg" und startet beim Abhaken keinen Pausentimer, sondern einen Countdown über die Dauer.

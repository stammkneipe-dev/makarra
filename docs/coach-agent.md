# Coach-Agent: Trainingsplan anlegen

Diese Anleitung ist für den Agenten, der Henrys Training plant. Sie beschreibt, wie er über die API einen Plan für einen Tag anlegt. Henry arbeitet den Plan dann in der App ab.

Einen fertigen Prompt für einen Agenten, der planen, eintragen und lesen kann, gibt es in [agent-prompt.md](agent-prompt.md). Die vollständige Schnittstelle steht in `openapi.json` und hinter dem Token unter `https://makarra.stammkneipe.dev/openapi.json`.

## Zugang

- Basis-URL: `https://makarra.stammkneipe.dev`
- Jede Anfrage braucht den Header `Authorization: Bearer <token>`.
- Den Token legt Henry auf der Website mit „Token anlegen" an. Er wird nur einmal angezeigt. Henry gibt dem Agenten einen eigenen Token, nicht den der App.
- Ohne gültigen Token antwortet die API mit `401`.

```sh
export BASE=https://makarra.stammkneipe.dev
export TOKEN=stk_v1_…   # von Henry
```

## 1. Übungen finden

`GET /api/exercises` liefert den Katalog: 746 Übungen mit englischen Namen, Muskelgruppe und Video-Link, dazu Henrys eigene. Für einen Plan zählt die `id`.

```sh
curl -s -H "Authorization: Bearer $TOKEN" "$BASE/api/exercises" \
  | jq -r '.exercises[] | select(.muscle_group == "chest") | "\(.id)\t\(.name)"'
```

Muskelgruppen: `chest`, `back`, `shoulders`, `arms`, `core`, `legs`, `cardio`. Eigene Übungen legt der Agent per MCP mit `create_exercise` an, nur wenn `search_exercises` nichts findet (ADR-013). Pläne enthalten Kraftübungen (`kind: strength`) und Ausdauerübungen zum Aufwärmen (`kind: cardio`). Eine Radübung wie `ergometer` ist ein eigenes Training und wird mit `409` abgelehnt, eine unbekannte `id` mit `404`.

Ausdauerübungen im Katalog:

| Übung            | id                |
| ---------------- | ----------------- |
| Rudergerät       | `rowing-machine`  |
| Fahrradergometer | `stationary-bike` |
| Laufband         | `treadmill`       |
| Crosstrainer     | `elliptical`      |
| Stepper          | `stair-climber`   |
| Seilspringen     | `jump-rope`       |

Gängige IDs für Oberkörper:

| Übung                      | id                                |
| -------------------------- | --------------------------------- |
| Bankdrücken                | `barbell-bench-press-medium-grip` |
| Kurzhantel-Bankdrücken     | `dumbbell-bench-press`            |
| Schrägbank Kurzhantel      | `incline-dumbbell-press`          |
| Klimmzüge                  | `pullups`                         |
| Latzug breit               | `wide-grip-lat-pulldown`          |
| Langhantelrudern           | `bent-over-barbell-row`           |
| Kurzhantelrudern einarmig  | `one-arm-dumbbell-row`            |
| Kabelrudern sitzend        | `seated-cable-rows`               |
| Schulterdrücken stehend    | `standing-military-press`         |
| Kurzhantel-Schulterdrücken | `dumbbell-shoulder-press`         |
| Seitheben                  | `side-lateral-raise`              |
| Face Pull                  | `face-pull`                       |
| Langhantel-Curl            | `barbell-curl`                    |
| Hammer-Curl                | `hammer-curls`                    |
| Trizepsdrücken am Kabel    | `triceps-pushdown`                |
| Dips Trizeps               | `dips-triceps-version`            |
| Unterarmstütz              | `plank`                           |
| Crunches                   | `crunches`                        |

## 2. Verlauf und Vorschlag lesen

Bevor der Agent Gewichte festlegt, liest er, was Henry zuletzt geschafft hat:

```sh
curl -s -H "Authorization: Bearer $TOKEN" "$BASE/api/exercises/barbell-bench-press-medium-grip/history?limit=5"
curl -s -H "Authorization: Bearer $TOKEN" "$BASE/api/exercises/barbell-bench-press-medium-grip/progression"
```

`progression` antwortet mit einem von vier Vorschlägen:

- `no_history`: noch keine Sätze. Der Agent wählt ein Startgewicht, der Vorschlag ist 3 × 8.
- `add_weight`: Alle Sätze hatten 12 Wiederholungen. 2,5 kg mehr, zurück auf 8.
- `add_reps`: gleiches Gewicht, eine Wiederholung mehr pro Satz, bis 12.
- `repeat`: Die Gewichte waren gemischt. Die letzten Sätze wiederholen.

Sätze pro Muskelgruppe der letzten Wochen liefert `GET /api/stats/muscles?weeks=8` (MCP: `get_muscle_volume`), praktisch für die Wahl der Übungen.

## 3. Plan anlegen

`POST /api/plans` legt den Plan für ein Datum an. Jede Übung hat Zielsätze mit `reps`, optional `weight_kg` und `rest_seconds`. Die Pause ist standardmäßig 120 Sekunden. Die App startet nach jedem erledigten Satz einen Timer mit dieser Pause. Aufwärmsätze stehen in `warmup_sets` vor den Arbeitssätzen, mit derselben Form und 60 Sekunden Pause als Standard. Sie gehen nur an Kraftübungen, und keine Statistik zählt sie: Bestleistung, Progression, Routinen-Gewicht und Wochenziel lesen nur `sets`.

Ein Supersatz sind 2 bis 4 benachbarte Kraftübungen mit derselben Zahl in `superset` (1–15). Die App führt abwechselnd durch die Sätze (A1, B1, Pause, A2, B2, Pause) und startet die Pause erst, wenn die Runde fertig ist. Sie dauert `rest_seconds` des Satzes, der die Runde schließt, also bekommen alle Mitglieder dieselbe Pause. Im Beispiel unten bilden Bankdrücken und Rudern einen Supersatz. Vorlagen, Routinen und Programme übernehmen die Gruppen.

`client_request_id` sollte immer gesetzt sein. Schickt der Agent denselben Plan nach einem Fehler erneut, entsteht kein zweiter Plan. Die API antwortet dann mit `200` und dem bestehenden Plan.

```sh
curl -s -X POST "$BASE/api/plans" \
  -H "Authorization: Bearer $TOKEN" -H "content-type: application/json" \
  -d '{
    "client_request_id": "coach-2026-12-02",
    "planned_on": "2026-12-02",
    "title": "Oberkörper A",
    "exercises": [
      { "exercise_id": "rowing-machine",
        "sets": [ { "duration_s": 300, "level": 3 } ] },
      { "exercise_id": "barbell-bench-press-medium-grip", "superset": 1,
        "warmup_sets": [ { "reps": 10, "weight_kg": 20 }, { "reps": 5, "weight_kg": 30 } ],
        "sets": [ { "reps": 8, "weight_kg": 60, "rest_seconds": 150 },
                  { "reps": 8, "weight_kg": 60, "rest_seconds": 150 },
                  { "reps": 8, "weight_kg": 60, "rest_seconds": 150 } ] },
      { "exercise_id": "bent-over-barbell-row", "superset": 1,
        "sets": [ { "reps": 10, "weight_kg": 50, "rest_seconds": 150 }, { "reps": 10, "weight_kg": 50, "rest_seconds": 150 }, { "reps": 10, "weight_kg": 50, "rest_seconds": 150 } ] },
      { "exercise_id": "dumbbell-shoulder-press",
        "sets": [ { "reps": 10, "weight_kg": 16 }, { "reps": 10, "weight_kg": 16 }, { "reps": 10, "weight_kg": 16 } ] },
      { "exercise_id": "wide-grip-lat-pulldown",
        "sets": [ { "reps": 12, "weight_kg": 45 }, { "reps": 12, "weight_kg": 45 } ] },
      { "exercise_id": "hammer-curls",
        "sets": [ { "reps": 12, "weight_kg": 12, "rest_seconds": 90 }, { "reps": 12, "weight_kg": 12, "rest_seconds": 90 } ] },
      { "exercise_id": "triceps-pushdown",
        "sets": [ { "reps": 12, "weight_kg": 25, "rest_seconds": 90 }, { "reps": 12, "weight_kg": 25, "rest_seconds": 90 } ] },
      { "exercise_id": "plank",
        "sets": [ { "duration_s": 45, "rest_seconds": 60 }, { "duration_s": 45, "rest_seconds": 60 } ] }
    ]
  }'
```

### Aufwärmen planen

Eine Ausdauerübung misst Dauer statt Wiederholungen. Ein Satz ist ein Intervall mit `duration_s` (Pflicht, 1 bis 36000 Sekunden), optional `level` (0 bis 50) und `distance_m` (0 bis 100000). `reps` und `weight_kg` lässt der Agent weg, die API setzt `reps` auf 1. Ein Aufwärmen ist ein Satz, Intervalle sind mehrere. Die App startet beim Abhaken einen Countdown über die Dauer.

```json
{ "exercise_id": "rowing-machine", "sets": [{ "duration_s": 300, "level": 3 }] }
```

Das Aufwärmen steht als erste Übung im Plan, statt in `notes`. Eine Ausdauerübung ohne `duration_s` ergibt `400`. Halteübungen (`kind: strength`, `measure: "time"`, z. B. `plank`) nehmen ebenfalls `duration_s` (1 bis 3600 Sekunden, optional `weight_kg`); eine Wiederholungs-Kraftübung (`measure: "reps"`) mit `duration_s` ergibt `400`. Ausdauerübungen haben keinen Verlauf, keine Bestleistung und keinen Progressionsvorschlag (`400`).

Antwort: `201` mit dem Plan, Status `planned`. Grenzen: höchstens 30 Übungen pro Plan, 1 bis 20 Sätze pro Übung, `reps` 1 bis 100, `weight_kg` 0 bis 500, `rest_seconds` 0 bis 900. Ein Verstoß gibt `400` mit `error.details.issues`.

## 4. Pläne lesen und ändern

```sh
curl -s -H "Authorization: Bearer $TOKEN" "$BASE/api/plans?from=2026-12-01&to=2026-12-07"
curl -s -X PATCH "$BASE/api/plans/<id>" -H "Authorization: Bearer $TOKEN" \
  -H "content-type: application/json" -d '{ "planned_on": "2026-12-03" }'
curl -s -X DELETE "$BASE/api/plans/<id>" -H "Authorization: Bearer $TOKEN"
```

Nach dem Training setzt die App den Plan auf `done` und verknüpft das Training über `session_id`. Am nächsten Planungstag liest der Agent damit, was tatsächlich gemacht wurde. Die Übungen eines Plans lassen sich nicht einzeln ändern. Für eine andere Zusammenstellung löscht der Agent den Plan und legt ihn neu an.

## 5. Vorlagen und Routinen

Eine Vorlage ist ein Plan ohne Datum: Titel, Notizen und Übungen mit denselben Zielsätzen wie in `POST /api/plans`. Henry legt sie in der App an, der Agent kann sie lesen und selbst anlegen.

```sh
curl -s -H "Authorization: Bearer $TOKEN" "$BASE/api/templates"
curl -s -X POST "$BASE/api/templates" -H "Authorization: Bearer $TOKEN" \
  -H "content-type: application/json" -d '{
    "client_request_id": "coach-beine",
    "title": "Beine",
    "weekdays": [1, 4],
    "weights": "progressive",
    "exercises": [
      { "exercise_id": "barbell-squat", "sets": [ { "reps": 8, "weight_kg": 60 }, { "reps": 8, "weight_kg": 60 } ] }
    ]
  }'
curl -s -X PATCH "$BASE/api/templates/<id>" -H "Authorization: Bearer $TOKEN" \
  -H "content-type: application/json" -d '{ "paused": true }'
curl -s -X DELETE "$BASE/api/templates/<id>" -H "Authorization: Bearer $TOKEN"
curl -s -X POST "$BASE/api/sessions/<session_id>/template" -H "Authorization: Bearer $TOKEN" \
  -H "content-type: application/json" -d '{ "title": "Wie Dienstag" }'
```

- **Routine:** `weekdays` sind ISO-Wochentage (1 = Montag, 7 = Sonntag). Leer heißt keine Routine. `paused: true` schaltet sie aus, ohne sie zu löschen.
- **Erzeugte Pläne:** Jeden Tag um 03:00 UTC und direkt nach dem Anlegen oder Ändern legt der Server für jede aktive Routine die Pläne für heute und die nächsten sechs Tage an. Sie haben `client_request_id = "routine:{template_id}:{datum}"`, den Titel der Vorlage und die Notiz `Routine`. Jeder Tag entsteht nur einmal. Löscht Henry einen solchen Plan, kommt er nicht zurück.
- **Gewichte:** `progressive` (Standard) nimmt pro Übung das schwerste Gewicht des letzten Krafttrainings mit dieser Übung, mit den Wiederholungen der Vorlage. Ohne Verlauf bleibt das Gewicht der Vorlage. `fixed` nimmt immer die Gewichte der Vorlage.
- **PATCH** ändert `title`, `notes`, `weekdays`, `weights`, `paused` und ersetzt mit `exercises` die ganze Übungsliste. Schon erzeugte Pläne bleiben, wie sie sind.
- **Agent und Routine am selben Tag:** Plant der Agent an einem Routinetag zusätzlich, entstehen beide Pläne. Vor dem Planen deshalb `GET /api/plans?from=…&to=…` lesen und `notes = "Routine"` beachten.
- Eine Radübung in einer Vorlage gibt `409`, wie bei Plänen.
- **Ausdauer in Vorlagen:** Cardio-Übungen (z. B. `rowing-machine`) stehen in Vorlagen wie in Plänen, mit `duration_s` und optional `level` und `distance_m`. Routinen übernehmen Dauer und Stufe aus der Vorlage, `progressive` ändert sie nie. `POST /api/sessions/{id}/template` übernimmt auch die Intervalle.

## 6. Trainingspläne

Ein Trainingsplan (`program`) bündelt mehrere Trainings über Wochen, mit einer Progressionsregel pro Übung. Einheit `n` ist Training `(n − 1) mod Anzahl`; ein verpasster Tag verschiebt nur. Gewichte in kg, bei Kurzhanteln **pro Hantel** (Steigerung 2 kg).

```sh
curl -s -H "Authorization: Bearer $TOKEN" "$BASE/api/programs"
curl -s -X POST "$BASE/api/program-runs" -H "Authorization: Bearer $TOKEN" \
  -H "content-type: application/json" -d '{
    "client_request_id": "coach-start-1",
    "program_id": "ganzkoerper-einsteiger-3",
    "weekdays": [1, 3, 5],
    "start_weights": [ { "exercise_id": "barbell-squat", "weight_kg": 60 } ]
  }'
curl -s -H "Authorization: Bearer $TOKEN" "$BASE/api/program-runs/current"
curl -s -X POST "$BASE/api/program-runs/<run_id>/next-plan" -H "Authorization: Bearer $TOKEN"
curl -s -X PATCH "$BASE/api/program-runs/<run_id>" -H "Authorization: Bearer $TOKEN" \
  -H "content-type: application/json" -d '{ "exercises": [ { "exercise_id": "barbell-squat", "weight_kg": 62.5 } ] }'
```

- **Nur ein Lauf:** Ein zweiter Start ist `409` (`details.reason = "active_run"`). `replace: true` beendet den laufenden; frag Henry vorher.
- **Pläne:** Mit `weekdays` legt der Server die Pläne der nächsten 7 Tage an (`client_request_id = "program:{run_id}:{datum}"`, `notes = "Trainingsplan"`, `program_session` = Nummer). Gelöschte kommen nicht zurück, übersprungene zählen nicht.
- **Zählen:** Ein Programm-Plan auf `done` zählt als nächste Einheit, auch doppelt gesendet nur einmal. Danach stehen in den offenen Plänen die neuen Zielgewichte.
- **Regeln:** `linear` steigert um `increment_kg`, wenn alle Sätze sitzen; `double` steigert erst die Wiederholungen bis `rep_max`. Nach `deload_after` Fehlversuchen sinkt das Gewicht um `deload_percent`. In der `deload_week` gilt `deload_load_percent` (70 %).
- **Aufwärmsätze:** Eine Programm-Übung kann `warmup_sets: [{reps, weight_kg?, rest_seconds?}]` tragen (Pause 60 s ohne Angabe); aus einer Vorlage werden sie übernommen. Pläne bekommen sie unverändert als `warmup_sets`. Für die Progression zählen nur Arbeitssätze.
- **Eigenes Programm:** `POST /api/programs` mit `workouts` aus Übungslisten oder `template_id`. `PATCH`/`DELETE` nur an eigenen; laufende Pläne behalten ihre Kopie.

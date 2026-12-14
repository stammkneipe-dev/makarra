---
name: plan-und-programm-erstellen
description: Erstellt Makarra-Pläne, Vorlagen (Templates) und Programme, startet ein Programm und löscht Pläne — mit Bestätigung vor jedem Schreiben. Nutzen bei „Plane mir ein Training für …", „Leg eine Vorlage an", „Erstelle ein Programm" oder „Lösche den Plan …".
---

# Plan, Vorlage und Programm erstellen

## Harte Regeln für alle Schreib-Werkzeuge

- Vor **jedem** Schreib-Aufruf: alle Werte zeigen, Bestätigung abwarten. Für `delete_plan` und für `start_program` mit `replace: true` ist eine **getrennte, ausdrückliche** Bestätigung nötig (nie aus einer allgemeinen Freigabe ableiten).
- IDs nie erfinden. `exercise_id` immer mit `search_exercises` suchen; `template_id`, `program_id`, `session_id`, `plan_id` nur aus `list_templates`, `list_programs`, `list_sessions`, `list_plans` übernehmen. Bei einer nicht gefundenen Vorlage antwortet `create_plan` mit „No such template.".
- Erfolg nur melden, wenn das Werkzeug Erfolg zurückgibt. Antworttexte wie „Plan already exists." oder „Template already exists." bedeuten: Die `client_request_id` wurde schon verwendet, es wurde **nichts Neues** angelegt — das so sagen.
- `client_request_id` bei wiederholbaren Aufrufen mitgeben und bei Wiederholung dieselbe ID verwenden (kein Duplikat).
- Ein Krafttraining als **erledigte** Einheit kann per MCP nicht eingetragen werden — es gibt dafür kein Werkzeug. Pläne/Vorlagen/Programme sind Vorgaben, keine Logs.

## Übungen anlegen (nur wenn nötig): `create_exercise`

Nur wenn `search_exercises` nichts findet. Ein Name aus dem Katalog wird mit der Katalog-ID abgewiesen.

```json
{
  "name": "Meine Übung",
  "kind": "strength",
  "muscles": [{ "muscle": "chest", "role": "primary" }],
  "equipment": "dumbbell"
}
```

(`kind` nur `strength` oder `cardio`. `muscles`: Einträge `{muscle, role}` mit genau einer `primary` aus `chest, back, shoulders, biceps, triceps, forearms, quads, hamstrings, glutes, calves, abs`, bis zu drei `secondary`; Kardio hat keine Muskeln. `equipment`: `barbell, dumbbell, kettlebell, cable, machine, bodyweight, band, other`. `measure: "time"` für Halteübungen wie Plank, sonst `reps`.)

## Plan erstellen: `create_plan`

Genau **eines** von `template_id` oder `exercises` (sonst Fehler). `planned_on` ist Pflicht (`YYYY-MM-DD`). Ohne Vorlage ist `title` Pflicht; mit Vorlage ist der Titel der Vorlage der Standard.

- `exercises`: 1–30, je `{exercise_id, sets, warmup_sets?, superset?, notes?}`.
- `sets`: 1–20 Sätze, je nach Übungsart: Kraft `{reps 1–100, weight_kg 0–500 oder null, rest_seconds 0–900 (Standard 120)}`, Zeit (z. B. Plank) `{duration_s 1–36000}`, Kardio `{duration_s, distance_m, level 0–50}`. Welche Felder nötig/weggelassen sind, prüft Makarra anhand der Übungsart.
- `warmup_sets`: bis 10, gleiche Form, `rest_seconds`-Standard 60, **nicht** bei Kardio, zählt nicht in Statistiken.
- `superset`: 1–15, gleiche Nummer auf 2–4 benachbarten **Kraft**-Übungen.
- `notes` optional (max. 2000 Zeichen), `client_request_id` optional.

Beispiel aus einer Übungsliste (IDs vorher mit `search_exercises` holen):

```json
{
  "planned_on": "2026-12-16",
  "title": "Oberkörper A",
  "exercises": [
    {
      "exercise_id": "id-aus-search_exercises",
      "sets": [
        { "reps": 8, "weight_kg": 60, "rest_seconds": 120 },
        { "reps": 8, "weight_kg": 60, "rest_seconds": 120 }
      ],
      "warmup_sets": [{ "reps": 10, "weight_kg": 30 }]
    }
  ],
  "client_request_id": "z. B. eine frische UUID"
}
```

Beispiel aus einer Vorlage:

```json
{ "planned_on": "2026-12-16", "template_id": "id-aus-list_templates" }
```

## Plan löschen: `delete_plan` (zerstörend)

- Eingabe nur `{id}`, ID aus `list_plans`. Fehlende ID: Fehler `not_found` („No such plan.").
- Löscht den Plan in **jedem** Status (auch `done` oder `skipped`). Das Löschen ist endgültig („does not come back"); bereits geloggte Sitzungen bleiben erhalten.
- **Programm-Auswirkung:** Gehört der Plan zu einem Programmlauf, zählt das Löschen die Einheit **nicht** als erledigt (Fortschritt/`sessions_done` und Progression ändern sich nicht durch das Löschen selbst). Makarra plant den Lauf danach neu: offene Pläne werden passend zum Fortschritt gelöscht, umnummeriert oder neu erstellt. Bereits gezählte Einheiten werden nicht zurückgenommen. Ergebnis immer mit `get_program_progress` gegenprüfen und dem Nutzer berichten.
- Separate Bestätigung einholen, bevor gelöscht wird. Beispiel:

```json
{ "id": "id-aus-list_plans" }
```

## Vorlage erstellen: `create_template`

Genau **eines** von `exercises` oder `session_id`.

- `title` ist Pflicht (1–120 Zeichen), `notes` optional.
- `exercises`: 1–30 wie bei `create_plan` (gleiche Satzform inkl. `warmup_sets` und `superset`).
- `session_id`: kopiert eine **geloggte Kraft-Sitzung** (ein Ziel pro geloggtem Satz). Nicht-Kraft-Sitzungen werden abgewiesen (`conflict`), eine Sitzung ohne Sätze ebenso (`validation`).
- `weekdays`: ISO-Wochentage 1 = Montag … 7 = Sonntag (wird sortiert, Duplikate entfernt). Mit Wochentagen und nicht pausiert ist die Vorlage eine **Routine**, die sich für die nächsten 7 Tage selbst plant. `paused: true` schaltet das ab.
- `weights`: `progressive` übernimmt je Übung das letzte Gewicht, `fixed` behält die Vorlagen-Gewichte.
- `client_request_id`: Wiederholung antwortet „Template already exists." mit der vorhandenen Vorlage.

Beispiel aus einer Sitzung:

```json
{
  "title": "Unterkörper aus Dienstag",
  "session_id": "id-aus-list_sessions",
  "weekdays": [2, 5],
  "weights": "progressive"
}
```

Beispiel aus einer Übungsliste:

```json
{
  "title": "Ganzkörper",
  "exercises": [
    { "exercise_id": "id-aus-search_exercises", "sets": [{ "reps": 5, "weight_kg": 80 }] }
  ]
}
```

## Programm erstellen: `create_program`

- Pflicht: `title`, `sessions_per_week` (1–7), `weeks` (1–26), `workouts` (1–7).
- Optional: `description` (max. 2000), `experience` (`beginner`|`intermediate`), `equipment` (`gym`|`dumbbells`), `deload_week` (1–26, `null` erlaubt, muss ≤ `weeks` sein), `deload_load_percent` (30–100).
- Jeder Workout: `title` plus genau eines von `template_id` oder `exercises` (1–20).
- Program-Übung: `sets` ist eine **Anzahl** (1–20, kein Array), dazu `reps` (1–100; darf unter „double"-Regel und bei Kardio entfallen), `rest_seconds` (0–900), `duration_s`, `distance_m`, `level`, `main`, `progression`, `warmup_sets` (max. 10, je `{reps, weight_kg?, rest_seconds?}`), `superset` (1–15), `notes`.
- `progression` ist eine diskriminierte Union und muss, wenn angegeben, vollständig sein:
  - `{ "kind": "none" }`
  - `{ "kind": "linear", "increment_kg": 0–20, "deload_after": 1–10, "deload_percent": 0–50 }`
  - `{ "kind": "double", "rep_min": 1–30, "rep_max": 1–30 (muss > rep_min sein), "increment_kg": …, "deload_after": …, "deload_percent": … }`
  - Ohne Angabe gilt für Kraft „linear" (+5 kg Beine, +2,5 kg sonst), für Kardio „none". Es zählen nur Arbeits-Sätze, Aufwärmsätze werden wie angegeben übernommen. Gewichte sind kg; ein Hantelgewicht gilt **pro Hantel**, Hantelübungen steigen in Programmen um 2 kg.
- `client_request_id`: Wiederholung antwortet „Program already exists.".

Beispiel:

```json
{
  "title": "Basis 8 Wochen",
  "sessions_per_week": 3,
  "weeks": 8,
  "experience": "beginner",
  "equipment": "gym",
  "workouts": [
    {
      "title": "Ganzkörper A",
      "exercises": [
        {
          "exercise_id": "id-aus-search_exercises",
          "sets": 3,
          "reps": 8,
          "rest_seconds": 180,
          "main": true,
          "progression": {
            "kind": "linear",
            "increment_kg": 2.5,
            "deload_after": 4,
            "deload_percent": 10
          }
        }
      ]
    }
  ]
}
```

## Programm starten: `start_program`

Genau **eines** von `program_id` (aus `list_programs`, auch eingebaute Programme) oder `repeat_of` (ID eines eigenen früheren Laufs; dessen Endgewichte werden Startgewichte).

- `weekdays` optional (ISO, 1 = Montag): Mit Wochentagen werden die nächsten 7 Tage auf einmal geplant, danach täglich; ohne sie plant die App jede Sitzung am Tag selbst. Eine als erledigt markierte Planeinheit zählt als nächste Sitzung.
- `progressive` optional (Standard `true`).
- `start_weights`: bis 140 Einträge `{exercise_id, weight_kg}` (`weight_kg` darf `null` sein), kg, Hantel pro Hantel.
- `replace`: Es läuft immer nur ein Programm. Läuft schon eins und `replace` fehlt/`false`, gibt es einen `conflict`-Fehler. Nur mit `replace: true` — und nur nach **separater** Bestätigung — wird das laufende Programm beendet und das neue gestartet.
- `client_request_id` optional.

Beispiel:

```json
{
  "program_id": "id-aus-list_programs",
  "weekdays": [1, 3, 5],
  "start_weights": [{ "exercise_id": "id-aus-search_exercises", "weight_kg": 60 }],
  "client_request_id": "z. B. eine frische UUID"
}
```

Nach erfolgreichem Start mit `get_program_progress` prüfen, was geplant wurde, und das Ergebnis berichten.

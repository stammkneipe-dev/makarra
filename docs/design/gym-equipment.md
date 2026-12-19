# Detailed gym equipment, available weights and exercise rules

Status: Worker part in this PR (ADR-038). iOS and Android follow in their own PRs, against the contract below.

## Worker contract

`Gym` gains four fields. All are always present in responses and optional on writes; a given list replaces the old one.

| Field              | Shape                                                                   | Notes                                                             |
| ------------------ | ----------------------------------------------------------------------- | ----------------------------------------------------------------- |
| `equipment_detail` | `EquipmentId[]`, canonical order                                        | Wins over `equipment` on a write; `equipment` is derived          |
| `weights`          | `{equipment, exercise_id \| null, ranges[{min_kg, max_kg, step_kg}]}[]` | One entry per equipment and exercise; at most 400 steps per range |
| `exercise_allow`   | exercise ids                                                            | Shown here without their equipment                                |
| `exercise_deny`    | exercise ids                                                            | Hidden here everywhere; never also in `exercise_allow` (400)      |

Reads that follow the active gym:

- `GET /api/exercises?gym=active` (also with `fields=summary`), MCP `search_exercises` with `gym: "active"`.
- `GET /api/ready-workouts?gym=active`.
- `GET /api/exercises/{id}/similar` and `GET /api/session-proposal` always: denied exercises never appear; proposals only contain exercises the gym can do; swap candidates the gym cannot do rank last with `equipment_available: false`.
- `GET /api/exercises/{id}/progression` and MCP `get_exercise_progression`: `add_weight` rounds to the gym's loads (rule in ADR-038). The overview `GET /api/stats/progression` keeps the fixed step for now.
- MCP `list_gyms` and `update_gym` (default: the active gym).

Own exercises are always shown unless denied. Catalog rows without a mapping are never hidden (`docs/design/exercise-equipment-review.md`, "Unmapped").

## Equipment ids

| Group           | Ids                                                                                                                                           |
| --------------- | --------------------------------------------------------------------------------------------------------------------------------------------- |
| Free weights    | dumbbells, kettlebells, barbell, ez_bar, trap_bar, bands                                                                                      |
| Benches & racks | adjustable_bench, flat_bench, decline_bench, bench_press_rack, incline_bench_press_rack, decline_bench_press_rack, squat_rack, preacher_bench |
| Bodyweight      | pull_up_bar, dip_bars, captains_chair, roman_chair                                                                                            |
| Cables          | lat_pulldown, cable, cable_crossover, cable_row                                                                                               |
| Machines        | butterfly, reverse_butterfly, leg_extension, leg_curl, leg_press, chest_press, smith_machine, other_machines                                  |
| Misc            | exercise_ball, bosu_ball, ab_wheel, sled, battle_ropes, suspension_trainer                                                                    |

The group of an id is fixed in `src/domain/equipment.ts` (`equipmentGroup`); the apps mirror the table, own the labels in de/en/es/pt/uk/ar, and skip unknown ids (iOS `KnownElements`, Android `ignoreUnknownKeys` plus a lenient enum decoder).

## App screens

Placement is the same on both platforms (Material 3 on Android, orange selection as elsewhere). Entry point: Settings → the existing gyms row ("Gyms" today, `SettingsView.swift` / `GymsSection.kt`) → one gym. The gym detail screen gets three rows below the name:

1. **Ausstattung** (Equipment). A list grouped by the six groups above, one row per id with a checkmark (iOS: `List` with sections, trailing checkmark in the accent orange; Android: `LazyColumn` with sticky group headers and a trailing `Checkbox` in the primary orange). Each group header has "Alle"/"Keine". Saving sends `equipment_detail`. A new gym starts empty, which means "no filter".
2. **Verfügbare Gewichte** (Available weights). Lists the checked ids that take ranges (dumbbells, kettlebells, cables, machines; not barbell, ez_bar, trap_bar, which use the plate settings). Each row opens an editor with one or more ranges (Von, Bis, Schritt in kg; "Bereich hinzufügen"), and a section "Pro Übung" to add an override for one exercise via the exercise picker. Saving sends the whole `weights` list.
3. **Übungen erlauben/ausblenden** (Allow/hide exercises). Two sections, "Erlaubt" and "Ausgeblendet", each with "Übung hinzufügen" through the exercise picker (unfiltered) and swipe/long-press to remove. Moving an exercise between the lists removes it from the other first, because the Worker refuses an exercise in both.

Exercise picker, swap sheet and ready-workout list request `gym=active` once the app has this screen. A small filter chip "Nur mein Gym" (default on) lets the user see everything; own exercises always show.

## Old apps

An app without this screen keeps sending `equipment`. The Worker maps it with `applyCoarsePatch`, so a newer app's bench and rack choices survive. Old apps never send `gym=active`, so their lists are unchanged.

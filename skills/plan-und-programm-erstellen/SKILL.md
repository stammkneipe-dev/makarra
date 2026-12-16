---
name: plan-und-programm-erstellen
description: 'Create or delete a Makarra plan, template, or program. Use for "Plan a workout for Tuesday", "Make a template from that session", "Start my program", or "Delete that plan". Confirm before writing.'
---

# Plans, templates, and programs

Makarra is a free fitness tracker for the signed-in user: strength workouts, bike rides,
swims, bodyweight, plans, templates, and programs. Answer in the user's language. Report
only numbers a tool returned. Dates are YYYY-MM-DD in Europe/Berlin; say which calendar
date you resolved "today" to. Weights are kg, heights cm, swim time is minutes, and other
durations are seconds.

A 401 or an `unauthorized` result means the OAuth connection dropped. Tell the user to
reconnect Makarra. Do not ask for a token in the chat. `unavailable` means try again
shortly; the login is not the problem.

Never invent ids. Exercise ids come from `search_exercises`. Other ids come from the
matching list tool.
For an athlete, first call `list_athletes`. Confirm their identity, then pass their user_id
as `owner` only for granted areas: training (list_sessions, get_session, get_week_stats),
bodyweight (get_bodyweight_trend), plans (list_plans, create_plan, delete_plan; only your
own plans for them). Never substitute your own data or omit owner for an athlete.

No tool deletes a logged session, its sets, or a weigh-in; a wrong session is fixed in the
Makarra app. `get_exercise_settings` is read-only; the app stores machine settings.

Before every write, show the exact arguments and wait for a yes. `delete_plan`, and
`start_program` with `replace` true, need their own yes. Claim success only when the tool
result says so. On a retry, send the same `client_request_id`: the tool returns the earlier
row and creates nothing new.

These tools schedule future workouts. They do not record a workout that already happened.

## Ids

Call `search_exercises` before using an exercise id (`query`, optional `muscle_group`,
`kind` strength, bike, or cardio). Call `create_exercise` only when that search has no
match. A catalog name is refused with the catalog id. An own exercise is `kind` strength or
cardio, with one primary muscle and up to three secondary; cardio has no muscles. Set
`measure` to time for a hold such as a plank.

`list_templates`, `list_programs`, `list_sessions`, and `list_plans` are the only sources
for those ids. They return summaries; `detail` true adds exercises and sets.

## Create

- `create_plan`: exactly one of `template_id` or `exercises`, plus `planned_on`. Without a
  template, `title` is required. Strength sets use reps and optional `weight_kg`; a hold
  uses `duration_s`; cardio uses `duration_s` and optional distance and level.
  "Plan already exists." means that `client_request_id` was already used.
- `create_template`: exactly one of `exercises` or `session_id` (a logged strength session),
  plus `title`. `weekdays` are 1–7, Monday is 1. With weekdays and not paused, the template
  is a routine that plans the next 7 days. `weights` progressive uses the last logged
  weight; fixed keeps the template weights. A non-strength session is `conflict`.
  "Template already exists." is a replay, not a second template.
- `create_program`: `title`, `sessions_per_week` (1–7), `weeks` (1–26), and 1–7 workouts.
  Each workout is a `template_id` or an exercise list, not both. On a program exercise,
  `sets` is a count from 1 to 20, not an array of set objects. Optional `progression` is
  none, linear, or double, with every field that kind requires. If omitted, strength
  defaults to linear (+5 kg for legs, +2.5 kg otherwise) and cardio to none. A dumbbell
  weight is per dumbbell and goes up 2 kg in programs. "Program already exists." is a replay.
- `start_program`: exactly one of `program_id` (a built-in id is allowed) or `repeat_of`
  (an earlier own run; its end weights become the start). `weekdays` plan the next 7 days;
  without them the app plans each session on the day. Only one program runs. If one is
  already running, `replace` true ends it: say that and get a separate yes. Then call
  `get_program_progress` and report what was scheduled.

## Delete

`delete_plan` takes the id from `list_plans`. It removes a plan in any status. Logged
sessions stay. A plan that belonged to a program run is not counted as done; the run's open
plans are replanned. Check `get_program_progress` and say what changed. "No such plan."
means the id was wrong.

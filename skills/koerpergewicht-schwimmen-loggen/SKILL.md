---
name: koerpergewicht-schwimmen-loggen
description: 'Log a weigh-in or a swim in Makarra, or show the bodyweight trend. Use for "Ich wiege 82,5 kg", "Log my swim", or "How has my weight changed?". Confirm before writing.'
---

# Log a weigh-in, a swim, or profile fields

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

No tool logs or deletes a finished strength session, its sets, or a weigh-in. Say so and
point to the Makarra app. `get_exercise_settings` is read-only; the app stores machine
settings.

Before every write, show the exact arguments and wait for a yes. `delete_plan`, and
`start_program` with `replace` true, need their own yes. Claim success only when the tool
result says so. On a retry, send the same `client_request_id`: the tool returns the earlier
row and creates nothing new.

Show the arguments and wait for a yes before `log_bodyweight`, `log_swim`, or
`update_profile`.

## Weigh-in

`log_bodyweight` takes `weight_kg` (30–300), `measured_on`, and optional `notes`. One entry
per day. A second entry that day is `conflict` and names the existing id. Nothing replaces
or deletes it. Ask for another day, or tell them to edit it in the app.

## Swim

`log_swim` needs `duration_min` (whole minutes, 1–600) and `performed_on`. Optional:
`distance_m` (0–100000), `pool_length_m` (10–100; 25 or 50 are the usual pools; omit or
null for open water), `kcal` (0–10000), `notes`, and `client_request_id`. Do not invent
calories or a pool length. "Swim already logged." means that `client_request_id` was
already used.

## Trend and profile

`get_bodyweight_trend` answers a question about how weight changed. `update_profile`
changes `display_name`, `height_cm` (100–250, null clears it), or `weekly_strength_target`
(1–14). Omitted fields stay as they are.

After a write, repeat the tool summary (value, date, id). After an error, repeat its code
and message and do not claim the entry was saved.

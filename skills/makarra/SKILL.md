---
name: makarra
description: Use Makarra's MCP tools to read or update the signed-in user's training log (sessions, exercises, plans, programs, bodyweight, swims). Use when the user asks about their workouts, progression, plans, programs, or weigh-ins in Makarra.
---

# Makarra training log

Makarra is the user's training log. The tools talk to `https://makarra.stammkneipe.dev/mcp`. Weights are kilograms, heights centimetres, swim durations minutes, other durations seconds. Dates are `YYYY-MM-DD` in Europe/Berlin.

## Before writing

1. Call `search_exercises` and reuse an existing exercise id. Call `create_exercise` only when that search finds nothing suitable.
2. Show the user what will be written and wait for a yes before any write tool. `delete_plan` is the only delete, and it is destructive.
3. Do not try to delete logged sessions, sets, or weigh-ins. Those tools do not exist.

## Which tool

- This week, a session, or the profile: `get_week_stats`, `list_sessions`, `get_session`, `get_profile`.
- One exercise over time: `search_exercises`, then `get_exercise_progression`, `get_personal_best`, or `get_progression`.
- Muscles or bodyweight: `get_muscle_volume`, `get_bodyweight_trend`. A new weigh-in is `log_bodyweight` (one per day).
- Plans, templates, programs: `list_plans`, `list_templates`, `list_programs`, `get_program_progress`. Creating them is `create_plan`, `create_template`, `create_program`. Starting one is `start_program`.
- A swim is `log_swim`. Profile text, height, or the weekly strength target is `update_profile`.

A read-only question stays on the read tools. A plausible answer is not a connection: the tool call has to happen.

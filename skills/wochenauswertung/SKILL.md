---
name: wochenauswertung
description: 'Review a Makarra training week: sessions, the weekly strength target, muscle volume, and progress. Use for "Wie war meine Woche?", "Did I hit my target?", or "Show this week''s training stats". Read only.'
---

# Weekly review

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

This skill only reads. Do not call a write tool.

1. Call `get_week_stats` for the span they asked about (`weeks` is 1–52, default 8). Weeks
   are ISO weeks, Monday–Sunday, Europe/Berlin. The result says how many weeks met the
   strength-session target.
2. Add a tool only when the question needs it:
   - `get_muscle_volume` for sets per muscle this week versus the recent average.
   - `list_sessions`, then `get_session`, for one workout. `type` is strength, bike, or swim.
     Page with `before` set to the oldest `performed_on` already seen. The list is a
     summary; `get_session` has the sets. Pass `detail` true only when you need every set.
   - `get_profile` for the weekly target, height, and latest weigh-in.
   - `get_bodyweight_trend` only if they asked about weight (`weeks` 1–104, default 26).
   - `list_plans` with inclusive `from` and `to`, and `get_program_progress`, for what was
     planned or which program is running (`run` is null when none is).
   - `get_progression`, `get_exercise_progression`, or `get_personal_best` for one lift.
     Pass the id from `search_exercises`.
3. Set `owner` only when they explicitly want a log someone shared with them.

Zero sessions is a real result. Say that, rather than filling the gap.

Reply with the sessions in the week they asked about, whether the target was met, and one
or two notable points from the tool results.

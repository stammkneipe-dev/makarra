// One English prompt for the Cursor, Claude Code, and ChatGPT plugins.
// `pluginPromptFindings` fails the guard when a committed copy drifts.

import { existsSync, readdirSync, readFileSync } from "node:fs";
import { join } from "node:path";

const FACTS = [
  "Makarra is a free fitness tracker for the signed-in user: strength workouts, bike rides,",
  "swims, bodyweight, plans, templates, and programs. Answer in the user's language. Report",
  "only numbers a tool returned. Dates are YYYY-MM-DD in Europe/Berlin; say which calendar",
  'date you resolved "today" to. Weights are kg, heights cm, swim time is minutes, and other',
  "durations are seconds.",
  "",
  "A 401 or an `unauthorized` result means the OAuth connection dropped. Tell the user to",
  "reconnect Makarra. Do not ask for a token in the chat. `unavailable` means try again",
  "shortly; the login is not the problem.",
  "",
  "Never invent ids. Exercise ids come from `search_exercises`. Other ids come from the",
  "matching list tool.",
  "For an athlete, first call `list_athletes`. Confirm their identity, then pass their user_id",
  "as `owner` only for granted areas: training (list_sessions, get_session, get_week_stats),",
  "bodyweight (get_bodyweight_trend), plans (list_plans, create_plan, delete_plan; only your",
  "own plans for them). Never substitute your own data or omit owner for an athlete.",
  "",
  "No tool deletes a logged session, its sets, or a weigh-in; a wrong session is fixed in the",
  "Makarra app. `get_exercise_settings` is read-only; the app stores machine settings.",
].join("\n");

const WRITES = [
  "Before every write, show the exact arguments and wait for a yes. `delete_plan`, and",
  "`start_program` with `replace` true, need their own yes. Claim success only when the tool",
  "result says so. On a retry, send the same `client_request_id`: the tool returns the earlier",
  "row and creates nothing new.",
].join("\n");

const WEEK = [
  "# Weekly review",
  "",
  FACTS,
  "",
  "This skill only reads. Do not call a write tool.",
  "",
  "1. Call `get_week_stats` for the span they asked about (`weeks` is 1–52, default 8). Weeks",
  "   are ISO weeks, Monday–Sunday, Europe/Berlin. The result says how many weeks met the",
  "   strength-session target.",
  "2. Add a tool only when the question needs it:",
  "   - `get_muscle_volume` for sets per muscle this week versus the recent average.",
  "   - `list_sessions`, then `get_session`, for one workout. `type` is strength, bike, or swim.",
  "     Page with `before` set to the oldest `performed_on` already seen. The list is a",
  "     summary; `get_session` has the sets. Pass `detail` true only when you need every set.",
  "   - `get_profile` for the weekly target, height, and latest weigh-in.",
  "   - `get_bodyweight_trend` only if they asked about weight (`weeks` 1–104, default 26).",
  "   - `list_plans` with inclusive `from` and `to`, and `get_program_progress`, for what was",
  "     planned or which program is running (`run` is null when none is).",
  "   - `get_progression`, `get_exercise_progression`, or `get_personal_best` for one lift.",
  "     Pass the id from `search_exercises`.",
  "3. Set `owner` only when they explicitly want a log someone shared with them.",
  "",
  "Zero sessions is a real result. Say that, rather than filling the gap.",
  "",
  "Reply with the sessions in the week they asked about, whether the target was met, and one",
  "or two notable points from the tool results.",
].join("\n");

const LOG = [
  "# Log a strength session, a weigh-in, a swim, or profile fields",
  "",
  FACTS,
  "",
  WRITES,
  "",
  "Show the arguments and wait for a yes before `log_strength_session`, `log_bodyweight`,",
  "`log_swim`, or `update_profile`.",
  "",
  "## Strength session",
  "",
  "`log_strength_session` records a workout that already happened: `performed_on` and",
  "`exercises`. Each exercise has an `exercise_id` from `search_exercises`, its `sets`, and",
  "optional `warmup_sets`, `notes`, and `superset`. A strength set has `reps` and `weight_kg`; a",
  "time exercise such as a plank has `duration_s`; a cardio exercise has `duration_s` with",
  "optional `distance_m` and `level`. The session takes optional `notes`,",
  "`client_request_id`, and `plan_id`.",
  "Show every exercise, its sets, and its weights before asking. With `plan_id` that plan is",
  "marked done and its program run advances, as in the app; without it the session is",
  "free-standing. A retry with the same `client_request_id` returns the earlier session. There",
  "is no delete tool: a wrong session is removed in the app.",
  "",
  "## Weigh-in",
  "",
  "`log_bodyweight` takes `weight_kg` (30–300), `measured_on`, and optional `notes`. One entry",
  "per day. A second entry that day is `conflict` and names the existing id. Nothing replaces",
  "or deletes it. Ask for another day, or tell them to edit it in the app.",
  "",
  "## Swim",
  "",
  "`log_swim` needs `duration_min` (whole minutes, 1–600) and `performed_on`. Optional:",
  "`distance_m` (0–100000), `pool_length_m` (10–100; 25 or 50 are the usual pools; omit or",
  "null for open water), `kcal` (0–10000), `notes`, and `client_request_id`. Do not invent",
  'calories or a pool length. "Swim already logged." means that `client_request_id` was',
  "already used.",
  "",
  "## Trend and profile",
  "",
  "`get_bodyweight_trend` answers a question about how weight changed. `update_profile`",
  "changes `display_name`, `height_cm` (100–250, null clears it), or `weekly_strength_target`",
  "(1–14). Omitted fields stay as they are.",
  "",
  "After a write, repeat the tool summary (value, date, id). After an error, repeat its code",
  "and message and do not claim the entry was saved.",
].join("\n");

const PLAN = [
  "# Plans, templates, and programs",
  "",
  FACTS,
  "",
  WRITES,
  "",
  "These tools schedule future workouts. They do not record a workout that already happened.",
  "",
  "## Ids",
  "",
  "Call `search_exercises` before using an exercise id (`query`, optional `muscle_group`,",
  "`kind` strength, bike, or cardio). Call `create_exercise` only when that search has no",
  "match. A catalog name is refused with the catalog id. An own exercise is `kind` strength or",
  "cardio, with one primary muscle and up to three secondary; cardio has no muscles. Set",
  "`measure` to time for a hold such as a plank.",
  "",
  "`list_templates`, `list_programs`, `list_sessions`, and `list_plans` are the only sources",
  "for those ids. They return summaries; `detail` true adds exercises and sets.",
  "",
  "## Create",
  "",
  "- `create_plan`: exactly one of `template_id` or `exercises`, plus `planned_on`. Without a",
  "  template, `title` is required. Strength sets use reps and optional `weight_kg`; a hold",
  "  uses `duration_s`; cardio uses `duration_s` and optional distance and level.",
  '  "Plan already exists." means that `client_request_id` was already used.',
  "- `create_template`: exactly one of `exercises` or `session_id` (a logged strength session),",
  "  plus `title`. `weekdays` are 1–7, Monday is 1. With weekdays and not paused, the template",
  "  is a routine that plans the next 7 days. `weights` progressive uses the last logged",
  "  weight; fixed keeps the template weights. A non-strength session is `conflict`.",
  '  "Template already exists." is a replay, not a second template.',
  "- `create_program`: `title`, `sessions_per_week` (1–7), `weeks` (1–26), and 1–7 workouts.",
  "  Each workout is a `template_id` or an exercise list, not both. On a program exercise,",
  "  `sets` is a count from 1 to 20, not an array of set objects. Optional `progression` is",
  "  none, linear, or double, with every field that kind requires. If omitted, strength",
  "  defaults to linear (+5 kg for legs, +2.5 kg otherwise) and cardio to none. A dumbbell",
  '  weight is per dumbbell and goes up 2 kg in programs. "Program already exists." is a replay.',
  "- `start_program`: exactly one of `program_id` (a built-in id is allowed) or `repeat_of`",
  "  (an earlier own run; its end weights become the start). `weekdays` plan the next 7 days;",
  "  without them the app plans each session on the day. Only one program runs. If one is",
  "  already running, `replace` true ends it: say that and get a separate yes. Then call",
  "  `get_program_progress` and report what was scheduled.",
  "",
  "## Delete",
  "",
  "`delete_plan` takes the id from `list_plans`. It removes a plan in any status. Logged",
  "sessions stay. A plan that belonged to a program run is not counted as done; the run's open",
  'plans are replanned. Check `get_program_progress` and say what changed. "No such plan."',
  "means the id was wrong.",
].join("\n");

const WEEK_DESCRIPTION =
  'Review a Makarra training week: sessions, the weekly strength target, muscle volume, and progress. Use for "Wie war meine Woche?", "Did I hit my target?", or "Show this week\'s training stats". Read only.';

const LOG_DESCRIPTION =
  'Log a strength session, a weigh-in, or a swim in Makarra, or show the bodyweight trend. Use for "Log this workout", "Ich wiege 82,5 kg", "Log my swim", or "How has my weight changed?". Confirm before writing.';

const PLAN_DESCRIPTION =
  'Create or delete a Makarra plan, template, or program. Use for "Plan a workout for Tuesday", "Make a template from that session", "Start my program", or "Delete that plan". Confirm before writing.';

interface SkillCopy {
  readonly path: string;
  readonly name: string;
  readonly description: string;
  readonly body: string;
}

const COPIES: readonly SkillCopy[] = [
  {
    path: "skills/wochenauswertung/SKILL.md",
    name: "wochenauswertung",
    description: WEEK_DESCRIPTION,
    body: WEEK,
  },
  {
    path: "claude-plugin/skills/wochenauswertung/SKILL.md",
    name: "wochenauswertung",
    description: WEEK_DESCRIPTION,
    body: WEEK,
  },
  {
    path: "plugins/chatgpt/skills/wochenanalyse/SKILL.md",
    name: "wochenanalyse",
    description: WEEK_DESCRIPTION,
    body: WEEK,
  },
  {
    path: "skills/koerpergewicht-schwimmen-loggen/SKILL.md",
    name: "koerpergewicht-schwimmen-loggen",
    description: LOG_DESCRIPTION,
    body: LOG,
  },
  {
    path: "claude-plugin/skills/koerpergewicht-schwimmen-loggen/SKILL.md",
    name: "koerpergewicht-schwimmen-loggen",
    description: LOG_DESCRIPTION,
    body: LOG,
  },
  {
    path: "plugins/chatgpt/skills/logging/SKILL.md",
    name: "logging",
    description: LOG_DESCRIPTION,
    body: LOG,
  },
  {
    path: "skills/plan-und-programm-erstellen/SKILL.md",
    name: "plan-und-programm-erstellen",
    description: PLAN_DESCRIPTION,
    body: PLAN,
  },
  {
    path: "claude-plugin/skills/plan-und-programm-erstellen/SKILL.md",
    name: "plan-und-programm-erstellen",
    description: PLAN_DESCRIPTION,
    body: PLAN,
  },
  {
    path: "plugins/chatgpt/skills/planung/SKILL.md",
    name: "planung",
    description: PLAN_DESCRIPTION,
    body: PLAN,
  },
];

/** Arguments that are not tools. A backticked snake_case word outside this set must be a real tool. */
const PARAMETERS = new Set([
  "before",
  "client_request_id",
  "deload_week",
  "display_name",
  "distance_m",
  "duration_min",
  "duration_s",
  "exercise_id",
  "from",
  "height_cm",
  "kind",
  "measured_on",
  "muscle_group",
  "performed_on",
  "planned_on",
  "plan_id",
  "pool_length_m",
  "program_id",
  "query",
  "repeat_of",
  "rest_seconds",
  "run_id",
  "session_id",
  "sessions_per_week",
  "start_weights",
  "template_id",
  "warmup_sets",
  "weekly_strength_target",
  "weight_kg",
  "weights",
]);

function yamlString(value: string): string {
  return "'" + value.replaceAll("'", "''") + "'";
}

function skillFile(copy: Readonly<SkillCopy>): string {
  return (
    "---\nname: " +
    copy.name +
    "\ndescription: " +
    yamlString(copy.description) +
    "\n---\n\n" +
    copy.body +
    "\n"
  );
}

const TOOL_NAME = /name: "([a-z][a-z0-9_]*)"/gu;
const TICKED = /`([a-z][a-z0-9_]*)`/gu;

function toolNames(root: string): ReadonlySet<string> {
  const names = new Set<string>();
  const directory = join(root, "src", "mcp");

  for (const entry of readdirSync(directory)) {
    if (!entry.endsWith(".ts")) continue;

    const source = readFileSync(join(directory, entry), "utf8");

    for (const match of source.matchAll(TOOL_NAME)) {
      const name = match[1];

      if (name !== undefined && name.includes("_")) names.add(name);
    }
  }

  return names;
}

function inventedTools(text: string, tools: ReadonlySet<string>): readonly string[] {
  const invented: string[] = [];

  for (const match of text.matchAll(TICKED)) {
    const name = match[1];

    if (name === undefined || !name.includes("_")) continue;

    if (!tools.has(name) && !PARAMETERS.has(name)) invented.push(name);
  }

  return invented;
}

export function expectedPluginFiles(): readonly { readonly path: string; readonly text: string }[] {
  return COPIES.map((copy) => ({ path: copy.path, text: skillFile(copy) }));
}

/** Problems with the committed plugin prompts. Empty means the copies match this file. */
export function pluginPromptFindings(root: string): readonly string[] {
  const findings: string[] = [];
  const tools = toolNames(root);

  for (const copy of expectedPluginFiles()) {
    const path = join(root, copy.path);
    const expected = copy.text;

    if (!existsSync(path)) {
      findings.push(copy.path + ": missing; regenerate from scripts/plugin-prompts.ts");
      continue;
    }

    if (readFileSync(path, "utf8") !== expected)
      findings.push(copy.path + ": drifted from scripts/plugin-prompts.ts");

    for (const name of inventedTools(expected, tools))
      findings.push(copy.path + ": unknown tool `" + name + "`");
  }

  return findings;
}

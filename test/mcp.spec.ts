import { describe, expect, it } from "vitest";
import { z } from "zod";

import { rowCount } from "./auth-flow";
import { callTool, initialize, listTools, mcpPost, structured, toolErrorCode } from "./mcp-flow";
import { createPlan, PlanSchema } from "./plan-flow";
import { createStrength, GLOBAL_EXERCISE_ID, userToken } from "./training-flow";

const TOOLS_LIST = '{"jsonrpc":"2.0","id":1,"method":"tools/list"}';

const READ_TOOLS = [
  "get_profile",
  "search_exercises",
  "list_sessions",
  "get_session",
  "get_exercise_progression",
  "get_personal_best",
  "get_week_stats",
  "get_progression",
  "get_bodyweight_trend",
  "get_muscle_volume",
  "list_plans",
  "list_athletes",
  "list_gyms",
  "list_templates",
  "list_programs",
  "list_ready_workouts",
  "get_program_progress",
  "get_exercise_settings",
  "preview_plan_series",
];

const WRITE_TOOLS = [
  "create_plan",
  "create_schedule",
  "edit_plan",
  "delete_plan",
  "start_plan",
  "cancel_plan",
  "patch_plan",
  "apply_plan_series",
  "create_template",
  "log_bodyweight",
  "update_profile",
  "log_swim",
  "log_strength_session",
  "start_program",
  "create_program",
  "create_exercise",
  "update_gym",
];

const SessionDatesSchema = z.object({
  sessions: z.array(z.object({ performed_on: z.string() })),
});

describe("mcp auth", () => {
  it("answers 401 with a challenge naming the protected resource metadata", async () => {
    const response = await mcpPost(undefined, TOOLS_LIST);

    expect(response.status).toBe(401);
    expect(response.headers.get("www-authenticate")).toBe(
      'Bearer realm="OAuth", resource_metadata="http://localhost:8787/.well-known/oauth-protected-resource/mcp"',
    );
  });

  it("refuses an unknown ft_ token", async () => {
    const response = await mcpPost("ft_" + "a".repeat(43), TOOLS_LIST);

    expect(response.status).toBe(401);
    expect(response.headers.get("www-authenticate")).toContain('error="invalid_token"');
  });

  it("refuses a page on a foreign origin", async () => {
    const token = await userToken("mcp-origin");
    const response = await mcpPost(token, TOOLS_LIST, { origin: "https://evil.example" });

    expect(response.status).toBe(403);
  });
});

describe("mcp protocol", () => {
  it("initializes with an ft_ token", async () => {
    const init = await initialize(await userToken("mcp-init"));

    expect(init.serverInfo.name).toBe("makarra");
    expect(init.capabilities.tools).toBeDefined();
  });

  it("lists every read and write tool with its hints", async () => {
    const { tools } = await listTools(await userToken("mcp-list"));
    const hints = new Map(tools.map((tool) => [tool.name, tool.annotations]));

    expect([...hints.keys()].toSorted()).toEqual([...READ_TOOLS, ...WRITE_TOOLS].toSorted());
    expect(READ_TOOLS.map((name) => hints.get(name)?.readOnlyHint)).toEqual(
      READ_TOOLS.map(() => true),
    );
    expect(WRITE_TOOLS.map((name) => hints.get(name)?.readOnlyHint)).toEqual(
      WRITE_TOOLS.map(() => false),
    );
    expect(hints.get("delete_plan")?.destructiveHint).toBe(true);
    expect(hints.get("create_plan")?.destructiveHint).toBe(false);
    expect(hints.get("create_exercise")?.destructiveHint).toBe(false);
  });
});

describe("mcp read tools", () => {
  it("pages the token user's sessions", async () => {
    const token = await userToken("mcp-sessions");

    await createStrength(token, "2026-11-01");
    await createStrength(token, "2026-11-08");

    const first = await callTool(token, "list_sessions", '{"limit":1}');
    const next = await structured(token, "list_sessions", '{"limit":5,"before":"2026-11-08"}');

    expect(first.content[0]?.text).toBe("1 session, oldest 2026-11-08.");
    expect(SessionDatesSchema.parse(next).sessions).toEqual([{ performed_on: "2026-11-01" }]);
  });

  it("reads week stats against the profile target", async () => {
    const token = await userToken("mcp-weeks");

    const stats = z
      .object({ target: z.number(), weeks: z.array(z.object({ met_target: z.boolean() })) })
      .parse(await structured(token, "get_week_stats", '{"weeks":2}'));

    expect(stats.target).toBe(2);
    expect(stats.weeks).toHaveLength(2);
  });

  it("does not read another user's session", async () => {
    const owner = await userToken("mcp-iso-a");
    const other = await userToken("mcp-iso-b");
    const args = JSON.stringify({ id: (await createStrength(owner, "2026-11-02")).id });

    expect(await toolErrorCode(owner, "get_session", args)).toBe("ok");
    expect(await toolErrorCode(other, "get_session", args)).toBe("not_found");
  });

  it("finds a catalog exercise by part of its name", async () => {
    const token = await userToken("mcp-search");
    const found = await structured(token, "search_exercises", '{"query":"squat"}');

    expect(JSON.stringify(found)).toContain(GLOBAL_EXERCISE_ID);
  });
});

describe("mcp log_bodyweight", () => {
  it("writes the weigh-in to D1", async () => {
    const token = await userToken("mcp-weigh");

    const logged = await callTool(
      token,
      "log_bodyweight",
      '{"measured_on":"2026-11-20","weight_kg":81.4}',
    );

    const sql =
      "SELECT count(*) AS n FROM bodyweight WHERE measured_on = '2026-11-20' AND weight_kg = ?1";

    expect(logged.content[0]?.text).toBe("Logged 81.4 kg on 2026-11-20.");
    expect(await rowCount(sql, "81.4")).toBe(1);
  });

  it("refuses a second weigh-in on the same day", async () => {
    const token = await userToken("mcp-weigh-twice");
    const args = '{"measured_on":"2026-11-21","weight_kg":80}';

    expect(await toolErrorCode(token, "log_bodyweight", args)).toBe("ok");
    expect(await toolErrorCode(token, "log_bodyweight", args)).toBe("conflict");
  });
});

describe("mcp create_plan", () => {
  it("stores a plan from an exercise list with the REST defaults", async () => {
    const token = await userToken("mcp-plan");

    const args = JSON.stringify({
      planned_on: "2026-12-10",
      title: "Beine",
      exercises: [{ exercise_id: GLOBAL_EXERCISE_ID, sets: [{ reps: 5, weight_kg: 100 }] }],
    });

    const plan = PlanSchema.parse(await structured(token, "create_plan", args));

    expect(plan.exercises[0]?.sets[0]?.rest_seconds).toBe(120);
    expect(await rowCount("SELECT count(*) AS n FROM plans WHERE id = ?1", plan.id)).toBe(1);
  });

  it("refuses an unknown exercise like POST /api/plans", async () => {
    const token = await userToken("mcp-plan-unknown");

    const args = JSON.stringify({
      planned_on: "2026-12-11",
      title: "X",
      exercises: [{ exercise_id: "nope", sets: [{ reps: 5 }] }],
    });

    expect(await toolErrorCode(token, "create_plan", args)).toBe("not_found");
  });

  it("plans from a template made from a session", async () => {
    const token = await userToken("mcp-template");
    const session = await createStrength(token, "2026-11-03");
    const templateArgs = JSON.stringify({ title: "Wie letztes Mal", session_id: session.id });

    const template = z
      .object({ id: z.string() })
      .parse(await structured(token, "create_template", templateArgs));

    const planArgs = JSON.stringify({ planned_on: "2026-12-12", template_id: template.id });
    const plan = PlanSchema.parse(await structured(token, "create_plan", planArgs));

    expect(plan.title).toBe("Wie letztes Mal");
    expect(plan.exercises[0]?.sets.map((set) => set.weight_kg)).toEqual([60, 70]);
  });
});

describe("mcp delete_plan", () => {
  it("leaves another user's plan alone", async () => {
    const owner = await userToken("mcp-del-a");
    const plan = await createPlan(owner, "2026-12-14");
    const args = JSON.stringify({ id: plan.id });

    expect(await toolErrorCode(await userToken("mcp-del-b"), "delete_plan", args)).toBe(
      "not_found",
    );
    expect(await rowCount("SELECT count(*) AS n FROM plans WHERE id = ?1", plan.id)).toBe(1);
  });

  it("deletes the token user's own plan", async () => {
    const owner = await userToken("mcp-del-own");
    const plan = await createPlan(owner, "2026-12-15");

    expect(await toolErrorCode(owner, "delete_plan", JSON.stringify({ id: plan.id }))).toBe("ok");
    expect(await rowCount("SELECT count(*) AS n FROM plans WHERE id = ?1", plan.id)).toBe(0);
  });
});

describe("mcp muscle volume", () => {
  it("reads muscle volume with every taxonomy muscle in the summary", async () => {
    const token = await userToken("mcp-muscles");

    const volume = z
      .object({ weeks: z.array(z.unknown()), summary: z.array(z.object({ muscle: z.string() })) })
      .parse(await structured(token, "get_muscle_volume", '{"weeks":3}'));

    expect(volume.weeks).toHaveLength(3);
    expect(volume.summary).toHaveLength(11);
  });
});

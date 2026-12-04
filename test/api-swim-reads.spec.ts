import { env } from "cloudflare:workers";
import { describe, expect, it } from "vitest";

import { swimPace } from "../src/domain/swim";
import { rowCount, userIdOf } from "./auth-flow";
import { callTool, structured } from "./mcp-flow";
import { createPlan } from "./plan-flow";
import { getAt, WeeksSchema } from "./read-flow";
import { createSwim, rerunSwimMigration, trainingCounts, typesOf, TypesSchema } from "./swim-flow";
import {
  createBike,
  createStrength,
  send,
  sessionDates,
  SwimSchema,
  userToken,
} from "./training-flow";

/** Wednesday 2026-12-02, 12:00 Berlin. */
const WEDNESDAY = Date.UTC(2026, 11, 2, 11);

const EMPTY_WEEK = { strength_sessions: 0, bike_sessions: 0, met_target: false };

describe("swim in mixed lists (ADR-017)", () => {
  it("leaves swims out of an old client's list and serves them on include or type", async () => {
    const token = await userToken("swim-lists");

    await createStrength(token, "2026-12-01");
    await createBike(token, "2026-12-02");
    await createSwim(token, "2026-12-03");

    expect(await typesOf(token, "")).toEqual(["bike", "strength"]);
    expect(await typesOf(token, "?type=bike")).toEqual(["bike"]);
    expect(await typesOf(token, "?include=swim")).toEqual(["swim", "bike", "strength"]);
    expect(await typesOf(token, "?type=swim")).toEqual(["swim"]);
    expect(await typesOf(token, "?type=strength&include=swim")).toEqual(["strength"]);
    expect(await sessionDates(token, "?limit=1")).toEqual(["2026-12-02"]);
    expect((await send(token, "GET", "/api/sessions?include=run")).status).toBe(400);
  });

  it("gives MCP list_sessions every type and filters swim", async () => {
    const token = await userToken("swim-mcp-list");

    await createStrength(token, "2026-12-01");
    await createSwim(token, "2026-12-03");

    const all = TypesSchema.parse(await structured(token, "list_sessions", "{}"));
    const swims = TypesSchema.parse(await structured(token, "list_sessions", '{"type":"swim"}'));

    expect(all.sessions.map((session) => session.type)).toEqual(["swim", "strength"]);
    expect(swims.sessions.map((session) => session.type)).toEqual(["swim"]);
  });
});

describe("swim week stats", () => {
  it("adds swim fields without touching the strength target", async () => {
    const token = await userToken("swim-weeks");

    await createStrength(token, "2026-11-30");
    await createSwim(token, "2026-12-01", { distance_m: 1500, pool_length_m: 25 });
    await createSwim(token, "2026-12-02", { duration_min: 25 });
    await createSwim(token, "2026-11-24", { distance_m: 800 });

    const response = await getAt(WEDNESDAY, token, "/api/stats/weeks?weeks=2&target=1");

    expect(response.status).toBe(200);
    expect(WeeksSchema.parse(await response.json()).weeks).toEqual([
      {
        ...EMPTY_WEEK,
        week_start: "2026-11-23",
        week_end: "2026-11-29",
        swim_sessions: 1,
        swim_minutes: 40,
        swim_distance_m: 800,
      },
      {
        ...EMPTY_WEEK,
        week_start: "2026-11-30",
        week_end: "2026-12-06",
        strength_sessions: 1,
        swim_sessions: 2,
        swim_minutes: 65,
        swim_distance_m: 1500,
        met_target: true,
      },
    ]);
  });
});

describe("swim pace", () => {
  it("is minutes per 100 m, rounded to the second", () => {
    expect(swimPace(30, 1500)).toBe("2:00");
    expect(swimPace(25, 1200)).toBe("2:05");
    expect(swimPace(1, 1000)).toBe("0:06");
    expect(swimPace(40, null)).toBeNull();
    expect(swimPace(40, 0)).toBeNull();
  });
});

const LOG_SWIM = JSON.stringify({
  performed_on: "2026-12-01",
  duration_min: 25,
  distance_m: 1200,
  pool_length_m: 50,
  client_request_id: "agent-swim",
});

describe("mcp log_swim", () => {
  it("logs a swim with pace in the summary and replays a request id", async () => {
    const token = await userToken("swim-mcp-log");
    const logged = await callTool(token, "log_swim", LOG_SWIM);

    expect(logged.isError).toBeUndefined();
    expect(logged.content[0]?.text).toBe("Logged a swim on 2026-12-01, 2:05 /100 m.");
    expect(SwimSchema.parse(logged.structuredContent)).toMatchObject({
      distance_m: 1200,
      pool_length_m: 50,
    });

    const replay = await callTool(token, "log_swim", LOG_SWIM);
    const sql = "SELECT count(*) AS n FROM sessions_data WHERE client_request_id = ?1";

    expect(replay.content[0]?.text).toBe("Swim already logged.");
    expect(await rowCount(sql, "agent-swim")).toBe(1);
    expect((await callTool(token, "log_swim", '{"performed_on":"2026-12-01"}')).isError).toBe(true);
  });
});

describe("migration 0020", () => {
  it("keeps sessions, entries, sets, and plan links through the rebuild", async () => {
    const token = await userToken("swim-migration");
    const userId = await userIdOf("swim-migration");
    const strength = await createStrength(token, "2026-12-01");

    await createBike(token, "2026-12-02");
    await createSwim(token, "2026-12-03", { distance_m: 1000, pool_length_m: 25 });

    const plan = await createPlan(token, "2026-12-01");
    const link = JSON.stringify({ status: "done", session_id: strength.id });

    expect((await send(token, "PATCH", "/api/plans/" + plan.id, link)).status).toBe(200);

    const before = await trainingCounts(userId);

    expect(before).toEqual({ sessions: 3, entries: 1, sets: 2, linked: 1 });

    await rerunSwimMigration();

    expect(await trainingCounts(userId)).toEqual(before);
    expect((await env.DB.prepare("PRAGMA foreign_key_check").all()).results).toEqual([]);
    expect(await typesOf(token, "?include=swim")).toEqual(["swim", "bike", "strength"]);
  });
});

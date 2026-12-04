import { describe, expect, it } from "vitest";

import { rowCount } from "./auth-flow";
import { createSwim } from "./swim-flow";
import { createBike, createStrength, failure, send, SwimSchema, userToken } from "./training-flow";

const VALIDATION = { status: 400, code: "validation" };
const CONFLICT = { status: 409, code: "conflict" };

const SWIM = { type: "swim", performed_on: "2026-12-01", duration_min: 30 };

const REFUSED_BODIES: readonly (readonly [string, string])[] = [
  ["bike distance", JSON.stringify({ ...SWIM, distance_km: 1.5 })],
  ["exercises", JSON.stringify({ ...SWIM, exercises: [] })],
  ["no duration", JSON.stringify({ type: "swim", performed_on: "2026-12-01" })],
  ["fractional meters", JSON.stringify({ ...SWIM, distance_m: 1500.5 })],
  ["a 5 m pool", JSON.stringify({ ...SWIM, pool_length_m: 5 })],
  ["swim meters on a ride", JSON.stringify({ ...SWIM, type: "bike", distance_m: 100 })],
];

describe("swim create", () => {
  it("creates a pool swim and an open-water swim", async () => {
    const token = await userToken("swim-create");

    const pool = await createSwim(token, "2026-12-01", {
      distance_m: 1500,
      pool_length_m: 25,
      kcal: 380,
      client_request_id: "hk-pool",
    });

    expect(pool).toMatchObject({
      type: "swim",
      duration_min: 40,
      distance_m: 1500,
      pool_length_m: 25,
      kcal: 380,
      client_request_id: "hk-pool",
    });

    const open = await createSwim(token, "2026-12-02", { distance_m: 2000 });

    expect(open.pool_length_m).toBeNull();
    expect(open.kcal).toBeNull();
  });

  it("replays a repeated client_request_id once", async () => {
    const token = await userToken("swim-replay");
    const body = JSON.stringify({ ...SWIM, client_request_id: "hk-same" });

    expect((await send(token, "POST", "/api/sessions", body)).status).toBe(201);

    const replay = await send(token, "POST", "/api/sessions", body);

    expect(replay.status).toBe(200);
    expect(replay.headers.get("X-Idempotent-Replay")).toBe("true");

    const sql = "SELECT count(*) AS n FROM sessions_data WHERE client_request_id = ?1";

    expect(await rowCount(sql, "hk-same")).toBe(1);
  });

  it.each(REFUSED_BODIES)("refuses %s", async (_name, body) => {
    const token = await userToken("swim-refuse");

    expect(await failure(token, "POST", "/api/sessions", body)).toEqual(VALIDATION);
  });
});

describe("swim patch", () => {
  it("patches swim fields and clears the pool", async () => {
    const token = await userToken("swim-patch");
    const swim = await createSwim(token, "2026-12-01", { distance_m: 1000, pool_length_m: 25 });
    const patch = JSON.stringify({ distance_m: 1200, pool_length_m: null, notes: "See" });
    const patched = await send(token, "PATCH", "/api/sessions/" + swim.id, patch);

    expect(patched.status).toBe(200);
    expect(SwimSchema.parse(await patched.json())).toMatchObject({
      distance_m: 1200,
      pool_length_m: null,
      notes: "See",
      duration_min: 40,
    });

    const bikeField = JSON.stringify({ distance_km: 2 });

    expect(await failure(token, "PATCH", "/api/sessions/" + swim.id, bikeField)).toEqual(
      VALIDATION,
    );
  });

  it("refuses swim fields on a ride and a strength session", async () => {
    const token = await userToken("swim-patch-other");
    const ride = await createBike(token, "2026-12-01");
    const strength = await createStrength(token, "2026-12-01");
    const pool = JSON.stringify({ pool_length_m: 50 });
    const meters = JSON.stringify({ distance_m: 50 });

    expect(await failure(token, "PATCH", "/api/sessions/" + ride.id, pool)).toEqual(VALIDATION);
    expect(await failure(token, "PATCH", "/api/sessions/" + strength.id, meters)).toEqual(
      VALIDATION,
    );
  });
});

describe("swim delete", () => {
  it("deletes a swim and refuses exercises and templates on it", async () => {
    const token = await userToken("swim-delete");
    const swim = await createSwim(token, "2026-12-01");
    const path = "/api/sessions/" + swim.id;

    const entry = JSON.stringify({
      exercise_id: "barbell-squat",
      sets: [{ reps: 5, weight_kg: 60 }],
    });

    expect(await failure(token, "POST", path + "/exercises", entry)).toEqual(CONFLICT);
    expect(await failure(token, "POST", path + "/template", '{"title":"Bahnen"}')).toEqual(
      CONFLICT,
    );
    expect((await send(token, "DELETE", path)).status).toBe(200);
    expect((await send(token, "GET", path)).status).toBe(404);
  });
});

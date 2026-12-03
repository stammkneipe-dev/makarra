import { describe, expect, it } from "vitest";
import { z } from "zod";
import { rowCount } from "./auth-flow";
import {
  BikeSchema,
  createBike,
  createExercise,
  createStrength,
  DeletedSchema,
  EntrySchema,
  ExerciseSchema,
  exerciseIds,
  failure,
  GLOBAL_EXERCISE_ID,
  itemRequests,
  send,
  sessionDates,
  SetSchema,
  StrengthSchema,
  userToken,
} from "./training-flow";

const CONFLICT = { status: 409, code: "conflict" };
const VALIDATION = { status: 400, code: "validation" };

describe("exercises api", () => {
  it("lists, creates, reads, patches, and deletes an own exercise", async () => {
    const token = await userToken("ex-crud");
    const exercise = await createExercise(token);
    expect(exercise.video_url).toBe("https://example.com/row");
    expect(await exerciseIds(token)).toEqual(
      expect.arrayContaining([GLOBAL_EXERCISE_ID, exercise.id]),
    );

    const path = "/api/exercises/" + exercise.id;
    const read = await send(token, "GET", path);
    expect(read.status).toBe(200);
    expect(ExerciseSchema.parse(await read.json()).name).toBe("Eigenes Kabelrudern");

    const patch = JSON.stringify({ name: "Seated Cable Row", video_url: null });
    const patched = await send(token, "PATCH", path, patch);
    expect(patched.status).toBe(200);
    expect(ExerciseSchema.parse(await patched.json())).toMatchObject({
      name: "Seated Cable Row",
      video_url: null,
    });

    const deleted = await send(token, "DELETE", path);
    expect(deleted.status).toBe(200);
    expect(DeletedSchema.parse(await deleted.json()).id).toBe(exercise.id);
    expect((await send(token, "GET", path)).status).toBe(404);
  });
});

describe("global exercises", () => {
  it("reads a global exercise but answers 409 when writing it", async () => {
    const token = await userToken("ex-global");
    const path = "/api/exercises/" + GLOBAL_EXERCISE_ID;
    const read = await send(token, "GET", path);
    expect(read.status).toBe(200);
    expect(ExerciseSchema.parse(await read.json()).user_id).toBeNull();

    expect(await failure(token, "PATCH", path, JSON.stringify({ name: "Mine" }))).toEqual(CONFLICT);
    expect(await failure(token, "DELETE", path)).toEqual(CONFLICT);

    const taken = { id: GLOBAL_EXERCISE_ID, name: "X", muscle_group: "legs", kind: "strength" };
    expect(await failure(token, "POST", "/api/exercises", JSON.stringify(taken))).toEqual(CONFLICT);
  });
});

describe("used exercises", () => {
  it("answers 409 when deleting an exercise that is still used", async () => {
    const token = await userToken("ex-used");
    const exercise = await createExercise(token);
    const entry = { exercise_id: exercise.id, sets: [{ reps: 10, weight_kg: 40 }] };
    const body = { type: "strength", performed_on: "2026-11-02", exercises: [entry] };
    expect((await send(token, "POST", "/api/sessions", JSON.stringify(body))).status).toBe(201);

    expect(await failure(token, "DELETE", "/api/exercises/" + exercise.id)).toEqual(CONFLICT);
    expect(await rowCount("SELECT count(*) AS n FROM exercises WHERE id = ?1", exercise.id)).toBe(
      1,
    );
  });

  it("rejects an invalid exercise body and an unknown token", async () => {
    const token = await userToken("ex-invalid");
    const body = JSON.stringify({ name: "", muscle_group: "legs", kind: "strength" });
    expect(await failure(token, "POST", "/api/exercises", body)).toEqual(VALIDATION);
    expect((await send("ft_" + "a".repeat(43), "GET", "/api/exercises")).status).toBe(401);
  });
});

describe("session create", () => {
  it("creates a strength session with exercises and a bike session without them", async () => {
    const token = await userToken("se-create");
    const strength = await createStrength(token, "2026-11-03");
    expect(strength.exercises[0]?.exercise_name).toBe("Barbell Squat");
    expect(strength.exercises[0]?.sets.map((set) => set.set_number)).toEqual([1, 2]);

    const ride = await createBike(token, "2026-11-04");
    expect(ride.duration_min).toBe(45);
    expect(ride.distance_km).toBeNull();
  });
});

describe("session idempotency", () => {
  it("inserts once for a repeated client_request_id and marks the replay", async () => {
    const token = await userToken("se-replay");
    const requestId = "ride-2026-11-05";

    const body = {
      type: "bike",
      performed_on: "2026-11-05",
      duration_min: 30,
      client_request_id: requestId,
    };

    const first = await send(token, "POST", "/api/sessions", JSON.stringify(body));
    expect(first.status).toBe(201);
    expect(first.headers.get("X-Idempotent-Replay")).toBeNull();
    const original = BikeSchema.parse(await first.json());

    const replay = await send(token, "POST", "/api/sessions", JSON.stringify(body));
    expect(replay.status).toBe(200);
    expect(replay.headers.get("X-Idempotent-Replay")).toBe("true");
    expect(BikeSchema.parse(await replay.json()).id).toBe(original.id);

    const sql = "SELECT count(*) AS n FROM sessions_data WHERE client_request_id = ?1";
    expect(await rowCount(sql, requestId)).toBe(1);
  });

  it("rejects duration_min on a strength session with 400", async () => {
    const token = await userToken("se-duration");
    const body = JSON.stringify({ type: "strength", performed_on: "2026-11-06", duration_min: 60 });
    expect(await failure(token, "POST", "/api/sessions", body)).toEqual(VALIDATION);

    const session = await createStrength(token, "2026-11-06");
    const patch = JSON.stringify({ duration_min: 60 });
    expect(await failure(token, "PATCH", "/api/sessions/" + session.id, patch)).toEqual(VALIDATION);
  });
});

describe("session list", () => {
  it("lists newest first with type and before filters", async () => {
    const token = await userToken("se-list");
    await createStrength(token, "2026-10-01");
    await createStrength(token, "2026-10-03");
    await createBike(token, "2026-10-02");

    expect(await sessionDates(token, "")).toEqual(["2026-10-03", "2026-10-02", "2026-10-01"]);
    expect(await sessionDates(token, "?type=strength&before=2026-10-03&limit=5")).toEqual([
      "2026-10-01",
    ]);
    expect(await sessionDates(token, "?type=bike")).toEqual(["2026-10-02"]);
  });
});

describe("session item", () => {
  it("reads, patches, and deletes a session", async () => {
    const token = await userToken("se-item");
    const session = await createStrength(token, "2026-11-07");
    const path = "/api/sessions/" + session.id;
    const read = await send(token, "GET", path);
    expect(read.status).toBe(200);
    expect(StrengthSchema.parse(await read.json()).exercises).toHaveLength(1);

    const patched = await send(
      token,
      "PATCH",
      path,
      JSON.stringify({ notes: "Beine", performed_on: "2026-11-08" }),
    );

    expect(patched.status).toBe(200);
    expect(StrengthSchema.parse(await patched.json())).toMatchObject({
      notes: "Beine",
      performed_on: "2026-11-08",
    });

    const deleted = await send(token, "DELETE", path);
    expect(deleted.status).toBe(200);
    expect(DeletedSchema.parse(await deleted.json()).deleted).toBe(true);

    const sql = "SELECT count(*) AS n FROM session_exercises WHERE session_id = ?1";
    expect(await rowCount(sql, session.id)).toBe(0);
  });
});

describe("session entries", () => {
  it("adds, patches, and deletes an exercise entry", async () => {
    const token = await userToken("en-crud");
    const session = await createStrength(token, "2026-11-09");
    const entryBody = { exercise_id: GLOBAL_EXERCISE_ID, sets: [{ reps: 5, weight_kg: 80 }] };

    const added = await send(
      token,
      "POST",
      "/api/sessions/" + session.id + "/exercises",
      JSON.stringify(entryBody),
    );

    expect(added.status).toBe(201);
    const entry = EntrySchema.parse(await added.json());
    expect(entry.position).toBe(2);

    const path = "/api/session-exercises/" + entry.id;

    const patched = await send(
      token,
      "PATCH",
      path,
      JSON.stringify({ notes: "Pause", position: 3 }),
    );

    expect(patched.status).toBe(200);
    expect(EntrySchema.parse(await patched.json()).position).toBe(3);

    const deleted = await send(token, "DELETE", path);
    expect(deleted.status).toBe(200);
    expect(DeletedSchema.parse(await deleted.json()).id).toBe(entry.id);

    const sql = "SELECT count(*) AS n FROM sets WHERE session_exercise_id = ?1";
    expect(await rowCount(sql, entry.id)).toBe(0);
  });
});

describe("sets", () => {
  it("appends, patches, and deletes a set", async () => {
    const token = await userToken("set-crud");
    const session = await createStrength(token, "2026-11-12");
    const entryId = z.string().parse(session.exercises[0]?.id);

    const appended = await send(
      token,
      "POST",
      "/api/session-exercises/" + entryId + "/sets",
      JSON.stringify({ reps: 4, weight_kg: 85 }),
    );

    expect(appended.status).toBe(201);
    const set = SetSchema.parse(await appended.json());
    expect(set.set_number).toBe(3);

    const patched = await send(token, "PATCH", "/api/sets/" + set.id, JSON.stringify({ reps: 5 }));
    expect(patched.status).toBe(200);
    expect(SetSchema.parse(await patched.json())).toEqual({ ...set, reps: 5 });

    const deleted = await send(token, "DELETE", "/api/sets/" + set.id);
    expect(deleted.status).toBe(200);
    expect(DeletedSchema.parse(await deleted.json()).id).toBe(set.id);
  });
});

describe("session entry conflicts", () => {
  it("refuses an entry on a bike session and a taken position", async () => {
    const token = await userToken("en-refuse");
    const ride = await createBike(token, "2026-11-10");
    const entryBody = JSON.stringify({ exercise_id: GLOBAL_EXERCISE_ID });
    expect(
      await failure(token, "POST", "/api/sessions/" + ride.id + "/exercises", entryBody),
    ).toEqual(CONFLICT);

    const session = await createStrength(token, "2026-11-10");
    await send(token, "POST", "/api/sessions/" + session.id + "/exercises", entryBody);
    const firstEntry = z.string().parse(session.exercises[0]?.id);
    const patch = JSON.stringify({ position: 2 });
    expect(await failure(token, "PATCH", "/api/session-exercises/" + firstEntry, patch)).toEqual(
      CONFLICT,
    );
  });
});

describe("training isolation", () => {
  it("answers 404 to user B for every id of user A", async () => {
    const tokenA = await userToken("iso-train-a");
    const tokenB = await userToken("iso-train-b");
    const exercise = await createExercise(tokenA);
    const session = await createStrength(tokenA, "2026-11-11");
    const entryId = z.string().parse(session.exercises[0]?.id);
    const setId = z.string().parse(session.exercises[0]?.sets[0]?.id);
    const requests = itemRequests(exercise.id, session.id, entryId, setId);

    const outcomes = await Promise.all(
      requests.map(async ([method, path, body]) => {
        const result = await failure(tokenB, method, path, body);

        return method + " " + path + " " + String(result.status) + " " + result.code;
      }),
    );

    expect(outcomes).toEqual(
      requests.map(([method, path]) => method + " " + path + " 404 not_found"),
    );
    expect(await sessionDates(tokenB, "")).toEqual([]);
    expect(await exerciseIds(tokenB)).not.toContain(exercise.id);

    const intact = await send(tokenA, "GET", "/api/sessions/" + session.id);
    expect(StrengthSchema.parse(await intact.json()).exercises[0]?.sets).toHaveLength(2);
  });
});

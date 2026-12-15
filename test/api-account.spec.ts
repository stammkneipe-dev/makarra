import { env } from "cloudflare:workers";
import { describe, expect, it } from "vitest";
import { z } from "zod";
import { rowCount } from "./auth-flow";
import {
  BodyweightListSchema,
  BodyweightSchema,
  ConflictSchema,
  ExportSchema,
  measure,
  weighIn,
} from "./read-flow";
import { createTemplate } from "./template-flow";
import { uploadPhoto } from "./photo-flow";
import {
  createBike,
  createExercise,
  createStrength,
  DeletedSchema,
  failure,
  send,
  userToken,
} from "./training-flow";

const NOT_FOUND = { status: 404, code: "not_found" };

/** Rows that still reference the user, directly or through a session. */
const OWNED_ROWS = [
  "SELECT count(*) AS n FROM users WHERE id = ?1",
  "SELECT count(*) AS n FROM profiles WHERE user_id = ?1",
  "SELECT count(*) AS n FROM auth_identities WHERE user_id = ?1",
  "SELECT count(*) AS n FROM sessions WHERE user_id = ?1",
  "SELECT count(*) AS n FROM api_tokens WHERE user_id = ?1",
  "SELECT count(*) AS n FROM exercises WHERE user_id = ?1",
  "SELECT count(*) AS n FROM sessions_data WHERE user_id = ?1",
  "SELECT count(*) AS n FROM bodyweight WHERE user_id = ?1",
  "SELECT count(*) AS n FROM measurements WHERE user_id = ?1",
  "SELECT count(*) AS n FROM progress_photos WHERE user_id = ?1",
  "SELECT count(*) AS n FROM plans WHERE user_id = ?1",
  "SELECT count(*) AS n FROM templates WHERE user_id = ?1",
  "SELECT count(*) AS n FROM programs WHERE user_id = ?1",
  "SELECT count(*) AS n FROM program_runs WHERE user_id = ?1",
  "SELECT count(*) AS n FROM exercise_settings WHERE user_id = ?1",
];

async function exportOf(token: string) {
  const response = await send(token, "GET", "/api/export");
  expect(response.status).toBe(200);

  return ExportSchema.parse(await response.json());
}

describe("bodyweight api", () => {
  it("creates, lists, reads, patches, and deletes a weigh-in", async () => {
    const token = await userToken("bw-crud");
    const first = await weighIn(token, "2026-11-01", 82.4);
    await weighIn(token, "2026-11-03", 82);

    const list = await send(token, "GET", "/api/bodyweight?limit=1");
    expect(list.status).toBe(200);
    expect(
      BodyweightListSchema.parse(await list.json()).entries.map((entry) => entry.measured_on),
    ).toEqual(["2026-11-03"]);

    const path = "/api/bodyweight/" + first.id;
    const read = await send(token, "GET", path);
    expect(read.status).toBe(200);
    expect(BodyweightSchema.parse(await read.json()).weight_kg).toBe(82.4);

    const patched = await send(token, "PATCH", path, JSON.stringify({ notes: "Morgens" }));
    expect(patched.status).toBe(200);
    expect(BodyweightSchema.parse(await patched.json())).toMatchObject({
      notes: "Morgens",
      weight_kg: 82.4,
    });

    const deleted = await send(token, "DELETE", path);
    expect(deleted.status).toBe(200);
    expect(DeletedSchema.parse(await deleted.json()).id).toBe(first.id);
    expect(await failure(token, "GET", path)).toEqual(NOT_FOUND);
  });
});

describe("bodyweight conflicts", () => {
  it("answers 409 with the existing id for a second weigh-in on the same date", async () => {
    const token = await userToken("bw-taken");
    const existing = await weighIn(token, "2026-11-05", 80);
    const body = JSON.stringify({ measured_on: "2026-11-05", weight_kg: 81 });
    const second = await send(token, "POST", "/api/bodyweight", body);
    expect(second.status).toBe(409);
    expect(ConflictSchema.parse(await second.json()).error.details.id).toBe(existing.id);

    const other = await weighIn(token, "2026-11-06", 80.5);
    const move = JSON.stringify({ measured_on: "2026-11-05" });
    const moved = await send(token, "PATCH", "/api/bodyweight/" + other.id, move);
    expect(moved.status).toBe(409);
    expect(ConflictSchema.parse(await moved.json()).error.details.id).toBe(existing.id);
  });

  it("rejects a weigh-in outside 30..300 kg", async () => {
    const token = await userToken("bw-invalid");
    const body = JSON.stringify({ measured_on: "2026-11-07", weight_kg: 20 });
    expect(await failure(token, "POST", "/api/bodyweight", body)).toEqual({
      status: 400,
      code: "validation",
    });
  });
});

describe("bodyweight isolation", () => {
  it("answers 404 to user B for user A's weigh-in", async () => {
    const tokenA = await userToken("bw-iso-a");
    const tokenB = await userToken("bw-iso-b");
    const entry = await weighIn(tokenA, "2026-11-08", 79);
    const path = "/api/bodyweight/" + entry.id;

    expect(await failure(tokenB, "GET", path)).toEqual(NOT_FOUND);
    expect(await failure(tokenB, "PATCH", path, JSON.stringify({ weight_kg: 90 }))).toEqual(
      NOT_FOUND,
    );
    expect(await failure(tokenB, "DELETE", path)).toEqual(NOT_FOUND);

    const intact = await send(tokenA, "GET", path);
    expect(BodyweightSchema.parse(await intact.json()).weight_kg).toBe(79);
  });
});

describe("export", () => {
  it("contains the user's sessions, sets, and bodyweight and nothing of another user", async () => {
    const tokenA = await userToken("ex-doc-a");
    const tokenB = await userToken("ex-doc-b");
    const strength = await createStrength(tokenA, "2026-11-10");
    const ride = await createBike(tokenA, "2026-11-11");
    const exercise = await createExercise(tokenA);
    const weight = await weighIn(tokenA, "2026-11-10", 80);
    const waist = await measure(tokenA, "2026-11-10", "waist", 84);
    const photo = await uploadPhoto(tokenA, "2026-11-10", "front");
    const foreign = await createStrength(tokenB, "2026-11-10");
    const foreignWeight = await weighIn(tokenB, "2026-11-10", 70);
    const foreignWaist = await measure(tokenB, "2026-11-10", "waist", 90);
    const foreignPhoto = await uploadPhoto(tokenB, "2026-11-10", "front");
    await createExercise(tokenB);

    const document = await exportOf(tokenA);
    expect(document.user.email).toBe("ex-doc-a@example.com");
    expect(document.identities.map((identity) => identity.subject)).toEqual(["ex-doc-a"]);
    expect(document.sessions).toMatchObject([
      { id: strength.id, exercises: [{ sets: [{ reps: 8 }, { reps: 6 }] }] },
      { id: ride.id, type: "bike" },
    ]);
    expect(document.bodyweight.map((entry) => entry.id)).toEqual([weight.id]);
    expect(document.measurements.map((entry) => entry.id)).toEqual([waist.id]);
    expect(document.progress_photos.map((entry) => entry.id)).toEqual([photo.id]);
    expect(document.exercises.map((own) => own.id)).toEqual([exercise.id]);

    const text = JSON.stringify(document);
    expect(text).not.toContain(foreign.id);
    expect(text).not.toContain(foreignWeight.id);
    expect(text).not.toContain(foreignWaist.id);
    expect(text).not.toContain(foreignPhoto.id);
    expect(text).not.toContain("ex-doc-b");
  });
});

describe("account delete", () => {
  it("answers 400 for a wrong email and keeps the account", async () => {
    const token = await userToken("del-wrong");
    const body = JSON.stringify({ email: "someone@example.com" });
    expect(await failure(token, "DELETE", "/api/account", body)).toEqual({
      status: 400,
      code: "validation",
    });
    expect((await send(token, "GET", "/api/profile")).status).toBe(200);
  });

  it("removes every owned row for the right email, and the used token then gets 401", async () => {
    const token = await userToken("del-right");
    const strength = await createStrength(token, "2026-11-12");
    await createExercise(token);
    await weighIn(token, "2026-11-12", 80);
    await measure(token, "2026-11-12", "waist", 80);
    await uploadPhoto(token, "2026-11-12", "front");
    await createTemplate(token, { weekdays: [4] });
    const seat = JSON.stringify({ settings: [{ label: "Sitz", value: "4" }] });
    expect((await send(token, "PUT", "/api/exercises/barbell-squat/settings", seat)).status).toBe(
      200,
    );
    const userId = (await exportOf(token)).user.id;
    const survivor = await userToken("del-survivor");

    const body = JSON.stringify({ email: "del-right@example.com" });
    const deleted = await send(token, "DELETE", "/api/account", body);
    expect(deleted.status).toBe(200);
    expect(DeletedSchema.parse(await deleted.json()).id).toBe(userId);

    const remaining = await Promise.all(OWNED_ROWS.map((sql) => rowCount(sql, userId)));
    expect(remaining).toEqual(OWNED_ROWS.map(() => 0));

    const objects = await env.PROGRESS_PHOTOS.list({ prefix: "progress-photos/" + userId + "/" });
    expect(objects.objects).toEqual([]);

    const entries = "SELECT count(*) AS n FROM session_exercises WHERE session_id = ?1";
    expect(await rowCount(entries, strength.id)).toBe(0);
    const sets = "SELECT count(*) AS n FROM sets WHERE id = ?1";
    expect(await rowCount(sets, z.string().parse(strength.exercises[0]?.sets[0]?.id))).toBe(0);

    expect(await failure(token, "GET", "/api/profile")).toEqual({
      status: 401,
      code: "unauthorized",
    });
    expect((await send(survivor, "GET", "/api/profile")).status).toBe(200);
  });
});

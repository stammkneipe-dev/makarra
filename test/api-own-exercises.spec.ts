import { describe, expect, it } from "vitest";
import { rowCount } from "./auth-flow";
import {
  conflictOf,
  createOwn,
  exportedOwn,
  issuePaths,
  listedIds,
  patchOwn,
  statusOf,
  strengthSession,
} from "./own-exercise-flow";
import { GLOBAL_EXERCISE_ID, userToken } from "./training-flow";

const PRESS = {
  name: "Brustpresse Studio",
  kind: "strength",
  muscles: [{ muscle: "chest", role: "primary" }],
  equipment: "machine",
  notes: "Sitz Stufe 4",
};

describe("own exercise create", () => {
  it("derives the group from the primary muscle and lists the exercise", async () => {
    const token = await userToken("own-create");
    const created = await createOwn(token, PRESS);

    expect(created).toMatchObject({
      muscle_group: "chest",
      muscles: [{ muscle: "chest", role: "primary" }],
      equipment: "machine",
      notes: "Sitz Stufe 4",
      archived_at: null,
    });
    expect(await listedIds(token)).toContain(created.id);
  });

  it("keeps the old body with muscle_group only", async () => {
    const token = await userToken("own-old-body");
    const body = { name: "Eigenes Rudern", muscle_group: "back", kind: "strength" };

    expect((await createOwn(token, body)).muscles).toEqual([{ muscle: "back", role: "primary" }]);
    expect((await createOwn(token, { name: "Assault Bike", kind: "cardio" })).muscles).toEqual([]);
  });

  it("refuses free text and broken muscles", async () => {
    const token = await userToken("own-invalid");
    const free = { name: "Fliegende", muscle_group: "Brust", kind: "strength" };
    const unknown = { ...PRESS, muscles: [{ muscle: "pecs", role: "primary" }] };

    expect(await issuePaths(token, ["POST", "/api/exercises", free])).toEqual(["muscle_group"]);
    expect(await issuePaths(token, ["POST", "/api/exercises", unknown])).toEqual([
      "muscles.0.muscle",
    ]);
    expect(await issuePaths(token, ["POST", "/api/exercises", { ...PRESS, name: "!!!" }])).toEqual([
      "name",
    ]);
  });

  it("answers id_taken for a chosen id that exists", async () => {
    const token = await userToken("own-id-taken");
    const body = { ...PRESS, id: GLOBAL_EXERCISE_ID, name: "Neu" };

    expect(await conflictOf(token, ["POST", "/api/exercises", body])).toEqual({
      status: 409,
      reason: "id_taken",
      id: GLOBAL_EXERCISE_ID,
    });
  });
});

describe("own exercise duplicates", () => {
  it("refuses catalog and own names with the id", async () => {
    const token = await userToken("own-duplicate");
    const named = (name: string) => ["POST", "/api/exercises", { ...PRESS, name }] as const;

    expect(await conflictOf(token, named("Beinpresse"))).toEqual({
      status: 409,
      reason: "catalog_name",
      id: "leg-press",
    });
    expect((await conflictOf(token, named(" barbell squat"))).id).toBe(GLOBAL_EXERCISE_ID);

    const own = await createOwn(token, PRESS);

    expect(await conflictOf(token, named("brustpresse  studio"))).toEqual({
      status: 409,
      reason: "own_name",
      id: own.id,
    });
  });

  it("does not count or leak another user's names", async () => {
    const first = await createOwn(await userToken("own-leak-a"), PRESS);
    const second = await createOwn(await userToken("own-leak-b"), PRESS);

    expect(second.id).not.toBe(first.id);
  });
});

describe("own exercise archive", () => {
  it("hides the exercise from lists and keeps it by id", async () => {
    const token = await userToken("own-archive");
    const own = await createOwn(token, PRESS);
    const archived = await patchOwn(token, own.id, { archived: true });

    expect(archived.archived_at).not.toBeNull();
    expect(await listedIds(token)).not.toContain(own.id);
    expect(await listedIds(token, "?include_archived=true")).toContain(own.id);
    expect(await statusOf(token, ["GET", "/api/exercises/" + own.id])).toBe(200);
    expect((await patchOwn(token, own.id, { archived: true })).archived_at).toBe(
      archived.archived_at,
    );

    await patchOwn(token, own.id, { archived: false });

    expect(await listedIds(token)).toContain(own.id);
  });

  it("keeps an archived exercise usable in sessions and stats", async () => {
    const token = await userToken("own-archive-use");
    const own = await createOwn(token, PRESS);

    await patchOwn(token, own.id, { archived: true });
    await strengthSession(token, own.id);

    const best = ["GET", "/api/exercises/" + own.id + "/personal-best"] as const;

    expect(await statusOf(token, best)).toBe(200);
  });

  it("rejects a bad query and catalog rows", async () => {
    const token = await userToken("own-archive-bad");
    const catalog = ["PATCH", "/api/exercises/" + GLOBAL_EXERCISE_ID, { archived: true }] as const;

    expect(await statusOf(token, ["GET", "/api/exercises?include_archived=yes"])).toBe(400);
    expect(await statusOf(token, catalog)).toBe(409);
  });
});

describe("own exercise patch and delete", () => {
  it("refuses a catalog name and allows a new spelling", async () => {
    const token = await userToken("own-rename");
    const own = await createOwn(token, PRESS);
    const path = "/api/exercises/" + own.id;

    expect((await conflictOf(token, ["PATCH", path, { name: "Leg Press" }])).reason).toBe(
      "catalog_name",
    );
    expect((await patchOwn(token, own.id, { name: "brustpresse studio" })).name).toBe(
      "brustpresse studio",
    );
  });

  it("deletes an unused exercise and answers in_use otherwise", async () => {
    const token = await userToken("own-delete");
    const unused = await createOwn(token, { ...PRESS, name: "Ungenutzt" });
    const used = await createOwn(token, PRESS);

    await strengthSession(token, used.id);

    expect(await statusOf(token, ["DELETE", "/api/exercises/" + unused.id])).toBe(200);
    expect((await conflictOf(token, ["DELETE", "/api/exercises/" + used.id])).reason).toBe(
      "in_use",
    );
  });

  it("answers 404 for another user's exercise and changes nothing", async () => {
    const own = await createOwn(await userToken("own-foreign-a"), PRESS);
    const other = await userToken("own-foreign-b");
    const path = "/api/exercises/" + own.id;
    const muscles = [{ muscle: "biceps", role: "primary" }];

    const unchanged =
      "SELECT count(*) AS n FROM exercises" +
      " WHERE id = ?1 AND archived_at IS NULL AND muscle_group = 'chest'";

    expect(await statusOf(other, ["PATCH", path, { archived: true }])).toBe(404);
    expect(await statusOf(other, ["PATCH", path, { muscles }])).toBe(404);
    expect(await rowCount(unchanged, own.id)).toBe(1);
  });
});

describe("own exercise export", () => {
  it("exports an archived own exercise with all fields", async () => {
    const token = await userToken("own-export");
    const own = await createOwn(token, PRESS);

    await patchOwn(token, own.id, { archived: true });

    const row = await exportedOwn(token, own.id);

    expect(row).toMatchObject({ equipment: "machine", notes: "Sitz Stufe 4" });
    expect(row?.archived_at).not.toBeNull();
  });
});

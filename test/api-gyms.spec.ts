import { describe, expect, it } from "vitest";
import { z } from "zod";
import type { ExerciseEquipment } from "../src/exercise-types";
import { appFetch } from "./auth-flow";
import { failure, send, userToken } from "./training-flow";

const GymSchema = z.strictObject({
  id: z.string(),
  name: z.string(),
  equipment: z.array(
    z.enum([
      "barbell",
      "dumbbell",
      "kettlebell",
      "cable",
      "machine",
      "bodyweight",
      "band",
      "other",
    ]),
  ),
  equipment_detail: z.array(z.string()),
  weights: z.array(
    z.strictObject({
      equipment: z.string(),
      exercise_id: z.string().nullable(),
      ranges: z.array(
        z.strictObject({ min_kg: z.number(), max_kg: z.number(), step_kg: z.number() }),
      ),
    }),
  ),
  exercise_allow: z.array(z.string()),
  exercise_deny: z.array(z.string()),
  active: z.boolean(),
  created_at: z.string(),
});

const GymListSchema = z.strictObject({ gyms: z.array(GymSchema) });

type Gym = z.infer<typeof GymSchema>;

type GymCreateBody = {
  readonly name: string;
  readonly equipment?: readonly ExerciseEquipment[];
};

type GymPatchBody = {
  readonly name?: string;
  readonly equipment?: readonly ExerciseEquipment[];
};

async function createGym(token: string, body: Readonly<GymCreateBody>): Promise<Gym> {
  const response = await send(token, "POST", "/api/gyms", JSON.stringify(body));

  expect(response.status).toBe(201);

  return GymSchema.parse(await response.json());
}

async function listGyms(token: string): Promise<Gym[]> {
  const response = await send(token, "GET", "/api/gyms");

  expect(response.status).toBe(200);

  return GymListSchema.parse(await response.json()).gyms;
}

async function patchGym(token: string, id: string, body: Readonly<GymPatchBody>): Promise<Gym> {
  const response = await send(token, "PATCH", `/api/gyms/${id}`, JSON.stringify(body));

  expect(response.status).toBe(200);

  return GymSchema.parse(await response.json());
}

describe("gyms api", () => {
  it("creates the first gym active and returns it in the list and by id", async () => {
    const token = await userToken("gym-create");

    expect(await listGyms(token)).toEqual([]);

    const gym = await createGym(token, { name: "Home", equipment: ["dumbbell", "barbell"] });

    // Canonical enum order, not request order.
    expect(gym.name).toBe("Home");
    expect(gym.active).toBe(true);
    expect(gym.equipment).toEqual(["barbell", "dumbbell"]);

    expect(await listGyms(token)).toEqual([gym]);

    const one = await send(token, "GET", `/api/gyms/${gym.id}`);

    expect(GymSchema.parse(await one.json())).toEqual(gym);
  });

  it("keeps one active gym and moves it on PUT", async () => {
    const token = await userToken("gym-active");
    const first = await createGym(token, { name: "Studio" });
    const second = await createGym(token, { name: "Home", equipment: ["cable"] });

    expect(second.active).toBe(false);

    const activated = await send(token, "PUT", `/api/gyms/${second.id}/active`);

    expect(activated.status).toBe(200);
    expect(GymSchema.parse(await activated.json()).active).toBe(true);

    const gyms = await listGyms(token);

    expect(gyms[0]?.id).toBe(second.id);
    expect(gyms[0]?.active).toBe(true);
    expect(gyms[1]?.id).toBe(first.id);
    expect(gyms[1]?.active).toBe(false);
  });
});

describe("gyms active clear", () => {
  it("clears the active choice idempotently without deleting profiles and can reactivate", async () => {
    const token = await userToken("gym-clear");
    const first = await createGym(token, { name: "Studio" });
    const second = await createGym(token, { name: "Home", equipment: ["cable"] });

    expect((await send(token, "PUT", `/api/gyms/${second.id}/active`)).status).toBe(200);

    const cleared = await send(token, "DELETE", "/api/gyms/active");

    expect(cleared.status).toBe(204);
    expect(cleared.body).toBeNull();

    const afterClear = await listGyms(token);

    expect(afterClear).toHaveLength(2);
    expect(afterClear[0]?.name).toBe("Home");
    expect(afterClear[0]?.active).toBe(false);
    expect(afterClear[0]?.equipment).toEqual(["cable"]);
    expect(afterClear[1]?.name).toBe("Studio");
    expect(afterClear[1]?.active).toBe(false);
    expect((await send(token, "GET", `/api/gyms/${first.id}`)).status).toBe(200);

    const repeated = await send(token, "DELETE", "/api/gyms/active");

    expect(repeated.status).toBe(204);
    expect(await listGyms(token)).toEqual(afterClear);

    const reactivated = await send(token, "PUT", `/api/gyms/${first.id}/active`);

    expect(reactivated.status).toBe(200);
    expect(GymSchema.parse(await reactivated.json()).active).toBe(true);

    const reactivatedList = await listGyms(token);

    expect(reactivatedList[0]?.id).toBe(first.id);
    expect(reactivatedList[0]?.active).toBe(true);
    expect(reactivatedList[1]?.id).toBe(second.id);
    expect(reactivatedList[1]?.active).toBe(false);
  });
});

describe("gyms active clear defaults", () => {
  it("keeps a cleared choice on the next new gym while a fresh user's first gym stays active", async () => {
    const token = await userToken("gym-clear-create");
    const home = await createGym(token, { name: "Home" });

    expect(home.active).toBe(true);
    expect((await send(token, "DELETE", "/api/gyms/active")).status).toBe(204);

    const next = await createGym(token, { name: "Studio" });

    expect(next.active).toBe(false);

    const gyms = await listGyms(token);

    expect(gyms).toHaveLength(2);
    expect(gyms[0]?.active).toBe(false);
    expect(gyms[1]?.active).toBe(false);

    const fresh = await userToken("gym-clear-fresh");
    const first = await createGym(fresh, { name: "Studio" });

    expect(first.active).toBe(true);
  });
});

describe("gyms active clear boundaries", () => {
  it("clears only the caller's active gym and requires authentication", async () => {
    const owner = await userToken("gym-clear-owner");
    const other = await userToken("gym-clear-other");
    const ownerGym = await createGym(owner, { name: "Owner Studio" });
    const otherGym = await createGym(other, { name: "Other Studio" });

    expect((await send(owner, "DELETE", "/api/gyms/active")).status).toBe(204);
    expect((await listGyms(owner))[0]?.active).toBe(false);

    const otherAfterOwnerClear = await listGyms(other);

    expect(otherAfterOwnerClear[0]?.id).toBe(otherGym.id);
    expect(otherAfterOwnerClear[0]?.active).toBe(true);

    expect((await send(owner, "PUT", `/api/gyms/${ownerGym.id}/active`)).status).toBe(200);
    expect((await send(other, "DELETE", "/api/gyms/active")).status).toBe(204);

    const ownerAfterOtherClear = await listGyms(owner);

    expect(ownerAfterOtherClear[0]?.id).toBe(ownerGym.id);
    expect(ownerAfterOtherClear[0]?.active).toBe(true);
    expect((await listGyms(other))[0]?.active).toBe(false);

    expect((await appFetch("/api/gyms/active", { method: "DELETE" })).status).toBe(401);
  });
});

describe("gyms api writes", () => {
  it("patches name and equipment, refuses a taken name, and deletes", async () => {
    const token = await userToken("gym-patch");
    const gym = await createGym(token, { name: "Home" });
    await createGym(token, { name: "Studio" });

    const patched = await patchGym(token, gym.id, {
      name: "Keller",
      equipment: ["band", "machine", "band"],
    });

    expect(patched).toMatchObject({
      name: "Keller",
      equipment: ["machine", "band"],
      active: true,
    });

    expect(
      await failure(token, "PATCH", `/api/gyms/${gym.id}`, JSON.stringify({ name: "Studio" })),
    ).toEqual({ status: 409, code: "conflict" });

    expect(await failure(token, "POST", "/api/gyms", JSON.stringify({ name: "Studio" }))).toEqual({
      status: 409,
      code: "conflict",
    });

    const deleted = await send(token, "DELETE", `/api/gyms/${gym.id}`);

    expect(deleted.status).toBe(200);
    expect(await deleted.json()).toEqual({ deleted: true, id: gym.id });
    expect(await failure(token, "GET", `/api/gyms/${gym.id}`)).toEqual({
      status: 404,
      code: "not_found",
    });
    expect(await failure(token, "PUT", `/api/gyms/${gym.id}/active`)).toEqual({
      status: 404,
      code: "not_found",
    });
  });
});

describe("gyms api boundaries", () => {
  it("validates the body and keeps other users' gyms out", async () => {
    const owner = await userToken("gym-owner");
    const other = await userToken("gym-other");
    const gym = await createGym(owner, { name: "Home" });

    expect(await failure(owner, "POST", "/api/gyms", JSON.stringify({ name: " " }))).toEqual({
      status: 400,
      code: "validation",
    });
    expect(
      await failure(owner, "POST", "/api/gyms", JSON.stringify({ name: "X", equipment: ["rope"] })),
    ).toEqual({ status: 400, code: "validation" });
    expect(await failure(owner, "PATCH", `/api/gyms/${gym.id}`, "{}")).toEqual({
      status: 400,
      code: "validation",
    });

    expect(await listGyms(other)).toEqual([]);
    expect(await failure(other, "GET", `/api/gyms/${gym.id}`)).toEqual({
      status: 404,
      code: "not_found",
    });
    expect(await failure(other, "DELETE", `/api/gyms/${gym.id}`)).toEqual({
      status: 404,
      code: "not_found",
    });
    expect(await failure(other, "PUT", `/api/gyms/${gym.id}/active`)).toEqual({
      status: 404,
      code: "not_found",
    });
  });
});

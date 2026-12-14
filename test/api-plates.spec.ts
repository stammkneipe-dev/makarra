import { describe, expect, it } from "vitest";

import { ProfileSchema } from "./read-flow";
import { planBody, PlanSchema } from "./plan-flow";
import { ExerciseSchema, failure, send, userToken } from "./training-flow";

describe("plate settings on the profile (ADR-029)", () => {
  it("defaults to a 20 kg bar and every plate", async () => {
    const token = await userToken("plates-defaults");

    const read = await send(token, "GET", "/api/profile");

    expect(read.status).toBe(200);
    expect(ProfileSchema.parse(await read.json())).toMatchObject({
      bar_weight_kg: 20,
      enabled_plates_kg: [25, 20, 15, 10, 5, 2.5, 1.25],
    });
  });

  it("patches bar weight and plates, stored canonical largest first without duplicates", async () => {
    const token = await userToken("plates-patch");

    const patched = await send(
      token,
      "PATCH",
      "/api/profile",
      JSON.stringify({ bar_weight_kg: 15, enabled_plates_kg: [5, 20, 5, 1.25, 10] }),
    );

    expect(patched.status).toBe(200);
    expect(ProfileSchema.parse(await patched.json())).toMatchObject({
      bar_weight_kg: 15,
      enabled_plates_kg: [20, 10, 5, 1.25],
    });
  });
});

describe("plate settings edge cases", () => {
  it("allows no enabled plates", async () => {
    const token = await userToken("plates-none");

    const patched = await send(
      token,
      "PATCH",
      "/api/profile",
      JSON.stringify({ enabled_plates_kg: [] }),
    );

    expect(patched.status).toBe(200);
    expect(ProfileSchema.parse(await patched.json())).toMatchObject({ enabled_plates_kg: [] });
  });

  it("keeps the settings per account", async () => {
    const first = await userToken("plates-owner-a");
    const second = await userToken("plates-owner-b");

    await send(
      first,
      "PATCH",
      "/api/profile",
      JSON.stringify({ bar_weight_kg: 15, enabled_plates_kg: [10] }),
    );

    const read = await send(second, "GET", "/api/profile");

    expect(ProfileSchema.parse(await read.json())).toMatchObject({
      bar_weight_kg: 20,
      enabled_plates_kg: [25, 20, 15, 10, 5, 2.5, 1.25],
    });
  });
});

describe("plate settings validation", () => {
  it("rejects a bar outside 0 to 50 kg or off the 0.5 step", async () => {
    const token = await userToken("plates-bar-invalid");

    const results = await Promise.all(
      [-5, 51, 20.3].map((bar) =>
        failure(token, "PATCH", "/api/profile", JSON.stringify({ bar_weight_kg: bar })),
      ),
    );

    for (const result of results) {
      expect(result).toEqual({ status: 400, code: "validation" });
    }
  });

  it("rejects an unknown plate denomination", async () => {
    const token = await userToken("plates-unknown");

    expect(
      await failure(token, "PATCH", "/api/profile", JSON.stringify({ enabled_plates_kg: [7] })),
    ).toEqual({ status: 400, code: "validation" });
  });
});

describe("catalog equipment from migration 0029", () => {
  it("fills catalog equipment from the snapshot mapping", async () => {
    const token = await userToken("catalog-equipment");

    const bench = await send(token, "GET", "/api/exercises/barbell-bench-press-medium-grip");

    expect(bench.status).toBe(200);
    expect(ExerciseSchema.parse(await bench.json()).equipment).toBe("barbell");

    const ball = await send(token, "GET", "/api/exercises/backward-medicine-ball-throw");

    expect(ball.status).toBe(200);
    expect(ExerciseSchema.parse(await ball.json()).equipment).toBeNull();
  });

  it("carries catalog barbell equipment into plan entries", async () => {
    const token = await userToken("catalog-equipment-plan");

    const created = await send(token, "POST", "/api/plans", planBody("2026-12-14"));

    expect(created.status).toBe(201);
    const plan = PlanSchema.parse(await created.json());

    expect(plan.exercises[0]?.exercise_equipment).toBe("barbell");
  });
});

describe("plate colors on the profile", () => {
  it("defaults to no overrides and round-trips them", async () => {
    const token = await userToken("plates-colors");

    const read = await send(token, "GET", "/api/profile");

    expect(ProfileSchema.parse(await read.json())).toMatchObject({ plate_colors: {} });

    const patched = await send(
      token,
      "PATCH",
      "/api/profile",
      JSON.stringify({ plate_colors: { "25": "blue", "2.5": "black", "5": "white" } }),
    );

    expect(patched.status).toBe(200);
    expect(ProfileSchema.parse(await patched.json())).toMatchObject({
      plate_colors: { "25": "blue", "2.5": "black", "5": "white" },
    });
  });

  it("drops unknown color keys and denominations instead of failing", async () => {
    const token = await userToken("plates-colors-unknown");

    const patched = await send(
      token,
      "PATCH",
      "/api/profile",
      JSON.stringify({ plate_colors: { "25": "pink", "7": "red", "10": "green" } }),
    );

    expect(patched.status).toBe(200);
    expect(ProfileSchema.parse(await patched.json())).toMatchObject({
      plate_colors: { "10": "green" },
    });
  });
});

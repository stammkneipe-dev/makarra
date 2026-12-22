import { env } from "cloudflare:workers";
import { describe, expect, it } from "vitest";
import { z } from "zod";

import { send, userToken } from "./training-flow";

const EquipmentRowSchema = z.object({ id: z.string(), equipment: z.string().nullable() });
const CountSchema = z.object({ n: z.number() });
const IdSchema = z.object({ id: z.string() });

const CORRECTIONS = {
  barbell: [
    "bodyweight-flyes",
    "close-grip-ez-bar-curl-with-band",
    "close-grip-ez-bar-press",
    "ez-bar-curl",
    "ez-bar-skullcrusher",
    "lying-close-grip-barbell-triceps-press-to-chin",
    "lying-triceps-press",
    "reverse-barbell-preacher-curls",
    "spider-curl",
  ],
  other: [
    "ball-leg-curl",
    "chest-stretch-on-stability-ball",
    "crunch-legs-on-exercise-ball",
    "downward-facing-balance",
    "exercise-ball-crunch",
    "exercise-ball-pull-in",
    "hug-a-ball",
    "physioball-hip-bridge",
    "push-ups-with-feet-on-an-exercise-ball",
    "pyramid",
    "torso-rotation",
    "weighted-ball-hyperextension",
    "weighted-ball-side-bend",
  ],
  bodyweight: [
    "alternate-leg-diagonal-bound",
    "bodyweight-walking-lunge",
    "carioca-quick-step",
    "decline-push-up",
    "inverted-row",
    "iron-crosses-stretch",
    "kneeling-arm-drill",
    "linear-3-part-start-technique",
    "mountain-climbers",
    "moving-claw-series",
    "scapular-pull-up",
    "side-standing-long-jump",
    "standing-lateral-stretch",
  ],
} as const;

function correctionQueries(): readonly string[] {
  return env.TEST_MIGRATIONS.filter(
    (entry: Readonly<{ name: string }>) => entry.name === "0051_catalog_equipment_corrections.sql",
  ).flatMap((entry: Readonly<{ queries: readonly string[] }>) => entry.queries);
}

async function equipmentOf(ids: readonly string[]): Promise<Map<string, string | null>> {
  const placeholders = ids.map(() => "?").join(",");

  const result = await env.DB.prepare(
    "SELECT id, equipment FROM exercises WHERE user_id IS NULL AND id IN (" + placeholders + ")",
  )
    .bind(...ids)
    .all();

  const byId = new Map<string, string | null>();

  for (const raw of result.results) {
    const row = EquipmentRowSchema.parse(raw);

    byId.set(row.id, row.equipment);
  }

  return byId;
}

async function nullCount(): Promise<number> {
  return CountSchema.parse(
    await env.DB.prepare(
      "SELECT count(*) AS n FROM exercises WHERE user_id IS NULL AND equipment IS NULL",
    ).first(),
  ).n;
}

async function createArtifacts(
  token: string,
): Promise<{ readonly ownId: string; readonly planId: string; readonly sessionId: string }> {
  const own = await send(
    token,
    "POST",
    "/api/exercises",
    JSON.stringify({ name: "Eigene Brücke", kind: "strength", muscle_group: "legs" }),
  );

  const plan = await send(
    token,
    "POST",
    "/api/plans",
    JSON.stringify({
      planned_on: "2026-12-20",
      title: "Bench plan",
      exercises: [{ exercise_id: "bench-dips", sets: [{ reps: 10, weight_kg: 0 }] }],
    }),
  );

  const session = await send(
    token,
    "POST",
    "/api/sessions",
    JSON.stringify({
      type: "strength",
      performed_on: "2026-12-20",
      exercises: [{ exercise_id: "bench-dips", sets: [{ reps: 10, weight_kg: 0 }] }],
    }),
  );

  return {
    ownId: IdSchema.parse(await own.json()).id,
    planId: IdSchema.parse(await plan.json()).id,
    sessionId: IdSchema.parse(await session.json()).id,
  };
}

describe("catalog equipment corrections", () => {
  it("applies every curated correction and keeps bench-dips bodyweight", async () => {
    const [barbell, other, bodyweight, dips] = await Promise.all([
      equipmentOf(CORRECTIONS.barbell),
      equipmentOf(CORRECTIONS.other),
      equipmentOf(CORRECTIONS.bodyweight),
      equipmentOf(["bench-dips"]),
    ]);

    for (const id of CORRECTIONS.barbell) expect(barbell.get(id)).toBe("barbell");

    for (const id of CORRECTIONS.other) expect(other.get(id)).toBe("other");

    for (const id of CORRECTIONS.bodyweight) expect(bodyweight.get(id)).toBe("bodyweight");

    expect(dips.get("bench-dips")).toBe("bodyweight");
  });
});

describe("catalog equipment unresolved rows", () => {
  it("keeps unresolved rows NULL instead of forcing false categories", async () => {
    const ids = [
      "medicine-ball-chest-pass",
      "adductor",
      "calf-stretch-hands-against-wall",
      "rowing-machine",
      "treadmill",
      "trail-running-walking",
    ];

    const map = await equipmentOf(ids);

    for (const id of ids) expect(map.get(id)).toBeNull();

    expect(await nullCount()).toBe(50);
    expect(correctionQueries()).toHaveLength(35);
  });

  it("replays idempotently", async () => {
    await env.DB.batch(correctionQueries().map((sql) => env.DB.prepare(sql)));

    expect(await nullCount()).toBe(50);
    expect((await equipmentOf(["ez-bar-curl"])).get("ez-bar-curl")).toBe("barbell");
  });
});

describe("catalog equipment user data", () => {
  it("leaves own exercises, plans and sessions untouched on replay", async () => {
    const token = await userToken("equipment-corrections-user");
    const { ownId, planId, sessionId } = await createArtifacts(token);

    await env.DB.batch(correctionQueries().map((sql) => env.DB.prepare(sql)));

    expect(
      await env.DB.prepare("SELECT equipment FROM exercises WHERE id = ?1")
        .bind(ownId)
        .first("equipment"),
    ).toBeNull();
    expect(
      await env.DB.prepare("SELECT exercise_id FROM plan_exercises WHERE plan_id = ?1")
        .bind(planId)
        .first("exercise_id"),
    ).toBe("bench-dips");
    expect(
      await env.DB.prepare("SELECT exercise_id FROM session_exercises WHERE session_id = ?1")
        .bind(sessionId)
        .first("exercise_id"),
    ).toBe("bench-dips");
  });
});

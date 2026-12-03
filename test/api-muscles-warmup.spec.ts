import { describe, expect, it } from "vitest";
import { z } from "zod";
import { getAt } from "./read-flow";
import { GLOBAL_EXERCISE_ID, userToken } from "./training-flow";
import { logSquat, NOW } from "./warmup-flow";

const VolumeSchema = z.object({
  weeks: z.array(
    z.object({ muscles: z.array(z.object({ muscle: z.string(), sets: z.number() })) }),
  ),
});

const HistorySchema = z.object({
  entries: z.array(z.object({ e1rm: z.object({ e1rm_kg: z.number(), weight_kg: z.number() }) })),
});

const OverviewSchema = z.object({ exercises: z.array(z.object({ last_e1rm_kg: z.number() })) });

async function ok(token: string, path: string): Promise<Response> {
  const response = await getAt(NOW, token, path);

  expect(response.status).toBe(200);

  return response;
}

// The warm-up is heavier than the work set on purpose: if it counted, it would win the estimate.
describe("warm-up sets in muscle volume and 1rm", () => {
  it("count neither as sets nor in the estimate", async () => {
    const token = await userToken("mv-warmup");

    await logSquat(token, "2026-12-01", [[3, 100]], [[5, 80]]);

    const volume = VolumeSchema.parse(await (await ok(token, "/api/stats/muscles?weeks=1")).json());

    const history = HistorySchema.parse(
      await (await ok(token, "/api/exercises/" + GLOBAL_EXERCISE_ID + "/history")).json(),
    );

    const overview = OverviewSchema.parse(
      await (await ok(token, "/api/stats/progression?weeks=1")).json(),
    );

    expect(volume.weeks[0]?.muscles.find((entry) => entry.muscle === "quads")?.sets).toBe(1);
    expect(history.entries[0]?.e1rm).toMatchObject({ e1rm_kg: 93.33, weight_kg: 80 });
    expect(overview.exercises[0]?.last_e1rm_kg).toBe(93.33);
  });
});

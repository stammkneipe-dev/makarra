import { env } from "cloudflare:workers";
import { describe, expect, it } from "vitest";
import { z } from "zod";

const PlanStepSchema = z.object({ detail: z.string() });

async function queryPlan(sql: string): Promise<string[]> {
  const plan = await env.DB.prepare("EXPLAIN QUERY PLAN " + sql).all();

  return z
    .array(PlanStepSchema)
    .parse(plan.results)
    .map((step) => step.detail);
}

describe("db indexes", () => {
  it("finds session entries by exercise without scanning session_exercises", async () => {
    const steps = await queryPlan(
      "SELECT 1 FROM session_exercises WHERE exercise_id = 'x' LIMIT 1",
    );

    expect(steps).toContainEqual(
      expect.stringMatching(/^SEARCH session_exercises USING .*INDEX .*\(exercise_id=\?\)$/u),
    );
  });
});

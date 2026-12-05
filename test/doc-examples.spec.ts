import { env } from "cloudflare:workers";
import { describe, expect, it } from "vitest";

import { PlanSchema } from "./plan-flow";
import { RunSchema } from "./program-flow";
import { TemplateSchema } from "./template-flow";
import { send, userToken } from "./training-flow";

/** Pulls the JSON body passed to `-d '...'` for the given `POST "$BASE<path>"` curl example. */
function curlJsonBody(markdown: string, path: string): string {
  const escaped = path.replaceAll("/", "\\/");

  const pattern = new RegExp(`POST "\\$BASE${escaped}"[\\s\\S]*?-d '([\\s\\S]*?)'`, "u");

  const match = pattern.exec(markdown);

  if (match?.[1] === undefined) throw new Error("Missing curl example for POST " + path);

  return match[1];
}

interface PlanExerciseSummary {
  readonly exercise_id: string;
  readonly exercise_measure: "reps" | "time";
  readonly sets: readonly { readonly duration_s: number | null }[];
}

function findExercise(
  exercises: readonly PlanExerciseSummary[],
  id: string,
): PlanExerciseSummary | undefined {
  for (const entry of exercises) if (entry.exercise_id === id) return entry;

  return undefined;
}

describe("docs/coach-agent.md executable examples", () => {
  it("POST /api/plans example creates a valid plan and stores timed holds with duration_s", async () => {
    const token = await userToken("doc-example-plan");
    const body = curlJsonBody(env.TEST_COACH_DOC, "/api/plans");
    const response = await send(token, "POST", "/api/plans", body);

    expect(response.status).toBe(201);

    const plan = PlanSchema.parse(await response.json());
    const plank = findExercise(plan.exercises, "plank");

    expect(plank?.exercise_measure).toBe("time");
    expect(
      plank?.sets.map((set) => set.duration_s),
      "docs/coach-agent.md must send duration_s on timed strength holds (ADR-016) instead of triggering the 30 s legacy reps:1 fallback.",
    ).toEqual([45, 45]);
  });

  it("POST /api/templates and POST /api/program-runs examples are accepted by the API", async () => {
    const token = await userToken("doc-example-template-run");

    const templateRes = await send(
      token,
      "POST",
      "/api/templates",
      curlJsonBody(env.TEST_COACH_DOC, "/api/templates"),
    );

    expect(templateRes.status).toBe(201);
    expect(TemplateSchema.parse(await templateRes.json()).title).toBe("Beine");

    const runRes = await send(
      token,
      "POST",
      "/api/program-runs",
      curlJsonBody(env.TEST_COACH_DOC, "/api/program-runs"),
    );

    expect(runRes.status).toBe(201);
    expect(RunSchema.parse(await runRes.json()).program_id).toBe("ganzkoerper-einsteiger-3");
  });
});

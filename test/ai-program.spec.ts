import { expect, it } from "vitest";
import { z } from "zod";
import { currentRun } from "../src/db/program-runs";
import { card, confirm } from "../src/services/ai-actions";
import type { Action } from "../src/services/ai-schema";
import { setup } from "./ai-flow";

it("replans only the caller's active run and refuses stale switch proposals", async () => {
  const { ctx } = await setup("ai-program");
  const run = () => currentRun(ctx.db, ctx.userId, "2026-12-19", ctx.locale);

  const token = async (action: Action) =>
    z.object({ token: z.string() }).parse(await card(ctx, action)).token;

  const start = await token({ kind: "start", id: "ganzkoerper-einsteiger-2", weekdays: [2, 4] });
  const stale = await token({ kind: "start", id: "ganzkoerper-einsteiger-1", weekdays: [2] });
  expect(await run()).toBeUndefined();
  expect(await confirm(ctx, start, false)).toBe(true);
  expect(await confirm(ctx, stale, false)).toBe(false);
  const id = z.string().parse((await run())?.exercises[0]?.exercise_id);
  const targets = await token({ kind: "targets", id, sets: 4, reps: 9 });
  expect(await confirm(ctx, targets, false)).toBe(true);
  expect((await run())?.exercises[0]).toMatchObject({ sets: 4, reps: 9 });

  const daysCard = z
    .object({ token: z.string(), summary: z.string() })
    .parse(await card(ctx, { kind: "days", weekdays: [1, 3] }));

  expect(daysCard.summary).toContain("Tuesday and Thursday → Monday and Wednesday");
  expect(daysCard.summary).toContain("Permanent");
  expect(await confirm(ctx, daysCard.token, false)).toBe(true);
  expect((await run())?.weekdays).toEqual([1, 3]);
  const end = await card(ctx, { kind: "end" });
  expect(end?.destructive).toBe(true);
});

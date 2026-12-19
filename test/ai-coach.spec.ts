import { expect, it } from "vitest";
import { z } from "zod";
import { consent, history, remaining, reserve, sweepCoach } from "../src/db/ai-coach";
import { card, confirm } from "../src/services/ai-actions";
import { chat, refusal } from "../src/services/ai-coach";
import { setup, now, db } from "./ai-flow";
import { logSession } from "./program-run-flow";
import { send } from "./training-flow";

it("refuses out-of-scope messages before any tool and counts the request", async () => {
  const { ctx } = await setup("ai-refuse");
  let calls = 0;

  const result = await chat(
    ctx,
    { id: crypto.randomUUID(), message: "Do my homework" },
    "test",
    () => {
      calls += 1;

      return Promise.resolve({ kind: "text", text: "NO" });
    },
  );

  expect(result).toEqual({ kind: "reply", text: refusal, card: null });
  expect(calls).toBe(1);
  expect(await remaining(db, ctx.userId, now)).toBe(49);
  expect(await history(db, ctx.userId, now)).toHaveLength(1);
  await consent(db, ctx.userId, null, now);
  expect(await history(db, ctx.userId, now)).toHaveLength(0);
});

it("admits only one of two parallel requests for the last Berlin-day slot", async () => {
  const { ctx } = await setup("ai-race");
  await db.batch(
    Array.from({ length: 49 }, (_, index) =>
      db
        .prepare("INSERT INTO ai_usage VALUES(?,?,?,?)")
        .bind(ctx.userId, "2026-12-19", now - 100000, String(index)),
    ),
  );
  const first = reserve(db, ctx.userId, "one", now);
  const second = reserve(db, ctx.userId, "two", now);
  expect((await Promise.all([first, second])).filter(Boolean)).toHaveLength(1);
  expect(await reserve(db, ctx.userId, "three", Date.UTC(2026, 11, 19, 23))).toBe(true);
});

it("validates the target and consumes an owner-bound proposal exactly once", async () => {
  const { ctx, token } = await setup("ai-note");
  const other = await setup("ai-other");
  const id = await logSession(token, "2026-12-02", ["barbell-squat"], 40);
  const action = { kind: "note", id, text: "Strong" };
  const outputs = ["YES", JSON.stringify({ read: "list_sessions" }), JSON.stringify({ action })];

  const response = await chat(ctx, { id: crypto.randomUUID(), message: "Add a note" }, "test", () =>
    Promise.resolve({ kind: "text", text: z.string().parse(outputs.shift()) }),
  );

  const result = z.object({ card: z.object({ token: z.string() }) }).parse(response);
  const notes = async () => (await send(token, "GET", "/api/sessions/" + id)).text();
  expect(await notes()).not.toContain("Strong");
  expect(await card(other.ctx, { kind: "note", id, text: "Foreign" })).toBeNull();
  expect(await confirm(other.ctx, result.card.token, false)).toBe(false);
  expect(await confirm(ctx, result.card.token, false)).toBe(true);
  expect(await confirm(ctx, result.card.token, false)).toBe(true);
  expect((await notes()).split("Strong")).toHaveLength(2);
});

it("rejects expired, dismissed and revoked proposals", async () => {
  const { ctx } = await setup("ai-expire");

  const propose = () =>
    card(ctx, { kind: "start", id: "ganzkoerper-einsteiger-2", weekdays: [1, 4] });

  const proposal = z.object({ token: z.string() });

  const [expired, dismissed, revoked] = z
    .tuple([proposal, proposal, proposal])
    .parse(await Promise.all([propose(), propose(), propose()]));

  expect(await confirm({ ...ctx, clock: () => now + 900000 }, expired.token, false)).toBe(false);
  expect(await confirm(ctx, dismissed.token, true)).toBe(true);
  expect(await confirm(ctx, dismissed.token, false)).toBe(false);
  await consent(db, ctx.userId, null, now);
  expect(await confirm(ctx, revoked.token, false)).toBe(false);
  await sweepCoach(db, now + 900000);
});

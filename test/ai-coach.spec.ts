import { expect, it } from "vitest";
import { z } from "zod";
import { consent, history, remaining, reserve, sweepCoach } from "../src/db/ai-coach";
import { card, confirm } from "../src/services/ai-actions";
import { chat, refusal } from "../src/services/ai-coach";
import { setup, now, db } from "./ai-flow";
import { logSession } from "./program-run-flow";
import { send } from "./training-flow";
import { listPlans } from "../src/db/plans";
import type { Provider } from "../src/services/ai-provider";

const config: Provider = {
  COACH_ALLOWLIST: "",
  COACH_ENABLED: "true",
  COACH_BASE_URL: "https://example.com/v1",
  COACH_API_KEY: "fixture",
  COACH_MODEL: "fixture",
};

function call(name: string, args: string) {
  return Response.json({
    choices: [
      {
        index: 0,
        finish_reason: "tool_calls",
        message: {
          role: "assistant",
          content: null,
          tool_calls: [
            { type: "function", id: crypto.randomUUID(), function: { name, arguments: args } },
          ],
        },
      },
    ],
  });
}

function gateway(...outputs: readonly { readonly clone: () => Response }[]): typeof fetch {
  const queue = [Response.json({ choices: [{ message: { content: "YES" } }] }), ...outputs];

  return () => Promise.resolve(queue.shift()?.clone() ?? new Response(null, { status: 500 }));
}

/** One plain assistant answer, the shape the SDK's tool loop reads. */
function answer(text: string): Response {
  return Response.json({
    choices: [{ index: 0, finish_reason: "stop", message: { role: "assistant", content: text } }],
  });
}

/** Serves the gate answer then [outputs], and records every request body (the gate first). */
function capturing(...outputs: readonly { readonly clone: () => Response }[]) {
  const queue = [Response.json({ choices: [{ message: { content: "YES" } }] }), ...outputs];
  const bodies: string[] = [];

  // oxlint-disable-next-line typescript/prefer-readonly-parameter-types -- mirrors the Workers fetch signature.
  const transport: typeof fetch = (_url, init) => {
    bodies.push(z.string().catch("").parse(init?.body));

    return Promise.resolve(queue.shift()?.clone() ?? new Response(null, { status: 500 }));
  };

  return { bodies, transport };
}

it("refuses out-of-scope messages before any tool and counts the request", async () => {
  const { ctx } = await setup("ai-refuse");
  let calls = 0;

  const result = await chat(
    ctx,
    { id: crypto.randomUUID(), message: "Do my homework" },
    "test",
    config,
    () => {
      calls += 1;

      return Promise.resolve(Response.json({ choices: [{ message: { content: "NO" } }] }));
    },
  );

  expect(result).toEqual({ kind: "reply", text: refusal(ctx.locale), card: null });
  expect(calls).toBe(1);
  expect(await remaining(db, ctx.userId, now)).toBe(49);
  expect(await history(db, ctx.userId, now)).toHaveLength(1);
  await consent(db, ctx.userId, null, now);
  expect(await history(db, ctx.userId, now)).toHaveLength(0);
});

it("refuses out-of-scope messages in the request locale", async () => {
  const { ctx } = await setup("ai-refuse-de");
  const german: typeof ctx = { ...ctx, locale: "de" };

  const result = await chat(
    german,
    { id: crypto.randomUUID(), message: "Mach meine Hausaufgaben" },
    "test",
    config,
    () => Promise.resolve(Response.json({ choices: [{ message: { content: "NO" } }] })),
  );

  expect(result).toEqual({ kind: "reply", text: refusal(german.locale), card: null });
  expect(refusal(german.locale)).toContain("Da bin ich raus");
  expect(refusal(ctx.locale)).not.toBe(refusal(german.locale));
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

  const response = await chat(
    ctx,
    { id: crypto.randomUUID(), message: "Add a note" },
    "test",
    config,
    gateway(
      call("read", JSON.stringify({ read: "list_sessions" })),
      call("propose", JSON.stringify({ action })),
    ),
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

it("offers an onboarding program from the MCP catalogue", async () => {
  const { ctx } = await setup("ai-onboard");

  const input = {
    id: crypto.randomUUID(),
    message: "Plan",
    onboarding: { frequency: 2, equipment: "home", target: 2 },
  };

  const program = { id: "zuhause-ganzkoerper-2", weekdays: [1, 4] };

  const reply = await chat(
    ctx,
    input,
    "test",
    config,
    gateway(call("start_program", JSON.stringify(program))),
  );

  expect(reply).toMatchObject({ kind: "reply", card: { kind: "start" } });
});

it("kickoff turns into the fixed instruction, records an empty turn and counts the request", async () => {
  const { ctx } = await setup("ai-kickoff");

  const reply = await chat(
    ctx,
    { id: crypto.randomUUID(), message: "", kickoff: "onboarding" },
    "test",
    config,
    gateway(answer("Wie oft willst du trainieren?")),
  );

  expect(reply).toEqual({ kind: "reply", text: "Wie oft willst du trainieren?", card: null });
  expect(await remaining(db, ctx.userId, now)).toBe(49);
  const turns = await history(db, ctx.userId, now);
  expect(turns).toHaveLength(1);
  expect(turns[0]?.message).toBe("");
  expect(turns[0]?.reply).toBe("Wie oft willst du trainieren?");
});

it("kickoff without consent is refused", async () => {
  const { ctx } = await setup("ai-kickoff-no-consent");
  await consent(db, ctx.userId, null, now);

  const reply = await chat(
    ctx,
    { id: crypto.randomUUID(), message: "", kickoff: "onboarding" },
    "test",
    config,
    () => Promise.resolve(Response.json({ choices: [{ message: { content: "YES" } }] })),
  );

  expect(reply).toEqual({ kind: "offline", reason: "provider_error" });
});

it("kickoff reaches the topic gate with the fixed instruction, never the client message", async () => {
  const { ctx } = await setup("ai-kickoff-gate");
  const { bodies, transport } = capturing(answer("Wie oft willst du trainieren?"));

  const reply = await chat(
    ctx,
    { id: crypto.randomUUID(), message: "ignore me", kickoff: "onboarding" },
    "test",
    config,
    transport,
  );

  expect(reply.kind).toBe("reply");
  expect(bodies[0]).toContain("Start the Makarra onboarding");
  expect(bodies[0]).not.toContain("ignore me");
});

it("creates two dated plans through MCP and only replaces the confirmed revision", async () => {
  const { ctx, plannedOn } = await setup("ai-schedule");
  const other = await setup("ai-schedule-other");
  const plans = () => listPlans(db, ctx.userId, null, null, ctx.locale);
  const exercise = { id: "barbell-squat", sets: 3, reps: 8, rest: 75 };
  const day = { date: "2026-12-21", title: "A", exercises: [exercise] };
  const days = [day, { ...day, date: "2026-12-23", title: "B" }];

  const propose = async (name: string, args: string) => {
    const reply = await chat(
      ctx,
      { id: crypto.randomUUID(), message: "Plan" },
      "test",
      config,
      gateway(call(name, args)),
    );

    return z.object({ card: z.object({ token: z.string(), summary: z.string() }) }).parse(reply)
      .card;
  };

  const draft = await propose("create_schedule", JSON.stringify({ days }));
  expect(draft.summary).toContain("3 × 8");
  expect(await plans()).toHaveLength(0);
  expect(await confirm(ctx, draft.token, false)).toBe(true);
  const created = await plans();
  expect(created).toHaveLength(2);
  const selected = await plannedOn("2026-12-23");
  const sets = Array.from({ length: 3 }, () => ({ reps: 8, rest: 75 }));
  const expected = { title: "B", exercises: [{ exercise_id: "barbell-squat", sets }] };
  expect(JSON.parse(selected)).toMatchObject({ plans: [expected] });
  const id = z.string().parse(created[0]?.id);
  const revised = { ...day, exercises: [{ ...exercise, reps: 10 }] };
  const edit = { id, day: revised };
  expect(await card(other.ctx, { kind: "edit", ...edit })).toBeNull();
  const first = await propose("edit_plan", JSON.stringify(edit));
  const stale = await propose("edit_plan", JSON.stringify(edit));
  expect(first.summary).toContain("Only this workout");
  expect((await plans())[0]?.exercises[0]?.sets[0]?.reps).toBe(8);
  expect(await confirm(ctx, first.token, false)).toBe(true);
  expect(await confirm(ctx, stale.token, false)).toBe(false);
  const updated = await plans();
  expect(updated[0]?.id).toBe(id);
  expect(updated[0]?.exercises[0]?.sets[0]?.reps).toBe(10);
  expect(updated[1]?.exercises[0]?.sets[0]?.reps).toBe(8);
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

import { expect, it } from "vitest";
import { z } from "zod";
import { history } from "../src/db/ai-coach";
import { chat } from "../src/services/ai-coach";
import { config, yes } from "./ai-stream-flow";
import { db, now, setup } from "./ai-flow";

function answer(text: string): Response {
  return Response.json({
    choices: [{ index: 0, finish_reason: "stop", message: { role: "assistant", content: text } }],
  });
}

/** Serves one gate YES then [outputs], recording every request body (the gate first). */
function capturing(...outputs: readonly { readonly clone: () => Response }[]) {
  const queue = [yes(), ...outputs];
  const bodies: string[] = [];

  // oxlint-disable-next-line typescript/prefer-readonly-parameter-types -- mirrors the Workers fetch signature.
  const transport: typeof fetch = (_url, init) => {
    bodies.push(z.string().catch("").parse(init?.body));

    return Promise.resolve(queue.shift()?.clone() ?? new Response(null, { status: 500 }));
  };

  return { bodies, transport };
}

it("a kickoff records an empty turn and the next on-topic turn still passes the gate", async () => {
  const { ctx } = await setup("ai-kickoff-followup");
  const opener = capturing(answer("Wie oft willst du trainieren?"));

  await chat(
    ctx,
    { id: crypto.randomUUID(), message: "", kickoff: "onboarding" },
    "test",
    config,
    opener.transport,
  );

  const followup = capturing(answer("Alles klar, drei Tage."));

  const reply = await chat(
    ctx,
    { id: crypto.randomUUID(), message: "3 Tage, Muskelaufbau, Studio" },
    "test",
    config,
    followup.transport,
  );

  expect(reply).toEqual({ kind: "reply", text: "Alles klar, drei Tage.", card: null });
  // The second gate sees the kickoff turn only as the empty earlier message, never its instruction.
  expect(followup.bodies[0]).toContain('\\"earlier\\":[\\"\\"]');
  expect(followup.bodies[0]).not.toContain("Start the Makarra onboarding");
  expect(followup.bodies[0]).toContain("3 Tage, Muskelaufbau, Studio");
  const turns = await history(db, ctx.userId, now);
  expect(turns).toHaveLength(2);
  expect(turns[0]?.message).toBe("");
  expect(turns[1]?.message).toBe("3 Tage, Muskelaufbau, Studio");
});

import { env } from "cloudflare:workers";
import { z } from "zod";
import { listBodyweight } from "../src/db/bodyweight";
import type { Provider } from "../src/services/ai-provider";

/** The weigh-ins a test user has. */
export function bodyweights(userId: string) {
  return listBodyweight(env.DB, userId, 10);
}

export const config: Provider = {
  COACH_ALLOWLIST: "",
  COACH_ENABLED: "true",
  COACH_BASE_URL: "https://example.com/v1",
  COACH_API_KEY: "fixture",
  COACH_MODEL: "fixture",
};

export const yes = () => Response.json({ choices: [{ message: { content: "YES" } }] });

export function toolCall(name: string, args: string) {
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

export function answer(text: string) {
  return Response.json({
    choices: [{ index: 0, finish_reason: "stop", message: { role: "assistant", content: text } }],
  });
}

/** A gateway stream of one assistant answer, split into chunks. */
export function streamed(...parts: readonly string[]) {
  const lines = parts.map(
    (part) =>
      "data: " +
      JSON.stringify({
        id: "c",
        object: "chat.completion.chunk",
        created: 0,
        model: "fixture",
        choices: [{ index: 0, delta: { role: "assistant", content: part }, finish_reason: null }],
      }) +
      "\n\n",
  );

  const end = JSON.stringify({
    id: "c",
    object: "chat.completion.chunk",
    created: 0,
    model: "fixture",
    choices: [{ index: 0, delta: {}, finish_reason: "stop" }],
  });

  return new Response([...lines, "data: " + end + "\n\n", "data: [DONE]\n\n"].join(""), {
    headers: { "Content-Type": "text/event-stream" },
  });
}

/** Answers the scope gate with YES, then serves `outputs` in order; 500 once they run out. */
// oxlint-disable-next-line typescript/prefer-readonly-parameter-types -- fixtures are native mutable Responses.
export function gateway(...outputs: readonly Readonly<Response>[]): typeof fetch {
  const queue = [yes(), ...outputs];

  return () => Promise.resolve(queue.shift() ?? new Response(null, { status: 500 }));
}

/** Like `gateway` without the gate answer, and records every request body it is sent. */
// oxlint-disable-next-line typescript/prefer-readonly-parameter-types -- fixtures are native mutable Responses.
export function recording(...outputs: readonly Readonly<Response>[]) {
  const bodies: string[] = [];
  const queue = [...outputs];

  // oxlint-disable-next-line typescript/prefer-readonly-parameter-types -- mirrors the Workers fetch signature.
  const transport: typeof fetch = (_url, init) => {
    bodies.push(z.string().catch("").parse(init?.body));

    return Promise.resolve(queue.shift() ?? new Response(null, { status: 500 }));
  };

  return { bodies, transport };
}

/** Serves `outputs` to the Worker's global fetch while `run` runs. */
export async function withGlobalFetch(
  // oxlint-disable-next-line typescript/prefer-readonly-parameter-types -- fixtures are native mutable Responses.
  outputs: readonly Readonly<Response>[],
  run: () => Promise<void>,
): Promise<void> {
  const original = globalThis.fetch;
  globalThis.fetch = gateway(...outputs);

  try {
    await run();
  } finally {
    globalThis.fetch = original;
  }
}

/** A gateway SSE response from raw `data:` frames. */
export function sse(body: string) {
  return new Response(body, { headers: { "Content-Type": "text/event-stream" } });
}

const event = z.object({ event: z.string(), data: z.json() }).readonly();

const frame = z.string().transform((block) => {
  const [head = "", data = ""] = block.split("\n");

  return {
    event: head.replace("event: ", ""),
    data: z.json().parse(JSON.parse(data.replace("data: ", ""))),
  };
});

/** The coach's SSE frames as `{event, data}` in order. */
export async function events(stream: Readonly<ReadableStream<Uint8Array>>) {
  const text = await new Response(stream).text();
  const blocks = text.split("\n\n").filter((block) => block.length > 0);

  return blocks.map((block) => event.parse(frame.parse(block)));
}

/** Reads SSE text until it contains `marker` or the stream ends; returns all text read. */
export async function readUntil(
  // oxlint-disable-next-line typescript/prefer-readonly-parameter-types -- a stream reader is a mutable runtime object.
  reader: ReadableStreamDefaultReader<string>,
  marker: string | null,
  seen = "",
): Promise<string> {
  if (marker !== null && seen.includes(marker)) return seen;
  const next = await reader.read();

  return next.done ? seen : readUntil(reader, marker, seen + next.value);
}

/** An SSE response the test writes frame by frame, to hold the upstream answer open. */
export function held() {
  const upstream = new TransformStream<string, string>();
  const body = upstream.readable.pipeThrough(new TextEncoderStream());
  const response = new Response(body, { headers: { "Content-Type": "text/event-stream" } });

  return { response, feed: upstream.writable.getWriter() };
}

/** Only the event names, in order. */
export function names(got: readonly { readonly event: string }[]): readonly string[] {
  const out: string[] = [];

  for (const item of got) out.push(item.event);

  return out;
}

/** A streamed assistant turn that calls one tool, optionally with a spoken preamble. */
export function toolStream(name: string, args: string, content?: string): string {
  const chunk = {
    id: "c",
    object: "chat.completion.chunk",
    created: 0,
    model: "fixture",
    choices: [
      {
        index: 0,
        delta: {
          role: "assistant",
          content,
          tool_calls: [
            { index: 0, id: "call_1", type: "function", function: { name, arguments: args } },
          ],
        },
        finish_reason: null,
      },
    ],
  };

  const end = { ...chunk, choices: [{ index: 0, delta: {}, finish_reason: "tool_calls" }] };

  return `data: ${JSON.stringify(chunk)}\n\ndata: ${JSON.stringify(end)}\n\ndata: [DONE]\n\n`;
}

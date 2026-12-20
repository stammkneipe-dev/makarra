import type { ToolContext } from "../mcp/tool-kit";
import type { Card } from "./ai-actions";
import { chat, messageSchema } from "./ai-coach";
import { legacyReply } from "./ai-legacy";
import type { Failure, Provider } from "./ai-provider";
import type { z } from "zod";

type Input = Readonly<z.infer<typeof messageSchema>>;

type Event =
  | { readonly event: "status"; readonly data: { readonly step: "thinking" } }
  | { readonly event: "status"; readonly data: { readonly step: "reading"; readonly tool: string } }
  | { readonly event: "delta"; readonly data: { readonly text: string } }
  | { readonly event: "card"; readonly data: Card }
  | { readonly event: "done"; readonly data: { readonly text: string; readonly card: Card | null } }
  | {
      readonly event: "error";
      readonly data: {
        readonly code: "coach_offline";
        readonly reason: string;
        readonly retryAfter: number;
      };
    };

function frame(item: Event): Uint8Array {
  return new TextEncoder().encode(`event: ${item.event}\ndata: ${JSON.stringify(item.data)}\n\n`);
}

/**
 * The coach turn as Server-Sent Events (contract: status*, delta*, card?, then done or error).
 * Quota, consent and recording run inside `chat`, exactly as on the JSON path.
 */
export function streamChat(
  ctx: ToolContext,
  input: Input,
  provider: string,
  config: Provider,
  transport: typeof fetch = fetch,
): ReadableStream<Uint8Array> {
  const { readable, writable } = new TransformStream<Uint8Array, Uint8Array>();
  const writer = writable.getWriter();
  let open = true;

  const send = (item: Event) => {
    if (open) writer.write(frame(item)).catch(() => (open = false));
  };

  const run = async () => {
    send({ event: "status", data: { step: "thinking" } });

    const result = await chat(ctx, input, provider, config, transport, {
      reading: (tool) => {
        send({ event: "status", data: { step: "reading", tool } });
      },
      delta: (text) => {
        if (text.length > 0) send({ event: "delta", data: { text } });
      },
    }).catch((): Failure => ({ kind: "offline", reason: "provider_error" }));

    if (result.kind === "offline")
      send({
        event: "error",
        data: { code: "coach_offline", reason: result.reason, retryAfter: result.retryAfter ?? 60 },
      });
    else {
      if (result.card !== null) send({ event: "card", data: result.card });
      send({ event: "done", data: { text: result.text, card: result.card } });
    }

    await writer.close().catch((): void => {
      open = false;
    });
  };

  // The open response keeps the request alive until the stream closes.
  void run();

  return readable;
}

/**
 * POST /api/coach/messages after auth and consent: 400 JSON for a bad body, then SSE when the
 * client asks for it, else today's JSON.
 */
export async function coachResponse(
  ctx: ToolContext,
  // oxlint-disable-next-line typescript/prefer-readonly-parameter-types -- Zod's JSON type is mutable; it is only parsed here.
  body: z.core.util.JSONType,
  provider: string,
  config: Provider,
  streamed: boolean,
): Promise<Response> {
  const headers = { "Cache-Control": "no-store" };
  const parsed = messageSchema.safeParse(body);

  if (!parsed.success) return Response.json({ error: { code: "validation" } }, { status: 400 });
  const input = parsed.data;

  if (streamed)
    return new Response(streamChat(ctx, input, provider, config), {
      headers: { ...headers, "Content-Type": "text/event-stream", "X-Accel-Buffering": "no" },
    });
  const result = await chat(ctx, input, provider, config);

  if (result.kind === "reply") return Response.json(legacyReply(result), { headers });
  const retryAfter = result.retryAfter ?? 60;

  return Response.json(
    { error: { code: "coach_offline", reason: result.reason, retryAfter } },
    { status: 503, headers: { ...headers, "Retry-After": String(retryAfter) } },
  );
}

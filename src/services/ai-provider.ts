import type { OpenAI } from "openai";
import { z } from "zod";

const bindings = z.object({
  COACH_BASE_URL: z.url({ protocol: /^https$/u }),
  COACH_API_KEY: z.string().min(1),
  COACH_MODEL: z.string().min(1),
  COACH_ENABLED: z.literal("true"),
  COACH_ALLOWLIST: z.string(),
});

export type Provider = Readonly<z.infer<typeof bindings>>;

/** `*` admits every signed-in account; otherwise a comma-separated list of user ids. */
function admitted(allowlist: string, user: string): boolean {
  if (allowlist.trim() === "*") return true;

  const ids = allowlist
    .split(",")
    .map((value) => value.trim())
    .filter((value) => value.length > 0);

  return ids.includes(user);
}

// oxlint-disable-next-line typescript/prefer-readonly-parameter-types -- Worker bindings include mutable D1 and Fetcher handles; Zod only reads the coach keys.
export function provider(env: Env, user: string): Provider | null {
  const config = bindings.safeParse(env);

  if (!config.success || !admitted(config.data.COACH_ALLOWLIST, user)) return null;

  const url = new URL(config.data.COACH_BASE_URL);

  return url.username || url.password || url.search || url.hash ? null : config.data;
}

const profiles = new Map([
  [
    "ai-gateway.vercel.sh",
    {
      name: "Vercel Inc. (Wafer)",
      region: "US",
      privacy: "https://vercel.com/legal/privacy-policy",
      zdr: true,
    },
  ],
  [
    "openrouter.ai",
    {
      name: "OpenRouter, Inc.",
      region: "US",
      privacy: "https://openrouter.ai/privacy",
      zdr: false,
    },
  ],
  [
    "opencode.ai",
    {
      name: "OpenCode Go",
      region: "US",
      privacy: "https://opencode.ai/legal/privacy-policy",
      zdr: false,
    },
  ],
]);

export function profile(config: Provider) {
  const url = new URL(config.COACH_BASE_URL);

  const info = profiles.get(url.host) ?? {
    name: url.host,
    region: "?",
    privacy: url.origin,
    zdr: false,
  };

  return {
    id: url.href,
    name: info.name,
    region: info.region,
    privacy: info.privacy,
    zdr: info.zdr,
  };
}

const envelope = z.object({
  choices: z.array(z.object({ message: z.object({ content: z.string().min(1) }) })),
});

const failure = z.object({ error: z.object({ code: z.coerce.number().optional() }) });

export type Failure = {
  readonly kind: "offline";
  readonly retryAfter?: number;
  readonly reason: "provider_limit" | "provider_error" | "daily_limit";
};

export type Completion = { readonly kind: "text"; readonly text: string } | Failure;

export type Complete = (system: string, message: string, limit: number) => Promise<Completion>;

export function offline(status: number): Failure {
  if ([400, 401, 404].includes(status)) console.error("coach configuration error", status);

  return {
    kind: "offline",
    reason: [402, 403, 429].includes(status) ? "provider_limit" : "provider_error",
  };
}

async function decode(response: Pick<Response, "json">): Promise<Completion> {
  const body = z.json().parse(await response.json());
  const error = failure.safeParse(body);

  if (error.success) return offline(error.data.error.code ?? 500);

  if (z.object({ error: z.json() }).safeParse(body).success) {
    console.error("coach upstream embedded error");

    return offline(500);
  }

  const text = envelope.parse(body).choices[0]?.message.content;

  return text === undefined ? offline(500) : { kind: "text", text: text.trim() };
}

type Message = Readonly<OpenAI.ChatCompletionMessageParam>;

/** One plain chat completion: no tools, reasoning off, no streaming. */
async function post(
  config: Provider,
  transport: typeof fetch,
  // oxlint-disable-next-line typescript/prefer-readonly-parameter-types -- OpenAI message params are mutable SDK types.
  messages: readonly Message[],
  limit: number,
  timeout: number,
): Promise<Completion> {
  try {
    if (timeout <= 0) return offline(500);

    const response = await transport(
      config.COACH_BASE_URL.replace(/\/$/u, "") + "/chat/completions",
      {
        method: "POST",
        redirect: "manual",
        signal: AbortSignal.timeout(timeout),
        headers: {
          "Content-Type": "application/json",
          Authorization: `Bearer ${config.COACH_API_KEY}`,
        },
        body: JSON.stringify({
          model: config.COACH_MODEL,
          max_tokens: limit,
          temperature: 0,
          // Reasoning models spend the whole budget thinking and return empty content.
          reasoning: { enabled: false },
          messages,
        }),
      },
    );

    if (!response.ok) {
      console.error("coach upstream", response.status, limit);

      return offline(response.status);
    }

    return await decode(response);
  } catch (error) {
    console.error("coach failure", limit, error instanceof Error ? error.name : "unknown");

    return offline(500);
  }
}

export function client(config: Provider, transport: typeof fetch = fetch): Complete {
  const deadline = Date.now() + 45000;

  return (system, message, limit) =>
    post(
      config,
      transport,
      [
        { role: "system", content: system },
        { role: "user", content: message },
      ],
      limit,
      Math.min(20000, deadline - Date.now()),
    );
}

/** A last completion over a whole transcript, without tools; used when the tool budget is spent. */
export function finish(
  config: Provider,
  transport: typeof fetch,
  // oxlint-disable-next-line typescript/prefer-readonly-parameter-types -- OpenAI message params are mutable SDK types.
  messages: readonly Message[],
  limit: number,
  timeout: number,
): Promise<Completion> {
  return post(config, transport, messages, limit, timeout);
}

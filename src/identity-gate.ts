import type { z } from "zod";

/**
 * Talos and Keto behind gate.auth.stammkneipe.dev (identity/deploy/README.md, #81). The gate wants
 * the Worker's client certificate, which only the IDENTITY_GATE mTLS binding sends, and the header
 * secret. Every call ends in an answer or in "unavailable": a timeout, a network error, a non-2xx
 * status, or a body outside the schema. Callers never turn "unavailable" into a 401.
 */
const GATE_ORIGIN = "https://gate.auth.stammkneipe.dev";
const GATE_HEADER = "X-Identity-Gate";
const GATE_TIMEOUT_MS = 2000;

export interface IdentityGate {
  readonly fetcher: Readonly<Fetcher>;
  readonly secret: string;
}

export type GateMethod = "GET" | "POST" | "PUT" | "DELETE";

export type GateResult<T> =
  | { readonly kind: "ok"; readonly value: T }
  | { readonly kind: "unavailable" };

export const GATE_UNAVAILABLE = { kind: "unavailable" } as const satisfies GateResult<never>;

export function identityGate(
  // oxlint-disable-next-line typescript/prefer-readonly-parameter-types -- Fetcher is the runtime's binding type; no readonly mapping of it is a Fetcher again.
  env: Pick<Env, "IDENTITY_GATE" | "IDENTITY_GATE_SECRET">,
): IdentityGate {
  return { fetcher: env.IDENTITY_GATE, secret: env.IDENTITY_GATE_SECRET };
}

/** The path without its query: tuple queries name users, and no log line needs them. */
function logPath(path: string): string {
  return path.split("?")[0] ?? "";
}

async function gateResponse(
  gate: IdentityGate,
  method: GateMethod,
  path: string,
  json: string | undefined,
): Promise<Response | undefined> {
  const headers = new Headers({ [GATE_HEADER]: gate.secret, accept: "application/json" });

  if (json !== undefined) headers.set("content-type", "application/json");

  // Talos must not answer a verify from its own cache; Makarra keeps the cache (D1, 10 minutes).
  if (path.includes("apiKeys:verify")) headers.set("Cache-Control", "no-cache");

  try {
    const response = await gate.fetcher.fetch(GATE_ORIGIN + path, {
      method,
      headers,
      body: json ?? null,
      signal: AbortSignal.timeout(GATE_TIMEOUT_MS),
    });

    if (response.ok) return response;

    console.warn("identity gate", method, logPath(path), response.status);
  } catch {
    console.warn("identity gate", method, logPath(path), "unreachable");
  }

  return undefined;
}

/** One gate call whose 2xx body is read with `schema`. */
export async function gateJson<S extends z.ZodType>(
  gate: IdentityGate,
  method: GateMethod,
  path: string,
  schema: S,
  json?: string,
): Promise<GateResult<z.infer<S>>> {
  const response = await gateResponse(gate, method, path, json);

  if (response === undefined) return GATE_UNAVAILABLE;

  try {
    const parsed = schema.safeParse(await response.json());

    if (parsed.success) return { kind: "ok", value: parsed.data };
  } catch {
    // A body that is not JSON is the same contract break as one outside the schema.
  }

  console.warn("identity gate", method, logPath(path), "unexpected body");

  return GATE_UNAVAILABLE;
}

/** One gate call whose body does not matter, such as a Keto write (201) or delete (204). */
export async function gateSend(
  gate: IdentityGate,
  method: GateMethod,
  path: string,
  json?: string,
): Promise<GateResult<true>> {
  const response = await gateResponse(gate, method, path, json);

  if (response === undefined) return GATE_UNAVAILABLE;

  await response.body?.cancel();

  return { kind: "ok", value: true };
}

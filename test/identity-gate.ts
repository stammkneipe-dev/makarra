import { WorkerEntrypoint } from "cloudflare:workers";

/**
 * The identity gate for the tests, in place of Traefik at gate.auth.stammkneipe.dev: vitest.config.ts
 * binds it as IDENTITY_GATE where production binds the mTLS certificate. It lets through exactly the
 * paths from identity/deploy/README.md to the Talos double (test/talos-double.ts) and the Keto double
 * (test/keto-double.ts); a missing or wrong X-Identity-Gate header and any other path get Traefik's
 * 404.
 *
 * Test files run concurrently against one gate, so the switches are scoped by a match string:
 * `POST /__test/down {"match", "down"}` fails every gate request whose method, URL, or body
 * contains it with a 502, and `GET /__test/calls?match=` counts them. `POST /__test/expire` goes to
 * the Talos double. The switches need no header; only the tests reach them.
 *
 * Auxiliary Workers load plain JavaScript without module resolution, so this file imports nothing
 * beyond the runtime.
 */

interface GateEnv {
  readonly GATE_SECRET: string;
  readonly TALOS: Fetcher;
  readonly KETO: Fetcher;
}

interface DownSwitch {
  readonly match?: string;
  readonly down?: boolean;
}

type Upstream = "talos" | "keto" | "none";

const REVOKE_PATH =
  /^\/v2alpha1\/admin\/issuedApiKeys\/[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}%3Arevoke$/u;

const KETO_READ_PATHS: ReadonlySet<string> = new Set([
  "/relation-tuples/check",
  "/relation-tuples/check/openapi",
  "/relation-tuples",
]);

const downMatches = new Set<string>();
const seen: string[] = [];

function notFound(): Response {
  return new Response("404 page not found", { status: 404 });
}

/** The Traefik routers of the gate, as compose.prod.yaml in the identity repo declares them. */
function upstream(method: string, path: string): Upstream {
  if (method === "POST" && path === "/v2alpha1/admin/apiKeys:verify") return "talos";

  if ((method === "GET" || method === "POST") && path === "/v2alpha1/admin/issuedApiKeys")
    return "talos";

  if (method === "POST" && REVOKE_PATH.test(path)) return "talos";

  if (method === "GET" && KETO_READ_PATHS.has(path)) return "keto";

  if ((method === "PUT" || method === "DELETE") && path === "/admin/relation-tuples") return "keto";

  return "none";
}

async function downSwitch(body: string): Promise<Response> {
  let parsed: DownSwitch = {};

  try {
    parsed = await new Response(body).json<DownSwitch>();
  } catch {
    return Response.json({ error: "invalid_json" }, { status: 400 });
  }

  const match = parsed.match ?? "";

  if (match === "") return Response.json({ error: "match_required" }, { status: 400 });

  if (parsed.down === false) downMatches.delete(match);
  else downMatches.add(match);

  return Response.json({ down: [...downMatches] });
}

function callCount(href: string): Response {
  const match = new URL(href).searchParams.get("match") ?? "";
  let calls = 0;

  for (const entry of seen) if (entry.includes(match)) calls += 1;

  return Response.json({ calls });
}

export class IdentityGateDouble extends WorkerEntrypoint<GateEnv> {
  // oxlint-disable-next-line typescript/prefer-readonly-parameter-types -- the Workers runtime hands the entrypoint its mutable native Request.
  public override async fetch(request: Request): Promise<Response> {
    const url = new URL(request.url);
    const body = await request.text();

    if (request.method === "POST" && url.pathname === "/__test/down") return downSwitch(body);

    if (request.method === "GET" && url.pathname === "/__test/calls") return callCount(url.href);

    if (request.method === "POST" && url.pathname === "/__test/expire")
      return this.env.TALOS.fetch(url.href, { method: "POST", body });

    if (request.headers.get("X-Identity-Gate") !== this.env.GATE_SECRET) return notFound();

    const target = upstream(request.method, url.pathname);

    if (target === "none") return notFound();

    const entry = request.method + " " + url.pathname + url.search + " " + body;

    seen.push(entry);

    for (const match of downMatches)
      if (entry.includes(match)) return new Response("Bad Gateway", { status: 502 });

    // Traefik strips the gate header; the services never see it.
    const forwarded = { method: request.method, body: body === "" ? null : body };

    return (target === "talos" ? this.env.TALOS : this.env.KETO).fetch(url.href, forwarded);
  }
}

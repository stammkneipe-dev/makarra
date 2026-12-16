import type { Context, ErrorHandler, MiddlewareHandler } from "hono";
import { bodyLimit } from "hono/body-limit";
import {
  type ClientPlatform,
  evaluateClient,
  parseClientVersion,
  readVersionGate,
} from "./domain/client-version";
import { clientOutdatedBody, errorBody } from "./http";

/**
 * Request bodies above this are refused before any route reads them. The largest valid body, a
 * session at its Zod caps (50 entries of 110 sets, escaped notes), stays under 1.3 MB.
 */
export const MAX_BODY_BYTES = 2 * 1024 * 1024;

/** validation, not a new code: installed apps decode only the codes they know. */
export const bodyLimited: MiddlewareHandler = bodyLimit({
  maxSize: MAX_BODY_BYTES,
  // oxlint-disable-next-line typescript/prefer-readonly-parameter-types -- Hono owns the onError contract; its Context is a mutable router type that no readonly mapping can express.
  onError: (c: Context) => c.json(errorBody("validation", "Request body is too large."), 413),
});

/**
 * HSTS, MIME-sniffing and referrer hardening on every Hono response. The max-age alone is safe to
 * ship; includeSubDomains waits until every stammkneipe.dev subdomain is known to serve HTTPS.
 */
// oxlint-disable-next-line typescript/prefer-readonly-parameter-types -- Hono owns the middleware contract; its Context is a mutable router type that no readonly mapping can express.
export const securityHeaders: MiddlewareHandler = async (c, next) => {
  await next();
  c.header("Strict-Transport-Security", "max-age=31536000");
  c.header("X-Content-Type-Options", "nosniff");
  c.header("Referrer-Policy", "strict-origin-when-cross-origin");
};

// oxlint-disable-next-line typescript/prefer-readonly-parameter-types -- Hono owns the onError contract; its Context is a mutable router type that no readonly mapping can express.
export const unexpectedFailure: ErrorHandler = (_error, c) =>
  c.json(errorBody("internal", "Unexpected failure."), 500);

/** The one binding the gate reads, so a test can mount it on a small Hono app. */
export type ClientGateBindings = { readonly CLIENT_VERSION_GATE: string };

/** One structured line per self-named client request: the input for counting platform and version. */
function logClient(platform: ClientPlatform, version: string, build: string): void {
  console.warn("client request", platform, version, build);
}

/** One warning per distinct unusable config per isolate: visible to ops, no per-request spam. */
const warnedGateConfigs = new Set<string>();

function warnIgnoredGate(raw: string, ignored: readonly string[]): void {
  if (ignored.length === 0 || warnedGateConfigs.has(raw)) return;

  warnedGateConfigs.add(raw);
  console.warn("client gate config ignored", ignored.join(","));
}

/**
 * Reads `X-Makarra-Client` at the boundary and refuses a build below its platform's minimum with
 * 426 and `client_outdated`. No header, an unparseable one, or no configured minimum passes: web,
 * MCP, and API-key callers are unaffected, and installed apps keep working until a minimum is set.
 */
export function clientVersionGate(): MiddlewareHandler<{ Bindings: ClientGateBindings }> {
  // oxlint-disable-next-line typescript/prefer-readonly-parameter-types -- Hono owns the middleware contract; its Context is a mutable router type that no readonly mapping can express.
  return (c, next) => {
    const client = parseClientVersion(c.req.header("X-Makarra-Client"));

    if (client.kind === "unknown") return next();

    logClient(client.platform, client.version, client.build);

    const rawGate = c.env.CLIENT_VERSION_GATE;
    const config = readVersionGate(rawGate);

    warnIgnoredGate(rawGate, config.ignored);

    const verdict = evaluateClient(client, config.gate);

    if (verdict.kind === "outdated") {
      return Promise.resolve(
        c.json(clientOutdatedBody(verdict.platform, verdict.minimum, verdict.storeUrl), 426),
      );
    }

    return next();
  };
}

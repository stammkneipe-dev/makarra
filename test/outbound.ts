import { WorkerEntrypoint } from "cloudflare:workers";

/**
 * The outbound service of the Worker under test and of the tests in its isolate. It routes every
 * fetch by host to an auxiliary Worker over a service binding: loopback hosts reach the signing
 * OIDC provider from test/oidc-provider.ts, which takes its issuer from the request origin, so
 * each loopback port is a separate issuer (vitest.config.ts uses one for the test provider, one
 * for legacy Access accounts, and one for Ory). Any other host gets a 502, so an unexpected
 * outbound call fails its test instead of leaving the machine.
 *
 * Auxiliary Workers load plain JavaScript without module resolution, so this file imports nothing
 * beyond the runtime.
 */

interface RouterEnv {
  readonly OIDC_PROVIDER: Fetcher;
  readonly STRAVA_PROVIDER: Fetcher;
  readonly HUB_PROVIDER: Fetcher;
}

const OIDC_HOSTS: ReadonlySet<string> = new Set(["127.0.0.1", "localhost", "[::1]"]);

/** Strava's two hosts reach the local double; no test ever leaves the machine. */
const STRAVA_HOSTS: ReadonlySet<string> = new Set(["www.strava.com", "strava.com"]);

/** The shared hub double; only tests use this host. */
const HUB_HOSTS: ReadonlySet<string> = new Set(["strava-hub.test"]);

export class OutboundRouter extends WorkerEntrypoint<RouterEnv> {
  // oxlint-disable-next-line typescript/prefer-readonly-parameter-types -- the Workers runtime hands the entrypoint its mutable native Request.
  public override fetch(request: Request): Promise<Response> | Response {
    const { hostname, pathname } = new URL(request.url);

    if (OIDC_HOSTS.has(hostname)) {
      // A loopback hub URL lets tests exercise the contract's HTTP loopback form without OIDC.
      if (pathname.startsWith("/v1/")) return this.env.HUB_PROVIDER.fetch(request);

      return this.env.OIDC_PROVIDER.fetch(request);
    }

    if (STRAVA_HOSTS.has(hostname)) return this.env.STRAVA_PROVIDER.fetch(request);

    if (HUB_HOSTS.has(hostname)) return this.env.HUB_PROVIDER.fetch(request);

    return Response.json({ error: "unexpected_outbound", host: hostname }, { status: 502 });
  }
}

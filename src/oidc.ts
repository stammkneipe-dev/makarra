import * as oidc from "openid-client";
import { z } from "zod";

export type OidcVars = Readonly<Record<string, string | undefined>>;

export interface OidcProviderConfig {
  readonly id: string;
  readonly displayName: string;
  /** One line under the login button, e.g. which accounts the provider takes. */
  readonly hint: string | undefined;
  readonly issuer: string;
  readonly clientId: string;
  readonly clientSecret: string;
  readonly redirectUri: string;
  readonly scopes: readonly string[];
  readonly requireEmailVerified: boolean;
  readonly idTokenAlg: "RS256" | "ES256" | "PS256" | "EdDSA";
}

export interface OidcChecks {
  readonly state: string;
  readonly nonce: string;
  readonly verifier: string;
}

export interface IdentityClaims {
  readonly iss: string;
  readonly sub: string;
  readonly email: string;
  readonly email_verified?: boolean | undefined;
}

const IdentityClaimsSchema = z.object({
  iss: z.string(),
  sub: z.string().min(1).max(255),
  email: z.email().max(254),
  email_verified: z.boolean().optional(),
});

export const ProviderIdSchema = z
  .string()
  .regex(/^[\w-]+$/u)
  .min(1)
  .max(40);

const ScopeSchema = z.string().regex(/^[\w.:/-]+$/u);

// Loopback HTTP stands in for a production IdP during wrangler dev and the
// auth tests; every other endpoint must be HTTPS without credentials.
const LOOPBACK_HOSTS: ReadonlySet<string> = new Set(["localhost", "127.0.0.1", "[::1]"]);

export function safeOidcUrl(value: string): boolean {
  const parsed = z.url().safeParse(value);

  if (!parsed.success) return false;

  const url = new URL(parsed.data);

  return (
    url.username === "" &&
    url.password === "" &&
    url.hash === "" &&
    (url.protocol === "https:" || (url.protocol === "http:" && LOOPBACK_HOSTS.has(url.hostname)))
  );
}

type OidcVarBag = { [key: string]: string | undefined };

/**
 * Projects the OIDC_* string vars out of the bindings. Every other binding is
 * dropped; a non-string OIDC_* binding reads as absent and fails provider
 * parsing loudly.
 */
// oxlint-disable-next-line typescript/prefer-readonly-parameter-types -- the generated Env bag carries mutable runtime bindings (DB, test migrations); only its OIDC_* strings are read here.
export function oidcVars(env: Env) {
  const vars: OidcVarBag = {};

  for (const [key, value] of Object.entries(env)) {
    if (!key.startsWith("OIDC_")) continue;

    const parsed = z.string().safeParse(value);
    vars[key] = parsed.success ? parsed.data : undefined;
  }

  return vars;
}

function varKey(id: string, name: string): string {
  return "OIDC_" + id.toUpperCase().replaceAll("-", "_") + "_" + name;
}

function parseScopes(raw: string | undefined): string[] {
  return z
    .array(ScopeSchema)
    .nonempty()
    .refine(
      (scopes: readonly string[]) =>
        scopes.includes("openid") && new Set(scopes).size === scopes.length,
    )
    .parse((raw ?? "openid email").split(/\s+/u));
}

function parseProvider(env: OidcVars, id: string): OidcProviderConfig {
  // Wrangler passes unset optional vars as empty strings; treat them as absent.
  const read = (name: string): string | undefined => {
    const value = env[varKey(id, name)];

    return value === "" ? undefined : value;
  };

  const issuer = z
    .string()
    .refine(
      (value) =>
        safeOidcUrl(value) && !value.includes("/.well-known/") && new URL(value).search === "",
    )
    .parse(read("ISSUER"));

  const redirectUri = z
    .string()
    .refine((value) => {
      if (!safeOidcUrl(value)) return false;

      const url = new URL(value);

      return url.pathname === "/auth/oidc/" + id + "/callback" && url.search === "";
    })
    .parse(read("REDIRECT_URI"));

  return {
    id,
    issuer,
    redirectUri,
    displayName: z
      .string()
      .trim()
      .min(1)
      .max(80)
      .parse(read("DISPLAY_NAME") ?? id),
    hint: z.string().trim().min(1).max(120).optional().parse(read("HINT")),
    clientId: z.string().trim().min(1).parse(read("CLIENT_ID")),
    clientSecret: z.string().trim().min(1).parse(read("CLIENT_SECRET")),
    scopes: parseScopes(read("SCOPES")),
    requireEmailVerified: z
      .enum(["true", "false"])
      .transform((value) => value === "true")
      .parse(read("REQUIRE_EMAIL_VERIFIED") ?? "true"),
    idTokenAlg: z.enum(["RS256", "ES256", "PS256", "EdDSA"]).parse(read("ID_TOKEN_ALG") ?? "RS256"),
  };
}

/**
 * Parses the provider list from the OIDC_* vars. A broken entry throws, so a
 * half-configured app fails its routes instead of serving silently.
 */
export function parseOidcProviders(env: OidcVars): readonly OidcProviderConfig[] {
  const ids = z
    .array(ProviderIdSchema)
    .nonempty()
    .refine(
      (values: readonly string[]) => new Set(values).size === values.length,
      "duplicate OIDC provider id",
    )
    .parse((env["OIDC_PROVIDERS"] ?? "").split(",").map((id) => id.trim()));

  return ids.map((id) => parseProvider(env, id));
}

export function findProvider(vars: OidcVars, providerId: string): OidcProviderConfig | undefined {
  return parseOidcProviders(vars).find((candidate) => candidate.id === providerId);
}

export function newLoginChecks(): OidcChecks {
  return {
    state: oidc.randomState(),
    nonce: oidc.randomNonce(),
    verifier: oidc.randomPKCECodeVerifier(),
  };
}

/** One client per provider per request; nothing is cached at module scope. */
export class OidcClient {
  private configuration: Promise<oidc.Configuration> | undefined;

  public constructor(private readonly provider: OidcProviderConfig) {}

  public async authorizationUrl(checks: OidcChecks): Promise<string> {
    const configuration = await this.getConfiguration();

    const url = oidc.buildAuthorizationUrl(configuration, {
      redirect_uri: this.provider.redirectUri,
      response_type: "code",
      scope: this.provider.scopes.join(" "),
      code_challenge_method: "S256",
      code_challenge: await oidc.calculatePKCECodeChallenge(checks.verifier),
      state: checks.state,
      nonce: checks.nonce,
    });

    if (!safeOidcUrl(url.href)) throw new Error("unsafe authorization endpoint");

    return url.href;
  }

  public async identity(callbackUrl: string, checks: OidcChecks): Promise<IdentityClaims> {
    const tokens = await oidc.authorizationCodeGrant(
      await this.getConfiguration(),
      new URL(callbackUrl),
      {
        expectedState: checks.state,
        expectedNonce: checks.nonce,
        pkceCodeVerifier: checks.verifier,
        idTokenExpected: true,
      },
    );

    const claims = tokens.claims();

    if (claims === undefined) throw new Error("no id token claims");

    return IdentityClaimsSchema.parse(claims);
  }

  private getConfiguration(): Promise<oidc.Configuration> {
    this.configuration ??= this.discover().catch(() => {
      this.configuration = undefined;
      throw new Error("OIDC provider unavailable");
    });

    return this.configuration;
  }

  private async discover(): Promise<oidc.Configuration> {
    const provider = this.provider;

    // oxlint-disable-next-line typescript/prefer-readonly-parameter-types -- Implements the library fetch boundary; native request bodies have no readonly view.
    const guardedFetch: oidc.CustomFetch = (url, options: Readonly<oidc.CustomFetchOptions>) => {
      if (!safeOidcUrl(url)) throw new Error("unsafe OIDC endpoint");

      // workerd implements no "error" redirect mode; "manual" stops openid-client
      // from following provider redirects, and a 3xx fails the request on its own.
      return fetch(url, { ...options, body: options.body ?? null, redirect: "manual" });
    };

    const execute = [oidc.enableNonRepudiationChecks];

    if (new URL(provider.issuer).protocol === "http:") {
      // oxlint-disable-next-line typescript/no-deprecated -- Library marks this API deprecated as a warning; safeOidcUrl restricts insecure requests to loopback development and test providers.
      execute.push(oidc.allowInsecureRequests);
    }

    const configuration = await oidc.discovery(
      new URL(provider.issuer),
      provider.clientId,
      { id_token_signed_response_alg: provider.idTokenAlg, [oidc.clockTolerance]: 0 },
      oidc.ClientSecretBasic(provider.clientSecret),
      {
        timeout: 5,
        [oidc.customFetch]: guardedFetch,
        execute,
      },
    );

    if (configuration.serverMetadata().issuer !== provider.issuer)
      throw new Error("unexpected OIDC issuer");

    return configuration;
  }
}

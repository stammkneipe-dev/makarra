import { WorkerEntrypoint } from "cloudflare:workers";

/**
 * A real OIDC provider for the auth flow tests, in the shape of voltonaut's
 * E5-06 provider: discovery, authorize, JWKS, and a token endpoint that signs an
 * RS256 ID token. vitest.config.ts runs it as an auxiliary Worker in the Workers
 * pool and makes it the outbound service of the Worker under test, so every
 * fetch the app and the tests make reaches it over the runtime; nothing in the
 * flow is faked.
 *
 * Identity is chosen per flow through test_* parameters on the authorize URL:
 * the test that drives the flow appends them before fetching it, which is the
 * IdP deciding who is signing in. test_signing_key=foreign signs the ID token
 * with a key that is not in the JWKS, under the published kid.
 *
 * Auxiliary Workers load plain JavaScript without module resolution, so this
 * file imports nothing beyond the runtime.
 */

type SigningKey = "published" | "foreign";

interface Authorization {
  readonly nonce: string;
  readonly challenge: string;
  readonly redirectUri: string;
  readonly subject: string;
  readonly email: string;
  readonly emailVerified: boolean;
  readonly signingKey: SigningKey;
}

interface ProviderKeys {
  readonly published: CryptoKeyPair;
  readonly foreign: CryptoKeyPair;
}

const CLIENT_ID = "test-client";
const CLIENT_SECRET = "test-secret";
const KID = "test-key";
const SIGNING = "RSASSA-PKCS1-v1_5";

const encoder = new TextEncoder();
const codes = new Map<string, Authorization>();
let providerKeys: Promise<ProviderKeys> | undefined;

async function rsaKeyPair(): Promise<CryptoKeyPair> {
  const pair = await crypto.subtle.generateKey(
    {
      name: SIGNING,
      modulusLength: 2048,
      publicExponent: new Uint8Array([1, 0, 1]),
      hash: "SHA-256",
    },
    true,
    ["sign", "verify"],
  );

  if (pair instanceof CryptoKey) throw new Error("expected an RSA key pair");

  return pair;
}

async function generateKeys(): Promise<ProviderKeys> {
  const [published, foreign] = await Promise.all([rsaKeyPair(), rsaKeyPair()]);

  return { published, foreign };
}

function keys(): Promise<ProviderKeys> {
  providerKeys ??= generateKeys();

  return providerKeys;
}

function base64Url(bytes: readonly number[]): string {
  let binary = "";

  for (const byte of bytes) binary += String.fromCodePoint(byte);

  return btoa(binary).replaceAll("+", "-").replaceAll("/", "_").replaceAll("=", "");
}

async function sha256(value: string): Promise<number[]> {
  return [...new Uint8Array(await crypto.subtle.digest("SHA-256", encoder.encode(value)))];
}

/** Left half of the SHA-256 digest, the JOSE hash for c_hash and at_hash. */
async function joseHash(value: string): Promise<string> {
  return base64Url((await sha256(value)).slice(0, 16));
}

async function digestEqual(a: string, b: string): Promise<boolean> {
  return crypto.subtle.timingSafeEqual(
    new Uint8Array(await sha256(a)),
    new Uint8Array(await sha256(b)),
  );
}

function discovery(issuer: string): Response {
  return Response.json({
    issuer,
    authorization_endpoint: issuer + "/authorize",
    token_endpoint: issuer + "/token",
    jwks_uri: issuer + "/jwks",
    response_types_supported: ["code"],
    subject_types_supported: ["public"],
    id_token_signing_alg_values_supported: ["RS256"],
    token_endpoint_auth_methods_supported: ["client_secret_basic"],
    code_challenge_methods_supported: ["S256"],
  });
}

async function jwks(): Promise<Response> {
  const jwk = await crypto.subtle.exportKey("jwk", (await keys()).published.publicKey);

  if (jwk instanceof ArrayBuffer) throw new Error("expected a JWK export");

  return Response.json({ keys: [{ ...jwk, kid: KID, alg: "RS256", use: "sig" }] });
}

function authorize(href: string): Response {
  const params = new URL(href).searchParams;
  const redirectUri = params.get("redirect_uri") ?? "";
  const challenge = params.get("code_challenge") ?? "";

  if (
    params.get("client_id") !== CLIENT_ID ||
    params.get("code_challenge_method") !== "S256" ||
    challenge === "" ||
    redirectUri === ""
  )
    return Response.json({ error: "invalid_request" }, { status: 400 });

  const code = crypto.randomUUID();
  codes.set(code, {
    nonce: params.get("nonce") ?? "",
    challenge,
    redirectUri,
    subject: params.get("test_subject") ?? "local-test-subject",
    email: params.get("test_email") ?? "athlet@example.com",
    emailVerified: (params.get("test_email_verified") ?? "true") === "true",
    signingKey: params.get("test_signing_key") === "foreign" ? "foreign" : "published",
  });

  const callback = new URL(redirectUri);
  callback.searchParams.set("state", params.get("state") ?? "");
  callback.searchParams.set("code", code);

  return new Response(null, { status: 302, headers: { Location: callback.href } });
}

async function clientAuthenticated(header: string | null): Promise<boolean> {
  if (header === null || !header.startsWith("Basic ")) return false;

  const decoded = atob(header.slice("Basic ".length));
  const separator = decoded.indexOf(":");

  if (separator === -1) return false;

  // openid-client form-encodes both Basic credentials (RFC 6749 section 2.3.1).
  const clientId = decodeURIComponent(decoded.slice(0, separator));
  const clientSecret = decodeURIComponent(decoded.slice(separator + 1));

  return (
    (await digestEqual(clientId, CLIENT_ID)) && (await digestEqual(clientSecret, CLIENT_SECRET))
  );
}

async function idToken(issuer: string, code: string, accessToken: string, grant: Authorization) {
  const nowS = Math.floor(Date.now() / 1000);
  const header = base64Url([...encoder.encode(JSON.stringify({ alg: "RS256", kid: KID }))]);

  const claims = {
    iss: issuer,
    sub: grant.subject,
    aud: CLIENT_ID,
    iat: nowS,
    exp: nowS + 300,
    nonce: grant.nonce,
    email: grant.email,
    email_verified: grant.emailVerified,
    c_hash: await joseHash(code),
    at_hash: await joseHash(accessToken),
  };

  const payload = base64Url([...encoder.encode(JSON.stringify(claims))]);
  const signer = (await keys())[grant.signingKey].privateKey;

  const signature = await crypto.subtle.sign(
    SIGNING,
    signer,
    encoder.encode(header + "." + payload),
  );

  return header + "." + payload + "." + base64Url([...new Uint8Array(signature)]);
}

// oxlint-disable-next-line typescript/prefer-readonly-parameter-types -- the Workers runtime hands the provider its mutable native Request.
async function token(request: Request, issuer: string): Promise<Response> {
  const body = new URLSearchParams(new TextDecoder().decode(await request.arrayBuffer()));
  const code = body.get("code") ?? "";
  const grant = codes.get(code);
  codes.delete(code);

  const challenge = base64Url(await sha256(body.get("code_verifier") ?? ""));
  const challengeMatches = grant !== undefined && (await digestEqual(grant.challenge, challenge));
  const client = await clientAuthenticated(request.headers.get("Authorization"));

  if (
    grant === undefined ||
    !challengeMatches ||
    grant.redirectUri !== body.get("redirect_uri") ||
    body.get("grant_type") !== "authorization_code" ||
    !client
  )
    return Response.json({ error: "invalid_grant" }, { status: 400 });

  const accessToken = "provider-access-private";

  return Response.json({
    access_token: accessToken,
    token_type: "Bearer",
    expires_in: 300,
    id_token: await idToken(issuer, code, accessToken, grant),
  });
}

// oxlint-disable-next-line typescript/prefer-readonly-parameter-types -- the Workers runtime hands the provider its mutable native Request.
function respond(request: Request): Promise<Response> | Response {
  const url = new URL(request.url);

  switch (url.pathname) {
    case "/.well-known/openid-configuration":
      return discovery(url.origin);
    case "/jwks":
      return jwks();
    case "/authorize":
      return authorize(url.href);
    case "/token":
      return token(request, url.origin);
    default:
      return Response.json({ error: "not_found" }, { status: 404 });
  }
}

export class OidcProvider extends WorkerEntrypoint {
  // oxlint-disable-next-line typescript/prefer-readonly-parameter-types -- the Workers runtime hands the entrypoint its mutable native Request.
  public override fetch(request: Request): Promise<Response> | Response {
    return respond(request);
  }
}

import { WorkerEntrypoint } from "cloudflare:workers";

/**
 * Ory Talos v26.2.0 for the tests, behind the gate double in test/identity-gate.ts: issue, list,
 * verify, and revoke issued API keys with the real `stk_v1_` format (Base58 identifier, HMAC-SHA256
 * checksum over WebCrypto) and a one-year TTL. Responses follow proto3 JSON: false, empty, and unset
 * fields are left out, as Talos's gRPC gateway does. `POST /__test/expire` moves a key's expiry.
 *
 * Auxiliary Workers load plain JavaScript without module resolution, so this file imports nothing
 * beyond the runtime.
 */

interface IssueBody {
  readonly name?: string;
  readonly actor_id?: string;
  readonly scopes?: readonly string[];
}

interface VerifyBody {
  readonly credential?: string;
}

interface ExpireBody {
  readonly key_id?: string;
  readonly expire_time?: string;
}

interface IssuedKey {
  readonly keyId: string;
  readonly secret: string;
  readonly name: string;
  readonly actorId: string;
  readonly scopes: readonly string[];
  readonly createTime: string;
  expireTime: string;
  revokeTime: string | null;
}

/** IssuedApiKey in Talos's JSON. */
interface IssuedKeyJson {
  readonly key_id: string;
  readonly name: string;
  readonly actor_id: string;
  readonly scopes: readonly string[];
  readonly status: KeyStatus;
  readonly create_time: string;
  readonly expire_time: string;
  update_time?: string;
  revocation_reason?: string;
}

type KeyStatus = "KEY_STATUS_ACTIVE" | "KEY_STATUS_REVOKED" | "KEY_STATUS_EXPIRED";

const BASE58 = "123456789ABCDEFGHJKLMNPQRSTUVWXYZabcdefghijkmnopqrstuvwxyz";
const YEAR_MS = 365 * 86_400_000;
const KEY_FORMAT = /^stk_v1_[1-9A-HJ-NP-Za-km-z]{40,80}_[1-9A-HJ-NP-Za-km-z]{40,50}$/u;
const REVOKE_PATH = /^\/v2alpha1\/admin\/issuedApiKeys\/([0-9a-f-]{36})%3Arevoke$/u;

const keys = new Map<string, IssuedKey>();
let hmacKey: Promise<CryptoKey> | undefined;

function base58(bytes: readonly number[]): string {
  let value = 0n;

  for (const byte of bytes) value = value * 256n + BigInt(byte);

  let text = "";

  while (value > 0n) {
    text = (BASE58[Number(value % 58n)] ?? "") + text;
    value /= 58n;
  }

  return text;
}

function checksumKey(): Promise<CryptoKey> {
  hmacKey ??= crypto.subtle.importKey(
    "raw",
    crypto.getRandomValues(new Uint8Array(32)),
    { name: "HMAC", hash: "SHA-256" },
    false,
    ["sign"],
  );

  return hmacKey;
}

async function mintSecret(): Promise<string> {
  // A leading 0xff byte keeps the Base58 length fixed at 44 characters for 32 bytes plus one.
  const identifier = base58([255, ...crypto.getRandomValues(new Uint8Array(32))]);
  const data = new TextEncoder().encode(identifier);
  const checksum = await crypto.subtle.sign("HMAC", await checksumKey(), data);

  return "stk_v1_" + identifier + "_" + base58([255, ...new Uint8Array(checksum)]);
}

async function bodyOf<T>(text: string, empty: T): Promise<T> {
  try {
    return await new Response(text).json<T>();
  } catch {
    return empty;
  }
}

function keyStatus(key: Readonly<IssuedKey>): KeyStatus {
  if (key.revokeTime !== null) return "KEY_STATUS_REVOKED";

  return Date.parse(key.expireTime) <= Date.now() ? "KEY_STATUS_EXPIRED" : "KEY_STATUS_ACTIVE";
}

function issuedKeyJson(key: Readonly<IssuedKey>): IssuedKeyJson {
  const json: IssuedKeyJson = {
    key_id: key.keyId,
    name: key.name,
    actor_id: key.actorId,
    scopes: key.scopes,
    status: keyStatus(key),
    create_time: key.createTime,
    expire_time: key.expireTime,
  };

  if (key.revokeTime !== null) {
    json.update_time = key.revokeTime;
    json.revocation_reason = "REVOCATION_REASON_SUPERSEDED";
  }

  return json;
}

async function issue(text: string): Promise<Response> {
  const body = await bodyOf<IssueBody>(text, {});
  const now = new Date();

  const key: IssuedKey = {
    keyId: crypto.randomUUID(),
    secret: await mintSecret(),
    name: body.name ?? "",
    actorId: body.actor_id ?? "",
    scopes: body.scopes ?? [],
    createTime: now.toISOString(),
    expireTime: new Date(now.getTime() + YEAR_MS).toISOString(),
    revokeTime: null,
  };

  keys.set(key.keyId, key);

  return Response.json({ issued_api_key: issuedKeyJson(key), secret: key.secret });
}

function keyBySecret(credential: string): IssuedKey | undefined {
  for (const key of keys.values()) if (key.secret === credential) return key;

  return undefined;
}

async function verify(text: string): Promise<Response> {
  const credential = (await bodyOf<VerifyBody>(text, {})).credential ?? "";

  if (!KEY_FORMAT.test(credential))
    return Response.json({ error_code: "VERIFICATION_ERROR_INVALID_FORMAT" });

  const key = keyBySecret(credential);

  if (key === undefined) return Response.json({ error_code: "VERIFICATION_ERROR_NOT_FOUND" });

  const status = keyStatus(key);

  if (status === "KEY_STATUS_REVOKED")
    return Response.json({ error_code: "VERIFICATION_ERROR_REVOKED", key_id: key.keyId });

  if (status === "KEY_STATUS_EXPIRED")
    return Response.json({ error_code: "VERIFICATION_ERROR_EXPIRED", key_id: key.keyId });

  return Response.json({
    is_valid: true,
    key_id: key.keyId,
    actor_id: key.actorId,
    scopes: key.scopes,
    expire_time: key.expireTime,
  });
}

function list(href: string): Response {
  const filter = new URL(href).searchParams.get("filter") ?? "";
  const actor = /^actor_id="([^"]*)"$/u.exec(filter)?.[1];
  const listed: IssuedKeyJson[] = [];

  for (const key of keys.values())
    if (actor === undefined || key.actorId === actor) listed.push(issuedKeyJson(key));

  return Response.json(listed.length === 0 ? {} : { issued_api_keys: listed });
}

function revoke(keyId: string): Response {
  const key = keys.get(keyId);

  if (key === undefined) return Response.json({ code: 5, message: "not found" }, { status: 404 });

  key.revokeTime ??= new Date().toISOString();

  return Response.json({});
}

async function expire(text: string): Promise<Response> {
  const body = await bodyOf<ExpireBody>(text, {});
  const key = keys.get(body.key_id ?? "");

  if (key !== undefined && body.expire_time !== undefined) key.expireTime = body.expire_time;

  return Response.json({ updated: key !== undefined });
}

export class TalosDouble extends WorkerEntrypoint {
  // oxlint-disable-next-line typescript/prefer-readonly-parameter-types -- the Workers runtime hands the entrypoint its mutable native Request.
  public override async fetch(request: Request): Promise<Response> {
    const url = new URL(request.url);
    const text = await request.text();
    const revokeId = REVOKE_PATH.exec(url.pathname)?.[1];

    if (url.pathname === "/__test/expire") return expire(text);

    if (url.pathname === "/v2alpha1/admin/apiKeys:verify") return verify(text);

    if (revokeId !== undefined) return revoke(revokeId);

    if (request.method === "POST") return issue(text);

    return list(url.href);
  }
}

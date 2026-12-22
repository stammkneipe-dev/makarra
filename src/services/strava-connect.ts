import { readCookie, sha256Hex } from "../auth";
import {
  deleteExpiredStravaTransactions,
  insertStravaTransaction,
  takeStravaTransaction,
} from "../db/strava";

/** The browser-bound state cookie: the callback must carry the same state. */
export const STRAVA_STATE_COOKIE = "ft_strava";

const STATE_TTL_MS = 10 * 60 * 1000;

function base64Url(bytes: readonly number[]): string {
  let binary = "";

  for (const byte of bytes) binary += String.fromCodePoint(byte);

  return btoa(binary).replaceAll("+", "-").replaceAll("/", "_").replaceAll("=", "");
}

/** An opaque one-time state; only its SHA-256 hash is stored. */
export function mintStravaState(): string {
  return base64Url([...crypto.getRandomValues(new Uint8Array(32))]);
}

/** The cookie carries the state and the client, so even a refused callback returns to it. */
export function stravaStateCookie(
  state: string,
  client: "web" | "ios" | "android",
  secure: boolean,
): string {
  return (
    STRAVA_STATE_COOKIE +
    "=" +
    state +
    "." +
    client +
    "; Path=/; HttpOnly; SameSite=Lax; Max-Age=" +
    Math.floor(STATE_TTL_MS / 1000) +
    (secure ? "; Secure" : "")
  );
}

/** The state and client of the connect cookie; an old or malformed value reads as absent. */
export function readStravaStateCookie(
  cookieHeader: string | null,
): { readonly state: string; readonly client: "web" | "ios" | "android" } | undefined {
  const raw = readCookie(cookieHeader, STRAVA_STATE_COOKIE);

  if (raw === undefined) return undefined;

  const separator = raw.lastIndexOf(".");

  if (separator <= 0) return undefined;

  const state = raw.slice(0, separator);
  const client = raw.slice(separator + 1);

  if (client !== "web" && client !== "ios" && client !== "android") return undefined;

  return { state, client };
}

export function clearedStravaStateCookie(secure: boolean): string {
  return (
    STRAVA_STATE_COOKIE +
    "=; Path=/; HttpOnly; SameSite=Lax; Max-Age=0" +
    (secure ? "; Secure" : "")
  );
}

/** Stores the state for one signed-in user and the client that will resume afterwards. */
export async function beginStravaTransaction(
  db: Readonly<D1Database>,
  userId: string,
  client: "web" | "ios" | "android",
  nowMs: number,
): Promise<string> {
  const state = mintStravaState();
  const nowIso = new Date(nowMs).toISOString();

  await deleteExpiredStravaTransactions(db, nowIso);
  await insertStravaTransaction(db, {
    stateHash: await sha256Hex(state),
    userId,
    client,
    createdAt: nowIso,
    expiresAt: new Date(nowMs + STATE_TTL_MS).toISOString(),
  });

  return state;
}

export type StravaCallbackClaim =
  | { readonly kind: "ok"; readonly client: "web" | "ios" | "android" }
  | { readonly kind: "invalid" };

/**
 * Claims the state once and checks it belongs to the signed-in user. A replayed, expired,
 * foreign or unknown state is invalid; the row is consumed either way.
 */
export async function completeStravaTransaction(
  db: Readonly<D1Database>,
  state: string,
  userId: string,
  nowMs: number,
): Promise<StravaCallbackClaim> {
  const claimed = await takeStravaTransaction(
    db,
    await sha256Hex(state),
    new Date(nowMs).toISOString(),
  );

  if (claimed === undefined || claimed.user_id !== userId) return { kind: "invalid" };

  return { kind: "ok", client: claimed.client };
}

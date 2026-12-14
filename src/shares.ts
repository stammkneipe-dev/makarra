import { mintShareCode, sha256Hex } from "./auth";
import {
  claimShareInvitation,
  displayNames,
  findShareInvitation,
  insertShareInvitation,
  releaseShareInvitation,
} from "./db/share-invitations";
import type { GateResult, IdentityGate } from "./identity-gate";
import { GATE_UNAVAILABLE } from "./identity-gate";
import type { ShareTuple } from "./keto";
import { addViewer, mayView, removeViewer, sharesOf, SHARE_RESOURCES } from "./keto";
import type {
  ShareEntry,
  ShareInvitation,
  ShareInvitationPreview,
  ShareResource,
  SharesResponse,
} from "./share-types";

/**
 * Read-only sharing (#81). An owner creates an invite link for the training log, bodyweight, or
 * both; the invitee accepts it once within 7 days and Keto gets one `viewers` tuple per area.
 * Revoking (owner) and leaving (viewer) delete tuples. Own data never asks Keto.
 */

export const SHARE_ACCEPT_PATH = "/share/accept";

export const INVITATION_TTL_MS = 7 * 86_400_000;

/** `denied` reads as 404 like any other user's data; `unavailable` as 503. */
export type OwnerAccess = "allowed" | "denied" | "unavailable";

export type InvitationState =
  | { readonly kind: "open"; readonly preview: ShareInvitationPreview }
  | { readonly kind: "gone" };

export type AcceptOutcome =
  | { readonly kind: "accepted"; readonly preview: ShareInvitationPreview }
  | { readonly kind: "gone" }
  | { readonly kind: "unavailable" };

export async function createInvitation(
  db: Readonly<D1Database>,
  ownerUserId: string,
  resources: readonly ShareResource[],
  origin: string,
): Promise<ShareInvitation> {
  const code = mintShareCode();
  const now = Date.now();
  const expiresAt = new Date(now + INVITATION_TTL_MS).toISOString();

  await insertShareInvitation(db, {
    codeHash: await sha256Hex(code),
    ownerUserId,
    resources,
    createdAt: new Date(now).toISOString(),
    expiresAt,
  });

  const url = new URL(SHARE_ACCEPT_PATH, origin);
  url.searchParams.set("code", code);

  return { url: url.href, resources: [...resources], expires_at: expiresAt };
}

/** An unknown, used, or expired code all read as `gone`; the answer says nothing about which. */
export async function invitationState(
  db: Readonly<D1Database>,
  code: string,
): Promise<InvitationState> {
  const row = await findShareInvitation(db, await sha256Hex(code));

  if (row === undefined || row.consumedAt !== null || row.expiresAt <= new Date().toISOString())
    return { kind: "gone" };

  return {
    kind: "open",
    preview: {
      owner_id: row.ownerUserId,
      owner_name: row.ownerName,
      resources: row.resources,
      expires_at: row.expiresAt,
    },
  };
}

/**
 * Accepts once: the D1 claim makes the code single-use before Keto is written, and a failed Keto
 * write releases the claim so the link still works later. The owner cannot accept their own link.
 */
export async function acceptInvitation(
  db: Readonly<D1Database>,
  gate: IdentityGate,
  code: string,
  viewerId: string,
): Promise<AcceptOutcome> {
  const state = await invitationState(db, code);

  if (state.kind === "gone") return state;

  const codeHash = await sha256Hex(code);

  const claimed = await claimShareInvitation(db, codeHash, viewerId, new Date().toISOString());

  if (!claimed) return { kind: "gone" };

  const writes = await Promise.all(
    state.preview.resources.map((resource) =>
      addViewer(gate, { resource, ownerId: state.preview.owner_id, viewerId }),
    ),
  );

  if (writes.some((write) => write.kind === "unavailable")) {
    await releaseShareInvitation(db, codeHash);

    return GATE_UNAVAILABLE;
  }

  return { kind: "accepted", preview: state.preview };
}

/** Whether `viewerId` may read `ownerId`'s area; one's own data is always allowed. */
export async function ownerAccess(
  gate: IdentityGate,
  viewerId: string,
  ownerId: string,
  resource: ShareResource,
): Promise<OwnerAccess> {
  if (viewerId === ownerId) return "allowed";

  const allowed = await mayView(gate, { resource, ownerId, viewerId });

  if (allowed.kind === "unavailable") return "unavailable";

  return allowed.value ? "allowed" : "denied";
}

/** Groups tuples by the other user; users without a profile (deleted accounts) are left out. */
function entries(
  tuples: readonly Readonly<ShareTuple>[],
  side: "viewerId" | "ownerId",
  nameOf: (userId: string) => string | undefined,
): ShareEntry[] {
  const byUser = new Map<string, ShareEntry>();

  for (const tuple of tuples) {
    const userId = tuple[side];
    const name = nameOf(userId);

    if (name === undefined) continue;

    const entry = byUser.get(userId) ?? { user_id: userId, display_name: name, resources: [] };

    if (!entry.resources.includes(tuple.resource)) entry.resources.push(tuple.resource);

    byUser.set(userId, entry);
  }

  const sorted: ShareEntry[] = [];

  for (const userId of [...byUser.keys()].toSorted((a, b) =>
    (nameOf(a) ?? "").localeCompare(nameOf(b) ?? ""),
  )) {
    const entry = byUser.get(userId);

    if (entry !== undefined) sorted.push(entry);
  }

  return sorted;
}

export async function listShares(
  db: Readonly<D1Database>,
  gate: IdentityGate,
  userId: string,
): Promise<GateResult<SharesResponse>> {
  const [outgoing, incoming] = await Promise.all([
    sharesOf(gate, userId, "outgoing"),
    sharesOf(gate, userId, "incoming"),
  ]);

  if (outgoing.kind === "unavailable" || incoming.kind === "unavailable") return GATE_UNAVAILABLE;

  const ids = [
    ...outgoing.value.map((tuple) => tuple.viewerId),
    ...incoming.value.map((tuple) => tuple.ownerId),
  ];

  const names = await displayNames(db, [...new Set(ids)]);

  return {
    kind: "ok",
    value: {
      outgoing: entries(outgoing.value, "viewerId", (id) => names.get(id)),
      incoming: entries(incoming.value, "ownerId", (id) => names.get(id)),
    },
  };
}

/** Deletes the tuples of the given areas; an absent tuple is already what the caller wants. */
export async function endShare(
  gate: IdentityGate,
  ownerId: string,
  viewerId: string,
  resources: readonly ShareResource[] = SHARE_RESOURCES,
): Promise<GateResult<true>> {
  const deletes = await Promise.all(
    resources.map((resource) => removeViewer(gate, { resource, ownerId, viewerId })),
  );

  return deletes.some((result) => result.kind === "unavailable")
    ? GATE_UNAVAILABLE
    : { kind: "ok", value: true };
}

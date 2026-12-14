import { mintShareCode, sha256Hex } from "./auth";
import { claimRequest, insertRequest, releaseRequest, requestPreview } from "./db/share-requests";
import type { IdentityGate } from "./identity-gate";
import { addViewer } from "./keto";
import type { ShareResource } from "./share-types";
import { INVITATION_TTL_MS, SHARE_ACCEPT_PATH } from "./shares";

export async function previewRequest(db: Readonly<D1Database>, code: string, athlete: string) {
  return requestPreview(db, await sha256Hex(code), athlete);
}

export async function createRequest(
  db: Readonly<D1Database>,
  viewer: string,
  resources: readonly ShareResource[],
  origin: string,
) {
  const code = mintShareCode();
  const expires = new Date(Date.now() + INVITATION_TTL_MS).toISOString();
  const id = await insertRequest(db, viewer, await sha256Hex(code), resources, expires);
  const url = new URL(SHARE_ACCEPT_PATH, origin);
  url.searchParams.set("code", code);

  return { id, url: url.href, resources, expires_at: expires };
}

export async function decideRequest(
  db: Readonly<D1Database>,
  gate: IdentityGate,
  athlete: string,
  code: string,
  selection: readonly ShareResource[] | "decline",
): Promise<"gone" | "unavailable" | "accepted" | "declined"> {
  const hash = await sha256Hex(code);
  const request = await requestPreview(db, hash, athlete);

  if (request === null) return "gone";

  if (
    selection !== "decline" &&
    (selection.length === 0 || selection.some((area) => !request.resources.includes(area)))
  )
    return "gone";

  const claimed = await claimRequest(db, hash, athlete);

  if (!claimed) return "gone";

  if (selection === "decline") return "declined";

  const writes = await Promise.all(
    selection.map((resource) =>
      addViewer(gate, { resource, ownerId: athlete, viewerId: request.viewer_id }),
    ),
  );

  if (writes.every((write) => write.kind === "ok")) return "accepted";
  await releaseRequest(db, hash);

  return "unavailable";
}

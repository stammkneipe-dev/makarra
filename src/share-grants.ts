import type { IdentityGate } from "./identity-gate";
import { addViewer, mayView, removeViewer, type ShareTuple } from "./keto";
import type { ShareResource } from "./share-types";

type GrantResult = "accepted" | "unavailable" | "incomplete";

/** A PUT can reach Keto even if its response is lost. Confirm absence before reopening the link. */
async function rollback(
  gate: IdentityGate,
  tuple: ShareTuple,
  confirmed: boolean,
): Promise<boolean> {
  if (!confirmed) {
    const pending = await mayView(gate, tuple);

    if (pending.kind === "unavailable") return false;

    if (!pending.value) return true;
  }

  return (await removeViewer(gate, tuple)).kind === "ok";
}

/** Skip existing rights: a failed extension must not revoke an earlier grant. */
export async function grantAreas(
  gate: IdentityGate,
  ownerId: string,
  viewerId: string,
  resources: readonly ShareResource[],
): Promise<GrantResult> {
  const checks = await Promise.all(
    resources.map(async (resource) => {
      const tuple = { ownerId, viewerId, resource };

      return { tuple, permission: await mayView(gate, tuple) };
    }),
  );

  const missing: ShareTuple[] = [];

  for (const { tuple, permission } of checks) {
    if (permission.kind === "unavailable") return "unavailable";

    if (!permission.value) missing.push(tuple);
  }

  const writes: readonly Readonly<{ tuple: ShareTuple; confirmed: boolean }>[] = await Promise.all(
    missing.map(async (tuple: ShareTuple) => ({
      tuple,
      confirmed: (await addViewer(gate, tuple)).kind === "ok",
    })),
  );

  if (writes.every((write) => write.confirmed)) return "accepted";

  const removed = await Promise.all(
    writes.map(({ tuple, confirmed }) => rollback(gate, tuple, confirmed)),
  );

  return removed.includes(false) ? "incomplete" : "unavailable";
}

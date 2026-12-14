import { z } from "zod";
import type { GateResult, IdentityGate } from "./identity-gate";
import { gateJson, gateSend } from "./identity-gate";
import type { ShareResource } from "./share-types";

/**
 * Ory Keto through the identity gate, for the OPL in identity/config/keto/namespaces.ts: one object
 * per owner (the Makarra user id) and area, related to its viewers. `view` is exactly a direct
 * `viewers` tuple. Makarra checks its own data by `user_id` in D1 and asks Keto only for another
 * user's data. Active shares live in Keto alone.
 */
const NAMESPACES: Readonly<Record<ShareResource, string>> = {
  training: "MakarraTrainingLog",
  plans: "MakarraPlans",
  bodyweight: "MakarraBodyweight",
};

export const SHARE_RESOURCES: readonly ShareResource[] = ["training", "bodyweight", "plans"];

function relation(resource: ShareResource) {
  return resource === "plans" ? "editors" : "viewers";
}

/** Shares per user and area stay small; one page covers them. */
const PAGE_SIZE = "500";

const checkResponseSchema = z.object({ allowed: z.boolean().default(false) });

const tupleListSchema = z.object({
  relation_tuples: z
    .array(z.object({ object: z.string(), subject_id: z.string().optional() }))
    .default([]),
});

/** One viewer tuple: `viewerId` may read `ownerId`'s `resource`. */
export interface ShareTuple {
  readonly resource: ShareResource;
  readonly ownerId: string;
  readonly viewerId: string;
}

function tupleQuery(tuple: Readonly<ShareTuple>): URLSearchParams {
  return new URLSearchParams({
    namespace: NAMESPACES[tuple.resource],
    object: tuple.ownerId,
    relation: relation(tuple.resource),
    subject_id: tuple.viewerId,
  });
}

/** The `/openapi` check answers `allowed: false` with 200; the plain one answers 403. */
export async function mayView(
  gate: IdentityGate,
  tuple: Readonly<ShareTuple>,
): Promise<GateResult<boolean>> {
  const query = tupleQuery(tuple);
  query.set("relation", tuple.resource === "plans" ? "edit" : "view");

  const result = await gateJson(
    gate,
    "GET",
    "/relation-tuples/check/openapi?" + query.toString(),
    checkResponseSchema,
  );

  return result.kind === "ok" ? { kind: "ok", value: result.value.allowed } : result;
}

export function addViewer(
  gate: IdentityGate,
  tuple: Readonly<ShareTuple>,
): Promise<GateResult<true>> {
  return gateSend(
    gate,
    "PUT",
    "/admin/relation-tuples",
    JSON.stringify({
      namespace: NAMESPACES[tuple.resource],
      object: tuple.ownerId,
      relation: relation(tuple.resource),
      subject_id: tuple.viewerId,
    }),
  );
}

export function removeViewer(
  gate: IdentityGate,
  tuple: Readonly<ShareTuple>,
): Promise<GateResult<true>> {
  return gateSend(gate, "DELETE", "/admin/relation-tuples?" + tupleQuery(tuple).toString());
}

/** Lists viewer tuples of one area by owner (`object`) or by viewer (`subject_id`). */
async function listTuples(
  gate: IdentityGate,
  resource: ShareResource,
  side: "object" | "subject_id",
  userId: string,
): Promise<GateResult<ShareTuple[]>> {
  const query = new URLSearchParams({
    namespace: NAMESPACES[resource],
    relation: relation(resource),
    [side]: userId,
    page_size: PAGE_SIZE,
  });

  const result = await gateJson(
    gate,
    "GET",
    "/relation-tuples?" + query.toString(),
    tupleListSchema,
  );

  if (result.kind === "unavailable") return result;

  const tuples: ShareTuple[] = [];

  for (const raw of result.value.relation_tuples)
    if (raw.subject_id !== undefined)
      tuples.push({ resource, ownerId: raw.object, viewerId: raw.subject_id });

  return { kind: "ok", value: tuples };
}

/** Every viewer tuple in which the user is the owner (`outgoing`) or the viewer (`incoming`). */
export async function sharesOf(
  gate: IdentityGate,
  userId: string,
  direction: "outgoing" | "incoming",
): Promise<GateResult<ShareTuple[]>> {
  const side = direction === "outgoing" ? "object" : "subject_id";

  const lists = await Promise.all(
    SHARE_RESOURCES.map((resource) => listTuples(gate, resource, side, userId)),
  );

  const tuples: ShareTuple[] = [];

  for (const list of lists) {
    if (list.kind === "unavailable") return list;

    tuples.push(...list.value);
  }

  return { kind: "ok", value: tuples };
}

/**
 * Removes every tuple naming the user, as owner and as viewer, on account delete. Best effort: an
 * orphaned tuple grants nothing, because a deleted user's id never comes back.
 */
export async function forgetUserShares(gate: IdentityGate, userId: string): Promise<void> {
  const deletes: Promise<GateResult<true>>[] = [];

  for (const resource of SHARE_RESOURCES)
    for (const side of ["object", "subject_id"]) {
      const query = new URLSearchParams({
        namespace: NAMESPACES[resource],
        relation: relation(resource),
        [side]: userId,
      });

      deletes.push(gateSend(gate, "DELETE", "/admin/relation-tuples?" + query.toString()));
    }

  await Promise.all(deletes);
}

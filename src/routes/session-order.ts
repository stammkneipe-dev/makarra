import type { OrderedEntry } from "../db/session-order";
import type { Reordered } from "../domain/entry-order";
import { reorderEntries } from "../domain/entry-order";
import { validationError } from "../http";
import type { ErrorBody } from "../types";
import { groupIssue } from "./entry-groups";

type StoredEntries = readonly Readonly<{
  id: string;
  exercise_id: string;
  superset: number | null;
}>[];

type EntryOrder = readonly Readonly<{ id: string; superset?: number | null | undefined }>[];

type CheckedOrder =
  | { readonly ok: true; readonly entries: readonly OrderedEntry[] }
  | { readonly ok: false; readonly body: ErrorBody };

/**
 * `exercise_order` of PATCH /api/sessions/:id (issue #92), checked like a superset patch. Absent
 * is an empty list, which changes nothing. `stored` is undefined for a bike or swim session.
 */
export async function checkedOrder(
  db: Readonly<D1Database>,
  stored: StoredEntries | undefined,
  order: EntryOrder | undefined,
  userId: string,
): Promise<CheckedOrder> {
  if (order === undefined) return { ok: true, entries: [] };

  if (stored === undefined)
    return {
      ok: false,
      body: validationError("Only a strength session has exercises.", [
        { path: "exercise_order", message: "Not allowed on a bike or swim session." },
      ]),
    };

  const reordered = reorderEntries(stored, order);

  if (!reordered.ok)
    return { ok: false, body: validationError("Invalid exercise order.", [reordered.issue]) };

  const entries: readonly Reordered[] = reordered.entries;
  const grouped = await groupIssue(db, entries, userId);

  if (grouped !== undefined)
    return { ok: false, body: validationError("Invalid exercise order.", [grouped]) };

  return { ok: true, entries };
}

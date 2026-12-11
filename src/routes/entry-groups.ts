import { findExercise } from "../db/exercises";
import type { Locale } from "../domain/locale";
import type { OwnedEntry } from "../db/session-entries";
import { loadEntries } from "../db/session-entries";
import type { SetIssue } from "../domain/set-kind";
import { setKindOf } from "../domain/set-kind";
import { supersetIssue } from "../domain/supersets";
import type { AttachRefusal, Attachable } from "./training-support";
import { attachable, entryKinds } from "./training-support";

type GroupedEntry = Readonly<{ exercise_id: string; superset: number | null }>;

/** The session's entries in position order as they stand after the patch. */
export async function entriesAfter(
  db: Readonly<D1Database>,
  updated: Readonly<OwnedEntry>,
  locale: Locale,
): Promise<GroupedEntry[]> {
  const entries = (await loadEntries(db, [updated.sessionId], locale)).get(updated.sessionId) ?? [];
  const patched: (GroupedEntry & { readonly position: number })[] = [];

  for (const { id, exercise_id: exerciseId, position, superset } of entries) {
    const mine = id === updated.id;

    patched.push({
      exercise_id: mine ? updated.exerciseId : exerciseId,
      position: mine ? updated.position : position,
      superset: mine ? updated.superset : superset,
    });
  }

  return patched.toSorted((left, right) => left.position - right.position);
}

/** The superset rules over a whole session: strength only, at most four in a row (ADR-012). */
export async function groupIssue(
  db: Readonly<D1Database>,
  entries: readonly GroupedEntry[],
  userId: string,
): Promise<SetIssue | undefined> {
  if (entries.every((entry) => entry.superset === null)) return undefined;

  const kinds = await entryKinds(db, entries, userId);

  if (!kinds.ok) return undefined;

  const grouped = kinds.entries.map(({ entry, kind }) => ({ superset: entry.superset, kind }));

  return supersetIssue(grouped);
}

/** The kind of an exercise to attach, or why it cannot be attached. */
export async function entryTarget(
  db: Readonly<D1Database>,
  exerciseId: string,
  userId: string,
): Promise<Attachable> {
  return attachable(await findExercise(db, exerciseId, userId), exerciseId);
}

/** A swap keeps the set kind: rep sets cannot turn into time sets or cardio intervals, or back. */
export async function swapRefusal(
  db: Readonly<D1Database>,
  currentId: string,
  nextId: string,
  userId: string,
): Promise<AttachRefusal | undefined> {
  const [current, next] = await Promise.all([
    findExercise(db, currentId, userId),
    findExercise(db, nextId, userId),
  ]);

  const target = attachable(next, nextId);

  if (!target.ok) return target.refusal;

  if (current === undefined || setKindOf(current) === target.kind) return undefined;

  return {
    status: 409,
    body: {
      error: {
        code: "conflict",
        message: "The logged sets do not fit an exercise of another kind.",
        details: { id: nextId, reason: "exercise_kind" },
      },
    },
  };
}

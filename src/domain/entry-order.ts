type Issue = { readonly path: string; readonly message: string };

type Stored = Readonly<{ id: string; exercise_id: string; superset: number | null }>;

type Ordered = Readonly<{ id: string; superset?: number | null | undefined }>;

export type Reordered = Readonly<{ id: string; exercise_id: string; superset: number | null }>;

/**
 * The entries in the order of `exercise_order` (issue #92): every stored entry exactly once. An
 * omitted superset keeps the stored number, null leaves the group.
 */
export function reorderEntries(
  stored: readonly Stored[],
  order: readonly Ordered[],
):
  | { readonly ok: true; readonly entries: readonly Reordered[] }
  | { readonly ok: false; readonly issue: Issue } {
  const byId = new Map(stored.map((entry) => [entry.id, entry]));
  const seen = new Set<string>();
  const entries: Reordered[] = [];

  for (const [index, item] of order.entries()) {
    const entry = byId.get(item.id);

    if (entry === undefined || seen.has(item.id))
      return {
        ok: false,
        issue: {
          path: "exercise_order." + String(index) + ".id",
          message: "Not an exercise of this session, or listed twice.",
        },
      };

    seen.add(item.id);
    entries.push({
      ...entry,
      superset: item.superset === undefined ? entry.superset : item.superset,
    });
  }

  if (entries.length !== stored.length)
    return {
      ok: false,
      issue: { path: "exercise_order", message: "List every exercise of the session once." },
    };

  return { ok: true, entries };
}

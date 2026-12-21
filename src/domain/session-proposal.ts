import type { Exercise } from "../exercise-types";
import type { LimitedJoint } from "../joint-types";
import type { Muscle } from "../muscle-types";
import { isExcludedFor } from "./joint-loads";
import { isMuscle, MUSCLES } from "./muscles";
import type { ExerciseUse } from "./similar-exercises";
import { exerciseMode, gentlerAlternative, primaryMuscles } from "./similar-exercises";

/** One suggested exercise of a built session, with the tapped muscles it trains. */
export type SessionProposalEntry = {
  readonly exercise: Readonly<Exercise>;
  /** Tapped muscles this exercise trains, primary or secondary, in taxonomy order. */
  readonly matched_muscles: readonly Muscle[];
  readonly last_used_on: string | null;
};

/** A primary match is worth three secondary ones: the tapped muscle is the exercise's job. */
const PRIMARY_SCORE = 3;
const SECONDARY_SCORE = 1;

/** Variety: at most this many exercises with the same primary muscle before the fill ignores it. */
const PER_PRIMARY_CAP = 2;

type Match = { readonly matched: readonly Muscle[]; readonly score: number };

type Ranked = { readonly entry: SessionProposalEntry; readonly score: number };

function secondaryOf(exercise: Readonly<Exercise>): ReadonlySet<Muscle> {
  return new Set(
    exercise.muscles.filter((entry) => entry.role === "secondary").map((entry) => entry.muscle),
  );
}

/** How well an exercise covers the tapped muscles: taxonomy order, primary weighted over secondary. */
function matchOf(exercise: Readonly<Exercise>, selected: readonly Muscle[]): Match {
  const primary = new Set(primaryMuscles(exercise));
  const secondary = secondaryOf(exercise);
  let score = 0;

  for (const muscle of selected) {
    if (primary.has(muscle)) score += PRIMARY_SCORE;
    else if (secondary.has(muscle)) score += SECONDARY_SCORE;
  }

  const matched = MUSCLES.filter(
    (muscle) => selected.includes(muscle) && (primary.has(muscle) || secondary.has(muscle)),
  );

  return { matched, score };
}

/** A strength or hold exercise can join a live workout; cardio and bike are not muscle work. */
function isWorkoutCandidate(exercise: Readonly<Exercise>): boolean {
  const mode = exerciseMode(exercise);

  return exercise.archived_at === null && mode !== "cardio" && mode !== "bike";
}

/** Used before never used; a more recent day beats an older one, as in the swap ranking (#276). */
function byHistory(
  left: Readonly<SessionProposalEntry>,
  right: Readonly<SessionProposalEntry>,
): number {
  const used = Number(right.last_used_on !== null) - Number(left.last_used_on !== null);

  if (used !== 0) return used;

  const recency = (right.last_used_on ?? "").localeCompare(left.last_used_on ?? "");

  if (recency !== 0) return recency;

  const name = left.exercise.name.localeCompare(right.exercise.name);

  if (name === 0) return left.exercise.id.localeCompare(right.exercise.id);

  return name;
}

/** The catalog entries that train a tapped muscle, best first: match score, then history. */
function rankCandidates(
  selected: readonly Muscle[],
  catalog: readonly Readonly<Exercise>[],
  history: readonly Readonly<ExerciseUse>[],
): Ranked[] {
  const lastUsed = new Map(history.map((entry) => [entry.exercise_id, entry.last_used_on]));
  const ranked: Ranked[] = [];

  for (const exercise of catalog) {
    if (!isWorkoutCandidate(exercise)) continue;

    const match = matchOf(exercise, selected);

    if (match.score === 0) continue;

    ranked.push({
      entry: {
        exercise,
        matched_muscles: match.matched,
        last_used_on: lastUsed.get(exercise.id) ?? null,
      },
      score: match.score,
    });
  }

  return ranked.toSorted(
    (left, right) => right.score - left.score || byHistory(left.entry, right.entry),
  );
}

/** One exercise for every tapped muscle, in taxonomy order, each muscle's best. */
function cover(
  ranked: readonly Ranked[],
  chosen: readonly Muscle[],
  limit: number,
): SessionProposalEntry[] {
  const taken: SessionProposalEntry[] = [];

  for (const muscle of chosen) {
    if (taken.length >= limit) break;

    const covering = ranked.find(
      ({ entry }) =>
        !taken.some((other) => other.exercise.id === entry.exercise.id) &&
        primaryMuscles(entry.exercise).includes(muscle),
    );

    if (covering !== undefined) taken.push(covering.entry);
  }

  return taken;
}

/**
 * The rest of the session, best first, at most two per primary muscle while that leaves enough
 * other work, so a chest day is not five presses.
 */
function fill(
  ranked: readonly Ranked[],
  start: readonly SessionProposalEntry[],
  limit: number,
): SessionProposalEntry[] {
  const taken = [...start];

  for (const cap of [PER_PRIMARY_CAP, Number.POSITIVE_INFINITY]) {
    for (const { entry } of ranked) {
      if (taken.length >= limit) break;

      if (taken.some((other) => other.exercise.id === entry.exercise.id)) continue;

      const primary = primaryMuscles(entry.exercise)[0];

      const same =
        primary === undefined
          ? 0
          : taken.filter((other) => primaryMuscles(other.exercise)[0] === primary).length;

      if (same < cap) taken.push(entry);
    }
  }

  return taken;
}

/**
 * Adds a reviewed gentler option for every excluded exercise, so a limitation can still propose
 * something for the tapped muscle instead of only removing choices (issue #438).
 */
function withAlternatives(
  catalog: readonly Readonly<Exercise>[],
  limited: readonly LimitedJoint[],
): readonly Readonly<Exercise>[] {
  if (limited.length === 0) return catalog;

  const byId = new Map(catalog.map((exercise) => [exercise.id, exercise]));

  for (const exercise of catalog) {
    if (!isExcludedFor(limited, exercise.id)) continue;

    const alternative = gentlerAlternative(exercise, catalog, limited);

    if (alternative !== undefined) byId.set(alternative.id, alternative);
  }

  return [...byId.values()];
}

/**
 * A session for the tapped muscles (issue #285) from the user's catalog and history.
 *
 * Every tapped muscle gets its best exercise first, so the session covers the whole selection.
 * The remaining places go to the best-ranked exercises with variety per primary muscle. Among
 * equal matches the exercise the user trained most recently comes first: its weight is already
 * known and it prefills from progression. Archived exercises, cardio, and bike are left out;
 * duplicates never appear. With marked joints, exercises that load them heavily are left out and
 * a reviewed gentler option joins the catalog (issue #438).
 */
export function proposeSession(
  selected: readonly Muscle[],
  catalog: readonly Readonly<Exercise>[],
  history: readonly Readonly<ExerciseUse>[],
  limit: number,
  limitedJoints: readonly LimitedJoint[] = [],
): SessionProposalEntry[] {
  const chosen = MUSCLES.filter((muscle) => selected.includes(muscle));

  const ranked = rankCandidates(chosen, withAlternatives(catalog, limitedJoints), history).filter(
    ({ entry }) => !isExcludedFor(limitedJoints, entry.exercise.id),
  );

  return fill(ranked, cover(ranked, chosen, limit), limit);
}

/** The known muscle ids of a request, in taxonomy order; unknown ones are skipped. */
export function tappedMuscles(values: readonly string[]): Muscle[] {
  const known = new Set(values.filter((value) => isMuscle(value)));

  return MUSCLES.filter((muscle) => known.has(muscle));
}

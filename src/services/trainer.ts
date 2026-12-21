import { listSessions } from "../db/sessions";
import { bodyweightTrendFor } from "./bodyweight";
import { weekStatsFor } from "./stats";
import { ownerAccess } from "../shares";
import type { IdentityGate } from "../identity-gate";
import type { ShareResource } from "../share-types";
import type { Locale } from "../domain/locale";

export { planData } from "./trainer-plans";

interface AthleteEntry {
  readonly user_id: string;
  readonly display_name: string;
  readonly resources: readonly ShareResource[];
}

export async function snapshot(
  db: Readonly<D1Database>,
  gate: IdentityGate,
  viewer: string,
  entry: AthleteEntry,
  detail: boolean,
  locale: Locale,
) {
  const owner = entry.user_id;

  const allowed = await Promise.all(
    entry.resources.map((area) => ownerAccess(gate, viewer, owner, area)),
  );

  if (allowed.includes("unavailable")) return "unavailable";

  if (allowed.includes("denied") || viewer === owner) return "gone";
  const training = entry.resources.includes("training");
  const now = Date.now();

  const [sessions, stats, trend] = await Promise.all([
    training ? listSessions(db, owner, { limit: detail ? 30 : 1, include: "swim" }, locale) : [],
    training ? weekStatsFor(db, owner, now, { weeks: detail ? 4 : 1 }) : undefined,
    entry.resources.includes("bodyweight") ? bodyweightTrendFor(db, owner, now, 4) : undefined,
  ]);

  return { entry, sessions, stats, trend };
}

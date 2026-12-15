import { Hono } from "hono";
import { localizedExercises } from "../db/exercise-translations";
import { findExercise, listExercises } from "../db/exercises";
import { exerciseLastUsed } from "../db/stats";
import type { SimilarExercise } from "../domain/similar-exercises";
import { similarExercises } from "../domain/similar-exercises";
import { validationError } from "../http";
import { availableEquipment } from "../services/gyms";
import { listQuerySchema, zodIssues } from "../schemas";
import type { LocalizedExercise } from "../exercise-types";
import type { TrainingEnv } from "./training-support";
import { notFound } from "./training-support";

/** The rank fields by exercise id; the localized rows keep their order from `ranked`. */
function metaOf(ranked: readonly Readonly<SimilarExercise>[]): ReadonlyMap<
  string,
  {
    readonly shared_secondary: number;
    readonly last_used_on: string | null;
    readonly equipment_available: boolean;
  }
> {
  const meta = new Map<
    string,
    {
      readonly shared_secondary: number;
      readonly last_used_on: string | null;
      readonly equipment_available: boolean;
    }
  >();

  for (const entry of ranked) {
    const {
      exercise: { id },
      available,
      ...rest
    } = entry;

    meta.set(id, { ...rest, equipment_available: available });
  }

  return meta;
}

/**
 * GET /api/exercises/:id/similar (issue #276): the ranked swap candidates. The ranking is the pure
 * `similarExercises`; this route only loads catalog and history and localizes the names (ADR-019).
 */
export function exerciseSimilarRoutes(): Hono<TrainingEnv> {
  const app = new Hono<TrainingEnv>();

  // oxlint-disable-next-line typescript/prefer-readonly-parameter-types -- Hono owns the handler contract; its Context is a mutable router type that no readonly mapping can express.
  app.get("/api/exercises/:id/similar", async (c) => {
    const userId = c.get("userId");
    const exercise = await findExercise(c.env.DB, c.req.param("id"), userId);

    if (exercise === undefined) return c.json(notFound("exercise"), 404);

    const query = listQuerySchema.safeParse(c.req.query());

    if (!query.success)
      return c.json(validationError("Invalid query.", zodIssues(query.error.issues)), 400);

    const catalog = await listExercises(c.env.DB, userId, "active");

    const ranked = similarExercises(
      exercise,
      catalog,
      await exerciseLastUsed(c.env.DB, userId),
      await availableEquipment(c.env.DB, userId),
    ).slice(0, query.data.limit);

    const localized = await localizedExercises(
      c.env.DB,
      ranked.map((entry: Readonly<SimilarExercise>) => entry.exercise),
      c.get("locale"),
    );

    const meta = metaOf(ranked);

    return c.json({
      suggestions: localized.flatMap((entry: Readonly<LocalizedExercise>) => {
        const extra = meta.get(entry.id);

        return extra === undefined ? [] : [{ ...entry, ...extra }];
      }),
    });
  });

  return app;
}

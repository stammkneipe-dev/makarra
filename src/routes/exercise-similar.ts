import { Hono } from "hono";
import { localizedExercises } from "../db/exercise-translations";
import { findExercise } from "../db/exercises";
import { exerciseLastUsed } from "../db/stats";
import type { SimilarExercise } from "../domain/similar-exercises";
import { similarExercises } from "../domain/similar-exercises";
import type { SessionProposalEntry } from "../domain/session-proposal";
import { proposeSession, tappedMuscles } from "../domain/session-proposal";
import { validationError } from "../http";
import { gymExercises, swapCatalog } from "../services/gym-exercises";
import { listQuerySchema, sessionProposalQuerySchema, zodIssues } from "../schemas";
import type { TrainingEnv } from "./training-support";
import { limitationsFor, notFound } from "./training-support";

/** A localized catalog row, read from the helper that returns it: no extra module for one type. */
type LocalizedRow = Readonly<Awaited<ReturnType<typeof localizedExercises>>[number]>;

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

/** Catalog rankings shared by the swap sheet and the session builder. */
export function exerciseSimilarRoutes(): Hono<TrainingEnv> {
  const app = new Hono<TrainingEnv>();

  app.route("/", similarRoutes());
  app.route("/", sessionProposalRoutes());

  return app;
}

/**
 * GET /api/exercises/:id/similar (issue #276): the ranked swap candidates. The ranking is the pure
 * `similarExercises`; this route only loads catalog and history and localizes the names (ADR-019).
 */
function similarRoutes(): Hono<TrainingEnv> {
  const app = new Hono<TrainingEnv>();

  // oxlint-disable-next-line typescript/prefer-readonly-parameter-types -- Hono owns the handler contract; its Context is a mutable router type that no readonly mapping can express.
  app.get("/api/exercises/:id/similar", async (c) => {
    const userId = c.get("userId");
    const exercise = await findExercise(c.env.DB, c.req.param("id"), userId);

    if (exercise === undefined) return c.json(notFound("exercise"), 404);

    const query = listQuerySchema.safeParse(c.req.query());

    if (!query.success)
      return c.json(validationError("Invalid query.", zodIssues(query.error.issues)), 400);

    const { catalog, filter } = await swapCatalog(c.env.DB, userId);

    // Denied exercises never appear; the rest rank by what the gym shows (ADR-038).
    const ranked = similarExercises(
      exercise,
      catalog,
      await exerciseLastUsed(c.env.DB, userId),
      filter,
      await limitationsFor(c.env.DB, userId),
    ).slice(0, query.data.limit);

    const localized = await localizedExercises(
      c.env.DB,
      ranked.map((entry: Readonly<SimilarExercise>) => entry.exercise),
      c.get("locale"),
    );

    const meta = metaOf(ranked);

    return c.json({
      suggestions: localized.flatMap((entry: LocalizedRow) => {
        const extra = meta.get(entry.id);

        return extra === undefined ? [] : [{ ...entry, ...extra }];
      }),
    });
  });

  return app;
}

/**
 * GET /api/session-proposal (issue #285): the exercises for a session built by tapping muscles.
 * The ranking is the pure `proposeSession`; this route only loads catalog and history and
 * localizes the names (ADR-019). Unknown muscle ids are skipped, so an app newer than the Worker
 * still gets a proposal for the muscles both know.
 */
function sessionProposalRoutes(): Hono<TrainingEnv> {
  const app = new Hono<TrainingEnv>();

  // oxlint-disable-next-line typescript/prefer-readonly-parameter-types -- Hono owns the handler contract; its Context is a mutable router type that no readonly mapping can express.
  app.get("/api/session-proposal", async (c) => {
    const userId = c.get("userId");
    const muscles = tappedMuscles(c.req.queries("muscles") ?? []);

    if (muscles.length === 0) return c.json(validationError("Pick at least one muscle.", []), 400);

    const query = sessionProposalQuerySchema.safeParse(c.req.query());

    if (!query.success)
      return c.json(validationError("Invalid query.", zodIssues(query.error.issues)), 400);

    const ranked = proposeSession(
      muscles,
      await gymExercises(c.env.DB, userId, "active", "active"),
      await exerciseLastUsed(c.env.DB, userId),
      query.data.limit,
      await limitationsFor(c.env.DB, userId),
    );

    const localized = await localizedExercises(
      c.env.DB,
      ranked.map((entry: Readonly<SessionProposalEntry>) => entry.exercise),
      c.get("locale"),
    );

    const meta = new Map(
      ranked.map((entry: Readonly<SessionProposalEntry>) => [
        entry.exercise.id,
        { matched_muscles: entry.matched_muscles, last_used_on: entry.last_used_on },
      ]),
    );

    return c.json({
      proposal: localized.flatMap((entry: LocalizedRow) => {
        const extra = meta.get(entry.id);

        return extra === undefined ? [] : [{ exercise: entry, ...extra }];
      }),
    });
  });

  return app;
}

import type { z } from "zod";
import { findProgram, findProgramByRequest, insertProgram } from "../db/programs";
import type { Locale } from "../domain/locale";
import type { programCreateSchema } from "../program-schemas";
import type { Program } from "../program-types";
import type { Refusal } from "./program-support";
import { prepareProgram } from "./program-support";

type ProgramCreate = z.infer<typeof programCreateSchema>;

export type CreatedProgram =
  | { readonly ok: true; readonly replay: boolean; readonly program: Program | undefined }
  | ({ readonly ok: false } & Refusal);

/** POST /api/programs and create_program: replay, checks, insert. */
export async function createProgram(
  db: Readonly<D1Database>,
  body: Readonly<ProgramCreate>,
  userId: string,
  locale: Locale,
): Promise<CreatedProgram> {
  const requestId = body.client_request_id;

  const replay =
    requestId === undefined ? undefined : await findProgramByRequest(db, requestId, userId, locale);

  if (replay !== undefined) return { ok: true, replay: true, program: replay };

  const prepared = await prepareProgram(db, body.workouts, userId, locale);

  if (!prepared.ok) return prepared;

  const id = crypto.randomUUID();

  await insertProgram(db, {
    id,
    userId,
    clientRequestId: requestId ?? null,
    title: body.title,
    description: body.description ?? null,
    experience: body.experience ?? "beginner",
    equipment: body.equipment ?? "gym",
    sessions_per_week: body.sessions_per_week,
    weeks: body.weeks,
    deload_week: body.deload_week ?? null,
    deload_load_percent: body.deload_load_percent ?? 70,
    workouts: prepared.workouts,
    nowIso: new Date().toISOString(),
  });

  return { ok: true, replay: false, program: await findProgram(db, id, userId, locale) };
}

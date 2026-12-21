import { Hono, type Context } from "hono";
import { z } from "zod";
import { htmlResponse } from "../http";
import { coachPatchSchema, coachPlanEditSchema, planCreateSchema } from "../plan-schemas";
import { zodIssues } from "../schemas";
import { decisionPage } from "../dashboard/trainer";
import { run } from "./coach-plans";
import type { Clock, TrainingEnv } from "./training-support";

const formSchema = z.object({
  title: z.string(),
  planned_on: z.string(),
  exercise_id: z.string(),
  reps: z.coerce.number(),
  weight: z.coerce.number(),
  sets: z.coerce.number().int().min(1).max(20),
});

/** One parsed form value: Hono returns strings, files and nested or repeated fields. */
type FormValue =
  | string
  | Readonly<File>
  | readonly (string | Readonly<File>)[]
  | { readonly [key: string]: FormValue };

/** Echoed on a JSON failure so the editor can keep every field the user typed. */
const ECHO_FIELDS = [
  "definition",
  "title",
  "planned_on",
  "notes",
  "exercise_id",
  "sets",
  "reps",
  "weight",
] as const;

function acceptsJson(
  // oxlint-disable-next-line typescript/prefer-readonly-parameter-types -- Hono provides a mutable request context.
  c: Context<TrainingEnv>,
) {
  return c.req.header("Accept")?.includes("application/json") === true;
}

function submittedFields(form: { readonly [key: string]: FormValue }) {
  const submitted: Record<string, string> = {};
  const text = z.string();

  for (const field of ECHO_FIELDS) {
    const value = text.safeParse(form[field]);

    if (value.success) submitted[field] = value.data;
  }

  return submitted;
}

function invalidInput(
  // oxlint-disable-next-line typescript/prefer-readonly-parameter-types -- Hono provides a mutable request context.
  c: Context<TrainingEnv>,
  json: boolean,
  submitted: Readonly<Record<string, string>>,
  issues: Parameters<typeof zodIssues>[0],
) {
  if (!json) return htmlResponse(decisionPage("Bitte prüfe deine Eingaben."), 400);

  return c.json(
    {
      ok: false,
      error: {
        code: "validation",
        message: "Invalid plan.",
        details: { issues: zodIssues(issues) },
      },
      submitted,
    },
    400,
  );
}

/** A form column holding JSON: a file or bad JSON fails the string, then the schema checks the value. */
function jsonColumn<T extends z.ZodType>(schema: T) {
  return z
    .string()
    .max(60000)
    .transform((text, ctx: Readonly<Pick<z.RefinementCtx<string>, "addIssue">>) => {
      try {
        return schema.parse(JSON.parse(text));
      } catch {
        ctx.addIssue({ code: "custom", message: "Invalid plan." });

        return z.NEVER;
      }
    });
}

const createColumn = jsonColumn(planCreateSchema);
const editColumn = jsonColumn(coachPlanEditSchema);

export function coachForms(clock: Clock = Date.now) {
  const app = new Hono<TrainingEnv>();
  const path = "/trainer/:ownerId/plans";

  app.route("/", createForm(path, clock));
  app.route("/", editForm(path, clock));
  // oxlint-disable-next-line typescript/prefer-readonly-parameter-types -- Hono provides a mutable request context.
  app.post(`${path}/:id/delete`, (c) => run(c, { kind: "delete", id: c.req.param("id") }, clock));

  return app;
}

function createForm(path: string, clock: Clock) {
  const app = new Hono<TrainingEnv>();
  // oxlint-disable-next-line typescript/prefer-readonly-parameter-types -- Hono provides a mutable request context.
  app.post(path, async (c) => {
    const form = await c.req.parseBody();
    const json = acceptsJson(c);
    const submitted = submittedFields(form);
    const definition = form["definition"];

    if (definition !== undefined) {
      const body = createColumn.safeParse(definition);

      return body.success
        ? run(c, { kind: "create", body: body.data }, clock, { json, submitted })
        : invalidInput(c, json, submitted, body.error.issues);
    }

    const legacy = formSchema.safeParse(form);

    if (!legacy.success) return invalidInput(c, json, submitted, legacy.error.issues);
    const { title, planned_on, exercise_id, sets, reps, weight } = legacy.data;

    const body = planCreateSchema.safeParse({
      title,
      planned_on,
      exercises: [
        { exercise_id, sets: Array.from({ length: sets }, () => ({ reps, weight_kg: weight })) },
      ],
    });

    return body.success
      ? run(c, { kind: "create", body: body.data }, clock, { json, submitted })
      : invalidInput(c, json, submitted, body.error.issues);
  });

  return app;
}

function editForm(path: string, clock: Clock) {
  const app = new Hono<TrainingEnv>();
  // oxlint-disable-next-line typescript/prefer-readonly-parameter-types -- Hono provides a mutable request context.
  app.post(path + "/:id", async (c) => {
    const form = await c.req.parseBody();
    const json = acceptsJson(c);
    const submitted = submittedFields(form);
    const definition = form["definition"];
    const id = c.req.param("id") ?? "";

    if (definition !== undefined) {
      const patch = editColumn.safeParse(definition);

      return patch.success
        ? run(c, { kind: "replace", id, patch: patch.data }, clock, { json, submitted })
        : invalidInput(c, json, submitted, patch.error.issues);
    }

    const patch = coachPatchSchema.safeParse(form);

    return patch.success
      ? run(c, { kind: "patch", id, patch: patch.data }, clock, { json, submitted })
      : invalidInput(c, json, submitted, patch.error.issues);
  });

  return app;
}

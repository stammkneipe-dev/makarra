import { z } from "zod";
import { compactRead } from "../mcp/ai-reads";
import { argumentObject, coachTools, type CoachTool } from "../mcp/ai-tools";
import type { ToolContext } from "../mcp/tool-kit";
import { days, edit, start, writeRequest, type Action } from "./ai-schema";

const INVALID = "Invalid arguments. Check the tool schema.";

type Propose = (action: Action) => Promise<string>;

const functionParameters = z.record(z.string(), z.json());

/** A function tool for the SDK runner; `schema` is a draft-07 object schema as JSON text. */
function runnable(
  name: string,
  description: string,
  schema: string,
  run: (raw: string) => Promise<string>,
) {
  const parameters = functionParameters.parse(JSON.parse(schema));

  return { type: "function" as const, function: { name, description, parameters, function: run } };
}

/** A coach-shaped tool whose arguments map onto one plan action with its own summary. */
function planned<T extends object>(
  name: string,
  description: string,
  // oxlint-disable-next-line typescript/prefer-readonly-parameter-types -- Zod's schema converter requires its full schema type.
  schema: z.ZodType<T>,
  toAction: (input: T) => Action,
  propose: Propose,
) {
  const parameters = JSON.stringify(z.toJSONSchema(schema, { io: "input", target: "draft-7" }));

  return runnable(name, description, parameters, (raw: string) => {
    const parsed = schema.safeParse(argumentObject(raw));

    return parsed.success ? propose(toAction(parsed.data)) : Promise.resolve(INVALID);
  });
}

/** An MCP tool as is: reads run now, writes become a `tool` card. */
function mcp(spec: Readonly<CoachTool>, propose: Propose) {
  return runnable(spec.name, spec.description, spec.parameters, async (raw: string) => {
    if (!spec.readOnly)
      return (await spec.check(raw))
        ? propose({ kind: "tool", name: spec.name, input: raw })
        : INVALID;
    const result = await spec.call(raw);

    return result === null ? INVALID : compactRead(spec.name, result);
  });
}

/** Plan tools keep their card kinds; these names replace the MCP spec of the same name. */
function planTools(propose: Propose) {
  return {
    start_program: planned(
      "start_program",
      "Start a program from list_programs by id. Monday=1, Sunday=7.",
      start,
      (input) => ({ kind: "start", ...input }),
      propose,
    ),
    create_schedule: planned(
      "create_schedule",
      "Propose complete dated workouts.",
      z.strictObject({ days }),
      (input) => ({ kind: "schedule", days: input.days }),
      propose,
    ),
    edit_plan: planned(
      "edit_plan",
      "Replace one planned standalone workout by id.",
      edit,
      (input) => ({ kind: "edit", ...input }),
      propose,
    ),
    delete_plan: planned(
      "delete_plan",
      "Delete one planned workout by id.",
      z.strictObject({ id: z.string().min(1).max(80) }),
      (input) => ({ kind: "delete", id: input.id }),
      propose,
    ),
    propose: planned(
      "propose",
      "Propose a change to the running program, a note on a session, or a ready workout on a date.",
      writeRequest,
      (input) => input.action,
      propose,
    ),
  };
}

/** Onboarding only plans: programs, a schedule, and the reads they need. */
const ONBOARDING: ReadonlySet<string> = new Set([
  "start_program",
  "create_schedule",
  "search_exercises",
  "list_programs",
  "list_ready_workouts",
  "get_profile",
  "list_gyms",
]);

/** Every coach tool: the plan tools with their card kinds, then every other MCP tool. */
export function tools(ctx: ToolContext, propose: Propose, onboarding: boolean) {
  const own = planTools(propose);
  const ownNames: ReadonlySet<string> = new Set(Object.keys(own));

  const wanted = (name: string) => !onboarding || ONBOARDING.has(name);

  const fromMcp = [...coachTools(ctx).values()].flatMap((spec) =>
    ownNames.has(spec.name) || !wanted(spec.name) ? [] : [mcp(spec, propose)],
  );

  const kept = [];

  for (const item of Object.values(own)) if (wanted(item.function.name)) kept.push(item);

  return [...kept, ...fromMcp];
}

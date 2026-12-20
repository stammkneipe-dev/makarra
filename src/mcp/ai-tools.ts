import type { CallToolResult, StandardSchemaWithJSON } from "@modelcontextprotocol/server";
import { z } from "zod";
import { allTools } from "./registrations";
import type { ToolContext, ToolRegistry, ToolSpec } from "./tool-kit";

const jsonObject = z.record(z.string(), z.json());

const objectSchema = z.object({
  type: z.literal("object"),
  properties: jsonObject.optional(),
  required: z.array(z.string()).optional(),
});

/** The coach only ever touches the signed-in user's own data, so it never sees `owner`. */
const OWNER = "owner";

/** Reads other users' shares; the coach has no business there. */
const HIDDEN: ReadonlySet<string> = new Set(["list_athletes"]);

/** One MCP tool as the coach sees it. Arguments travel as the model's raw JSON text. */
export interface CoachTool {
  readonly name: string;
  readonly title: string;
  readonly description: string;
  readonly readOnly: boolean;
  readonly destructive: boolean;
  /** The spec's own draft-07 input schema without `owner`. */
  readonly parameters: string;
  /** Validates without running; false for `owner`, non-object JSON or any schema issue. */
  readonly check: (args: string) => Promise<boolean>;
  /** Validates and runs; null when the arguments are refused. */
  readonly call: (args: string) => Promise<CallToolResult | null>;
}

/** The arguments as a JSON object, or null for anything else. */
export function argumentObject(raw: string) {
  try {
    const parsed = jsonObject.safeParse(JSON.parse(raw));

    return parsed.success ? parsed.data : null;
  } catch {
    return null;
  }
}

function withoutOwner(text: string): string | null {
  const raw = argumentObject(text);
  const schema = objectSchema.safeParse(raw);

  if (raw === null || !schema.success) return null;

  const { [OWNER]: _owner, ...properties } = schema.data.properties ?? {};

  const required = (schema.data.required ?? []).filter((key) => key !== OWNER);
  const { $schema: _dialect, ...rest } = raw;

  return JSON.stringify({ ...rest, properties, required });
}

function coachTool<S extends StandardSchemaWithJSON>(
  spec: Readonly<ToolSpec<S>>,
): CoachTool | null {
  const parameters = withoutOwner(
    JSON.stringify(spec.input["~standard"].jsonSchema.input({ target: "draft-07" })),
  );

  if (parameters === null) return null;

  const validate = async (text: string) => {
    const args = argumentObject(text);

    if (args === null || Object.hasOwn(args, OWNER)) return null;
    const parsed = await spec.input["~standard"].validate(args);

    return parsed.issues === undefined ? parsed : null;
  };

  return {
    name: spec.name,
    title: spec.title,
    description: spec.description,
    readOnly: spec.annotations.readOnlyHint === true,
    destructive: spec.annotations.destructiveHint === true,
    parameters,
    check: async (args) => (await validate(args)) !== null,
    call: async (args) => {
      const parsed = await validate(args);

      return parsed === null ? null : spec.run(parsed.value);
    },
  };
}

/** Every tool of the MCP server (src/mcp/registrations.ts) except HIDDEN, by name. */
export function coachTools(context: ToolContext): ReadonlyMap<string, CoachTool> {
  const tools = new Map<string, CoachTool>();

  const registry: ToolRegistry = {
    add(spec) {
      if (HIDDEN.has(spec.name)) return;
      const tool = coachTool(spec);

      if (tool === null) console.error("coach tool schema skipped", spec.name);
      else tools.set(spec.name, tool);
    },
  };

  for (const register of allTools) register(registry, context);

  return tools;
}

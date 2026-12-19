import type {
  CallToolResult,
  StandardSchemaWithJSON,
  ToolAnnotations,
  ToolCallback,
} from "@modelcontextprotocol/server";
import type { Locale } from "../domain/locale";
import type { IdentityGate } from "../identity-gate";
import type { Clock } from "../services/training";

/**
 * What every tool runs against: D1, the one user the bearer token resolved to, that request's
 * locale, and the identity gate, which read tools ask when they read another user's shared data.
 */
export interface ToolContext {
  readonly db: Readonly<D1Database>;
  readonly userId: string;
  readonly locale: Locale;
  readonly clock: Clock;
  readonly gate: IdentityGate;
}

export interface ToolSpec<S extends StandardSchemaWithJSON> {
  readonly name: string;
  readonly title: string;
  readonly description: string;
  readonly annotations: ToolAnnotations;
  readonly input: S;
  readonly run: ToolCallback<S> &
    ((input: StandardSchemaWithJSON.InferOutput<S>) => Promise<CallToolResult>);
}

/** Registers one tool on the request's server; tools never see the server itself. */
export interface ToolRegistry {
  readonly add: <S extends StandardSchemaWithJSON>(spec: ToolSpec<S>) => void;
}

/** Adds one tool, or a few that share helpers, to a request's server. */
export type ToolRegistration = (registry: ToolRegistry, context: ToolContext) => void;

type Structured = NonNullable<CallToolResult["structuredContent"]>;

export const READ_ONLY: ToolAnnotations = { readOnlyHint: true, openWorldHint: false };

export const WRITE: ToolAnnotations = {
  readOnlyHint: false,
  destructiveHint: false,
  idempotentHint: false,
  openWorldHint: false,
};

export const DESTRUCTIVE: ToolAnnotations = {
  readOnlyHint: false,
  destructiveHint: true,
  idempotentHint: true,
  openWorldHint: false,
};

/**
 * Structured content plus the same JSON as text: clients that only read text blocks still get the
 * data, as the MCP spec recommends for tools without an output schema.
 */
export function toolResult(summary: string, data: Structured): CallToolResult {
  return {
    content: [
      { type: "text", text: summary },
      { type: "text", text: JSON.stringify(data) },
    ],
    structuredContent: data,
  };
}

/** A refusal the agent can act on, with the REST error code it would have got. */
export function toolError(code: string, message: string): CallToolResult {
  return {
    content: [{ type: "text", text: message }],
    structuredContent: { error: { code, message } },
    isError: true,
  };
}

/** Zod issues as one line the agent can read: `path: message; path: message`. */
export function issueText(
  issues: readonly Readonly<{ readonly path: string; readonly message: string }>[],
): string {
  const parts: string[] = [];

  for (const issue of issues) parts.push(issue.path + ": " + issue.message);

  return parts.join("; ");
}

export function plural(count: number, one: string, many: string): string {
  return String(count) + " " + (count === 1 ? one : many);
}

import {
  createMcpHandler,
  McpServer,
  originValidationResponse,
} from "@modelcontextprotocol/server";
import { exerciseTools } from "./exercise-tools";
import { muscleTools } from "./muscle-tools";
import { planningTools } from "./schedule-tools";
import { programTools } from "./program-tools";
import { readTools } from "./read-tools";
import { statsTools } from "./stats-tools";
import { templateTools } from "./template-tools";
import type { ToolContext, ToolRegistry } from "./tool-kit";
import { writeTools } from "./write-tools";

/** The SDK's types reference Node's Buffer; the Worker build has no Node types, so name it here. */
declare global {
  interface Buffer extends Uint8Array {}
}

const INSTRUCTIONS =
  "Makarra is a free fitness tracker for the signed-in user: strength workouts, rides, swims, " +
  "bodyweight, plans, templates, and programs. Weights are kg, heights cm, swim durations " +
  "minutes, other durations seconds, dates YYYY-MM-DD in Europe/Berlin. Resolve exercise ids " +
  "with search_exercises; create_exercise only when that search finds none. List tools return " +
  "summaries: pass detail: true only when you need every set, and keep limit small. Log a " +
  "finished strength session with log_strength_session, optionally with plan_id to complete " +
  "that plan. No tool deletes a session or a weigh-in; delete_plan is the only delete and does " +
  "not remove logged sessions. Repeat the same client_request_id to retry a write without a " +
  "duplicate. One weigh-in per day.";

/** One server per request, scoped to one user: stateless, no MCP session to keep. */
export function mcpServer(context: ToolContext): McpServer {
  const server = new McpServer(
    { name: "makarra", title: "Makarra", version: "1.0.0" },
    { instructions: INSTRUCTIONS },
  );

  const registry: ToolRegistry = {
    add: (spec) => {
      server.registerTool(
        spec.name,
        {
          title: spec.title,
          description: spec.description,
          annotations: spec.annotations,
          inputSchema: spec.input,
        },
        spec.run,
      );
    },
  };

  for (const register of [
    ...readTools,
    ...statsTools,
    ...muscleTools,
    ...planningTools,
    ...templateTools,
    ...programTools,
    ...writeTools,
    ...exerciseTools,
  ])
    register(registry, context);

  return server;
}

/**
 * Browsers must not drive /mcp from a foreign page (DNS rebinding, MCP transport spec). Clients
 * outside a browser send no Origin and pass.
 */
const ALLOWED_ORIGIN_HOSTS = ["makarra.stammkneipe.dev", "localhost", "127.0.0.1", "[::1]"];

/** Serves one Streamable HTTP request for an authenticated user, with a bounded request body. */
export function mcpResponse(
  // oxlint-disable-next-line typescript/prefer-readonly-parameter-types -- the SDK handler takes the runtime's mutable Request.
  request: Request,
  context: ToolContext,
  maxBodyBytes: number,
): Promise<Response> {
  const refused = originValidationResponse(request, ALLOWED_ORIGIN_HOSTS);

  if (refused !== undefined) return Promise.resolve(refused);

  // Same ceiling as the Hono app: a POST body over it is answered 413 before anything is parsed.
  return createMcpHandler(() => mcpServer(context), {
    maxRequestBodySize: maxBodyBytes,
  }).fetch(request);
}

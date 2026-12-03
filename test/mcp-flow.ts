import { z } from "zod";

import { appFetch } from "./auth-flow";

// Drives /mcp the way a 2025-era Streamable HTTP client does: one JSON-RPC POST per call, the answer
// either a JSON body or one SSE event.

export const PROTOCOL_VERSION = "2025-06-18";

const RpcSchema = z.object({
  jsonrpc: z.literal("2.0"),
  id: z.union([z.number(), z.string(), z.null()]),
  result: z.json().optional(),
  error: z.object({ code: z.number(), message: z.string() }).optional(),
});

export const ToolListSchema = z.object({
  tools: z.array(
    z.object({
      name: z.string(),
      description: z.string(),
      inputSchema: z.object({ type: z.literal("object") }),
      annotations: z.object({
        readOnlyHint: z.boolean().optional(),
        destructiveHint: z.boolean().optional(),
      }),
    }),
  ),
});

export const ToolResultSchema = z.object({
  content: z.array(z.object({ type: z.literal("text"), text: z.string() })),
  structuredContent: z.record(z.string(), z.json()).optional(),
  isError: z.boolean().optional(),
});

export type ToolResult = z.infer<typeof ToolResultSchema>;

export function mcpPost(
  token: string | undefined,
  body: string,
  extra: Readonly<Record<string, string>> = {},
): Promise<Response> {
  const headers = new Headers({
    "content-type": "application/json",
    accept: "application/json, text/event-stream",
    "mcp-protocol-version": PROTOCOL_VERSION,
    ...extra,
  });

  if (token !== undefined) headers.set("authorization", "Bearer " + token);

  return appFetch("/mcp", { method: "POST", headers, body });
}

/** The JSON-RPC message in a JSON body or in the data line of an SSE event. */
function rpcMessage(text: string, contentType: string): z.infer<typeof RpcSchema> {
  const json = contentType.includes("text/event-stream")
    ? text
        .split("\n")
        .filter((line) => line.startsWith("data: "))
        .map((line) => line.slice("data: ".length))
        .join("")
    : text;

  return RpcSchema.parse(JSON.parse(json));
}

/** Sends one request and returns its result; params is a JSON object literal, as on the wire. */
export async function rpc(
  token: string,
  method: string,
  params: string,
): Promise<z.core.util.JSONType> {
  const body =
    '{"jsonrpc":"2.0","id":1,"method":' + JSON.stringify(method) + ',"params":' + params + "}";

  const response = await mcpPost(token, body);
  const message = rpcMessage(await response.text(), response.headers.get("content-type") ?? "");

  if (message.error !== undefined) throw new Error(method + ": " + message.error.message);

  return message.result ?? null;
}

const InitializeSchema = z.object({
  protocolVersion: z.string(),
  serverInfo: z.object({ name: z.string() }),
  capabilities: z.object({ tools: z.object({}).optional() }),
  instructions: z.string().optional(),
});

export async function initialize(token: string): Promise<z.infer<typeof InitializeSchema>> {
  const params = JSON.stringify({
    protocolVersion: PROTOCOL_VERSION,
    capabilities: {},
    clientInfo: { name: "makarra-test", version: "1.0.0" },
  });

  return InitializeSchema.parse(await rpc(token, "initialize", params));
}

export async function listTools(token: string): Promise<z.infer<typeof ToolListSchema>> {
  return ToolListSchema.parse(await rpc(token, "tools/list", "{}"));
}

export async function callTool(token: string, name: string, args: string): Promise<ToolResult> {
  const params = '{"name":' + JSON.stringify(name) + ',"arguments":' + args + "}";

  return ToolResultSchema.parse(await rpc(token, "tools/call", params));
}

/** The tool's structured content, read with the caller's expectation of it. */
export async function structured(token: string, name: string, args: string) {
  return (await callTool(token, name, args)).structuredContent;
}

const ToolErrorSchema = z.object({ error: z.object({ code: z.string() }) });

/** The REST error code a refused tool call carries. */
export async function toolErrorCode(token: string, name: string, args: string): Promise<string> {
  const result = await callTool(token, name, args);

  return result.isError === true
    ? ToolErrorSchema.parse(result.structuredContent).error.code
    : "ok";
}

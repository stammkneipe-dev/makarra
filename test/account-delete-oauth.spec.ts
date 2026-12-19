import { env } from "cloudflare:workers";
import { describe, expect, it } from "vitest";
import { oauthHelpers } from "../src/oauth";
import { listTools, mcpPost } from "./mcp-flow";
import { oauthAccessToken } from "./oauth-flow";
import { ExportSchema } from "./read-flow";
import { send, userToken } from "./training-flow";

const TOOLS_LIST = JSON.stringify({ jsonrpc: "2.0", id: 1, method: "tools/list", params: {} });

describe("account delete with MCP OAuth grants", () => {
  it("revokes the user's grants, so a valid MCP access token gets 401", async () => {
    const mcpToken = await oauthAccessToken("del-oauth");
    expect((await listTools(mcpToken)).tools.length).toBeGreaterThan(0);
    const token = await userToken("del-oauth");
    const exported = await send(token, "GET", "/api/export");
    const userId = ExportSchema.parse(await exported.json()).user.id;
    expect((await oauthHelpers(env).listUserGrants(userId)).items).toHaveLength(1);

    const body = JSON.stringify({ email: "del-oauth@example.com" });
    expect((await send(token, "DELETE", "/api/account", body)).status).toBe(200);

    expect((await oauthHelpers(env).listUserGrants(userId)).items).toEqual([]);
    expect((await mcpPost(mcpToken, TOOLS_LIST)).status).toBe(401);
  });
});

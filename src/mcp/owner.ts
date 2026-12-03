import type { CallToolResult } from "@modelcontextprotocol/server";
import { z } from "zod";
import type { ShareResource } from "../share-types";
import { ownerAccess } from "../shares";
import type { ToolContext } from "./tool-kit";
import { toolError } from "./tool-kit";

/** The optional `owner` of a read tool: another user who shared this area with the caller (#81). */
export const ownerInput = z
  .string()
  .trim()
  .min(1)
  .max(80)
  .optional()
  .describe(
    "User id of someone who shares this area with the user (incoming in GET /api/shares); omit for own data",
  );

export type DataOwner =
  | { readonly ok: true; readonly userId: string }
  | { readonly ok: false; readonly refusal: CallToolResult };

/**
 * Whose data a read tool reads: the caller's own without `owner`, or the owner's when Keto has a
 * share. No share reads as not_found, like the REST API; Keto unreachable as unavailable.
 */
export async function dataOwner(
  context: ToolContext,
  owner: string | undefined,
  resource: ShareResource,
): Promise<DataOwner> {
  if (owner === undefined) return { ok: true, userId: context.userId };

  const access = await ownerAccess(context.gate, context.userId, owner, resource);

  if (access === "allowed") return { ok: true, userId: owner };

  if (access === "unavailable")
    return {
      ok: false,
      refusal: toolError("unavailable", "The identity service is unreachable. Try again shortly."),
    };

  return { ok: false, refusal: toolError("not_found", "Nothing shared by that user.") };
}

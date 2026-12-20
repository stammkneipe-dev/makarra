import { sha256Hex } from "../auth";
import { claim, completed, pendingProposal, propose } from "../db/ai-coach";
import type { ToolContext } from "../mcp/tool-kit";
import type { Action, Onboarding } from "./ai-schema";
import { stored } from "./ai-schema";
import { execute } from "./ai-execute";
import { coachTools } from "../mcp/ai-tools";
import { preview, toolTitle } from "./ai-titles";

export type Card = {
  readonly kind: Action["kind"];
  readonly summary: string;
  readonly destructive: boolean;
  readonly token: string;
  /** Only for `kind: "tool"`: the action label in the request locale. */
  readonly title?: string;
};

function toolCard(ctx: ToolContext, a: Extract<Action, { kind: "tool" }>) {
  const spec = coachTools(ctx).get(a.name);

  return {
    title: toolTitle(a.name, spec?.title ?? a.name, ctx.locale),
    destructive: spec?.destructive === true,
  };
}

export type Draft = {
  readonly action: Exclude<Action, { kind: "tool" }> | { readonly name: string };
  readonly summary: string;
  readonly onboarding: Onboarding | undefined;
};

/** Only a draft, never evidence of a write. Keep credentials, revisions and raw MCP JSON private. */
export async function draft(ctx: ToolContext): Promise<Draft | null> {
  const payload = await pendingProposal(ctx.db, ctx.userId, ctx.clock());

  if (payload === null) return null;
  const { action, summary, onboarding } = stored.parse(JSON.parse(payload));

  return {
    action: action.kind === "tool" ? { name: action.name } : action,
    summary,
    onboarding,
  };
}

export async function card(
  ctx: ToolContext,
  a: Action,
  onboarding?: Onboarding,
): Promise<Card | null> {
  const details = await preview(ctx, a);

  if (!details) return null;
  const token = crypto.randomUUID();
  await propose(
    ctx.db,
    ctx.userId,
    await sha256Hex(token),
    JSON.stringify({ action: a, ...details, onboarding }),
    ctx.clock(),
  );

  if (a.kind === "tool")
    return { kind: a.kind, summary: details.summary, token, ...toolCard(ctx, a) };

  return {
    kind: a.kind,
    summary: details.summary,
    token,
    destructive:
      a.kind === "edit" ||
      a.kind === "delete" ||
      a.kind === "end" ||
      (a.kind === "start" && details.run !== null),
  };
}

export async function confirm(ctx: ToolContext, token: string, dismiss: boolean): Promise<boolean> {
  const digest = await sha256Hex(token);
  const { db, userId, clock } = ctx;
  const payload = await claim(db, userId, digest, clock(), dismiss);

  if (payload === null) return !dismiss && completed(db, userId, digest, clock(), false);

  if (dismiss) return true;
  const pending = stored.parse(JSON.parse(payload));
  const details = await preview(ctx, pending.action);

  if (details?.run !== pending.run || details.summary !== pending.summary) return false;

  const applied = await execute(ctx, pending.action, pending.run);

  if (!applied) return false;

  return completed(db, userId, digest, clock(), true);
}

import { sha256Hex } from "../auth";
import { claim, completed, propose } from "../db/ai-coach";
import type { ToolContext } from "../mcp/tool-kit";
import type { Action } from "./ai-schema";
import { stored } from "./ai-schema";
import { describe } from "./ai-summary";
import { execute } from "./ai-execute";

type Card = {
  readonly kind: Action["kind"];
  readonly summary: string;
  readonly destructive: boolean;
  readonly token: string;
};

export async function card(ctx: ToolContext, a: Action): Promise<Card | null> {
  const details = await describe(ctx, a);

  if (!details) return null;
  const token = crypto.randomUUID();
  await propose(
    ctx.db,
    ctx.userId,
    await sha256Hex(token),
    JSON.stringify({ action: a, ...details }),
    ctx.clock(),
  );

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
  const details = await describe(ctx, pending.action);

  if (details?.run !== pending.run || details.summary !== pending.summary) return false;

  const applied = await execute(ctx, pending.action, pending.run);

  if (!applied) return false;

  return completed(db, userId, digest, clock(), true);
}

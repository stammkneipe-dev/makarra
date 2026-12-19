import { env } from "cloudflare:workers";
import { readCoachTool } from "../src/mcp/ai-reads";
import { consent } from "../src/db/ai-coach";
import { requestLocale } from "../src/domain/locale";
import { identityGate } from "../src/identity-gate";
import { userIdOf } from "./auth-flow";
import { userToken } from "./training-flow";

export const now = Date.UTC(2026, 11, 19, 12);
export const db = env.DB;

export async function setup(subject: string) {
  const token = await userToken(subject);
  const userId = await userIdOf(subject);
  await consent(db, userId, "test", now);
  const ctx = { db, userId, clock: () => now, locale: requestLocale(), gate: identityGate(env) };

  const plannedOn = (date: string) => readCoachTool(ctx, { read: "list_plans", date });

  return { token, ctx, plannedOn };
}

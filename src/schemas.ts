import { z } from "zod";

export const tokenNameSchema = z.string().trim().min(1).max(80);

export const tokenCreateSchema = z.object({ name: tokenNameSchema });

export const loginTransactionRowSchema = z.object({
  provider_id: z.string(),
  nonce: z.string(),
  code_verifier: z.string(),
});

export const identityRowSchema = z.object({
  user_id: z.string(),
  email: z.string().nullable(),
});

export const sessionRowSchema = z.object({
  token_hash: z.string(),
  user_id: z.string(),
  expires_at: z.string(),
});

export const apiTokenRowSchema = z.object({
  token_hash: z.string(),
  user_id: z.string(),
  name: z.string(),
  created_at: z.string(),
  last_used_at: z.string().nullable(),
  revoked_at: z.string().nullable(),
});

export function zodIssues(
  issues: readonly {
    readonly path: readonly (string | number | symbol)[];
    readonly message: string;
  }[],
): { path: string; message: string }[] {
  return issues.map((issue) => ({ path: issue.path.join("."), message: issue.message }));
}

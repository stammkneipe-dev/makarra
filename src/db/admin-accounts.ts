import { z } from "zod";

const accountRowSchema = z.object({
  created_at: z.string(),
  email: z.string(),
  display_name: z.string().nullable(),
});

/** What the operator sees per account: no training, body or coach data. */
export type AdminAccount = Readonly<z.infer<typeof accountRowSchema>>;

const LIMIT = 500;

/** Newest first, capped: an overview for the operator, not an export. */
export async function adminAccounts(db: Readonly<D1Database>): Promise<AdminAccount[]> {
  const result = await db
    .prepare(
      "SELECT u.created_at, u.email, p.display_name FROM users u" +
        " LEFT JOIN profiles p ON p.user_id = u.id ORDER BY u.created_at DESC, u.id LIMIT ?1",
    )
    .bind(LIMIT)
    .all();

  return z.array(accountRowSchema).parse(result.results);
}

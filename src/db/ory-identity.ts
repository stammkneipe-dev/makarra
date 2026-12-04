import { z } from "zod";

const subjectRowSchema = z.object({ subject: z.string().min(1) });

/**
 * The Kratos identity id of a user: the `subject` of their auth_identities row for the Ory issuer
 * (ADR-015). Hydra puts the Kratos id into `sub`, so it is the id billing and Keto use. A user who
 * never signed in through Ory has none.
 */
export async function findOryIdentityId(
  db: Readonly<D1Database>,
  oryIssuer: string,
  userId: string,
): Promise<string | undefined> {
  const raw = await db
    .prepare(
      "SELECT subject FROM auth_identities WHERE user_id = ?1 AND issuer = ?2" +
        " ORDER BY linked_at LIMIT 1",
    )
    .bind(userId, oryIssuer)
    .first();

  return raw === null ? undefined : subjectRowSchema.parse(raw).subject;
}

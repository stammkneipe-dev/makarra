import { z } from "zod";

export const shareResourceSchema = z.enum(["training", "bodyweight"]);

/** Each area at most once; order follows the request. */
export const invitationCreateSchema = z.strictObject({
  resources: z
    .array(shareResourceSchema)
    .min(1)
    .max(2)
    .transform((resources: readonly ("training" | "bodyweight")[]) => [...new Set(resources)]),
});

/** base64url of 32 random bytes, as {@link mintShareCode} makes them. */
export const shareCodeSchema = z.string().regex(/^[A-Za-z0-9_-]{43}$/u);

/** Without `resource`, revoking or leaving ends both areas. */
export const shareResourceQuerySchema = z.object({ resource: shareResourceSchema.optional() });

export const userIdParamSchema = z.string().min(1).max(80);

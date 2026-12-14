import { z } from "zod";

export const requestIdSchema = z.uuid();

export const shareResourceSchema = z.enum(["training", "bodyweight", "plans"]);

export const requestSchema = z.strictObject({
  resources: z
    .array(shareResourceSchema)
    .min(1)
    .max(3)
    .transform((areas: readonly z.infer<typeof shareResourceSchema>[]) => [...new Set(areas)]),
});

/** Each area at most once; order follows the request. */
export const invitationCreateSchema = z.strictObject({
  resources: z
    .array(shareResourceSchema.exclude(["plans"]))
    .min(1)
    .max(2)
    .transform((resources: readonly ("training" | "bodyweight")[]) => [...new Set(resources)]),
});

/** base64url of 32 random bytes, as {@link mintShareCode} makes them. */
export const shareCodeSchema = z.string().regex(/^[A-Za-z0-9_-]{43}$/u);

export const requestFormSchema = z.object({
  resources: z.union([z.array(z.string()), z.string().transform((area) => [area])]).optional(),
  code: shareCodeSchema.optional(),
  decision: z.enum(["accept", "decline"]).optional(),
});

/** Without `resource`, revoking or leaving ends both areas. */
export const shareResourceQuerySchema = z.object({ resource: shareResourceSchema.optional() });

export const userIdParamSchema = z.string().min(1).max(80);

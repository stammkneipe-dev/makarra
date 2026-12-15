import { z } from "zod";
import { PHOTO_CONTENT_TYPES, PHOTO_POSES } from "./photo-types";
import { dateSchema } from "./schemas";
import { notesSchema } from "./set-schemas";

export const photoPoseSchema = z.enum(PHOTO_POSES);

export const photoContentTypeSchema = z.enum(PHOTO_CONTENT_TYPES);

/** The text fields of the upload form. The file is checked in the route, where it is a File. */
export const photoUploadFieldsSchema = z.strictObject({
  taken_on: dateSchema,
  pose: photoPoseSchema,
  notes: notesSchema.optional(),
});

export const progressPhotoRowSchema = z.object({
  id: z.string(),
  taken_on: z.string(),
  pose: photoPoseSchema,
  content_type: photoContentTypeSchema,
  bytes: z.number(),
  object_key: z.string(),
  notes: z.string().nullable(),
  created_at: z.string(),
});

/** The row without its private object key. */
export const progressPhotoSchema = progressPhotoRowSchema.omit({ object_key: true });

export const photoListQuerySchema = z.object({
  limit: z.coerce.number().int().min(1).max(100).default(20),
  pose: photoPoseSchema.optional(),
});

export const photoCompareQuerySchema = z.object({
  pose: photoPoseSchema,
  from: dateSchema.optional(),
  to: dateSchema.optional(),
});

// Progress photo shapes (#287). The bytes stay in R2; these are the owner-scoped metadata rows.

import type { DateString } from "./types";

/** The three standard progress angles. Additive: an old app skips a pose it does not know. */
export const PHOTO_POSES = ["front", "side", "back"] as const;

export type PhotoPose = (typeof PHOTO_POSES)[number];

export const PHOTO_CONTENT_TYPES = ["image/jpeg", "image/png", "image/webp"] as const;

export type PhotoContentType = (typeof PHOTO_CONTENT_TYPES)[number];

/** What the API returns: no object key, no URL, no EXIF. */
export type ProgressPhoto = {
  id: string;
  taken_on: DateString;
  pose: PhotoPose;
  content_type: PhotoContentType;
  bytes: number;
  notes: string | null;
  created_at: string;
};

/** The stored row; object_key never leaves the worker. */
export type ProgressPhotoRow = ProgressPhoto & {
  object_key: string;
};

export type PhotoCompare = {
  pose: PhotoPose;
  before: ProgressPhoto | null;
  after: ProgressPhoto | null;
};

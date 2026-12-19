import { insertPhoto } from "../db/photos";
import { matchesSignature, PHOTO_SIGNATURE_BYTES } from "../domain/photo-signature";
import { validationError } from "../http";
import { photoContentTypeSchema, photoUploadFieldsSchema } from "../photo-schemas";
import type { PhotoContentType, PhotoPose, ProgressPhoto, ProgressPhotoRow } from "../photo-types";
import { zodIssues } from "../schemas";
import type { DateString, ErrorBody } from "../types";

/** 10 MB: a phone photo is a few MB; anything bigger is refused before R2 sees it. */
export const MAX_PHOTO_BYTES = 10 * 1024 * 1024;

export type PhotoSizeProblem = "empty" | "too_large";

/** The size rule on its own, so a test can reach the limits the test runtime's body cap hides. */
export function photoSizeProblem(size: number): PhotoSizeProblem | undefined {
  if (size === 0) return "empty";

  return size > MAX_PHOTO_BYTES ? "too_large" : undefined;
}

const PREFIX = "progress-photos";

const EXTENSIONS: Record<PhotoContentType, string> = {
  "image/jpeg": "jpg",
  "image/png": "png",
  "image/webp": "webp",
};

/** The private object key: user prefix plus photo id, never a client filename. */
export function photoKey(userId: string, id: string, contentType: PhotoContentType): string {
  return PREFIX + "/" + userId + "/" + id + "." + EXTENSIONS[contentType];
}

/** The bindings the photo routes read; narrower than Env so a missing bucket stays checkable. */
export type PhotoEnv = Readonly<Pick<Env, "PROGRESS_PHOTOS" | "DB">>;

/**
 * The private bucket. A deploy that predates the PROGRESS_PHOTOS binding has no bucket here;
 * callers answer 503 instead of crashing.
 */
// oxlint-disable-next-line typescript/prefer-readonly-parameter-types -- R2Bucket is a runtime binding type; no readonly mapping of it is the binding again.
export function photoBucket(env: PhotoEnv): R2Bucket | undefined {
  return env.PROGRESS_PHOTOS;
}

/** One listing page, then the next; a recursion instead of an await in a loop. */
async function deleteBatch(
  bucket: Readonly<R2Bucket>,
  prefix: string,
  cursor?: string,
): Promise<void> {
  const listed =
    cursor === undefined
      ? await bucket.list({ prefix, limit: 1000 })
      : await bucket.list({ prefix, limit: 1000, cursor });

  const keys: string[] = [];

  for (const object of listed.objects) keys.push(object.key);

  if (keys.length > 0) await bucket.delete(keys);

  if (listed.truncated) await deleteBatch(bucket, prefix, listed.cursor);
}

/** Removes every stored photo of a user; the metadata rows cascade with the account. */
export async function deletePhotosOfUser(
  bucket: Readonly<R2Bucket> | undefined,
  userId: string,
): Promise<void> {
  if (bucket === undefined) return;

  await deleteBatch(bucket, PREFIX + "/" + userId + "/");
}

/** The account delete path: reads the binding and removes the user's photo bytes. */
// oxlint-disable-next-line typescript/prefer-readonly-parameter-types -- R2Bucket is a runtime binding type; no readonly mapping of it is the binding again.
export async function deleteUserPhotos(env: PhotoEnv, userId: string): Promise<void> {
  await deletePhotosOfUser(photoBucket(env), userId);
}

type UploadFields = {
  readonly takenOn: DateString;
  readonly pose: PhotoPose;
  readonly notes: string | null;
};

type UploadFile = {
  readonly file: Readonly<File>;
  readonly contentType: PhotoContentType;
};

type Upload = {
  readonly fields: UploadFields;
  readonly file: UploadFile;
};

type Parsed<T> =
  | { readonly kind: "ok"; readonly value: T }
  | { readonly kind: "refused"; readonly body: ErrorBody };

function parsedFields(form: Readonly<FormData>): Parsed<UploadFields> {
  const fields = photoUploadFieldsSchema.safeParse({
    taken_on: form.get("taken_on"),
    pose: form.get("pose"),
    notes: form.get("notes") ?? undefined,
  });

  if (!fields.success)
    return {
      kind: "refused",
      body: validationError("Invalid photo fields.", zodIssues(fields.error.issues)),
    };

  return {
    kind: "ok",
    value: {
      takenOn: fields.data.taken_on,
      pose: fields.data.pose,
      notes: fields.data.notes ?? null,
    },
  };
}

async function parsedImage(file: Readonly<File>): Promise<Parsed<UploadFile>> {
  if (photoSizeProblem(file.size) !== undefined)
    return {
      kind: "refused",
      body: validationError("The photo is empty or too large.", [
        { path: "file", message: "At most 10 MB." },
      ]),
    };

  const contentType = photoContentTypeSchema.safeParse(file.type);

  if (!contentType.success)
    return {
      kind: "refused",
      body: validationError("Unsupported photo type.", [
        { path: "file", message: "Use JPEG, PNG, or WebP." },
      ]),
    };

  const head = [...new Uint8Array(await file.slice(0, PHOTO_SIGNATURE_BYTES).arrayBuffer())];

  // The declared type is client input; the bytes must agree before anything is stored.
  if (!matchesSignature(head, contentType.data))
    return {
      kind: "refused",
      body: validationError("The file does not match its photo type.", [
        { path: "file", message: "Use JPEG, PNG, or WebP." },
      ]),
    };

  return { kind: "ok", value: { file, contentType: contentType.data } };
}

function parsedFile(form: Readonly<FormData>): Promise<Parsed<UploadFile>> {
  const file = form.get("file");

  if (file instanceof File) return parsedImage(file);

  return Promise.resolve({
    kind: "refused",
    body: validationError("A file is required.", [{ path: "file", message: "Missing." }]),
  });
}

/** The multipart body as text fields plus one validated image, or the 400 body to send. */
export async function parsedUpload(form: Readonly<FormData>): Promise<Parsed<Upload>> {
  const fields = parsedFields(form);

  if (fields.kind === "refused") return fields;

  const file = await parsedFile(form);

  if (file.kind === "refused") return file;

  return { kind: "ok", value: { fields: fields.value, file: file.value } };
}

/** Stores the bytes under the private key, then the metadata row; no row means no orphan. */
export async function storePhoto(
  db: Readonly<D1Database>,
  bucket: Readonly<R2Bucket>,
  userId: string,
  upload: Upload,
): Promise<ProgressPhoto> {
  const id = crypto.randomUUID();
  const createdAt = new Date().toISOString();

  const row: ProgressPhotoRow = {
    id,
    taken_on: upload.fields.takenOn,
    pose: upload.fields.pose,
    content_type: upload.file.contentType,
    bytes: upload.file.file.size,
    object_key: photoKey(userId, id, upload.file.contentType),
    notes: upload.fields.notes,
    created_at: createdAt,
  };

  await bucket.put(row.object_key, await upload.file.file.arrayBuffer(), {
    httpMetadata: { contentType: row.content_type },
  });

  try {
    await insertPhoto(db, row, userId);
  } catch (error) {
    // No metadata row means no way to see or delete the object later.
    await bucket.delete(row.object_key);
    throw error;
  }

  return {
    id,
    taken_on: row.taken_on,
    pose: row.pose,
    content_type: row.content_type,
    bytes: row.bytes,
    notes: row.notes,
    created_at: createdAt,
  };
}

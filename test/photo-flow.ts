import { expect } from "vitest";
import { appFetch } from "./auth-flow";
import { ProgressPhotoSchema } from "./read-flow";

const JPEG_MAGIC = [0xff, 0xd8, 0xff, 0xe0];

/** A JPEG magic number plus filler; the worker checks the signature but never decodes images. */
export function imageBytes(size = 8): Uint8Array {
  const bytes = new Uint8Array(size).fill(0xab);
  bytes.set(JPEG_MAGIC.slice(0, size));

  return bytes;
}

export function photoForm(takenOn: string, pose: string, type = "image/jpeg", size = 8): FormData {
  return photoFormOf(takenOn, pose, type, [...imageBytes(size)]);
}

export function photoFormOf(
  takenOn: string,
  pose: string,
  type: string,
  bytes: readonly number[],
): FormData {
  const form = new FormData();
  form.set("taken_on", takenOn);
  form.set("pose", pose);
  form.set("file", new File([new Uint8Array(bytes)], "progress.jpg", { type }));

  return form;
}

export function uploadPhotoRaw(token: string, form: Readonly<FormData>): Promise<Response> {
  const headers = new Headers({ Authorization: "Bearer " + token });

  return appFetch("/api/progress-photos", { method: "POST", headers, body: form });
}

/** Uploads a valid photo and returns its metadata. */
export async function uploadPhoto(
  token: string,
  takenOn: string,
  pose: string,
): Promise<ReturnType<typeof ProgressPhotoSchema.parse>> {
  const response = await uploadPhotoRaw(token, photoForm(takenOn, pose));
  expect(response.status).toBe(201);

  return ProgressPhotoSchema.parse(await response.json());
}

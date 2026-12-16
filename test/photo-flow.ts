import { expect } from "vitest";
import { appFetch } from "./auth-flow";
import { ProgressPhotoSchema } from "./read-flow";

/** A tiny JPEG-ish body; the worker never decodes images, it only stores and streams bytes. */
export function imageBytes(size = 8): Uint8Array {
  return new Uint8Array(size).fill(0xab);
}

export function photoForm(takenOn: string, pose: string, type = "image/jpeg", size = 8): FormData {
  const form = new FormData();
  form.set("taken_on", takenOn);
  form.set("pose", pose);
  form.set("file", new File([imageBytes(size)], "progress.jpg", { type }));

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

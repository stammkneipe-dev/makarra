import { env } from "cloudflare:workers";
import { describe, expect, it } from "vitest";
import { appFetch } from "./auth-flow";
import { imageBytes, photoForm, uploadPhoto, uploadPhotoRaw } from "./photo-flow";
import {
  ExportSchema,
  PhotoCompareSchema,
  ProgressPhotoListSchema,
  ProgressPhotoSchema,
} from "./read-flow";
import { DeletedSchema, failure, send, userToken } from "./training-flow";
import { MAX_PHOTO_BYTES, photoSizeProblem } from "../src/services/photos";

const NOT_FOUND = { status: 404, code: "not_found" };

/** The owner id, so bucket assertions stay on this user's prefix in the shared test bucket. */
async function userIdOf(token: string): Promise<string> {
  const response = await send(token, "GET", "/api/export");

  return ExportSchema.parse(await response.json()).user.id;
}

async function storedKeys(userId: string): Promise<string[]> {
  const listed = await env.PROGRESS_PHOTOS.list({ prefix: "progress-photos/" + userId + "/" });
  const keys: string[] = [];

  for (const object of listed.objects) keys.push(object.key);

  return keys;
}

describe("progress photos api", () => {
  it("uploads to the private bucket, lists metadata, and streams the file back", async () => {
    const token = await userToken("p-crud");
    const userId = await userIdOf(token);
    const uploaded = await uploadPhoto(token, "2026-11-01", "front");

    // No object key, URL, or EXIF field in any JSON answer.
    expect(Object.keys(uploaded).toSorted()).toEqual([
      "bytes",
      "content_type",
      "created_at",
      "id",
      "notes",
      "pose",
      "taken_on",
    ]);
    expect(JSON.stringify(uploaded)).not.toContain("progress-photos/");

    const list = await send(token, "GET", "/api/progress-photos");
    expect(ProgressPhotoListSchema.parse(await list.json()).entries).toEqual([uploaded]);

    const read = await send(token, "GET", "/api/progress-photos/" + uploaded.id);
    expect(ProgressPhotoSchema.parse(await read.json())).toEqual(uploaded);

    const file = await send(token, "GET", "/api/progress-photos/" + uploaded.id + "/file");
    expect(file.status).toBe(200);
    expect(file.headers.get("content-type")).toBe("image/jpeg");
    expect(file.headers.get("cache-control")).toBe("private, no-store");
    expect([...new Uint8Array(await file.arrayBuffer())]).toEqual([...imageBytes()]);

    const keys = await storedKeys(userId);
    expect(keys).toHaveLength(1);
    expect(keys[0]).not.toContain("front");
  });

  it("deletes the metadata row and the stored bytes", async () => {
    const token = await userToken("p-delete");
    const userId = await userIdOf(token);
    const uploaded = await uploadPhoto(token, "2026-11-01", "back");

    const deleted = await send(token, "DELETE", "/api/progress-photos/" + uploaded.id);
    expect(deleted.status).toBe(200);
    expect(DeletedSchema.parse(await deleted.json()).id).toBe(uploaded.id);
    expect(await storedKeys(userId)).toEqual([]);
    expect(await failure(token, "GET", "/api/progress-photos/" + uploaded.id)).toEqual(NOT_FOUND);
  });
});

describe("progress photo privacy", () => {
  it("is owner-scoped: user B neither reads nor deletes user A's photo", async () => {
    const tokenA = await userToken("p-iso-a");
    const tokenB = await userToken("p-iso-b");
    const photo = await uploadPhoto(tokenA, "2026-11-02", "side");

    expect(await storedKeys(await userIdOf(tokenB))).toEqual([]);

    expect(await failure(tokenB, "GET", "/api/progress-photos/" + photo.id)).toEqual(NOT_FOUND);
    expect(await failure(tokenB, "GET", "/api/progress-photos/" + photo.id + "/file")).toEqual(
      NOT_FOUND,
    );
    expect(await failure(tokenB, "DELETE", "/api/progress-photos/" + photo.id)).toEqual(NOT_FOUND);

    const listB = await send(tokenB, "GET", "/api/progress-photos");
    expect(ProgressPhotoListSchema.parse(await listB.json()).entries).toEqual([]);
  });

  it("compares the oldest and newest photo of one pose inside an optional range", async () => {
    const token = await userToken("p-compare");
    const first = await uploadPhoto(token, "2026-11-01", "front");
    await uploadPhoto(token, "2026-11-15", "side");
    const last = await uploadPhoto(token, "2026-12-01", "front");

    const all = await send(token, "GET", "/api/progress-photos/compare?pose=front");
    expect(PhotoCompareSchema.parse(await all.json())).toEqual({
      pose: "front",
      before: first,
      after: last,
    });

    const narrow = await send(
      token,
      "GET",
      "/api/progress-photos/compare?pose=front&from=2026-11-20",
    );

    expect(PhotoCompareSchema.parse(await narrow.json())).toMatchObject({
      before: { id: last.id },
      after: null,
    });
  });
});

describe("progress photo validation", () => {
  it("rejects a missing file, a non-image type, a bad pose or date, and more than 10 MB", async () => {
    const token = await userToken("p-invalid");
    const userId = await userIdOf(token);
    const noFile = new FormData();
    noFile.set("taken_on", "2026-11-03");
    noFile.set("pose", "front");
    expect((await uploadPhotoRaw(token, noFile)).status).toBe(400);

    expect(
      (await uploadPhotoRaw(token, photoForm("2026-11-03", "front", "text/plain"))).status,
    ).toBe(400);
    expect((await uploadPhotoRaw(token, photoForm("2026-11-03", "tail"))).status).toBe(400);
    expect((await uploadPhotoRaw(token, photoForm("2026-13-03", "front"))).status).toBe(400);

    // The test runtime caps request bodies below 10 MB, so an oversize body can be refused by
    // the platform (413) before the worker's own check (400). Either way nothing is stored.
    const oversize = await uploadPhotoRaw(
      token,
      photoForm("2026-11-03", "front", "image/jpeg", MAX_PHOTO_BYTES + 1),
    );

    expect([400, 413]).toContain(oversize.status);
    expect(await storedKeys(userId)).toEqual([]);
  });

  it("applies the size rule at exactly 10 MB", () => {
    expect(photoSizeProblem(0)).toBe("empty");
    expect(photoSizeProblem(1)).toBeUndefined();
    expect(photoSizeProblem(MAX_PHOTO_BYTES)).toBeUndefined();
    expect(photoSizeProblem(MAX_PHOTO_BYTES + 1)).toBe("too_large");
  });

  it("needs a bearer token", async () => {
    expect((await appFetch("/api/progress-photos")).status).toBe(401);
  });
});

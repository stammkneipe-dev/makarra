import { Hono } from "hono";
import { deletePhotoRow, findPhoto, findPhotoRow, listPhotos, photosBetween } from "../db/photos";
import { errorBody, validationError } from "../http";
import { photoCompareQuerySchema, photoListQuerySchema } from "../photo-schemas";
import type { PhotoCompare } from "../photo-types";
import { zodIssues } from "../schemas";
import { parsedUpload, photoBucket, storePhoto } from "../services/photos";
import type { ErrorBody } from "../types";
import type { TrainingEnv } from "./training-support";
import { notFound } from "./training-support";

const PRIVATE = "private, no-store";

/** 503 until wrangler.jsonc's PROGRESS_PHOTOS binding is deployed; nothing is stored without it. */
function storageMissing(): ErrorBody {
  return errorBody("internal", "Progress photo storage is not configured yet.");
}

export function photoRoutes(): Hono<TrainingEnv> {
  const app = new Hono<TrainingEnv>();

  // Literal paths before :id; /compare would otherwise be read as a photo id.
  app.route("/", photoCompareRoutes());
  app.route("/", photoUploadRoutes());
  app.route("/", photoListRoutes());
  app.route("/", photoFileRoutes());
  app.route("/", photoItemRoutes());
  app.route("/", photoDeleteRoutes());

  return app;
}

function photoCompareRoutes(): Hono<TrainingEnv> {
  const app = new Hono<TrainingEnv>();

  // oxlint-disable-next-line typescript/prefer-readonly-parameter-types -- Hono owns the handler contract; its Context is a mutable router type that no readonly mapping can express.
  app.get("/api/progress-photos/compare", async (c) => {
    const query = photoCompareQuerySchema.safeParse(c.req.query());

    if (!query.success)
      return c.json(validationError("Invalid query.", zodIssues(query.error.issues)), 400);

    const photos = await photosBetween(
      c.env.DB,
      c.get("userId"),
      query.data.pose,
      query.data.from,
      query.data.to,
    );

    const compare: PhotoCompare = {
      pose: query.data.pose,
      before: photos.at(0) ?? null,
      after: photos.length > 1 ? (photos.at(-1) ?? null) : null,
    };

    return c.json(compare);
  });

  return app;
}

function photoUploadRoutes(): Hono<TrainingEnv> {
  const app = new Hono<TrainingEnv>();

  // oxlint-disable-next-line typescript/prefer-readonly-parameter-types -- Hono owns the handler contract; its Context is a mutable router type that no readonly mapping can express.
  app.post("/api/progress-photos", async (c) => {
    const bucket = photoBucket(c.env);

    if (bucket === undefined) return c.json(storageMissing(), 503);

    const form = await c.req.formData().catch(() => null);

    if (form === null) return c.json(validationError("Expected a multipart form.", []), 400);

    const upload = await parsedUpload(form);

    if (upload.kind === "refused") return c.json(upload.body, 400);

    return c.json(await storePhoto(c.env.DB, bucket, c.get("userId"), upload.value), 201);
  });

  return app;
}

function photoListRoutes(): Hono<TrainingEnv> {
  const app = new Hono<TrainingEnv>();

  // oxlint-disable-next-line typescript/prefer-readonly-parameter-types -- Hono owns the handler contract; its Context is a mutable router type that no readonly mapping can express.
  app.get("/api/progress-photos", async (c) => {
    const query = photoListQuerySchema.safeParse(c.req.query());

    if (!query.success)
      return c.json(validationError("Invalid query.", zodIssues(query.error.issues)), 400);

    const entries = await listPhotos(c.env.DB, c.get("userId"), query.data.limit, query.data.pose);

    return c.json({ entries });
  });

  return app;
}

function photoFileRoutes(): Hono<TrainingEnv> {
  const app = new Hono<TrainingEnv>();

  // oxlint-disable-next-line typescript/prefer-readonly-parameter-types -- Hono owns the handler contract; its Context is a mutable router type that no readonly mapping can express.
  app.get("/api/progress-photos/:id/file", async (c) => {
    const bucket = photoBucket(c.env);

    if (bucket === undefined) return c.json(storageMissing(), 503);

    const row = await findPhotoRow(c.env.DB, c.req.param("id"), c.get("userId"));

    if (row === undefined) return c.json(notFound("photo"), 404);

    const object = await bucket.get(row.object_key);

    if (object === null) return c.json(notFound("photo"), 404);

    return new Response(object.body, {
      headers: {
        "content-type": row.content_type,
        "cache-control": PRIVATE,
        "content-disposition": "inline",
        "x-content-type-options": "nosniff",
        etag: object.httpEtag,
      },
    });
  });

  return app;
}

function photoItemRoutes(): Hono<TrainingEnv> {
  const app = new Hono<TrainingEnv>();

  // oxlint-disable-next-line typescript/prefer-readonly-parameter-types -- Hono owns the handler contract; its Context is a mutable router type that no readonly mapping can express.
  app.get("/api/progress-photos/:id", async (c) => {
    const photo = await findPhoto(c.env.DB, c.req.param("id"), c.get("userId"));

    return photo === undefined ? c.json(notFound("photo"), 404) : c.json(photo);
  });

  return app;
}

function photoDeleteRoutes(): Hono<TrainingEnv> {
  const app = new Hono<TrainingEnv>();

  // oxlint-disable-next-line typescript/prefer-readonly-parameter-types -- Hono owns the handler contract; its Context is a mutable router type that no readonly mapping can express.
  app.delete("/api/progress-photos/:id", async (c) => {
    const bucket = photoBucket(c.env);

    if (bucket === undefined) return c.json(storageMissing(), 503);

    const userId = c.get("userId");
    const id = c.req.param("id");
    const row = await findPhotoRow(c.env.DB, id, userId);

    if (row === undefined) return c.json(notFound("photo"), 404);

    // The bytes go first: a row without its object would hide an orphan in the bucket.
    await bucket.delete(row.object_key);
    await deletePhotoRow(c.env.DB, id, userId);

    return c.json({ deleted: true, id });
  });

  return app;
}

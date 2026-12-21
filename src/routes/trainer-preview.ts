import { previewRequest } from "../share-requests";
import { previewTemplate } from "../services/trainer-templates";
import { consentPage } from "../dashboard/trainer";
import { previewPage } from "../dashboard/trainer-templates";

export async function trainerPreview(
  db: Readonly<D1Database>,
  code: string,
  userId: string | undefined,
) {
  const request = await previewRequest(db, code, userId ?? "");

  if (request) return userId === undefined ? "login" : consentPage(request, code);

  const result = await previewTemplate(db, code, userId ?? "");

  if (!result) return null;

  return userId === undefined ? "login" : previewPage(result.offer, result.catalog, code);
}

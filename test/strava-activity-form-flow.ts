import type {
  StravaActivityField,
  StravaActivityForm,
  StravaActivityRequest,
  StravaVisibility,
} from "../src/domain/strava-activity-form";
import {
  encodeStravaActivityForm,
  prepareStravaActivityRequest,
} from "../src/domain/strava-activity-form";
import type {
  StravaPreview,
  StravaPreviewInput,
  StravaSummary,
} from "../src/domain/strava-preview";
import { preview, ready, strengthSession } from "./strava-preview-flow";

/** A ready preview of the given session, or a thrown error when it is not ready. */
export function readyPreview(
  source: StravaPreviewInput["source"],
  extras: Parameters<typeof preview>[1] = {},
): Extract<StravaPreview, { status: "ready" }> {
  return ready(preview(source, extras));
}

type RequestExtras = {
  readonly confirmed: boolean;
  readonly visibility: StravaVisibility;
};

const DEFAULT_REQUEST: RequestExtras = { confirmed: true, visibility: "account_default" };

/** Prepares a request with the manual confirmation and the account default unless overridden. */
export function request(
  previewResult: StravaPreview,
  extras: Readonly<Partial<RequestExtras>> = {},
): StravaActivityRequest {
  return prepareStravaActivityRequest({ preview: previewResult, ...DEFAULT_REQUEST, ...extras });
}

/** The form of a ready request; a refusal throws instead of returning an empty form. */
export function formOf(result: StravaActivityRequest): StravaActivityForm {
  if (result.status === "ready") return result.form;

  throw new Error("expected a ready request, got " + JSON.stringify(result.issues));
}

export function fieldsOf(form: StravaActivityForm): StravaActivityField[] {
  return form.map(([field]) => field);
}

export function valueOf(form: StravaActivityForm, field: StravaActivityField): string | undefined {
  const entry = form.find(([name]) => name === field);

  return entry === undefined ? undefined : entry[1];
}

export function bodyOf(form: StravaActivityForm): string {
  return encodeStravaActivityForm(form);
}

/** A ready preview whose summary carries a contradiction the preview types cannot express. */
export function corruptedPreview(overrides: Readonly<Partial<StravaSummary>>): StravaPreview {
  const result = readyPreview(strengthSession(), { elapsed_s: 2520 });

  return { ...result, summary: { ...result.summary, ...overrides } };
}

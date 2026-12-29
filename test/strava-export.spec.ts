import { beforeEach, describe, expect, it } from "vitest";
import { z } from "zod";
import { createBike, createStrength, send, userToken } from "./training-flow";
import { CONFIRMED, connectStrava, resetStrava, setStravaMode, stravaState } from "./strava-flow";

const ExportSchema = z.object({
  export: z.object({
    id: z.string(),
    session_id: z.string(),
    sport_type: z.string(),
    visibility: z.enum(["account_default", "followers_only", "only_me"]),
    status: z.enum(["pending", "sent", "unknown", "failed"]),
    strava_activity_id: z.string().nullable(),
  }),
});

const ErrorSchema = z.object({
  error: z.object({ code: z.string(), details: z.object({ reason: z.string() }).optional() }),
});

const PreviewSchema = z.object({
  preview: z.object({
    status: z.string(),
    summary: z.object({ sport: z.string(), title: z.string(), elapsed_s: z.number() }).optional(),
    issues: z.array(z.object({ problem: z.string() })).default([]),
  }),
});

type Start = Readonly<{ local: string; utc_offset_s: number }>;

type ExportOverrides = Readonly<{
  start?: Start;
  elapsed_s?: number | null;
  visibility?: string;
}>;

type PreviewOverrides = Readonly<{ start?: Start; elapsed_s?: number | null }>;

// oxlint-disable-next-line typescript/prefer-readonly-parameter-types -- the runtime Response is mutable and no readonly form exists.
async function body(response: Response): Promise<z.infer<typeof ExportSchema>> {
  return ExportSchema.parse(await response.json());
}

// oxlint-disable-next-line typescript/prefer-readonly-parameter-types -- the runtime Response is mutable and no readonly form exists.
async function refusal(response: Response): Promise<{ status: number; reason: string }> {
  const parsed = ErrorSchema.parse(await response.json());

  return { status: response.status, reason: parsed.error.details?.reason ?? parsed.error.code };
}

function exportBody(sessionId: string, overrides: ExportOverrides = {}): string {
  return JSON.stringify({
    session_id: sessionId,
    ...CONFIRMED,
    visibility: "only_me",
    ...overrides,
  });
}

/** The preview endpoint takes no visibility; its body is the confirmed values only. */
function previewBody(sessionId: string, overrides: PreviewOverrides = {}): string {
  return JSON.stringify({ session_id: sessionId, ...CONFIRMED, ...overrides });
}

/** The form Strava received for the nth activity, in send order. */
async function activityForm(index = 0): Promise<URLSearchParams> {
  const activities = (await stravaState()).activities;
  const text = activities[index] ?? "";

  return new URLSearchParams(text);
}

function exportResponse(
  token: string,
  sessionId: string,
  overrides: ExportOverrides = {},
): Promise<Response> {
  return send(token, "POST", "/api/strava/exports", exportBody(sessionId, overrides));
}

function previewResponse(
  token: string,
  sessionId: string,
  overrides: PreviewOverrides = {},
): Promise<Response> {
  return send(token, "POST", "/api/strava/preview", previewBody(sessionId, overrides));
}

beforeEach(async () => {
  await resetStrava();
});

describe("strava preview", () => {
  it("previews a strength session", async () => {
    const { token } = await connectStrava("strava-preview");
    const session = await createStrength(token, "2026-12-21");
    const response = await previewResponse(token, session.id);

    expect(response.status).toBe(200);
    expect(PreviewSchema.parse(await response.json()).preview).toMatchObject({
      status: "ready",
      summary: { sport: "WeightTraining", title: "Krafttraining", elapsed_s: 2520 },
    });
  });

  it("refuses a start on another day", async () => {
    const { token } = await connectStrava("strava-preview-day");
    const session = await createStrength(token, "2026-12-21");

    const response = await previewResponse(token, session.id, {
      start: { local: "2026-12-20T18:30", utc_offset_s: 3600 },
    });

    const preview = PreviewSchema.parse(await response.json()).preview;

    expect(preview.status).toBe("invalid");
    expect(preview.issues.map((issue) => issue.problem)).toContain("not_performed_on");
  });
});

describe("strava preview of other sports and owners", () => {
  it("proposes the recorded duration for a ride", async () => {
    const { token } = await connectStrava("strava-preview-bike");
    const ride = await createBike(token, "2026-12-21");

    const response = await send(
      token,
      "POST",
      "/api/strava/preview",
      JSON.stringify({
        session_id: ride.id,
        start: { local: "2026-12-21T18:30", utc_offset_s: 3600 },
        elapsed_s: null,
      }),
    );

    expect(PreviewSchema.parse(await response.json()).preview).toMatchObject({
      status: "ready",
      summary: { sport: "Ride", elapsed_s: 2700 },
    });
  });

  it("reads another user's session as not found", async () => {
    const owner = await connectStrava("strava-preview-owner");
    const other = await connectStrava("strava-preview-other");
    const session = await createStrength(owner.token, "2026-12-21");

    expect((await previewResponse(other.token, session.id)).status).toBe(404);
  });
});

describe("strava export send", () => {
  it("sends the prepared form once", async () => {
    const { token } = await connectStrava("strava-export");
    const session = await createStrength(token, "2026-12-21");
    const first = await exportResponse(token, session.id);

    expect(first.status).toBe(201);

    const sent = await body(first);

    expect(sent.export).toMatchObject({
      session_id: session.id,
      status: "sent",
      visibility: "only_me",
    });
    expect(sent.export.strava_activity_id).not.toBeNull();
    expect((await stravaState()).activityCalls).toBe(1);
  });

  it("sends only the allowlisted fields", async () => {
    const { token } = await connectStrava("strava-export-fields");
    const session = await createStrength(token, "2026-12-21");

    await exportResponse(token, session.id);

    const form = await activityForm();

    expect(form.get("sport_type")).toBe("WeightTraining");
    expect(form.get("start_date_local")).toBe("2026-12-21T18:30:00Z");
    expect(form.get("elapsed_time")).toBe("2520");
    expect(form.get("visibility")).toBe("only_me");
    expect(form.get("name")).toBe("Krafttraining");
    expect(form.get("description")).toBe("Barbell Squat\n60 kg × 8\n70 kg × 6\n\nMuscles: Quads");
    expect([...form.keys()].toSorted()).toEqual([
      "description",
      "elapsed_time",
      "name",
      "sport_type",
      "start_date_local",
      "visibility",
    ]);
  });
});

describe("strava export guard", () => {
  it("replays the record without a second POST", async () => {
    const { token } = await connectStrava("strava-export-replay");
    const session = await createStrength(token, "2026-12-21");
    const first = await body(await exportResponse(token, session.id));
    const replay = await exportResponse(token, session.id);

    expect(replay.status).toBe(200);
    expect(replay.headers.get("X-Idempotent-Replay")).toBe("true");
    expect((await body(replay)).export.id).toBe(first.export.id);
    expect((await stravaState()).activityCalls).toBe(1);
  });

  it("omits visibility for the account default", async () => {
    const { token } = await connectStrava("strava-export-default");
    const session = await createStrength(token, "2026-12-21");

    expect(
      (await exportResponse(token, session.id, { visibility: "account_default" })).status,
    ).toBe(201);
    expect((await activityForm()).has("visibility")).toBe(false);
  });

  it("rejects an unknown visibility instead of loosening it", async () => {
    const { token } = await connectStrava("strava-export-visibility");
    const session = await createStrength(token, "2026-12-21");
    const response = await exportResponse(token, session.id, { visibility: "public" });

    expect(response.status).toBe(400);
    expect((await stravaState()).activityCalls).toBe(0);
  });
});

describe("strava export outcomes", () => {
  it("records an unclear result and never sends again", async () => {
    const { token } = await connectStrava("strava-export-unknown");
    const session = await createStrength(token, "2026-12-21");

    await setStravaMode("server_error");

    expect(await refusal(await exportResponse(token, session.id))).toEqual({
      status: 502,
      reason: "strava_result_unknown",
    });

    const stored = await send(token, "GET", "/api/strava/exports/" + session.id);

    expect((await body(stored)).export.status).toBe("unknown");
    expect(await refusal(await exportResponse(token, session.id))).toEqual({
      status: 409,
      reason: "strava_export_unknown",
    });
    expect((await stravaState()).activityCalls).toBe(1);
  });

  it("records a refusal and never sends again", async () => {
    const { token } = await connectStrava("strava-export-refused");
    const session = await createStrength(token, "2026-12-21");

    await setStravaMode("refuse");

    expect(await refusal(await exportResponse(token, session.id))).toEqual({
      status: 502,
      reason: "strava_refused",
    });
    expect(await refusal(await exportResponse(token, session.id))).toEqual({
      status: 409,
      reason: "strava_export_failed",
    });
    expect((await stravaState()).activityCalls).toBe(1);
  });

  it("requires a connection", async () => {
    const token = await userToken("strava-no-connection");
    const session = await createStrength(token, "2026-12-21");

    expect(await refusal(await exportResponse(token, session.id))).toEqual({
      status: 409,
      reason: "strava_not_connected",
    });
  });
});

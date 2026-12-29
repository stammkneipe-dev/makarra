import { beforeEach, describe, expect, it } from "vitest";
import {
  configureHub,
  ExportSchema,
  HUB_SECRET,
  hubApi,
  hubExport,
  hubPreview,
  hubRequestBody,
  hubRequest,
  hubRequestsOf,
  hubUser,
  PreviewSchema,
  refusal,
  resetHub,
} from "./strava-hub-flow";
import { createStrength, seedGlobalExercise } from "./training-flow";

beforeEach(async () => {
  await resetHub();
  await seedGlobalExercise();
});

describe("shared strava hub export preview", () => {
  it("previews locally without calling the hub", async () => {
    const user = await hubUser("hub-export-preview");
    const session = await createStrength(user.token, "2026-12-21");
    const response = await hubPreview({}, user.token, session.id);

    expect(response.status).toBe(200);
    expect(PreviewSchema.parse(await response.json()).preview.status).toBe("ready");
    expect(await hubRequestsOf("/v1/activity")).toHaveLength(0);
  });
});

describe("shared strava hub export send", () => {
  it("sends the prepared form once with the stable session id", async () => {
    const user = await hubUser("hub-export");
    const session = await createStrength(user.token, "2026-12-21");
    const first = await hubExport({}, user.token, session.id);

    expect(first.status).toBe(201);

    const sent = ExportSchema.parse(await first.json());

    expect(sent.export).toMatchObject({
      session_id: session.id,
      status: "sent",
      strava_activity_id: "7001",
    });

    const request = await hubRequest("/v1/activity");

    expect(request.authorization).toBe("Bearer " + HUB_SECRET);
    expect(await hubRequestBody("/v1/activity")).toEqual({
      subject: user.orySubject,
      exportId: session.id,
      form: {
        name: "Krafttraining",
        sport_type: "WeightTraining",
        start_date_local: "2026-12-21T18:30:00Z",
        elapsed_time: "2520",
        description: "Barbell Squat\n60 kg × 8\n70 kg × 6\n\nMuscles: Quads",
        visibility: "only_me",
      },
    });

    const replay = await hubExport({}, user.token, session.id);

    expect(replay.status).toBe(200);
    expect(replay.headers.get("X-Idempotent-Replay")).toBe("true");
    expect(ExportSchema.parse(await replay.json()).export).toEqual(sent.export);
    expect(await hubRequestsOf("/v1/activity")).toHaveLength(1);
  });
});

describe("shared strava hub export form", () => {
  it("omits visibility for the account default", async () => {
    const user = await hubUser("hub-export-default");
    const session = await createStrength(user.token, "2026-12-21");
    const response = await hubExport({}, user.token, session.id, "account_default");

    expect(response.status).toBe(201);

    const body = await hubRequestBody("/v1/activity");

    expect(body.form).toEqual({
      name: "Krafttraining",
      sport_type: "WeightTraining",
      start_date_local: "2026-12-21T18:30:00Z",
      elapsed_time: "2520",
      description: "Barbell Squat\n60 kg × 8\n70 kg × 6\n\nMuscles: Quads",
    });
  });

  it("requires a connected hub before reserving", async () => {
    const user = await hubUser("hub-export-disconnected");
    const session = await createStrength(user.token, "2026-12-21");

    await configureHub({ connected: 0 });

    expect(await refusal(await hubExport({}, user.token, session.id))).toEqual({
      status: 409,
      reason: "strava_not_connected",
    });
    expect(await hubRequestsOf("/v1/activity")).toHaveLength(0);
  });
});

describe("shared strava hub export outcomes", () => {
  it("records a refusal and never sends again", async () => {
    const user = await hubUser("hub-refused");
    const session = await createStrength(user.token, "2026-12-21");

    await configureHub({ activityHttp: 422 });

    expect(await refusal(await hubExport({}, user.token, session.id))).toEqual({
      status: 502,
      reason: "strava_refused",
    });

    expect(await refusal(await hubExport({}, user.token, session.id))).toEqual({
      status: 409,
      reason: "strava_export_failed",
    });
    expect(await hubRequestsOf("/v1/activity")).toHaveLength(1);
  });

  it("records an unclear result and never sends again", async () => {
    const user = await hubUser("hub-unknown");
    const session = await createStrength(user.token, "2026-12-21");

    await configureHub({ activityMalformed: 1 });

    expect(await refusal(await hubExport({}, user.token, session.id))).toEqual({
      status: 502,
      reason: "strava_result_unknown",
    });

    const stored = await hubApi({}, user.token, "GET", "/api/strava/exports/" + session.id);

    expect(ExportSchema.parse(await stored.json()).export.status).toBe("unknown");
    expect(await refusal(await hubExport({}, user.token, session.id))).toEqual({
      status: 409,
      reason: "strava_export_unknown",
    });
    expect(await hubRequestsOf("/v1/activity")).toHaveLength(1);
  });
});

describe("shared strava hub export reconnect", () => {
  it("maps a hub disconnect on write to reconnect", async () => {
    const user = await hubUser("hub-write-reconnect");
    const session = await createStrength(user.token, "2026-12-21");

    await configureHub({ activityHttp: 409 });

    expect(await refusal(await hubExport({}, user.token, session.id))).toEqual({
      status: 409,
      reason: "strava_reconnect",
    });
    expect(await hubRequestsOf("/v1/activity")).toHaveLength(1);
  });
});

describe("shared strava hub export unavailable", () => {
  it("maps hub unavailable on write to unavailable", async () => {
    const user = await hubUser("hub-unavailable");
    const session = await createStrength(user.token, "2026-12-21");

    await configureHub({ activityHttp: 503 });

    expect(await refusal(await hubExport({}, user.token, session.id))).toEqual({
      status: 502,
      reason: "strava_unavailable",
    });
    expect(await hubRequestsOf("/v1/activity")).toHaveLength(1);
  });

  it("maps status 503 to unavailable before reserving", async () => {
    const user = await hubUser("hub-status-503");
    const session = await createStrength(user.token, "2026-12-21");

    await configureHub({ statusHttp: 503 });

    expect(await refusal(await hubExport({}, user.token, session.id))).toEqual({
      status: 502,
      reason: "strava_unavailable",
    });
    expect(await hubRequestsOf("/v1/activity")).toHaveLength(0);
  });
});

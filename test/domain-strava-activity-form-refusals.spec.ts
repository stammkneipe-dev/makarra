import { describe, expect, it } from "vitest";

import { plannedEntry, preview, strengthSession } from "./strava-preview-flow";
import { corruptedPreview, readyPreview, request } from "./strava-activity-form-flow";

describe("prepareStravaActivityRequest confirmation", () => {
  it("refuses an otherwise valid preview without the manual confirmation", () => {
    expect(
      request(readyPreview(strengthSession(), { elapsed_s: 2520 }), { confirmed: false }),
    ).toEqual({
      status: "refused",
      issues: [{ field: "confirmed", problem: "not_confirmed" }],
    });
  });

  it("refuses an incomplete preview together with the missing confirmation", () => {
    expect(
      request(preview(strengthSession(), { start: null, elapsed_s: null }), {
        confirmed: false,
      }),
    ).toEqual({
      status: "refused",
      issues: [
        { field: "preview", problem: "incomplete" },
        { field: "confirmed", problem: "not_confirmed" },
      ],
    });
  });

  it("refuses an invalid preview", () => {
    expect(request(preview(strengthSession(), { elapsed_s: 0 }))).toEqual({
      status: "refused",
      issues: [{ field: "preview", problem: "invalid" }],
    });
  });

  it("refuses a plan: planning is not a performed unit", () => {
    expect(request(preview(plannedEntry(), { start: null, elapsed_s: null }))).toEqual({
      status: "refused",
      issues: [{ field: "preview", problem: "invalid" }],
    });
  });
});

describe("prepareStravaActivityRequest summary", () => {
  it("refuses a nonpositive or fractional elapsed time", () => {
    expect(request(corruptedPreview({ elapsed_s: 0 }))).toEqual({
      status: "refused",
      issues: [{ field: "elapsed_time", problem: "not_positive" }],
    });
    expect(request(corruptedPreview({ elapsed_s: 1.5 }))).toMatchObject({ status: "refused" });
  });

  it("refuses a start that is not the confirmed YYYY-MM-DDTHH:MM wall clock", () => {
    expect(
      request(
        corruptedPreview({
          start: { local: "2026-12-21 18:30", utc_offset_s: 3600, utc: "2026-12-21T17:30:00.000Z" },
        }),
      ),
    ).toEqual({
      status: "refused",
      issues: [{ field: "start", problem: "invalid_local" }],
    });
  });

  it("refuses a missing offset even though the form would not use it", () => {
    expect(
      request(
        corruptedPreview({
          start: {
            local: "2026-12-21T18:30",
            utc_offset_s: Number.NaN,
            utc: "2026-12-21T17:30:00.000Z",
          },
        }),
      ),
    ).toEqual({
      status: "refused",
      issues: [{ field: "start", problem: "invalid_offset" }],
    });
  });
});

describe("prepareStravaActivityRequest summary contradictions", () => {
  it("refuses a negative or NaN distance", () => {
    expect(request(corruptedPreview({ distance_m: -1 }))).toEqual({
      status: "refused",
      issues: [{ field: "distance", problem: "invalid_distance" }],
    });
    expect(request(corruptedPreview({ distance_m: Number.NaN }))).toMatchObject({
      status: "refused",
    });
  });

  it("refuses an empty name", () => {
    expect(request(corruptedPreview({ title: "  " }))).toEqual({
      status: "refused",
      issues: [{ field: "name", problem: "empty" }],
    });
  });

  it("reports every contradiction instead of picking one", () => {
    expect(request(corruptedPreview({ elapsed_s: 0, distance_m: -1, title: "" }))).toEqual({
      status: "refused",
      issues: [
        { field: "elapsed_time", problem: "not_positive" },
        { field: "distance", problem: "invalid_distance" },
        { field: "name", problem: "empty" },
      ],
    });
  });
});

describe("prepareStravaActivityRequest visibility", () => {
  it("refuses instead of sending a weaker visibility when another field is invalid", () => {
    const result = request(corruptedPreview({ elapsed_s: 0 }), { visibility: "only_me" });

    expect(result).toEqual({
      status: "refused",
      issues: [{ field: "elapsed_time", problem: "not_positive" }],
    });
    expect(result).not.toHaveProperty("form");
    expect(JSON.stringify(result)).not.toContain("followers_only");
  });

  it("refuses an unconfirmed only_me request without falling back", () => {
    expect(
      request(readyPreview(strengthSession(), { elapsed_s: 2520 }), {
        confirmed: false,
        visibility: "only_me",
      }),
    ).toEqual({
      status: "refused",
      issues: [{ field: "confirmed", problem: "not_confirmed" }],
    });
  });
});

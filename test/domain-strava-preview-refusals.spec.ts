import { describe, expect, it } from "vitest";

import {
  bikeSession,
  plannedEntry,
  preview,
  strengthSession,
  summaryOf,
  swimSession,
} from "./strava-preview-flow";

describe("previewStravaExport start", () => {
  it("turns 18:30 at +01:00 into 17:30 UTC with offset 3600", () => {
    const summary = summaryOf(preview(strengthSession(), { elapsed_s: 2520 }));

    expect(summary.start.utc_offset_s).toBe(3600);
    expect(summary.start.utc).toBe("2026-12-21T17:30:00.000Z");
  });

  it("rejects an impossible calendar date", () => {
    expect(
      preview(strengthSession({ performed_on: "2026-02-30" }), {
        start: { local: "2026-02-30T18:30", utc_offset_s: 3600 },
        elapsed_s: 2520,
      }),
    ).toEqual({ status: "invalid", issues: [{ field: "start", problem: "invalid_datetime" }] });
  });

  it("rejects a time without an offset", () => {
    expect(
      preview(strengthSession(), {
        start: { local: "2026-12-21T18:30", utc_offset_s: null },
        elapsed_s: 2520,
      }),
    ).toEqual({ status: "invalid", issues: [{ field: "start", problem: "missing_offset" }] });
  });

  it("rejects an offset outside the real range", () => {
    expect(
      preview(strengthSession(), {
        start: { local: "2026-12-21T18:30", utc_offset_s: 15 * 3600 },
        elapsed_s: 2520,
      }),
    ).toEqual({ status: "invalid", issues: [{ field: "start", problem: "invalid_offset" }] });
  });

  it("rejects a start on another local day than performed_on", () => {
    expect(preview(strengthSession({ performed_on: "2026-12-20" }), { elapsed_s: 2520 })).toEqual({
      status: "invalid",
      issues: [{ field: "start", problem: "not_performed_on" }],
    });
  });
});

describe("previewStravaExport refusals", () => {
  it("refuses a plan: planning is not a performed unit", () => {
    expect(preview(plannedEntry(), { start: null, elapsed_s: null })).toEqual({
      status: "invalid",
      issues: [{ field: "source", problem: "planned_only" }],
    });
  });

  it("rejects nonpositive, fractional and NaN durations", () => {
    expect(preview(strengthSession(), { elapsed_s: 0 })).toMatchObject({ status: "invalid" });
    expect(preview(strengthSession(), { elapsed_s: -5 })).toMatchObject({ status: "invalid" });
    expect(preview(strengthSession(), { elapsed_s: 1.5 })).toMatchObject({ status: "invalid" });
    expect(preview(strengthSession(), { elapsed_s: Number.NaN })).toMatchObject({
      status: "invalid",
    });
  });
});

describe("previewStravaExport invalid values", () => {
  it("rejects a nonpositive recorded bike duration", () => {
    expect(preview(bikeSession({ duration_min: 0 }), { start: null })).toEqual({
      status: "invalid",
      issues: [{ field: "elapsed_s", problem: "not_positive" }],
    });
  });

  it("rejects a negative distance", () => {
    expect(preview(bikeSession({ distance_km: -1 }))).toEqual({
      status: "invalid",
      issues: [{ field: "distance", problem: "invalid_distance" }],
    });
  });

  it("rejects a fractional swim distance", () => {
    expect(preview(swimSession({ distance_m: 1500.5 }))).toEqual({
      status: "invalid",
      issues: [{ field: "distance", problem: "invalid_distance" }],
    });
  });

  it("reports every contradiction instead of picking one", () => {
    expect(
      preview(strengthSession({ performed_on: "2026-12-20" }), {
        start: { local: "2026-13-01T18:30", utc_offset_s: 3600 },
        elapsed_s: 0,
      }),
    ).toEqual({
      status: "invalid",
      issues: [
        { field: "start", problem: "invalid_datetime" },
        { field: "elapsed_s", problem: "not_positive" },
      ],
    });
  });
});

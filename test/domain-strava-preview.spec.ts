import { describe, expect, it } from "vitest";

import {
  bikeSession,
  preview,
  strengthSession,
  summaryOf,
  swimSession,
} from "./strava-preview-flow";

describe("previewStravaExport summary", () => {
  it("converts a 92 minute, 45.2 km bike session to 5520 s and 45200 m", () => {
    expect(summaryOf(preview(bikeSession()))).toEqual({
      sport: "Ride",
      title: "Rad",
      start: {
        local: "2026-12-21T18:30",
        utc_offset_s: 3600,
        utc: "2026-12-21T17:30:00.000Z",
      },
      elapsed_s: 5520,
      distance_m: 45200,
    });
  });

  it("converts a 38 minute, 1500 m swim to 2280 s and 1500 m", () => {
    expect(summaryOf(preview(swimSession()))).toMatchObject({
      sport: "Swim",
      elapsed_s: 2280,
      distance_m: 1500,
    });
  });

  it("leaves the distance out when the session has none", () => {
    expect(summaryOf(preview(bikeSession({ distance_km: null }))).distance_m).toBeNull();
    expect(summaryOf(preview(swimSession({ distance_m: null }))).distance_m).toBeNull();
  });

  it("takes a confirmed elapsed time over the recorded duration", () => {
    expect(summaryOf(preview(bikeSession(), { elapsed_s: 5600 })).elapsed_s).toBe(5600);
  });
});

describe("previewStravaExport strength time", () => {
  it("stays incomplete without start or duration", () => {
    expect(preview(strengthSession(), { start: null })).toEqual({
      status: "incomplete",
      missing: ["start", "elapsed_s"],
    });
  });

  it("needs the duration when the start is confirmed", () => {
    expect(preview(strengthSession())).toEqual({ status: "incomplete", missing: ["elapsed_s"] });
  });

  it("needs the start when the duration is confirmed", () => {
    expect(preview(strengthSession(), { start: null, elapsed_s: 2520 })).toEqual({
      status: "incomplete",
      missing: ["start"],
    });
  });

  it("accepts a confirmed 42 minute strength duration", () => {
    expect(summaryOf(preview(strengthSession(), { elapsed_s: 42 * 60 }))).toMatchObject({
      sport: "WeightTraining",
      title: "Krafttraining",
      elapsed_s: 2520,
    });
  });
});

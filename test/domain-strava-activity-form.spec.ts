import { describe, expect, it } from "vitest";

import type { StrengthSession } from "../src/types";
import { encodeStravaActivityForm } from "../src/domain/strava-activity-form";
import {
  bikeSession,
  exercise,
  markersIn,
  setEntry,
  strengthSession,
  swimSession,
} from "./strava-preview-flow";
import {
  bodyOf,
  fieldsOf,
  formOf,
  readyPreview,
  request,
  valueOf,
} from "./strava-activity-form-flow";

const PRIVATE_MARKERS = [
  "private-note-marker",
  "request-marker",
  "session-1",
  "entry-1",
  "set-marker",
  "warmup-marker",
  "Bench Press",
  "bench",
  "failure",
  "rpe",
  "rir",
  "level",
  "superset",
  "kcal",
  "Push",
] as const;

function fullStrengthSession(): StrengthSession {
  return {
    ...strengthSession({ client_request_id: "request-marker", notes: "private-note-marker" }),
    exercises: [
      exercise({
        warmup_sets: [setEntry({ id: "warmup-marker", warmup: true, rpe: 3 })],
        sets: [
          setEntry({
            id: "set-marker",
            set_number: 7,
            level: 12,
            set_type: "failure",
            rpe: 9,
            rir: 1,
          }),
        ],
      }),
    ],
  };
}

describe("prepareStravaActivityRequest form", () => {
  it("builds the exact strength form with the neutral name and confirmed duration", () => {
    const form = formOf(request(readyPreview(fullStrengthSession(), { elapsed_s: 2520 })));

    expect(form).toEqual([
      ["name", "Krafttraining"],
      ["sport_type", "WeightTraining"],
      ["start_date_local", "2026-12-21T18:30:00Z"],
      ["elapsed_time", "2520"],
    ]);
  });

  it("builds the swim form with meters and the bike form with converted meters", () => {
    expect(formOf(request(readyPreview(swimSession(), {})))).toEqual([
      ["name", "Schwimmen"],
      ["sport_type", "Swim"],
      ["start_date_local", "2026-12-21T18:30:00Z"],
      ["elapsed_time", "2280"],
      ["distance", "1500"],
    ]);

    expect(formOf(request(readyPreview(bikeSession(), {})))).toEqual([
      ["name", "Rad"],
      ["sport_type", "Ride"],
      ["start_date_local", "2026-12-21T18:30:00Z"],
      ["elapsed_time", "5520"],
      ["distance", "45200"],
    ]);
  });

  it("omits distance when the session has none", () => {
    const form = formOf(request(readyPreview(bikeSession({ distance_km: null }), {})));

    expect(fieldsOf(form)).toEqual(["name", "sport_type", "start_date_local", "elapsed_time"]);
  });
});

describe("prepareStravaActivityRequest start", () => {
  it("keeps the local wall clock for every offset instead of shifting it", () => {
    for (const utc_offset_s of [0, 3600, -5 * 3600, 14 * 3600, -12 * 3600]) {
      const form = formOf(
        request(
          readyPreview(strengthSession(), {
            start: { local: "2026-12-21T18:30", utc_offset_s },
            elapsed_s: 2520,
          }),
        ),
      );

      expect(valueOf(form, "start_date_local")).toBe("2026-12-21T18:30:00Z");
    }
  });

  it("labels the local clock as Z even though the same preview knows the UTC instant", () => {
    const result = readyPreview(strengthSession(), { elapsed_s: 2520 });
    const form = formOf(request(result));

    expect(result.summary.start.utc).toBe("2026-12-21T17:30:00.000Z");
    expect(valueOf(form, "start_date_local")).toBe("2026-12-21T18:30:00Z");
    expect(valueOf(form, "start_date_local")).not.toBe(result.summary.start.utc);
  });
});

describe("prepareStravaActivityRequest visibility", () => {
  it("omits visibility for the account default", () => {
    const form = formOf(request(readyPreview(strengthSession(), { elapsed_s: 2520 })));

    expect(valueOf(form, "visibility")).toBeUndefined();
  });

  it("sends followers_only when chosen", () => {
    const form = formOf(
      request(readyPreview(strengthSession(), { elapsed_s: 2520 }), {
        visibility: "followers_only",
      }),
    );

    expect(valueOf(form, "visibility")).toBe("followers_only");
  });

  it("sends only_me for the synthetic pilot", () => {
    const form = formOf(
      request(readyPreview(strengthSession(), { elapsed_s: 2520 }), { visibility: "only_me" }),
    );

    expect(valueOf(form, "visibility")).toBe("only_me");
  });
});

describe("prepareStravaActivityRequest allowlist", () => {
  it("sends only the allowlisted fields in order", () => {
    const form = formOf(request(readyPreview(bikeSession(), {}), { visibility: "only_me" }));

    expect(fieldsOf(form)).toEqual([
      "name",
      "sport_type",
      "start_date_local",
      "elapsed_time",
      "distance",
      "visibility",
    ]);
    expect([...new URLSearchParams(bodyOf(form)).keys()]).toEqual(fieldsOf(form));
  });

  it("encodes the exact outgoing body", () => {
    const form = formOf(
      request(readyPreview(strengthSession(), { elapsed_s: 2520 }), { visibility: "only_me" }),
    );

    expect(encodeStravaActivityForm(form)).toBe(
      "name=Krafttraining&sport_type=WeightTraining&start_date_local=2026-12-21T18%3A30%3A00Z&elapsed_time=2520&visibility=only_me",
    );
  });

  it("never carries a private name, id, note, set or plan", () => {
    const form = formOf(
      request(
        readyPreview(fullStrengthSession(), {
          elapsed_s: 2520,
          set_preview: { catalog: { bench: "strength" } },
        }),
        { visibility: "only_me" },
      ),
    );

    expect(markersIn(JSON.stringify(form), PRIVATE_MARKERS)).toEqual([]);
    expect(markersIn(encodeStravaActivityForm(form), PRIVATE_MARKERS)).toEqual([]);
  });
});

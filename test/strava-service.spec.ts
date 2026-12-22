import { describe, expect, it } from "vitest";
import { postStravaActivity } from "../src/services/strava";
import { recordingFetch } from "./strava-flow";

describe("strava activity post", () => {
  it("uses the injected fetch and sends the prepared form", async () => {
    const recorder = recordingFetch(() => Response.json({ id: 7, id_str: "7" }, { status: 201 }));

    const result = await postStravaActivity(
      "access",
      [
        ["name", "Krafttraining"],
        ["sport_type", "WeightTraining"],
      ],
      recorder.fetch,
    );

    expect(result).toEqual({ kind: "sent", activityId: "7" });
    expect(recorder.calls).toHaveLength(1);

    const request = recorder.calls[0];

    expect(request?.url).toBe("https://www.strava.com/api/v3/activities");
    expect(request?.method).toBe("POST");
    expect(request?.headers.get("authorization")).toBe("Bearer access");
    expect(await request?.text()).toBe("name=Krafttraining&sport_type=WeightTraining");
  });

  it("classifies every answer once", async () => {
    const server = recordingFetch(() => new Response("oops", { status: 503 }));
    const refused = recordingFetch(() => new Response("no", { status: 400 }));
    const unauthorized = recordingFetch(() => new Response("no", { status: 401 }));

    expect(await postStravaActivity("a", [], server.fetch)).toEqual({ kind: "unknown" });
    expect(await postStravaActivity("a", [], refused.fetch)).toEqual({ kind: "refused" });
    expect(await postStravaActivity("a", [], unauthorized.fetch)).toEqual({
      kind: "unauthorized",
    });
  });
});

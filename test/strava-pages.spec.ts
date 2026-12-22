import { beforeEach, describe, expect, it } from "vitest";
import { appFetch } from "./auth-flow";
import { createStrength } from "./training-flow";
import { connectStrava, resetStrava } from "./strava-flow";

const FORM_HEADERS = {
  "content-type": "application/x-www-form-urlencoded",
} as const;

function form(values: Readonly<Record<string, string>>): string {
  return new URLSearchParams(values).toString();
}

const CONFIRMED_FORM = {
  start_local: "2026-12-21T18:30",
  utc_offset_min: "60",
  elapsed_min: "42",
  visibility: "only_me",
} as const;

beforeEach(async () => {
  await resetStrava();
});

describe("strava export pages", () => {
  it("lists a session", async () => {
    const { session, token } = await connectStrava("strava-pages");
    const workout = await createStrength(token, "2026-12-21");
    const list = await appFetch("/strava/export", { headers: { Cookie: session } });

    expect(list.status).toBe(200);
    expect(await list.text()).toContain("/strava/export/" + workout.id);
  });

  it("renders the form of one session", async () => {
    const { session, token } = await connectStrava("strava-pages-detail");
    const workout = await createStrength(token, "2026-12-21");

    const detail = await appFetch("/strava/export/" + workout.id, {
      headers: { Cookie: session },
    });

    expect(detail.status).toBe(200);
    expect(await detail.text()).toContain("Vorschau");
  });
});

describe("strava export page actions", () => {
  it("previews the confirmed values", async () => {
    const { session, token } = await connectStrava("strava-pages-preview");
    const workout = await createStrength(token, "2026-12-21");

    const preview = await appFetch("/strava/export/" + workout.id, {
      method: "POST",
      headers: { Cookie: session, ...FORM_HEADERS },
      body: form({ action: "preview", ...CONFIRMED_FORM }),
    });

    expect(preview.status).toBe(200);
    expect(await preview.text()).toContain("Jetzt senden");
  });

  it("sends once and shows the fixed result", async () => {
    const { session, token } = await connectStrava("strava-pages-send");
    const workout = await createStrength(token, "2026-12-21");
    const path = "/strava/export/" + workout.id;

    const sent = await appFetch(path, {
      method: "POST",
      headers: { Cookie: session, ...FORM_HEADERS },
      body: form({ action: "send", ...CONFIRMED_FORM }),
    });

    expect(sent.status).toBe(302);

    const after = await appFetch(path, { headers: { Cookie: session } });

    expect(await after.text()).toContain("Gesendet.");
  });
});

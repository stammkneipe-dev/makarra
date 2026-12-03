import { describe, expect, it } from "vitest";
import { z } from "zod";
import { appFetch, cookieOf, loginSessionCookie } from "./auth-flow";
import { structured, toolErrorCode } from "./mcp-flow";
import { invite, sharedPair, shareUser, status } from "./share-flow";
import { createStrength } from "./training-flow";

const SessionListSchema = z.object({ sessions: z.array(z.object({ id: z.string() })) });

function acceptForm(cookie: string, code: string): Promise<Response> {
  return appFetch("/share/accept", {
    method: "POST",
    headers: { Cookie: cookie, "content-type": "application/x-www-form-urlencoded" },
    body: "code=" + encodeURIComponent(code),
  });
}

/** Signed out, the page keeps the code in ft_share and sends the visitor to /login. */
async function expectLoginFirst(code: string): Promise<void> {
  const signedOut = await appFetch("/share/accept?code=" + code);

  expect(signedOut.status).toBe(302);
  expect(signedOut.headers.get("location")).toBe("/login");
  expect(cookieOf(signedOut.headers.getSetCookie(), "ft_share")).toBe("ft_share=" + code);
}

describe("/share/accept", () => {
  it("keeps the code across the login, previews, and accepts with one button", async () => {
    const owner = await shareUser("page-owner");
    const viewer = await shareUser("page-viewer");
    const { code } = await invite(owner, ["training", "bodyweight"]);

    await expectLoginFirst(code);

    const session = await loginSessionCookie({
      subject: "page-viewer",
      email: "page-viewer@example.com",
    });

    const page = await appFetch("/share/accept?code=" + code, { headers: { Cookie: session } });
    const html = await page.text();

    expect(page.headers.get("Cache-Control")).toBe("no-store");
    expect(html).toContain("page-owner teilt Training und Gewicht mit dir");
    expect(html).toContain('<button type="submit">Annehmen</button>');

    // Opening the page accepts nothing; only the form does.
    expect(await status(viewer, `/api/users/${owner.userId}/sessions`)).toBe(404);

    const accepted = await acceptForm(session, code);

    expect(accepted.status).toBe(200);
    expect(await accepted.text()).toContain("Angenommen");
    expect(await status(viewer, `/api/users/${owner.userId}/bodyweight`)).toBe(200);
    expect((await acceptForm(session, code)).status).toBe(404);
  });

  it("shows the owner their own link and a stranger a used one as gone", async () => {
    const owner = await shareUser("page-self");
    const { code } = await invite(owner, ["training"]);

    const ownSession = await loginSessionCookie({
      subject: "page-self",
      email: "page-self@example.com",
    });

    const own = await appFetch("/share/accept?code=" + code, { headers: { Cookie: ownSession } });

    expect(await own.text()).toContain("Das ist deine eigene Einladung");
    expect((await acceptForm(ownSession, code)).status).toBe(404);
    expect((await appFetch("/share/accept?code=nope")).status).toBe(404);
  });
});

describe("mcp read tools with owner", () => {
  it("reads a shared training log and refuses areas that are not shared", async () => {
    const { owner, viewer } = await sharedPair("mcp-share", ["training"]);
    const session = await createStrength(owner.token, "2026-11-28");
    const owned = JSON.stringify({ owner: owner.userId });

    const listed = SessionListSchema.parse(await structured(viewer.token, "list_sessions", owned));

    expect(listed.sessions.map((entry) => entry.id)).toEqual([session.id]);

    const one = JSON.stringify({ id: session.id, owner: owner.userId });

    expect(await structured(viewer.token, "get_session", one)).toMatchObject({ id: session.id });
    expect(await structured(viewer.token, "get_week_stats", owned)).toHaveProperty("weeks");
    expect(await toolErrorCode(viewer.token, "get_bodyweight_trend", owned)).toBe("not_found");
    expect(
      await toolErrorCode(owner.token, "list_sessions", JSON.stringify({ owner: viewer.userId })),
    ).toBe("not_found");

    const own = SessionListSchema.parse(await structured(viewer.token, "list_sessions", "{}"));

    expect(own.sessions).toEqual([]);
  });
});

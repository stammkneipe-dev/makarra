import { describe, expect, it } from "vitest";
import { appFetch, cookieOf, loginSessionCookie } from "./auth-flow";
import { locationHeader } from "./ory-flow";

// The app's "Daten exportieren" opens /export in Safari (WebPage.export); it must not 501.
describe("/export", () => {
  it("downloads the export for a signed-in browser", async () => {
    const subject = "export-page";
    const session = await loginSessionCookie({ subject, email: subject + "@example.com" });

    const response = await appFetch("/export", { headers: { Cookie: session } });

    expect(response.status).toBe(200);
    expect(response.headers.get("Cache-Control")).toBe("no-store");
    expect(response.headers.get("Content-Disposition")).toMatch(
      /^attachment; filename="makarra-export-\d{4}-\d{2}-\d{2}\.json"$/u,
    );
    expect(await response.json()).toHaveProperty("user");
  });

  it("sends a signed-out visitor to /login and keeps the way back", async () => {
    const response = await appFetch("/export");

    expect(response.status).toBe(302);
    expect(response.headers.get("location")).toMatch(/\/login$/u);
    expect(cookieOf(response.headers.getSetCookie(), "ft_export")).toBe("ft_export=1");
  });

  it("returns to /export after the web login", async () => {
    const subject = "export-return";
    const start = await appFetch("/auth/oidc/test/start");
    const authorize = new URL(locationHeader(start));

    authorize.searchParams.set("test_subject", subject);
    authorize.searchParams.set("test_email", subject + "@example.com");
    authorize.searchParams.set("test_email_verified", "true");

    const provider = await fetch(authorize.href, { redirect: "manual" });
    const state = cookieOf(start.headers.getSetCookie(), "ft_oidc");

    const finish = await appFetch(locationHeader(provider), {
      headers: { Cookie: state + "; ft_export=1" },
    });

    expect(finish.status).toBe(302);
    expect(finish.headers.get("location")).toBe("/export");
    expect(cookieOf(finish.headers.getSetCookie(), "ft_export")).toBe("ft_export=");
  });
});

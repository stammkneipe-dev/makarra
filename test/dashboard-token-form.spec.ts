import { describe, expect, it } from "vitest";

import { appFetch, loginSessionCookie } from "./auth-flow";

describe("dashboard token form", () => {
  it("offers a token form to a signed-in user", async () => {
    const session = await loginSessionCookie({
      subject: "dash-form",
      email: "dash-form@example.com",
    });

    const page = await appFetch("/dashboard", { headers: { Cookie: session } });

    expect(page.status).toBe(200);

    const html = await page.text();

    expect(html).toContain('action="/tokens"');
    expect(html).toContain('name="name"');
    expect(html).toContain('value="Coach-Bot"');
  });
});

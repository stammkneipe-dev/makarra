import { describe, expect, it } from "vitest";

import { appFetch, createBrowserToken, rowCount } from "./auth-flow";
import {
  bearer,
  confirmSignup,
  legacyAccount,
  LEGACY_ISSUER,
  locationHeader,
  MIGRATION,
  ORY_ISSUER,
  sessionOf,
  signupOf,
  stageFetch,
  stageLogin,
  userIdOf,
} from "./ory-flow";

const ORY_IDENTITIES = "SELECT count(*) AS n FROM auth_identities WHERE issuer = ?1";

async function legacySessionToken(subject: string, email: string): Promise<string> {
  const callback = await stageLogin(MIGRATION, "access", { subject, email, emailVerified: false });

  return createBrowserToken(sessionOf(callback), "Coach alt");
}

describe("legacy takeover", () => {
  it("links a verified ory login to the one access account with that email", async () => {
    const legacyUser = await legacyAccount("legacy-henry", "Henry@Example.com");
    const oldToken = await legacySessionToken("legacy-henry", "Henry@Example.com");

    const logged = await appFetch("/api/bodyweight", {
      method: "POST",
      headers: { Authorization: "Bearer " + oldToken, "content-type": "application/json" },
      body: JSON.stringify({ measured_on: "2026-12-01", weight_kg: 82.5 }),
    });

    expect(logged.status).toBe(201);

    const callback = await stageLogin(MIGRATION, "ory", {
      subject: "ory-henry",
      email: "henry@example.com",
    });

    expect(locationHeader(callback)).toBe("/dashboard");
    expect(await userIdOf(ORY_ISSUER, "ory-henry")).toBe(legacyUser);

    const token = await createBrowserToken(sessionOf(callback), "Coach neu");

    expect(await (await appFetch("/api/bodyweight", bearer(token))).text()).toContain("82.5");
    expect((await appFetch("/api/profile", bearer(oldToken))).status).toBe(200);
  });

  it("takes over an account only once", async () => {
    const legacyUser = await legacyAccount("legacy-once", "once@example.com");

    await stageLogin(MIGRATION, "ory", { subject: "ory-once-a", email: "once@example.com" });

    const second = await stageLogin(MIGRATION, "ory", {
      subject: "ory-once-b",
      email: "once@example.com",
    });

    expect(locationHeader(second)).toBe("/login?error=legacy_unmatched");
    expect(sessionOf(second)).toBe("");
    expect(await userIdOf(ORY_ISSUER, "ory-once-a")).toBe(legacyUser);
    expect(await userIdOf(ORY_ISSUER, "ory-once-b")).toBe("");
  });
});

describe("legacy takeover by mailbox", () => {
  it("links a googlemail.com login to the access account known as gmail.com", async () => {
    const legacyUser = await legacyAccount("legacy-gmail", "Gmail.User@gmail.com");

    const callback = await stageLogin(MIGRATION, "ory", {
      subject: "ory-gmail",
      email: "gmailuser@googlemail.com",
    });

    expect(locationHeader(callback)).toBe("/dashboard");
    expect(await userIdOf(ORY_ISSUER, "ory-gmail")).toBe(legacyUser);
  });
});

describe("legacy takeover refusals", () => {
  it("refuses several matching accounts without creating one", async () => {
    await legacyAccount("legacy-twin-a", "twin@example.com");
    await legacyAccount("legacy-twin-b", "TWIN@example.com");

    const before = await rowCount(ORY_IDENTITIES, ORY_ISSUER);

    const callback = await stageLogin(MIGRATION, "ory", {
      subject: "ory-twin",
      email: "twin@example.com",
    });

    expect(locationHeader(callback)).toBe("/login?error=legacy_unmatched");
    expect(await rowCount(ORY_IDENTITIES, ORY_ISSUER)).toBe(before);

    const page = await (await stageFetch(MIGRATION, "/login?error=legacy_unmatched")).text();

    expect(page).toContain("bisheriges Makarra-Konto nicht zuordnen");
    expect(page).toContain("mailto:support@stammkneipe.dev");
  });

  it("refuses an unverified email before looking for an account", async () => {
    const legacyUser = await legacyAccount("legacy-unverified", "unverified-ory@example.com");

    const callback = await stageLogin(MIGRATION, "ory", {
      subject: "ory-unverified",
      email: "unverified-ory@example.com",
      emailVerified: false,
    });

    expect(locationHeader(callback)).toBe("/login?error=email_not_verified");
    expect(await userIdOf(ORY_ISSUER, "ory-unverified")).toBe("");
    expect(await userIdOf(LEGACY_ISSUER, "legacy-unverified")).toBe(legacyUser);
  });
});

describe("signup confirmation while the takeover runs", () => {
  it("asks before creating an account when no legacy account matches", async () => {
    const callback = await stageLogin(MIGRATION, "ory", {
      subject: "ory-new",
      email: "new@example.com",
    });

    expect(callback.status).toBe(200);
    expect(callback.headers.get("cache-control")).toBe("no-store");
    expect(sessionOf(callback)).toBe("");
    expect(await userIdOf(ORY_ISSUER, "ory-new")).toBe("");

    const page = await callback.text();

    expect(page).toContain("Neues Konto anlegen");
    expect(page).toContain("Anderen Anbieter wählen");

    const confirmed = await confirmSignup(MIGRATION, signupOf(callback));

    expect(locationHeader(confirmed)).toBe("/dashboard");
    expect(sessionOf(confirmed)).not.toBe("");
    expect(await userIdOf(ORY_ISSUER, "ory-new")).not.toBe("");

    const replay = await confirmSignup(MIGRATION, signupOf(callback));

    expect(locationHeader(replay)).toBe("/login?error=expired");
  });

  it("rejects a confirmation without the signup cookie", async () => {
    const response = await stageFetch(MIGRATION, "/auth/signup", "POST");

    expect(locationHeader(response)).toBe("/login?error=expired");
  });
});

describe("takeover switched off", () => {
  it("never links by email once OIDC_LEGACY_LINK_ISSUER is unset", async () => {
    const legacyUser = await legacyAccount("legacy-off", "off@example.com");

    const callback = await stageLogin({ ...MIGRATION, OIDC_LEGACY_LINK_ISSUER: "" }, "ory", {
      subject: "ory-off",
      email: "off@example.com",
    });

    expect(locationHeader(callback)).toBe("/dashboard");

    const oryUser = await userIdOf(ORY_ISSUER, "ory-off");

    expect(oryUser).not.toBe("");
    expect(oryUser).not.toBe(legacyUser);
  });
});

import { expect } from "vitest";
import { appFetch, cookieOf } from "./auth-flow";

/** Runs the test provider flow for an app client and returns the makarra:// redirect. */
export async function driveAppLogin(
  subject: string,
  client: "ios" | "android" = "ios",
): Promise<Response> {
  const start = await appFetch("/auth/oidc/test/start?client=" + client);
  expect(start.status).toBe(302);

  const authorize = new URL(start.headers.get("location") ?? "");
  authorize.searchParams.set("test_subject", subject);
  authorize.searchParams.set("test_email", subject + "@example.com");
  authorize.searchParams.set("test_email_verified", "true");

  const provider = await fetch(authorize.href, { redirect: "manual" });
  const cookie = cookieOf(start.headers.getSetCookie(), "ft_oidc");

  return appFetch(provider.headers.get("location") ?? "", { headers: { Cookie: cookie } });
}

export function handoffCode(callback: Readonly<{ headers: Readonly<Headers> }>): string {
  const location = new URL(callback.headers.get("location") ?? "");

  expect(location.protocol).toBe("makarra:");
  expect(location.host + location.pathname).toBe("auth/finish");

  return location.searchParams.get("code") ?? "";
}

export function exchange(code: string, deviceName?: string): Promise<Response> {
  return appFetch("/auth/app/exchange", {
    method: "POST",
    headers: { "content-type": "application/json" },
    body: JSON.stringify({ code, device_name: deviceName }),
  });
}

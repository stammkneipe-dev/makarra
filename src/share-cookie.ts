import { readCookie } from "./auth";

/** A share invite code opened before signing in (#81), kept across the OIDC login. */
export const SHARE_RETURN_COOKIE = "ft_share";

const SHARE_RETURN_PATH = "/share/accept";

export function shareReturnCookie(code: string, secure: boolean): string {
  return (
    SHARE_RETURN_COOKIE +
    "=" +
    encodeURIComponent(code) +
    "; Path=/; HttpOnly; SameSite=Lax; Max-Age=600" +
    (secure ? "; Secure" : "")
  );
}

export function clearedShareReturnCookie(secure: boolean): string {
  return (
    SHARE_RETURN_COOKIE +
    "=; Path=/; HttpOnly; SameSite=Lax; Max-Age=0" +
    (secure ? "; Secure" : "")
  );
}

/** Where a web login resumes an invite link: always /share/accept here, the code re-encoded. */
export function shareReturnPath(cookieHeader: string | null): string | undefined {
  const raw = readCookie(cookieHeader, SHARE_RETURN_COOKIE);

  if (raw === undefined || raw === "") return undefined;

  try {
    return (
      SHARE_RETURN_PATH + "?" + new URLSearchParams({ code: decodeURIComponent(raw) }).toString()
    );
  } catch {
    return undefined;
  }
}

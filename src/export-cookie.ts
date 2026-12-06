import { readCookie } from "./auth";

/** The export page was opened before signing in; the web login returns to it. */
export const EXPORT_RETURN_COOKIE = "ft_export";

export const EXPORT_PATH = "/export";

export function exportReturnCookie(secure: boolean): string {
  return (
    EXPORT_RETURN_COOKIE +
    "=1; Path=/; HttpOnly; SameSite=Lax; Max-Age=600" +
    (secure ? "; Secure" : "")
  );
}

export function clearedExportReturnCookie(secure: boolean): string {
  return (
    EXPORT_RETURN_COOKIE +
    "=; Path=/; HttpOnly; SameSite=Lax; Max-Age=0" +
    (secure ? "; Secure" : "")
  );
}

/** /export when the cookie is set, otherwise undefined. The target is fixed, never read from input. */
export function exportReturnPath(cookieHeader: string | null): string | undefined {
  return readCookie(cookieHeader, EXPORT_RETURN_COOKIE) === "1" ? EXPORT_PATH : undefined;
}

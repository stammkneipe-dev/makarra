import type { ErrorBody } from "../types";

/** Seconds a refused export waits; the limiter's window is one minute. */
export const EXPORT_RETRY_AFTER_SECONDS = "60";

const RATE_LIMITED: ErrorBody = {
  error: {
    code: "conflict",
    message: "Too many exports. Try again in a minute.",
    details: { reason: "rate_limited" },
  },
};

/**
 * The export reads every row the user owns, so each user gets a few a minute (#130), counted
 * across GET /api/export and the /export download. The limit is per Cloudflare location and not
 * exact; it stops a loop, not a determined caller with many locations.
 */
export async function exportRefusal(
  limiter: Readonly<RateLimit>,
  userId: string,
): Promise<ErrorBody | undefined> {
  const { success } = await limiter.limit({ key: userId });

  return success ? undefined : RATE_LIMITED;
}

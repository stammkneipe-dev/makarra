/**
 * `POST /api/codes/redeem`. Codes live in stammkneipe-billing; a link code returns its https URL, a
 * program code grants a built-in program, which then shows up in `GET /api/programs`.
 */
export type CodeRedemption =
  | { kind: "link"; url: string; label: string }
  | { kind: "program"; program_id: string; title: string; label: string };

/** `details.reason` of a refused redemption; the error code stays one installed apps know. */
export type CodeRefusalReason = "code_unknown" | "code_used_up" | "rate_limited";

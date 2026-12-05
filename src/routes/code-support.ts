import type { Redemption } from "../billing";
import { findOryIdentityId } from "../db/ory-identity";
import { grantBuiltinProgram } from "../db/program-grants";
import { findProgram } from "../db/programs";
import type { Locale } from "../domain/locale";
import type { CodeRedemption, CodeRefusalReason, ErrorBody, ErrorCode } from "../types";

export type Refusal = { readonly status: 404 | 409 | 429 | 503; readonly body: ErrorBody };

function refusal(
  status: Refusal["status"],
  code: ErrorCode,
  reason: CodeRefusalReason | "billing_unavailable",
  message: string,
): Refusal {
  return { status, body: { error: { code, message, details: { reason } } } };
}

const UNKNOWN = refusal(404, "not_found", "code_unknown", "This code is unknown or expired.");

const USED_UP = refusal(409, "conflict", "code_used_up", "This code has been fully redeemed.");

const RATE_LIMITED = refusal(429, "conflict", "rate_limited", "Too many attempts. Try later.");

export const UNAVAILABLE = refusal(
  503,
  "internal",
  "billing_unavailable",
  "The billing service is unreachable. Try again.",
);

type Refused = Extract<Redemption, { kind: "refused" }>["reason"];

export function refusalOf(reason: Refused): Refusal {
  if (reason === "used_up") return USED_UP;

  if (reason === "rate_limited") return RATE_LIMITED;

  return UNKNOWN;
}

/** The billing subject: the Kratos id when the user has one, else `makarra:<user_id>`. */
export async function subjectOf(
  db: Readonly<D1Database>,
  oryIssuer: string,
  userId: string,
): Promise<string> {
  const oryId = await findOryIdentityId(db, oryIssuer, userId);

  return oryId ?? "makarra:" + userId;
}

export type Applied =
  | { readonly kind: "ok"; readonly value: CodeRedemption }
  | { readonly kind: "refused"; readonly refusal: Refusal };

/** Grants the program and names it in the request's language; a program not shipped is unknown. */
export async function applyProgram(
  db: Readonly<D1Database>,
  userId: string,
  answer: Readonly<{ programId: string; label: string }>,
  locale: Locale,
): Promise<Applied> {
  const now = new Date().toISOString();
  const granted = await grantBuiltinProgram(db, userId, answer.programId, now);
  const shown = granted ? await findProgram(db, answer.programId, userId, locale) : undefined;

  // A code for a program this Worker does not ship is billing's misconfiguration, not the user's.
  if (shown === undefined) {
    console.warn("code redeem", "unknown program", answer.programId);

    return { kind: "refused", refusal: UNKNOWN };
  }

  return {
    kind: "ok",
    value: {
      kind: "program",
      program_id: answer.programId,
      title: shown.display_title,
      label: answer.label,
    },
  };
}

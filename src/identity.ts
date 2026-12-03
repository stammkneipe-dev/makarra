import type { PendingSignup } from "./db/legacy-link";
import { legacyMatches, linkIdentity } from "./db/legacy-link";
import { createUserWithIdentity, findIdentity } from "./db/users";
import type { IdentityClaims } from "./oidc";

/**
 * What a verified login resolves to. `legacy_unmatched` and `confirm_signup` exist only while the
 * legacy takeover is on (ADR-015).
 */
export type IdentityResolution =
  | { readonly kind: "user"; readonly userId: string }
  | { readonly kind: "email_not_verified" }
  | { readonly kind: "legacy_unmatched" }
  | { readonly kind: "confirm_signup" };

export interface LoginPolicy {
  readonly requireEmailVerified: boolean;
  /** The issuer whose accounts a first login may take over; undefined switches the takeover off. */
  readonly legacyIssuer: string | undefined;
}

type AccountIdentity = Pick<IdentityClaims, "iss" | "sub" | "email">;

async function createAccount(
  db: Readonly<D1Database>,
  identity: AccountIdentity,
  nowIso: string,
): Promise<string> {
  const userId = crypto.randomUUID();

  await createUserWithIdentity(db, {
    userId,
    email: identity.email,
    issuer: identity.iss,
    subject: identity.sub,
    displayName: (identity.email.split("@")[0] ?? identity.email).slice(0, 80),
    nowIso,
  });

  return userId;
}

/**
 * Links a verified login to the one legacy account with its email. Several matches, or a match
 * that already has an identity of this issuer, link nothing: a second takeover would hand the
 * account to whoever controls another address of the same name.
 */
async function takeOverLegacy(
  db: Readonly<D1Database>,
  identity: IdentityClaims,
  legacyIssuer: string,
  nowIso: string,
): Promise<IdentityResolution> {
  if (identity.email_verified !== true) {
    console.warn("legacy takeover refused: email_verified is not true");

    return { kind: "email_not_verified" };
  }

  const [only, ...others] = await legacyMatches(db, legacyIssuer, identity.iss, identity.email);

  if (only === undefined) return { kind: "confirm_signup" };

  if (others.length > 0 || only.linked) {
    console.warn(
      "legacy takeover refused: " + (only.linked ? "already linked" : "several matches"),
    );

    return { kind: "legacy_unmatched" };
  }

  const linked = await linkIdentity(db, {
    issuer: identity.iss,
    subject: identity.sub,
    userId: only.userId,
    email: identity.email,
    nowIso,
  });

  return linked ? { kind: "user", userId: only.userId } : { kind: "legacy_unmatched" };
}

/**
 * Identity is (issuer, subject). A known identity logs in as is; the verified-email gate guards
 * account creation. Email links accounts only during the legacy takeover (ADR-015), never otherwise.
 */
export async function resolveUserIdentity(
  db: Readonly<D1Database>,
  identity: IdentityClaims,
  policy: LoginPolicy,
  nowIso: string,
): Promise<IdentityResolution> {
  const known = await findIdentity(db, identity.iss, identity.sub);

  if (known !== undefined) return { kind: "user", userId: known.userId };

  if (policy.requireEmailVerified && identity.email_verified !== true) {
    // Names the failed check, never the address: without it a refused first login leaves empty logs.
    console.warn("oidc login refused: email_verified is not true");

    return { kind: "email_not_verified" };
  }

  if (policy.legacyIssuer === undefined || policy.legacyIssuer === identity.iss)
    return { kind: "user", userId: await createAccount(db, identity, nowIso) };

  return takeOverLegacy(db, identity, policy.legacyIssuer, nowIso);
}

/** The confirmed new account of a pending signup; a login that won the race meanwhile is reused. */
export async function confirmSignup(
  db: Readonly<D1Database>,
  signup: PendingSignup,
  nowIso: string,
): Promise<string> {
  const known = await findIdentity(db, signup.issuer, signup.subject);

  if (known !== undefined) return known.userId;

  return createAccount(
    db,
    { iss: signup.issuer, sub: signup.subject, email: signup.email },
    nowIso,
  );
}

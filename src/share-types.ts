// Read-only sharing (#81); src/types.ts is at its size limit.

/** What an owner can share read-only (#81): the training log (sessions, sets, stats) or bodyweight. */
export type ShareResource = "training" | "bodyweight" | "plans";

/** A new invite link. The code is in the URL only; D1 keeps its SHA-256. */
export type ShareInvitation = {
  url: string;
  resources: ShareResource[];
  expires_at: string;
};

/** What the invitee sees before accepting. */
export type ShareInvitationPreview = {
  readonly owner_id: string;
  readonly owner_name: string;
  readonly resources: readonly ShareResource[];
  readonly expires_at: string;
};

/** One other user and the areas shared with them (outgoing) or by them (incoming). */
export type ShareEntry = {
  user_id: string;
  display_name: string;
  resources: ShareResource[];
};

export type SharesResponse = { outgoing: ShareEntry[]; incoming: ShareEntry[] };

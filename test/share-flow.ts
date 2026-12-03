import { z } from "zod";
import { userIdOf } from "./auth-flow";
import { send, userToken } from "./training-flow";

// Drives read-only sharing (#81) over the API: invite, preview, accept, list, revoke, leave.

export const InvitationSchema = z.strictObject({
  url: z.string(),
  resources: z.array(z.enum(["training", "bodyweight"])),
  expires_at: z.string(),
});

export const PreviewSchema = z.strictObject({
  owner_id: z.string(),
  owner_name: z.string(),
  resources: z.array(z.enum(["training", "bodyweight"])),
  expires_at: z.string(),
});

const EntrySchema = z.strictObject({
  user_id: z.string(),
  display_name: z.string(),
  resources: z.array(z.enum(["training", "bodyweight"])),
});

export const SharesSchema = z.strictObject({
  outgoing: z.array(EntrySchema),
  incoming: z.array(EntrySchema),
});

export interface ShareUser {
  readonly token: string;
  readonly userId: string;
}

export async function shareUser(subject: string): Promise<ShareUser> {
  const token = await userToken(subject);

  return { token, userId: await userIdOf(subject) };
}

/** Creates an invite link and returns the code from its URL. */
export async function invite(owner: Readonly<ShareUser>, resources: readonly string[]) {
  const response = await send(
    owner.token,
    "POST",
    "/api/shares/invitations",
    JSON.stringify({ resources }),
  );

  const invitation = InvitationSchema.parse(await response.json());

  return {
    status: response.status,
    invitation,
    code: new URL(invitation.url).searchParams.get("code") ?? "",
  };
}

export function accept(viewer: Readonly<ShareUser>, code: string): Promise<Response> {
  return send(viewer.token, "POST", "/api/shares/invitations/" + code + "/accept");
}

/** One owner who shares `resources` with one viewer, accepted. */
export async function sharedPair(prefix: string, resources: readonly string[]) {
  const owner = await shareUser(prefix + "-owner");
  const viewer = await shareUser(prefix + "-viewer");
  const { code } = await invite(owner, resources);
  const accepted = await accept(viewer, code);

  return { owner, viewer, code, accepted };
}

export async function status(user: Readonly<ShareUser>, path: string): Promise<number> {
  return (await send(user.token, "GET", path)).status;
}

import { env } from "cloudflare:workers";
import { describe, expect, it } from "vitest";
import { setGateDown } from "./gate-flow";
import { weighIn } from "./read-flow";
import {
  accept,
  invite,
  PreviewSchema,
  sharedPair,
  SharesSchema,
  shareUser,
  status,
} from "./share-flow";
import type { ShareUser } from "./share-flow";
import { createStrength, send } from "./training-flow";

async function sharesOf(token: string) {
  return SharesSchema.parse(await (await send(token, "GET", "/api/shares")).json());
}

/** Accepts once; a second accept and the preview are 404, and only the training log is readable. */
async function acceptOnceThenRead(
  owner: Readonly<ShareUser>,
  viewer: Readonly<ShareUser>,
  code: string,
  sessionId: string,
): Promise<void> {
  expect((await accept(viewer, code)).status).toBe(200);
  expect((await accept(viewer, code)).status).toBe(404);

  expect((await send(viewer.token, "GET", "/api/shares/invitations/" + code)).status).toBe(404);

  expect(await status(viewer, `/api/users/${owner.userId}/sessions`)).toBe(200);
  expect(await status(viewer, `/api/users/${owner.userId}/sessions/${sessionId}`)).toBe(200);
  expect(await status(viewer, `/api/users/${owner.userId}/stats/weeks`)).toBe(200);
  expect(await status(viewer, `/api/users/${owner.userId}/bodyweight`)).toBe(404);

  const stored = await env.DB.prepare(
    "SELECT count(*) AS n FROM share_invitations WHERE code_hash = ?1",
  )
    .bind(code)
    .first();

  expect(stored).toEqual({ n: 0 });
}

describe("share invitation", () => {
  it("invites, previews, and accepts once; then the viewer reads the training log", async () => {
    const owner = await shareUser("share-owner");
    const viewer = await shareUser("share-viewer");
    const session = await createStrength(owner.token, "2026-11-30");

    expect(await status(viewer, `/api/users/${owner.userId}/sessions`)).toBe(404);

    const created = await invite(owner, ["training"]);

    expect(created.status).toBe(201);
    expect(created.invitation.url).toMatch(/^http:\/\/localhost:8787\/share\/accept\?code=/u);
    expect(Date.parse(created.invitation.expires_at) - Date.now()).toBeGreaterThan(
      6.9 * 86_400_000,
    );

    const preview = await send(viewer.token, "GET", "/api/shares/invitations/" + created.code);

    expect(PreviewSchema.parse(await preview.json())).toMatchObject({
      owner_id: owner.userId,
      owner_name: "share-owner",
      resources: ["training"],
    });

    await acceptOnceThenRead(owner, viewer, created.code, session.id);
  });

  it("refuses an expired code, the owner's own code, and a malformed one", async () => {
    const owner = await shareUser("share-expired-owner");
    const viewer = await shareUser("share-expired-viewer");
    const { code } = await invite(owner, ["bodyweight"]);

    expect((await accept(owner, code)).status).toBe(404);

    await env.DB.prepare(
      "UPDATE share_invitations SET expires_at = '2020-01-01T00:00:00.000Z' WHERE owner_user_id = ?1",
    )
      .bind(owner.userId)
      .run();

    expect((await accept(viewer, code)).status).toBe(404);
    expect((await accept(viewer, "not-a-code")).status).toBe(404);

    const empty = await send(owner.token, "POST", "/api/shares/invitations", '{"resources":[]}');

    expect(empty.status).toBe(400);
  });
});

describe("shared areas", () => {
  it("keeps training and bodyweight apart", async () => {
    const { owner, viewer, accepted } = await sharedPair("share-weight", ["bodyweight"]);

    expect(accepted.status).toBe(200);

    await weighIn(owner.token, "2026-11-29", 81.5);

    const entries = await send(viewer.token, "GET", `/api/users/${owner.userId}/bodyweight`);

    expect(await entries.json()).toMatchObject({ entries: [{ weight_kg: 81.5 }] });
    expect(await status(viewer, `/api/users/${owner.userId}/bodyweight/trend`)).toBe(200);
    expect(await status(viewer, `/api/users/${owner.userId}/sessions`)).toBe(404);

    // Sharing is one way and read-only: the owner sees nothing of the viewer.
    expect(await status(owner, `/api/users/${viewer.userId}/bodyweight`)).toBe(404);
    expect(await status(owner, `/api/users/${owner.userId}/bodyweight`)).toBe(200);
  });

  it("lists outgoing and incoming shares with display names", async () => {
    const { owner, viewer } = await sharedPair("share-list", ["training", "bodyweight"]);
    const ownerList = await sharesOf(owner.token);
    const viewerList = await sharesOf(viewer.token);

    expect(ownerList).toEqual({
      outgoing: [
        {
          user_id: viewer.userId,
          display_name: "share-list-viewer",
          resources: ["training", "bodyweight"],
        },
      ],
      incoming: [],
    });
    expect(
      viewerList.incoming.map((entry: Readonly<{ user_id: string }>) => entry.user_id),
    ).toEqual([owner.userId]);
  });
});

describe("ending a share", () => {
  it("revokes one area, then the viewer leaves the other, and both read 404", async () => {
    const { owner, viewer } = await sharedPair("share-end", ["training", "bodyweight"]);
    const sessions = `/api/users/${owner.userId}/sessions`;
    const weight = `/api/users/${owner.userId}/bodyweight`;

    expect(await status(viewer, sessions)).toBe(200);

    const revoked = await send(
      owner.token,
      "DELETE",
      `/api/shares/outgoing/${viewer.userId}?resource=training`,
    );

    expect(revoked.status).toBe(200);
    expect(await status(viewer, sessions)).toBe(404);
    expect(await status(viewer, weight)).toBe(200);

    expect(
      (await send(viewer.token, "DELETE", `/api/shares/incoming/${owner.userId}`)).status,
    ).toBe(200);
    expect(await status(viewer, weight)).toBe(404);
  });

  it("removes the deleted account's shares as owner and as viewer", async () => {
    const { owner, viewer } = await sharedPair("share-delete", ["training"]);
    const body = JSON.stringify({ email: "share-delete-owner@example.com" });

    expect((await send(owner.token, "DELETE", "/api/account", body)).status).toBe(200);

    const list = await sharesOf(viewer.token);

    expect(list.incoming).toEqual([]);
  });
});

describe("share rollback", () => {
  it("preserves previously granted areas when an extension fails", async () => {
    const { owner, viewer } = await sharedPair("extend-grant", ["training"]);
    const { code } = await invite(owner, ["training", "bodyweight"]);
    const failed = `"namespace":"MakarraBodyweight","object":"${owner.userId}"`;
    await setGateDown(failed, true);

    try {
      expect((await accept(viewer, code)).status).toBe(503);
      expect(await status(viewer, `/api/users/${owner.userId}/sessions`)).toBe(200);
    } finally {
      await setGateDown(failed, false);
    }

    expect((await accept(viewer, code)).status).toBe(200);
  });

  it("keeps a claim closed if rollback fails", async () => {
    const owner = await shareUser("rollback-owner");
    const viewer = await shareUser("rollback-viewer");
    const { code } = await invite(owner, ["training", "bodyweight"]);
    const failed = `"namespace":"MakarraBodyweight","object":"${owner.userId}"`;
    const cleanup = `DELETE /admin/relation-tuples?namespace=MakarraTrainingLog&object=${owner.userId}`;
    await Promise.all([setGateDown(failed, true), setGateDown(cleanup, true)]);

    try {
      expect((await accept(viewer, code)).status).toBe(503);
    } finally {
      await Promise.all([setGateDown(failed, false), setGateDown(cleanup, false)]);
    }

    expect((await accept(viewer, code)).status).toBe(404);
    expect(await status(viewer, `/api/users/${owner.userId}/sessions`)).toBe(200);
  });
});

describe("shares while keto is down", () => {
  it("answers 503 for shared data and keeps the user's own data", async () => {
    const { owner, viewer } = await sharedPair("share-keto-down", ["training"]);

    await setGateDown(owner.userId, true);

    const shared = await send(viewer.token, "GET", `/api/users/${owner.userId}/sessions`);

    expect(shared.status).toBe(503);
    expect(await status(viewer, "/api/sessions")).toBe(200);
    expect(await status(owner, `/api/users/${owner.userId}/sessions`)).toBe(200);

    await setGateDown(owner.userId, false);

    expect(await status(viewer, `/api/users/${owner.userId}/sessions`)).toBe(200);
  });

  it("keeps the invitation usable when keto cannot take the tuple", async () => {
    const owner = await shareUser("share-retry-owner");
    const viewer = await shareUser("share-retry-viewer");
    const { code } = await invite(owner, ["training"]);

    await setGateDown(owner.userId, true);
    expect((await accept(viewer, code)).status).toBe(503);

    await setGateDown(owner.userId, false);
    expect((await accept(viewer, code)).status).toBe(200);
  });
});

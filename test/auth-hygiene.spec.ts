import {
  createExecutionContext,
  createScheduledController,
  waitOnExecutionContext,
} from "cloudflare:test";
import { env } from "cloudflare:workers";
import { describe, expect, it } from "vitest";

import worker from "../src/index";
import { loginSessionCookie, rowCount, userIdOf } from "./auth-flow";

const NOW = Date.parse("2026-12-08T03:00:00.000Z");
const PAST = "2026-12-01T00:00:00.000Z";
const FUTURE = "2027-01-01T00:00:00.000Z";
const RECENT = "2026-12-08T02:30:00.000Z";

async function runCron(): Promise<void> {
  const context = createExecutionContext();

  await worker.scheduled(
    createScheduledController({ scheduledTime: NOW, cron: "0 3 * * *" }),
    env,
    context,
  );
  await waitOnExecutionContext(context);
}

async function plantedUser(subject: string): Promise<string> {
  await loginSessionCookie({ subject, email: subject + "@example.com" });

  return userIdOf(subject);
}

function exists(table: string, key: string, value: string): Promise<number> {
  return rowCount("SELECT count(*) AS n FROM " + table + " WHERE " + key + " = ?1", value);
}

async function plantSession(userId: string, tokenHash: string, expiresAt: string): Promise<void> {
  await env.DB.prepare(
    "INSERT INTO sessions (token_hash, user_id, created_at, expires_at) VALUES (?1, ?2, ?3, ?4)",
  )
    .bind(tokenHash, userId, PAST, expiresAt)
    .run();
}

async function plantInvitation(userId: string, codeHash: string, expiresAt: string): Promise<void> {
  await env.DB.prepare(
    "INSERT INTO share_invitations" +
      " (code_hash, owner_user_id, training, bodyweight, created_at, expires_at)" +
      " VALUES (?1, ?2, 1, 0, ?3, ?4)",
  )
    .bind(codeHash, userId, PAST, expiresAt)
    .run();
}

async function plantKey(
  userId: string,
  key: Readonly<{
    hash: string;
    expiresAt: string | null;
    verifiedAt: string;
    revokedAt: string | null;
  }>,
): Promise<void> {
  await env.DB.prepare(
    "INSERT INTO talos_key_cache (key_hash, user_id, talos_key_id, expires_at, verified_at, revoked_at)" +
      " VALUES (?1, ?2, ?1, ?3, ?4, ?5)",
  )
    .bind(key.hash, userId, key.expiresAt, key.verifiedAt, key.revokedAt)
    .run();
}

describe("daily auth hygiene sweep", () => {
  it("deletes expired browser sessions and keeps valid ones", async () => {
    const userId = await plantedUser("hygiene-sessions");
    await plantSession(userId, "hygiene-session-expired", PAST);
    await plantSession(userId, "hygiene-session-valid", FUTURE);

    await runCron();

    expect(await exists("sessions", "token_hash", "hygiene-session-expired")).toBe(0);
    expect(await exists("sessions", "token_hash", "hygiene-session-valid")).toBe(1);
  });
});

async function plantBatch(userId: string, id: string, expiresAt: string): Promise<void> {
  await env.DB.prepare(
    "INSERT INTO import_batches (id, user_id, source, filename, payload, created_at, expires_at)" +
      " VALUES (?1, ?2, 'hevy', NULL, 'x', ?3, ?4)",
  )
    .bind(id, userId, PAST, expiresAt)
    .run();
}

describe("daily import batch sweep", () => {
  it("deletes expired import batches and keeps open ones", async () => {
    const userId = await plantedUser("hygiene-imports");
    await plantBatch(userId, "hygiene-batch-expired", PAST);
    await plantBatch(userId, "hygiene-batch-open", FUTURE);

    await runCron();

    expect(await exists("import_batches", "id", "hygiene-batch-expired")).toBe(0);
    expect(await exists("import_batches", "id", "hygiene-batch-open")).toBe(1);
  });
});

describe("daily share and key cache sweep", () => {
  it("deletes expired share invitations and keeps open ones", async () => {
    const userId = await plantedUser("hygiene-shares");
    await plantInvitation(userId, "hygiene-invite-expired", PAST);
    await plantInvitation(userId, "hygiene-invite-open", FUTURE);

    await runCron();

    expect(await exists("share_invitations", "code_hash", "hygiene-invite-expired")).toBe(0);
    expect(await exists("share_invitations", "code_hash", "hygiene-invite-open")).toBe(1);
  });

  it("deletes expired and stale key cache rows and keeps fresh and revoked ones", async () => {
    const userId = await plantedUser("hygiene-keys");
    await plantKey(userId, {
      hash: "hk-expired",
      expiresAt: PAST,
      verifiedAt: RECENT,
      revokedAt: null,
    });
    await plantKey(userId, {
      hash: "hk-stale",
      expiresAt: FUTURE,
      verifiedAt: PAST,
      revokedAt: null,
    });
    await plantKey(userId, {
      hash: "hk-fresh",
      expiresAt: null,
      verifiedAt: RECENT,
      revokedAt: null,
    });
    await plantKey(userId, {
      hash: "hk-revoked",
      expiresAt: FUTURE,
      verifiedAt: PAST,
      revokedAt: PAST,
    });

    await runCron();

    expect(await exists("talos_key_cache", "key_hash", "hk-expired")).toBe(0);
    expect(await exists("talos_key_cache", "key_hash", "hk-stale")).toBe(0);
    expect(await exists("talos_key_cache", "key_hash", "hk-fresh")).toBe(1);
    expect(await exists("talos_key_cache", "key_hash", "hk-revoked")).toBe(1);
  });
});

// Deterministic local-only fixture for the live Maestro harness (docs/android/maestro.md).
// The token is a test credential for the local D1 only; it is never valid on production.

export const LIVE_USER_ID = "maestro-live-user";
export const LIVE_USER_EMAIL = "maestro-live@example.invalid";
export const LIVE_DISPLAY_NAME = "Maestro Live";
export const LIVE_PLAN_ID = "maestro-live-plan";
export const LIVE_PLAN_TITLE = "Maestro Live Plan";
export const LIVE_TOKEN = "ft_MaestroLiveToken0123456789abcdefghijklmnopq";

/**
 * Fresh accounts (no sessions, no program run) so the intro shows in live mode. Separate accounts
 * for the self-path and coach-unavailable flows keep the two flows independent.
 */
export const LIVE_INTRO_ACCOUNTS = [
  {
    userId: "maestro-live-intro",
    email: "maestro-live-intro@example.invalid",
    displayName: "Maestro Intro",
    token: "ft_MaestroLiveIntroToken0123456789abcdefghijkl",
  },
  {
    userId: "maestro-live-intro-coach",
    email: "maestro-live-intro-coach@example.invalid",
    displayName: "Maestro Intro Coach",
    token: "ft_MaestroLiveIntroCoach0123456789abcdefghijkl",
  },
];

/** Today's date in Europe/Berlin, matching the Worker's berlinToday(). */
export function berlinToday(now = new Date()) {
  return new Intl.DateTimeFormat("en-CA", {
    timeZone: "Europe/Berlin",
    year: "numeric",
    month: "2-digit",
    day: "2-digit",
  }).format(now);
}

export function seedSql(tokenHash, today) {
  const createdAt = "2026-12-01T08:00:00.000Z";
  return `PRAGMA foreign_keys = ON;

DELETE FROM plans WHERE user_id = '${LIVE_USER_ID}';
DELETE FROM sessions_data WHERE user_id = '${LIVE_USER_ID}';
DELETE FROM bodyweight WHERE user_id = '${LIVE_USER_ID}';
DELETE FROM profiles WHERE user_id = '${LIVE_USER_ID}';
DELETE FROM api_tokens WHERE user_id = '${LIVE_USER_ID}';
DELETE FROM users WHERE id = '${LIVE_USER_ID}';

INSERT INTO users (id, email, created_at) VALUES
  ('${LIVE_USER_ID}', '${LIVE_USER_EMAIL}', '${createdAt}');

INSERT INTO profiles (user_id, display_name, height_cm, weekly_strength_target, updated_at) VALUES
  ('${LIVE_USER_ID}', '${LIVE_DISPLAY_NAME}', 181, 3, '${createdAt}');

INSERT INTO api_tokens (token_hash, user_id, name, created_at) VALUES
  ('${tokenHash}', '${LIVE_USER_ID}', 'Maestro Live', '${createdAt}');

INSERT INTO plans (id, user_id, client_request_id, planned_on, title, notes, status, session_id,
  created_at, updated_at) VALUES
  ('${LIVE_PLAN_ID}', '${LIVE_USER_ID}', NULL, '${today}', '${LIVE_PLAN_TITLE}', NULL, 'planned',
    NULL, '${createdAt}', '${createdAt}');

INSERT INTO plan_exercises (id, plan_id, exercise_id, position, notes) VALUES
  ('${LIVE_PLAN_ID}-ex-1', '${LIVE_PLAN_ID}', 'pushups', 0, NULL);

INSERT INTO plan_sets (id, plan_exercise_id, set_number, reps, weight_kg, rest_seconds, warmup) VALUES
  ('${LIVE_PLAN_ID}-set-1', '${LIVE_PLAN_ID}-ex-1', 1, 8, NULL, 120, 0);
`;
}

/** The fresh intro accounts: each a user and a token, no sessions, no plans, no program run. */
export function seedIntroSql(tokenHashes) {
  const createdAt = "2026-12-01T08:00:00.000Z";
  const blocks = LIVE_INTRO_ACCOUNTS.map((account, index) => {
    const tokenHash = tokenHashes[index];
    return `DELETE FROM plans WHERE user_id = '${account.userId}';
DELETE FROM sessions_data WHERE user_id = '${account.userId}';
DELETE FROM bodyweight WHERE user_id = '${account.userId}';
DELETE FROM profiles WHERE user_id = '${account.userId}';
DELETE FROM api_tokens WHERE user_id = '${account.userId}';
DELETE FROM users WHERE id = '${account.userId}';

INSERT INTO users (id, email, created_at) VALUES
  ('${account.userId}', '${account.email}', '${createdAt}');

INSERT INTO profiles (user_id, display_name, weekly_strength_target, updated_at) VALUES
  ('${account.userId}', '${account.displayName}', 2, '${createdAt}');

INSERT INTO api_tokens (token_hash, user_id, name, created_at) VALUES
  ('${tokenHash}', '${account.userId}', '${account.displayName}', '${createdAt}');`;
  });
  return "PRAGMA foreign_keys = ON;\n\n" + blocks.join("\n\n") + "\n";
}

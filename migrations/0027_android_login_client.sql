-- Android app login (#173, ADR-023). SQLite cannot change a CHECK in place, so login_transactions
-- and pending_signups are rebuilt with 'android' as a third client, like exercises in 0007. No
-- table references either of them, so the copy, drop, and recreate needs no deferred foreign keys.
-- Every column and row is copied unchanged.
CREATE TABLE login_transactions_backup AS SELECT * FROM login_transactions;

DROP TABLE login_transactions;

CREATE TABLE login_transactions (
  state TEXT PRIMARY KEY,
  provider_id TEXT NOT NULL,
  nonce TEXT NOT NULL,
  code_verifier TEXT NOT NULL,
  created_at TEXT NOT NULL,
  expires_at TEXT NOT NULL,
  consumed_at TEXT,
  client TEXT NOT NULL DEFAULT 'web' CHECK (client IN ('web', 'ios', 'android'))
);

INSERT INTO login_transactions (state, provider_id, nonce, code_verifier, created_at, expires_at,
  consumed_at, client)
SELECT state, provider_id, nonce, code_verifier, created_at, expires_at, consumed_at, client
FROM login_transactions_backup;

DROP TABLE login_transactions_backup;

CREATE TABLE pending_signups_backup AS SELECT * FROM pending_signups;

DROP TABLE pending_signups;

CREATE TABLE pending_signups (
  code_hash TEXT PRIMARY KEY,
  issuer TEXT NOT NULL,
  subject TEXT NOT NULL,
  email TEXT NOT NULL,
  client TEXT NOT NULL CHECK (client IN ('web', 'ios', 'android')),
  created_at TEXT NOT NULL,
  expires_at TEXT NOT NULL,
  consumed_at TEXT
);

INSERT INTO pending_signups (code_hash, issuer, subject, email, client, created_at, expires_at,
  consumed_at)
SELECT code_hash, issuer, subject, email, client, created_at, expires_at, consumed_at
FROM pending_signups_backup;

DROP TABLE pending_signups_backup;

-- The exchange answers by the client that started the login: ios keeps its ft_ token, android gets
-- an stk_v1_ key. Codes written before this migration came from the iOS app.
ALTER TABLE login_handoffs ADD COLUMN client TEXT NOT NULL DEFAULT 'ios'
  CHECK (client IN ('ios', 'android'));

-- Legacy account takeover (ADR-015). While OIDC_LEGACY_LINK_ISSUER is set, a first login without a
-- matching legacy account waits here until the user confirms a new account. The browser holds the
-- code in the ft_signup cookie; only its SHA-256 hash is stored. Five minutes, single use.
CREATE TABLE pending_signups (
  code_hash TEXT PRIMARY KEY,
  issuer TEXT NOT NULL,
  subject TEXT NOT NULL,
  email TEXT NOT NULL,
  client TEXT NOT NULL CHECK (client IN ('web', 'ios')),
  created_at TEXT NOT NULL,
  expires_at TEXT NOT NULL,
  consumed_at TEXT
);

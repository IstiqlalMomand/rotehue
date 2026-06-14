/*
 * RotaHue — V10: the credential lifecycle + single-use auth-token spine (Account spec Parts 1, 3, 6).
 *
 * Two new ideas land here, both prerequisites for invitation onboarding and password reset:
 *
 *  1. An account now has a credential STATUS distinct from whether it is enabled (`active`):
 *       • INVITED — created by a manager but has no password yet; cannot sign in.
 *       • ACTIVE  — has set a password; the normal state.
 *     `active` stays the manager's on/off switch (deactivation); `status` is the credential's own
 *     lifecycle. Sign-in requires BOTH (active = true AND status = ACTIVE) — enforced in
 *     AppUserPrincipal. Because an INVITED user has no password, `password_hash` becomes nullable;
 *     every existing seeded user already has a hash and defaults to ACTIVE, so behaviour is
 *     unchanged for them.
 *
 *  2. An `auth_token` table backs both the invite link and the reset link. The raw token is a
 *     cryptographically-random secret mailed to the user; we persist ONLY its SHA-256 hash (Part 6:
 *     secrets are never stored or logged in the clear). A token is single-use (used_at) and
 *     time-limited (expires_at); issuing a fresh token of the same purpose supersedes any
 *     outstanding one (the partial index makes "the user's live tokens" a cheap lookup).
 */

-- 1. Credential status -----------------------------------------------------------------------
ALTER TABLE app_user ADD COLUMN status varchar(16) NOT NULL DEFAULT 'ACTIVE'
    CHECK (status IN ('INVITED', 'ACTIVE'));

-- An invited account holds no password until it is set via the invite link.
ALTER TABLE app_user ALTER COLUMN password_hash DROP NOT NULL;

-- 2. Single-use, time-limited auth tokens (invite + reset) -----------------------------------
CREATE TABLE auth_token (
    id          uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    user_id     uuid NOT NULL REFERENCES app_user(id) ON DELETE CASCADE,
    token_hash  varchar(64) NOT NULL UNIQUE,    -- SHA-256 hex of the random token; raw token never stored (§Part 6)
    purpose     varchar(16) NOT NULL CHECK (purpose IN ('INVITE', 'RESET')),
    expires_at  timestamptz NOT NULL,
    used_at     timestamptz,                    -- set the moment it is consumed; single-use
    created_at  timestamptz NOT NULL DEFAULT now()
);

-- "Live (unused) tokens for this user of this purpose" — the lookup used to supersede an
-- outstanding token when a new one is issued, and to count active tokens for rate-limiting.
CREATE INDEX idx_auth_token_live ON auth_token (user_id, purpose) WHERE used_at IS NULL;

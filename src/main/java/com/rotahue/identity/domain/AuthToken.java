/*
 * RotaHue — a single-use, time-limited authentication token (Account spec Parts 1, 3, 6).
 *
 * Backs both the invite link and the reset link. The raw token is a cryptographically-random
 * secret mailed to the user; this row stores ONLY its SHA-256 hash, so a database leak never
 * yields a usable link (Part 6: secrets are never persisted in the clear). A token is consumed
 * exactly once ({@code usedAt}) and expires on a deadline ({@code expiresAt}); issuing a new
 * token of the same purpose supersedes any outstanding one. The hashing and random generation
 * live in the AuthTokens service — this entity only records state and guards its transitions.
 */
package com.rotahue.identity.domain;

import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/**
 * One issued auth token: who it belongs to, what it authorises, when it dies, and whether it
 * has been spent.
 */
@Entity
@Table(name = "auth_token")
public class AuthToken {

	@Id
	private UUID id;

	/** The account this token lets through (raw FK; same-module User, kept by id for simplicity). */
	@Column(name = "user_id", nullable = false)
	private UUID userId;

	/** SHA-256 hex of the raw token (64 hex chars); the raw value is never stored (§Part 6). */
	@Column(name = "token_hash", nullable = false, unique = true, length = 64)
	private String tokenHash;

	@Enumerated(EnumType.STRING)
	@Column(nullable = false, length = 16)
	private TokenPurpose purpose;

	@Column(name = "expires_at", nullable = false)
	private Instant expiresAt;

	/** When the token was consumed; {@code null} while still spendable. Enforces single use. */
	@Column(name = "used_at")
	private Instant usedAt;

	@Column(name = "created_at", nullable = false)
	private Instant createdAt;

	/** Required by JPA. */
	protected AuthToken() {
	}

	/**
	 * Mints a fresh, unused token.
	 *
	 * @param id        the primary key (assigned by the app)
	 * @param userId    the account it belongs to
	 * @param tokenHash the SHA-256 hex of the raw secret
	 * @param purpose   invite or reset
	 * @param now       the issue instant
	 * @param ttl       how long the token stays valid from {@code now}
	 * @return a new, live token
	 */
	public static AuthToken issue(UUID id, UUID userId, String tokenHash, TokenPurpose purpose, Instant now,
			Duration ttl) {
		AuthToken t = new AuthToken();
		t.id = id;
		t.userId = userId;
		t.tokenHash = tokenHash;
		t.purpose = purpose;
		t.createdAt = now;
		t.expiresAt = now.plus(ttl);
		return t;
	}

	/**
	 * @param now the current instant
	 * @return whether this token is still spendable: not yet used and not yet expired
	 */
	public boolean isLive(Instant now) {
		return usedAt == null && now.isBefore(expiresAt);
	}

	/** Marks the token spent. Single-use: callers must guard against a second consume. */
	public void markUsed(Instant now) {
		this.usedAt = now;
	}

	public UUID getId() {
		return id;
	}

	public UUID getUserId() {
		return userId;
	}

	public TokenPurpose getPurpose() {
		return purpose;
	}

	public Instant getExpiresAt() {
		return expiresAt;
	}

	public Instant getUsedAt() {
		return usedAt;
	}
}

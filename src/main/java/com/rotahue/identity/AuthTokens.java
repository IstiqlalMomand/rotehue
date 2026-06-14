/*
 * RotaHue — the auth-token mechanism (Account spec Parts 1, 3, 6).
 *
 * The security spine shared by invitation onboarding and password reset. It mints
 * cryptographically-random, single-use, time-limited tokens and verifies them, while persisting
 * only their hashes. The three guarantees, and where each lives:
 *
 *   • Unguessable — 256 bits from {@link SecureRandom}, URL-safe Base64 (≈43 chars). (issue)
 *   • Never stored in the clear — only the SHA-256 hash is saved; a presented token is hashed and
 *     matched by hash, so a database leak yields nothing usable (Part 6). (issue/validate/consume)
 *   • Single-use + time-limited + superseded — used_at and expires_at, plus a guarded update so a
 *     concurrent double-submit can spend a token only once. (consume/issue)
 *
 * This is a pure mechanism: it does NOT send email and does NOT audit. The caller (UserAdmin for
 * invites, the reset flow for resets) owns delivery and the security audit entry, so this stays a
 * small, well-tested primitive. TTLs are policy and live here, keyed by purpose.
 */
package com.rotahue.identity;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.HexFormat;
import java.util.Optional;
import java.util.UUID;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.rotahue.identity.domain.AuthToken;
import com.rotahue.identity.domain.AuthTokenRepository;
import com.rotahue.identity.domain.TokenPurpose;

/**
 * Issues and verifies single-use authentication tokens for invitation and reset links.
 */
@Service
public class AuthTokens {

	/** An invite link is generous — onboarding can take days. */
	private static final Duration INVITE_TTL = Duration.ofDays(7);
	/** A reset link is deliberately short-lived (Part 6). */
	private static final Duration RESET_TTL = Duration.ofHours(2);

	/** 256 bits of entropy — far beyond brute-force, and the hash lookup is exact-match anyway. */
	private static final int TOKEN_BYTES = 32;

	private final AuthTokenRepository tokens;
	private final Clock clock;
	private final SecureRandom random = new SecureRandom();
	private final Base64.Encoder urlEncoder = Base64.getUrlEncoder().withoutPadding();

	public AuthTokens(AuthTokenRepository tokens, Clock clock) {
		this.tokens = tokens;
		this.clock = clock;
	}

	/**
	 * The opaque secret a verified token presents back to the caller, never leaving the token tables
	 * with its raw value.
	 *
	 * @param userId  the account the token belongs to
	 * @param purpose why it was issued
	 */
	public record TokenInfo(UUID userId, TokenPurpose purpose) {
	}

	/**
	 * Issues a fresh token for a user, first retiring any outstanding token of the same purpose so
	 * only the newest link works. Returns the RAW token — the only moment its plaintext exists — for
	 * the caller to place in an email link; only its hash is stored.
	 *
	 * @param userId  the account to issue for
	 * @param purpose invite or reset (determines the lifetime)
	 * @return the raw, URL-safe token to embed in the link
	 */
	@Transactional
	public String issue(UUID userId, TokenPurpose purpose) {
		Instant now = clock.instant();
		tokens.supersedeLive(userId, purpose, now);

		String rawToken = randomToken();
		Duration ttl = (purpose == TokenPurpose.INVITE) ? INVITE_TTL : RESET_TTL;
		tokens.save(AuthToken.issue(UUID.randomUUID(), userId, hash(rawToken), purpose, now, ttl));
		return rawToken;
	}

	/**
	 * Checks a presented token WITHOUT spending it — used to decide whether to show the set-password
	 * form. Read-only; a second call returns the same answer.
	 *
	 * @param rawToken the token from the link
	 * @return who/what it authorises, if it is live (exists, unused, unexpired); otherwise empty
	 */
	@Transactional(readOnly = true)
	public Optional<TokenInfo> validate(String rawToken) {
		Instant now = clock.instant();
		return tokens.findByTokenHash(hash(rawToken))
				.filter(t -> t.isLive(now))
				.map(t -> new TokenInfo(t.getUserId(), t.getPurpose()));
	}

	/**
	 * Spends a presented token, atomically and at most once. Returns the owning user only if THIS
	 * call is the one that marked it used — a concurrent double-submit yields empty for the loser.
	 *
	 * @param rawToken the token from the link
	 * @return the account it belonged to, if successfully consumed; otherwise empty
	 */
	@Transactional
	public Optional<TokenInfo> consume(String rawToken) {
		Instant now = clock.instant();
		return tokens.findByTokenHash(hash(rawToken))
				.filter(t -> t.isLive(now))
				// The guarded update is the real single-use gate: only one caller flips used_at.
				.filter(t -> tokens.markUsed(t.getId(), now) == 1)
				.map(t -> new TokenInfo(t.getUserId(), t.getPurpose()));
	}

	/** 256 random bits as a URL-safe, unpadded Base64 string — safe to drop straight into a link. */
	private String randomToken() {
		byte[] bytes = new byte[TOKEN_BYTES];
		random.nextBytes(bytes);
		return urlEncoder.encodeToString(bytes);
	}

	/** SHA-256 hex of the raw token; this — never the raw value — is what we store and look up. */
	private static String hash(String rawToken) {
		try {
			byte[] digest = MessageDigest.getInstance("SHA-256")
					.digest(rawToken.getBytes(StandardCharsets.UTF_8));
			return HexFormat.of().formatHex(digest);
		} catch (NoSuchAlgorithmException e) {
			// SHA-256 is mandated by the JDK; its absence is not a recoverable runtime condition.
			throw new IllegalStateException("SHA-256 unavailable", e);
		}
	}
}

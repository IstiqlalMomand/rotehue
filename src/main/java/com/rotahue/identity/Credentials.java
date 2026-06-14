/*
 * RotaHue — setting a password from an invite or reset link (Account spec Parts 1, 3, 6).
 *
 * The one place a password is established from a token, shared by onboarding and recovery. It
 * sequences the steps so the security properties hold and the UX stays forgiving:
 *
 *   1. Verify the link is live (read-only) — a dead link is reported before anything else.
 *   2. Run the candidate through the {@link PasswordPolicy} — a weak password is rejected WITHOUT
 *      spending the token, so the same link can be retried.
 *   3. Consume the token (single-use, guarded), hash the new password, and flip the account to
 *      ACTIVE — all inside one transaction, so the password and the token's consumption commit
 *      together or not at all.
 *   4. Audit PASSWORD_SET (actor = the user themselves; the raw password is never recorded, §Part 6).
 *
 * Returns a small outcome the controller branches on, rather than throwing for the ordinary
 * "bad link" / "weak password" cases — those are expected user states, not server errors.
 */
package com.rotahue.identity;

import java.util.List;
import java.util.Optional;
import java.util.Map;
import java.util.UUID;

import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.rotahue.audit.AuditService;
import com.rotahue.identity.AuthTokens.TokenInfo;
import com.rotahue.identity.domain.User;
import com.rotahue.identity.domain.UserRepository;

/**
 * Establishes an account password from a one-time invite or reset token.
 */
@Service
public class Credentials {

	private final AuthTokens authTokens;
	private final PasswordPolicy passwordPolicy;
	private final UserRepository users;
	private final PasswordEncoder passwordEncoder;
	private final AuditService audit;
	private final SessionManager sessionManager;

	public Credentials(AuthTokens authTokens, PasswordPolicy passwordPolicy, UserRepository users,
			PasswordEncoder passwordEncoder, AuditService audit, SessionManager sessionManager) {
		this.authTokens = authTokens;
		this.passwordPolicy = passwordPolicy;
		this.users = users;
		this.passwordEncoder = passwordEncoder;
		this.audit = audit;
		this.sessionManager = sessionManager;
	}

	/** Why a set-password attempt ended the way it did. */
	public enum Status {
		/** The password was set and the account is now ACTIVE. */
		SUCCESS,
		/** The link was missing, expired, or already used. */
		INVALID_TOKEN,
		/** The link was fine but the chosen password failed policy. */
		WEAK_PASSWORD
	}

	/**
	 * The result of a set-password attempt.
	 *
	 * @param status   the outcome
	 * @param problems policy problems to show, when {@code status == WEAK_PASSWORD}; else empty
	 */
	public record SetPasswordOutcome(Status status, List<String> problems) {

		static SetPasswordOutcome success() {
			return new SetPasswordOutcome(Status.SUCCESS, List.of());
		}

		static SetPasswordOutcome invalidToken() {
			return new SetPasswordOutcome(Status.INVALID_TOKEN, List.of());
		}

		static SetPasswordOutcome weak(List<String> problems) {
			return new SetPasswordOutcome(Status.WEAK_PASSWORD, problems);
		}

		/** @return whether the password was set */
		public boolean ok() {
			return status == Status.SUCCESS;
		}
	}

	/**
	 * Sets an account's password from a one-time token (invite or reset). See the class note for the
	 * ordering guarantees.
	 *
	 * @param rawToken    the token from the link
	 * @param newPassword the candidate plaintext password
	 * @return the outcome the controller renders
	 */
	@Transactional
	public SetPasswordOutcome setPassword(String rawToken, String newPassword) {
		// 1. Dead link? Say so before touching anything (read-only check).
		if (authTokens.validate(rawToken).isEmpty()) {
			return SetPasswordOutcome.invalidToken();
		}

		// 2. Weak password? Reject WITHOUT spending the token, so the link can be retried.
		List<String> problems = passwordPolicy.violations(newPassword);
		if (!problems.isEmpty()) {
			return SetPasswordOutcome.weak(problems);
		}

		// 3. Spend the token (single-use, guarded); a lost race here means it was just used elsewhere.
		Optional<TokenInfo> consumed = authTokens.consume(rawToken);
		if (consumed.isEmpty()) {
			return SetPasswordOutcome.invalidToken();
		}
		TokenInfo token = consumed.get();

		User user = users.findById(token.userId()).orElse(null);
		if (user == null) {
			// The token referenced a user that no longer exists — treat as a dead link.
			return SetPasswordOutcome.invalidToken();
		}
		user.setPasswordHash(passwordEncoder.encode(newPassword));
		user.setStatus(AccountStatus.ACTIVE); // INVITED → ACTIVE on first set; a no-op on reset

		// 4. Record the security event — who and when, never the secret (§Part 6).
		audit.record(user.getId(), "PASSWORD_SET", "User", user.getId(),
				Map.of("via", token.purpose().name()));

		// 5. End any existing sessions: a reset must invalidate sessions the user (or an attacker)
		// holds elsewhere (decision #2). For an invite there are none yet, so this is a no-op.
		sessionManager.signOutAll(user.getId());

		return SetPasswordOutcome.success();
	}
}

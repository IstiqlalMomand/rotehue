/*
 * RotaHue — changing your own password while signed in (Account spec Part 2).
 *
 * Distinct from the token flows (invite/reset): here the user is already authenticated and proves
 * intent by re-entering their CURRENT password. The new password must satisfy the same
 * {@link PasswordPolicy} and must differ from the current one. The current password is verified
 * against the stored BCrypt hash; neither password is ever logged (§Part 6), and the change is
 * audited (PASSWORD_CHANGED — who + when, no secret). Returns a small outcome the controller turns
 * into a flash message, rather than throwing for the ordinary "wrong current" / "weak new" cases.
 *
 * Locked decision #2 — a password change should sign out the user's OTHER sessions. That requires
 * the session registry introduced in Account Step 5; this method changes the credential, and the
 * global sign-out is wired on top there. The acting session stays valid (the user just re-authed).
 */
package com.rotahue.identity;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.rotahue.audit.AuditService;
import com.rotahue.identity.domain.User;
import com.rotahue.identity.domain.UserRepository;
import com.rotahue.shared.error.NotFoundException;

/**
 * Changes the signed-in user's own password.
 */
@Service
public class ChangePassword {

	private final UserRepository users;
	private final PasswordPolicy passwordPolicy;
	private final PasswordEncoder passwordEncoder;
	private final AuditService audit;

	public ChangePassword(UserRepository users, PasswordPolicy passwordPolicy, PasswordEncoder passwordEncoder,
			AuditService audit) {
		this.users = users;
		this.passwordPolicy = passwordPolicy;
		this.passwordEncoder = passwordEncoder;
		this.audit = audit;
	}

	/** Why a change attempt ended the way it did. */
	public enum Status {
		/** The password was changed. */
		SUCCESS,
		/** The supplied current password did not match. */
		WRONG_CURRENT,
		/** The new password failed policy or matched the current one. */
		INVALID_NEW
	}

	/**
	 * The result of a change attempt.
	 *
	 * @param status   the outcome
	 * @param problems messages to show when {@code status == INVALID_NEW}; else empty
	 */
	public record ChangeOutcome(Status status, List<String> problems) {

		static ChangeOutcome success() {
			return new ChangeOutcome(Status.SUCCESS, List.of());
		}

		static ChangeOutcome wrongCurrent() {
			return new ChangeOutcome(Status.WRONG_CURRENT, List.of());
		}

		static ChangeOutcome invalid(List<String> problems) {
			return new ChangeOutcome(Status.INVALID_NEW, problems);
		}
	}

	/**
	 * Changes the user's password after verifying the current one and the new one's policy.
	 *
	 * @param userId          the signed-in user
	 * @param currentPassword the user's current password (proof of intent)
	 * @param newPassword     the desired new password
	 * @return the outcome the controller renders
	 */
	@Transactional
	public ChangeOutcome change(UUID userId, String currentPassword, String newPassword) {
		User user = users.findById(userId)
				.orElseThrow(() -> new NotFoundException("User " + userId + " not found"));

		// Prove intent: the current password must verify against the stored hash.
		if (currentPassword == null || user.getPasswordHash() == null
				|| !passwordEncoder.matches(currentPassword, user.getPasswordHash())) {
			return ChangeOutcome.wrongCurrent();
		}

		// Enforce policy, and require a genuine change.
		List<String> problems = new ArrayList<>(passwordPolicy.violations(newPassword));
		if (problems.isEmpty() && passwordEncoder.matches(newPassword, user.getPasswordHash())) {
			problems.add("Your new password must be different from your current one.");
		}
		if (!problems.isEmpty()) {
			return ChangeOutcome.invalid(problems);
		}

		user.setPasswordHash(passwordEncoder.encode(newPassword));
		audit.record(userId, "PASSWORD_CHANGED", "User", userId, Map.of());
		return ChangeOutcome.success();
	}
}

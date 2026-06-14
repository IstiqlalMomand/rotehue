/*
 * RotaHue — forgot-password request handling (Account spec Part 3 + the anti-enumeration NFR, Part 6).
 *
 * Turns "I forgot my password" into a reset link, WITHOUT ever revealing whether an email is
 * registered. The method returns void and the controller always shows the same neutral message;
 * a link is actually issued only when the email maps to a real, active, already-onboarded account.
 * An INVITED account is intentionally skipped — it completes onboarding through its invite link,
 * not a reset — and a deactivated account gets nothing. When a link IS issued, the request is
 * audited (who + when, no secret); unknown emails leave no trace, so the audit log can't be used
 * to enumerate accounts either. Rate-limiting lives in the controller (it has the request/IP).
 */
package com.rotahue.identity;

import java.util.Map;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.rotahue.audit.AuditService;
import com.rotahue.identity.domain.TokenPurpose;
import com.rotahue.identity.domain.UserRepository;
import com.rotahue.identity.infrastructure.AccountLinks;
import com.rotahue.identity.infrastructure.AccountMailer;

/**
 * Issues password-reset links in response to forgot-password requests.
 */
@Service
public class PasswordReset {

	private final UserRepository users;
	private final AuthTokens authTokens;
	private final AccountMailer mailer;
	private final AccountLinks links;
	private final AuditService audit;

	public PasswordReset(UserRepository users, AuthTokens authTokens, AccountMailer mailer, AccountLinks links,
			AuditService audit) {
		this.users = users;
		this.authTokens = authTokens;
		this.mailer = mailer;
		this.links = links;
		this.audit = audit;
	}

	/**
	 * Sends a reset link if (and only if) the email belongs to an active, onboarded account.
	 * Always returns normally — the caller shows an identical response regardless (anti-enumeration).
	 *
	 * @param email the address entered on the forgot-password form
	 */
	@Transactional
	public void requestReset(String email) {
		if (email == null || email.isBlank()) {
			return;
		}
		users.findByEmail(email.strip()).ifPresent(user -> {
			// Only a live, already-onboarded account can reset; invited/deactivated accounts get nothing.
			if (user.isActive() && user.getStatus() == AccountStatus.ACTIVE) {
				String rawToken = authTokens.issue(user.getId(), TokenPurpose.RESET);
				mailer.sendPasswordReset(user.getEmail(), user.getFullName(), links.setPassword(rawToken));
				audit.record(user.getId(), "PASSWORD_RESET_REQUESTED", "User", user.getId(), Map.of());
			}
		});
	}
}

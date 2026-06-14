/*
 * RotaHue — account email port (Account spec Parts 1 & 3).
 *
 * The seam for the transactional security emails identity sends about an account: the invitation
 * link (onboarding) and, from Step 3, the password-reset link. It is deliberately SEPARATE from
 * the notifications outbox: those emails carry a raw, single-use token, which must never be
 * persisted (§Part 6), so they are sent synchronously and the secret stays inside the identity
 * module rather than being written to the notification table. Swapping the dev logging adapter for
 * real SMTP / a transactional email API is implementing this one interface.
 */
package com.rotahue.identity.infrastructure;

/**
 * Sends account-related security emails (invitation and password reset).
 */
public interface AccountMailer {

	/**
	 * Emails a freshly-invited person the link that lets them set their first password.
	 *
	 * @param email    the recipient's address
	 * @param fullName the recipient's display name (for the greeting)
	 * @param link     the absolute set-password URL, including the one-time token
	 */
	void sendInvitation(String email, String fullName, String link);

	/**
	 * Emails an existing account the link that lets them choose a new password (Part 3).
	 *
	 * @param email    the recipient's address
	 * @param fullName the recipient's display name (for the greeting)
	 * @param link     the absolute set-password URL, including the one-time reset token
	 */
	void sendPasswordReset(String email, String fullName, String link);
}

/*
 * RotaHue — dev account mailer.
 *
 * The default {@link AccountMailer}: it logs the link instead of contacting a real provider, so a
 * developer can copy the invite / reset URL straight from the console to complete the flow without
 * an SMTP server (mirrors LoggingNotificationSender). A real SMTP / transactional-email adapter
 * drops in behind the same port. The raw token IS the link here, so this output is sensitive — it
 * is acceptable in a local log, never in production, where a real mailer replaces this bean.
 */
package com.rotahue.identity.infrastructure;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * Logs account emails (no external provider).
 */
@Component
class LoggingAccountMailer implements AccountMailer {

	private static final Logger log = LoggerFactory.getLogger(LoggingAccountMailer.class);

	@Override
	public void sendInvitation(String email, String fullName, String link) {
		log.info("[account-email] INVITE to {} ({}) — set your password: {}", email, fullName, link);
	}

	@Override
	public void sendPasswordReset(String email, String fullName, String link) {
		log.info("[account-email] RESET to {} ({}) — choose a new password: {}", email, fullName, link);
	}
}

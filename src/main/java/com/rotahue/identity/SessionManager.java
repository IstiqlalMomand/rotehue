/*
 * RotaHue — session sign-out helper (Account spec Part 5 + Part 6, locked decisions #2 & #3).
 *
 * Part of identity's PUBLIC API (the org web layer calls it after a manager email change, and the
 * account page calls it for "sign out other devices"). Wraps Spring Security's {@link SessionRegistry}
 * (populated by the session-management config in SecurityConfig) to expire a user's active sessions:
 *   • signOutAll      — kill every session for a user (password reset, or a manager changing their
 *                       login email, so they must sign in afresh with the new credentials);
 *   • signOutOthers   — kill all but the caller's current session (a password change, or the
 *                       "sign out other devices" action) so the acting session stays put.
 *
 * Expiry is a flag on the SessionInformation; Spring Security's ConcurrentSessionFilter invalidates
 * the session and redirects on its next request. Because two logins create two distinct principal
 * instances in the registry, the scan matches by user id across ALL principals rather than looking
 * up one. In-memory and per-instance, like the rate limiter — a multi-instance deployment would
 * back this with Spring Session.
 */
package com.rotahue.identity;

import java.util.UUID;

import org.springframework.security.core.session.SessionInformation;
import org.springframework.security.core.session.SessionRegistry;
import org.springframework.stereotype.Component;

import com.rotahue.identity.infrastructure.AppUserPrincipal;

/**
 * Expires a user's server-side sessions.
 */
@Component
public class SessionManager {

	private final SessionRegistry sessionRegistry;

	public SessionManager(SessionRegistry sessionRegistry) {
		this.sessionRegistry = sessionRegistry;
	}

	/**
	 * Expires every active session belonging to the user.
	 *
	 * @param userId the user whose sessions to end
	 */
	public void signOutAll(UUID userId) {
		expire(userId, null);
	}

	/**
	 * Expires the user's sessions except one — used to keep the acting session alive while ending
	 * the rest.
	 *
	 * @param userId        the user whose sessions to end
	 * @param keepSessionId the session id to spare
	 */
	public void signOutOthers(UUID userId, String keepSessionId) {
		expire(userId, keepSessionId);
	}

	private void expire(UUID userId, String keepSessionId) {
		for (Object principal : sessionRegistry.getAllPrincipals()) {
			if (principal instanceof AppUserPrincipal user && user.id().equals(userId)) {
				for (SessionInformation session : sessionRegistry.getAllSessions(principal, false)) {
					if (keepSessionId == null || !session.getSessionId().equals(keepSessionId)) {
						session.expireNow();
					}
				}
			}
		}
	}
}

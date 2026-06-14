/*
 * RotaHue — accessor for the authenticated principal.
 *
 * Part of the identity module's PUBLIC API. Every other module uses it to learn who is
 * acting — their id (for ownership checks) and their store id (so all queries stay
 * scoped to one store, the cross-store isolation rule of §3.9). It exposes only plain
 * values (UUIDs, Role), never the internal Spring Security principal type, so the
 * authentication mechanism stays an identity-module detail.
 */
package com.rotahue.identity;

import java.util.UUID;

import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;

import com.rotahue.identity.infrastructure.AppUserPrincipal;
import com.rotahue.shared.error.ForbiddenException;

/**
 * Reads the currently authenticated user from the Spring Security context.
 *
 * <p>Behind a secured endpoint the principal is always present; the accessors therefore
 * throw {@link ForbiddenException} rather than returning {@code null} if no authenticated
 * user is found (a programming error, not an expected flow).
 */
@Component
public class CurrentUser {

	private AppUserPrincipal require() {
		Authentication auth = SecurityContextHolder.getContext().getAuthentication();
		if (auth != null && auth.getPrincipal() instanceof AppUserPrincipal principal) {
			return principal;
		}
		throw new ForbiddenException("No authenticated user in the security context.");
	}

	/**
	 * @return {@code true} if a RotaHue user is authenticated — safe to call on public
	 *         pages (e.g. the global shell model advice) where no principal may exist
	 */
	public boolean isAuthenticated() {
		Authentication auth = SecurityContextHolder.getContext().getAuthentication();
		return auth != null && auth.getPrincipal() instanceof AppUserPrincipal;
	}

	/** @return the acting user's id (matches the {@code employee_id} on their resources) */
	public UUID id() {
		return require().id();
	}

	/** @return the store the acting user belongs to; every query must be scoped to it (§3.9) */
	public UUID storeId() {
		return require().storeId();
	}

	/** @return the acting user's role */
	public Role role() {
		return require().role();
	}

	/** @return {@code true} if the acting user is a manager (the only personnel-admin role) */
	public boolean isManager() {
		return role() == Role.MANAGER;
	}

	/**
	 * @return {@code true} if the acting user holds an OPERATIONAL role — a manager or an
	 *         assistant manager. Operational users run the schedule: view the team grid, approve
	 *         employee requests, generate/edit/publish, set staffing &amp; closures, approve
	 *         coverage. Personnel administration stays manager-only (rotahue-roles-final §B).
	 */
	public boolean isOperational() {
		Role r = role();
		return r == Role.MANAGER || r == Role.ASSISTANT_MANAGER;
	}

	/** @return {@code true} if the acting user is a working/schedulable staff member, any role (§A) */
	public boolean isSchedulable() {
		return require().schedulable();
	}

	/** @return the acting user's display name */
	public String fullName() {
		return require().fullName();
	}

	/** @return the acting user's email (their login username) */
	public String email() {
		return require().getUsername();
	}
}

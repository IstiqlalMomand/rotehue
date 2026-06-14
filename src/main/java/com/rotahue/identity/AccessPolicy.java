/*
 * RotaHue — the ownership half of the authorization guard (HLD §3.9).
 *
 * Part of the identity module's PUBLIC API; every module that exposes employee-scoped
 * resources calls it. The ROLE half of the guard lives in Spring Security request
 * matchers / @PreAuthorize (SecurityConfig); this class enforces the second check:
 * an employee may act only on their OWN records, while a manager may act on any record
 * in their store. Cross-store access cannot arise because every query is already scoped
 * by store_id, so the manager bypass here is safe.
 */
package com.rotahue.identity;

import java.util.UUID;

import org.springframework.stereotype.Component;

import com.rotahue.shared.error.ForbiddenException;

/**
 * Resource-ownership checks for employee-scoped data.
 */
@Component
public class AccessPolicy {

	private final CurrentUser currentUser;

	public AccessPolicy(CurrentUser currentUser) {
		this.currentUser = currentUser;
	}

	/**
	 * @param resourceOwnerId the {@code employee_id} the resource belongs to
	 * @return {@code true} if the acting user is that employee, or any operational user
	 *         (manager or assistant manager) acting within their store (rotahue-roles-final §B)
	 */
	public boolean canActOn(UUID resourceOwnerId) {
		return currentUser.isOperational() || currentUser.id().equals(resourceOwnerId);
	}

	/**
	 * Enforces {@link #canActOn(UUID)}, throwing if the acting user is not permitted.
	 *
	 * @param resourceOwnerId the {@code employee_id} the resource belongs to
	 * @throws ForbiddenException if an employee targets someone else's resource
	 */
	public void requireCanActOn(UUID resourceOwnerId) {
		if (!canActOn(resourceOwnerId)) {
			throw new ForbiddenException("You may only act on your own records.");
		}
	}
}

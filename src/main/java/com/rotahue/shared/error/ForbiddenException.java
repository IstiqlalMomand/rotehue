/*
 * RotaHue — "not allowed for this resource" (→ HTTP 403). See DomainException.
 *
 * Thrown by the ownership half of the authorization guard (HLD §3.9) — e.g. an
 * employee trying to act on another employee's availability. Framework-level
 * authentication/authorization (unauthenticated, missing role) is left to Spring
 * Security; this covers the domain ownership check.
 */
package com.rotahue.shared.error;

/**
 * Thrown when an authenticated caller may not act on the targeted resource.
 */
public class ForbiddenException extends DomainException {

	/**
	 * @param message human-readable description of why access was denied
	 */
	public ForbiddenException(String message) {
		super(Type.FORBIDDEN, message);
	}
}

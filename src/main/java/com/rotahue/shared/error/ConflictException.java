/*
 * RotaHue — "conflicts with current state" (→ HTTP 409). See DomainException.
 *
 * Used for optimistic-lock losers, attempts to act on a row in the wrong state (e.g.
 * filling an already-FILLED shift), and other clashes with existing data (§2.4.4, §3.7).
 */
package com.rotahue.shared.error;

/**
 * Thrown when an action conflicts with the current persisted state.
 */
public class ConflictException extends DomainException {

	/**
	 * @param message human-readable description of the conflict
	 */
	public ConflictException(String message) {
		super(Type.CONFLICT, message);
	}
}

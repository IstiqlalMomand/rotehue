/*
 * RotaHue — "resource not found" (→ HTTP 404). See DomainException.
 */
package com.rotahue.shared.error;

/**
 * Thrown when a referenced entity (store, submission, shift, …) does not exist.
 */
public class NotFoundException extends DomainException {

	/**
	 * @param message human-readable description, e.g. {@code "Schedule 2026-07 not found"}
	 */
	public NotFoundException(String message) {
		super(Type.NOT_FOUND, message);
	}
}

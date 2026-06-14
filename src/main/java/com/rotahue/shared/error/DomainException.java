/*
 * RotaHue — base class for expected, domain-level failures.
 *
 * Modules throw these from their application/domain layers to signal an outcome the
 * caller should handle (not a bug). Each carries a semantic {@link Type} — never an
 * HTTP status — so the domain stays free of web concerns (hexagonal layering, HLD
 * §3.1); the web-layer GlobalExceptionHandler maps Type → HTTP status in one place
 * (the "uniform error shape" of §1.6).
 */
package com.rotahue.shared.error;

/**
 * Root of the application's expected exception hierarchy.
 */
public abstract class DomainException extends RuntimeException {

	/** The four error categories the design distinguishes (HLD §1.6). */
	public enum Type {
		/** Resource does not exist → 404. */
		NOT_FOUND,
		/** Clashes with current state: stale write, duplicate, overlap → 409. */
		CONFLICT,
		/** Caller lacks permission for this resource → 403. */
		FORBIDDEN,
		/** Input is well-formed but violates a business rule → 422. */
		BUSINESS_RULE
	}

	private final Type type;

	protected DomainException(Type type, String message) {
		super(message);
		this.type = type;
	}

	/** @return the semantic category used to derive the HTTP status */
	public Type type() {
		return type;
	}
}

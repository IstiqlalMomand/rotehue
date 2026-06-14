/*
 * RotaHue — "violates a business rule" (→ HTTP 422). See DomainException.
 *
 * For well-formed input that breaks a domain rule rather than a data conflict — e.g.
 * submitting after the month's window has closed (UC1 ext 4a), exceeding the 33-day /
 * 14-consecutive-day holiday limits (UC3), or a shift time outside [min,max] hours
 * (UC7 ext 4a).
 */
package com.rotahue.shared.error;

/**
 * Thrown when an operation is syntactically valid but breaks a configured business rule.
 */
public class BusinessRuleException extends DomainException {

	/**
	 * @param message human-readable, user-facing explanation of the rule that was broken
	 */
	public BusinessRuleException(String message) {
		super(Type.BUSINESS_RULE, message);
	}
}

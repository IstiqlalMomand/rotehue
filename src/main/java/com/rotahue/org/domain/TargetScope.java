/*
 * RotaHue — staffing-target scope.
 *
 * A staffing target is either a recurring weekday pattern or a one-off date override;
 * date overrides take precedence when resolving the required headcount for a day (§3.2.2).
 */
package com.rotahue.org.domain;

/**
 * Whether a {@link StaffingTarget} applies to a weekday-of-week or to a specific date.
 */
public enum TargetScope {

	/** Recurring requirement for a day of the week (0=Monday .. 6=Sunday). */
	WEEKDAY_PATTERN,

	/** One-off requirement for a single date; overrides the pattern that day. */
	DATE_OVERRIDE
}

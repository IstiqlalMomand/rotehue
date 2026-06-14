/*
 * RotaHue — holiday request lifecycle states (HLD §2.6).
 *
 * Same shape as availability: a request is submitted as PENDING and the manager APPROVES
 * (→ 🟦 global block) or REJECTS it. DRAFT exists in the schema for parity but the planner
 * submits straight to PENDING (UC3).
 */
package com.rotahue.holiday.domain;

/**
 * The states a holiday request can be in.
 */
public enum HolidayStatus {

	/** Reserved for a not-yet-submitted request (unused by the current planner flow). */
	DRAFT,

	/** Submitted, awaiting the manager's decision. */
	PENDING,

	/** Approved — these dates are now 🟦 global blocks across all future schedules (UC4). */
	APPROVED,

	/** Rejected — no blocks created. */
	REJECTED
}

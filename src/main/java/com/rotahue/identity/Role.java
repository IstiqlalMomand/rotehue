/*
 * RotaHue — user role.
 *
 * Part of the identity module's PUBLIC API (top-level package), because other modules scope
 * behaviour by role. There are three roles (rotahue-roles-final): an EMPLOYEE self-serves; a
 * MANAGER additionally runs the schedule AND administers people; an ASSISTANT_MANAGER is a
 * deputy with the manager's OPERATIONAL powers (schedule, approvals, coverage) but NOT personnel
 * administration and not self/peer time-off approval. Any role may additionally be "schedulable"
 * (a separate per-user flag), independent of role.
 */
package com.rotahue.identity;

/**
 * The three roles RotaHue distinguishes.
 */
public enum Role {

	/** Runs the schedule, approves requests, AND administers people (the only personnel-admin role). */
	MANAGER,

	/** Deputy: the manager's operational powers (schedule/approve/coverage), but no personnel admin. */
	ASSISTANT_MANAGER,

	/** Submits availability/holiday, reports sick, volunteers for open shifts. */
	EMPLOYEE
}

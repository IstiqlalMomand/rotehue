/*
 * RotaHue — shift lifecycle (HLD §2.6). A shift starts DRAFT, becomes PUBLISHED with the
 * schedule, may be vacated to OPEN when its assignee goes sick, then FILLED by a volunteer
 * (Step 11), or CANCELLED. "Open shift" is a STATUS, not a separate table (§2.3).
 */
package com.rotahue.scheduling.domain;

/** The states a {@code Shift} can be in. */
public enum ShiftStatus {

	/** Part of an unpublished draft. */
	DRAFT,

	/** Published and assigned. */
	PUBLISHED,

	/** Vacated (assignee went sick) and awaiting coverage — no assignee. */
	OPEN,

	/** Re-assigned to an approved volunteer. */
	FILLED,

	/** Removed by the manager. */
	CANCELLED
}

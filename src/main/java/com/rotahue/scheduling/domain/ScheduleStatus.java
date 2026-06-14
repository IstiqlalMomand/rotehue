/*
 * RotaHue — schedule lifecycle (HLD §2.6). A month's schedule is generated as a DRAFT and,
 * once the manager is happy, PUBLISHED atomically.
 */
package com.rotahue.scheduling.domain;

/** The two states of a monthly {@code Schedule}. */
public enum ScheduleStatus {

	/** Being built; visible only to the manager (draft shifts show as Green on the grid). */
	DRAFT,

	/** Published to staff; the rota is live. */
	PUBLISHED
}

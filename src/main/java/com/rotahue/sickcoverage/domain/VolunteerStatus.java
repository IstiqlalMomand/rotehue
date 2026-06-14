/*
 * RotaHue — coverage-volunteer lifecycle (HLD §2.6).
 */
package com.rotahue.sickcoverage.domain;

/** The states a volunteer application moves through. */
public enum VolunteerStatus {

	/** Volunteered, awaiting the manager's decision. */
	APPLIED,

	/** Chosen to cover the shift. */
	SELECTED,

	/** Another volunteer was chosen. */
	NOT_SELECTED,

	/** Withdrew / became ineligible. */
	WITHDRAWN
}

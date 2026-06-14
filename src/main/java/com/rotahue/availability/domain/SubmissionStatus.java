/*
 * RotaHue — availability submission lifecycle states (HLD §2.6).
 */
package com.rotahue.availability.domain;

/**
 * The states a monthly unavailability submission moves through:
 * {@code DRAFT → PENDING → APPROVED | REJECTED}.
 */
public enum SubmissionStatus {

	/** Being edited by the employee; not yet visible to the manager. */
	DRAFT,

	/** Submitted and awaiting the manager's decision. */
	PENDING,

	/** Approved — its days are now 🟥 hard blocks. */
	APPROVED,

	/** Rejected — no blocks are created. */
	REJECTED
}

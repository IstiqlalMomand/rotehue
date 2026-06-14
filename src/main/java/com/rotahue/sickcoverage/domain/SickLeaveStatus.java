/*
 * RotaHue — sick-leave lifecycle (Option B approval workflow).
 *
 * Reported sick leave takes effect immediately but must be reviewed. "Effective" leave — the kind
 * that shows 🟪, blocks overlapping reports, and drives the shift guard — is PENDING or APPROVED;
 * a REJECTED or CANCELLED leave is retained for history but has no schedule effect. This Java set
 * mirrors the status CHECK and the effective-set filters in the V13 migration; keep them in step.
 */
package com.rotahue.sickcoverage.domain;

/** The states a sick-leave record moves through. */
public enum SickLeaveStatus {

	/** Reported and live (🟪 + coverage), awaiting a manager/assistant decision. */
	PENDING,

	/** Confirmed by a manager/assistant; effect stays. */
	APPROVED,

	/** Rejected by a manager/assistant; effect reversed via the sick-undo revert rules. */
	REJECTED,

	/** Corrected/undone by the employee or a manager (kept for history). */
	CANCELLED;

	/** @return whether leave in this state has a live schedule effect (shows 🟪, blocks overlaps) */
	public boolean isEffective() {
		return this == PENDING || this == APPROVED;
	}
}

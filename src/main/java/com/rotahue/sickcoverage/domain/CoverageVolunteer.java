/*
 * RotaHue — CoverageVolunteer entity (maps coverage_volunteer).
 *
 * One employee's application to cover one open shift. The UNIQUE(shift_id, employee_id) on the
 * table makes a duplicate volunteer impossible (UC10) at the database level. Plain JPA (no
 * daterange), so the entity manages its own lifecycle.
 */
package com.rotahue.sickcoverage.domain;

import java.time.Instant;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/**
 * A volunteer application for an open shift.
 */
@Entity
@Table(name = "coverage_volunteer")
public class CoverageVolunteer {

	@Id
	private UUID id;

	@Column(name = "shift_id", nullable = false)
	private UUID shiftId;

	@Column(name = "employee_id", nullable = false)
	private UUID employeeId;

	@Enumerated(EnumType.STRING)
	@Column(nullable = false, length = 16)
	private VolunteerStatus status;

	@Column(name = "applied_at", nullable = false)
	private Instant appliedAt;

	@Column(name = "decided_at")
	private Instant decidedAt;

	protected CoverageVolunteer() {
	}

	/** @return a new APPLIED volunteer application */
	public static CoverageVolunteer applied(UUID id, UUID shiftId, UUID employeeId, Instant at) {
		CoverageVolunteer v = new CoverageVolunteer();
		v.id = id;
		v.shiftId = shiftId;
		v.employeeId = employeeId;
		v.status = VolunteerStatus.APPLIED;
		v.appliedAt = at;
		return v;
	}

	public void select(Instant at) {
		this.status = VolunteerStatus.SELECTED;
		this.decidedAt = at;
	}

	public void notSelected(Instant at) {
		this.status = VolunteerStatus.NOT_SELECTED;
		this.decidedAt = at;
	}

	/**
	 * Withdraws a still-pending application because the open shift was closed — the original
	 * employee shortened/cancelled their sick leave and got the (unfilled) shift back (sick-leave
	 * correction). The volunteer is notified separately that the shift is no longer available.
	 */
	public void withdraw(Instant at) {
		this.status = VolunteerStatus.WITHDRAWN;
		this.decidedAt = at;
	}

	public UUID getId() {
		return id;
	}

	public UUID getShiftId() {
		return shiftId;
	}

	public UUID getEmployeeId() {
		return employeeId;
	}

	public VolunteerStatus getStatus() {
		return status;
	}
}

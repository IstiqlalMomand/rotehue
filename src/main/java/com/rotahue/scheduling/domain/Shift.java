/*
 * RotaHue — Shift aggregate (maps the shift table).
 *
 * The single unit of assignment. The engine creates it as a DRAFT day-assignment (no times
 * yet — the hours↔days seam, §3.5.3); the manager finalises exact times; publishing flips it
 * to PUBLISHED. Carries an optimistic-lock version (§2.4.4). The OPEN/FILLED transitions for
 * sick coverage arrive in Step 11.
 */
package com.rotahue.scheduling.domain;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.UUID;

import com.rotahue.shared.error.ConflictException;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

/**
 * One employee working one day (a shift), at exact times once finalised.
 */
@Entity
@Table(name = "shift")
public class Shift {

	@Id
	private UUID id;

	@Column(name = "schedule_id", nullable = false)
	private UUID scheduleId;

	/** The assignee; {@code null} only while OPEN. */
	@Column(name = "employee_id")
	private UUID employeeId;

	@Column(nullable = false)
	private LocalDate day;

	@Column(name = "start_time")
	private LocalTime startTime;

	@Column(name = "end_time")
	private LocalTime endTime;

	@Column(name = "planned_hours")
	private BigDecimal plannedHours;

	@Enumerated(EnumType.STRING)
	@Column(nullable = false, length = 16)
	private ShiftStatus status;

	@Column(name = "original_employee_id")
	private UUID originalEmployeeId;

	@Version
	@Column(nullable = false)
	private int version;

	protected Shift() {
	}

	/** @return a DRAFT day-assignment with nominal planned hours and no exact times yet */
	public static Shift draftAssignment(UUID id, UUID scheduleId, UUID employeeId, LocalDate day,
			BigDecimal nominalHours) {
		Shift s = new Shift();
		s.id = id;
		s.scheduleId = scheduleId;
		s.employeeId = employeeId;
		s.day = day;
		s.plannedHours = nominalHours;
		s.status = ShiftStatus.DRAFT;
		return s;
	}

	/** Sets exact times and the resulting planned hours (UC7); validation lives in the service. */
	public void finalizeTimes(LocalTime start, LocalTime end, BigDecimal hours) {
		this.startTime = start;
		this.endTime = end;
		this.plannedHours = hours;
	}

	/** DRAFT → PUBLISHED (other statuses are left untouched during publication). */
	public void publish() {
		if (status == ShiftStatus.DRAFT) {
			status = ShiftStatus.PUBLISHED;
		}
	}

	/**
	 * PUBLISHED/FILLED → OPEN when the assignee goes sick (UC8): clear the assignee, remember
	 * who vacated (so we don't re-offer it to them), and flip to OPEN.
	 */
	public void vacateToOpen() {
		if (status == ShiftStatus.PUBLISHED || status == ShiftStatus.FILLED) {
			this.originalEmployeeId = this.employeeId;
			this.employeeId = null;
			this.status = ShiftStatus.OPEN;
		}
	}

	/** OPEN → FILLED, assigned to an approved volunteer (UC11). */
	public void assignTo(UUID volunteerId) {
		if (status != ShiftStatus.OPEN) {
			throw new ConflictException("Shift is " + status + ", not OPEN.");
		}
		this.employeeId = volunteerId;
		this.status = ShiftStatus.FILLED;
	}

	/**
	 * OPEN → PUBLISHED, handed back to the employee who vacated it — the per-day revert when their
	 * sick leave is shortened or cancelled and the shift was still unfilled (sick-leave correction).
	 * Reverses {@link #vacateToOpen()}: the original assignee becomes the assignee again and the
	 * "who vacated" marker is cleared. Only an OPEN shift can be restored; a FILLED one keeps its
	 * volunteer (never auto-reversed), so callers must check before calling.
	 *
	 * @throws ConflictException if the shift is no longer OPEN (e.g. a volunteer was just approved)
	 */
	public void restoreToOriginal() {
		if (status != ShiftStatus.OPEN) {
			throw new ConflictException("Shift is " + status + ", not OPEN.");
		}
		this.employeeId = this.originalEmployeeId;
		this.originalEmployeeId = null;
		this.status = ShiftStatus.PUBLISHED;
	}

	public UUID getId() {
		return id;
	}

	public UUID getScheduleId() {
		return scheduleId;
	}

	public UUID getEmployeeId() {
		return employeeId;
	}

	public LocalDate getDay() {
		return day;
	}

	public LocalTime getStartTime() {
		return startTime;
	}

	public LocalTime getEndTime() {
		return endTime;
	}

	public ShiftStatus getStatus() {
		return status;
	}

	public UUID getOriginalEmployeeId() {
		return originalEmployeeId;
	}
}

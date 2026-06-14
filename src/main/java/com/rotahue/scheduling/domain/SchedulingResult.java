/*
 * RotaHue — output of the scheduling engine (HLD §3.5.1).
 *
 * Who works which day, plus the two things the manager must stay in control of: days the
 * engine could not fully staff (UC6 ext 4a — flagged, never silently filled) and each
 * employee's deviation from their target (UC6 ext 4b).
 */
package com.rotahue.scheduling.domain;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/**
 * @param assignments      the chosen (employee, day) pairs
 * @param understaffedDays days that fell short of their target headcount
 * @param deviations       per-employee target-vs-assigned summary
 */
public record SchedulingResult(List<Assignment> assignments, List<UnderstaffedDay> understaffedDays,
		List<Deviation> deviations) {

	/** A single assignment: {@code employeeId} works {@code day}. */
	public record Assignment(UUID employeeId, LocalDate day) {
	}

	/** A day short of its target by {@code shortBy} people. */
	public record UnderstaffedDay(LocalDate day, int shortBy) {
	}

	/** How an employee's assigned shifts compare to their target. */
	public record Deviation(UUID employeeId, int targetShifts, int assignedShifts) {
	}
}

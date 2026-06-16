/*
 * RotaHue — view model for the Build & Publish screen (UI prototype Screen 2).
 *
 * The understaffed-days and contract-deviation panels are recomputed from the persisted
 * schedule + shifts + targets each time the screen is shown (rather than persisting the
 * engine's transient report), so they always reflect the current draft.
 */
package com.rotahue.scheduling.application;

import java.time.LocalDate;
import java.time.LocalTime;
import java.time.YearMonth;
import java.util.List;
import java.util.UUID;

import com.rotahue.scheduling.domain.ScheduleStatus;

/**
 * @param month       the schedule's month
 * @param generated   whether a schedule exists yet for the month
 * @param status      DRAFT or PUBLISHED (null when not generated)
 * @param sentToGrid  whether the draft has been committed to the weekly grid (Build &amp; Publish Flow)
 * @param understaffed days short of their target (UC6 ext 4a)
 * @param deviations  per-employee target-vs-assigned (UC6 ext 4b)
 * @param shifts      the assigned shifts, for the finalise-times editor
 */
public record BuildScheduleView(YearMonth month, boolean generated, ScheduleStatus status, boolean sentToGrid,
		List<UnderstaffedRow> understaffed, List<DeviationRow> deviations, List<ShiftRow> shifts) {

	/** @return the view for a month that has no schedule yet */
	public static BuildScheduleView notGenerated(YearMonth month) {
		return new BuildScheduleView(month, false, null, false, List.of(), List.of(), List.of());
	}

	public boolean published() {
		return status == ScheduleStatus.PUBLISHED;
	}

	/** @return on the grid but not yet released to employees — the manager-internal "staged" phase. */
	public boolean staged() {
		return sentToGrid && !published();
	}

	/** A day that fell short of its required headcount. */
	public record UnderstaffedRow(LocalDate date, int required, int assigned) {
		public int shortBy() {
			return required - assigned;
		}
	}

	/** How an employee's assigned shifts compare to their target (±tolerance). */
	public record DeviationRow(String employeeName, int targetShifts, int assignedShifts, boolean withinTolerance) {

		/** @return progress-bar fill, assigned as a percentage of target (clamped 0–100) */
		public int fillPct() {
			if (targetShifts <= 0) {
				return assignedShifts > 0 ? 100 : 0;
			}
			return Math.min(100, assignedShifts * 100 / targetShifts);
		}

		/** @return ▲ when over target, ▼ when under, empty when on target */
		public String arrow() {
			return assignedShifts > targetShifts ? "▲" : (assignedShifts < targetShifts ? "▼" : "");
		}
	}

	/** One assigned shift in the finalise-times editor. */
	public record ShiftRow(UUID shiftId, String employeeName, LocalDate day, LocalTime startTime, LocalTime endTime) {
		public boolean hasTimes() {
			return startTime != null && endTime != null;
		}
	}
}

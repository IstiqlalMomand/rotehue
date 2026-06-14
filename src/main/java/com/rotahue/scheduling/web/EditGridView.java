/*
 * RotaHue — the editable weekly grid on the Build & Publish screen (manual schedule editing).
 *
 * A days-as-columns, employees-as-rows view of ONE week of a month's DRAFT, where each cell is a
 * live editor for managers/assistants: assign an empty cell, set/clear a shift's time, or unassign
 * (UC6/UC7 — the engine only suggests). It is deliberately SEPARATE from the shared read-only grid
 * fragment (used by employees, §4.4), so edit controls can never leak to staff. A cell is editable
 * only when the month's schedule is a DRAFT (or none yet — the first assign opens one); a published
 * month renders locked. Blocked days (🟥/🟦/🟪 or a store closure) are not assignable and say why.
 */
package com.rotahue.scheduling.web;

import java.time.LocalDate;
import java.time.LocalTime;
import java.time.YearMonth;
import java.util.List;
import java.util.UUID;

import com.rotahue.shared.readmodel.CellView;

/**
 * One week of the editable draft grid.
 *
 * @param month     the month being built
 * @param weekStart Monday of the shown week
 * @param weekEnd   Sunday of the shown week
 * @param editable  whether cells can be edited (the month's schedule is DRAFT or not yet created)
 * @param published whether the month is already published (cells render locked)
 * @param days      the seven day-columns
 * @param rows      one row per employee
 */
public record EditGridView(YearMonth month, LocalDate weekStart, LocalDate weekEnd, boolean editable,
		boolean published, List<Day> days, List<Row> rows) {

	/**
	 * @param date        the column's date
	 * @param dayOfMonth  its day number
	 * @param dow         short weekday label
	 * @param inMonth     whether the date belongs to {@code month} (boundary days fall outside)
	 * @param today       whether it is the store's today
	 * @param storeClosed whether the store is closed that day
	 */
	public record Day(LocalDate date, int dayOfMonth, String dow, boolean inMonth, boolean today, boolean storeClosed) {
	}

	/**
	 * @param employeeId    the employee
	 * @param employeeName  their display name
	 * @param contractHours their monthly contract-hours target (0 if none / not shown)
	 * @param cells         their seven day-cells, aligned with {@link #days()}
	 */
	public record Row(UUID employeeId, String employeeName, int contractHours, List<EditCell> cells) {
	}

	/**
	 * One editable cell. Carries the read-only display ({@link CellView}) plus the edit metadata the
	 * grid needs to render the right control.
	 *
	 * @param employeeId    whose cell
	 * @param day           which day
	 * @param inMonth       whether the day is part of the month (else blank/disabled)
	 * @param editable      whether this cell may be edited (an in-month cell, for an operational user)
	 * @param assignable    whether an empty cell can take a new shift (editable + 🟨 + not closed)
	 * @param shiftId       the backing shift when assigned (🟩); else {@code null}
	 * @param published     whether the backing shift is PUBLISHED (live to staff — edits notify them)
	 * @param startTime     the shift start when set; else {@code null}
	 * @param endTime       the shift end when set; else {@code null}
	 * @param view          the read-only display (colour/icon/label)
	 * @param blockedReason why an assigned-block cell isn't assignable (🟥/🟦/🟪/closed), or {@code null}
	 */
	public record EditCell(UUID employeeId, LocalDate day, boolean inMonth, boolean editable, boolean assignable,
			UUID shiftId, boolean published, LocalTime startTime, LocalTime endTime, CellView view,
			String blockedReason) {

		/** @return whether a shift occupies this cell (so it offers set-time + unassign) */
		public boolean assigned() {
			return shiftId != null;
		}
	}
}

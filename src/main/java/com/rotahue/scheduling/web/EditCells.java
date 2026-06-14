/*
 * RotaHue — builds one editable grid cell (manual editing + post-publish editing specs).
 *
 * Shared by the weekly grid (/team/week) and the Build & Publish grid (/team/schedule) so the two
 * editors render identical cells. Wraps the read-only display ({@link Cells} → CellView) with the
 * edit metadata the grid needs: whether the cell is in the shown month, assignable (an empty 🟨
 * day), the backing shift + whether it is published (live to staff), and why a blocked day can't be
 * assigned.
 */
package com.rotahue.scheduling.web;

import java.time.LocalDate;
import java.time.LocalTime;
import java.util.Set;
import java.util.UUID;

import com.rotahue.shared.readmodel.CellView;
import com.rotahue.shared.readmodel.DayStatus;
import com.rotahue.shared.readmodel.DayStatusView;

/**
 * Translates a read-model status into an editable {@link EditGridView.EditCell}.
 */
final class EditCells {

	private EditCells() {
	}

	/**
	 * @param employeeId        whose cell
	 * @param day               which day
	 * @param inMonth           whether the day is part of the shown month (false → rendered blank);
	 *                          the weekly grid passes {@code true} for every day
	 * @param v                 the resolved status for (employee, day), or {@code null} if 🟨
	 * @param closed            whether the store is closed that day
	 * @param publishedShiftIds the shift ids that are PUBLISHED (live) in the range, for the badge
	 * @return the editable cell
	 */
	static EditGridView.EditCell cell(UUID employeeId, LocalDate day, boolean inMonth, DayStatusView v, boolean closed,
			Set<UUID> publishedShiftIds) {
		CellView view = Cells.of(v, closed);
		boolean editable = inMonth; // operational users may edit any in-month cell — draft or published
		boolean assignable = editable && view.status() == DayStatus.YELLOW && !view.storeClosed();
		UUID shiftId = (v != null && v.status() == DayStatus.GREEN) ? v.shiftId() : null;
		boolean published = shiftId != null && publishedShiftIds.contains(shiftId);
		LocalTime start = (v != null) ? v.startTime() : null;
		LocalTime end = (v != null) ? v.endTime() : null;
		return new EditGridView.EditCell(employeeId, day, inMonth, editable, assignable, shiftId, published, start, end,
				view, blockedReason(view));
	}

	/** Why a cell can't take an assignment (for the in-cell explanation), or {@code null} if it can. */
	static String blockedReason(CellView view) {
		if (view.storeClosed()) {
			return "Store closed";
		}
		return switch (view.status()) {
			case RED -> "Unavailable";
			case BLUE -> "On holiday";
			case PURPLE -> "Off sick";
			default -> null; // GREEN (assigned) and YELLOW (assignable) need no reason
		};
	}
}

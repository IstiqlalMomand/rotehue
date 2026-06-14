/*
 * RotaHue — view model for the employee's monthly calendar (UI prototype Screen 5).
 *
 * A Monday-start month grid (with leading/trailing days from adjacent months) plus the
 * booked-hours-vs-contract meter. Built by MyScheduleController from the read model
 * (published-only statuses) and Org (contract hours).
 */
package com.rotahue.scheduling.web;

import java.time.YearMonth;
import java.util.List;

import com.rotahue.org.StoreView;
import com.rotahue.shared.readmodel.CellView;

/**
 * @param month         the month being shown
 * @param store         the employee's store
 * @param cells         the calendar cells, in Monday-first reading order
 * @param bookedHours   hours assigned to the employee this month (published shifts)
 * @param contractHours the employee's monthly target
 * @param prevMonth     previous month (for navigation)
 * @param nextMonth     next month (for navigation)
 */
public record CalendarView(YearMonth month, StoreView store, List<Cell> cells, int bookedHours, int contractHours,
		YearMonth prevMonth, YearMonth nextMonth) {

	/**
	 * @param date       the cell's date
	 * @param dayOfMonth day number
	 * @param inMonth    whether the date belongs to {@link #month()} (vs a padding day)
	 * @param today      whether this is the store's "today"
	 * @param cell       the resolved status for the day
	 * @param coworkers  teammates working the same day in the same store (shown on the employee's
	 *                   working days, Feature 4)
	 */
	public record Cell(java.time.LocalDate date, int dayOfMonth, boolean inMonth, boolean today, CellView cell,
			List<Coworker> coworkers) {
	}

	/** @return the meter fill percentage (booked vs contract), clamped to 0–100 */
	public int meterPct() {
		return contractHours == 0 ? 0 : Math.min(100, bookedHours * 100 / contractHours);
	}
}

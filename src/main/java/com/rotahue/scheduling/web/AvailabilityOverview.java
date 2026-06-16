/*
 * RotaHue — pre-generate availability summary for the Build & Publish screen (spec Part 1, Step 1).
 *
 * Shown before the manager clicks Generate: submission progress (who has/hasn't submitted), per
 * employee their contract hours and submitted unavailable days, and an at-a-glance per-day view of
 * how many staff are free across the month so coverage pressure is visible before generating.
 * Anyone who hasn't submitted has no unavailability recorded, so the engine treats them as fully
 * available (the neutral-state rule) — generation is allowed at any time. Built from the Org and
 * Availability public APIs plus store closures; no cross-module internals.
 */
package com.rotahue.scheduling.web;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/**
 * @param totalStaff     active employees in the store
 * @param submittedCount how many have submitted their unavailability for the month
 * @param staff          one line per active employee (roster order)
 * @param days           one entry per day of the month, with how many staff are free (coverage pressure)
 */
public record AvailabilityOverview(int totalStaff, int submittedCount, List<Line> staff, List<Day> days) {

	/** @return how many active employees have not submitted yet (treated as fully available) */
	public int notSubmittedCount() {
		return totalStaff - submittedCount;
	}

	/**
	 * @param employeeId      the employee
	 * @param employeeName    their display name
	 * @param contractHours   their monthly contract-hours target
	 * @param submitted       whether they have submitted unavailability for the month
	 * @param unavailableDays their submitted unavailable days (empty if none / not submitted)
	 */
	public record Line(UUID employeeId, String employeeName, int contractHours, boolean submitted,
			List<LocalDate> unavailableDays) {
	}

	/**
	 * One day's coverage pressure across the month.
	 *
	 * @param dayOfMonth the day number
	 * @param available  how many staff are free that day (total minus submitted-unavailable; 0 if closed)
	 * @param total      active staff in the store
	 * @param closed     whether the store is closed that day
	 */
	public record Day(int dayOfMonth, int available, int total, boolean closed) {

		/** @return true when the store is open but under half the team is free — a coverage-pressure day */
		public boolean tight() {
			return !closed && total > 0 && available * 2 < total;
		}
	}
}

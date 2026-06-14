/*
 * RotaHue — Org public API: the scheduler/holiday policy for a store.
 *
 * Consumed by the Holiday module (the 33/14 limits + calendar-days toggle) and the
 * Scheduling module (nominal shift length, fairness tolerance, shift-length band).
 */
package com.rotahue.org;

import java.math.BigDecimal;

/**
 * @param nominalShiftHours            assumed shift length for planning (hours↔days bridge, §3.5.3)
 * @param minShiftHours                lower bound for a finalised shift
 * @param maxShiftHours                upper bound for a finalised shift
 * @param fairnessTolerancePct         allowed +/- deviation from contract hours
 * @param maxHolidayDaysPerYear        annual holiday cap (default 33, UC3)
 * @param maxConsecutiveHolidayDays    longest single block (default 14, UC3)
 * @param holidayCountsCalendarDays    whether the annual cap counts calendar or working days
 */
public record SchedulerConfigView(
		BigDecimal nominalShiftHours,
		BigDecimal minShiftHours,
		BigDecimal maxShiftHours,
		BigDecimal fairnessTolerancePct,
		int maxHolidayDaysPerYear,
		int maxConsecutiveHolidayDays,
		boolean holidayCountsCalendarDays) {
}

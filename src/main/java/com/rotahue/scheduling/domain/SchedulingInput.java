/*
 * RotaHue — input to the scheduling engine (HLD §3.5.1).
 *
 * A self-contained, framework-free description of one month's scheduling problem: the daily
 * headcount demand, the employees with their per-month shift target and hard-blocked days,
 * and the fairness tolerance. The hours↔days bridge (§3.5.3) is already applied — each
 * employee's targetShifts = round(contractHours / nominalShiftHours) — so the engine reasons
 * purely in days.
 */
package com.rotahue.scheduling.domain;

import java.time.LocalDate;
import java.time.YearMonth;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * @param month                the target month
 * @param dailyTargets         required headcount per day (resolved from UC5 targets)
 * @param employees            the candidates, with targets and blocked days
 * @param fairnessTolerancePct allowed ± deviation from an employee's target (for reporting)
 */
public record SchedulingInput(YearMonth month, Map<LocalDate, Integer> dailyTargets, List<EmployeeInput> employees,
		double fairnessTolerancePct) {

	/**
	 * @param id          the employee
	 * @param targetShifts how many days they should ideally work this month
	 * @param blockedDays  days they cannot work (🟥 unavailable ∪ 🟦 holiday ∪ 🟪 sick)
	 */
	public record EmployeeInput(UUID id, int targetShifts, Set<LocalDate> blockedDays) {
	}
}

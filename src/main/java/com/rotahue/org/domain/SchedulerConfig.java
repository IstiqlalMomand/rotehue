/*
 * RotaHue — SchedulerConfig entity (maps the scheduler_config table).
 *
 * The per-store, typed business rules that make the scheduler "modular & configurable"
 * (Maintainability NFR, §3.2.2): the nominal shift length that bridges hours↔days
 * (§3.5.3), the allowed shift-length band, the fairness tolerance, and the holiday limits
 * (33 days/year, 14 consecutive). One row per store.
 */
package com.rotahue.org.domain;

import java.math.BigDecimal;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/**
 * Tunable scheduling/holiday policy for one store.
 */
@Entity
@Table(name = "scheduler_config")
public class SchedulerConfig {

	@Id
	@Column(name = "store_id")
	private UUID storeId;

	@Column(name = "nominal_shift_hours", nullable = false)
	private BigDecimal nominalShiftHours;

	@Column(name = "min_shift_hours", nullable = false)
	private BigDecimal minShiftHours;

	@Column(name = "max_shift_hours", nullable = false)
	private BigDecimal maxShiftHours;

	@Column(name = "fairness_tolerance_pct", nullable = false)
	private BigDecimal fairnessTolerancePct;

	@Column(name = "max_holiday_days_per_year", nullable = false)
	private int maxHolidayDaysPerYear;

	@Column(name = "max_consecutive_holiday_days", nullable = false)
	private int maxConsecutiveHolidayDays;

	@Column(name = "holiday_counts_calendar_days", nullable = false)
	private boolean holidayCountsCalendarDays;

	protected SchedulerConfig() {
	}

	public SchedulerConfig(UUID storeId, BigDecimal nominalShiftHours, BigDecimal minShiftHours,
			BigDecimal maxShiftHours, BigDecimal fairnessTolerancePct, int maxHolidayDaysPerYear,
			int maxConsecutiveHolidayDays, boolean holidayCountsCalendarDays) {
		this.storeId = storeId;
		this.nominalShiftHours = nominalShiftHours;
		this.minShiftHours = minShiftHours;
		this.maxShiftHours = maxShiftHours;
		this.fairnessTolerancePct = fairnessTolerancePct;
		this.maxHolidayDaysPerYear = maxHolidayDaysPerYear;
		this.maxConsecutiveHolidayDays = maxConsecutiveHolidayDays;
		this.holidayCountsCalendarDays = holidayCountsCalendarDays;
	}

	/**
	 * Replaces all tunable values at once (the settings screen saves the whole config).
	 * The shift-hours ordering and 33/14 bounds are also enforced by DB CHECK constraints.
	 */
	public void update(BigDecimal nominalShiftHours, BigDecimal minShiftHours, BigDecimal maxShiftHours,
			BigDecimal fairnessTolerancePct, int maxHolidayDaysPerYear, int maxConsecutiveHolidayDays,
			boolean holidayCountsCalendarDays) {
		this.nominalShiftHours = nominalShiftHours;
		this.minShiftHours = minShiftHours;
		this.maxShiftHours = maxShiftHours;
		this.fairnessTolerancePct = fairnessTolerancePct;
		this.maxHolidayDaysPerYear = maxHolidayDaysPerYear;
		this.maxConsecutiveHolidayDays = maxConsecutiveHolidayDays;
		this.holidayCountsCalendarDays = holidayCountsCalendarDays;
	}

	public UUID getStoreId() {
		return storeId;
	}

	public BigDecimal getNominalShiftHours() {
		return nominalShiftHours;
	}

	public BigDecimal getMinShiftHours() {
		return minShiftHours;
	}

	public BigDecimal getMaxShiftHours() {
		return maxShiftHours;
	}

	public BigDecimal getFairnessTolerancePct() {
		return fairnessTolerancePct;
	}

	public int getMaxHolidayDaysPerYear() {
		return maxHolidayDaysPerYear;
	}

	public int getMaxConsecutiveHolidayDays() {
		return maxConsecutiveHolidayDays;
	}

	public boolean isHolidayCountsCalendarDays() {
		return holidayCountsCalendarDays;
	}
}

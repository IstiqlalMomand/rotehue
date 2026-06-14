/*
 * RotaHue — form-backing bean for the staffing settings screen (UC5).
 *
 * A mutable DTO bound by Thymeleaf th:field, with Bean Validation constraints that
 * enforce non-negative headcounts (UC5 ext 4a) and sane config ranges; the controller
 * adds the cross-field checks (min≤nominal≤max, consecutive≤annual). Lombok generates the
 * accessors — appropriate for a plain form DTO (entities stay hand-written).
 */
package com.rotahue.org.web;

import java.math.BigDecimal;
import java.util.LinkedHashMap;
import java.util.Map;

import com.rotahue.org.SchedulerConfigView;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import lombok.Getter;
import lombok.Setter;

/**
 * Captures the weekday headcount pattern plus the scheduler/holiday config in one submit.
 */
@Getter
@Setter
public class StaffingForm {

	// Weekday pattern, 0=Mon..6=Sun. Non-negative headcounts (UC5 ext 4a).
	@Min(0) @Max(99) private int mon;
	@Min(0) @Max(99) private int tue;
	@Min(0) @Max(99) private int wed;
	@Min(0) @Max(99) private int thu;
	@Min(0) @Max(99) private int fri;
	@Min(0) @Max(99) private int sat;
	@Min(0) @Max(99) private int sun;

	@NotNull @DecimalMin("0.5") private BigDecimal nominalShiftHours;
	@NotNull @DecimalMin("0.5") private BigDecimal minShiftHours;
	@NotNull @DecimalMin("0.5") private BigDecimal maxShiftHours;
	@NotNull @DecimalMin("0.0") private BigDecimal fairnessTolerancePct;
	@Min(1) private int maxHolidayDaysPerYear;
	@Min(1) private int maxConsecutiveHolidayDays;
	private boolean holidayCountsCalendarDays;

	/** @return the pattern as {@code dayOfWeek (0=Mon..6=Sun) -> headcount} for persistence */
	public Map<Integer, Integer> weekdayMap() {
		Map<Integer, Integer> m = new LinkedHashMap<>();
		m.put(0, mon);
		m.put(1, tue);
		m.put(2, wed);
		m.put(3, thu);
		m.put(4, fri);
		m.put(5, sat);
		m.put(6, sun);
		return m;
	}

	/** @return the config fields as the Org-module {@link SchedulerConfigView} */
	public SchedulerConfigView toConfigView() {
		return new SchedulerConfigView(nominalShiftHours, minShiftHours, maxShiftHours, fairnessTolerancePct,
				maxHolidayDaysPerYear, maxConsecutiveHolidayDays, holidayCountsCalendarDays);
	}

	/**
	 * Builds a pre-populated form from the store's current config + weekday pattern.
	 */
	public static StaffingForm from(SchedulerConfigView config, Map<Integer, Integer> pattern) {
		StaffingForm f = new StaffingForm();
		f.mon = pattern.getOrDefault(0, 0);
		f.tue = pattern.getOrDefault(1, 0);
		f.wed = pattern.getOrDefault(2, 0);
		f.thu = pattern.getOrDefault(3, 0);
		f.fri = pattern.getOrDefault(4, 0);
		f.sat = pattern.getOrDefault(5, 0);
		f.sun = pattern.getOrDefault(6, 0);
		f.nominalShiftHours = config.nominalShiftHours();
		f.minShiftHours = config.minShiftHours();
		f.maxShiftHours = config.maxShiftHours();
		f.fairnessTolerancePct = config.fairnessTolerancePct();
		f.maxHolidayDaysPerYear = config.maxHolidayDaysPerYear();
		f.maxConsecutiveHolidayDays = config.maxConsecutiveHolidayDays();
		f.holidayCountsCalendarDays = config.holidayCountsCalendarDays();
		return f;
	}
}

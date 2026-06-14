/*
 * RotaHue — Org public API: read/update a store's scheduler & holiday policy (UC5).
 */
package com.rotahue.org;

import java.util.UUID;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.rotahue.org.domain.SchedulerConfig;
import com.rotahue.org.domain.SchedulerConfigRepository;
import com.rotahue.shared.error.NotFoundException;

/**
 * The configurable business rules the scheduler and holiday modules read, and the
 * settings screen writes. Cross-field bounds (min≤nominal≤max, consecutive≤annual) are
 * validated at the edge and also guaranteed by DB CHECK constraints.
 */
@Service
@Transactional(readOnly = true)
public class SchedulerSettings {

	private final SchedulerConfigRepository configs;

	public SchedulerSettings(SchedulerConfigRepository configs) {
		this.configs = configs;
	}

	/**
	 * @param storeId the store
	 * @return its current configuration
	 * @throws NotFoundException if the store has no configuration row
	 */
	public SchedulerConfigView forStore(UUID storeId) {
		SchedulerConfig c = require(storeId);
		return new SchedulerConfigView(c.getNominalShiftHours(), c.getMinShiftHours(), c.getMaxShiftHours(),
				c.getFairnessTolerancePct(), c.getMaxHolidayDaysPerYear(), c.getMaxConsecutiveHolidayDays(),
				c.isHolidayCountsCalendarDays());
	}

	/**
	 * Overwrites the store's configuration with the supplied values.
	 *
	 * @param storeId the store
	 * @param v       the new configuration
	 */
	@Transactional
	public void update(UUID storeId, SchedulerConfigView v) {
		SchedulerConfig c = require(storeId);
		c.update(v.nominalShiftHours(), v.minShiftHours(), v.maxShiftHours(), v.fairnessTolerancePct(),
				v.maxHolidayDaysPerYear(), v.maxConsecutiveHolidayDays(), v.holidayCountsCalendarDays());
		configs.save(c);
	}

	private SchedulerConfig require(UUID storeId) {
		return configs.findById(storeId)
				.orElseThrow(() -> new NotFoundException("No scheduler config for store " + storeId));
	}
}

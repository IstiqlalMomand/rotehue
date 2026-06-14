/*
 * RotaHue — Org public API: employees' monthly contract hours.
 *
 * Keyed by employee id; callers obtain the store's employee ids from the Identity module
 * and ask here for their hours, so the two modules stay decoupled (§1.5). The Scheduling
 * module turns these into per-employee shift targets (§3.5.3); the grid shows them.
 */
package com.rotahue.org;

import java.util.Collection;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.rotahue.org.domain.EmployeeProfile;
import com.rotahue.org.domain.EmployeeProfileRepository;
import com.rotahue.shared.error.BusinessRuleException;
import com.rotahue.shared.error.NotFoundException;

/**
 * Read access to contract-hour targets.
 */
@Service
@Transactional(readOnly = true)
public class EmployeeContracts {

	private final EmployeeProfileRepository profiles;

	public EmployeeContracts(EmployeeProfileRepository profiles) {
		this.profiles = profiles;
	}

	/**
	 * @param employeeId the employee
	 * @return their monthly contract-hour target
	 * @throws NotFoundException if the employee has no profile
	 */
	public int monthlyContractHours(UUID employeeId) {
		return profiles.findById(employeeId)
				.map(EmployeeProfile::getMonthlyContractHours)
				.orElseThrow(() -> new NotFoundException("No contract hours for employee " + employeeId));
	}

	/**
	 * Batch lookup; ids without a profile are simply absent from the result.
	 *
	 * @param employeeIds the employees to look up
	 * @return {@code employeeId -> monthly contract hours}
	 */
	public Map<UUID, Integer> monthlyContractHours(Collection<UUID> employeeIds) {
		Map<UUID, Integer> hours = new HashMap<>();
		for (EmployeeProfile p : profiles.findByUserIdIn(employeeIds)) {
			hours.put(p.getUserId(), p.getMonthlyContractHours());
		}
		return hours;
	}

	/**
	 * Sets (creates or updates) a user's monthly contract-hour target — used when a manager adds
	 * or edits schedulable staff on the People screen (Role Step 4).
	 *
	 * @param userId the staff member
	 * @param hours  the monthly target (must be &gt; 0, matching the column's CHECK)
	 * @throws BusinessRuleException if {@code hours} is not greater than zero
	 */
	@Transactional
	public void setMonthlyContractHours(UUID userId, int hours) {
		if (hours <= 0) {
			throw new BusinessRuleException("Contract hours must be greater than zero.");
		}
		profiles.findById(userId).ifPresentOrElse(
				profile -> profile.setMonthlyContractHours(hours),
				() -> profiles.save(new EmployeeProfile(userId, hours)));
	}
}

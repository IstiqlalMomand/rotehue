/*
 * RotaHue — Availability public API: monthly unavailability lookup for other modules.
 *
 * A thin, published (root-package) query the Scheduling module uses to render its pre-generate
 * availability summary on the Build & Publish page: per employee, whether they have submitted for
 * the month and which days they marked unavailable. Reads the same submissions the approval queue
 * does; runs in a read-only transaction so the lazily-loaded day rows materialise before the
 * records are handed across the module boundary.
 */
package com.rotahue.availability;

import java.time.YearMonth;
import java.util.Collection;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.rotahue.availability.domain.AvailabilitySubmission;
import com.rotahue.availability.domain.AvailabilitySubmissionRepository;
import com.rotahue.availability.domain.SubmissionStatus;

/**
 * Published read access to monthly unavailability submissions, keyed by employee.
 */
@Service
public class MonthlyUnavailability {

	private final AvailabilitySubmissionRepository submissions;

	MonthlyUnavailability(AvailabilitySubmissionRepository submissions) {
		this.submissions = submissions;
	}

	/**
	 * @param employeeIds the employees to include
	 * @param month       the target month
	 * @return one entry per employee who has a submission this month; employees absent from the map
	 *         have no submission on file (treated as fully available by the neutral-state rule)
	 */
	@Transactional(readOnly = true)
	public Map<UUID, EmployeeUnavailability> forMonth(Collection<UUID> employeeIds, YearMonth month) {
		Map<UUID, EmployeeUnavailability> byEmployee = new HashMap<>();
		for (AvailabilitySubmission s : submissions.findByEmployeeIdInAndPeriodMonth(employeeIds, month.atDay(1))) {
			boolean submitted = s.getStatus() != SubmissionStatus.DRAFT;
			byEmployee.put(s.getEmployeeId(),
					new EmployeeUnavailability(s.getEmployeeId(), submitted, s.dayValues()));
		}
		return byEmployee;
	}
}

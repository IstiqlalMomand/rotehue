/*
 * RotaHue — AvailabilitySubmission repository (internal to the Availability module).
 */
package com.rotahue.availability.domain;

import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;

/** Persistence access for {@link AvailabilitySubmission}. */
public interface AvailabilitySubmissionRepository extends JpaRepository<AvailabilitySubmission, UUID> {

	/** The one submission for an employee in a given month (unique by schema). */
	Optional<AvailabilitySubmission> findByEmployeeIdAndPeriodMonth(UUID employeeId, LocalDate periodMonth);

	/** All of an employee's submissions, newest month first — the "your submissions" status list. */
	List<AvailabilitySubmission> findByEmployeeIdOrderByPeriodMonthDesc(UUID employeeId);

	/** Pending submissions for a set of employees — the manager's approval queue, oldest first. */
	List<AvailabilitySubmission> findByEmployeeIdInAndStatusOrderBySubmittedAtAsc(
			Collection<UUID> employeeIds, SubmissionStatus status);

	/** Every submission for a set of employees in one month — backs the build-page availability summary. */
	List<AvailabilitySubmission> findByEmployeeIdInAndPeriodMonth(Collection<UUID> employeeIds, LocalDate periodMonth);
}

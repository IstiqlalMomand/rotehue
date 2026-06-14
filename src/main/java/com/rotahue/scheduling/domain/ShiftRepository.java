/*
 * RotaHue — Shift repository (internal to the Scheduling module).
 */
package com.rotahue.scheduling.domain;

import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

import jakarta.persistence.LockModeType;

/** Persistence access for {@link Shift}. */
public interface ShiftRepository extends JpaRepository<Shift, UUID> {

	List<Shift> findByScheduleId(UUID scheduleId);

	/** Replaces a draft on regeneration. */
	void deleteByScheduleId(UUID scheduleId);

	/** The employee's shifts in a date range with the given statuses — used to vacate on sick leave. */
	List<Shift> findByEmployeeIdAndStatusInAndDayBetween(UUID employeeId, Collection<ShiftStatus> statuses,
			LocalDate from, LocalDate to);

	/**
	 * Loads a shift under a {@code SELECT … FOR UPDATE} row lock, so coverage approval can
	 * re-check eligibility and fill the shift atomically without a race (HLD §3.7).
	 */
	@Lock(LockModeType.PESSIMISTIC_WRITE)
	@Query("select s from Shift s where s.id = :id")
	Optional<Shift> findByIdForUpdate(UUID id);
}

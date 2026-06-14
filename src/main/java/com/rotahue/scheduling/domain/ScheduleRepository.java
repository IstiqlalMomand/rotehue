/*
 * RotaHue — Schedule repository (internal to the Scheduling module).
 */
package com.rotahue.scheduling.domain;

import java.time.LocalDate;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;

/** Persistence access for {@link Schedule} (one per store per month). */
public interface ScheduleRepository extends JpaRepository<Schedule, UUID> {

	Optional<Schedule> findByStoreIdAndPeriodMonth(UUID storeId, LocalDate periodMonth);
}

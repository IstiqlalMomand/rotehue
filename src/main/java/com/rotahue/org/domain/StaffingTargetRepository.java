/*
 * RotaHue — StaffingTarget repository (internal to the Org module).
 *
 * Derived queries support headcount resolution: read the whole weekday pattern, read
 * overrides in a date range, or look up a single day's pattern / override directly.
 */
package com.rotahue.org.domain;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;

/** Persistence access for {@link StaffingTarget}. */
public interface StaffingTargetRepository extends JpaRepository<StaffingTarget, UUID> {

	List<StaffingTarget> findByStoreIdAndScope(UUID storeId, TargetScope scope);

	Optional<StaffingTarget> findByStoreIdAndScopeAndDayOfWeek(UUID storeId, TargetScope scope, Integer dayOfWeek);

	Optional<StaffingTarget> findByStoreIdAndScopeAndSpecificDate(UUID storeId, TargetScope scope, LocalDate specificDate);

	List<StaffingTarget> findByStoreIdAndScopeAndSpecificDateBetween(UUID storeId, TargetScope scope, LocalDate from, LocalDate to);
}

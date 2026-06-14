/*
 * RotaHue — StoreClosure repository (internal to the Org module, Feature 2).
 *
 * Derived queries mirror StaffingTargetRepository: read the whole weekday pattern, read the
 * date overrides in a range, or look up a single weekday / date directly — exactly what
 * closed-day resolution needs.
 */
package com.rotahue.org.domain;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;

/** Persistence access for {@link StoreClosure}. */
public interface StoreClosureRepository extends JpaRepository<StoreClosure, UUID> {

	List<StoreClosure> findByStoreIdAndScope(UUID storeId, TargetScope scope);

	Optional<StoreClosure> findByStoreIdAndScopeAndDayOfWeek(UUID storeId, TargetScope scope, Integer dayOfWeek);

	Optional<StoreClosure> findByStoreIdAndScopeAndSpecificDate(UUID storeId, TargetScope scope, LocalDate specificDate);

	List<StoreClosure> findByStoreIdAndScopeAndSpecificDateBetween(UUID storeId, TargetScope scope, LocalDate from, LocalDate to);
}

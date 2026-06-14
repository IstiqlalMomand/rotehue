/*
 * RotaHue — CoverageVolunteer repository (internal to the Sick & Coverage module).
 */
package com.rotahue.sickcoverage.domain;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;

/** Persistence access for {@link CoverageVolunteer}. */
public interface CoverageVolunteerRepository extends JpaRepository<CoverageVolunteer, UUID> {

	List<CoverageVolunteer> findByShiftId(UUID shiftId);

	List<CoverageVolunteer> findByShiftIdIn(Collection<UUID> shiftIds);

	Optional<CoverageVolunteer> findByShiftIdAndEmployeeId(UUID shiftId, UUID employeeId);
}

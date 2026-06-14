/*
 * RotaHue — EmployeeProfile repository (internal to the Org module).
 */
package com.rotahue.org.domain;

import java.util.Collection;
import java.util.List;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;

/** Persistence access for {@link EmployeeProfile}. */
public interface EmployeeProfileRepository extends JpaRepository<EmployeeProfile, UUID> {

	/**
	 * @param userIds employee ids (resolved elsewhere from the Identity module's roster)
	 * @return the profiles that exist for those ids
	 */
	List<EmployeeProfile> findByUserIdIn(Collection<UUID> userIds);
}

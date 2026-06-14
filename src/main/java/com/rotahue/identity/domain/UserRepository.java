/*
 * RotaHue — User repository port.
 *
 * A Spring Data JPA repository (HLD §3.1.1 treats the JpaRepository interface as the
 * port, with the adapter generated for you). Internal to the identity module; other
 * modules read user data through the module's public API, not this repository.
 */
package com.rotahue.identity.domain;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;

import com.rotahue.identity.Role;

/**
 * Persistence access for {@link User}.
 */
public interface UserRepository extends JpaRepository<User, UUID> {

	/**
	 * @param email the login email (unique)
	 * @return the matching user, if any — used by authentication
	 */
	Optional<User> findByEmail(String email);

	/**
	 * @return whether the user exists and belongs to the given store — the cross-store guard for
	 *         an operational user acting on someone else (e.g. correcting their sick leave)
	 */
	boolean existsByIdAndStoreId(UUID id, UUID storeId);

	/**
	 * @return active users of the given role in a store, ordered by name
	 */
	List<User> findByStoreIdAndRoleAndActiveTrueOrderByFullNameAsc(UUID storeId, Role role);

	/**
	 * @return active, SCHEDULABLE staff of a store, ordered by name — the roster (any role, §A)
	 */
	List<User> findByStoreIdAndSchedulableTrueAndActiveTrueOrderByFullNameAsc(UUID storeId);

	/**
	 * @return active users of a store holding any of the given roles, ordered by name — used to
	 *         find the operational staff (managers + assistant managers) to notify
	 */
	List<User> findByStoreIdAndActiveTrueAndRoleInOrderByFullNameAsc(UUID storeId, Collection<Role> roles);

	/**
	 * @return every user of a store (any role, active and inactive), ordered by name — the
	 *         People admin list (Role Step 4)
	 */
	List<User> findByStoreIdOrderByFullNameAsc(UUID storeId);
}

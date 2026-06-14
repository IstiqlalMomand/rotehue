/*
 * RotaHue — Identity public API: the employee roster for a store.
 *
 * The grid (and later the scheduler) needs the store's active employees. Names come from
 * here; their hours come from Org.EmployeeContracts and their day-statuses from the read
 * model — each consumer composes the three, so no module reaches into another's tables.
 */
package com.rotahue.identity;

import java.util.List;
import java.util.UUID;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.rotahue.identity.domain.User;
import com.rotahue.identity.domain.UserRepository;

/**
 * Read access to a store's employees.
 */
@Service
@Transactional(readOnly = true)
public class Employees {

	private final UserRepository users;

	public Employees(UserRepository users) {
		this.users = users;
	}

	/**
	 * The store's working staff — every <em>schedulable</em> active user, of <em>any</em> role
	 * (rotahue-roles-final §A): the grid's rows and the scheduler's candidates. A non-schedulable
	 * manager/assistant is admin-only and never appears here.
	 *
	 * @param storeId the store
	 * @return its active, schedulable staff, ordered by name
	 */
	public List<EmployeeSummary> activeEmployees(UUID storeId) {
		return users.findByStoreIdAndSchedulableTrueAndActiveTrueOrderByFullNameAsc(storeId).stream()
				.map(u -> new EmployeeSummary(u.getId(), u.getFullName()))
				.toList();
	}

	/**
	 * The store's operational staff — active managers and assistant managers. Used to notify the
	 * people who can act (e.g. reassign a shift) when a sick-leave correction leaves a FILLED day
	 * that needs a manual decision (sick-leave correction).
	 *
	 * @param storeId the store
	 * @return the operational users' ids
	 */
	public List<UUID> operationalStaffIds(UUID storeId) {
		return users.findByStoreIdAndActiveTrueAndRoleInOrderByFullNameAsc(storeId,
				List.of(Role.MANAGER, Role.ASSISTANT_MANAGER)).stream()
				.map(User::getId)
				.toList();
	}

	/**
	 * @param userId  the user to check
	 * @param storeId the store
	 * @return whether that user belongs to that store — the cross-store guard when an operational
	 *         user acts on someone else (§3.9)
	 */
	public boolean isInStore(UUID userId, UUID storeId) {
		return users.existsByIdAndStoreId(userId, storeId);
	}
}

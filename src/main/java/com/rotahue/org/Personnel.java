/*
 * RotaHue — Org public API: personnel administration (rotahue-roles-final §B, manager-only).
 *
 * The orchestrator behind the People screen. It composes three modules in ONE transaction so a
 * change is atomic and audited together: identity ({@link UserAdmin}) owns the app_user write,
 * Org ({@link EmployeeContracts}) owns the contract hours, and Audit records who did what. It
 * lives in Org (which already depends on identity and may depend on audit) so the dependency
 * graph stays acyclic — identity never depends on Org or Audit.
 */
package com.rotahue.org;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.rotahue.audit.AuditService;
import com.rotahue.identity.Role;
import com.rotahue.identity.StaffView;
import com.rotahue.identity.UserAdmin;
import com.rotahue.shared.error.BusinessRuleException;

/**
 * Lists and maintains a store's people: onboard, change role, deactivate, set schedulable + hours.
 */
@Service
@Transactional
public class Personnel {

	private final UserAdmin userAdmin;
	private final EmployeeContracts contracts;
	private final AuditService audit;

	public Personnel(UserAdmin userAdmin, EmployeeContracts contracts, AuditService audit) {
		this.userAdmin = userAdmin;
		this.contracts = contracts;
		this.audit = audit;
	}

	/** @return the store's full roster (any role, active and inactive) with contract hours merged in */
	@Transactional(readOnly = true)
	public List<PeopleRow> roster(UUID storeId) {
		List<StaffView> staff = userAdmin.staff(storeId);
		Map<UUID, Integer> hours = contracts.monthlyContractHours(staff.stream().map(StaffView::id).toList());
		return staff.stream()
				.map(s -> new PeopleRow(s.id(), s.fullName(), s.email(), s.role(), s.schedulable(), s.active(),
						hours.get(s.id()), s.status()))
				.toList();
	}

	/**
	 * Invites a new account (it is created pending, and emailed a link to set its own password,
	 * Part 1); sets contract hours when schedulable; audited.
	 */
	public void add(UUID storeId, UUID actorId, String fullName, String email, Role role, boolean schedulable,
			Integer contractHours) {
		requireHoursWhenSchedulable(schedulable, contractHours);
		UUID id = userAdmin.invite(storeId, fullName, email, role, schedulable);
		if (schedulable) {
			contracts.setMonthlyContractHours(id, contractHours);
		}
		audit.record(actorId, "USER_INVITED", "User", id,
				Map.of("email", email, "role", role.name(), "schedulable", String.valueOf(schedulable)));
	}

	/** Re-sends a pending account's invitation (a new link supersedes the old); audited. */
	public void resendInvitation(UUID storeId, UUID actorId, UUID userId) {
		String email = userAdmin.resendInvite(storeId, userId);
		audit.record(actorId, "USER_INVITE_RESENT", "User", userId, Map.of("email", email));
	}

	/** Changes a user's role; audited. */
	public void changeRole(UUID storeId, UUID actorId, UUID userId, Role role) {
		userAdmin.changeRole(storeId, userId, role);
		audit.record(actorId, "USER_ROLE_CHANGED", "User", userId, Map.of("role", role.name()));
	}

	/** Changes a user's login email (manager-initiated, decision #3); audited. */
	public void changeEmail(UUID storeId, UUID actorId, UUID userId, String newEmail) {
		userAdmin.changeEmail(storeId, userId, newEmail);
		audit.record(actorId, "USER_EMAIL_CHANGED", "User", userId, Map.of("email", newEmail.strip()));
	}

	/** Deactivates or reactivates a user (soft delete); audited. */
	public void setActive(UUID storeId, UUID actorId, UUID userId, boolean active) {
		userAdmin.setActive(storeId, userId, active);
		audit.record(actorId, active ? "USER_REACTIVATED" : "USER_DEACTIVATED", "User", userId, Map.of());
	}

	/** Opts a user in/out of working shifts; sets contract hours when opting in; audited. */
	public void setSchedulable(UUID storeId, UUID actorId, UUID userId, boolean schedulable, Integer contractHours) {
		requireHoursWhenSchedulable(schedulable, contractHours);
		userAdmin.setSchedulable(storeId, userId, schedulable);
		if (schedulable) {
			contracts.setMonthlyContractHours(userId, contractHours);
		}
		audit.record(actorId, "USER_SCHEDULABLE_CHANGED", "User", userId, Map.of("schedulable", String.valueOf(schedulable)));
	}

	private static void requireHoursWhenSchedulable(boolean schedulable, Integer contractHours) {
		if (schedulable && (contractHours == null || contractHours <= 0)) {
			throw new BusinessRuleException("Schedulable staff need a contract-hours target greater than zero.");
		}
	}
}

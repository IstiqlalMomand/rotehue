/*
 * RotaHue — a staff member as the People admin screen renders them (Role Step 4).
 *
 * Identity's StaffView (name/email/role/schedulable/active) merged with the Org module's
 * contract hours, so the manager sees the whole person on one row.
 */
package com.rotahue.org;

import java.util.UUID;

import com.rotahue.identity.AccountStatus;
import com.rotahue.identity.Role;

/**
 * @param id            the user's id
 * @param fullName      display name
 * @param email         login email
 * @param role          MANAGER / ASSISTANT_MANAGER / EMPLOYEE
 * @param schedulable   whether they work shifts
 * @param active        whether the account is active
 * @param contractHours their monthly contract-hour target, or {@code null} if none
 * @param status        credential lifecycle: INVITED (awaiting first password) or ACTIVE
 * @param photoRef      stored profile-photo reference, or {@code null} (falls back to initials)
 */
public record PeopleRow(UUID id, String fullName, String email, Role role, boolean schedulable, boolean active,
		Integer contractHours, AccountStatus status, String photoRef) {

	/** @return whether this account is a pending invitation (awaiting first password) */
	public boolean pending() {
		return status == AccountStatus.INVITED;
	}
}

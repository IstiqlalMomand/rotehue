/*
 * RotaHue — one person as the profile page renders them (UI/UX redesign Step 3).
 *
 * Identity's detailed UserProfileView (name/email/role/status + optional HR fields) merged with the
 * Org module's contract hours, so the whole person is on one page. The list view uses the lighter
 * PeopleRow; this is the per-person detail.
 */
package com.rotahue.org;

import java.time.LocalDate;
import java.util.UUID;

import com.rotahue.identity.AccountStatus;
import com.rotahue.identity.Role;

/**
 * @param id            the user's id
 * @param fullName      display name
 * @param email         login email
 * @param role          MANAGER / ASSISTANT_MANAGER / EMPLOYEE
 * @param schedulable   whether they work shifts
 * @param active        whether the account is active (soft-delete flag)
 * @param status        credential lifecycle: INVITED (awaiting first password) or ACTIVE
 * @param contractHours monthly contract-hour target, or {@code null} if not schedulable
 * @param dateOfBirth   optional personal field, or {@code null}
 * @param contractType  optional employment type label, or {@code null}
 * @param contractStart optional employment start date, or {@code null}
 * @param contractEnd   optional employment end date, or {@code null}
 * @param photoRef      stored profile-photo reference, or {@code null} (fall back to initials)
 */
public record PersonProfile(UUID id, String fullName, String email, Role role, boolean schedulable, boolean active,
		AccountStatus status, Integer contractHours, LocalDate dateOfBirth, String contractType,
		LocalDate contractStart, LocalDate contractEnd, String photoRef) {

	/** @return whether this account is a pending invitation (awaiting first password) */
	public boolean pending() {
		return status == AccountStatus.INVITED;
	}
}

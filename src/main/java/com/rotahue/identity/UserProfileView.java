/*
 * RotaHue — Identity public API: a single user as the per-person profile page reads them.
 *
 * StaffView is the lightweight list projection; this is the detailed read behind the profile page
 * (UI/UX redesign Step 3). It carries the same identity fields plus the optional HR profile fields
 * added in V16. Contract HOURS still live in the Org module and are merged in by the personnel
 * orchestrator (§1.5) — they are not part of this identity projection.
 */
package com.rotahue.identity;

import java.time.LocalDate;
import java.util.UUID;

/**
 * @param id             the user's id
 * @param fullName       display name
 * @param email          login email
 * @param role           MANAGER / ASSISTANT_MANAGER / EMPLOYEE
 * @param schedulable    whether they work shifts (rotahue-roles-final §A)
 * @param active         whether the account may log in (soft-delete flag)
 * @param status         credential lifecycle: INVITED (awaiting first password) or ACTIVE
 * @param dateOfBirth    optional personal field, or {@code null}
 * @param contractType   optional employment type label, or {@code null}
 * @param contractStart  optional employment start date, or {@code null}
 * @param contractEnd    optional employment end date, or {@code null}
 * @param photoRef       stored profile-photo reference, or {@code null} (fall back to initials)
 */
public record UserProfileView(UUID id, String fullName, String email, Role role, boolean schedulable, boolean active,
		AccountStatus status, LocalDate dateOfBirth, String contractType, LocalDate contractStart,
		LocalDate contractEnd, String photoRef) {
}

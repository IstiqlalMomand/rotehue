/*
 * RotaHue — Identity public API: a staff member as the People admin screen lists them.
 *
 * Everything the personnel list needs from identity (name, email, role, schedulable, active,
 * and the credential status that distinguishes a pending invite from a live account); contract
 * hours live in the Org module and are merged in by the personnel orchestrator (§1.5).
 */
package com.rotahue.identity;

import java.util.UUID;

/**
 * @param id          the user's id
 * @param fullName    display name
 * @param email       login email
 * @param role        MANAGER / ASSISTANT_MANAGER / EMPLOYEE
 * @param schedulable whether they work shifts (rotahue-roles-final §A)
 * @param active      whether the account may log in (soft-delete flag)
 * @param status      the credential lifecycle: INVITED (awaiting first password) or ACTIVE
 * @param photoRef    stored profile-photo reference, or {@code null} (the list falls back to initials)
 */
public record StaffView(UUID id, String fullName, String email, Role role, boolean schedulable, boolean active,
		AccountStatus status, String photoRef) {
}

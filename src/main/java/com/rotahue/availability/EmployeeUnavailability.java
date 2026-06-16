/*
 * RotaHue — Availability public API: one employee's unavailability for a month.
 *
 * The published (root-package) shape the Scheduling module reads to show its pre-generate
 * availability summary — without reaching into Availability's internals. "submitted" means the
 * employee has sent something the manager can see (PENDING/APPROVED/REJECTED), not a private DRAFT.
 */
package com.rotahue.availability;

import java.time.LocalDate;
import java.util.List;

/**
 * @param employeeId       the employee
 * @param submitted        whether they have submitted (anything past DRAFT) for the month
 * @param unavailableDays  their selected unavailable days, ascending (empty if none / not submitted)
 */
public record EmployeeUnavailability(java.util.UUID employeeId, boolean submitted, List<LocalDate> unavailableDays) {
}

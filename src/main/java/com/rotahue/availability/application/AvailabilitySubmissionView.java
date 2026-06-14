/*
 * RotaHue — read projection of an availability submission for the editor + approval queue.
 */
package com.rotahue.availability.application;

import java.time.Instant;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.List;
import java.util.UUID;

import com.rotahue.availability.domain.SubmissionStatus;

/**
 * @param id          submission id
 * @param employeeId  the employee it belongs to
 * @param month       the target month
 * @param status      current lifecycle state
 * @param days        the selected unavailable days, ascending
 * @param submittedAt when it was submitted (null while DRAFT)
 * @param decidedAt   when the manager decided it (null until APPROVED/REJECTED)
 */
public record AvailabilitySubmissionView(UUID id, UUID employeeId, YearMonth month, SubmissionStatus status,
		List<LocalDate> days, Instant submittedAt, Instant decidedAt) {
}

/*
 * RotaHue — a sick-leave row as read for the approval workflow + correction (internal to Sick & Coverage).
 *
 * The daterange period is exposed as an inclusive [start, end] pair (the same convention the
 * read-model view uses: lower(period) and upper(period) - 1), plus the lifecycle status and the
 * decision timestamp, so the approvals queue, the employee's status view, and the correction
 * command can all work without touching raw ranges.
 */
package com.rotahue.sickcoverage.domain;

import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

/**
 * @param id         the sick-leave id
 * @param employeeId whose leave it is
 * @param start      first sick day (inclusive)
 * @param end        last sick day (inclusive)
 * @param status     the lifecycle state
 * @param decidedAt  when it was approved/rejected, or {@code null} while still pending/undecided
 */
public record SickLeaveRow(UUID id, UUID employeeId, LocalDate start, LocalDate end, SickLeaveStatus status,
		Instant decidedAt) {
}

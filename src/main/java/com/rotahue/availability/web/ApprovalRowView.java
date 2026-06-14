/*
 * RotaHue — one row of the manager's approvals queue (UI prototype Screen 3).
 *
 * The canonical row carries the employee's name (resolved from Identity) alongside the
 * submission so the queue can render without the view layer reaching across modules.
 */
package com.rotahue.availability.web;

import java.time.LocalDate;
import java.time.YearMonth;
import java.util.List;
import java.util.UUID;

import com.rotahue.availability.domain.SubmissionStatus;

/**
 * @param id           submission id
 * @param employeeName display name of the requesting employee
 * @param month        the month the unavailability is for
 * @param days         the requested unavailable days
 * @param status       current status (drives the row's styling after a decision)
 */
public record ApprovalRowView(UUID id, String employeeName, YearMonth month, List<LocalDate> days,
		SubmissionStatus status) {
}

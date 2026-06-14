/*
 * RotaHue — read projection of a holiday request for the planner + approval queue.
 */
package com.rotahue.holiday.application;

import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

import com.rotahue.holiday.domain.HolidayStatus;

/**
 * @param id         request id
 * @param employeeId the requesting employee
 * @param year       the leave year
 * @param start      first day (inclusive)
 * @param end        last day (inclusive)
 * @param days       the block's calendar length, for display ("5 days")
 * @param status     current status
 * @param decidedAt  when the manager decided it (null while PENDING)
 */
public record HolidayRequestView(UUID id, UUID employeeId, int year, LocalDate start, LocalDate end, int days,
		HolidayStatus status, Instant decidedAt) {
}

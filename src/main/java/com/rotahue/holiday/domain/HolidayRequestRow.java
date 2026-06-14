/*
 * RotaHue — a holiday request as stored (one contiguous period).
 *
 * The daterange is presented here as inclusive [start, end] dates (the repository converts
 * to/from the half-open Postgres daterange). One period per request; an employee makes
 * several across the year (§2.3).
 */
package com.rotahue.holiday.domain;

import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

/**
 * @param id         request id
 * @param employeeId the requesting employee
 * @param year       the calendar year the leave is for
 * @param start      first day of leave (inclusive)
 * @param end        last day of leave (inclusive)
 * @param status     current lifecycle state
 * @param decidedAt  when the manager decided it (null while PENDING)
 */
public record HolidayRequestRow(UUID id, UUID employeeId, int year, LocalDate start, LocalDate end,
		HolidayStatus status, Instant decidedAt) {
}

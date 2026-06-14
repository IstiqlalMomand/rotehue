/*
 * RotaHue — one row of the holiday approvals queue (UI prototype Screen 3, Holiday tab).
 */
package com.rotahue.holiday.web;

import java.time.LocalDate;
import java.util.UUID;

import com.rotahue.holiday.domain.HolidayStatus;

/**
 * @param id           request id
 * @param employeeName display name (resolved from Identity)
 * @param year         the leave year
 * @param start        first day (inclusive)
 * @param end          last day (inclusive)
 * @param days         calendar length of the block
 * @param status       current status (drives styling after a decision)
 */
public record HolidayApprovalRowView(UUID id, String employeeName, int year, LocalDate start, LocalDate end, int days,
		HolidayStatus status) {
}

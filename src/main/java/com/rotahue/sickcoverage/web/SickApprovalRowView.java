/*
 * RotaHue — a sick-leave row as the approvals queue renders it (sick approval workflow).
 *
 * The reported period (inclusive [start, end]) + the employee's resolved name + the lifecycle
 * status, so the manager/assistant can confirm or reject at a glance — mirrors HolidayApprovalRowView.
 */
package com.rotahue.sickcoverage.web;

import java.time.LocalDate;
import java.util.UUID;

import com.rotahue.sickcoverage.domain.SickLeaveStatus;

/**
 * @param id           the sick-leave id
 * @param employeeName whose leave it is (resolved)
 * @param start        first sick day (inclusive)
 * @param end          last sick day (inclusive)
 * @param status       the lifecycle state (PENDING in the queue; reflects the decision after acting)
 */
public record SickApprovalRowView(UUID id, String employeeName, LocalDate start, LocalDate end,
		SickLeaveStatus status) {
}

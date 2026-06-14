/*
 * RotaHue — read-model projection row.
 *
 * The immutable shape returned by the read model for one (employee, day) cell. It is a plain
 * projection (not a JPA entity) because it is sourced from the employee_day_status SQL view,
 * which has no natural primary key (HLD §2.5). For 🟩 Green cells it also carries the shift's
 * exact times (null for the other statuses), so the grid/calendar can label them.
 */
package com.rotahue.shared.readmodel;

import java.time.LocalDate;
import java.time.LocalTime;
import java.util.UUID;

/**
 * One resolved cell of the schedule grid / calendar.
 *
 * @param employeeId the employee this cell belongs to
 * @param day        the calendar day
 * @param status     the effective {@link DayStatus} (highest precedence wins, §2.6)
 * @param shiftId    the backing shift when {@code status == GREEN}; {@code null} otherwise
 * @param startTime  shift start when {@code status == GREEN} and times are set; else {@code null}
 * @param endTime    shift end when {@code status == GREEN} and times are set; else {@code null}
 */
public record DayStatusView(UUID employeeId, LocalDate day, DayStatus status, UUID shiftId, LocalTime startTime,
		LocalTime endTime) {
}

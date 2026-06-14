/*
 * RotaHue — an open shift + its volunteers, as the manager reviews it (UI prototype Screen 3,
 * Coverage tab).
 */
package com.rotahue.sickcoverage.application;

import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import java.util.UUID;

/**
 * @param shiftId     the open shift
 * @param day         the day
 * @param startTime   shift start (may be null)
 * @param endTime     shift end (may be null)
 * @param coveringFor display name of whoever vacated it
 * @param volunteers  the people who applied (with their status)
 */
public record CoverageReviewView(UUID shiftId, LocalDate day, LocalTime startTime, LocalTime endTime,
		String coveringFor, List<VolunteerView> volunteers) {

	/**
	 * @param employeeId the volunteer
	 * @param name       display name
	 * @param status     APPLIED / SELECTED / NOT_SELECTED
	 */
	public record VolunteerView(UUID employeeId, String name, String status) {
	}
}

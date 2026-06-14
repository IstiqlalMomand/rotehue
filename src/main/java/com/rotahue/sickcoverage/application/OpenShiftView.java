/*
 * RotaHue — an open shift as the eligible employee sees it (UI prototype Screen 8).
 */
package com.rotahue.sickcoverage.application;

import java.time.LocalDate;
import java.time.LocalTime;
import java.util.UUID;

/**
 * @param shiftId     the open shift
 * @param day         the day it falls on
 * @param startTime   shift start (may be null)
 * @param endTime     shift end (may be null)
 * @param coveringFor display name of whoever vacated it
 * @param myStatus    this employee's volunteer status, or {@code null} if they haven't volunteered
 */
public record OpenShiftView(UUID shiftId, LocalDate day, LocalTime startTime, LocalTime endTime, String coveringFor,
		String myStatus) {

	public boolean alreadyVolunteered() {
		return myStatus != null;
	}
}

/*
 * RotaHue — Scheduling public API: an open shift needing coverage.
 *
 * What the Sick & Coverage module needs to know about a vacated shift, without touching the
 * Scheduling module's internal Shift entity.
 */
package com.rotahue.scheduling;

import java.time.LocalDate;
import java.time.LocalTime;
import java.util.UUID;

/**
 * @param shiftId            the open shift
 * @param day                the day it falls on
 * @param startTime          shift start (may be null if never finalised)
 * @param endTime            shift end (may be null)
 * @param storeId            the store the shift belongs to
 * @param originalEmployeeId who vacated it (so coverage isn't re-offered to them)
 */
public record OpenShiftInfo(UUID shiftId, LocalDate day, LocalTime startTime, LocalTime endTime, UUID storeId,
		UUID originalEmployeeId) {
}

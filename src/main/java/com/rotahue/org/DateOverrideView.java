/*
 * RotaHue — Org public API: a one-off staffing override for a single date.
 */
package com.rotahue.org;

import java.time.LocalDate;
import java.util.UUID;

/**
 * @param id        the override's id (used to remove it)
 * @param date      the date this override applies to
 * @param headcount the required headcount that day (overrides the weekday pattern)
 */
public record DateOverrideView(UUID id, LocalDate date, int headcount) {
}

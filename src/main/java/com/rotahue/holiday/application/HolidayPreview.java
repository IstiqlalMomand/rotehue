/*
 * RotaHue — live pre-submit feedback for a holiday block (UI prototype Screen 7).
 *
 * Computed server-side (the server is authoritative on the 33/14 limits, §4.3) and returned
 * to the planner via HTMX as the date range changes, turning the trickiest rules into
 * immediate guidance instead of a back-end rejection.
 */
package com.rotahue.holiday.application;

/**
 * @param blockDays        the block's consecutive (calendar) length
 * @param blockWithinLimit whether {@code blockDays} ≤ the consecutive cap
 * @param maxConsecutive   the consecutive-days cap (default 14)
 * @param yearTotal        days this year if this block were added (counted per policy)
 * @param yearWithinLimit  whether {@code yearTotal} ≤ the annual cap
 * @param maxDays          the annual cap (default 33)
 * @param overlaps         whether the block overlaps an existing request
 * @param valid            whether the block could be submitted as-is
 * @param message          a short human summary of the above
 */
public record HolidayPreview(int blockDays, boolean blockWithinLimit, int maxConsecutive, int yearTotal,
		boolean yearWithinLimit, int maxDays, boolean overlaps, boolean valid, String message) {
}

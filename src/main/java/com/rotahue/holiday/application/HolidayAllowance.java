/*
 * RotaHue — the annual holiday allowance meter (UI prototype Screen 7).
 *
 * Days are counted per the store's calendar-vs-working-days policy. Approved + pending both
 * consume the annual allowance (the 33-day cap is on approved+pending, §3.2.4).
 */
package com.rotahue.holiday.application;

/**
 * @param approvedDays  days already approved this year (🟦)
 * @param pendingDays   days awaiting approval
 * @param usedDays      approved + pending
 * @param remainingDays max − used (never negative)
 * @param maxDays       the annual cap (default 33)
 */
public record HolidayAllowance(int approvedDays, int pendingDays, int usedDays, int remainingDays, int maxDays) {

	/** @return approved-segment width as a percentage of the cap (for the meter bar) */
	public int approvedPct() {
		return maxDays == 0 ? 0 : Math.min(100, approvedDays * 100 / maxDays);
	}

	/** @return pending-segment width as a percentage of the cap */
	public int pendingPct() {
		return maxDays == 0 ? 0 : Math.min(100 - approvedPct(), pendingDays * 100 / maxDays);
	}
}

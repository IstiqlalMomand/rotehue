/*
 * RotaHue — view model for the employee's availability editor (UI prototype Screen 6).
 */
package com.rotahue.availability.web;

import java.time.LocalDate;
import java.time.YearMonth;
import java.util.List;

import com.rotahue.availability.domain.SubmissionStatus;

/**
 * @param month        the target month
 * @param monthLabel   human label, e.g. "July 2026"
 * @param windowOpen   whether the submission window is still open (UC1 ext 4a)
 * @param editable     whether the employee may edit/submit (window open and not yet decided)
 * @param withdrawable whether a not-yet-decided submission exists that can be withdrawn (Feature 3)
 * @param status       current submission status
 * @param selectedDays the currently selected unavailable days
 * @param selectedJson the selected days as a JS array literal, to seed the Alpine picker
 * @param cells        the month's calendar cells (Monday-first, with padding)
 * @param statusRows   the employee's submissions across months, with status + decision date
 */
public record AvailabilityEditorView(YearMonth month, String monthLabel, boolean windowOpen, boolean editable,
		boolean withdrawable, SubmissionStatus status, List<LocalDate> selectedDays, String selectedJson,
		List<Cell> cells, List<StatusRow> statusRows) {

	/**
	 * @param dayOfMonth day number
	 * @param inMonth    whether the date belongs to {@code month} (selectable) vs padding
	 * @param dateIso    ISO date string the Alpine picker uses as the day's key
	 */
	public record Cell(int dayOfMonth, boolean inMonth, String dateIso) {
	}

	/**
	 * A row in the "your submissions" status list (Feature 3).
	 *
	 * @param monthLabel the submission's month, e.g. "July 2026"
	 * @param status     Pending / Approved / Rejected / Draft
	 * @param dayCount   how many days it covers
	 * @param when       a human label for the latest event, e.g. "Decided Jun 14, 2026"
	 */
	public record StatusRow(String monthLabel, SubmissionStatus status, int dayCount, String when) {
	}
}

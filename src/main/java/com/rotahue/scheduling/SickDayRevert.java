/*
 * RotaHue — Scheduling public API: the outcome of reverting one sick day's shift (sick-leave correction).
 *
 * When a day is removed from a sick period, Scheduling looks at the shift that was vacated for that
 * day and reports back what it did, so the Sick & Coverage module can finish the job in its own
 * domain — withdraw pending volunteers, notify people, and audit. Scheduling owns the shift
 * mutation (restoring an unfilled shift); it never touches volunteers or notifications.
 */
package com.rotahue.scheduling;

import java.time.LocalDate;
import java.util.UUID;

/**
 * What happened to the vacated shift on a reverted sick day.
 *
 * @param outcome    which branch of the per-day revert rule applied
 * @param shiftId    the vacated shift, or {@code null} when there was none
 * @param day        the reverted day
 * @param assigneeId for {@link Outcome#STAYS_FILLED}, the volunteer who keeps the shift; else {@code null}
 */
public record SickDayRevert(Outcome outcome, UUID shiftId, LocalDate day, UUID assigneeId) {

	/** The per-day revert rule's possible results. */
	public enum Outcome {
		/** The shift was OPEN and unfilled, so it was handed back to the original employee (🟩). */
		RESTORED,
		/** A volunteer was already approved; the shift stays with them, the manager must reassign (🟨). */
		STAYS_FILLED,
		/** The shift had been cancelled by a manager; nothing to restore (🟨). */
		STAYS_CANCELLED,
		/** No shift was vacated for that day (the employee was free); nothing to do (🟨). */
		NONE
	}

	static SickDayRevert restored(UUID shiftId, LocalDate day) {
		return new SickDayRevert(Outcome.RESTORED, shiftId, day, null);
	}

	static SickDayRevert staysFilled(UUID shiftId, LocalDate day, UUID assigneeId) {
		return new SickDayRevert(Outcome.STAYS_FILLED, shiftId, day, assigneeId);
	}

	static SickDayRevert staysCancelled(UUID shiftId, LocalDate day) {
		return new SickDayRevert(Outcome.STAYS_CANCELLED, shiftId, day, null);
	}

	static SickDayRevert none(LocalDate day) {
		return new SickDayRevert(Outcome.NONE, null, day, null);
	}
}

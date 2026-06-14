/*
 * RotaHue — maps a read-model status into a render-ready CellView.
 *
 * Keeps the short visible labels ("Off", "Hol.", a shift time) in the view layer; the colour
 * and icon come from the DayStatus enum (the single source, §4.4). A 🟩 Green cell shows its
 * finalised shift times as HH:mm–HH:mm (e.g. "10:00–18:00"), with a matching aria-label
 * ("Assigned 10:00–18:00"). A DRAFT shift whose times the manager has not finalised yet shows
 * an explicit "Time not set" rather than a blank or a fake time (Feature 1). A store closure
 * overrides everything for that day with a distinct "Closed" cell (Feature 2). The aria-label
 * always spells the status out for screen readers (Accessibility NFR, §4.4).
 */
package com.rotahue.scheduling.web;

import java.time.format.DateTimeFormatter;

import com.rotahue.shared.readmodel.CellView;
import com.rotahue.shared.readmodel.DayStatus;
import com.rotahue.shared.readmodel.DayStatusView;

/**
 * Translates the read model's per-day status into a {@link CellView}.
 */
final class Cells {

	/** Shift times render as HH:mm–HH:mm in every Green cell (Feature 1 acceptance). */
	private static final DateTimeFormatter HHMM = DateTimeFormatter.ofPattern("HH:mm");

	private Cells() {
	}

	/**
	 * @param view the resolved status for an (employee, day), or {@code null} if none
	 * @return the cell to render — {@link CellView#neutral()} (Yellow) when {@code view} is null
	 */
	static CellView of(DayStatusView view) {
		return of(view, false);
	}

	/**
	 * @param view        the resolved status for an (employee, day), or {@code null} if none
	 * @param storeClosed whether the store is closed that day (Feature 2)
	 * @return the cell to render; a closed store overrides any per-employee status
	 */
	static CellView of(DayStatusView view, boolean storeClosed) {
		if (storeClosed) {
			return CellView.closed(); // store-wide: nobody works, so this dominates the cell
		}
		if (view == null) {
			return CellView.neutral();
		}
		return switch (view.status()) {
			case GREEN -> green(view);
			case RED -> new CellView(DayStatus.RED, "Off", "Unavailable", false);
			case BLUE -> new CellView(DayStatus.BLUE, "Hol.", "Holiday", false);
			case PURPLE -> new CellView(DayStatus.PURPLE, "Sick", "Sick", false);
			case YELLOW -> CellView.neutral();
		};
	}

	/**
	 * A 🟩 Green (assigned) cell: its finalised times as HH:mm–HH:mm, or an explicit
	 * "Time not set" when the manager has generated a draft but not yet finalised the times.
	 */
	private static CellView green(DayStatusView view) {
		if (view.startTime() == null || view.endTime() == null) {
			// A DRAFT shift the manager has not finalised yet: say so explicitly rather than
			// render a blank or a fake time (Feature 1 acceptance criterion).
			return new CellView(DayStatus.GREEN, "Time not set", "Assigned, time not set", false);
		}
		String times = HHMM.format(view.startTime()) + "–" + HHMM.format(view.endTime());
		return new CellView(DayStatus.GREEN, times, "Assigned " + times, false);
	}
}

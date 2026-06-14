/*
 * RotaHue — presentation projection for one schedule cell.
 *
 * The render-ready shape consumed by the shared day-cell fragment (templates/shared/
 * _cell.html). It deliberately carries pre-computed display text so the template stays
 * logic-free: the colour/icon come from the DayStatus enum (the single source, §4.4),
 * while `label` and `ariaLabel` are composed by the grid/calendar controllers (Step 7).
 *
 * `storeClosed` is a cross-cutting overlay (Feature 2): when the whole store is closed that
 * day, the cell renders distinctly from the five employee statuses (a grey "Closed"), because
 * the operative fact is that nobody works — not that this person is merely unscheduled.
 */
package com.rotahue.shared.readmodel;

/**
 * A fully resolved grid/calendar cell ready to render.
 *
 * @param status      the effective status (drives colour + icon + CSS class)
 * @param label       the visible cell text — e.g. a shift time "10:00–18:00", or "—" for neutral days
 * @param ariaLabel   the full screen-reader description, e.g. "Assigned 10:00–18:00"
 * @param storeClosed whether the store is closed that day — rendered distinctly from the 5 statuses
 */
public record CellView(DayStatus status, String label, String ariaLabel, boolean storeClosed) {

	/**
	 * Convenience factory for a neutral (🟨 not-scheduled) cell.
	 *
	 * @return a Yellow cell with a dash label
	 */
	public static CellView neutral() {
		return new CellView(DayStatus.YELLOW, "—", DayStatus.YELLOW.label(), false);
	}

	/**
	 * Convenience factory for a store-closed cell (Feature 2). The store is shut that day, so
	 * this overlay dominates whatever per-employee status would otherwise show.
	 *
	 * @return a closed cell ("Closed" / "Store closed")
	 */
	public static CellView closed() {
		return new CellView(DayStatus.YELLOW, "Closed", "Store closed", true);
	}
}

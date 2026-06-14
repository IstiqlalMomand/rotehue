/*
 * RotaHue — the five-colour status vocabulary.
 *
 * This enum is the single Java-side source of the product's core vocabulary (the
 * blueprint's colour legend / brand system §02). Each value carries its accessible
 * triple — colour (via a CSS class), a redundant icon, and a text label — so that no
 * screen ever conveys status by colour alone (Accessibility NFR, HLD §4.4). Keeping
 * label + icon here means the grid and the calendar can never disagree about what,
 * say, 🟪 means.
 */
package com.rotahue.shared.readmodel;

import java.util.Locale;

/**
 * The effective status of an (employee, day) cell.
 *
 * <p>Four of these are <em>stored</em> (as rows in the source tables, surfaced by the
 * {@code employee_day_status} view); {@link #YELLOW} is never stored — it is the
 * computed default when no blocking row exists for a day (the neutral-state insight,
 * HLD §2.1). {@code precedence} matches the view's ordering so the highest-priority
 * status wins on a contested day: Purple &gt; Blue &gt; Red &gt; Green &gt; Yellow (§2.6).
 */
public enum DayStatus {

	/** 🟩 Assigned — working a shift (carries exact times in the cell). */
	GREEN("Assigned", "▮", 4),
	/** 🟥 Unavailable — an approved hard block; the scheduler cannot assign here. */
	RED("Unavailable", "✕", 3),
	/** 🟦 Holiday — approved annual leave; a global block across all future schedules. */
	BLUE("Holiday", "✈", 2),
	/** 🟪 Sick — called in sick; highest precedence, overrides everything. */
	PURPLE("Sick", "✚", 1),
	/** 🟨 Not scheduled — the neutral state and the coverage pool; never stored (§2.1). */
	YELLOW("Not scheduled", "○", 5);

	private final String label;
	private final String icon;
	private final int precedence;

	DayStatus(String label, String icon, int precedence) {
		this.label = label;
		this.icon = icon;
		this.precedence = precedence;
	}

	/** @return the human-readable status word, e.g. "Assigned" (used in labels + aria-labels). */
	public String label() {
		return label;
	}

	/** @return the redundant glyph shown alongside the colour, e.g. "▮" (Accessibility NFR). */
	public String icon() {
		return icon;
	}

	/** @return lower number = higher priority on a contested day (§2.6). */
	public int precedence() {
		return precedence;
	}

	/**
	 * @return the CSS class the day-cell fragment applies, e.g. {@code "status-green"}
	 *         (matches the convention in HLD §4.4); colours live behind these classes
	 *         as CSS custom properties so a high-contrast theme is a token swap.
	 */
	public String cssClass() {
		return "status-" + name().toLowerCase(Locale.ROOT);
	}

	/** @return the neutral default for any (employee, day) with no blocking row (§2.1). */
	public static DayStatus neutral() {
		return YELLOW;
	}
}

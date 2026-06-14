/*
 * RotaHue — view model for the manager's weekly grid (UI prototype Screen 1).
 *
 * Days are columns, employees are rows (per the blueprint). Composed by WeekGridController
 * from three modules — Identity (names), Org (contract hours), and the read model (each
 * cell's status) — so the grid stays a thin projection over them.
 */
package com.rotahue.scheduling.web;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import com.rotahue.org.StoreView;
import com.rotahue.shared.readmodel.CellView;

/**
 * @param store     the store being viewed
 * @param weekStart Monday of the displayed week
 * @param weekEnd   Sunday of the displayed week
 * @param days      the seven column headers
 * @param rows      one row per employee
 */
public record WeekGridView(StoreView store, LocalDate weekStart, LocalDate weekEnd, List<Day> days, List<Row> rows) {

	/**
	 * @param date       the column's date
	 * @param dayOfMonth day number shown in the header
	 * @param dow        short weekday name (Mon, Tue, …)
	 * @param today      whether this column is the store's "today"
	 */
	public record Day(LocalDate date, int dayOfMonth, String dow, boolean today) {
	}

	/**
	 * @param employeeId    the row's employee
	 * @param name          display name
	 * @param contractHours monthly contract-hour target (shown under the name)
	 * @param cells         one {@link CellView} per day, aligned with {@link #days()}
	 */
	public record Row(UUID employeeId, String name, int contractHours, List<CellView> cells) {
	}
}

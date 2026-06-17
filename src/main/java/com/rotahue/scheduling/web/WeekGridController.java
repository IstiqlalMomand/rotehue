/*
 * RotaHue — the manager/assistant weekly grid (/team/week, UI prototype Screen 1) — the live editor.
 *
 * Days are columns, employees are rows. For operational users this grid is a LIVE EDITOR (manual
 * editing + post-publish editing specs): click an empty cell to assign, set/clear a shift's time,
 * or unassign — each persists immediately and repaints just that cell (HTMX). Editing works whether
 * the shift is a draft (silent) or already published (live — the affected employee is notified);
 * publishing is not a lock. A "Publish this week" action releases the visible week to staff.
 *
 * This is a DISTINCT, editable grid from the read-only one employees see at /me/schedule/week
 * (which keeps the shared `_weekgrid` fragment), so edit controls never reach staff (§3.9). Cells
 * render via the shared team/_gridcell fragment, the same one the Build & Publish grid uses.
 */
package com.rotahue.scheduling.web;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.format.DateTimeFormatter;
import java.time.format.TextStyle;
import java.time.temporal.TemporalAdjusters;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import com.rotahue.identity.CurrentUser;
import com.rotahue.identity.EmployeeSummary;
import com.rotahue.identity.Employees;
import com.rotahue.org.EmployeeContracts;
import com.rotahue.org.StoreClosures;
import com.rotahue.org.StoreView;
import com.rotahue.org.Stores;
import com.rotahue.scheduling.application.SchedulingService;
import com.rotahue.shared.error.DomainException;
import com.rotahue.shared.readmodel.DayStatusView;
import com.rotahue.shared.readmodel.ScheduleReadModel;
import com.rotahue.shared.time.StoreTime;

/**
 * Renders and edits the weekly grid for the manager's store.
 */
@Controller
@PreAuthorize("hasAnyRole('MANAGER', 'ASSISTANT_MANAGER')")
public class WeekGridController {

	private final SchedulingService scheduling;
	private final Stores stores;
	private final Employees employees;
	private final EmployeeContracts contracts;
	private final ScheduleReadModel readModel;
	private final StoreClosures storeClosures;
	private final StoreTime storeTime;
	private final CurrentUser currentUser;

	public WeekGridController(SchedulingService scheduling, Stores stores, Employees employees,
			EmployeeContracts contracts, ScheduleReadModel readModel, StoreClosures storeClosures, StoreTime storeTime,
			CurrentUser currentUser) {
		this.scheduling = scheduling;
		this.stores = stores;
		this.employees = employees;
		this.contracts = contracts;
		this.readModel = readModel;
		this.storeClosures = storeClosures;
		this.storeTime = storeTime;
		this.currentUser = currentUser;
	}

	/**
	 * @param date any day within the desired week; defaults to the store's today
	 */
	@GetMapping("/team/week")
	public String week(@RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date,
			Model model) {
		UUID storeId = currentUser.storeId();
		StoreView store = stores.require(storeId);
		LocalDate today = storeTime.today(store.timezone());
		LocalDate reference = (date != null) ? date : today;
		LocalDate weekStart = reference.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));
		LocalDate weekEnd = weekStart.plusDays(6);

		Set<UUID> publishedShiftIds = scheduling.publishedShiftIdsInRange(storeId, weekStart, weekEnd);
		Map<UUID, Map<LocalDate, DayStatusView>> statuses = byEmployeeAndDay(
				readModel.effectiveStatuses(storeId, weekStart, weekEnd));
		Set<LocalDate> closed = storeClosures.closedDays(storeId, weekStart, weekEnd);

		List<EditGridView.Day> days = new ArrayList<>();
		for (int i = 0; i < 7; i++) {
			LocalDate d = weekStart.plusDays(i);
			// The weekly grid isn't month-bound, so every day is in scope and editable.
			days.add(new EditGridView.Day(d, d.getDayOfMonth(),
					d.getDayOfWeek().getDisplayName(TextStyle.SHORT, Locale.ENGLISH), true, d.equals(today),
					closed.contains(d)));
		}

		List<EmployeeSummary> roster = employees.activeEmployees(storeId);
		Map<UUID, Integer> hours = contracts.monthlyContractHours(roster.stream().map(EmployeeSummary::id).toList());
		List<EditGridView.Row> rows = new ArrayList<>();
		for (EmployeeSummary e : roster) {
			Map<LocalDate, DayStatusView> mine = statuses.getOrDefault(e.id(), Map.of());
			List<EditGridView.EditCell> cells = new ArrayList<>();
			for (int i = 0; i < 7; i++) {
				LocalDate d = weekStart.plusDays(i);
				cells.add(EditCells.cell(e.id(), d, true, mine.get(d), closed.contains(d), publishedShiftIds));
			}
			rows.add(new EditGridView.Row(e.id(), e.fullName(), hours.getOrDefault(e.id(), 0), cells));
		}

		model.addAttribute("grid", new EditGridView(YearMonth.from(weekStart), weekStart, weekEnd, true,
				!publishedShiftIds.isEmpty(), days, rows));
		model.addAttribute("store", store);
		model.addAttribute("weekStart", weekStart);
		model.addAttribute("weekEnd", weekEnd);
		model.addAttribute("prevDate", weekStart.minusDays(7));
		model.addAttribute("nextDate", weekStart.plusDays(7));
		// Human-readable week indicator for the header (e.g. "8 Jun – 14 Jun 2026").
		model.addAttribute("weekLabel", weekStart.format(DateTimeFormatter.ofPattern("d MMM", Locale.ENGLISH))
				+ " – " + weekEnd.format(DateTimeFormatter.ofPattern("d MMM yyyy", Locale.ENGLISH)));
		model.addAttribute("thisWeek", weekStart.equals(today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))));
		return "team/week";
	}

	/**
	 * Releases a scope of the rota to employees, anchored on the viewed week: this week, the next two
	 * weeks, the whole calendar month containing it, or a custom date range. This is the single
	 * release-to-staff point — Build &amp; Publish only hands the draft here. A published range stays
	 * editable and re-notifies on change (Part 1); the publish may span two months.
	 */
	@PostMapping("/team/week/publish")
	public String publishWeek(@RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate weekStart,
			@RequestParam(defaultValue = "week") String scope,
			@RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate fromDate,
			@RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate toDate,
			RedirectAttributes ra) {
		LocalDate from;
		LocalDate to;
		switch (scope) {
			case "twoweeks" -> {
				from = weekStart;
				to = weekStart.plusDays(13);
			}
			case "month" -> {
				YearMonth ym = YearMonth.from(weekStart);
				from = ym.atDay(1);
				to = ym.atEndOfMonth();
			}
			case "custom" -> {
				from = fromDate;
				to = toDate;
			}
			default -> {
				from = weekStart;
				to = weekStart.plusDays(6);
			}
		}
		try {
			scheduling.publishRange(currentUser.storeId(), currentUser.id(), from, to);
			ra.addFlashAttribute("flash", "Published " + from + " – " + to + " — affected staff have been notified.");
		} catch (DomainException | OptimisticLockingFailureException e) {
			ra.addFlashAttribute("error", "Could not publish: " + e.getMessage());
		}
		return "redirect:/team/week?date=" + weekStart;
	}

	private static Map<UUID, Map<LocalDate, DayStatusView>> byEmployeeAndDay(List<DayStatusView> views) {
		Map<UUID, Map<LocalDate, DayStatusView>> map = new HashMap<>();
		for (DayStatusView v : views) {
			map.computeIfAbsent(v.employeeId(), k -> new HashMap<>()).put(v.day(), v);
		}
		return map;
	}
}

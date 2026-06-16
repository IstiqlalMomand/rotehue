/*
 * RotaHue — Build & Publish screen (/team/schedule/{month}, UI prototype Screen 2, UC6/UC7) + the
 * manual weekly-grid editor (manual schedule editing spec).
 *
 * Manager/assistant only. The engine's draft is only a suggestion: this screen lets a manager build
 * or edit the whole month by hand from a weekly grid (days × employees). Clicking a cell runs one
 * transactional command and repaints just that cell (HTMX): assign an empty 🟨 cell, set/clear a
 * shift's time, or unassign. Generate/Clear/Publish are full-page POST→redirect. Every render
 * recomputes the understaffed-days + contract-deviation panels from current state, and the grid is
 * editable only while the month is a DRAFT (a published month renders locked). The editable grid is
 * a SEPARATE template from the shared read-only grid, so edit controls never reach employees (§3.9).
 */
package com.rotahue.scheduling.web;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.YearMonth;
import java.time.format.TextStyle;
import java.time.temporal.TemporalAdjusters;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import com.rotahue.availability.EmployeeUnavailability;
import com.rotahue.availability.MonthlyUnavailability;
import com.rotahue.identity.CurrentUser;
import com.rotahue.identity.EmployeeSummary;
import com.rotahue.identity.Employees;
import com.rotahue.org.EmployeeContracts;
import com.rotahue.org.StoreClosures;
import com.rotahue.org.StoreView;
import com.rotahue.org.Stores;
import com.rotahue.scheduling.application.SchedulingService;
import com.rotahue.scheduling.domain.ScheduleStatus;
import com.rotahue.shared.error.DomainException;
import com.rotahue.shared.readmodel.DayStatusView;
import com.rotahue.shared.readmodel.ScheduleReadModel;
import com.rotahue.shared.time.StoreTime;

/**
 * Serves and drives the schedule build/publish workflow + the weekly-grid editor.
 */
@Controller
@PreAuthorize("hasAnyRole('MANAGER', 'ASSISTANT_MANAGER')")
public class BuildScheduleController {

	private final SchedulingService scheduling;
	private final ScheduleReadModel readModel;
	private final Employees employees;
	private final StoreClosures storeClosures;
	private final Stores stores;
	private final StoreTime storeTime;
	private final CurrentUser currentUser;
	private final MonthlyUnavailability availability;
	private final EmployeeContracts contracts;

	public BuildScheduleController(SchedulingService scheduling, ScheduleReadModel readModel, Employees employees,
			StoreClosures storeClosures, Stores stores, StoreTime storeTime, CurrentUser currentUser,
			MonthlyUnavailability availability, EmployeeContracts contracts) {
		this.scheduling = scheduling;
		this.readModel = readModel;
		this.employees = employees;
		this.storeClosures = storeClosures;
		this.stores = stores;
		this.storeTime = storeTime;
		this.currentUser = currentUser;
		this.availability = availability;
		this.contracts = contracts;
	}

	@GetMapping("/team/schedule/{month}")
	public String build(@PathVariable String month,
			@RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate week,
			Model model) {
		YearMonth ym = YearMonth.parse(month);
		LocalDate weekStart = (week != null ? week : ym.atDay(1)).with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));
		model.addAttribute("build", scheduling.buildView(currentUser.storeId(), ym));
		model.addAttribute("grid", editGrid(currentUser.storeId(), ym, weekStart));
		model.addAttribute("prevWeek", weekStart.minusDays(7));
		model.addAttribute("nextWeek", weekStart.plusDays(7));
		model.addAttribute("weeks", weekBands(currentUser.storeId(), ym, weekStart));
		model.addAttribute("avail", availabilityOverview(currentUser.storeId(), ym));
		return "team/schedule";
	}

	@PostMapping("/team/schedule/{month}/generate")
	public String generate(@PathVariable String month, RedirectAttributes ra) {
		try {
			scheduling.generateDraft(currentUser.storeId(), currentUser.id(), YearMonth.parse(month));
			ra.addFlashAttribute("flash", "Draft generated — it avoids approved unavailability, holidays and "
					+ "sick days, and balances everyone toward their contract hours. Edit any cell, finalise "
					+ "times, then send it to the weekly grid. The panels below show coverage gaps and contract balance.");
		} catch (DomainException e) {
			ra.addFlashAttribute("error", e.getMessage());
		}
		return "redirect:/team/schedule/" + month;
	}

	@PostMapping("/team/schedule/{month}/clear")
	public String clear(@PathVariable String month, RedirectAttributes ra) {
		try {
			scheduling.clearDraft(currentUser.storeId(), currentUser.id(), YearMonth.parse(month));
			ra.addFlashAttribute("flash", "Draft cleared — build the month by hand or generate a fresh suggestion.");
		} catch (DomainException e) {
			ra.addFlashAttribute("error", e.getMessage());
		}
		return "redirect:/team/schedule/" + month;
	}

	/**
	 * "Send to Weekly Grid" — commits the draft to the weekly grid as manager-internal (audited). It
	 * does NOT release to employees and notifies no one; releasing happens from the grid. Lands the
	 * manager on the grid at the month's first week.
	 */
	@PostMapping("/team/schedule/{month}/send-to-grid")
	public String sendToGrid(@PathVariable String month, RedirectAttributes ra) {
		YearMonth ym = YearMonth.parse(month);
		try {
			scheduling.sendToGrid(currentUser.storeId(), currentUser.id(), ym);
			ra.addFlashAttribute("flash", "Sent to the weekly grid — still manager-only. Release it to employees from there.");
		} catch (DomainException e) {
			ra.addFlashAttribute("error", e.getMessage());
			return "redirect:/team/schedule/" + month;
		}
		return "redirect:/team/week?date=" + ym.atDay(1);
	}

	/**
	 * Publishes a scope of the month: {@code scope} = week (the viewed week), twoweeks, or month
	 * (default). The range is clamped to the month, so a month can be released week by week.
	 */
	@PostMapping("/team/schedule/{month}/publish")
	public String publish(@PathVariable String month, @RequestParam(defaultValue = "month") String scope,
			@RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate week,
			RedirectAttributes ra) {
		YearMonth ym = YearMonth.parse(month);
		LocalDate weekStart = (week != null ? week : ym.atDay(1)).with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));
		LocalDate monthStart = ym.atDay(1);
		LocalDate monthEnd = ym.atEndOfMonth();
		LocalDate from;
		LocalDate to;
		switch (scope) {
			case "week" -> {
				from = laterOf(weekStart, monthStart);
				to = earlierOf(weekStart.plusDays(6), monthEnd);
			}
			case "twoweeks" -> {
				from = laterOf(weekStart, monthStart);
				to = earlierOf(weekStart.plusDays(13), monthEnd);
			}
			default -> {
				from = monthStart;
				to = monthEnd;
			}
		}
		try {
			scheduling.publishRange(currentUser.storeId(), currentUser.id(), from, to);
			ra.addFlashAttribute("flash", "Published " + from + " – " + to + " — affected staff have been notified.");
		} catch (DomainException | OptimisticLockingFailureException e) {
			ra.addFlashAttribute("error", "Could not publish: " + e.getMessage());
		}
		return "redirect:/team/schedule/" + month + "?week=" + weekStart;
	}

	private static LocalDate laterOf(LocalDate a, LocalDate b) {
		return a.isAfter(b) ? a : b;
	}

	private static LocalDate earlierOf(LocalDate a, LocalDate b) {
		return a.isBefore(b) ? a : b;
	}

	/** Assigns an empty cell; repaints just that cell (HTMX). The month is derived from the day. */
	@PostMapping("/team/schedule/assign")
	public String assign(@RequestParam UUID employeeId,
			@RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate day, Model model) {
		try {
			scheduling.assignShift(currentUser.storeId(), currentUser.id(), employeeId, day);
		} catch (DomainException | OptimisticLockingFailureException e) {
			model.addAttribute("cellError", e.getMessage());
		}
		return repaintCell(employeeId, day, model);
	}

	/** Unassigns a shift; repaints the now-empty cell (HTMX). */
	@PostMapping("/team/schedule/shifts/{shiftId}/unassign")
	public String unassign(@PathVariable UUID shiftId, @RequestParam UUID employeeId,
			@RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate day, Model model) {
		try {
			scheduling.unassignShift(shiftId, currentUser.id(), currentUser.storeId());
		} catch (DomainException | OptimisticLockingFailureException e) {
			model.addAttribute("cellError", e.getMessage());
		}
		return repaintCell(employeeId, day, model);
	}

	/** Sets a shift's exact times; repaints the cell (HTMX). */
	@PostMapping("/team/schedule/shifts/{shiftId}/time")
	public String time(@PathVariable UUID shiftId, @RequestParam UUID employeeId,
			@RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate day,
			@RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.TIME) LocalTime start,
			@RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.TIME) LocalTime end, Model model) {
		try {
			scheduling.finalizeShiftTimes(shiftId, currentUser.id(), currentUser.storeId(), start, end);
		} catch (DomainException | OptimisticLockingFailureException e) {
			model.addAttribute("cellError", e.getMessage());
		}
		return repaintCell(employeeId, day, model);
	}

	// ---- grid assembly --------------------------------------------------------------

	/** Re-renders one cell from current server state (after an edit, success or error). */
	private String repaintCell(UUID employeeId, LocalDate day, Model model) {
		model.addAttribute("cell", buildCell(currentUser.storeId(), YearMonth.from(day), employeeId, day));
		return "team/_gridcell :: cell";
	}

	/**
	 * Pre-generate availability summary (spec Part 1, Step 1): submission progress + each employee's
	 * contract hours and submitted unavailable days + an at-a-glance per-day view of how many staff
	 * are free across the month (coverage pressure). Generation is allowed any time — this just makes
	 * the gaps visible first (non-submitters are treated as fully available, the neutral-state rule).
	 */
	private AvailabilityOverview availabilityOverview(UUID storeId, YearMonth month) {
		List<EmployeeSummary> roster = employees.activeEmployees(storeId);
		List<UUID> ids = roster.stream().map(EmployeeSummary::id).toList();
		Map<UUID, EmployeeUnavailability> submitted = availability.forMonth(ids, month);
		Map<UUID, Integer> hours = contracts.monthlyContractHours(ids);
		List<AvailabilityOverview.Line> lines = new ArrayList<>();
		Map<LocalDate, Integer> unavailablePerDay = new HashMap<>();
		int submittedCount = 0;
		for (EmployeeSummary e : roster) {
			EmployeeUnavailability u = submitted.get(e.id());
			boolean didSubmit = u != null && u.submitted();
			if (didSubmit) {
				submittedCount++;
				for (LocalDate d : u.unavailableDays()) {
					unavailablePerDay.merge(d, 1, Integer::sum);
				}
			}
			List<LocalDate> days = (u != null) ? u.unavailableDays() : List.of();
			lines.add(new AvailabilityOverview.Line(e.id(), e.fullName(), hours.getOrDefault(e.id(), 0), didSubmit, days));
		}
		LocalDate monthStart = month.atDay(1);
		LocalDate monthEnd = month.atEndOfMonth();
		Set<LocalDate> closed = storeClosures.closedDays(storeId, monthStart, monthEnd);
		int total = roster.size();
		List<AvailabilityOverview.Day> dayPressure = new ArrayList<>();
		for (LocalDate d = monthStart; !d.isAfter(monthEnd); d = d.plusDays(1)) {
			boolean isClosed = closed.contains(d);
			int available = isClosed ? 0 : total - unavailablePerDay.getOrDefault(d, 0);
			dayPressure.add(new AvailabilityOverview.Day(d.getDayOfMonth(), available, total, isClosed));
		}
		return new AvailabilityOverview(total, submittedCount, lines, dayPressure);
	}

	/** Per-week PUBLISHED/DRAFT state across the shown month, for the at-a-glance publish band. */
	private List<WeekBand> weekBands(UUID storeId, YearMonth month, LocalDate currentWeekStart) {
		LocalDate monthStart = month.atDay(1);
		LocalDate monthEnd = month.atEndOfMonth();
		List<WeekBand> bands = new ArrayList<>();
		int index = 1;
		for (LocalDate ws = monthStart.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY)); !ws.isAfter(monthEnd); ws = ws.plusDays(7)) {
			LocalDate we = ws.plusDays(6);
			LocalDate from = ws.isBefore(monthStart) ? monthStart : ws;
			LocalDate to = we.isAfter(monthEnd) ? monthEnd : we;
			boolean published = !scheduling.publishedShiftIdsInRange(storeId, from, to).isEmpty();
			bands.add(new WeekBand(ws, we, index++, published, ws.equals(currentWeekStart)));
		}
		return bands;
	}

	private EditGridView editGrid(UUID storeId, YearMonth month, LocalDate weekStart) {
		LocalDate weekEnd = weekStart.plusDays(6);
		StoreView store = stores.require(storeId);
		LocalDate today = storeTime.today(store.timezone());
		// Published shifts (live to staff) get a "Live" badge; editing one notifies. The whole grid is
		// editable for operational users now — publishing is no longer a lock (Part 1).
		boolean hasPublished = scheduling.scheduleStatus(storeId, month)
				.map(s -> s == ScheduleStatus.PUBLISHED).orElse(false);
		Set<UUID> publishedShiftIds = scheduling.publishedShiftIdsInRange(storeId, weekStart, weekEnd);

		Map<UUID, Map<LocalDate, DayStatusView>> statuses = byEmployeeAndDay(
				readModel.effectiveStatuses(storeId, weekStart, weekEnd));
		Set<LocalDate> closed = storeClosures.closedDays(storeId, weekStart, weekEnd);

		List<EditGridView.Day> days = new ArrayList<>();
		for (int i = 0; i < 7; i++) {
			LocalDate d = weekStart.plusDays(i);
			days.add(new EditGridView.Day(d, d.getDayOfMonth(),
					d.getDayOfWeek().getDisplayName(TextStyle.SHORT, Locale.ENGLISH),
					YearMonth.from(d).equals(month), d.equals(today), closed.contains(d)));
		}

		List<EditGridView.Row> rows = new ArrayList<>();
		for (EmployeeSummary e : employees.activeEmployees(storeId)) {
			Map<LocalDate, DayStatusView> mine = statuses.getOrDefault(e.id(), Map.of());
			List<EditGridView.EditCell> cells = new ArrayList<>();
			for (int i = 0; i < 7; i++) {
				LocalDate d = weekStart.plusDays(i);
				cells.add(EditCells.cell(e.id(), d, YearMonth.from(d).equals(month), mine.get(d),
						closed.contains(d), publishedShiftIds));
			}
			rows.add(new EditGridView.Row(e.id(), e.fullName(), 0, cells)); // hours shown via the deviation panel here
		}
		return new EditGridView(month, weekStart, weekEnd, true, hasPublished, days, rows);
	}

	/** Builds one cell directly from the read model (used for HTMX repaint). */
	private EditGridView.EditCell buildCell(UUID storeId, YearMonth month, UUID employeeId, LocalDate day) {
		Set<UUID> publishedShiftIds = scheduling.publishedShiftIdsInRange(storeId, day, day);
		boolean closed = storeClosures.closedDays(storeId, day, day).contains(day);
		DayStatusView v = readModel.effectiveStatuses(storeId, day, day).stream()
				.filter(x -> x.employeeId().equals(employeeId)).findFirst().orElse(null);
		return EditCells.cell(employeeId, day, YearMonth.from(day).equals(month), v, closed, publishedShiftIds);
	}

	private static Map<UUID, Map<LocalDate, DayStatusView>> byEmployeeAndDay(List<DayStatusView> views) {
		Map<UUID, Map<LocalDate, DayStatusView>> map = new HashMap<>();
		for (DayStatusView v : views) {
			map.computeIfAbsent(v.employeeId(), k -> new HashMap<>()).put(v.day(), v);
		}
		return map;
	}
}

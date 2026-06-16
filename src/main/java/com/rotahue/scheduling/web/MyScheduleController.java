/*
 * RotaHue — the employee's own schedule (/me/schedule monthly + /me/schedule/week weekly).
 *
 * The employee's READ-ONLY views of the published rota (UI prototype Screen 5, Feature 4):
 *   • monthly  — their own month, each working day showing exact times + the coworkers with them;
 *   • weekly   — the SAME days-as-columns, employees-as-rows team grid the manager sees, so an
 *                employee can read who works which day across the store — but with no controls.
 * Both reuse the shared day-cell fragment + DayStatus vocabulary (one source of truth, §4.4) and
 * show PUBLISHED assignments only (never a manager's unpublished draft). Employee-only via /me/**;
 * there are NO mutation endpoints here — scheduling stays manager-only, enforced server-side by
 * the URL role gate, not by hiding controls (§3.9). Coworkers are always scoped to the store.
 */
package com.rotahue.scheduling.web;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalTime;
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
import java.util.stream.Collectors;

import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;

import com.rotahue.identity.CurrentUser;
import com.rotahue.identity.EmployeeSummary;
import com.rotahue.identity.Employees;
import com.rotahue.org.EmployeeContracts;
import com.rotahue.org.StoreClosures;
import com.rotahue.org.StoreView;
import com.rotahue.org.Stores;
import com.rotahue.shared.readmodel.CellView;
import com.rotahue.shared.readmodel.DayStatusView;
import com.rotahue.shared.readmodel.ScheduleReadModel;
import com.rotahue.shared.time.StoreTime;

/**
 * Renders the signed-in employee's monthly calendar and weekly team grid (read-only).
 */
@Controller
public class MyScheduleController {

	private static final DateTimeFormatter HHMM = DateTimeFormatter.ofPattern("HH:mm");

	private final Stores stores;
	private final Employees employees;
	private final EmployeeContracts contracts;
	private final ScheduleReadModel readModel;
	private final StoreClosures storeClosures;
	private final StoreTime storeTime;
	private final CurrentUser currentUser;

	public MyScheduleController(Stores stores, Employees employees, EmployeeContracts contracts,
			ScheduleReadModel readModel, StoreClosures storeClosures, StoreTime storeTime, CurrentUser currentUser) {
		this.stores = stores;
		this.employees = employees;
		this.contracts = contracts;
		this.readModel = readModel;
		this.storeClosures = storeClosures;
		this.storeTime = storeTime;
		this.currentUser = currentUser;
	}

	/**
	 * @param month the month to show as {@code yyyy-MM}; defaults to the store's current month
	 */
	@GetMapping("/me/schedule")
	public String mySchedule(@RequestParam(required = false) String month, Model model) {
		UUID employeeId = currentUser.id();
		StoreView store = stores.require(currentUser.storeId());
		LocalDate today = storeTime.today(store.timezone());
		YearMonth ym = (month != null) ? YearMonth.parse(month) : YearMonth.from(today);

		LocalDate monthStart = ym.atDay(1);
		LocalDate monthEnd = ym.atEndOfMonth();
		// Pad to whole weeks (Monday-first) so the grid is rectangular.
		LocalDate firstCell = monthStart.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));
		LocalDate lastCell = monthEnd.with(TemporalAdjusters.nextOrSame(DayOfWeek.SUNDAY));

		Map<LocalDate, DayStatusView> byDay = byDay(
				readModel.publishedStatusesForEmployee(employeeId, monthStart, monthEnd));
		Set<LocalDate> closedDays = storeClosures.closedDays(currentUser.storeId(), monthStart, monthEnd);
		Map<LocalDate, List<Coworker>> coworkers = coworkersByDay(currentUser.storeId(), employeeId, monthStart, monthEnd);

		List<CalendarView.Cell> cells = new ArrayList<>();
		for (LocalDate d = firstCell; !d.isAfter(lastCell); d = d.plusDays(1)) {
			boolean inMonth = YearMonth.from(d).equals(ym);
			// Status only applies to in-month days; padding days render blank.
			DayStatusView status = inMonth ? byDay.get(d) : null;
			boolean closedDay = inMonth && closedDays.contains(d);
			List<Coworker> dayCoworkers = inMonth ? coworkers.getOrDefault(d, List.of()) : List.of();
			cells.add(new CalendarView.Cell(d, d.getDayOfMonth(), inMonth, d.equals(today),
					Cells.of(status, closedDay), dayCoworkers));
		}

		// Any staff member may view their own calendar — including a non-scheduled manager/assistant
		// with no contract profile — so resolve hours leniently (0 when they have none).
		int contractHours = contracts.monthlyContractHours(Set.of(employeeId)).getOrDefault(employeeId, 0);
		int bookedHours = 0; // the hours meter is populated separately; not part of Feature 4

		model.addAttribute("cal", new CalendarView(ym, store, cells, bookedHours, contractHours,
				ym.minusMonths(1), ym.plusMonths(1)));
		model.addAttribute("monthLabel",
				ym.getMonth().getDisplayName(TextStyle.FULL, Locale.ENGLISH) + " " + ym.getYear());
		return "me/schedule";
	}

	/**
	 * The weekly team grid as the employee sees it (Feature 4): the same days-as-columns,
	 * employees-as-rows grid as the manager, read-only and PUBLISHED-only, so an employee can see
	 * who works which day. The employee's own row is marked "(you)".
	 *
	 * @param date any day within the desired week; defaults to the store's today
	 */
	@GetMapping("/me/schedule/week")
	public String myWeek(@RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date,
			Model model) {
		UUID employeeId = currentUser.id();
		UUID storeId = currentUser.storeId();
		StoreView store = stores.require(storeId);
		LocalDate today = storeTime.today(store.timezone());
		LocalDate reference = (date != null) ? date : today;
		LocalDate weekStart = reference.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));
		LocalDate weekEnd = weekStart.plusDays(6);

		List<EmployeeSummary> roster = employees.activeEmployees(storeId);
		Map<UUID, Integer> hours = contracts.monthlyContractHours(roster.stream().map(EmployeeSummary::id).toList());
		// Full team colours (🟪 sick / 🟦 holiday / 🟥 unavailable + published 🟩), so employees see
		// who's off — not just who's working. Green is published-only, so a draft rota never leaks.
		Map<UUID, Map<LocalDate, DayStatusView>> published = byEmployeeAndDay(
				readModel.publishedStatusesForStore(storeId, weekStart, weekEnd));
		Set<LocalDate> closedDays = storeClosures.closedDays(storeId, weekStart, weekEnd);

		List<WeekGridView.Day> days = new ArrayList<>();
		for (int i = 0; i < 7; i++) {
			LocalDate d = weekStart.plusDays(i);
			days.add(new WeekGridView.Day(d, d.getDayOfMonth(),
					d.getDayOfWeek().getDisplayName(TextStyle.SHORT, Locale.ENGLISH), d.equals(today)));
		}

		List<WeekGridView.Row> rows = new ArrayList<>();
		for (EmployeeSummary e : roster) {
			Map<LocalDate, DayStatusView> theirs = published.getOrDefault(e.id(), Map.of());
			List<CellView> cells = new ArrayList<>();
			for (int i = 0; i < 7; i++) {
				LocalDate d = weekStart.plusDays(i);
				cells.add(Cells.of(theirs.get(d), closedDays.contains(d)));
			}
			String name = e.id().equals(employeeId) ? e.fullName() + " (you)" : e.fullName();
			rows.add(new WeekGridView.Row(e.id(), name, hours.getOrDefault(e.id(), 0), cells));
		}

		model.addAttribute("grid", new WeekGridView(store, weekStart, weekEnd, days, rows));
		model.addAttribute("prevDate", weekStart.minusDays(7));
		model.addAttribute("nextDate", weekStart.plusDays(7));
		return "me/week";
	}

	/**
	 * The coworkers working each day in the store over the range — every published assignment
	 * grouped by day, minus the employee themselves. Names are resolved here (web layer) via the
	 * Identity roster, so the read model stays name-free (§1.5). Store-scoped, so an employee only
	 * ever sees coworkers from their own store.
	 */
	private Map<LocalDate, List<Coworker>> coworkersByDay(UUID storeId, UUID selfId, LocalDate from, LocalDate to) {
		Map<UUID, String> names = namesFor(storeId);
		Map<LocalDate, List<Coworker>> byDay = new HashMap<>();
		for (DayStatusView v : readModel.publishedAssignmentsForStore(storeId, from, to)) {
			if (v.employeeId().equals(selfId)) {
				continue; // that's me, not a coworker
			}
			byDay.computeIfAbsent(v.day(), d -> new ArrayList<>())
					.add(new Coworker(names.getOrDefault(v.employeeId(), "Teammate"), timeLabel(v)));
		}
		return byDay;
	}

	private Map<UUID, String> namesFor(UUID storeId) {
		return employees.activeEmployees(storeId).stream()
				.collect(Collectors.toMap(EmployeeSummary::id, EmployeeSummary::fullName));
	}

	private static String timeLabel(DayStatusView v) {
		if (v.startTime() == null || v.endTime() == null) {
			return "Time not set";
		}
		return HHMM.format(v.startTime()) + "–" + HHMM.format(v.endTime());
	}

	private static Map<LocalDate, DayStatusView> byDay(List<DayStatusView> views) {
		Map<LocalDate, DayStatusView> map = new HashMap<>();
		for (DayStatusView v : views) {
			map.put(v.day(), v);
		}
		return map;
	}

	/** Groups store-wide assignments into {@code employeeId -> (day -> status)} for fast cell lookup. */
	private static Map<UUID, Map<LocalDate, DayStatusView>> byEmployeeAndDay(List<DayStatusView> views) {
		Map<UUID, Map<LocalDate, DayStatusView>> map = new HashMap<>();
		for (DayStatusView v : views) {
			map.computeIfAbsent(v.employeeId(), k -> new HashMap<>()).put(v.day(), v);
		}
		return map;
	}
}

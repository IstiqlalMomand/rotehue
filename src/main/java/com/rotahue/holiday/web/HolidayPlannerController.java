/*
 * RotaHue — the employee's holiday planner (/me/holidays, UI prototype Screen 7, UC3).
 *
 * Shows the annual allowance meter + the year's requests, and an add-a-period form whose
 * 33/14 feedback is computed live by the server (the HTMX `preview` call) — the trickiest
 * rules become pre-submit guidance, not a back-end rejection (§4.3). On submit the planner
 * re-renders with the new request (or an inline error). Employee-only via /me/**.
 */
package com.rotahue.holiday.web;

import java.time.LocalDate;
import java.time.Year;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;

import com.rotahue.holiday.application.HolidayRequestView;
import com.rotahue.holiday.application.HolidayService;
import com.rotahue.identity.CurrentUser;
import com.rotahue.org.SchedulerSettings;
import com.rotahue.org.StoreView;
import com.rotahue.org.Stores;
import com.rotahue.shared.error.BusinessRuleException;
import com.rotahue.shared.time.StoreTime;

/**
 * Serves and updates the annual holiday planner.
 */
@Controller
@RequestMapping("/me/holidays")
public class HolidayPlannerController {

	private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("MMM d, yyyy");

	private final HolidayService holidays;
	private final SchedulerSettings settings;
	private final Stores stores;
	private final StoreTime storeTime;
	private final CurrentUser currentUser;

	public HolidayPlannerController(HolidayService holidays, SchedulerSettings settings, Stores stores,
			StoreTime storeTime, CurrentUser currentUser) {
		this.holidays = holidays;
		this.settings = settings;
		this.stores = stores;
		this.storeTime = storeTime;
		this.currentUser = currentUser;
	}

	@GetMapping
	public String planner(@RequestParam(required = false) Integer year, Model model) {
		populate(model, resolveYear(year));
		return "me/holidays";
	}

	/** Live HTMX feedback as the date range changes. */
	@GetMapping("/preview")
	public String preview(@RequestParam int year,
			@RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate start,
			@RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate end,
			Model model) {
		model.addAttribute("preview", holidays.preview(currentUser.id(), currentUser.storeId(), year, start, end));
		return "me/holidays :: preview";
	}

	@PostMapping("/submit")
	public String submit(@RequestParam int year,
			@RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate start,
			@RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate end,
			Model model) {
		StoreView store = stores.require(currentUser.storeId());
		try {
			holidays.request(currentUser.id(), currentUser.storeId(), year, start, end, storeTime.today(store.timezone()));
		} catch (BusinessRuleException e) {
			model.addAttribute("submitError", e.getMessage());
		}
		populate(model, year);
		return "me/holidays :: planner";
	}

	/** Withdraws a still-pending request, then re-renders the planner (Feature 3). */
	@PostMapping("/{id}/withdraw")
	public String withdraw(@PathVariable UUID id, @RequestParam int year, Model model) {
		holidays.withdraw(currentUser.id(), id);
		populate(model, year);
		return "me/holidays :: planner";
	}

	private int resolveYear(Integer requested) {
		StoreView store = stores.require(currentUser.storeId());
		int nextYear = storeTime.today(store.timezone()).getYear() + 1;
		return (requested != null) ? requested : nextYear;
	}

	private void populate(Model model, int year) {
		StoreView store = stores.require(currentUser.storeId());
		LocalDate today = storeTime.today(store.timezone());
		boolean windowOpen = today.getMonthValue() >= 11 && year == today.getYear() + 1;

		List<HolidayRequestView> requests = holidays.requestsFor(currentUser.id(), year);
		// Pre-format each decided request's decision date (store-local) so the template stays simple.
		Map<UUID, String> decidedOn = requests.stream()
				.filter(r -> r.decidedAt() != null)
				.collect(Collectors.toMap(HolidayRequestView::id,
						r -> DATE.format(r.decidedAt().atZone(store.timezone()))));

		model.addAttribute("year", year);
		model.addAttribute("windowOpen", windowOpen);
		model.addAttribute("allowance", holidays.allowance(currentUser.id(), currentUser.storeId(), year));
		model.addAttribute("requests", requests);
		model.addAttribute("decidedOn", decidedOn);
		model.addAttribute("maxConsecutive", settings.forStore(currentUser.storeId()).maxConsecutiveHolidayDays());
		// Sensible default dates for the add form: the first of next year (or the year itself).
		model.addAttribute("defaultStart", Year.of(year).atDay(1));
	}
}

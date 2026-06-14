/*
 * RotaHue — the employee's availability editor (/me/availability, UI prototype Screen 6, UC1).
 *
 * Drag-to-select days you can't work; non-selected days stay 🟨 Not scheduled — you're never
 * assumed available (§2.1). The selection is the one genuinely client-side widget (Alpine
 * range-picker, §4.5); on save/submit it HTMX-posts the chosen days and the server
 * re-renders authoritatively. Employee-only via /me/** and keyed to the signed-in employee.
 */
package com.rotahue.availability.web;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.format.TextStyle;
import java.time.temporal.TemporalAdjusters;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;

import com.rotahue.availability.application.AvailabilityService;
import com.rotahue.availability.application.AvailabilitySubmissionView;
import com.rotahue.availability.domain.SubmissionStatus;
import com.rotahue.identity.CurrentUser;
import com.rotahue.org.StoreView;
import com.rotahue.org.Stores;
import com.rotahue.shared.time.StoreTime;

/**
 * Serves and saves the employee's monthly unavailability.
 */
@Controller
@RequestMapping("/me/availability")
public class AvailabilityEditorController {

	private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("MMM d, yyyy");

	private final AvailabilityService availability;
	private final Stores stores;
	private final StoreTime storeTime;
	private final CurrentUser currentUser;

	public AvailabilityEditorController(AvailabilityService availability, Stores stores, StoreTime storeTime,
			CurrentUser currentUser) {
		this.availability = availability;
		this.stores = stores;
		this.storeTime = storeTime;
		this.currentUser = currentUser;
	}

	@GetMapping
	public String editor(@RequestParam(required = false) String month, Model model) {
		model.addAttribute("editor", buildView(month));
		return "me/availability";
	}

	@PostMapping("/save")
	public String save(@RequestParam String month,
			@RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) List<LocalDate> days,
			Model model) {
		YearMonth target = YearMonth.parse(month);
		availability.saveSelection(currentUser.id(), target, currentMonth(), toSet(days));
		model.addAttribute("editor", buildView(month));
		return "me/availability :: editor";
	}

	@PostMapping("/submit")
	public String submit(@RequestParam String month,
			@RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) List<LocalDate> days,
			Model model) {
		YearMonth target = YearMonth.parse(month);
		availability.submit(currentUser.id(), target, currentMonth(), toSet(days));
		model.addAttribute("editor", buildView(month));
		return "me/availability :: editor";
	}

	/** Withdraws (deletes) the not-yet-decided submission for the month, then re-renders (Feature 3). */
	@PostMapping("/withdraw")
	public String withdraw(@RequestParam String month, Model model) {
		availability.withdraw(currentUser.id(), YearMonth.parse(month));
		model.addAttribute("editor", buildView(month));
		return "me/availability :: editor";
	}

	/** Builds the editor view for the target month (defaults to next month). */
	private AvailabilityEditorView buildView(String monthParam) {
		YearMonth current = currentMonth();
		YearMonth target = (monthParam != null) ? YearMonth.parse(monthParam) : current.plusMonths(1);
		boolean windowOpen = target.isAfter(current);

		AvailabilitySubmissionView submission = availability.find(currentUser.id(), target).orElse(null);
		SubmissionStatus status = (submission != null) ? submission.status() : SubmissionStatus.DRAFT;
		List<LocalDate> selected = (submission != null) ? submission.days() : List.of();
		// Editable (and withdrawable) while not yet decided — after submit the calendar stays open (Feature 3).
		boolean notYetDecided = status == SubmissionStatus.DRAFT || status == SubmissionStatus.PENDING;
		boolean editable = windowOpen && notYetDecided;
		boolean withdrawable = submission != null && notYetDecided;

		return new AvailabilityEditorView(target, label(target), windowOpen, editable, withdrawable, status, selected,
				toJsArray(selected), buildCells(target), statusRows());
	}

	/** The month's calendar cells, padded to whole Monday-first weeks. */
	private static List<AvailabilityEditorView.Cell> buildCells(YearMonth month) {
		LocalDate first = month.atDay(1).with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));
		LocalDate last = month.atEndOfMonth().with(TemporalAdjusters.nextOrSame(DayOfWeek.SUNDAY));
		List<AvailabilityEditorView.Cell> cells = new ArrayList<>();
		for (LocalDate d = first; !d.isAfter(last); d = d.plusDays(1)) {
			cells.add(new AvailabilityEditorView.Cell(d.getDayOfMonth(), YearMonth.from(d).equals(month), d.toString()));
		}
		return cells;
	}

	/** Renders the selected dates as a JS array literal (single-quoted) to seed Alpine. */
	private static String toJsArray(List<LocalDate> days) {
		return days.stream().map(d -> "'" + d + "'").collect(Collectors.joining(",", "[", "]"));
	}

	/** The employee's submissions across months, each with a status + decision/submission date (Feature 3). */
	private List<AvailabilityEditorView.StatusRow> statusRows() {
		ZoneId zone = stores.require(currentUser.storeId()).timezone();
		return availability.mySubmissions(currentUser.id()).stream()
				.map(s -> new AvailabilityEditorView.StatusRow(label(s.month()), s.status(), s.days().size(), when(s, zone)))
				.toList();
	}

	private static String when(AvailabilitySubmissionView s, ZoneId zone) {
		if (s.decidedAt() != null) {
			return "Decided " + DATE.format(s.decidedAt().atZone(zone));
		}
		if (s.submittedAt() != null) {
			return "Submitted " + DATE.format(s.submittedAt().atZone(zone));
		}
		return "Draft";
	}

	private static String label(YearMonth month) {
		return month.getMonth().getDisplayName(TextStyle.FULL, Locale.ENGLISH) + " " + month.getYear();
	}

	private YearMonth currentMonth() {
		StoreView store = stores.require(currentUser.storeId());
		return YearMonth.from(storeTime.today(store.timezone()));
	}

	private static Set<LocalDate> toSet(List<LocalDate> days) {
		return (days == null) ? Set.of() : Set.copyOf(days);
	}
}

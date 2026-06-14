/*
 * RotaHue — staffing settings controller (UC5, UI prototype Screen 4).
 *
 * Manager-only (gated by /settings/** in SecurityConfig), scoped to the manager's own
 * store via CurrentUser. The weekday pattern + scheduler config save together as one form
 * (standard POST→redirect→GET); date overrides are managed inline via HTMX fragment swaps
 * (§4.3). Field validation re-renders the form with inline messages rather than erroring.
 */
package com.rotahue.org.web;

import java.time.LocalDate;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import com.rotahue.identity.CurrentUser;
import com.rotahue.org.SchedulerSettings;
import com.rotahue.org.StaffingTargets;
import com.rotahue.org.StoreClosures;
import com.rotahue.org.Stores;

import jakarta.validation.Valid;

/**
 * Serves and saves the staffing targets + scheduler config screen.
 */
@Controller
@RequestMapping("/settings/staffing")
public class SettingsStaffingController {

	private final Stores stores;
	private final SchedulerSettings settings;
	private final StaffingTargets targets;
	private final StoreClosures closures;
	private final CurrentUser currentUser;

	public SettingsStaffingController(Stores stores, SchedulerSettings settings, StaffingTargets targets,
			StoreClosures closures, CurrentUser currentUser) {
		this.stores = stores;
		this.settings = settings;
		this.targets = targets;
		this.closures = closures;
		this.currentUser = currentUser;
	}

	/** Renders the screen, pre-populating the form from current settings (unless re-rendering errors). */
	@GetMapping
	public String view(Model model) {
		UUID storeId = currentUser.storeId();
		if (!model.containsAttribute("form")) {
			model.addAttribute("form", StaffingForm.from(settings.forStore(storeId), targets.weekdayPattern(storeId)));
		}
		addCommon(model, storeId);
		return "settings/staffing";
	}

	/** Saves the weekday pattern + config atomically; on validation failure re-renders inline errors. */
	@PostMapping
	public String save(@Valid @org.springframework.web.bind.annotation.ModelAttribute("form") StaffingForm form,
			BindingResult result, Model model, RedirectAttributes ra) {
		if (!result.hasErrors()) {
			crossFieldChecks(form, result);
		}
		if (result.hasErrors()) {
			addCommon(model, currentUser.storeId());
			return "settings/staffing"; // keep submitted values + show th:errors (§4.3)
		}
		UUID storeId = currentUser.storeId();
		targets.saveWeekdayPattern(storeId, form.weekdayMap());
		settings.update(storeId, form.toConfigView());
		ra.addFlashAttribute("saved", true);
		return "redirect:/settings/staffing";
	}

	/** Adds (or updates) a date override, then swaps the overrides list fragment back in. */
	@PostMapping("/overrides")
	public String addOverride(@RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date,
			@RequestParam int headcount, Model model) {
		UUID storeId = currentUser.storeId();
		targets.addOverride(storeId, date, headcount);
		model.addAttribute("overrides", targets.overrides(storeId));
		return "settings/staffing :: overridesList";
	}

	/** Removes a date override, then swaps the overrides list fragment back in. */
	@PostMapping("/overrides/{id}/delete")
	public String removeOverride(@PathVariable UUID id, Model model) {
		targets.removeOverride(id);
		model.addAttribute("overrides", targets.overrides(currentUser.storeId()));
		return "settings/staffing :: overridesList";
	}

	/** Saves the recurring weekday closures (the checked boxes), then redirects (Feature 2). */
	@PostMapping("/closures")
	public String saveClosures(@RequestParam(name = "closedWeekday", required = false) List<Integer> closedWeekdays,
			RedirectAttributes ra) {
		closures.setClosedWeekdays(currentUser.storeId(),
				closedWeekdays == null ? Set.of() : new HashSet<>(closedWeekdays));
		ra.addFlashAttribute("saved", true);
		return "redirect:/settings/staffing";
	}

	/** Adds (or relabels) a specific-date closure, then swaps the closures list fragment back in. */
	@PostMapping("/closures/overrides")
	public String addClosure(@RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date,
			@RequestParam(required = false) String label, Model model) {
		UUID storeId = currentUser.storeId();
		closures.addOverride(storeId, date, label);
		model.addAttribute("closureOverrides", closures.overrides(storeId));
		return "settings/staffing :: closuresList";
	}

	/** Removes a specific-date closure, then swaps the closures list fragment back in. */
	@PostMapping("/closures/overrides/{id}/delete")
	public String removeClosure(@PathVariable UUID id, Model model) {
		closures.removeOverride(id);
		model.addAttribute("closureOverrides", closures.overrides(currentUser.storeId()));
		return "settings/staffing :: closuresList";
	}

	private void addCommon(Model model, UUID storeId) {
		model.addAttribute("store", stores.require(storeId));
		model.addAttribute("overrides", targets.overrides(storeId));
		model.addAttribute("closedWeekdays", closures.closedWeekdays(storeId));
		model.addAttribute("closureOverrides", closures.overrides(storeId));
	}

	/** Cross-field rules the single-field annotations can't express (also DB-enforced). */
	private void crossFieldChecks(StaffingForm f, BindingResult result) {
		if (f.getMinShiftHours() != null && f.getNominalShiftHours() != null && f.getMaxShiftHours() != null
				&& (f.getMinShiftHours().compareTo(f.getNominalShiftHours()) > 0
						|| f.getNominalShiftHours().compareTo(f.getMaxShiftHours()) > 0)) {
			result.rejectValue("nominalShiftHours", "shiftHours.order", "Must satisfy min ≤ nominal ≤ max.");
		}
		if (f.getMaxConsecutiveHolidayDays() > f.getMaxHolidayDaysPerYear()) {
			result.rejectValue("maxConsecutiveHolidayDays", "holiday.order",
					"The consecutive limit cannot exceed the annual limit.");
		}
	}
}

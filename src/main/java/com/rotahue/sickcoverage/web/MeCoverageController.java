/*
 * RotaHue — the employee's sick + coverage surfaces (UI prototype Screens 5/8, UC8/UC10).
 *
 * Report sick (a date range → 🟪 + vacated shifts) and the Open shifts board (only shifts the
 * employee is eligible to cover, with a Volunteer action). Employee-only (the volunteer
 * endpoint isn't under /me/**, so it's guarded by method security too).
 */
package com.rotahue.sickcoverage.web;

import java.time.LocalDate;
import java.util.UUID;

import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import com.rotahue.identity.CurrentUser;
import com.rotahue.org.Stores;
import com.rotahue.shared.error.BusinessRuleException;
import com.rotahue.shared.error.DomainException;
import com.rotahue.shared.time.StoreTime;
import com.rotahue.sickcoverage.application.SickCoverageService;

/**
 * Serves the employee's open-shifts board and report-sick flow.
 */
@Controller
@PreAuthorize("isAuthenticated()") // self-service: any staff member; eligibility is re-checked per shift
public class MeCoverageController {

	private final SickCoverageService coverage;
	private final Stores stores;
	private final StoreTime storeTime;
	private final CurrentUser currentUser;

	public MeCoverageController(SickCoverageService coverage, Stores stores, StoreTime storeTime,
			CurrentUser currentUser) {
		this.coverage = coverage;
		this.stores = stores;
		this.storeTime = storeTime;
		this.currentUser = currentUser;
	}

	@GetMapping("/me/open-shifts")
	public String openShifts(Model model) {
		model.addAttribute("shifts", coverage.openShiftsFor(currentUser.id(), currentUser.storeId()));
		return "me/open-shifts";
	}

	/** Volunteer for an open shift, then repaint the board. */
	@PostMapping("/open-shifts/{shiftId}/volunteers")
	public String volunteer(@PathVariable UUID shiftId, Model model) {
		coverage.volunteer(currentUser.id(), shiftId);
		model.addAttribute("shifts", coverage.openShiftsFor(currentUser.id(), currentUser.storeId()));
		return "me/open-shifts :: board";
	}

	@GetMapping("/me/sick")
	public String sickForm(Model model) {
		model.addAttribute("today", today());
		// The employee's recent sick reports — their review status, plus correction controls on the
		// ones still in effect (early recovery / wrong dates / reported in error).
		model.addAttribute("mySickLeave", coverage.mySickLeave(currentUser.id()));
		return "me/sick";
	}

	@PostMapping("/me/sick")
	public String reportSick(@RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
			@RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to, RedirectAttributes ra) {
		try {
			coverage.reportSick(currentUser.id(), currentUser.storeId(), from, to, today());
			ra.addFlashAttribute("flash", "Sick leave recorded. Any affected shifts are now open for coverage.");
			return "redirect:/me/schedule";
		} catch (DomainException e) {
			ra.addFlashAttribute("error", e.getMessage());
			return "redirect:/me/sick";
		}
	}

	/**
	 * Corrects the employee's own sick leave: {@code action=shorten} keeps days up to {@code
	 * newLastDay}; {@code action=cancel} removes today and every later sick day. Ownership/role are
	 * enforced in the service (here the leave is always the signed-in user's own).
	 */
	@PostMapping("/me/sick/correct")
	public String correctSick(@RequestParam UUID sickLeaveId, @RequestParam String action,
			@RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate newLastDay,
			RedirectAttributes ra) {
		LocalDate today = today();
		try {
			// Cancel = keep only already-elapsed days, so the new last day is yesterday.
			LocalDate newThrough = "cancel".equals(action) ? today.minusDays(1) : newLastDay;
			if (newThrough == null) {
				throw new BusinessRuleException("Choose the last day you're unwell.");
			}
			coverage.correctSickLeave(currentUser.id(), currentUser.isOperational(), currentUser.storeId(),
					sickLeaveId, newThrough, today);
			ra.addFlashAttribute("flash",
					"Sick leave updated. Any shifts that were still open are back on your schedule.");
			return "redirect:/me/schedule";
		} catch (DomainException e) {
			ra.addFlashAttribute("error", e.getMessage());
			return "redirect:/me/sick";
		}
	}

	private LocalDate today() {
		return storeTime.today(stores.require(currentUser.storeId()).timezone());
	}
}

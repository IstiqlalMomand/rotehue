/*
 * RotaHue — the Coverage tab of the approvals queue (/approvals/coverage, UI prototype Screen 3, UC11).
 *
 * Manager-only. Lists open shifts and their volunteers; approving one fills the shift (🟩),
 * tells the others, and is audited — all race-free under a row lock in the service. A
 * full-refresh redirect keeps the queue truthful (the filled shift drops off).
 */
package com.rotahue.sickcoverage.web;

import java.util.UUID;

import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import com.rotahue.identity.CurrentUser;
import com.rotahue.shared.error.DomainException;
import com.rotahue.sickcoverage.application.SickCoverageService;

/**
 * Serves the coverage queue and processes coverage approvals.
 */
@Controller
@PreAuthorize("hasAnyRole('MANAGER', 'ASSISTANT_MANAGER')")
public class CoverageApprovalsController {

	private final SickCoverageService coverage;
	private final CurrentUser currentUser;

	public CoverageApprovalsController(SickCoverageService coverage, CurrentUser currentUser) {
		this.coverage = coverage;
		this.currentUser = currentUser;
	}

	@GetMapping("/approvals/coverage")
	public String queue(Model model) {
		model.addAttribute("reviews", coverage.coverageQueue(currentUser.storeId()));
		return "approvals/coverage";
	}

	@PostMapping("/open-shifts/{shiftId}/approve")
	public String approve(@PathVariable UUID shiftId, @RequestParam UUID volunteerId, RedirectAttributes ra) {
		try {
			coverage.approveCoverage(shiftId, volunteerId, currentUser.id(), currentUser.storeId());
			ra.addFlashAttribute("flash", "Coverage approved — the shift is filled.");
		} catch (DomainException | OptimisticLockingFailureException e) {
			ra.addFlashAttribute("error", "Could not approve: " + e.getMessage());
		}
		return "redirect:/approvals/coverage";
	}
}

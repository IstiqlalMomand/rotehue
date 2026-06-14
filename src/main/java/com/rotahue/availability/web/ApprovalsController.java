/*
 * RotaHue — the manager's approvals queue (/approvals, UI prototype Screen 3, UC2).
 *
 * For Step 8 it serves the Availability tab; the Holiday and Coverage tabs activate in
 * Steps 9 and 11. A decision performs the transition then re-renders just that row (the
 * canonical "approve → repaint the row" round-trip, §4.3). The queue is store-scoped (only
 * this manager's employees), and decisions are re-checked against that store (§3.9).
 */
package com.rotahue.availability.web;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;

import com.rotahue.availability.application.AvailabilityService;
import com.rotahue.availability.application.AvailabilitySubmissionView;
import com.rotahue.identity.ApprovalAuthority;
import com.rotahue.identity.CurrentUser;
import com.rotahue.identity.EmployeeSummary;
import com.rotahue.identity.Employees;

/**
 * Serves the approvals queue and processes availability decisions.
 */
@Controller
@PreAuthorize("hasAnyRole('MANAGER', 'ASSISTANT_MANAGER')") // operational; the decision endpoint isn't under a manager URL prefix
public class ApprovalsController {

	private final AvailabilityService availability;
	private final Employees employees;
	private final ApprovalAuthority approvalAuthority;
	private final CurrentUser currentUser;

	public ApprovalsController(AvailabilityService availability, Employees employees,
			ApprovalAuthority approvalAuthority, CurrentUser currentUser) {
		this.availability = availability;
		this.employees = employees;
		this.approvalAuthority = approvalAuthority;
		this.currentUser = currentUser;
	}

	@GetMapping("/approvals")
	public String queue(Model model) {
		Map<UUID, String> names = storeEmployeeNames();
		// Show only requests this viewer may decide (Part C): an assistant sees employees' requests,
		// a manager sees everyone's. The decision endpoint re-enforces this server-side regardless.
		List<ApprovalRowView> rows = availability.pendingFor(names.keySet()).stream()
				.filter(v -> approvalAuthority.canApproveTimeOff(currentUser.role(), v.employeeId()))
				.map(v -> toRow(v, names))
				.toList();
		model.addAttribute("rows", rows);
		return "approvals/queue";
	}

	/**
	 * Approve (with the checked subset of days, UC2 ext 4a) or reject, then repaint the row.
	 */
	@PostMapping("/availability-submissions/{id}/decision")
	public String decide(@PathVariable UUID id, @RequestParam String decision,
			@RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) List<LocalDate> days,
			Model model) {
		Map<UUID, String> names = storeEmployeeNames();
		Set<UUID> storeIds = names.keySet();
		AvailabilitySubmissionView result = "approve".equals(decision)
				? availability.approve(id, currentUser.id(), currentUser.role(), storeIds, toSet(days))
				: availability.reject(id, currentUser.id(), currentUser.role(), storeIds);
		model.addAttribute("row", toRow(result, names));
		return "approvals/queue :: row";
	}

	private Map<UUID, String> storeEmployeeNames() {
		return employees.activeEmployees(currentUser.storeId()).stream()
				.collect(Collectors.toMap(EmployeeSummary::id, EmployeeSummary::fullName));
	}

	private static ApprovalRowView toRow(AvailabilitySubmissionView v, Map<UUID, String> names) {
		return new ApprovalRowView(v.id(), names.getOrDefault(v.employeeId(), "Unknown"), v.month(), v.days(),
				v.status());
	}

	private static Set<LocalDate> toSet(List<LocalDate> days) {
		return (days == null) ? Set.of() : Set.copyOf(days);
	}
}

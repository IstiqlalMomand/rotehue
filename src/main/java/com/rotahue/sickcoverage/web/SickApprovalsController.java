/*
 * RotaHue — the Sick tab of the approvals queue (/approvals/sick, sick approval workflow).
 *
 * Manager/assistant review of reported sick leave (Option B: the leave is already in effect; this
 * confirms or rejects it). Routing follows the approval-authority chain — an assistant may decide
 * an employee's sick leave but never a peer's or a manager's — and the decision endpoint re-enforces
 * it server-side. Rejecting reverses the effect via the sick-undo revert rules. A decision repaints
 * just that row (§4.3). Store-scoped.
 */
package com.rotahue.sickcoverage.web;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;

import com.rotahue.identity.ApprovalAuthority;
import com.rotahue.identity.CurrentUser;
import com.rotahue.identity.EmployeeSummary;
import com.rotahue.identity.Employees;
import com.rotahue.sickcoverage.application.SickCoverageService;
import com.rotahue.sickcoverage.domain.SickLeaveRow;

/**
 * Serves the sick-leave approvals queue and processes decisions.
 */
@Controller
@PreAuthorize("hasAnyRole('MANAGER', 'ASSISTANT_MANAGER')")
public class SickApprovalsController {

	private final SickCoverageService coverage;
	private final Employees employees;
	private final ApprovalAuthority approvalAuthority;
	private final CurrentUser currentUser;

	public SickApprovalsController(SickCoverageService coverage, Employees employees,
			ApprovalAuthority approvalAuthority, CurrentUser currentUser) {
		this.coverage = coverage;
		this.employees = employees;
		this.approvalAuthority = approvalAuthority;
		this.currentUser = currentUser;
	}

	@GetMapping("/approvals/sick")
	public String queue(Model model) {
		Map<UUID, String> names = storeEmployeeNames();
		// Show only requests this viewer may decide (Part C); the decision endpoint re-enforces it.
		List<SickApprovalRowView> rows = coverage.pendingSickLeave(names.keySet()).stream()
				.filter(v -> approvalAuthority.canApproveTimeOff(currentUser.role(), v.employeeId()))
				.map(v -> toRow(v, names))
				.toList();
		model.addAttribute("rows", rows);
		return "approvals/sick";
	}

	@PostMapping("/sick-leaves/{id}/decision")
	public String decide(@PathVariable UUID id, @RequestParam String decision, Model model) {
		Map<UUID, String> names = storeEmployeeNames();
		SickLeaveRow result = "approve".equals(decision)
				? coverage.approveSickLeave(id, currentUser.id(), currentUser.role(), currentUser.storeId())
				: coverage.rejectSickLeave(id, currentUser.id(), currentUser.role(), currentUser.storeId());
		model.addAttribute("row", toRow(result, names));
		return "approvals/sick :: row";
	}

	private Map<UUID, String> storeEmployeeNames() {
		return employees.activeEmployees(currentUser.storeId()).stream()
				.collect(Collectors.toMap(EmployeeSummary::id, EmployeeSummary::fullName));
	}

	private static SickApprovalRowView toRow(SickLeaveRow v, Map<UUID, String> names) {
		return new SickApprovalRowView(v.id(), names.getOrDefault(v.employeeId(), "Unknown"), v.start(), v.end(),
				v.status());
	}
}

/*
 * RotaHue — the Holiday tab of the approvals queue (/approvals/holiday, UI prototype Screen 3, UC4).
 *
 * Manager-only. Approving a request makes its dates 🟦 global blocks (the read model surfaces
 * any APPROVED request as Blue across all future months) and is audited. A decision repaints
 * just that row (§4.3). Store-scoped, and re-checked against the store on decision (§3.9).
 */
package com.rotahue.holiday.web;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;

import com.rotahue.holiday.application.HolidayRequestView;
import com.rotahue.holiday.application.HolidayService;
import com.rotahue.identity.ApprovalAuthority;
import com.rotahue.identity.CurrentUser;
import com.rotahue.identity.EmployeeSummary;
import com.rotahue.identity.Employees;

/**
 * Serves the holiday approvals queue and processes decisions.
 */
@Controller
@PreAuthorize("hasAnyRole('MANAGER', 'ASSISTANT_MANAGER')")
public class HolidayApprovalsController {

	private final HolidayService holidays;
	private final Employees employees;
	private final ApprovalAuthority approvalAuthority;
	private final CurrentUser currentUser;

	public HolidayApprovalsController(HolidayService holidays, Employees employees,
			ApprovalAuthority approvalAuthority, CurrentUser currentUser) {
		this.holidays = holidays;
		this.employees = employees;
		this.approvalAuthority = approvalAuthority;
		this.currentUser = currentUser;
	}

	@GetMapping("/approvals/holiday")
	public String queue(Model model) {
		Map<UUID, String> names = storeEmployeeNames();
		// Show only requests this viewer may decide (Part C); the decision endpoint re-enforces it.
		List<HolidayApprovalRowView> rows = holidays.pendingFor(names.keySet()).stream()
				.filter(v -> approvalAuthority.canApproveTimeOff(currentUser.role(), v.employeeId()))
				.map(v -> toRow(v, names)).toList();
		model.addAttribute("rows", rows);
		return "approvals/holiday";
	}

	@PostMapping("/holiday-requests/{id}/decision")
	public String decide(@PathVariable UUID id, @RequestParam String decision, Model model) {
		Map<UUID, String> names = storeEmployeeNames();
		Set<UUID> storeIds = names.keySet();
		HolidayRequestView result = "approve".equals(decision)
				? holidays.approve(id, currentUser.id(), currentUser.role(), storeIds)
				: holidays.reject(id, currentUser.id(), currentUser.role(), storeIds);
		model.addAttribute("row", toRow(result, names));
		return "approvals/holiday :: row";
	}

	private Map<UUID, String> storeEmployeeNames() {
		return employees.activeEmployees(currentUser.storeId()).stream()
				.collect(Collectors.toMap(EmployeeSummary::id, EmployeeSummary::fullName));
	}

	private static HolidayApprovalRowView toRow(HolidayRequestView v, Map<UUID, String> names) {
		return new HolidayApprovalRowView(v.id(), names.getOrDefault(v.employeeId(), "Unknown"), v.year(),
				v.start(), v.end(), v.days(), v.status());
	}
}

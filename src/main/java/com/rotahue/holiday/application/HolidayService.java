/*
 * RotaHue — Holiday application service (UC3, UC4).
 *
 * Owns the rules the module is responsible for (§3.2.4): requests only inside the planning
 * window (last two months of the year, for the following year — UC3 ext 4b); each block ≤
 * the consecutive-days cap; the annual approved+pending total ≤ the yearly cap; no overlap
 * with an existing request (UC3 ext 4a, with the §2.4.2 exclusion constraint as backstop).
 * Approval turns the dates into 🟦 global blocks (the read model's Blue branch surfaces any
 * APPROVED request across all future months) and is audited in the same transaction.
 */
package com.rotahue.holiday.application;

import java.time.Clock;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.rotahue.audit.AuditService;
import com.rotahue.holiday.domain.HolidayRequestRepository;
import com.rotahue.holiday.domain.HolidayRequestRow;
import com.rotahue.holiday.domain.HolidayStatus;
import com.rotahue.identity.ApprovalAuthority;
import com.rotahue.identity.Role;
import com.rotahue.org.SchedulerConfigView;
import com.rotahue.org.SchedulerSettings;
import com.rotahue.shared.error.BusinessRuleException;
import com.rotahue.shared.error.ConflictException;
import com.rotahue.shared.error.ForbiddenException;
import com.rotahue.shared.error.NotFoundException;

/**
 * Commands and queries for annual holiday planning.
 */
@Service
@Transactional(readOnly = true)
public class HolidayService {

	private static final Set<String> COUNTS_TOWARD_ALLOWANCE = Set.of(
			HolidayStatus.PENDING.name(), HolidayStatus.APPROVED.name());

	private final HolidayRequestRepository requests;
	private final SchedulerSettings settings;
	private final ApprovalAuthority approvalAuthority;
	private final AuditService audit;
	private final Clock clock;

	public HolidayService(HolidayRequestRepository requests, SchedulerSettings settings,
			ApprovalAuthority approvalAuthority, AuditService audit, Clock clock) {
		this.requests = requests;
		this.settings = settings;
		this.approvalAuthority = approvalAuthority;
		this.audit = audit;
		this.clock = clock;
	}

	// ---- Employee: plan & request (UC3) ---------------------------------------------

	/** The annual allowance meter for the employee/year. */
	public HolidayAllowance allowance(UUID employeeId, UUID storeId, int year) {
		SchedulerConfigView cfg = settings.forStore(storeId);
		List<HolidayRequestRow> rows = requests.findByEmployeeAndYear(employeeId, year);
		int approved = sumCounted(rows.stream().filter(r -> r.status() == HolidayStatus.APPROVED).toList(), cfg);
		int pending = sumCounted(rows.stream().filter(r -> r.status() == HolidayStatus.PENDING).toList(), cfg);
		int used = approved + pending;
		return new HolidayAllowance(approved, pending, used, Math.max(0, cfg.maxHolidayDaysPerYear() - used),
				cfg.maxHolidayDaysPerYear());
	}

	/** The employee's requests for the year (the planner's list). */
	public List<HolidayRequestView> requestsFor(UUID employeeId, int year) {
		return requests.findByEmployeeAndYear(employeeId, year).stream().map(HolidayService::toView).toList();
	}

	/** Live pre-submit feedback for a candidate block (HTMX preview, §4.3). */
	public HolidayPreview preview(UUID employeeId, UUID storeId, int year, LocalDate start, LocalDate end) {
		SchedulerConfigView cfg = settings.forStore(storeId);
		if (start == null || end == null) {
			return new HolidayPreview(0, true, cfg.maxConsecutiveHolidayDays(), 0, true,
					cfg.maxHolidayDaysPerYear(), false, false, "Pick a start and end date.");
		}
		if (end.isBefore(start)) {
			return new HolidayPreview(0, false, cfg.maxConsecutiveHolidayDays(), 0, true,
					cfg.maxHolidayDaysPerYear(), false, false, "The end date must be on or after the start date.");
		}
		int blockDays = calendarSpan(start, end);
		boolean blockOk = blockDays <= cfg.maxConsecutiveHolidayDays();
		int yearTotal = existingAllowanceDays(employeeId, year, cfg) + countDays(start, end, cfg);
		boolean yearOk = yearTotal <= cfg.maxHolidayDaysPerYear();
		boolean overlaps = requests.overlapsExisting(employeeId, start, end);
		boolean valid = blockOk && yearOk && !overlaps;
		return new HolidayPreview(blockDays, blockOk, cfg.maxConsecutiveHolidayDays(), yearTotal, yearOk,
				cfg.maxHolidayDaysPerYear(), overlaps, valid, message(blockDays, blockOk, yearTotal, yearOk, overlaps, cfg));
	}

	/** Submits a holiday request (PENDING) after enforcing the window + 14/33 + overlap rules. */
	@Transactional
	public void request(UUID employeeId, UUID storeId, int year, LocalDate start, LocalDate end, LocalDate today) {
		requirePlanningWindowOpen(year, today);
		if (start == null || end == null || end.isBefore(start)) {
			throw new BusinessRuleException("Choose a valid start and end date.");
		}
		SchedulerConfigView cfg = settings.forStore(storeId);
		if (calendarSpan(start, end) > cfg.maxConsecutiveHolidayDays()) {
			throw new BusinessRuleException(
					"A single block may not exceed " + cfg.maxConsecutiveHolidayDays() + " consecutive days.");
		}
		if (requests.overlapsExisting(employeeId, start, end)) {
			throw new BusinessRuleException("This block overlaps an existing holiday request.");
		}
		int yearTotal = existingAllowanceDays(employeeId, year, cfg) + countDays(start, end, cfg);
		if (yearTotal > cfg.maxHolidayDaysPerYear()) {
			throw new BusinessRuleException(
					"That would bring you to " + yearTotal + " days; the annual limit is " + cfg.maxHolidayDaysPerYear() + ".");
		}
		requests.insert(employeeId, year, start, end, HolidayStatus.PENDING);
	}

	/**
	 * Withdraws (deletes) the employee's own still-pending request (Feature 3). An APPROVED or
	 * REJECTED request is already decided and cannot be withdrawn.
	 */
	@Transactional
	public void withdraw(UUID employeeId, UUID requestId) {
		HolidayRequestRow row = requireRow(requestId);
		if (!row.employeeId().equals(employeeId)) {
			throw new ForbiddenException("That holiday request is not yours.");
		}
		if (row.status() != HolidayStatus.PENDING) {
			throw new BusinessRuleException("Only a pending request can be withdrawn.");
		}
		audit.record(employeeId, "HOLIDAY_WITHDRAWN", "HolidayRequest", requestId,
				Map.of("period", row.start() + "/" + row.end()));
		requests.delete(requestId);
	}

	// ---- Manager: review (UC4) ------------------------------------------------------

	public List<HolidayRequestView> pendingFor(Collection<UUID> employeeIds) {
		return requests.findPendingByEmployees(employeeIds).stream().map(HolidayService::toView).toList();
	}

	/** Approves a request → its dates become 🟦 global blocks; audited. */
	@Transactional
	public HolidayRequestView approve(UUID requestId, UUID managerId, Role deciderRole, Collection<UUID> storeEmployeeIds) {
		HolidayRequestRow row = requirePending(requestId, storeEmployeeIds);
		// Part C: an assistant may approve employees only; an assistant's/manager's request is manager-only.
		approvalAuthority.requireCanApproveTimeOff(deciderRole, row.employeeId());
		requests.updateStatus(requestId, HolidayStatus.APPROVED, managerId);
		audit.record(managerId, "HOLIDAY_APPROVED", "HolidayRequest", requestId,
				Map.of("employeeId", row.employeeId().toString(), "period", row.start() + "/" + row.end(),
						"selfApproved", String.valueOf(managerId.equals(row.employeeId()))));
		return toView(requireRow(requestId));
	}

	/** Rejects a request; no blocks are created; audited. */
	@Transactional
	public HolidayRequestView reject(UUID requestId, UUID managerId, Role deciderRole, Collection<UUID> storeEmployeeIds) {
		HolidayRequestRow row = requirePending(requestId, storeEmployeeIds);
		approvalAuthority.requireCanApproveTimeOff(deciderRole, row.employeeId());
		requests.updateStatus(requestId, HolidayStatus.REJECTED, managerId);
		audit.record(managerId, "HOLIDAY_REJECTED", "HolidayRequest", requestId,
				Map.of("employeeId", row.employeeId().toString(), "period", row.start() + "/" + row.end()));
		return toView(requireRow(requestId));
	}

	// ---- internals ------------------------------------------------------------------

	private HolidayRequestRow requirePending(UUID requestId, Collection<UUID> storeEmployeeIds) {
		HolidayRequestRow row = requireRow(requestId);
		if (!storeEmployeeIds.contains(row.employeeId())) {
			throw new ForbiddenException("That holiday request is not in your store.");
		}
		if (row.status() != HolidayStatus.PENDING) {
			throw new ConflictException("Request is " + row.status() + "; expected PENDING.");
		}
		return row;
	}

	private HolidayRequestRow requireRow(UUID requestId) {
		return requests.findById(requestId)
				.orElseThrow(() -> new NotFoundException("Holiday request " + requestId + " not found"));
	}

	private int existingAllowanceDays(UUID employeeId, int year, SchedulerConfigView cfg) {
		return sumCounted(requests.findByEmployeeYearAndStatuses(employeeId, year, COUNTS_TOWARD_ALLOWANCE), cfg);
	}

	private static int sumCounted(List<HolidayRequestRow> rows, SchedulerConfigView cfg) {
		return rows.stream().mapToInt(r -> countDays(r.start(), r.end(), cfg)).sum();
	}

	/** Days the block contributes to the annual total, honouring the calendar/working-days policy. */
	private static int countDays(LocalDate start, LocalDate end, SchedulerConfigView cfg) {
		if (cfg.holidayCountsCalendarDays()) {
			return calendarSpan(start, end);
		}
		int working = 0;
		for (LocalDate d = start; !d.isAfter(end); d = d.plusDays(1)) {
			if (d.getDayOfWeek() != DayOfWeek.SATURDAY && d.getDayOfWeek() != DayOfWeek.SUNDAY) {
				working++;
			}
		}
		return working;
	}

	private static int calendarSpan(LocalDate start, LocalDate end) {
		return (int) (ChronoUnit.DAYS.between(start, end) + 1);
	}

	private void requirePlanningWindowOpen(int year, LocalDate today) {
		// UC3 ext 4b: planning runs in the last two months of the year, for the following year.
		boolean monthOpen = today.getMonthValue() >= 11;
		if (!monthOpen || year != today.getYear() + 1) {
			throw new BusinessRuleException(
					"Holiday planning for " + year + " is only open in November–December " + (year - 1) + ".");
		}
	}

	private static String message(int blockDays, boolean blockOk, int yearTotal, boolean yearOk, boolean overlaps,
			SchedulerConfigView cfg) {
		if (overlaps) {
			return "This block overlaps an existing request.";
		}
		if (!blockOk) {
			return "This block is " + blockDays + " days — over the " + cfg.maxConsecutiveHolidayDays() + "-day limit.";
		}
		if (!yearOk) {
			return "This would bring your year to " + yearTotal + " of " + cfg.maxHolidayDaysPerYear() + " days.";
		}
		return "This block is " + blockDays + " days ✓ · brings your year to " + yearTotal + " of "
				+ cfg.maxHolidayDaysPerYear() + " ✓";
	}

	private static HolidayRequestView toView(HolidayRequestRow r) {
		return new HolidayRequestView(r.id(), r.employeeId(), r.year(), r.start(), r.end(),
				calendarSpan(r.start(), r.end()), r.status(), r.decidedAt());
	}
}

/*
 * RotaHue — Sick & Coverage application service (UC8–UC11).
 *
 * The coverage workflow (§3.2.6, §3.4, §3.7), owning the rules but delegating shift mutation
 * to the Scheduling module:
 *  • ReportSick (UC8): record 🟪, vacate the affected shifts to OPEN, and — in the SAME
 *    transaction — enqueue a coverage request to ONLY the eligible 🟨 staff (UC9), so the open
 *    shift and the intent commit together.
 *  • Volunteer (UC10): eligible-only, with the unique constraint blocking duplicates.
 *  • ApproveCoverage (UC11): fill the shift under a row lock with an in-lock eligibility
 *    re-check, mark the others not-selected, and notify everyone — all audited.
 */
package com.rotahue.sickcoverage.application;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Collectors;

import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.rotahue.audit.AuditService;
import com.rotahue.identity.ApprovalAuthority;
import com.rotahue.identity.EmployeeSummary;
import com.rotahue.identity.Employees;
import com.rotahue.identity.Role;
import com.rotahue.notifications.NotificationOutbox;
import com.rotahue.scheduling.OpenShiftInfo;
import com.rotahue.scheduling.OpenShifts;
import com.rotahue.scheduling.SickDayRevert;
import com.rotahue.shared.error.BusinessRuleException;
import com.rotahue.shared.error.ConflictException;
import com.rotahue.shared.error.ForbiddenException;
import com.rotahue.shared.error.NotFoundException;
import com.rotahue.sickcoverage.application.CoverageReviewView.VolunteerView;
import com.rotahue.sickcoverage.domain.CoverageVolunteer;
import com.rotahue.sickcoverage.domain.CoverageVolunteerRepository;
import com.rotahue.sickcoverage.domain.SickLeaveRepository;
import com.rotahue.sickcoverage.domain.SickLeaveRow;
import com.rotahue.sickcoverage.domain.SickLeaveStatus;
import com.rotahue.sickcoverage.domain.VolunteerStatus;
import com.rotahue.shared.readmodel.EligibilityQuery;

/**
 * Sick reporting, eligibility-targeted coverage, volunteering, and approval.
 */
@Service
@Transactional(readOnly = true)
public class SickCoverageService {

	private final SickLeaveRepository sickLeave;
	private final CoverageVolunteerRepository volunteers;
	private final OpenShifts openShifts;
	private final EligibilityQuery eligibility;
	private final NotificationOutbox outbox;
	private final Employees employees;
	private final ApprovalAuthority approvalAuthority;
	private final AuditService audit;
	private final Clock clock;

	public SickCoverageService(SickLeaveRepository sickLeave, CoverageVolunteerRepository volunteers,
			OpenShifts openShifts, EligibilityQuery eligibility, NotificationOutbox outbox, Employees employees,
			ApprovalAuthority approvalAuthority, AuditService audit, Clock clock) {
		this.sickLeave = sickLeave;
		this.volunteers = volunteers;
		this.openShifts = openShifts;
		this.eligibility = eligibility;
		this.outbox = outbox;
		this.employees = employees;
		this.approvalAuthority = approvalAuthority;
		this.audit = audit;
		this.clock = clock;
	}

	/**
	 * Reports sick (🟪), vacates the affected shifts to OPEN, and notifies only the eligible
	 * 🟨 staff — all atomically (UC8 → UC9, §3.4).
	 */
	@Transactional
	public void reportSick(UUID employeeId, UUID storeId, LocalDate from, LocalDate to, LocalDate today) {
		if (from == null || to == null || to.isBefore(from)) {
			throw new BusinessRuleException("Choose a valid date range.");
		}
		if (to.isBefore(today)) {
			throw new BusinessRuleException("Sick leave can't be entirely in the past."); // UC8 ext 2a
		}
		UUID sickId;
		try {
			sickId = sickLeave.insert(employeeId, from, to);
		} catch (DataIntegrityViolationException e) {
			throw new ConflictException("That overlaps an existing sick-leave period.");
		}
		audit.record(employeeId, "SICK_REPORTED", "SickLeave", sickId,
				Map.of("from", from.toString(), "to", to.toString()));

		// Each vacated shift becomes OPEN and triggers a targeted coverage request.
		for (OpenShiftInfo shift : openShifts.vacateForSickLeave(employeeId, from, to)) {
			audit.record(null, "OPEN_SHIFT_CREATED", "Shift", shift.shiftId(),
					Map.of("day", shift.day().toString(), "vacatedBy", employeeId.toString()));
			for (UUID recipient : eligibility.eligibleEmployees(storeId, shift.day())) {
				outbox.enqueue(recipient, "COVERAGE_REQUEST", "EMAIL", shift.shiftId(),
						"coverage:" + shift.shiftId() + ":" + recipient,
						Map.of("day", shift.day().toString(), "time", timeLabel(shift),
								"action", "Open your Open shifts to volunteer"));
			}
		}
	}

	/** This employee's recent sick leaves (any status) — their status view + the correctable ones. */
	public List<SickLeaveRow> mySickLeave(UUID employeeId) {
		return sickLeave.findRecentByEmployeeId(employeeId);
	}

	/** The PENDING sick leaves among the given employees — the manager/assistant review queue. */
	public List<SickLeaveRow> pendingSickLeave(Collection<UUID> employeeIds) {
		return sickLeave.findPendingByEmployees(employeeIds);
	}

	/** The open shifts this employee is eligible to cover, with their volunteer status (UC9/UC10). */
	public List<OpenShiftView> openShiftsFor(UUID employeeId, UUID storeId) {
		Map<UUID, String> names = names(storeId);
		List<OpenShiftView> result = new ArrayList<>();
		for (OpenShiftInfo shift : openShifts.openShiftsInStore(storeId)) {
			if (!eligibility.isAvailable(employeeId, shift.day())) {
				continue; // only show shifts they're 🟨 free to cover (targeted, no noise)
			}
			Optional<CoverageVolunteer> mine = volunteers.findByShiftIdAndEmployeeId(shift.shiftId(), employeeId);
			result.add(new OpenShiftView(shift.shiftId(), shift.day(), shift.startTime(), shift.endTime(),
					names.getOrDefault(shift.originalEmployeeId(), "a colleague"),
					mine.map(v -> v.getStatus().name()).orElse(null)));
		}
		return result;
	}

	/** Volunteers for an open shift after re-checking eligibility (UC10 ext 3a); duplicates blocked. */
	@Transactional
	public void volunteer(UUID employeeId, UUID shiftId) {
		OpenShiftInfo shift = openShifts.openShift(shiftId);
		if (!eligibility.isAvailable(employeeId, shift.day())) {
			throw new ConflictException("You're no longer eligible to cover that day.");
		}
		try {
			volunteers.saveAndFlush(CoverageVolunteer.applied(UUID.randomUUID(), shiftId, employeeId, now()));
		} catch (DataIntegrityViolationException e) {
			throw new ConflictException("You've already volunteered for this shift.");
		}
	}

	/** Open shifts + their volunteers for the manager's coverage queue (UC11). */
	public List<CoverageReviewView> coverageQueue(UUID storeId) {
		Map<UUID, String> names = names(storeId);
		List<OpenShiftInfo> open = openShifts.openShiftsInStore(storeId);
		Map<UUID, List<CoverageVolunteer>> byShift = volunteers
				.findByShiftIdIn(open.stream().map(OpenShiftInfo::shiftId).toList())
				.stream().collect(Collectors.groupingBy(CoverageVolunteer::getShiftId));
		return open.stream().map(shift -> new CoverageReviewView(shift.shiftId(), shift.day(), shift.startTime(),
				shift.endTime(), names.getOrDefault(shift.originalEmployeeId(), "a colleague"),
				byShift.getOrDefault(shift.shiftId(), List.of()).stream()
						.map(v -> new VolunteerView(v.getEmployeeId(), names.getOrDefault(v.getEmployeeId(), "?"),
								v.getStatus().name()))
						.toList()))
				.toList();
	}

	/**
	 * Approves a volunteer to cover the shift (UC11): fills it race-free under a row lock with
	 * an in-lock eligibility re-check, marks the others not-selected, notifies everyone, and
	 * audits who approved and when (NFR 5).
	 */
	@Transactional
	public void approveCoverage(UUID shiftId, UUID volunteerId, UUID managerId, UUID storeId) {
		OpenShiftInfo shift = openShifts.openShift(shiftId);
		if (!shift.storeId().equals(storeId)) {
			throw new ForbiddenException("That shift is not in your store.");
		}
		openShifts.fillOpenShift(shiftId, volunteerId); // FOR UPDATE lock + re-check + assign → FILLED (🟩)

		Instant now = now();
		List<CoverageVolunteer> applicants = volunteers.findByShiftId(shiftId);
		CoverageVolunteer chosen = applicants.stream()
				.filter(v -> v.getEmployeeId().equals(volunteerId))
				.findFirst()
				.orElseGet(() -> CoverageVolunteer.applied(UUID.randomUUID(), shiftId, volunteerId, now)); // manual assign (UC11 1a)
		chosen.select(now);
		volunteers.save(chosen);
		enqueueDecision(volunteerId, shiftId, shift.day(), "selected");

		for (CoverageVolunteer other : applicants) {
			if (!other.getEmployeeId().equals(volunteerId) && other.getStatus() == VolunteerStatus.APPLIED) {
				other.notSelected(now);
				volunteers.save(other);
				enqueueDecision(other.getEmployeeId(), shiftId, shift.day(), "not_selected");
			}
		}
		audit.record(managerId, "COVERAGE_APPROVED", "Shift", shiftId,
				Map.of("volunteer", volunteerId.toString(), "day", shift.day().toString()));
	}

	/**
	 * Corrects an employee's sick leave — shorten (early recovery / wrong dates) or cancel (reported
	 * in error). Both reduce to "the new last sick day is {@code newLastDay}" (a full cancel passes
	 * yesterday). Every day after that is removed; for each, Scheduling applies the per-day revert
	 * rule (restore an unfilled shift; leave a filled one), then this method finishes the coverage
	 * side — withdraw pending volunteers, notify, and record the trail. Atomic (one transaction) and
	 * race-safe (Scheduling locks each shift and acts on its current state). Only today and future
	 * days may be removed; elapsed days stay on record (settled decision #1).
	 *
	 * @param actorId            who is correcting
	 * @param actorIsOperational whether the actor is a manager/assistant (may correct anyone in store)
	 * @param storeId            the actor's store (cross-store isolation)
	 * @param sickLeaveId        the leave to correct
	 * @param newLastDay         the new inclusive last sick day; pass {@code today.minusDays(1)} to cancel
	 * @param today              the store's current date
	 */
	@Transactional
	public void correctSickLeave(UUID actorId, boolean actorIsOperational, UUID storeId, UUID sickLeaveId,
			LocalDate newLastDay, LocalDate today) {
		SickLeaveRow leave = sickLeave.findById(sickLeaveId)
				.orElseThrow(() -> new NotFoundException("Sick leave " + sickLeaveId + " not found"));
		if (!leave.status().isEffective()) {
			throw new ConflictException("That sick leave is no longer active.");
		}

		// Authorization (server-side): your own leave, or an operational user on someone in your store.
		boolean isSelf = actorId.equals(leave.employeeId());
		if (!isSelf && !actorIsOperational) {
			throw new ForbiddenException("You can only correct your own sick leave.");
		}
		if (!isSelf && !employees.isInStore(leave.employeeId(), storeId)) {
			throw new ForbiddenException("That employee is not in your store.");
		}

		// The correction must remove at least one day, and only today/future days (decision #1).
		if (!newLastDay.isBefore(leave.end())) {
			throw new BusinessRuleException("Pick an earlier last day — that removes no days.");
		}
		LocalDate removedFrom = newLastDay.plusDays(1);
		if (removedFrom.isBefore(today)) {
			throw new BusinessRuleException("Only today or later can be removed; earlier days have already elapsed.");
		}

		// Clear 🟪 FIRST — shorten in place, or mark cancelled when nothing is kept (never a silent
		// delete, so the trail survives for disputes). This must precede restoring any shift: the
		// shift_blocked_sick trigger rejects assigning a shift to an employee still marked sick that
		// day, so the days must stop being PURPLE before they are handed back.
		boolean fullyCancelled = newLastDay.isBefore(leave.start());
		if (fullyCancelled) {
			sickLeave.setStatus(leave.id(), SickLeaveStatus.CANCELLED);
		} else {
			sickLeave.amendPeriod(leave.id(), leave.start(), newLastDay);
		}

		// Per-day revert across the removed range, finishing each day's coverage side.
		revertEachDay(actorId, leave.employeeId(), storeId, removedFrom, leave.end());

		audit.record(actorId, "SICK_CORRECTED", "SickLeave", leave.id(), Map.of(
				"originalFrom", leave.start().toString(), "originalTo", leave.end().toString(),
				"newFrom", fullyCancelled ? "—" : leave.start().toString(),
				"newTo", fullyCancelled ? "CANCELLED" : newLastDay.toString()));
	}

	/**
	 * Confirms a PENDING sick leave (Option B review). Routing follows the approval-authority chain
	 * (an assistant may decide an employee's, never a peer's or a manager's). No schedule change —
	 * the leave was already effective on report; this records the decision and tells the employee.
	 */
	@Transactional
	public SickLeaveRow approveSickLeave(UUID sickLeaveId, UUID deciderId, Role deciderRole, UUID storeId) {
		SickLeaveRow leave = requirePendingInStore(sickLeaveId, storeId);
		approvalAuthority.requireCanApproveTimeOff(deciderRole, leave.employeeId());
		sickLeave.recordDecision(leave.id(), SickLeaveStatus.APPROVED, deciderId, now());
		audit.record(deciderId, "SICK_APPROVED", "SickLeave", leave.id(),
				Map.of("employee", leave.employeeId().toString(), "period", leave.start() + "/" + leave.end()));
		notifySickDecision(leave.employeeId(), leave.id(), "approved");
		return sickLeave.findById(sickLeaveId).orElseThrow();
	}

	/**
	 * Rejects a PENDING sick leave: the leave is marked REJECTED (clearing 🟪) and its effect is
	 * reversed across the full period via the per-day revert rules — unfilled OPEN shifts restored
	 * to the employee, FILLED shifts kept with the volunteer (managers notified to reassign). Same
	 * routing as approve. The employee is told.
	 */
	@Transactional
	public SickLeaveRow rejectSickLeave(UUID sickLeaveId, UUID deciderId, Role deciderRole, UUID storeId) {
		SickLeaveRow leave = requirePendingInStore(sickLeaveId, storeId);
		approvalAuthority.requireCanApproveTimeOff(deciderRole, leave.employeeId());
		// Mark REJECTED first so the days stop being 🟪 before any shift is handed back (the
		// shift guard rejects assigning a still-sick employee).
		sickLeave.recordDecision(leave.id(), SickLeaveStatus.REJECTED, deciderId, now());
		revertEachDay(deciderId, leave.employeeId(), storeId, leave.start(), leave.end());
		audit.record(deciderId, "SICK_REJECTED", "SickLeave", leave.id(),
				Map.of("employee", leave.employeeId().toString(), "period", leave.start() + "/" + leave.end()));
		notifySickDecision(leave.employeeId(), leave.id(), "rejected");
		return sickLeave.findById(sickLeaveId).orElseThrow();
	}

	// ---- internals ------------------------------------------------------------------

	/** Loads a PENDING leave, scoped to the store — the precondition for a review decision. */
	private SickLeaveRow requirePendingInStore(UUID sickLeaveId, UUID storeId) {
		SickLeaveRow leave = sickLeave.findById(sickLeaveId)
				.orElseThrow(() -> new NotFoundException("Sick leave " + sickLeaveId + " not found"));
		if (!employees.isInStore(leave.employeeId(), storeId)) {
			throw new ForbiddenException("That sick leave is not in your store.");
		}
		if (leave.status() != SickLeaveStatus.PENDING) {
			throw new ConflictException("That sick leave has already been decided.");
		}
		return leave;
	}

	/**
	 * Applies the per-day revert rule across {@code [from, to]} for the employee: restore an unfilled
	 * OPEN shift to them, keep a FILLED one (notifying managers), audit each. Shared by employee
	 * correction and manager rejection. The leave's status must already be non-effective so the
	 * restore is not blocked by the sick guard.
	 */
	private void revertEachDay(UUID actorId, UUID employeeId, UUID storeId, LocalDate from, LocalDate to) {
		List<UUID> managers = null; // resolved lazily, only if a filled day needs a manual call
		for (LocalDate d = from; !d.isAfter(to); d = d.plusDays(1)) {
			SickDayRevert revert = openShifts.revertVacatedDay(employeeId, storeId, d);
			switch (revert.outcome()) {
				case RESTORED -> {
					withdrawPendingVolunteers(revert.shiftId(), d);
					audit.record(actorId, "SICK_SHIFT_RESTORED", "Shift", revert.shiftId(),
							Map.of("day", d.toString(), "employee", employeeId.toString()));
				}
				case STAYS_FILLED -> {
					if (managers == null) {
						managers = employees.operationalStaffIds(storeId);
					}
					notifyReassignNeeded(revert.shiftId(), d, employeeId, managers);
					audit.record(actorId, "SICK_SHIFT_KEPT_FILLED", "Shift", revert.shiftId(),
							Map.of("day", d.toString(), "volunteer", String.valueOf(revert.assigneeId())));
				}
				case STAYS_CANCELLED, NONE -> {
					// A cancelled shift stays cancelled; no shift means nothing to restore.
				}
			}
		}
	}

	/** Tells the employee their sick leave was approved or rejected (in-app). */
	private void notifySickDecision(UUID employeeId, UUID sickLeaveId, String outcome) {
		outbox.enqueue(employeeId, "SICK_DECISION", "IN_APP", null, "sickdecision:" + sickLeaveId,
				Map.of("outcome", outcome));
	}

	/** Withdraws the still-pending volunteers for a restored shift and tells them it is closed. */
	private void withdrawPendingVolunteers(UUID shiftId, LocalDate day) {
		Instant now = now();
		for (CoverageVolunteer v : volunteers.findByShiftId(shiftId)) {
			if (v.getStatus() == VolunteerStatus.APPLIED) {
				v.withdraw(now);
				volunteers.save(v);
				outbox.enqueue(v.getEmployeeId(), "COVERAGE_CLOSED", "EMAIL", shiftId,
						"closed:" + shiftId + ":" + v.getEmployeeId(),
						Map.of("day", day.toString(),
								"reason", "The original colleague is back; this shift is no longer open."));
			}
		}
	}

	/** Notifies the managers and the recovering employee that a filled day needs a manual decision. */
	private void notifyReassignNeeded(UUID shiftId, LocalDate day, UUID employeeId, List<UUID> managers) {
		for (UUID manager : managers) {
			outbox.enqueue(manager, "COVERAGE_REASSIGN_NEEDED", "IN_APP", shiftId,
					"reassign:" + shiftId + ":" + manager,
					Map.of("day", day.toString(), "recoveredEmployee", employeeId.toString(),
							"action", "Reassign this day if the original colleague should take it back"));
		}
		outbox.enqueue(employeeId, "COVERAGE_REASSIGN_NEEDED", "IN_APP", shiftId,
				"reassign:" + shiftId + ":" + employeeId,
				Map.of("day", day.toString(), "note", "A colleague is covering this day; your manager can reassign it"));
	}

	private void enqueueDecision(UUID recipient, UUID shiftId, LocalDate day, String outcome) {
		outbox.enqueue(recipient, "COVERAGE_DECISION", "EMAIL", shiftId,
				"decision:" + shiftId + ":" + recipient, Map.of("day", day.toString(), "outcome", outcome));
	}

	private Map<UUID, String> names(UUID storeId) {
		return employees.activeEmployees(storeId).stream()
				.collect(Collectors.toMap(EmployeeSummary::id, EmployeeSummary::fullName));
	}

	private Instant now() {
		return Instant.now(clock);
	}

	private static String timeLabel(OpenShiftInfo shift) {
		return (shift.startTime() != null && shift.endTime() != null)
				? shift.startTime() + "–" + shift.endTime()
				: "time to be set";
	}
}

/*
 * RotaHue — Availability application service (UC1, UC2).
 *
 * Owns the unavailability lifecycle and the rules the module is responsible for (§3.2.3):
 * submission only while the month's window is open (UC1 ext 4a); approval turns selected
 * days into 🟥 hard blocks; partial approval keeps a subset (UC2 ext 4a); every decision is
 * audited in the same transaction. Employee actions are keyed by (employeeId, month) — the
 * controller passes the signed-in employee's id, so an employee can only touch their own
 * submission; manager decisions are scoped to the manager's store.
 */
package com.rotahue.availability.application;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.rotahue.audit.AuditService;
import com.rotahue.availability.domain.AvailabilitySubmission;
import com.rotahue.availability.domain.AvailabilitySubmissionRepository;
import com.rotahue.availability.domain.SubmissionStatus;
import com.rotahue.identity.ApprovalAuthority;
import com.rotahue.identity.Role;
import com.rotahue.shared.error.BusinessRuleException;
import com.rotahue.shared.error.ForbiddenException;
import com.rotahue.shared.error.NotFoundException;

/**
 * Commands and queries for monthly unavailability.
 */
@Service
@Transactional(readOnly = true)
public class AvailabilityService {

	private final AvailabilitySubmissionRepository submissions;
	private final ApprovalAuthority approvalAuthority;
	private final AuditService audit;
	private final Clock clock;

	public AvailabilityService(AvailabilitySubmissionRepository submissions, ApprovalAuthority approvalAuthority,
			AuditService audit, Clock clock) {
		this.submissions = submissions;
		this.approvalAuthority = approvalAuthority;
		this.audit = audit;
		this.clock = clock;
	}

	// ---- Employee: edit & submit (UC1) ----------------------------------------------

	/** @return the employee's submission for the month, if one exists */
	public Optional<AvailabilitySubmissionView> find(UUID employeeId, YearMonth month) {
		return submissions.findByEmployeeIdAndPeriodMonth(employeeId, month.atDay(1)).map(this::toView);
	}

	/** @return all of the employee's submissions, newest month first — the status list (Feature 3) */
	public List<AvailabilitySubmissionView> mySubmissions(UUID employeeId) {
		return submissions.findByEmployeeIdOrderByPeriodMonthDesc(employeeId).stream().map(this::toView).toList();
	}

	/**
	 * Withdraws (deletes) the employee's own not-yet-decided submission for a month (Feature 3).
	 * A DRAFT or PENDING submission can be withdrawn; an APPROVED/REJECTED one cannot.
	 */
	@Transactional
	public void withdraw(UUID employeeId, YearMonth month) {
		AvailabilitySubmission submission = submissions.findByEmployeeIdAndPeriodMonth(employeeId, month.atDay(1))
				.orElseThrow(() -> new NotFoundException("No submission for " + month + " to withdraw"));
		if (!submission.isNotYetDecided()) {
			throw new BusinessRuleException("A decided request can no longer be withdrawn.");
		}
		audit.record(employeeId, "AVAILABILITY_WITHDRAWN", "AvailabilitySubmission", submission.getId(),
				Map.of("month", month.toString()));
		submissions.delete(submission);
	}

	/** Saves the draft selection (creating the submission on first save). */
	@Transactional
	public void saveSelection(UUID employeeId, YearMonth month, YearMonth currentMonth, Set<LocalDate> days) {
		requireWindowOpen(month, currentMonth);
		AvailabilitySubmission submission = getOrCreate(employeeId, month);
		submission.replaceSelection(days);
		submissions.save(submission);
	}

	/** Saves the selection and submits it for approval (DRAFT → PENDING). */
	@Transactional
	public void submit(UUID employeeId, YearMonth month, YearMonth currentMonth, Set<LocalDate> days) {
		requireWindowOpen(month, currentMonth);
		AvailabilitySubmission submission = getOrCreate(employeeId, month);
		submission.replaceSelection(days);
		submission.submit(Instant.now(clock));
		submissions.save(submission);
	}

	// ---- Manager: review (UC2) ------------------------------------------------------

	/** @return pending submissions for the given employees (the manager's store), oldest first */
	public List<AvailabilitySubmissionView> pendingFor(Collection<UUID> employeeIds) {
		if (employeeIds.isEmpty()) {
			return List.of();
		}
		return submissions
				.findByEmployeeIdInAndStatusOrderBySubmittedAtAsc(employeeIds, SubmissionStatus.PENDING)
				.stream().map(this::toView).toList();
	}

	/** Approves (all or a subset of) the requested days; the kept days become 🟥 blocks. */
	@Transactional
	public AvailabilitySubmissionView approve(UUID submissionId, UUID managerId, Role deciderRole,
			Collection<UUID> storeEmployeeIds, Set<LocalDate> approvedDays) {
		AvailabilitySubmission submission = requireInStore(submissionId, storeEmployeeIds);
		// Part C: who may decide whose time off (e.g. an assistant can't approve a peer/manager).
		approvalAuthority.requireCanApproveTimeOff(deciderRole, submission.getEmployeeId());
		submission.approve(managerId, Instant.now(clock), approvedDays);
		audit.record(managerId, "AVAILABILITY_APPROVED", "AvailabilitySubmission", submissionId,
				Map.of("employeeId", submission.getEmployeeId().toString(),
						"month", YearMonth.from(submission.getPeriodMonth()).toString(),
						"approvedDays", submission.dayValues().toString(),
						"selfApproved", String.valueOf(managerId.equals(submission.getEmployeeId()))));
		return toView(submission);
	}

	/** Rejects the submission; no blocks are created. */
	@Transactional
	public AvailabilitySubmissionView reject(UUID submissionId, UUID managerId, Role deciderRole,
			Collection<UUID> storeEmployeeIds) {
		AvailabilitySubmission submission = requireInStore(submissionId, storeEmployeeIds);
		approvalAuthority.requireCanApproveTimeOff(deciderRole, submission.getEmployeeId());
		submission.reject(managerId, Instant.now(clock));
		audit.record(managerId, "AVAILABILITY_REJECTED", "AvailabilitySubmission", submissionId,
				Map.of("employeeId", submission.getEmployeeId().toString(),
						"month", YearMonth.from(submission.getPeriodMonth()).toString()));
		return toView(submission);
	}

	// ---- internals ------------------------------------------------------------------

	private AvailabilitySubmission getOrCreate(UUID employeeId, YearMonth month) {
		return submissions.findByEmployeeIdAndPeriodMonth(employeeId, month.atDay(1))
				.orElseGet(() -> AvailabilitySubmission.draft(UUID.randomUUID(), employeeId, month.atDay(1)));
	}

	private AvailabilitySubmission requireInStore(UUID submissionId, Collection<UUID> storeEmployeeIds) {
		AvailabilitySubmission submission = submissions.findById(submissionId)
				.orElseThrow(() -> new NotFoundException("Availability submission " + submissionId + " not found"));
		// Defence-in-depth: the queue is already store-scoped, but never decide on another store's submission (§3.9).
		if (!storeEmployeeIds.contains(submission.getEmployeeId())) {
			throw new ForbiddenException("That submission is not in your store.");
		}
		return submission;
	}

	private void requireWindowOpen(YearMonth target, YearMonth currentMonth) {
		// UC1 ext 4a: unavailability can only be submitted for an upcoming (not yet started) month.
		if (!target.isAfter(currentMonth)) {
			throw new BusinessRuleException("The submission window for " + target + " has closed.");
		}
	}

	private AvailabilitySubmissionView toView(AvailabilitySubmission s) {
		return new AvailabilitySubmissionView(s.getId(), s.getEmployeeId(), YearMonth.from(s.getPeriodMonth()),
				s.getStatus(), s.dayValues(), s.getSubmittedAt(), s.getDecidedAt());
	}
}

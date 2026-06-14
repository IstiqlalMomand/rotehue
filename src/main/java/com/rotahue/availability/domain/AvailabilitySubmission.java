/*
 * RotaHue — AvailabilitySubmission aggregate (maps availability_submission).
 *
 * One submission per employee per month (UC1). It owns its unavailable days as child rows
 * and is the only place the lifecycle transitions live, so an illegal transition (e.g.
 * editing after submit, approving a draft) is rejected here (§2.6). The neutral-state rule
 * holds by construction: only explicitly-selected days are stored — non-selected days are
 * never recorded as "available" (§2.1).
 */
package com.rotahue.availability.domain;

import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

import com.rotahue.shared.error.ConflictException;

import jakarta.persistence.CascadeType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.OneToMany;
import jakarta.persistence.Table;

/**
 * A monthly unavailability submission and its selected days.
 */
@Entity
@Table(name = "availability_submission")
public class AvailabilitySubmission {

	@Id
	private UUID id;

	@Column(name = "employee_id", nullable = false)
	private UUID employeeId;

	/** First day of the target month. */
	@Column(name = "period_month", nullable = false)
	private LocalDate periodMonth;

	@Enumerated(EnumType.STRING)
	@Column(nullable = false, length = 16)
	private SubmissionStatus status;

	@Column(name = "decided_by")
	private UUID decidedBy;

	@Column(name = "submitted_at")
	private Instant submittedAt;

	@Column(name = "decided_at")
	private Instant decidedAt;

	// Child rows; the submission is the aggregate root that owns their lifecycle.
	@OneToMany(mappedBy = "submission", cascade = CascadeType.ALL, orphanRemoval = true)
	private List<UnavailableDay> days = new ArrayList<>();

	protected AvailabilitySubmission() {
	}

	/**
	 * @return a fresh DRAFT submission with no days selected
	 */
	public static AvailabilitySubmission draft(UUID id, UUID employeeId, LocalDate periodMonth) {
		AvailabilitySubmission s = new AvailabilitySubmission();
		s.id = id;
		s.employeeId = employeeId;
		s.periodMonth = periodMonth;
		s.status = SubmissionStatus.DRAFT;
		return s;
	}

	/**
	 * Replaces the selected unavailable days (DRAFT only). Diffs against the current set so a
	 * kept day is neither deleted nor re-inserted (avoids the unique-constraint round-trip).
	 */
	public void replaceSelection(Set<LocalDate> wanted) {
		requireEditable(); // DRAFT or PENDING — revising a submitted-but-undecided request is allowed (Feature 3)
		days.removeIf(d -> !wanted.contains(d.getDay()));
		Set<LocalDate> existing = days.stream().map(UnavailableDay::getDay).collect(Collectors.toSet());
		wanted.stream().filter(d -> !existing.contains(d)).forEach(d -> days.add(new UnavailableDay(this, d)));
		// Editing un-submits: the selection has changed, so it is a DRAFT again until re-submitted.
		status = SubmissionStatus.DRAFT;
		submittedAt = null;
	}

	/** DRAFT → PENDING. */
	public void submit(Instant at) {
		requireStatus(SubmissionStatus.DRAFT);
		status = SubmissionStatus.PENDING;
		submittedAt = at;
	}

	/**
	 * PENDING → APPROVED, keeping only {@code approvedDays} (partial approval, UC2 ext 4a);
	 * the dropped days are effectively rejected and create no blocks.
	 */
	public void approve(UUID managerId, Instant at, Set<LocalDate> approvedDays) {
		requireStatus(SubmissionStatus.PENDING);
		days.removeIf(d -> !approvedDays.contains(d.getDay()));
		status = SubmissionStatus.APPROVED;
		decidedBy = managerId;
		decidedAt = at;
	}

	/** PENDING → REJECTED. */
	public void reject(UUID managerId, Instant at) {
		requireStatus(SubmissionStatus.PENDING);
		status = SubmissionStatus.REJECTED;
		decidedBy = managerId;
		decidedAt = at;
	}

	/** @return the selected days, ascending */
	public List<LocalDate> dayValues() {
		return days.stream().map(UnavailableDay::getDay).sorted().toList();
	}

	private void requireStatus(SubmissionStatus expected) {
		if (status != expected) {
			throw new ConflictException("Submission is " + status + "; expected " + expected + ".");
		}
	}

	/** Editable only while not yet decided — the employee may revise a DRAFT or PENDING submission. */
	private void requireEditable() {
		if (status != SubmissionStatus.DRAFT && status != SubmissionStatus.PENDING) {
			throw new ConflictException("Submission is " + status + " and can no longer be edited.");
		}
	}

	/** @return whether the employee may still edit or withdraw this submission (DRAFT or PENDING). */
	public boolean isNotYetDecided() {
		return status == SubmissionStatus.DRAFT || status == SubmissionStatus.PENDING;
	}

	public UUID getId() {
		return id;
	}

	public UUID getEmployeeId() {
		return employeeId;
	}

	public LocalDate getPeriodMonth() {
		return periodMonth;
	}

	public SubmissionStatus getStatus() {
		return status;
	}

	public Instant getSubmittedAt() {
		return submittedAt;
	}

	public Instant getDecidedAt() {
		return decidedAt;
	}
}

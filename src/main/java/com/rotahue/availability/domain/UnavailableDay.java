/*
 * RotaHue — UnavailableDay child entity (maps unavailable_day).
 *
 * One first-class, indexed row per selected day (not a JSON blob), so the read model and
 * scheduler can look up "is employee X blocked on day D?" with a fast indexed query (§2.3).
 * Managed only through its parent {@link AvailabilitySubmission} aggregate.
 */
package com.rotahue.availability.domain;

import java.time.LocalDate;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;

/**
 * A single day an employee marked as unavailable.
 */
@Entity
@Table(name = "unavailable_day")
public class UnavailableDay {

	@Id
	private UUID id;

	@ManyToOne(fetch = FetchType.LAZY)
	@JoinColumn(name = "submission_id", nullable = false)
	private AvailabilitySubmission submission;

	@Column(nullable = false)
	private LocalDate day;

	protected UnavailableDay() {
	}

	UnavailableDay(AvailabilitySubmission submission, LocalDate day) {
		this.id = UUID.randomUUID();
		this.submission = submission;
		this.day = day;
	}

	public LocalDate getDay() {
		return day;
	}
}

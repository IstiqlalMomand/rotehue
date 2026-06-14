/*
 * RotaHue — Schedule aggregate (maps the schedule table).
 *
 * One schedule per store per month. Carries an optimistic-lock version so two managers (or
 * a stale tab) can't silently overwrite each other — "no lost updates" (§2.4.4). Publication
 * is a guarded transition (DRAFT → PUBLISHED).
 */
package com.rotahue.scheduling.domain;

import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

import com.rotahue.shared.error.ConflictException;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

/**
 * A store's schedule for one month.
 */
@Entity
@Table(name = "schedule")
public class Schedule {

	@Id
	private UUID id;

	@Column(name = "store_id", nullable = false)
	private UUID storeId;

	@Column(name = "period_month", nullable = false)
	private LocalDate periodMonth;

	@Enumerated(EnumType.STRING)
	@Column(nullable = false, length = 16)
	private ScheduleStatus status;

	@Version
	@Column(nullable = false)
	private int version;

	@Column(name = "generated_at")
	private Instant generatedAt;

	@Column(name = "published_at")
	private Instant publishedAt;

	protected Schedule() {
	}

	/** @return a fresh DRAFT schedule for the month (first day) */
	public static Schedule draft(UUID id, UUID storeId, LocalDate periodMonth) {
		Schedule s = new Schedule();
		s.id = id;
		s.storeId = storeId;
		s.periodMonth = periodMonth;
		s.status = ScheduleStatus.DRAFT;
		return s;
	}

	/** Records that a (re)generation just produced this draft. */
	public void markGenerated(Instant at) {
		this.generatedAt = at;
	}

	/** DRAFT → PUBLISHED (UC7). */
	public void publish(Instant at) {
		if (status != ScheduleStatus.DRAFT) {
			throw new ConflictException("Schedule is already " + status + ".");
		}
		status = ScheduleStatus.PUBLISHED;
		publishedAt = at;
	}

	public boolean isDraft() {
		return status == ScheduleStatus.DRAFT;
	}

	public UUID getId() {
		return id;
	}

	public UUID getStoreId() {
		return storeId;
	}

	public LocalDate getPeriodMonth() {
		return periodMonth;
	}

	public ScheduleStatus getStatus() {
		return status;
	}
}

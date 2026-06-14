/*
 * RotaHue — StaffingTarget entity (maps the staffing_target table).
 *
 * The manager's required headcount per day (UC5), as either a recurring weekday pattern
 * row or a one-off date-override row (see TargetScope). The two static factories keep the
 * shape valid (the DB also enforces the XOR via a CHECK constraint).
 */
package com.rotahue.org.domain;

import java.time.LocalDate;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/**
 * A required-headcount rule for a store, scoped to a weekday or a specific date.
 */
@Entity
@Table(name = "staffing_target")
public class StaffingTarget {

	@Id
	private UUID id;

	@Column(name = "store_id", nullable = false)
	private UUID storeId;

	@Enumerated(EnumType.STRING)
	@Column(nullable = false, length = 16)
	private TargetScope scope;

	/** 0=Monday .. 6=Sunday for a weekday pattern; {@code null} for a date override. */
	@Column(name = "day_of_week")
	private Integer dayOfWeek;

	/** The date for an override; {@code null} for a weekday pattern. */
	@Column(name = "specific_date")
	private LocalDate specificDate;

	@Column(name = "required_headcount", nullable = false)
	private int requiredHeadcount;

	protected StaffingTarget() {
	}

	private StaffingTarget(UUID id, UUID storeId, TargetScope scope, Integer dayOfWeek,
			LocalDate specificDate, int requiredHeadcount) {
		this.id = id;
		this.storeId = storeId;
		this.scope = scope;
		this.dayOfWeek = dayOfWeek;
		this.specificDate = specificDate;
		this.requiredHeadcount = requiredHeadcount;
	}

	/**
	 * @param dayOfWeek 0=Monday .. 6=Sunday
	 * @return a recurring weekday-pattern target
	 */
	public static StaffingTarget weekdayPattern(UUID id, UUID storeId, int dayOfWeek, int requiredHeadcount) {
		return new StaffingTarget(id, storeId, TargetScope.WEEKDAY_PATTERN, dayOfWeek, null, requiredHeadcount);
	}

	/**
	 * @return a one-off date-override target (takes precedence over the pattern that day)
	 */
	public static StaffingTarget dateOverride(UUID id, UUID storeId, LocalDate date, int requiredHeadcount) {
		return new StaffingTarget(id, storeId, TargetScope.DATE_OVERRIDE, null, date, requiredHeadcount);
	}

	public UUID getId() {
		return id;
	}

	public UUID getStoreId() {
		return storeId;
	}

	public TargetScope getScope() {
		return scope;
	}

	public Integer getDayOfWeek() {
		return dayOfWeek;
	}

	public LocalDate getSpecificDate() {
		return specificDate;
	}

	public int getRequiredHeadcount() {
		return requiredHeadcount;
	}

	public void setRequiredHeadcount(int requiredHeadcount) {
		this.requiredHeadcount = requiredHeadcount;
	}
}

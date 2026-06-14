/*
 * RotaHue — StoreClosure entity (maps the store_closure table, Feature 2).
 *
 * A store-wide non-working day, as either a recurring weekday pattern row ("closed every
 * Sunday") or a one-off date-override row ("closed on this public holiday"). It mirrors
 * StaffingTarget by design — same two scopes ({@link TargetScope}), same XOR shape — but
 * carries an optional label (e.g. "Feiertag") instead of a headcount. The two static
 * factories keep the shape valid (the DB also enforces the XOR via a CHECK constraint).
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
 * A store-wide closure, scoped to a recurring weekday or a specific date.
 */
@Entity
@Table(name = "store_closure")
public class StoreClosure {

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

	/** Optional human label for a date override, e.g. "Feiertag"; {@code null} otherwise. */
	@Column(length = 80)
	private String label;

	protected StoreClosure() {
	}

	private StoreClosure(UUID id, UUID storeId, TargetScope scope, Integer dayOfWeek,
			LocalDate specificDate, String label) {
		this.id = id;
		this.storeId = storeId;
		this.scope = scope;
		this.dayOfWeek = dayOfWeek;
		this.specificDate = specificDate;
		this.label = label;
	}

	/**
	 * @param dayOfWeek 0=Monday .. 6=Sunday
	 * @return a recurring weekday closure (e.g. every Sunday)
	 */
	public static StoreClosure weekdayPattern(UUID id, UUID storeId, int dayOfWeek) {
		return new StoreClosure(id, storeId, TargetScope.WEEKDAY_PATTERN, dayOfWeek, null, null);
	}

	/**
	 * @return a one-off closed date (e.g. a public holiday), with an optional label
	 */
	public static StoreClosure dateOverride(UUID id, UUID storeId, LocalDate date, String label) {
		return new StoreClosure(id, storeId, TargetScope.DATE_OVERRIDE, null, date, label);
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

	public String getLabel() {
		return label;
	}

	public void setLabel(String label) {
		this.label = label;
	}
}

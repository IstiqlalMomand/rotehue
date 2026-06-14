/*
 * RotaHue — Store entity (maps the store table).
 *
 * The Org module owns the store. A store has exactly one timezone, which anchors every
 * "today"/"current month" calculation in the app (§1.6).
 */
package com.rotahue.org.domain;

import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/**
 * A single retail store of 10–50 staff.
 */
@Entity
@Table(name = "store")
public class Store {

	@Id
	private UUID id;

	@Column(nullable = false)
	private String name;

	/** IANA zone id, e.g. {@code Europe/Madrid}. */
	@Column(nullable = false)
	private String timezone;

	protected Store() {
	}

	public Store(UUID id, String name, String timezone) {
		this.id = id;
		this.name = name;
		this.timezone = timezone;
	}

	public UUID getId() {
		return id;
	}

	public String getName() {
		return name;
	}

	public String getTimezone() {
		return timezone;
	}
}

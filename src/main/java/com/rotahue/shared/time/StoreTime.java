/*
 * RotaHue — store-local time helper.
 *
 * Every store has exactly one timezone (HLD §1.6). "Today", "the current month" and
 * "now" are therefore only meaningful relative to a store's zone — this helper makes
 * that explicit and testable, so business rules like "is next month's submission
 * window still open?" never depend on the server's wall clock.
 */
package com.rotahue.shared.time;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.ZoneId;
import java.time.ZonedDateTime;

import org.springframework.stereotype.Component;

/**
 * Resolves the current date/time in a given store's timezone, backed by the shared
 * {@link Clock} bean.
 */
@Component
public class StoreTime {

	private final Clock clock;

	public StoreTime(Clock clock) {
		this.clock = clock;
	}

	/**
	 * @param zone the store's IANA timezone (e.g. {@code Europe/Madrid})
	 * @return today's date as seen in that store
	 */
	public LocalDate today(ZoneId zone) {
		return LocalDate.now(clock.withZone(zone));
	}

	/**
	 * @param zone the store's IANA timezone
	 * @return the current wall-clock date-time in that store
	 */
	public ZonedDateTime now(ZoneId zone) {
		return ZonedDateTime.now(clock.withZone(zone));
	}

	/**
	 * @param zone the store's IANA timezone
	 * @return the month currently in progress at that store (used for availability windows)
	 */
	public YearMonth currentMonth(ZoneId zone) {
		return YearMonth.from(today(zone));
	}

	/**
	 * @return the current instant on the timeline (timezone-independent); use for
	 *         stamping {@code submitted_at} / {@code decided_at} audit times
	 */
	public Instant instant() {
		return clock.instant();
	}
}

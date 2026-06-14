/*
 * RotaHue — time configuration.
 *
 * Exposes a single injectable Clock so no code ever calls LocalDate.now() / Instant.now()
 * directly (HLD §1.6 "all dates handled via a single time utility, never naïvely"). Tests
 * can replace this bean with a fixed clock to make time-dependent rules — submission
 * windows, holiday planning windows — deterministic.
 */
package com.rotahue.shared.time;

import java.time.Clock;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Provides the application-wide {@link Clock}.
 */
@Configuration
public class TimeConfig {

	/**
	 * @return a UTC system clock; per-store local time is derived by combining it with
	 *         the store's IANA timezone in {@link StoreTime}
	 */
	@Bean
	public Clock clock() {
		return Clock.systemUTC();
	}
}

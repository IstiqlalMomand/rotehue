/*
 * RotaHue — rate limiter unit test (Account spec Part 6).
 *
 * Pins the three behaviours the auth throttles rely on: attempts are allowed up to the limit then
 * denied; the window slides, so a quiet key recovers; and keys are independent (one IP/email being
 * blocked never affects another). Pure JUnit with a hand-advanced clock — no Spring, no database.
 */
package com.rotahue.shared.ratelimit;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;

import org.junit.jupiter.api.Test;

class RateLimiterTest {

	private static final Duration WINDOW = Duration.ofMinutes(15);

	private Instant now = Instant.parse("2026-06-14T10:00:00Z");
	private final Clock clock = new Clock() {
		@Override
		public Instant instant() {
			return now;
		}

		@Override
		public ZoneId getZone() {
			return ZoneOffset.UTC;
		}

		@Override
		public Clock withZone(ZoneId zone) {
			return this;
		}
	};
	private final RateLimiter limiter = new RateLimiter(clock);

	@Test
	void allowsUpToLimitThenDenies() {
		for (int i = 0; i < 3; i++) {
			assertTrue(limiter.tryAcquire("k", 3, WINDOW), "attempt " + i + " should be allowed");
		}
		assertFalse(limiter.tryAcquire("k", 3, WINDOW), "the fourth attempt should be denied");
	}

	@Test
	void windowSlidesSoAQuietKeyRecovers() {
		for (int i = 0; i < 3; i++) {
			limiter.tryAcquire("k", 3, WINDOW);
		}
		assertFalse(limiter.tryAcquire("k", 3, WINDOW));

		now = now.plus(Duration.ofMinutes(16)); // past the window — earlier attempts age out
		assertTrue(limiter.tryAcquire("k", 3, WINDOW), "after the window, the key is allowed again");
	}

	@Test
	void keysAreIndependent() {
		for (int i = 0; i < 3; i++) {
			limiter.tryAcquire("a", 3, WINDOW);
		}
		assertFalse(limiter.tryAcquire("a", 3, WINDOW), "key 'a' is blocked");
		assertTrue(limiter.tryAcquire("b", 3, WINDOW), "key 'b' is unaffected");
	}
}

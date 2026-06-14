/*
 * RotaHue — a small in-memory sliding-window rate limiter (Account spec Part 6).
 *
 * Backs the abuse limits on the authentication surfaces — login, reset-request, set-password — so
 * a single host cannot brute-force credentials or mail-bomb a reset (NFR Security). Each call
 * names its own policy (max attempts within a window), and state is keyed by a caller-chosen
 * string (e.g. "login:<ip>" or "reset:<email>"). The window slides: timestamps older than the
 * window are discarded on access, so a key naturally frees up once it goes quiet — there is no
 * permanent lockout. Denied attempts are NOT recorded, so honest users are never penalised past
 * the window.
 *
 * Scope note: this is per-instance, in-memory state. It is the right fit for the single-instance
 * modular monolith; a multi-instance deployment would back the same interface with Redis or a
 * shared table. Keys accumulate empty deques over time — negligible here, and a periodic sweep can
 * be added if the key space ever grows large.
 */
package com.rotahue.shared.ratelimit;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import org.springframework.stereotype.Component;

/**
 * Tracks recent attempts per key and decides whether one more is allowed.
 */
@Component
public class RateLimiter {

	private final Clock clock;
	private final Map<String, Deque<Instant>> attempts = new ConcurrentHashMap<>();

	public RateLimiter(Clock clock) {
		this.clock = clock;
	}

	/**
	 * Records and permits an attempt if the key is under its limit for the window; otherwise denies
	 * it without recording (so the window can clear).
	 *
	 * @param key         the bucket (namespace your keys, e.g. {@code "login:" + ip})
	 * @param maxAttempts the most allowed within the window
	 * @param window      the sliding window
	 * @return {@code true} if this attempt is allowed; {@code false} if the limit is already reached
	 */
	public boolean tryAcquire(String key, int maxAttempts, Duration window) {
		Instant now = clock.instant();
		Instant cutoff = now.minus(window);
		Deque<Instant> bucket = attempts.computeIfAbsent(key, k -> new ArrayDeque<>());
		synchronized (bucket) {
			while (!bucket.isEmpty() && !bucket.peekFirst().isAfter(cutoff)) {
				bucket.pollFirst(); // drop timestamps at or before the window's start
			}
			if (bucket.size() >= maxAttempts) {
				return false;
			}
			bucket.addLast(now);
			return true;
		}
	}
}

/*
 * RotaHue — forgot-password page (/forgot-password, Account spec Part 3 + Part 6).
 *
 * Public, signed-out, standalone (like /login). GET shows an email form; POST always responds with
 * the SAME neutral confirmation — "if that address is registered, a link is on its way" — whether
 * or not the email exists, so the page can't be used to discover which emails are accounts
 * (anti-enumeration). A per-email rate limit caps how often a given address can be targeted, to
 * prevent mail-bombing; when the limit is hit we still show the same neutral message (so the limit
 * itself leaks nothing). CSRF applies, as on any credential form.
 */
package com.rotahue.identity.web;

import java.time.Duration;
import java.util.Locale;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;

import com.rotahue.identity.PasswordReset;
import com.rotahue.shared.ratelimit.RateLimiter;

/**
 * Serves and processes the public forgot-password page.
 */
@Controller
public class ForgotPasswordController {

	private final PasswordReset passwordReset;
	private final RateLimiter rateLimiter;
	private final int maxAttempts;
	private final Duration window;

	public ForgotPasswordController(PasswordReset passwordReset, RateLimiter rateLimiter,
			@Value("${rotahue.security.reset.max-attempts:5}") int maxAttempts,
			@Value("${rotahue.security.reset.window-minutes:60}") int windowMinutes) {
		this.passwordReset = passwordReset;
		this.rateLimiter = rateLimiter;
		this.maxAttempts = maxAttempts;
		this.window = Duration.ofMinutes(windowMinutes);
	}

	@GetMapping("/forgot-password")
	public String form() {
		return "forgot-password";
	}

	@PostMapping("/forgot-password")
	public String submit(@RequestParam(required = false) String email, Model model) {
		// Throttle per email to prevent mail-bombing one address; under the limit, attempt a reset.
		// Either way the response below is identical, so neither existence nor the limit is revealed.
		if (email != null && !email.isBlank()
				&& rateLimiter.tryAcquire("reset:" + email.strip().toLowerCase(Locale.ROOT), maxAttempts, window)) {
			passwordReset.requestReset(email);
		}
		model.addAttribute("submitted", true);
		return "forgot-password";
	}
}

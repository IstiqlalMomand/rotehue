/*
 * RotaHue — the set-password page (/set-password), shared by invite and reset (Account spec Parts 1, 3, 6).
 *
 * The single public page where someone arriving from an emailed link chooses a password. It is
 * reached while signed out, so it sits outside the app shell (like /login) and is permitted for
 * anonymous access in SecurityConfig — but CSRF still applies, as it must on any credential form.
 *
 *   GET  — validates the token (read-only). A live link renders the form; a missing/expired/used
 *          link renders a friendly dead-link state with a route back to "forgot password".
 *   POST — throttled per IP (token-submit rate limit, §Part 6); confirms the two entries match,
 *          then delegates to {@link Credentials}. Success redirects to the login page with a
 *          confirmation; a weak password re-renders the form with guidance (the link is NOT
 *          spent); a dead link or an exhausted throttle shows a message state.
 *
 * All branch decisions are server-side; the page never trusts the client to enforce validity.
 */
package com.rotahue.identity.web;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;

import com.rotahue.identity.AuthTokens;
import com.rotahue.identity.AuthTokens.TokenInfo;
import com.rotahue.identity.Credentials;
import com.rotahue.identity.Credentials.SetPasswordOutcome;
import com.rotahue.identity.domain.TokenPurpose;
import com.rotahue.shared.ratelimit.RateLimiter;

import jakarta.servlet.http.HttpServletRequest;

/**
 * Serves and processes the public set-password page for invite and reset links.
 */
@Controller
public class SetPasswordController {

	private final AuthTokens authTokens;
	private final Credentials credentials;
	private final RateLimiter rateLimiter;
	private final int maxAttempts;
	private final Duration window;

	public SetPasswordController(AuthTokens authTokens, Credentials credentials, RateLimiter rateLimiter,
			@Value("${rotahue.security.throttle.max-attempts:10}") int maxAttempts,
			@Value("${rotahue.security.throttle.window-minutes:15}") int windowMinutes) {
		this.authTokens = authTokens;
		this.credentials = credentials;
		this.rateLimiter = rateLimiter;
		this.maxAttempts = maxAttempts;
		this.window = Duration.ofMinutes(windowMinutes);
	}

	/**
	 * Shows the form for a live link, or the dead-link state otherwise.
	 *
	 * @param token the token from the emailed link
	 * @param model the view model
	 * @return the set-password view
	 */
	@GetMapping("/set-password")
	public String form(@RequestParam(required = false) String token, Model model) {
		Optional<TokenInfo> info = (token == null) ? Optional.empty() : authTokens.validate(token);
		if (info.isEmpty()) {
			return deadLink(model);
		}
		return renderForm(model, token, info.get().purpose(), List.of());
	}

	/**
	 * Sets the password from the link, or re-renders with the appropriate message.
	 *
	 * @param token           the token from the link
	 * @param password        the chosen password
	 * @param confirmPassword the re-typed password (must match)
	 * @param request         the HTTP request (for the client IP, used to throttle submissions)
	 * @param model           the view model
	 * @return a redirect to the login page on success, else the set-password view
	 */
	@PostMapping("/set-password")
	public String submit(@RequestParam(required = false) String token,
			@RequestParam(required = false) String password,
			@RequestParam(required = false) String confirmPassword, HttpServletRequest request, Model model) {

		// Throttle first, by IP, so guessing tokens can't be done at speed (§Part 6).
		if (!rateLimiter.tryAcquire("setpw:" + request.getRemoteAddr(), maxAttempts, window)) {
			return messageState(model, "Too many attempts", "Please wait a few minutes and try again.");
		}

		// Establish the link is live and learn its purpose (for the form's wording on re-render).
		Optional<TokenInfo> info = (token == null) ? Optional.empty() : authTokens.validate(token);
		if (info.isEmpty()) {
			return deadLink(model);
		}
		TokenPurpose purpose = info.get().purpose();

		// Mismatched confirmation is a client-side slip; catch it before spending the token.
		if (password == null || !password.equals(confirmPassword)) {
			return renderForm(model, token, purpose, List.of("The two passwords do not match."));
		}

		SetPasswordOutcome outcome = credentials.setPassword(token, password);
		return switch (outcome.status()) {
			case SUCCESS -> "redirect:/login?passwordSet";
			case INVALID_TOKEN -> deadLink(model);
			case WEAK_PASSWORD -> renderForm(model, token, purpose, outcome.problems());
		};
	}

	/** Populates the model for the password form (live link). */
	private String renderForm(Model model, String token, TokenPurpose purpose, List<String> problems) {
		model.addAttribute("validLink", true);
		model.addAttribute("token", token);
		model.addAttribute("isReset", purpose == TokenPurpose.RESET);
		model.addAttribute("problems", new ArrayList<>(problems));
		return "set-password";
	}

	/** The dead-link message state (missing/expired/used token). */
	private String deadLink(Model model) {
		return messageState(model, "Link expired",
				"This link is invalid, has expired, or has already been used.");
	}

	/** A no-form message state (dead link or exhausted throttle), with a configurable heading/body. */
	private String messageState(Model model, String heading, String message) {
		model.addAttribute("validLink", false);
		model.addAttribute("deadHeading", heading);
		model.addAttribute("deadMessage", message);
		return "set-password";
	}
}

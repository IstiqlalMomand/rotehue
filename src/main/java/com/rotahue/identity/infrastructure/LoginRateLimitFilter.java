/*
 * RotaHue — login throttle (Account spec Part 6: rate-limit login).
 *
 * Sits just before Spring Security's authentication filter and caps how many login POSTs a single
 * client (by IP) may make within a window, blunting password brute-force and credential-stuffing.
 * When the limit is hit, the request is bounced straight back to the login page with a neutral
 * "too many attempts" notice — the same for any account, so it reveals nothing about which emails
 * exist. Only POST /login is counted; everything else passes straight through. The numeric policy
 * is configurable (rotahue.security.throttle.*) so tests can relax or tighten it.
 */
package com.rotahue.identity.infrastructure;

import java.io.IOException;
import java.time.Duration;

import org.springframework.web.filter.OncePerRequestFilter;

import com.rotahue.shared.ratelimit.RateLimiter;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

/**
 * Rate-limits {@code POST /login} per client IP.
 */
public class LoginRateLimitFilter extends OncePerRequestFilter {

	private final RateLimiter rateLimiter;
	private final int maxAttempts;
	private final Duration window;

	public LoginRateLimitFilter(RateLimiter rateLimiter, int maxAttempts, Duration window) {
		this.rateLimiter = rateLimiter;
		this.maxAttempts = maxAttempts;
		this.window = window;
	}

	@Override
	protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
			throws ServletException, IOException {
		if ("POST".equalsIgnoreCase(request.getMethod()) && isLoginPath(request)
				&& !rateLimiter.tryAcquire("login:" + request.getRemoteAddr(), maxAttempts, window)) {
			response.sendRedirect(request.getContextPath() + "/login?throttled");
			return;
		}
		chain.doFilter(request, response);
	}

	/**
	 * Whether the request targets {@code /login}, computed from the request URI rather than
	 * {@code getServletPath()} (which MockMvc leaves empty), and tolerant of a context path.
	 */
	private static boolean isLoginPath(HttpServletRequest request) {
		String uri = request.getRequestURI();
		String context = request.getContextPath();
		if (context != null && !context.isEmpty() && uri.startsWith(context)) {
			uri = uri.substring(context.length());
		}
		return "/login".equals(uri);
	}
}

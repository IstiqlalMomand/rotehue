/*
 * RotaHue — web security configuration.
 *
 * The role half of the authorization guard (HLD §3.9, §4.1): URL-level role gating plus
 * form login, CSRF (on by default), and password hashing. This is the guard "used by
 * every other module" (§3.2.1) — it lives in identity because IAM owns authentication.
 * The ownership half is enforced separately by AccessPolicy. @EnableMethodSecurity turns
 * on @PreAuthorize for the fine-grained checks later modules add.
 */
package com.rotahue.identity.infrastructure;

import java.time.Duration;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.core.session.SessionRegistry;
import org.springframework.security.core.session.SessionRegistryImpl;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.security.web.header.writers.ReferrerPolicyHeaderWriter.ReferrerPolicy;
import org.springframework.security.web.session.HttpSessionEventPublisher;

import com.rotahue.shared.ratelimit.RateLimiter;

/**
 * Defines the security filter chain, role-based route gating, and password encoder.
 */
@Configuration
@EnableWebSecurity
@EnableMethodSecurity
public class SecurityConfig {

	/**
	 * Gates routes by role (§4.1) and wires form login. After login the user lands on
	 * {@code /}, which redirects each role to its own home (the §4.1 "same login, different
	 * home" behaviour, handled by {@code HomeController}).
	 *
	 * @param http                  the HTTP security builder
	 * @param rateLimiter           the shared limiter backing the login throttle (§Part 6)
	 * @param sessionRegistry       tracks active sessions so a user can be signed out everywhere
	 * @param throttleMaxAttempts   max login POSTs per IP per window
	 * @param throttleWindowMinutes the login throttle window, in minutes
	 * @return the configured filter chain
	 */
	@Bean
	public SecurityFilterChain securityFilterChain(HttpSecurity http, RateLimiter rateLimiter,
			SessionRegistry sessionRegistry,
			@Value("${rotahue.security.throttle.max-attempts:10}") int throttleMaxAttempts,
			@Value("${rotahue.security.throttle.window-minutes:15}") int throttleWindowMinutes) throws Exception {
		http
				.authorizeHttpRequests(auth -> auth
						// Public: the login page, the forgot-password and set-password pages (reset/invite
						// links are followed while signed out, Account spec Parts 1 & 3), the error page,
						// and static assets.
						.requestMatchers("/login", "/forgot-password", "/set-password", "/error", "/css/**", "/js/**",
								"/images/**", "/favicon.ico").permitAll()
						// Personnel administration is MANAGER-only (rotahue-roles-final §B). This more
						// specific rule MUST precede the broader /settings/** operational rule below.
						.requestMatchers("/settings/people/**").hasRole("MANAGER")
						// Operational surfaces (§4.1): a manager OR an assistant manager (deputy). /audit is
						// the dispute-resolution Activity log (§3.2.8).
						.requestMatchers("/team/**", "/approvals/**", "/settings/**", "/audit/**")
								.hasAnyRole("MANAGER", "ASSISTANT_MANAGER")
						// Self-service (§4.1): every authenticated staff member — manager, assistant, or
						// employee — can manage their OWN availability / holidays / schedule / sick. The
						// `schedulable` flag governs auto-scheduling + roster membership, not this access.
						.requestMatchers("/me/**").authenticated()
						// Everything else (incl. "/") requires an authenticated user.
						.anyRequest().authenticated())
				.headers(headers -> headers
						// Defence-in-depth for a server-rendered app (NFR Security). Content is locked
						// to 'self'; Alpine evaluates its directives at runtime, hence script 'unsafe-eval',
						// and the templates' inline style= attributes need 'unsafe-inline' for styles —
						// while scripts otherwise stay locked down. Tightening script-src further would
						// require swapping in Alpine's CSP build. The UI's web fonts (Inter / Plus Jakarta
						// Sans) are the one allowed off-origin: the stylesheet from fonts.googleapis.com and
						// the font files from fonts.gstatic.com — fonts only, no scripts.
						.contentSecurityPolicy(csp -> csp.policyDirectives(
								"default-src 'self'; "
										+ "script-src 'self' 'unsafe-eval'; "
										+ "style-src 'self' 'unsafe-inline' https://fonts.googleapis.com; "
										+ "img-src 'self' data:; font-src 'self' https://fonts.gstatic.com; connect-src 'self'; "
										+ "object-src 'none'; base-uri 'self'; frame-ancestors 'none'; form-action 'self'"))
						.referrerPolicy(ref -> ref.policy(ReferrerPolicy.SAME_ORIGIN)))
				.sessionManagement(session -> session
						// Track sessions in the registry so a password change/reset or a manager email
						// change can sign a user out everywhere (Part 5; decisions #2 & #3). Concurrent
						// sessions stay unlimited (-1) — we track, we don't cap.
						.maximumSessions(-1).sessionRegistry(sessionRegistry)
						// A session expired elsewhere lands back on login with a notice on its next request.
						.expiredUrl("/login?expired"))
				.formLogin(form -> form
						.loginPage("/login")
						// Always return to "/" so HomeController can role-redirect (§4.1).
						.defaultSuccessUrl("/", true)
						.permitAll())
				.logout(logout -> logout
						.logoutSuccessUrl("/login?logout")
						.permitAll())
				// Throttle login attempts per IP, just before credentials are checked (§Part 6).
				.addFilterBefore(
						new LoginRateLimitFilter(rateLimiter, throttleMaxAttempts,
								Duration.ofMinutes(throttleWindowMinutes)),
						UsernamePasswordAuthenticationFilter.class);
		return http.build();
	}

	/**
	 * @return the BCrypt encoder used to hash and verify passwords (§1.6); it reads the
	 *         work factor from each stored hash, so the pgcrypto-seeded hashes verify too
	 */
	@Bean
	public PasswordEncoder passwordEncoder() {
		return new BCryptPasswordEncoder();
	}

	/**
	 * @return the in-memory registry of active sessions, keyed by principal, that backs
	 *         {@link SessionManager}'s sign-out-everywhere (Part 5)
	 */
	@Bean
	public SessionRegistry sessionRegistry() {
		return new SessionRegistryImpl();
	}

	/**
	 * @return the listener that relays servlet session lifecycle events to Spring Security, so the
	 *         {@link #sessionRegistry()} stays consistent as sessions are created and destroyed
	 */
	@Bean
	public HttpSessionEventPublisher httpSessionEventPublisher() {
		return new HttpSessionEventPublisher();
	}
}

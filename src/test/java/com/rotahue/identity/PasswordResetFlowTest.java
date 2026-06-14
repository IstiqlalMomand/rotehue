/*
 * RotaHue — forgot/reset password flow test (Account spec Part 3 + anti-enumeration & rate-limit, Part 6).
 *
 * Against a real PostgreSQL, with a capturing mailer standing in for SMTP, this pins:
 *   • the happy path — request a reset, follow the emailed link, set a new password, and sign in
 *     with the new one (and no longer the old);
 *   • anti-enumeration — an unknown email yields the SAME neutral page as a real one, and sends
 *     nothing;
 *   • rate-limiting — only the configured number of reset emails go out per address per window.
 *
 * A dedicated ACTIVE user is created per test (unique @resettest.example email) so seeded accounts
 * are never mutated; @AfterEach removes the user with its audit and token rows.
 */
package com.rotahue.identity;

import static org.hamcrest.Matchers.containsString;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestBuilders.formLogin;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.response.SecurityMockMvcResultMatchers.authenticated;
import static org.springframework.security.test.web.servlet.response.SecurityMockMvcResultMatchers.unauthenticated;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.UUID;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import com.rotahue.TestcontainersConfiguration;
import com.rotahue.identity.domain.User;
import com.rotahue.identity.domain.UserRepository;
import com.rotahue.identity.infrastructure.AccountMailer;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("dev")
@Import({ TestcontainersConfiguration.class, PasswordResetFlowTest.CapturingMailerConfig.class })
class PasswordResetFlowTest {

	private static final UUID MAPLE_STORE = UUID.fromString("11111111-1111-1111-1111-111111111111");
	private static final String OLD_PASSWORD = "Old-Maple-11";
	private static final String NEW_PASSWORD = "New-Maple-99";

	@Autowired
	private MockMvc mvc;
	@Autowired
	private JdbcClient jdbc;
	@Autowired
	private UserRepository users;
	@Autowired
	private PasswordEncoder passwordEncoder;
	@Autowired
	private CapturingAccountMailer mailer;

	@BeforeEach
	void resetMailer() {
		mailer.lastResetLink = null;
	}

	@AfterEach
	void cleanup() {
		jdbc.sql("""
				DELETE FROM audit_log WHERE actor_id IN
				    (SELECT id FROM app_user WHERE email LIKE '%@resettest.example')
				   OR entity_id IN (SELECT id FROM app_user WHERE email LIKE '%@resettest.example')
				""").update();
		jdbc.sql("DELETE FROM app_user WHERE email LIKE '%@resettest.example'").update();
	}

	@Test
	void userResetsPasswordViaEmailedLinkAndSignsInWithTheNewOne() throws Exception {
		String email = createActiveUser();

		// Request a reset; the page is the neutral confirmation, and a link is emailed.
		mvc.perform(post("/forgot-password").with(csrf()).param("email", email))
				.andExpect(status().isOk())
				.andExpect(content().string(containsString("Check your email")));
		assertNotNull(mailer.lastResetLink, "a reset link should have been emailed");

		// Follow it and choose a new password.
		mvc.perform(post("/set-password").with(csrf())
				.param("token", tokenOf(mailer.lastResetLink))
				.param("password", NEW_PASSWORD)
				.param("confirmPassword", NEW_PASSWORD))
				.andExpect(redirectedUrl("/login?passwordSet"));

		// The new password works; the old one no longer does.
		mvc.perform(formLogin().user(email).password(NEW_PASSWORD)).andExpect(authenticated());
		mvc.perform(formLogin().user(email).password(OLD_PASSWORD)).andExpect(unauthenticated());
	}

	@Test
	void unknownEmailGetsTheSameNeutralPageAndSendsNothing() throws Exception {
		mvc.perform(post("/forgot-password").with(csrf())
				.param("email", "ghost-" + UUID.randomUUID() + "@resettest.example"))
				.andExpect(status().isOk())
				// Identical to the real-account response in the test above — reveals nothing.
				.andExpect(content().string(containsString("Check your email")));
		assertNull(mailer.lastResetLink, "no email should be sent for an unknown address");
	}

	@Test
	void resetRequestsAreRateLimitedPerEmail() throws Exception {
		String email = createActiveUser();
		UUID id = jdbc.sql("SELECT id FROM app_user WHERE email = :e").param("e", email).query(UUID.class).single();

		// The configured limit is 5/window (test props keep the per-email default). Five go through...
		for (int i = 0; i < 5; i++) {
			mvc.perform(post("/forgot-password").with(csrf()).param("email", email)).andExpect(status().isOk());
		}
		// ...the sixth is silently throttled (still neutral), so no further token is issued.
		mvc.perform(post("/forgot-password").with(csrf()).param("email", email)).andExpect(status().isOk());

		assertEquals(5L, jdbc.sql("SELECT count(*) FROM auth_token WHERE user_id = :id").param("id", id)
				.query(Long.class).single());
	}

	/** Inserts an ACTIVE account with a known password and returns its email. */
	private String createActiveUser() {
		String email = "member-" + UUID.randomUUID() + "@resettest.example";
		users.save(new User(UUID.randomUUID(), MAPLE_STORE, email, passwordEncoder.encode(OLD_PASSWORD),
				Role.EMPLOYEE, "Reset Member", true));
		return email;
	}

	private static String tokenOf(String link) {
		return link.substring(link.indexOf("token=") + "token=".length());
	}

	@TestConfiguration
	static class CapturingMailerConfig {
		@Bean
		@Primary
		CapturingAccountMailer capturingAccountMailer() {
			return new CapturingAccountMailer();
		}
	}

	static class CapturingAccountMailer implements AccountMailer {
		volatile String lastResetLink;

		@Override
		public void sendInvitation(String email, String fullName, String link) {
			// not exercised here
		}

		@Override
		public void sendPasswordReset(String email, String fullName, String link) {
			this.lastResetLink = link;
		}
	}
}

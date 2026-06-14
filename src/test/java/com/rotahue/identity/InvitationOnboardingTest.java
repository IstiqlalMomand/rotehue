/*
 * RotaHue — invitation onboarding end-to-end test (Account spec Part 1).
 *
 * Proves the whole manager-invites → employee-onboards path with the real wiring (Personnel →
 * UserAdmin → AuthTokens → AccountMailer), against a real PostgreSQL. A capturing AccountMailer
 * stands in for SMTP so the test can read the exact link the system would email, follow it, set a
 * password, and sign in — then confirms a deactivated account is refused. This complements
 * SetPasswordFlowTest (which drives the token spine directly) by exercising the invite issuance
 * and link delivery a manager actually triggers.
 */
package com.rotahue.identity;

import static org.hamcrest.Matchers.containsString;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestBuilders.formLogin;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.response.SecurityMockMvcResultMatchers.authenticated;
import static org.springframework.security.test.web.servlet.response.SecurityMockMvcResultMatchers.unauthenticated;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.UUID;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import com.rotahue.TestcontainersConfiguration;
import com.rotahue.identity.infrastructure.AccountMailer;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("dev")
@Import({ TestcontainersConfiguration.class, InvitationOnboardingTest.CapturingMailerConfig.class })
class InvitationOnboardingTest {

	private static final String STRONG_PASSWORD = "Maple-Street-42";

	@Autowired
	private MockMvc mvc;
	@Autowired
	private JdbcClient jdbc;
	@Autowired
	private CapturingAccountMailer mailer;

	@AfterEach
	void cleanup() {
		jdbc.sql("""
				DELETE FROM audit_log WHERE actor_id IN
				    (SELECT id FROM app_user WHERE email LIKE '%@invitetest.example')
				   OR entity_id IN (SELECT id FROM app_user WHERE email LIKE '%@invitetest.example')
				""").update();
		jdbc.sql("DELETE FROM employee_profile WHERE user_id IN "
				+ "(SELECT id FROM app_user WHERE email LIKE '%@invitetest.example')").update();
		jdbc.sql("DELETE FROM app_user WHERE email LIKE '%@invitetest.example'").update();
	}

	@Test
	void invitedUserFollowsLinkSetsPasswordAndSignsIn() throws Exception {
		String email = "newcomer@invitetest.example";
		String link = invite("Newcomer One", email);

		// The emailed link points at the public set-password page and carries a token.
		assertNotNull(link, "an invite email should have been sent");
		assertTrue(link.contains("/set-password?token="), "link should target the set-password page");

		// Following it shows the form; setting a strong password activates the account.
		mvc.perform(get("/set-password").param("token", tokenOf(link)))
				.andExpect(status().isOk())
				.andExpect(content().string(containsString("Set your password")));
		mvc.perform(post("/set-password").with(csrf())
				.param("token", tokenOf(link))
				.param("password", STRONG_PASSWORD)
				.param("confirmPassword", STRONG_PASSWORD))
				.andExpect(redirectedUrl("/login?passwordSet"));

		assertEquals("ACTIVE", jdbc.sql("SELECT status FROM app_user WHERE email = :e").param("e", email)
				.query(String.class).single());
		mvc.perform(formLogin().user(email).password(STRONG_PASSWORD))
				.andExpect(authenticated().withRoles("EMPLOYEE"));
	}

	@Test
	void deactivatedUserCannotSignInEvenAfterOnboarding() throws Exception {
		String email = "leaver@invitetest.example";
		String link = invite("Leaver Two", email);
		mvc.perform(post("/set-password").with(csrf())
				.param("token", tokenOf(link))
				.param("password", STRONG_PASSWORD)
				.param("confirmPassword", STRONG_PASSWORD))
				.andExpect(redirectedUrl("/login?passwordSet"));

		UUID id = jdbc.sql("SELECT id FROM app_user WHERE email = :e").param("e", email).query(UUID.class).single();
		mvc.perform(post("/settings/people/{id}/active", id).session(managerSession()).with(csrf())
				.param("active", "false"))
				.andExpect(status().is3xxRedirection());

		mvc.perform(formLogin().user(email).password(STRONG_PASSWORD)).andExpect(unauthenticated());
	}

	/** Manager invites an EMPLOYEE (non-schedulable) and returns the link the mailer captured. */
	private String invite(String fullName, String email) throws Exception {
		mvc.perform(post("/settings/people").session(managerSession()).with(csrf())
				.param("fullName", fullName).param("email", email)
				.param("role", "EMPLOYEE").param("schedulable", "false"))
				.andExpect(status().is3xxRedirection());
		return mailer.lastLink;
	}

	private static String tokenOf(String link) {
		return link.substring(link.indexOf("token=") + "token=".length());
	}

	private MockHttpSession managerSession() throws Exception {
		MvcResult result = mvc.perform(formLogin().user("jordan@maple.example").password("demo1234"))
				.andExpect(authenticated()).andReturn();
		return (MockHttpSession) result.getRequest().getSession(false);
	}

	/** Replaces the logging mailer with one that records the last invitation link sent. */
	@TestConfiguration
	static class CapturingMailerConfig {
		@Bean
		@Primary
		CapturingAccountMailer capturingAccountMailer() {
			return new CapturingAccountMailer();
		}
	}

	static class CapturingAccountMailer implements AccountMailer {
		volatile String lastLink;

		@Override
		public void sendInvitation(String email, String fullName, String link) {
			this.lastLink = link;
		}

		@Override
		public void sendPasswordReset(String email, String fullName, String link) {
			// not exercised here
		}
	}
}

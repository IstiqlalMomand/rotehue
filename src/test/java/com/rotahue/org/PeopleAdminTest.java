/*
 * RotaHue — People admin test (rotahue-roles-final §B; Account spec Part 1: invitation onboarding).
 *
 * Against the seeded store (Testcontainers + dev profile): a manager INVITES an account (no password
 * set — the person is emailed a link), which appears as a pending invite and cannot yet sign in; a
 * manager re-sends an invitation, superseding the earlier link; a manager deactivates an account;
 * and an assistant manager is blocked from the personnel API (403). Token-level onboarding +
 * sign-in is covered end-to-end by InvitationOnboardingTest. Test accounts use the
 * @peopletest.example domain and are removed in @AfterEach (auth_token cascades with the user).
 */
package com.rotahue.org;

import static org.hamcrest.Matchers.containsString;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestBuilders.formLogin;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.response.SecurityMockMvcResultMatchers.authenticated;
import static org.springframework.security.test.web.servlet.response.SecurityMockMvcResultMatchers.unauthenticated;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.UUID;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import com.rotahue.TestcontainersConfiguration;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("dev")
@Import(TestcontainersConfiguration.class)
class PeopleAdminTest {

	@Autowired
	private MockMvc mvc;
	@Autowired
	private JdbcClient jdbc;

	@AfterEach
	void cleanup() {
		// Remove any audit rows that reference the test users (PASSWORD_SET would have actor = the
		// user), then the users themselves; auth_token rows cascade with the user.
		jdbc.sql("""
				DELETE FROM audit_log WHERE actor_id IN
				    (SELECT id FROM app_user WHERE email LIKE '%@peopletest.example')
				   OR entity_id IN (SELECT id FROM app_user WHERE email LIKE '%@peopletest.example')
				""").update();
		jdbc.sql("DELETE FROM employee_profile WHERE user_id IN "
				+ "(SELECT id FROM app_user WHERE email LIKE '%@peopletest.example')").update();
		jdbc.sql("DELETE FROM app_user WHERE email LIKE '%@peopletest.example'").update();
	}

	@Test
	void managerInvitesAPendingStaffMember() throws Exception {
		mvc.perform(post("/settings/people").session(login("jordan@maple.example")).with(csrf())
				.param("fullName", "New Hire").param("email", "newhire@peopletest.example")
				.param("role", "EMPLOYEE").param("schedulable", "true").param("contractHours", "100"))
				.andExpect(status().is3xxRedirection());

		UUID id = jdbc.sql("SELECT id FROM app_user WHERE email = 'newhire@peopletest.example'")
				.query(UUID.class).single();

		// Created pending, with exactly one live invite token, and unable to sign in yet.
		assertEquals("INVITED", jdbc.sql("SELECT status FROM app_user WHERE id = :id").param("id", id)
				.query(String.class).single());
		assertEquals(1L, liveTokenCount(id));
		mvc.perform(formLogin().user("newhire@peopletest.example").password("demo1234")).andExpect(unauthenticated());

		// Shows on the People screen as a pending invite.
		mvc.perform(get("/settings/people").session(login("jordan@maple.example")))
				.andExpect(status().isOk())
				.andExpect(content().string(containsString("New Hire")))
				.andExpect(content().string(containsString("Pending invite")));
	}

	@Test
	void managerResendsInvitationSupersedingTheOldLink() throws Exception {
		mvc.perform(post("/settings/people").session(login("jordan@maple.example")).with(csrf())
				.param("fullName", "Resend Me").param("email", "resend@peopletest.example")
				.param("role", "EMPLOYEE").param("schedulable", "false"))
				.andExpect(status().is3xxRedirection());
		UUID id = jdbc.sql("SELECT id FROM app_user WHERE email = 'resend@peopletest.example'")
				.query(UUID.class).single();

		mvc.perform(post("/settings/people/{id}/resend", id).session(login("jordan@maple.example")).with(csrf()))
				.andExpect(status().is3xxRedirection());

		// Two tokens issued in total, but only the newest remains live (the old one was superseded).
		assertEquals(2L, jdbc.sql("SELECT count(*) FROM auth_token WHERE user_id = :id").param("id", id)
				.query(Long.class).single());
		assertEquals(1L, liveTokenCount(id));
	}

	@Test
	void managerDeactivatesAnAccount() throws Exception {
		mvc.perform(post("/settings/people").session(login("jordan@maple.example")).with(csrf())
				.param("fullName", "Temp Lead").param("email", "templead@peopletest.example")
				.param("role", "ASSISTANT_MANAGER").param("schedulable", "false"))
				.andExpect(status().is3xxRedirection());
		UUID id = jdbc.sql("SELECT id FROM app_user WHERE email = 'templead@peopletest.example'")
				.query(UUID.class).single();

		mvc.perform(post("/settings/people/{id}/active", id).session(login("jordan@maple.example")).with(csrf())
				.param("active", "false"))
				.andExpect(status().is3xxRedirection());

		assertFalse(jdbc.sql("SELECT active FROM app_user WHERE id = :id").param("id", id).query(Boolean.class).single());
	}

	@Test
	void assistantManagerCannotUsePersonnelApi() throws Exception {
		// Personnel administration is manager-only — server-side, not just hidden (§B).
		mvc.perform(post("/settings/people").session(login("casey@maple.example")).with(csrf())
				.param("fullName", "X").param("email", "x@peopletest.example").param("role", "EMPLOYEE"))
				.andExpect(status().isForbidden());
	}

	private long liveTokenCount(UUID userId) {
		return jdbc.sql("SELECT count(*) FROM auth_token WHERE user_id = :id AND used_at IS NULL")
				.param("id", userId).query(Long.class).single();
	}

	private MockHttpSession login(String email) throws Exception {
		MvcResult result = mvc.perform(formLogin().user(email).password("demo1234"))
				.andExpect(authenticated()).andReturn();
		return (MockHttpSession) result.getRequest().getSession(false);
	}
}

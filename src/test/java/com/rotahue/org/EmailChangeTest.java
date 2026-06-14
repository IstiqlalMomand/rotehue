/*
 * RotaHue — manager-initiated email change test (Account spec decision #3 + Part 5).
 *
 * Against a real PostgreSQL: a manager changes a staff member's login email; the person then signs
 * in with the new address and no longer the old; the change ends the user's existing session (the
 * email IS the username, so they must sign in afresh); and a duplicate email is rejected, leaving
 * the account untouched. Dedicated users use @emailtest.example and are removed in @AfterEach.
 */
package com.rotahue.org;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestBuilders.formLogin;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.response.SecurityMockMvcResultMatchers.authenticated;
import static org.springframework.security.test.web.servlet.response.SecurityMockMvcResultMatchers.unauthenticated;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.UUID;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import com.rotahue.TestcontainersConfiguration;
import com.rotahue.identity.Role;
import com.rotahue.identity.domain.User;
import com.rotahue.identity.domain.UserRepository;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("dev")
@Import(TestcontainersConfiguration.class)
class EmailChangeTest {

	private static final UUID MAPLE_STORE = UUID.fromString("11111111-1111-1111-1111-111111111111");
	private static final String PASSWORD = "Mail-Maple-7";

	@Autowired
	private MockMvc mvc;
	@Autowired
	private JdbcClient jdbc;
	@Autowired
	private UserRepository users;
	@Autowired
	private PasswordEncoder passwordEncoder;

	private UUID userId;
	private String oldEmail;

	@BeforeEach
	void createActiveUser() {
		userId = UUID.randomUUID();
		oldEmail = "before-" + userId + "@emailtest.example";
		users.save(new User(userId, MAPLE_STORE, oldEmail, passwordEncoder.encode(PASSWORD),
				Role.EMPLOYEE, "Mail Mover", true));
	}

	@AfterEach
	void cleanup() {
		jdbc.sql("""
				DELETE FROM audit_log WHERE actor_id IN
				    (SELECT id FROM app_user WHERE email LIKE '%@emailtest.example')
				   OR entity_id IN (SELECT id FROM app_user WHERE email LIKE '%@emailtest.example')
				""").update();
		jdbc.sql("DELETE FROM app_user WHERE email LIKE '%@emailtest.example'").update();
	}

	@Test
	void managerChangesEmailAndUserSignsInWithTheNewAddress() throws Exception {
		String newEmail = "after-" + UUID.randomUUID() + "@emailtest.example";
		mvc.perform(post("/settings/people/{id}/email", userId).session(managerSession()).with(csrf())
				.param("email", newEmail))
				.andExpect(status().is3xxRedirection());

		mvc.perform(formLogin().user(newEmail).password(PASSWORD)).andExpect(authenticated());
		mvc.perform(formLogin().user(oldEmail).password(PASSWORD)).andExpect(unauthenticated());
	}

	@Test
	void changingEmailEndsTheUsersExistingSession() throws Exception {
		MockHttpSession userSession = userLogin();
		mvc.perform(get("/me/account").session(userSession)).andExpect(status().isOk());

		String newEmail = "after-" + UUID.randomUUID() + "@emailtest.example";
		mvc.perform(post("/settings/people/{id}/email", userId).session(managerSession()).with(csrf())
				.param("email", newEmail))
				.andExpect(status().is3xxRedirection());

		// The user's old session is now expired and bounced to the login page.
		mvc.perform(get("/me/account").session(userSession))
				.andExpect(redirectedUrl("/login?expired"));
	}

	@Test
	void duplicateEmailIsRejectedAndLeavesTheAccountUnchanged() throws Exception {
		// jordan@maple.example is a seeded account — taking its email must be refused.
		mvc.perform(post("/settings/people/{id}/email", userId).session(managerSession()).with(csrf())
				.param("email", "jordan@maple.example"))
				.andExpect(status().is3xxRedirection());

		assertEquals(oldEmail, jdbc.sql("SELECT email FROM app_user WHERE id = :id").param("id", userId)
				.query(String.class).single());
		mvc.perform(formLogin().user(oldEmail).password(PASSWORD)).andExpect(authenticated());
	}

	private MockHttpSession managerSession() throws Exception {
		return sessionFor("jordan@maple.example", "demo1234");
	}

	private MockHttpSession userLogin() throws Exception {
		return sessionFor(oldEmail, PASSWORD);
	}

	private MockHttpSession sessionFor(String email, String password) throws Exception {
		MvcResult result = mvc.perform(formLogin().user(email).password(password))
				.andExpect(authenticated()).andReturn();
		return (MockHttpSession) result.getRequest().getSession(false);
	}
}

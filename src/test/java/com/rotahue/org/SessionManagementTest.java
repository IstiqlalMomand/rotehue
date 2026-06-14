/*
 * RotaHue — session sign-out test (Account spec Part 5; locked decision #2).
 *
 * Verifies the SessionRegistry wiring end-to-end against a real PostgreSQL: with two concurrent
 * sessions for one user, the explicit "sign out other devices" action and a password change both
 * expire the OTHER session while keeping the acting one — an expired session is bounced to
 * /login?expired on its next request. A dedicated ACTIVE user is created per run (@sessiontest)
 * so seeded accounts are untouched; @AfterEach removes it with its audit rows.
 */
package com.rotahue.org;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestBuilders.formLogin;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.response.SecurityMockMvcResultMatchers.authenticated;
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
class SessionManagementTest {

	private static final UUID MAPLE_STORE = UUID.fromString("11111111-1111-1111-1111-111111111111");
	private static final String PASSWORD = "Sess-Maple-7";
	private static final String NEW_PASSWORD = "Sess-Maple-9";

	@Autowired
	private MockMvc mvc;
	@Autowired
	private JdbcClient jdbc;
	@Autowired
	private UserRepository users;
	@Autowired
	private PasswordEncoder passwordEncoder;

	private String email;

	@BeforeEach
	void createActiveUser() {
		email = "twosession-" + UUID.randomUUID() + "@sessiontest.example";
		users.save(new User(UUID.randomUUID(), MAPLE_STORE, email, passwordEncoder.encode(PASSWORD),
				Role.EMPLOYEE, "Two Session", true));
	}

	@AfterEach
	void cleanup() {
		jdbc.sql("""
				DELETE FROM audit_log WHERE actor_id IN
				    (SELECT id FROM app_user WHERE email LIKE '%@sessiontest.example')
				   OR entity_id IN (SELECT id FROM app_user WHERE email LIKE '%@sessiontest.example')
				""").update();
		jdbc.sql("DELETE FROM app_user WHERE email LIKE '%@sessiontest.example'").update();
	}

	@Test
	void signingOutOtherDevicesExpiresThemButKeepsTheCurrentOne() throws Exception {
		MockHttpSession deviceA = login();
		MockHttpSession deviceB = login();

		// From device B, sign out the others.
		mvc.perform(post("/me/account/sign-out-others").session(deviceB).with(csrf()))
				.andExpect(status().is3xxRedirection());

		// Device A's next request is bounced to the login page; device B still works.
		mvc.perform(get("/me/account").session(deviceA))
				.andExpect(redirectedUrl("/login?expired"));
		mvc.perform(get("/me/account").session(deviceB)).andExpect(status().isOk());
	}

	@Test
	void changingPasswordSignsOutTheOtherSessions() throws Exception {
		MockHttpSession deviceA = login();
		MockHttpSession deviceB = login();

		mvc.perform(post("/me/account/password").session(deviceB).with(csrf())
				.param("currentPassword", PASSWORD)
				.param("newPassword", NEW_PASSWORD)
				.param("confirmPassword", NEW_PASSWORD))
				.andExpect(status().is3xxRedirection());

		mvc.perform(get("/me/account").session(deviceA))
				.andExpect(redirectedUrl("/login?expired"));
		mvc.perform(get("/me/account").session(deviceB)).andExpect(status().isOk());
	}

	private MockHttpSession login() throws Exception {
		MvcResult result = mvc.perform(formLogin().user(email).password(PASSWORD))
				.andExpect(authenticated()).andReturn();
		return (MockHttpSession) result.getRequest().getSession(false);
	}
}

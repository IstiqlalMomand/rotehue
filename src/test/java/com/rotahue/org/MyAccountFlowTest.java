/*
 * RotaHue — My Account + change-password flow test (Account spec Parts 2 & 4).
 *
 * Against a real PostgreSQL: a signed-in user changes their own password and then signs in with the
 * new one (and no longer the old); a wrong current password and a weak new password are both
 * rejected without changing anything; and the account page shows the read-only profile plus the
 * always-on notifications. A dedicated ACTIVE user is created per run (unique @accounttest.example
 * email) so seeded accounts are never mutated; @AfterEach removes it with its audit rows.
 */
package com.rotahue.org;

import static org.hamcrest.Matchers.containsString;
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
class MyAccountFlowTest {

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

	private String email;

	@BeforeEach
	void createActiveUser() {
		email = "holder-" + UUID.randomUUID() + "@accounttest.example";
		users.save(new User(UUID.randomUUID(), MAPLE_STORE, email, passwordEncoder.encode(OLD_PASSWORD),
				Role.EMPLOYEE, "Account Holder", true));
	}

	@AfterEach
	void cleanup() {
		jdbc.sql("""
				DELETE FROM audit_log WHERE actor_id IN
				    (SELECT id FROM app_user WHERE email LIKE '%@accounttest.example')
				   OR entity_id IN (SELECT id FROM app_user WHERE email LIKE '%@accounttest.example')
				""").update();
		jdbc.sql("DELETE FROM app_user WHERE email LIKE '%@accounttest.example'").update();
	}

	@Test
	void userChangesPasswordThenSignsInWithTheNewOne() throws Exception {
		mvc.perform(post("/me/account/password").session(login()).with(csrf())
				.param("currentPassword", OLD_PASSWORD)
				.param("newPassword", NEW_PASSWORD)
				.param("confirmPassword", NEW_PASSWORD))
				.andExpect(status().is3xxRedirection());

		mvc.perform(formLogin().user(email).password(NEW_PASSWORD)).andExpect(authenticated());
		mvc.perform(formLogin().user(email).password(OLD_PASSWORD)).andExpect(unauthenticated());
	}

	@Test
	void wrongCurrentPasswordLeavesThePasswordUnchanged() throws Exception {
		mvc.perform(post("/me/account/password").session(login()).with(csrf())
				.param("currentPassword", "not-the-password")
				.param("newPassword", NEW_PASSWORD)
				.param("confirmPassword", NEW_PASSWORD))
				.andExpect(status().is3xxRedirection());

		// Nothing changed: the old password still works, the attempted new one does not.
		mvc.perform(formLogin().user(email).password(OLD_PASSWORD)).andExpect(authenticated());
		mvc.perform(formLogin().user(email).password(NEW_PASSWORD)).andExpect(unauthenticated());
	}

	@Test
	void weakNewPasswordIsRejected() throws Exception {
		mvc.perform(post("/me/account/password").session(login()).with(csrf())
				.param("currentPassword", OLD_PASSWORD)
				.param("newPassword", "short")
				.param("confirmPassword", "short"))
				.andExpect(status().is3xxRedirection());

		mvc.perform(formLogin().user(email).password(OLD_PASSWORD)).andExpect(authenticated());
	}

	@Test
	void accountPageShowsReadOnlyProfileAndAlwaysOnNotifications() throws Exception {
		mvc.perform(get("/me/account").session(login()))
				.andExpect(status().isOk())
				.andExpect(content().string(containsString("Account Holder")))
				.andExpect(content().string(containsString(email)))
				.andExpect(content().string(containsString("managed from the People screen")))
				.andExpect(content().string(containsString("Change password")))
				.andExpect(content().string(containsString("Coverage requests")))
				.andExpect(content().string(containsString("Schedule published")));
	}

	private MockHttpSession login() throws Exception {
		MvcResult result = mvc.perform(formLogin().user(email).password(OLD_PASSWORD))
				.andExpect(authenticated()).andReturn();
		return (MockHttpSession) result.getRequest().getSession(false);
	}
}

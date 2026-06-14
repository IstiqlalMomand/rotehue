/*
 * RotaHue — security + shell integration test.
 *
 * Proves the Step 4 auth contract (§3.9 / §4.1) and the Step 5 shell rendering, against a
 * real PostgreSQL (Testcontainers) seeded with the demo users (dev profile): authentication
 * is required, form login authenticates against app_user via BCrypt, routes are gated by
 * role, the role-aware shell renders after login, and static assets are served.
 */
package com.rotahue.identity;

import static org.hamcrest.Matchers.containsString;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestBuilders.formLogin;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.security.test.web.servlet.response.SecurityMockMvcResultMatchers.authenticated;
import static org.springframework.security.test.web.servlet.response.SecurityMockMvcResultMatchers.unauthenticated;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import com.rotahue.TestcontainersConfiguration;

/**
 * Exercises authentication, role-based route gating, and shell rendering against the
 * seeded demo store.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("dev") // loads the demo seed (Maple St. users) via Flyway's db/seed location
@Import(TestcontainersConfiguration.class)
class SecurityIntegrationTest {

	@Autowired
	private MockMvc mvc;

	// ---- Authentication --------------------------------------------------------------

	@Test
	void anonymousRequestIsRedirectedToLogin() throws Exception {
		mvc.perform(get("/"))
				.andExpect(status().is3xxRedirection())
				.andExpect(redirectedUrl("/login"));
	}

	@Test
	void loginPageIsPublic() throws Exception {
		mvc.perform(get("/login")).andExpect(status().isOk());
	}

	@Test
	void seededManagerCanLogIn() throws Exception {
		// Authenticates through the real UserDetailsService + BCrypt against the seeded hash.
		mvc.perform(formLogin().user("jordan@maple.example").password("demo1234"))
				.andExpect(authenticated().withRoles("MANAGER"));
	}

	@Test
	void seededEmployeeCanLogIn() throws Exception {
		mvc.perform(formLogin().user("alex@maple.example").password("demo1234"))
				.andExpect(authenticated().withRoles("EMPLOYEE"));
	}

	@Test
	void wrongPasswordIsRejected() throws Exception {
		mvc.perform(formLogin().user("jordan@maple.example").password("not-the-password"))
				.andExpect(unauthenticated());
	}

	// ---- Authorization (role gating) -------------------------------------------------

	@Test
	void anyStaffMemberCanReachSelfService() throws Exception {
		// Self-service is open to all staff: even a (non-scheduled) manager can manage their own
		// availability/schedule (rotahue-roles-final §A). schedulable only governs auto-scheduling.
		mvc.perform(get("/me/schedule").session(login("jordan@maple.example"))).andExpect(status().isOk());
	}

	@Test
	void employeeMayNotEnterManagerArea() throws Exception {
		mvc.perform(get("/team/week").with(user("alex").roles("EMPLOYEE")))
				.andExpect(status().isForbidden());
	}

	@Test
	void seededAssistantManagerCanLogIn() throws Exception {
		mvc.perform(formLogin().user("casey@maple.example").password("demo1234"))
				.andExpect(authenticated().withRoles("ASSISTANT_MANAGER"));
	}

	@Test
	void assistantManagerReachesOperationalSurfaces() throws Exception {
		// A deputy shares the manager's operational surfaces (rotahue-roles-final §B).
		MockHttpSession session = login("casey@maple.example");
		mvc.perform(get("/team/week").session(session)).andExpect(status().isOk());
		mvc.perform(get("/approvals").session(session)).andExpect(status().isOk());
		mvc.perform(get("/settings/staffing").session(session)).andExpect(status().isOk());
		mvc.perform(get("/audit").session(session)).andExpect(status().isOk());
	}

	@Test
	void assistantManagerSelfServesButCannotAdminister() throws Exception {
		MockHttpSession session = login("casey@maple.example");
		// Self-service is open to all staff — an assistant manages their own time...
		mvc.perform(get("/me/schedule").session(session)).andExpect(status().isOk());
		// ...but personnel administration is reserved for managers (rotahue-roles-final §B).
		mvc.perform(get("/settings/people").session(session)).andExpect(status().isForbidden());
	}

	// ---- Shell rendering (Step 5) ----------------------------------------------------

	@Test
	void managerHomeRendersShellWithManagerNav() throws Exception {
		MockHttpSession session = login("jordan@maple.example");
		mvc.perform(get("/").session(session))
				.andExpect(status().isOk())
				.andExpect(content().string(containsString("Welcome")))
				.andExpect(content().string(containsString("Weekly grid")))   // manager sidebar item
				.andExpect(content().string(containsString("Not scheduled"))); // legend label (DayStatus)
	}

	@Test
	void employeeHomeRendersShellWithEmployeeNav() throws Exception {
		MockHttpSession session = login("alex@maple.example");
		mvc.perform(get("/").session(session))
				.andExpect(status().isOk())
				.andExpect(content().string(containsString("My schedule")))   // employee sidebar item
				.andExpect(content().string(containsString("Sign out")));
	}

	@Test
	void staticAssetsAreServedPublicly() throws Exception {
		mvc.perform(get("/css/rotahue.css")).andExpect(status().isOk());
		mvc.perform(get("/js/htmx.min.js")).andExpect(status().isOk());
		mvc.perform(get("/js/rotahue.js")).andExpect(status().isOk());
	}

	/** Logs a seeded user in and returns the authenticated session for reuse. */
	private MockHttpSession login(String email) throws Exception {
		MvcResult result = mvc.perform(formLogin().user(email).password("demo1234"))
				.andExpect(authenticated())
				.andReturn();
		return (MockHttpSession) result.getRequest().getSession(false);
	}
}

/*
 * RotaHue — schedulable opt-in test (rotahue-roles-final §A).
 *
 * Two things the flag does and doesn't do:
 *   • Self-service is open to ALL staff — the seeded assistant manager (admin-only, not
 *     schedulable) can still reach their own availability/schedule.
 *   • `schedulable` governs ROSTER membership: a non-schedulable user is NOT a candidate on the
 *     manager's grid until a manager opts them into working shifts.
 * The flag is flipped via JdbcClient and reset in @AfterEach so other tests see Casey as seeded.
 */
package com.rotahue.identity;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestBuilders.formLogin;
import static org.springframework.security.test.web.servlet.response.SecurityMockMvcResultMatchers.authenticated;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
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
class SchedulableStaffTest {

	private static final UUID CASEY = UUID.fromString("88888888-8888-8888-8888-888888888888"); // assistant manager

	@Autowired
	private MockMvc mvc;
	@Autowired
	private JdbcClient jdbc;

	/** Reset the opt-in so the shared container shows Casey admin-only (as seeded) for other tests. */
	@AfterEach
	void reset() {
		jdbc.sql("UPDATE app_user SET schedulable = false WHERE id = :id").param("id", CASEY).update();
		jdbc.sql("DELETE FROM employee_profile WHERE user_id = :id").param("id", CASEY).update();
	}

	@Test
	void everyStaffMemberCanSelfServe() throws Exception {
		// Self-service is open to all staff — the assistant manager, admin-only and not schedulable,
		// can still manage their own availability and schedule (rotahue-roles-final §A).
		mvc.perform(get("/me/schedule").session(login("casey@maple.example"))).andExpect(status().isOk());
		mvc.perform(get("/me/availability").session(login("casey@maple.example"))).andExpect(status().isOk());
	}

	@Test
	void schedulableControlsRosterMembership() throws Exception {
		// While admin-only, the assistant is NOT a candidate on the manager's grid...
		String before = mvc.perform(get("/team/week").session(login("jordan@maple.example")))
				.andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
		assertFalse(before.contains("Casey Brooks"), "a non-schedulable user must not be a grid row");

		// ...until a manager opts them into working shifts.
		makeSchedulable(CASEY, 100);
		String after = mvc.perform(get("/team/week").session(login("jordan@maple.example")))
				.andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
		assertTrue(after.contains("Casey Brooks"), "an opted-in user joins the roster/grid");
	}

	private void makeSchedulable(UUID id, int monthlyHours) {
		jdbc.sql("UPDATE app_user SET schedulable = true WHERE id = :id").param("id", id).update();
		jdbc.sql("""
				INSERT INTO employee_profile (user_id, monthly_contract_hours) VALUES (:id, :h)
				ON CONFLICT (user_id) DO NOTHING
				""").param("id", id).param("h", monthlyHours).update();
	}

	private MockHttpSession login(String email) throws Exception {
		MvcResult result = mvc.perform(formLogin().user(email).password("demo1234"))
				.andExpect(authenticated()).andReturn();
		return (MockHttpSession) result.getRequest().getSession(false);
	}
}

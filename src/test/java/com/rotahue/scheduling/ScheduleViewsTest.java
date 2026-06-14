/*
 * RotaHue — read-view integration test (Phase 0 "done when").
 *
 * Verifies the flagship grid and the employee calendar render against the seeded store
 * (Testcontainers + dev profile): the grid composes the roster (Identity) with contract
 * hours (Org) and statuses (read model), and the calendar shows the employee's month. With
 * no shifts/blocks seeded yet, every cell resolves to the neutral 🟨 state — exactly the
 * colour-correct empty grid Phase 0 targets.
 */
package com.rotahue.scheduling;

import static org.hamcrest.Matchers.containsString;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestBuilders.formLogin;
import static org.springframework.security.test.web.servlet.response.SecurityMockMvcResultMatchers.authenticated;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import com.rotahue.TestcontainersConfiguration;

/**
 * Exercises the weekly grid and monthly calendar end-to-end on seeded data.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("dev")
@Import(TestcontainersConfiguration.class)
class ScheduleViewsTest {

	@Autowired
	private MockMvc mvc;

	@Test
	void managerGridShowsRosterWithContractHours() throws Exception {
		MockHttpSession session = login("jordan@maple.example"); // manager
		mvc.perform(get("/team/week").session(session))
				.andExpect(status().isOk())
				.andExpect(content().string(containsString("Weekly Schedule")))
				.andExpect(content().string(containsString("Alex Rivera")))   // roster from Identity
				.andExpect(content().string(containsString("120h")));          // contract hours from Org
	}

	@Test
	void gridSupportsWeekNavigation() throws Exception {
		MockHttpSession session = login("jordan@maple.example");
		mvc.perform(get("/team/week").param("date", "2026-06-10").session(session))
				.andExpect(status().isOk())
				.andExpect(content().string(containsString("Weekly Schedule")));
	}

	@Test
	void employeeCalendarShowsTheirMonth() throws Exception {
		MockHttpSession session = login("alex@maple.example"); // employee, 120h contract
		mvc.perform(get("/me/schedule").param("month", "2026-06").session(session))
				.andExpect(status().isOk())
				.andExpect(content().string(containsString("June 2026")))
				.andExpect(content().string(containsString("Hours booked this month")))
				.andExpect(content().string(containsString("120h target")));
	}

	private MockHttpSession login(String email) throws Exception {
		MvcResult result = mvc.perform(formLogin().user(email).password("demo1234"))
				.andExpect(authenticated()).andReturn();
		return (MockHttpSession) result.getRequest().getSession(false);
	}
}

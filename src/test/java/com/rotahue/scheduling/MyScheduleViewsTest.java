/*
 * RotaHue — employee "My Schedule" views test (Feature 4: weekly team grid + monthly, read-only).
 *
 * Against the seeded store (Testcontainers + dev profile): after a month is published, the
 * employee's WEEKLY view shows the full team grid (every employee as a row, with the viewer's own
 * row marked "(you)") and the published shifts as Green cells — the same grid the manager sees,
 * read-only. The monthly view renders, and an employee is denied the manager grid server-side
 * (read-only enforced by the RBAC URL gate, not by hiding controls). Uses 2032 — untouched by
 * other tests.
 */
package com.rotahue.scheduling;

import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestBuilders.formLogin;
import static org.springframework.security.test.web.servlet.response.SecurityMockMvcResultMatchers.authenticated;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.YearMonth;
import java.util.UUID;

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
import com.rotahue.scheduling.application.SchedulingService;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("dev")
@Import(TestcontainersConfiguration.class)
class MyScheduleViewsTest {

	private static final UUID STORE = UUID.fromString("11111111-1111-1111-1111-111111111111");
	private static final UUID MANAGER = UUID.fromString("22222222-2222-2222-2222-222222222222");

	@Autowired
	private SchedulingService scheduling;
	@Autowired
	private MockMvc mvc;

	@Test
	void weeklyViewShowsTheFullTeamGridReadOnly() throws Exception {
		YearMonth month = YearMonth.of(2032, 3);
		scheduling.generateDraft(STORE, MANAGER, month);
		scheduling.publish(STORE, MANAGER, month);

		String html = mvc.perform(get("/me/schedule/week").param("date", "2032-03-04").session(login("alex@maple.example")))
				.andExpect(status().isOk()).andReturn().getResponse().getContentAsString();

		// The full team grid: every employee is a row, the viewer's own row is marked, and the
		// published shifts render as Green cells. The generator now defaults each shift to 09:00 + the
		// nominal length, so a published shift shows its time rather than "time not set".
		assertTrue(html.contains("Alex Rivera (you)"), "the viewer's own row should be marked");
		assertTrue(html.contains("Marcus Lee") && html.contains("Dana Okoro"), "coworkers should appear as rows");
		assertTrue(html.contains("09:00"), "published shifts should render as Green cells with their default times");
	}

	@Test
	void monthlyViewRendersForEmployee() throws Exception {
		mvc.perform(get("/me/schedule").param("month", "2032-03").session(login("alex@maple.example")))
				.andExpect(status().isOk());
	}

	@Test
	void employeeCannotReachManagerGridServerSide() throws Exception {
		// Read-only is enforced by the URL role gate, not by hiding controls: an employee hitting a
		// manager route is rejected server-side (403), whatever the UI exposes.
		mvc.perform(get("/team/week").session(login("alex@maple.example")))
				.andExpect(status().isForbidden());
	}

	private MockHttpSession login(String email) throws Exception {
		MvcResult result = mvc.perform(formLogin().user(email).password("demo1234"))
				.andExpect(authenticated()).andReturn();
		return (MockHttpSession) result.getRequest().getSession(false);
	}
}

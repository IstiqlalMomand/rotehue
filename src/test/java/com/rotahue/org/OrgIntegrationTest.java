/*
 * RotaHue — Org module integration test.
 *
 * Verifies the UC5 headcount-resolution rule (override > weekday pattern > 0) and config
 * reads against the real seeded store (Testcontainers + dev profile), plus that the
 * staffing settings screen renders. Resolution is the module's load-bearing business
 * logic, so it's tested here rather than deferred.
 */
package com.rotahue.org;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestBuilders.formLogin;
import static org.springframework.security.test.web.servlet.response.SecurityMockMvcResultMatchers.authenticated;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.math.BigDecimal;
import java.time.LocalDate;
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

/**
 * Exercises staffing resolution, config reads, and the settings screen on seeded data.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("dev")
@Import(TestcontainersConfiguration.class)
class OrgIntegrationTest {

	/** The seeded "Maple St." store (R__dev_seed.sql). */
	private static final UUID STORE = UUID.fromString("11111111-1111-1111-1111-111111111111");

	@Autowired
	private StaffingTargets targets;
	@Autowired
	private SchedulerSettings settings;
	@Autowired
	private MockMvc mvc;

	@Test
	void weekdayPatternResolves() {
		// Seed pattern: Wed=5, Sat=6. Jun 2026 starts on a Monday, so Jun 17 is a Wed, Jun 13 a Sat.
		assertEquals(5, targets.requiredHeadcount(STORE, LocalDate.of(2026, 6, 17)));
		assertEquals(6, targets.requiredHeadcount(STORE, LocalDate.of(2026, 6, 13)));
	}

	@Test
	void dateOverrideBeatsPattern() {
		// Jun 20 is a Saturday (pattern would be 6) but a seeded override sets it to 7.
		assertEquals(7, targets.requiredHeadcount(STORE, LocalDate.of(2026, 6, 20)));
	}

	@Test
	void rangeResolutionMixesPatternAndOverrides() {
		var demand = targets.requiredHeadcounts(STORE, LocalDate.of(2026, 6, 19), LocalDate.of(2026, 6, 21));
		assertEquals(6, demand.get(LocalDate.of(2026, 6, 19))); // Fri pattern
		assertEquals(7, demand.get(LocalDate.of(2026, 6, 20))); // Sat override
		assertEquals(7, demand.get(LocalDate.of(2026, 6, 21))); // Sun override
	}

	@Test
	void configIsReadable() {
		SchedulerConfigView c = settings.forStore(STORE);
		assertTrue(c.nominalShiftHours().compareTo(new BigDecimal("8")) == 0);
		assertEquals(33, c.maxHolidayDaysPerYear());
		assertEquals(14, c.maxConsecutiveHolidayDays());
	}

	@Test
	void staffingScreenRendersForManager() throws Exception {
		MvcResult login = mvc.perform(formLogin().user("jordan@maple.example").password("demo1234"))
				.andExpect(authenticated()).andReturn();
		MockHttpSession session = (MockHttpSession) login.getRequest().getSession(false);
		mvc.perform(get("/settings/staffing").session(session))
				.andExpect(status().isOk())
				.andExpect(content().string(content_contains("Weekly headcount")));
	}

	// Tiny helper to keep the matcher import list short.
	private static org.hamcrest.Matcher<String> content_contains(String s) {
		return org.hamcrest.Matchers.containsString(s);
	}
}

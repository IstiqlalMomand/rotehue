/*
 * RotaHue — Holiday flow integration test (Phase 2 "done when": approved holiday paints Blue
 * across future months).
 *
 * Exercises UC3/UC4 against the seeded store (Testcontainers + dev profile): request →
 * approve → 🟦 BLUE via the read model; the 14-consecutive and 33-annual caps, the planning
 * window, and overlap are all enforced; the live preview computes limits; and the manager
 * queue + decision work over HTTP. The window is checked against a date the service is
 * given, so tests pass an in-window November date without touching the global clock.
 */
package com.rotahue.holiday;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestBuilders.formLogin;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.response.SecurityMockMvcResultMatchers.authenticated;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.LocalDate;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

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
import com.rotahue.holiday.application.HolidayPreview;
import com.rotahue.holiday.application.HolidayService;
import com.rotahue.identity.EmployeeSummary;
import com.rotahue.identity.Employees;
import com.rotahue.identity.Role;
import com.rotahue.shared.error.BusinessRuleException;
import com.rotahue.shared.readmodel.DayStatus;
import com.rotahue.shared.readmodel.DayStatusView;
import com.rotahue.shared.readmodel.ScheduleReadModel;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("dev")
@Import(TestcontainersConfiguration.class)
class HolidayFlowTest {

	private static final UUID STORE = UUID.fromString("11111111-1111-1111-1111-111111111111");
	private static final UUID MANAGER = UUID.fromString("22222222-2222-2222-2222-222222222222");
	private static final UUID ALEX = UUID.fromString("33333333-3333-3333-3333-333333333333");
	private static final UUID PRIYA = UUID.fromString("44444444-4444-4444-4444-444444444444");
	private static final UUID MARCUS = UUID.fromString("55555555-5555-5555-5555-555555555555");
	private static final UUID DANA = UUID.fromString("66666666-6666-6666-6666-666666666666");
	private static final UUID SAM = UUID.fromString("77777777-7777-7777-7777-777777777777");
	private static final LocalDate IN_WINDOW = LocalDate.of(2026, 11, 15); // Nov 2026 → plan 2027
	private static final int YEAR = 2027;

	@Autowired
	private HolidayService holidays;
	@Autowired
	private ScheduleReadModel readModel;
	@Autowired
	private Employees employees;
	@Autowired
	private MockMvc mvc;

	@Test
	void approvedHolidayPaintsBlue() {
		holidays.request(ALEX, STORE, YEAR, LocalDate.of(2027, 3, 9), LocalDate.of(2027, 3, 13), IN_WINDOW);
		holidays.approve(requestId(ALEX, LocalDate.of(2027, 3, 9)), MANAGER, Role.MANAGER, storeIds());

		Map<LocalDate, DayStatus> alex = statusesFor(ALEX, LocalDate.of(2027, 3, 1), LocalDate.of(2027, 3, 31));
		assertEquals(DayStatus.BLUE, alex.get(LocalDate.of(2027, 3, 9)));
		assertEquals(DayStatus.BLUE, alex.get(LocalDate.of(2027, 3, 13)));
		assertEquals(DayStatus.BLUE, alex.get(LocalDate.of(2027, 3, 11)));
	}

	@Test
	void blockOverConsecutiveLimitIsRejected() {
		// 20 calendar days > the 14-consecutive cap.
		assertThrows(BusinessRuleException.class, () -> holidays.request(
				DANA, STORE, YEAR, LocalDate.of(2027, 4, 1), LocalDate.of(2027, 4, 20), IN_WINDOW));
	}

	@Test
	void annualLimitIsEnforced() {
		holidays.request(SAM, STORE, YEAR, LocalDate.of(2027, 3, 1), LocalDate.of(2027, 3, 14), IN_WINDOW); // 14
		holidays.request(SAM, STORE, YEAR, LocalDate.of(2027, 4, 1), LocalDate.of(2027, 4, 14), IN_WINDOW); // 28
		// 28 + 10 = 38 > 33.
		assertThrows(BusinessRuleException.class, () -> holidays.request(
				SAM, STORE, YEAR, LocalDate.of(2027, 5, 1), LocalDate.of(2027, 5, 10), IN_WINDOW));
	}

	@Test
	void planningWindowClosedOutsideNovemberDecember() {
		LocalDate june = LocalDate.of(2026, 6, 15);
		assertThrows(BusinessRuleException.class, () -> holidays.request(
				MARCUS, STORE, YEAR, LocalDate.of(2027, 3, 1), LocalDate.of(2027, 3, 5), june));
	}

	@Test
	void overlappingPeriodsAreRejected() {
		holidays.request(PRIYA, STORE, YEAR, LocalDate.of(2027, 2, 1), LocalDate.of(2027, 2, 10), IN_WINDOW);
		assertThrows(BusinessRuleException.class, () -> holidays.request(
				PRIYA, STORE, YEAR, LocalDate.of(2027, 2, 5), LocalDate.of(2027, 2, 15), IN_WINDOW));
	}

	@Test
	void previewComputesLimits() {
		HolidayPreview ok = holidays.preview(ALEX, STORE, YEAR, LocalDate.of(2027, 9, 1), LocalDate.of(2027, 9, 5));
		assertEquals(5, ok.blockDays());
		assertTrue(ok.blockWithinLimit());

		HolidayPreview tooLong = holidays.preview(ALEX, STORE, YEAR, LocalDate.of(2027, 9, 1), LocalDate.of(2027, 9, 25));
		assertFalse(tooLong.blockWithinLimit());
		assertFalse(tooLong.valid());
	}

	@Test
	void plannerRendersForEmployee() throws Exception {
		MockHttpSession session = login("alex@maple.example");
		mvc.perform(get("/me/holidays").session(session))
				.andExpect(status().isOk())
				.andExpect(content().string(org.hamcrest.Matchers.containsString("Annual Leave")));
	}

	@Test
	void managerQueueShowsPendingAndApprovesOverHttp() throws Exception {
		holidays.request(MARCUS, STORE, YEAR, LocalDate.of(2027, 8, 1), LocalDate.of(2027, 8, 5), IN_WINDOW);
		UUID id = requestId(MARCUS, LocalDate.of(2027, 8, 1));

		MockHttpSession manager = login("jordan@maple.example");
		mvc.perform(get("/approvals/holiday").session(manager))
				.andExpect(status().isOk())
				.andExpect(content().string(org.hamcrest.Matchers.containsString("Marcus Lee")));

		mvc.perform(post("/holiday-requests/{id}/decision", id).session(manager).with(csrf())
				.param("decision", "approve"))
				.andExpect(status().isOk())
				.andExpect(content().string(org.hamcrest.Matchers.containsString("APPROVED")));

		assertEquals(DayStatus.BLUE,
				statusesFor(MARCUS, LocalDate.of(2027, 8, 1), LocalDate.of(2027, 8, 31)).get(LocalDate.of(2027, 8, 3)));
	}

	@Test
	void pendingHolidayCanBeWithdrawn() {
		holidays.request(MARCUS, STORE, YEAR, LocalDate.of(2027, 12, 8), LocalDate.of(2027, 12, 10), IN_WINDOW);
		UUID id = requestId(MARCUS, LocalDate.of(2027, 12, 8));
		holidays.withdraw(MARCUS, id);
		assertTrue(holidays.requestsFor(MARCUS, YEAR).stream().noneMatch(r -> r.id().equals(id)));
	}

	@Test
	void approvedHolidayExposesDecisionDateAndCannotBeWithdrawn() {
		holidays.request(DANA, STORE, YEAR, LocalDate.of(2027, 12, 8), LocalDate.of(2027, 12, 10), IN_WINDOW);
		UUID id = requestId(DANA, LocalDate.of(2027, 12, 8));
		holidays.approve(id, MANAGER, Role.MANAGER, storeIds());

		assertTrue(holidays.requestsFor(DANA, YEAR).stream()
				.filter(r -> r.id().equals(id)).findFirst().orElseThrow().decidedAt() != null);
		assertThrows(BusinessRuleException.class, () -> holidays.withdraw(DANA, id));
	}

	// ---- helpers --------------------------------------------------------------------

	private Set<UUID> storeIds() {
		return employees.activeEmployees(STORE).stream().map(EmployeeSummary::id).collect(Collectors.toSet());
	}

	private UUID requestId(UUID employeeId, LocalDate start) {
		return holidays.requestsFor(employeeId, YEAR).stream()
				.filter(r -> r.start().equals(start)).findFirst().orElseThrow().id();
	}

	private Map<LocalDate, DayStatus> statusesFor(UUID employeeId, LocalDate from, LocalDate to) {
		return readModel.effectiveStatuses(STORE, from, to).stream()
				.filter(v -> v.employeeId().equals(employeeId))
				.collect(Collectors.toMap(DayStatusView::day, DayStatusView::status));
	}

	private MockHttpSession login(String email) throws Exception {
		MvcResult result = mvc.perform(formLogin().user(email).password("demo1234"))
				.andExpect(authenticated()).andReturn();
		return (MockHttpSession) result.getRequest().getSession(false);
	}
}

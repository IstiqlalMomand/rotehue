/*
 * RotaHue — Availability flow integration test (Phase 1 "done when": approved unavailability
 * paints Red on the read model).
 *
 * Exercises UC1/UC2 end-to-end against the seeded store (Testcontainers + dev profile):
 * submit → approve → the days surface as 🟥 RED via the employee_day_status read model;
 * partial approval keeps only the chosen days; the submission window is closed for the
 * current month; each decision is audited in-transaction; and the manager queue + decision
 * round-trip work over HTTP. Distinct months per test keep the shared container collision-free.
 */
package com.rotahue.availability;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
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
import java.time.YearMonth;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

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
import com.rotahue.availability.application.AvailabilityService;
import com.rotahue.availability.domain.SubmissionStatus;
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
class AvailabilityFlowTest {

	private static final UUID STORE = UUID.fromString("11111111-1111-1111-1111-111111111111");
	private static final UUID MANAGER = UUID.fromString("22222222-2222-2222-2222-222222222222");
	private static final UUID ALEX = UUID.fromString("33333333-3333-3333-3333-333333333333");
	private static final UUID PRIYA = UUID.fromString("44444444-4444-4444-4444-444444444444");
	private static final UUID MARCUS = UUID.fromString("55555555-5555-5555-5555-555555555555");
	private static final UUID DANA = UUID.fromString("66666666-6666-6666-6666-666666666666");
	private static final UUID SAM = UUID.fromString("77777777-7777-7777-7777-777777777777");
	private static final YearMonth CURRENT = YearMonth.of(2026, 6); // store "today" is 2026-06

	@Autowired
	private AvailabilityService availability;
	@Autowired
	private ScheduleReadModel readModel;
	@Autowired
	private Employees employees;
	@Autowired
	private JdbcClient jdbc;
	@Autowired
	private MockMvc mvc;

	@Test
	void approvedUnavailabilityPaintsRed() {
		YearMonth aug = YearMonth.of(2026, 8);
		availability.submit(ALEX, aug, CURRENT, Set.of(LocalDate.of(2026, 8, 4), LocalDate.of(2026, 8, 5)));
		UUID id = availability.find(ALEX, aug).orElseThrow().id();
		availability.approve(id, MANAGER, Role.MANAGER, storeIds(), Set.of(LocalDate.of(2026, 8, 4), LocalDate.of(2026, 8, 5)));

		Map<LocalDate, DayStatus> alex = statusesFor(ALEX, aug);
		assertEquals(DayStatus.RED, alex.get(LocalDate.of(2026, 8, 4)));
		assertEquals(DayStatus.RED, alex.get(LocalDate.of(2026, 8, 5)));
		assertNull(alex.get(LocalDate.of(2026, 8, 6))); // unblocked → Yellow (absent from the view)
	}

	@Test
	void partialApprovalKeepsOnlyApprovedDays() {
		YearMonth sep = YearMonth.of(2026, 9);
		availability.submit(DANA, sep, CURRENT,
				Set.of(LocalDate.of(2026, 9, 1), LocalDate.of(2026, 9, 2), LocalDate.of(2026, 9, 3)));
		UUID id = availability.find(DANA, sep).orElseThrow().id();
		availability.approve(id, MANAGER, Role.MANAGER, storeIds(), Set.of(LocalDate.of(2026, 9, 1), LocalDate.of(2026, 9, 2)));

		Map<LocalDate, DayStatus> dana = statusesFor(DANA, sep);
		assertEquals(DayStatus.RED, dana.get(LocalDate.of(2026, 9, 1)));
		assertEquals(DayStatus.RED, dana.get(LocalDate.of(2026, 9, 2)));
		assertNull(dana.get(LocalDate.of(2026, 9, 3))); // dropped at approval → no block (UC2 ext 4a)
	}

	@Test
	void submissionWindowIsClosedForCurrentMonth() {
		// UC1 ext 4a: cannot submit for a month that has already started.
		assertThrows(BusinessRuleException.class,
				() -> availability.submit(SAM, CURRENT, CURRENT, Set.of(LocalDate.of(2026, 6, 20))));
	}

	@Test
	void decisionIsAuditedInTransaction() {
		YearMonth oct = YearMonth.of(2026, 10);
		availability.submit(MARCUS, oct, CURRENT, Set.of(LocalDate.of(2026, 10, 5)));
		UUID id = availability.find(MARCUS, oct).orElseThrow().id();
		availability.approve(id, MANAGER, Role.MANAGER, storeIds(), Set.of(LocalDate.of(2026, 10, 5)));

		Long logged = jdbc.sql(
				"SELECT count(*) FROM audit_log WHERE action = 'AVAILABILITY_APPROVED' AND entity_id = :id")
				.param("id", id).query(Long.class).single();
		assertEquals(1L, logged);
	}

	@Test
	void editorRendersForEmployee() throws Exception {
		MockHttpSession session = login("alex@maple.example");
		mvc.perform(get("/me/availability").session(session))
				.andExpect(status().isOk())
				.andExpect(content().string(org.hamcrest.Matchers.containsString("Unavailability")));
	}

	@Test
	void managerQueueShowsPendingAndApprovesOverHttp() throws Exception {
		YearMonth nov = YearMonth.of(2026, 11);
		availability.submit(PRIYA, nov, CURRENT, Set.of(LocalDate.of(2026, 11, 4)));
		UUID id = availability.find(PRIYA, nov).orElseThrow().id();

		MockHttpSession manager = login("jordan@maple.example");
		mvc.perform(get("/approvals").session(manager))
				.andExpect(status().isOk())
				.andExpect(content().string(org.hamcrest.Matchers.containsString("Priya Shah")));

		mvc.perform(post("/availability-submissions/{id}/decision", id).session(manager).with(csrf())
				.param("decision", "approve").param("days", "2026-11-04"))
				.andExpect(status().isOk())
				.andExpect(content().string(org.hamcrest.Matchers.containsString("APPROVED")));

		assertEquals(DayStatus.RED, statusesFor(PRIYA, nov).get(LocalDate.of(2026, 11, 4)));
	}

	@Test
	void selectionScriptsLoadRotahueBeforeAlpine() throws Exception {
		// Regression guard for the selection bug (Feature 3): the Alpine `rangePicker` is registered
		// on the alpine:init event in rotahue.js, so rotahue.js MUST load before alpine.min.js — which
		// fires that event as it starts — or no day selection ever initialises.
		String html = mvc.perform(get("/me/availability").session(login("alex@maple.example")))
				.andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
		int rotahue = html.indexOf("rotahue.js");
		int alpine = html.indexOf("alpine.min.js");
		assertTrue(rotahue > 0 && alpine > 0 && rotahue < alpine, "rotahue.js must load before alpine.min.js");
	}

	@Test
	void editorStaysEditableAfterSubmitAndCanBeWithdrawn() throws Exception {
		YearMonth jul = YearMonth.of(2030, 7);
		availability.submit(ALEX, jul, CURRENT, Set.of(LocalDate.of(2030, 7, 6)));
		assertEquals(SubmissionStatus.PENDING, availability.find(ALEX, jul).orElseThrow().status());

		// After submitting, the calendar is still editable (the form + a Withdraw button render).
		mvc.perform(get("/me/availability").param("month", "2030-07").session(login("alex@maple.example")))
				.andExpect(status().isOk())
				.andExpect(content().string(org.hamcrest.Matchers.containsString("Submit for approval")))
				.andExpect(content().string(org.hamcrest.Matchers.containsString("Withdraw")));

		// Withdraw clears the not-yet-decided submission entirely.
		availability.withdraw(ALEX, jul);
		assertTrue(availability.find(ALEX, jul).isEmpty());
	}

	@Test
	void approvedSubmissionCannotBeWithdrawn() {
		YearMonth sep = YearMonth.of(2030, 9);
		availability.submit(DANA, sep, CURRENT, Set.of(LocalDate.of(2030, 9, 7)));
		UUID id = availability.find(DANA, sep).orElseThrow().id();
		availability.approve(id, MANAGER, Role.MANAGER, storeIds(), Set.of(LocalDate.of(2030, 9, 7)));
		assertThrows(BusinessRuleException.class, () -> availability.withdraw(DANA, sep));
	}

	// ---- helpers --------------------------------------------------------------------

	private Set<UUID> storeIds() {
		return employees.activeEmployees(STORE).stream().map(EmployeeSummary::id).collect(Collectors.toSet());
	}

	private Map<LocalDate, DayStatus> statusesFor(UUID employeeId, YearMonth month) {
		return readModel.effectiveStatuses(STORE, month.atDay(1), month.atEndOfMonth()).stream()
				.filter(v -> v.employeeId().equals(employeeId))
				.collect(Collectors.toMap(DayStatusView::day, DayStatusView::status));
	}

	private MockHttpSession login(String email) throws Exception {
		MvcResult result = mvc.perform(formLogin().user(email).password("demo1234"))
				.andExpect(authenticated()).andReturn();
		return (MockHttpSession) result.getRequest().getSession(false);
	}
}

/*
 * RotaHue — Sick & Coverage flow integration test (Phase 4 "done when": a sick report emails
 * only the Yellow pool, a volunteer can be approved race-free, and the shift turns Green again).
 *
 * Against the seeded store (Testcontainers + dev profile): publish a schedule, report sick →
 * the day shows 🟪 and the shift becomes OPEN; COVERAGE_REQUEST notifications go to exactly the
 * eligible 🟨 staff (never the sick employee); the worker delivers them; a volunteer can apply
 * (duplicates blocked) and be approved → the shift turns 🟩 for them. Distinct months keep the
 * shared container clean.
 */
package com.rotahue.sickcoverage;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestBuilders.formLogin;
import static org.springframework.security.test.web.servlet.response.SecurityMockMvcResultMatchers.authenticated;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.LocalDate;
import java.time.YearMonth;
import java.util.List;
import java.util.Set;
import java.util.UUID;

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
import com.rotahue.notifications.infrastructure.OutboxWorker;
import com.rotahue.scheduling.OpenShiftInfo;
import com.rotahue.scheduling.OpenShifts;
import com.rotahue.scheduling.application.SchedulingService;
import com.rotahue.shared.error.ConflictException;
import com.rotahue.shared.readmodel.DayStatus;
import com.rotahue.shared.readmodel.DayStatusView;
import com.rotahue.shared.readmodel.EligibilityQuery;
import com.rotahue.shared.readmodel.ScheduleReadModel;
import com.rotahue.sickcoverage.application.SickCoverageService;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("dev")
@Import(TestcontainersConfiguration.class)
class SickCoverageFlowTest {

	private static final UUID STORE = UUID.fromString("11111111-1111-1111-1111-111111111111");
	private static final UUID MANAGER = UUID.fromString("22222222-2222-2222-2222-222222222222");
	private static final LocalDate ANCHOR = LocalDate.of(2026, 6, 14); // a "today" in the past relative to the test months

	@Autowired
	private SchedulingService scheduling;
	@Autowired
	private SickCoverageService coverage;
	@Autowired
	private OpenShifts openShifts;
	@Autowired
	private ScheduleReadModel readModel;
	@Autowired
	private EligibilityQuery eligibility;
	@Autowired
	private OutboxWorker worker;
	@Autowired
	private JdbcClient jdbc;
	@Autowired
	private MockMvc mvc;

	@Test
	void sickReportTargetsOnlyYellowThenApprovalTurnsGreen() {
		YearMonth month = YearMonth.of(2028, 3);
		scheduling.generateDraft(STORE, MANAGER, month);
		scheduling.publish(STORE, MANAGER, month);

		// Find a published day that has both an assignee and at least one free (Yellow) colleague.
		LocalDate sickDay = null;
		UUID sickEmployee = null;
		for (DayStatusView v : readModel.effectiveStatuses(STORE, month.atDay(1), month.atEndOfMonth())) {
			if (v.status() == DayStatus.GREEN && !eligibility.eligibleEmployees(STORE, v.day()).isEmpty()) {
				sickDay = v.day();
				sickEmployee = v.employeeId();
				break;
			}
		}
		assertNotNull(sickDay, "expected a staffed day with a free colleague");

		coverage.reportSick(sickEmployee, STORE, sickDay, sickDay, ANCHOR);

		// 🟪 + the shift is now OPEN.
		assertEquals(DayStatus.PURPLE, statusOf(sickEmployee, sickDay));
		final LocalDate day = sickDay;
		final UUID vacatedBy = sickEmployee;
		OpenShiftInfo open = openShifts.openShiftsInStore(STORE).stream()
				.filter(s -> s.day().equals(day) && vacatedBy.equals(s.originalEmployeeId()))
				.findFirst().orElseThrow();

		// Targeted (UC9): recipients are exactly the eligible Yellow pool, never the sick employee.
		Set<UUID> eligible = Set.copyOf(eligibility.eligibleEmployees(STORE, sickDay));
		Set<UUID> recipients = recipientsOf(open.shiftId(), "COVERAGE_REQUEST");
		assertFalse(recipients.isEmpty(), "the Yellow pool should have been notified");
		assertEquals(eligible, recipients);
		assertFalse(recipients.contains(sickEmployee), "the sick employee must not be notified");

		// The worker delivers them (logging sender always succeeds → SENT).
		worker.drainPending();
		assertTrue(sentCount(open.shiftId(), "COVERAGE_REQUEST") > 0);

		// A volunteer applies, is approved, and the shift turns 🟩 for them.
		UUID volunteer = eligible.iterator().next();
		coverage.volunteer(volunteer, open.shiftId());
		coverage.approveCoverage(open.shiftId(), volunteer, MANAGER, STORE);
		assertEquals(DayStatus.GREEN, statusOf(volunteer, sickDay));
	}

	@Test
	void duplicateVolunteeringIsBlocked() {
		YearMonth month = YearMonth.of(2028, 4);
		scheduling.generateDraft(STORE, MANAGER, month);
		scheduling.publish(STORE, MANAGER, month);

		LocalDate sickDay = null;
		UUID sickEmployee = null;
		for (DayStatusView v : readModel.effectiveStatuses(STORE, month.atDay(1), month.atEndOfMonth())) {
			if (v.status() == DayStatus.GREEN && !eligibility.eligibleEmployees(STORE, v.day()).isEmpty()) {
				sickDay = v.day();
				sickEmployee = v.employeeId();
				break;
			}
		}
		assertNotNull(sickDay);
		coverage.reportSick(sickEmployee, STORE, sickDay, sickDay, ANCHOR);

		final LocalDate day = sickDay;
		final UUID vacatedBy = sickEmployee;
		UUID openShiftId = openShifts.openShiftsInStore(STORE).stream()
				.filter(s -> s.day().equals(day) && vacatedBy.equals(s.originalEmployeeId()))
				.findFirst().orElseThrow().shiftId();
		UUID volunteer = eligibility.eligibleEmployees(STORE, sickDay).get(0);

		coverage.volunteer(volunteer, openShiftId);
		assertThrows(ConflictException.class, () -> coverage.volunteer(volunteer, openShiftId)); // UC10 dup
	}

	@Test
	void coverageBoardsRender() throws Exception {
		mvc.perform(get("/me/open-shifts").session(login("alex@maple.example"))).andExpect(status().isOk());
		mvc.perform(get("/approvals/coverage").session(login("jordan@maple.example"))).andExpect(status().isOk());
	}

	// ---- helpers --------------------------------------------------------------------

	private DayStatus statusOf(UUID employeeId, LocalDate day) {
		return readModel.effectiveStatuses(STORE, day, day).stream()
				.filter(v -> v.employeeId().equals(employeeId))
				.map(DayStatusView::status)
				.findFirst().orElse(DayStatus.YELLOW);
	}

	private Set<UUID> recipientsOf(UUID shiftId, String type) {
		List<UUID> ids = jdbc.sql("SELECT recipient_id FROM notification WHERE related_shift_id = :s AND type = :t")
				.param("s", shiftId).param("t", type).query(UUID.class).list();
		return Set.copyOf(ids);
	}

	private long sentCount(UUID shiftId, String type) {
		return jdbc.sql("SELECT count(*) FROM notification WHERE related_shift_id = :s AND type = :t AND status = 'SENT'")
				.param("s", shiftId).param("t", type).query(Long.class).single();
	}

	private MockHttpSession login(String email) throws Exception {
		MvcResult result = mvc.perform(formLogin().user(email).password("demo1234"))
				.andExpect(authenticated()).andReturn();
		return (MockHttpSession) result.getRequest().getSession(false);
	}
}

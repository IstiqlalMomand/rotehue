/*
 * RotaHue — audit coverage verification (HLD §1.7 Phase 5: "audit coverage on all four event
 * classes verified"; NFR "Auditability", Part 6).
 *
 * The NFR names four classes of key action that MUST be logged. This test drives one of each
 * against the seeded store and asserts an audit_log row appeared — turning "we wired audit
 * everywhere" into a fact the build re-checks:
 *   1. approval         → AVAILABILITY_APPROVED, HOLIDAY_APPROVED
 *   2. finalisation     → SCHEDULE_DRAFT_GENERATED, SCHEDULE_PUBLISHED
 *   3. sick creation    → SICK_REPORTED, OPEN_SHIFT_CREATED
 *   4. coverage decision→ COVERAGE_APPROVED
 *
 * Assertions use before/after deltas (collision-safe in the shared container) plus an exact
 * entity_id match where the action is tied to a single entity. Distinct future periods keep
 * this test's data clear of the other flow tests'.
 */
package com.rotahue.audit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestBuilders.formLogin;
import static org.springframework.security.test.web.servlet.response.SecurityMockMvcResultMatchers.authenticated;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.LocalDate;
import java.time.YearMonth;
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
import com.rotahue.holiday.application.HolidayService;
import com.rotahue.identity.EmployeeSummary;
import com.rotahue.identity.Employees;
import com.rotahue.identity.Role;
import com.rotahue.scheduling.OpenShifts;
import com.rotahue.scheduling.application.SchedulingService;
import com.rotahue.shared.readmodel.DayStatus;
import com.rotahue.shared.readmodel.DayStatusView;
import com.rotahue.shared.readmodel.EligibilityQuery;
import com.rotahue.shared.readmodel.ScheduleReadModel;
import com.rotahue.sickcoverage.application.SickCoverageService;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("dev")
@Import(TestcontainersConfiguration.class)
class AuditCoverageTest {

	private static final UUID STORE = UUID.fromString("11111111-1111-1111-1111-111111111111");
	private static final UUID MANAGER = UUID.fromString("22222222-2222-2222-2222-222222222222");
	private static final UUID ALEX = UUID.fromString("33333333-3333-3333-3333-333333333333");
	private static final UUID DANA = UUID.fromString("66666666-6666-6666-6666-666666666666");
	// Far-future periods no other flow test touches — the other tests own 2026–2028, and
	// SchedulingFlowTest in particular already approves an ALEX unavailability in 2026-12.
	private static final LocalDate IN_WINDOW = LocalDate.of(2029, 11, 15); // Nov 2029 → plan 2030
	private static final LocalDate ANCHOR = LocalDate.of(2026, 6, 14);

	@Autowired
	private AvailabilityService availability;
	@Autowired
	private HolidayService holidays;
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
	private Employees employees;
	@Autowired
	private JdbcClient jdbc;
	@Autowired
	private MockMvc mvc;

	@Test
	void allFourEventClassesAreAudited() {
		// ---- 1. Approval: availability + holiday ---------------------------------------
		YearMonth availMonth = YearMonth.of(2030, 6);
		long beforeAvail = count("AVAILABILITY_APPROVED");
		availability.submit(ALEX, availMonth, YearMonth.of(2026, 6), Set.of(LocalDate.of(2030, 6, 10)));
		UUID submissionId = availability.find(ALEX, availMonth).orElseThrow().id();
		availability.approve(submissionId, MANAGER, Role.MANAGER, storeIds(), Set.of(LocalDate.of(2030, 6, 10)));
		assertEquals(beforeAvail + 1, count("AVAILABILITY_APPROVED"));
		assertEquals(1L, countForEntity("AVAILABILITY_APPROVED", submissionId));

		long beforeHoliday = count("HOLIDAY_APPROVED");
		holidays.request(DANA, STORE, 2030, LocalDate.of(2030, 10, 6), LocalDate.of(2030, 10, 10), IN_WINDOW);
		UUID requestId = holidays.requestsFor(DANA, 2030).stream()
				.filter(r -> r.start().equals(LocalDate.of(2030, 10, 6))).findFirst().orElseThrow().id();
		holidays.approve(requestId, MANAGER, Role.MANAGER, storeIds());
		assertEquals(beforeHoliday + 1, count("HOLIDAY_APPROVED"));
		assertEquals(1L, countForEntity("HOLIDAY_APPROVED", requestId));

		// ---- 2. Finalisation: draft + publish ------------------------------------------
		YearMonth schedMonth = YearMonth.of(2029, 1);
		long beforeDraft = count("SCHEDULE_DRAFT_GENERATED");
		long beforePublish = count("SCHEDULE_PUBLISHED");
		scheduling.generateDraft(STORE, MANAGER, schedMonth);
		assertEquals(beforeDraft + 1, count("SCHEDULE_DRAFT_GENERATED"));
		scheduling.publish(STORE, MANAGER, schedMonth);
		assertEquals(beforePublish + 1, count("SCHEDULE_PUBLISHED"));

		// ---- 3 & 4. Sick creation + coverage decision ----------------------------------
		LocalDate sickDay = null;
		UUID sickEmployee = null;
		for (DayStatusView v : readModel.effectiveStatuses(STORE, schedMonth.atDay(1), schedMonth.atEndOfMonth())) {
			if (v.status() == DayStatus.GREEN && !eligibility.eligibleEmployees(STORE, v.day()).isEmpty()) {
				sickDay = v.day();
				sickEmployee = v.employeeId();
				break;
			}
		}
		assertNotNull(sickDay, "expected a staffed day with a free colleague to cover");

		long beforeSick = count("SICK_REPORTED");
		long beforeOpen = count("OPEN_SHIFT_CREATED");
		coverage.reportSick(sickEmployee, STORE, sickDay, sickDay, ANCHOR);
		assertEquals(beforeSick + 1, count("SICK_REPORTED"));
		assertTrue(count("OPEN_SHIFT_CREATED") > beforeOpen, "vacated shift should be audited as opened");

		final LocalDate day = sickDay;
		final UUID vacatedBy = sickEmployee;
		UUID shiftId = openShifts.openShiftsInStore(STORE).stream()
				.filter(s -> s.day().equals(day) && vacatedBy.equals(s.originalEmployeeId()))
				.findFirst().orElseThrow().shiftId();
		UUID volunteer = eligibility.eligibleEmployees(STORE, sickDay).get(0);

		long beforeCoverage = count("COVERAGE_APPROVED");
		coverage.volunteer(volunteer, shiftId);
		coverage.approveCoverage(shiftId, volunteer, MANAGER, STORE);
		assertEquals(beforeCoverage + 1, count("COVERAGE_APPROVED"));
		assertEquals(1L, countForEntity("COVERAGE_APPROVED", shiftId));
	}

	@Test
	void activityLogRendersForManager() throws Exception {
		MvcResult result = mvc.perform(formLogin().user("jordan@maple.example").password("demo1234"))
				.andExpect(authenticated()).andReturn();
		MockHttpSession session = (MockHttpSession) result.getRequest().getSession(false);
		mvc.perform(get("/audit").session(session))
				.andExpect(status().isOk())
				.andExpect(content().string(org.hamcrest.Matchers.containsString("Activity")));
	}

	// ---- helpers --------------------------------------------------------------------

	private Set<UUID> storeIds() {
		return employees.activeEmployees(STORE).stream().map(EmployeeSummary::id).collect(Collectors.toSet());
	}

	private long count(String action) {
		return jdbc.sql("SELECT count(*) FROM audit_log WHERE action = :a").param("a", action)
				.query(Long.class).single();
	}

	private long countForEntity(String action, UUID entityId) {
		return jdbc.sql("SELECT count(*) FROM audit_log WHERE action = :a AND entity_id = :id")
				.param("a", action).param("id", entityId).query(Long.class).single();
	}
}

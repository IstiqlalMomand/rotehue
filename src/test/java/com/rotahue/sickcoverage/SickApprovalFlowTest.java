/*
 * RotaHue — sick-leave approval workflow test (Option B: immediate effect + mandatory review).
 *
 * Against the seeded store (Testcontainers + dev profile):
 *   • a reported sick leave is PENDING and ALREADY effective (🟪 + the shift is OPEN) — coverage
 *     never waits for review;
 *   • approving keeps it effective and changes nothing on the schedule;
 *   • rejecting reverses the effect via the sick-undo revert rules — an unfilled OPEN shift is
 *     restored to the employee, a FILLED one is kept (managers notified), and 🟪 clears;
 *   • routing follows the approval-authority chain (an assistant may decide an employee's sick,
 *     never a manager's).
 * Distinct future months keep the shared container clean; ANCHOR is a "today" before them.
 */
package com.rotahue.sickcoverage;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.LocalDate;
import java.time.YearMonth;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.ActiveProfiles;

import com.rotahue.TestcontainersConfiguration;
import com.rotahue.identity.Role;
import com.rotahue.scheduling.OpenShifts;
import com.rotahue.scheduling.application.SchedulingService;
import com.rotahue.shared.error.ForbiddenException;
import com.rotahue.shared.readmodel.DayStatus;
import com.rotahue.shared.readmodel.DayStatusView;
import com.rotahue.shared.readmodel.EligibilityQuery;
import com.rotahue.shared.readmodel.ScheduleReadModel;
import com.rotahue.sickcoverage.application.SickCoverageService;
import com.rotahue.sickcoverage.domain.SickLeaveStatus;

@SpringBootTest
@ActiveProfiles("dev")
@Import(TestcontainersConfiguration.class)
class SickApprovalFlowTest {

	private static final UUID STORE = UUID.fromString("11111111-1111-1111-1111-111111111111");
	private static final UUID MANAGER = UUID.fromString("22222222-2222-2222-2222-222222222222");
	private static final UUID ALEX = UUID.fromString("33333333-3333-3333-3333-333333333333"); // employee
	private static final UUID CASEY = UUID.fromString("88888888-8888-8888-8888-888888888888"); // assistant manager
	private static final LocalDate ANCHOR = LocalDate.of(2026, 6, 14);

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
	private JdbcClient jdbc;

	@Test
	void aReportedSickLeaveIsPendingAndAlreadyEffective() {
		DayPick pick = sickableDayIn(YearMonth.of(2032, 3));
		coverage.reportSick(pick.employee(), STORE, pick.day(), pick.day(), ANCHOR);

		assertEquals(SickLeaveStatus.PENDING, leaveCovering(pick).status());
		assertEquals(DayStatus.PURPLE, statusOf(pick.employee(), pick.day()), "effect is immediate (Option B)");
		assertNotNull(openShiftFor(pick), "the shift vacates on report, not on approval");
	}

	@Test
	void approvingKeepsItEffectiveAndChangesNothing() {
		DayPick pick = sickableDayIn(YearMonth.of(2032, 4));
		coverage.reportSick(pick.employee(), STORE, pick.day(), pick.day(), ANCHOR);
		UUID leaveId = leaveCovering(pick).id();

		coverage.approveSickLeave(leaveId, MANAGER, Role.MANAGER, STORE);

		assertEquals("APPROVED", leaveStatus(leaveId));
		assertEquals(DayStatus.PURPLE, statusOf(pick.employee(), pick.day()));
		assertNotNull(openShiftFor(pick), "approval is a confirmation; the shift stays open");
	}

	@Test
	void rejectingRestoresAnUnfilledDay() {
		DayPick pick = sickableDayIn(YearMonth.of(2032, 5));
		coverage.reportSick(pick.employee(), STORE, pick.day(), pick.day(), ANCHOR);
		UUID leaveId = leaveCovering(pick).id();

		coverage.rejectSickLeave(leaveId, MANAGER, Role.MANAGER, STORE);

		assertEquals("REJECTED", leaveStatus(leaveId));
		assertEquals(DayStatus.GREEN, statusOf(pick.employee(), pick.day()), "the unfilled shift returns to them");
		assertNull(openShiftFor(pick), "the shift is no longer open");
	}

	@Test
	void rejectingAFilledDayKeepsTheVolunteerAndNotifiesManagers() {
		DayPick pick = sickableDayIn(YearMonth.of(2032, 6));
		coverage.reportSick(pick.employee(), STORE, pick.day(), pick.day(), ANCHOR);
		UUID openShiftId = openShiftFor(pick);
		UUID leaveId = leaveCovering(pick).id();

		UUID volunteer = eligibility.eligibleEmployees(STORE, pick.day()).get(0);
		coverage.volunteer(volunteer, openShiftId);
		coverage.approveCoverage(openShiftId, volunteer, MANAGER, STORE); // → FILLED

		coverage.rejectSickLeave(leaveId, MANAGER, Role.MANAGER, STORE);

		assertEquals(DayStatus.GREEN, statusOf(volunteer, pick.day()), "the volunteer keeps the shift");
		assertEquals(DayStatus.YELLOW, statusOf(pick.employee(), pick.day()), "the employee is not auto-reassigned");
		assertTrue(notified(openShiftId, "COVERAGE_REASSIGN_NEEDED", MANAGER), "managers are notified to reassign");
		assertEquals("REJECTED", leaveStatus(leaveId));
	}

	@Test
	void decisionRoutingFollowsTheApprovalAuthorityChain() {
		// A manager's own sick (far-future, no schedule needed — routing doesn't depend on shifts).
		LocalDate mgrDay = LocalDate.of(2032, 2, 2);
		coverage.reportSick(MANAGER, STORE, mgrDay, mgrDay, ANCHOR);
		UUID managerLeave = leaveOn(MANAGER, mgrDay);
		// An assistant may NOT decide a manager's request.
		assertThrows(ForbiddenException.class,
				() -> coverage.rejectSickLeave(managerLeave, CASEY, Role.ASSISTANT_MANAGER, STORE));

		// An employee's sick — an assistant MAY decide it.
		LocalDate empDay = LocalDate.of(2032, 2, 5);
		coverage.reportSick(ALEX, STORE, empDay, empDay, ANCHOR);
		UUID employeeLeave = leaveOn(ALEX, empDay);
		coverage.approveSickLeave(employeeLeave, CASEY, Role.ASSISTANT_MANAGER, STORE);
		assertEquals("APPROVED", leaveStatus(employeeLeave));
	}

	// ---- helpers --------------------------------------------------------------------

	private DayPick sickableDayIn(YearMonth month) {
		scheduling.generateDraft(STORE, MANAGER, month);
		scheduling.publish(STORE, MANAGER, month);
		for (DayStatusView v : readModel.effectiveStatuses(STORE, month.atDay(1), month.atEndOfMonth())) {
			if (v.status() == DayStatus.GREEN && !eligibility.eligibleEmployees(STORE, v.day()).isEmpty()) {
				return new DayPick(v.employeeId(), v.day());
			}
		}
		throw new IllegalStateException("expected a staffed day with a free colleague in " + month);
	}

	private com.rotahue.sickcoverage.domain.SickLeaveRow leaveCovering(DayPick pick) {
		return coverage.mySickLeave(pick.employee()).stream()
				.filter(sl -> !sl.start().isAfter(pick.day()) && !sl.end().isBefore(pick.day()))
				.findFirst().orElseThrow();
	}

	private UUID leaveOn(UUID employee, LocalDate day) {
		return coverage.mySickLeave(employee).stream()
				.filter(sl -> sl.start().equals(day)).map(sl -> sl.id()).findFirst().orElseThrow();
	}

	private UUID openShiftFor(DayPick pick) {
		return openShifts.openShiftsInStore(STORE).stream()
				.filter(s -> s.day().equals(pick.day()) && pick.employee().equals(s.originalEmployeeId()))
				.map(s -> s.shiftId()).findFirst().orElse(null);
	}

	private DayStatus statusOf(UUID employeeId, LocalDate day) {
		return readModel.effectiveStatuses(STORE, day, day).stream()
				.filter(v -> v.employeeId().equals(employeeId))
				.map(DayStatusView::status).findFirst().orElse(DayStatus.YELLOW);
	}

	private boolean notified(UUID shiftId, String type, UUID recipient) {
		return jdbc.sql("SELECT count(*) FROM notification WHERE related_shift_id = :s AND type = :t AND recipient_id = :r")
				.param("s", shiftId).param("t", type).param("r", recipient).query(Long.class).single() > 0;
	}

	private String leaveStatus(UUID leaveId) {
		return jdbc.sql("SELECT status FROM sick_leave WHERE id = :id").param("id", leaveId)
				.query(String.class).single();
	}

	private record DayPick(UUID employee, LocalDate day) {
	}
}

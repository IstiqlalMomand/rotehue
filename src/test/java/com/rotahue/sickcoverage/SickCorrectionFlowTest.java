/*
 * RotaHue — sick-leave correction flow integration test (the correction feature).
 *
 * Against the seeded store (Testcontainers + dev profile), exercises the per-day revert rule end to
 * end on a real generated/published schedule:
 *   • an OPEN, unfilled day is restored to the employee (🟩) and its pending volunteer is withdrawn
 *     and told the shift is closed;
 *   • a FILLED day is NOT auto-reversed — the volunteer keeps it (🟩), the employee is 🟨, and the
 *     store's managers are notified to reassign;
 *   • the 🟪 marker clears for removed days (read model);
 *   • a day that has already elapsed cannot be removed;
 *   • authorization is server-side: a peer cannot correct someone else's leave, a manager can.
 * Distinct future months keep the shared container clean; ANCHOR is a "today" before those months.
 */
package com.rotahue.sickcoverage;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.LocalDate;
import java.time.YearMonth;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.ActiveProfiles;

import com.rotahue.TestcontainersConfiguration;
import com.rotahue.scheduling.OpenShifts;
import com.rotahue.scheduling.application.SchedulingService;
import com.rotahue.shared.error.BusinessRuleException;
import com.rotahue.shared.error.ConflictException;
import com.rotahue.shared.error.ForbiddenException;
import com.rotahue.shared.readmodel.DayStatus;
import com.rotahue.shared.readmodel.DayStatusView;
import com.rotahue.shared.readmodel.EligibilityQuery;
import com.rotahue.shared.readmodel.ScheduleReadModel;
import com.rotahue.sickcoverage.application.SickCoverageService;

@SpringBootTest
@ActiveProfiles("dev")
@Import(TestcontainersConfiguration.class)
class SickCorrectionFlowTest {

	private static final UUID STORE = UUID.fromString("11111111-1111-1111-1111-111111111111");
	private static final UUID MANAGER = UUID.fromString("22222222-2222-2222-2222-222222222222");
	private static final UUID ALEX = UUID.fromString("33333333-3333-3333-3333-333333333333");
	private static final UUID PRIYA = UUID.fromString("44444444-4444-4444-4444-444444444444");
	private static final LocalDate ANCHOR = LocalDate.of(2026, 6, 14); // "today" well before the test months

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
	void cancellingRestoresAnUnfilledDayAndWithdrawsItsVolunteers() {
		DayPick pick = sickableDayIn(YearMonth.of(2029, 3));
		coverage.reportSick(pick.employee(), STORE, pick.day(), pick.day(), ANCHOR);
		UUID openShiftId = openShiftFor(pick);
		UUID leaveId = leaveCovering(pick);

		// A colleague volunteers but is NOT approved — the day is still OPEN.
		UUID volunteer = eligibility.eligibleEmployees(STORE, pick.day()).get(0);
		coverage.volunteer(volunteer, openShiftId);

		// The employee cancels (removes the still-future sick day).
		coverage.correctSickLeave(pick.employee(), false, STORE, leaveId, pick.day().minusDays(1), ANCHOR);

		// The shift is back with the original employee (🟩), 🟪 is gone...
		assertEquals(DayStatus.GREEN, statusOf(pick.employee(), pick.day()));
		assertTrue(openShiftFor(pick) == null, "the shift should no longer be open");
		// ...the pending volunteer is withdrawn and told it's closed.
		assertEquals("WITHDRAWN", volunteerStatus(openShiftId, volunteer));
		assertTrue(notified(openShiftId, "COVERAGE_CLOSED", volunteer), "volunteer should be told the shift closed");
		assertEquals("CANCELLED", leaveStatus(leaveId));
	}

	@Test
	void cancellingLeavesAFilledDayWithTheVolunteerAndNotifiesManagers() {
		DayPick pick = sickableDayIn(YearMonth.of(2029, 4));
		coverage.reportSick(pick.employee(), STORE, pick.day(), pick.day(), ANCHOR);
		UUID openShiftId = openShiftFor(pick);
		UUID leaveId = leaveCovering(pick);

		// A colleague is approved → the day is FILLED.
		UUID volunteer = eligibility.eligibleEmployees(STORE, pick.day()).get(0);
		coverage.volunteer(volunteer, openShiftId);
		coverage.approveCoverage(openShiftId, volunteer, MANAGER, STORE);

		coverage.correctSickLeave(pick.employee(), false, STORE, leaveId, pick.day().minusDays(1), ANCHOR);

		// The volunteer keeps the shift (🟩); the recovering employee is 🟨 (not auto-reverted)...
		assertEquals(DayStatus.GREEN, statusOf(volunteer, pick.day()));
		assertEquals(DayStatus.YELLOW, statusOf(pick.employee(), pick.day()));
		// ...and the managers are notified to reassign if they choose.
		assertTrue(notified(openShiftId, "COVERAGE_REASSIGN_NEEDED", MANAGER), "managers should be notified to reassign");
		assertEquals("CANCELLED", leaveStatus(leaveId));
	}

	@Test
	void anAlreadyElapsedDayCannotBeRemoved() {
		DayPick pick = sickableDayIn(YearMonth.of(2029, 5));
		coverage.reportSick(pick.employee(), STORE, pick.day(), pick.day(), ANCHOR);
		UUID leaveId = leaveCovering(pick);

		// With "today" set after the sick day, that day has elapsed and may not be removed (decision #1).
		LocalDate todayAfter = pick.day().plusDays(1);
		assertThrows(BusinessRuleException.class, () -> coverage.correctSickLeave(pick.employee(), false, STORE,
				leaveId, pick.day().minusDays(1), todayAfter));
	}

	@Test
	void onlyTheOwnerOrAnOperationalUserMayCorrect() {
		DayPick pick = sickableDayIn(YearMonth.of(2029, 6));
		coverage.reportSick(pick.employee(), STORE, pick.day(), pick.day(), ANCHOR);
		UUID leaveId = leaveCovering(pick);
		UUID peer = pick.employee().equals(ALEX) ? PRIYA : ALEX; // a non-operational employee, not the owner

		// A peer cannot correct someone else's leave...
		assertThrows(ForbiddenException.class,
				() -> coverage.correctSickLeave(peer, false, STORE, leaveId, pick.day().minusDays(1), ANCHOR));

		// ...but a manager can (operational, same store).
		coverage.correctSickLeave(MANAGER, true, STORE, leaveId, pick.day().minusDays(1), ANCHOR);
		assertEquals("CANCELLED", leaveStatus(leaveId));
	}

	@Test
	void aCancelledLeaveBlocksNeitherTheCalendarNorANewReport() {
		// Far-future, dedicated employee — isolated from the other tests' data. No schedule needed:
		// reporting sick simply records the period (and vacates zero shifts here).
		UUID sam = UUID.fromString("77777777-7777-7777-7777-777777777777");
		LocalDate from = LocalDate.of(2031, 1, 10);
		LocalDate to = LocalDate.of(2031, 1, 14);

		coverage.reportSick(sam, STORE, from, to, ANCHOR);
		UUID leaveId = coverage.mySickLeave(sam).stream()
				.filter(sl -> sl.start().equals(from)).map(sl -> sl.id()).findFirst().orElseThrow();

		// Full cancel: the row is kept for history (status CANCELLED), its period intact.
		coverage.correctSickLeave(sam, false, STORE, leaveId, from.minusDays(1), ANCHOR);

		// The calendar shows no 🟪 on a cancelled day...
		assertEquals(DayStatus.YELLOW, statusOf(sam, from), "a cancelled day must not show sick");
		// ...and the overlap constraint agrees — the freed days are immediately re-reportable
		// (this is the bug: before V12 the retained CANCELLED row caused an invisible block).
		assertDoesNotThrow(() -> coverage.reportSick(sam, STORE, from, to, ANCHOR),
				"a cancelled leave must not block a new overlapping report");
		// But a genuinely ACTIVE overlap is still correctly rejected.
		assertThrows(ConflictException.class, () -> coverage.reportSick(sam, STORE, from, to, ANCHOR));
	}

	// ---- helpers --------------------------------------------------------------------

	/** The first published day with an assignee AND a free colleague to cover — a correctable scenario. */
	private DayPick sickableDayIn(YearMonth month) {
		scheduling.generateDraft(STORE, MANAGER, month);
		scheduling.publish(STORE, MANAGER, month);
		for (DayStatusView v : readModel.effectiveStatuses(STORE, month.atDay(1), month.atEndOfMonth())) {
			if (v.status() == DayStatus.GREEN && !eligibility.eligibleEmployees(STORE, v.day()).isEmpty()) {
				return new DayPick(v.employeeId(), v.day());
			}
		}
		assertNotNull(null, "expected a staffed day with a free colleague in " + month);
		throw new IllegalStateException("unreachable");
	}

	private UUID openShiftFor(DayPick pick) {
		return openShifts.openShiftsInStore(STORE).stream()
				.filter(s -> s.day().equals(pick.day()) && pick.employee().equals(s.originalEmployeeId()))
				.map(s -> s.shiftId())
				.findFirst().orElse(null);
	}

	private UUID leaveCovering(DayPick pick) {
		return coverage.mySickLeave(pick.employee()).stream()
				.filter(sl -> !sl.start().isAfter(pick.day()) && !sl.end().isBefore(pick.day()))
				.map(sl -> sl.id())
				.findFirst().orElseThrow();
	}

	private DayStatus statusOf(UUID employeeId, LocalDate day) {
		return readModel.effectiveStatuses(STORE, day, day).stream()
				.filter(v -> v.employeeId().equals(employeeId))
				.map(DayStatusView::status)
				.findFirst().orElse(DayStatus.YELLOW);
	}

	private String volunteerStatus(UUID shiftId, UUID employeeId) {
		return jdbc.sql("SELECT status FROM coverage_volunteer WHERE shift_id = :s AND employee_id = :e")
				.param("s", shiftId).param("e", employeeId).query(String.class).single();
	}

	private boolean notified(UUID shiftId, String type, UUID recipient) {
		return jdbc.sql("""
				SELECT count(*) FROM notification
				WHERE related_shift_id = :s AND type = :t AND recipient_id = :r
				""")
				.param("s", shiftId).param("t", type).param("r", recipient).query(Long.class).single() > 0;
	}

	private String leaveStatus(UUID leaveId) {
		return jdbc.sql("SELECT status FROM sick_leave WHERE id = :id").param("id", leaveId)
				.query(String.class).single();
	}

	private record DayPick(UUID employee, LocalDate day) {
	}
}

/*
 * RotaHue — approval-authority chain test (rotahue-roles-final Part C).
 *
 * Proves WHO may decide WHOSE time off, against the seeded roles (Alex = employee, Casey =
 * assistant manager, Jordan = manager): the routing matrix on ApprovalAuthority, that the
 * AvailabilityService actually enforces it (an assistant can't approve a peer; a manager can),
 * and that a manager self-approving their own request is recorded as self-approved. The test's
 * 2033 submissions are cleaned in @AfterEach so the shared container stays clean.
 */
package com.rotahue.identity;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.LocalDate;
import java.time.YearMonth;
import java.util.Set;
import java.util.UUID;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.ActiveProfiles;

import com.rotahue.TestcontainersConfiguration;
import com.rotahue.availability.application.AvailabilityService;
import com.rotahue.availability.domain.SubmissionStatus;
import com.rotahue.shared.error.ForbiddenException;

@SpringBootTest
@ActiveProfiles("dev")
@Import(TestcontainersConfiguration.class)
class ApprovalAuthorityTest {

	private static final UUID JORDAN = UUID.fromString("22222222-2222-2222-2222-222222222222"); // manager
	private static final UUID ALEX = UUID.fromString("33333333-3333-3333-3333-333333333333");   // employee
	private static final UUID PRIYA = UUID.fromString("44444444-4444-4444-4444-444444444444");   // employee
	private static final UUID CASEY = UUID.fromString("88888888-8888-8888-8888-888888888888");   // assistant manager
	private static final YearMonth CURRENT = YearMonth.of(2026, 6);

	@Autowired
	private ApprovalAuthority authority;
	@Autowired
	private AvailabilityService availability;
	@Autowired
	private JdbcClient jdbc;

	@AfterEach
	void cleanup() {
		jdbc.sql("DELETE FROM unavailable_day WHERE submission_id IN "
				+ "(SELECT id FROM availability_submission WHERE period_month = DATE '2033-04-01')").update();
		jdbc.sql("DELETE FROM availability_submission WHERE period_month = DATE '2033-04-01'").update();
	}

	@Test
	void routingMatrixMatchesPartC() {
		// An employee's request: either operational role may decide.
		assertTrue(authority.canApproveTimeOff(Role.MANAGER, ALEX));
		assertTrue(authority.canApproveTimeOff(Role.ASSISTANT_MANAGER, ALEX));
		// An assistant's request: a manager only (never another assistant).
		assertTrue(authority.canApproveTimeOff(Role.MANAGER, CASEY));
		assertFalse(authority.canApproveTimeOff(Role.ASSISTANT_MANAGER, CASEY));
		// A manager's request: a manager only (self or peer); never an assistant.
		assertTrue(authority.canApproveTimeOff(Role.MANAGER, JORDAN));
		assertFalse(authority.canApproveTimeOff(Role.ASSISTANT_MANAGER, JORDAN));

		assertThrows(ForbiddenException.class, () -> authority.requireCanApproveTimeOff(Role.ASSISTANT_MANAGER, CASEY));
	}

	@Test
	void serviceEnforcesChainAndLogsManagerSelfApproval() {
		YearMonth month = YearMonth.of(2033, 4);
		Set<UUID> storeIds = Set.of(ALEX, PRIYA, CASEY, JORDAN);

		// An assistant manager's own availability request...
		availability.submit(CASEY, month, CURRENT, Set.of(LocalDate.of(2033, 4, 6)));
		UUID caseySubmission = availability.find(CASEY, month).orElseThrow().id();
		// ...cannot be decided by an assistant (a peer), but can by a manager.
		assertThrows(ForbiddenException.class, () -> availability.approve(
				caseySubmission, CASEY, Role.ASSISTANT_MANAGER, storeIds, Set.of(LocalDate.of(2033, 4, 6))));
		availability.approve(caseySubmission, JORDAN, Role.MANAGER, storeIds, Set.of(LocalDate.of(2033, 4, 6)));
		assertEquals(SubmissionStatus.APPROVED, availability.find(CASEY, month).orElseThrow().status());

		// A manager self-approving their own request is allowed and logged as self-approved.
		availability.submit(JORDAN, month, CURRENT, Set.of(LocalDate.of(2033, 4, 7)));
		UUID jordanSubmission = availability.find(JORDAN, month).orElseThrow().id();
		availability.approve(jordanSubmission, JORDAN, Role.MANAGER, storeIds, Set.of(LocalDate.of(2033, 4, 7)));
		String selfApproved = jdbc.sql(
				"SELECT details->>'selfApproved' FROM audit_log WHERE action = 'AVAILABILITY_APPROVED' AND entity_id = :id")
				.param("id", jordanSubmission).query(String.class).single();
		assertEquals("true", selfApproved);
	}
}

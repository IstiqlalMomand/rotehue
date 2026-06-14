/*
 * RotaHue — manual schedule-editing test (manual editing spec, UC6/UC7).
 *
 * Against the seeded store (Testcontainers + dev profile): a manager builds a DRAFT entirely by
 * hand (no engine run) — assign an empty cell, unassign it, clear the draft — with the hard
 * constraints enforced (blocked days, store closures, no double-booking). Publishing notifies staff,
 * and a published month can no longer be edited in place. Employees have no edit endpoint at all.
 * Distinct far-future months keep the shared container clean.
 */
package com.rotahue.scheduling;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestBuilders.formLogin;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.response.SecurityMockMvcResultMatchers.authenticated;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.LocalDate;
import java.time.YearMonth;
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
import com.rotahue.org.StoreClosures;
import com.rotahue.scheduling.application.SchedulingService;
import com.rotahue.shared.error.BusinessRuleException;
import com.rotahue.shared.readmodel.DayStatus;
import com.rotahue.shared.readmodel.DayStatusView;
import com.rotahue.shared.readmodel.ScheduleReadModel;
import com.rotahue.sickcoverage.application.SickCoverageService;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("dev")
@Import(TestcontainersConfiguration.class)
class ManualScheduleEditTest {

	private static final UUID STORE = UUID.fromString("11111111-1111-1111-1111-111111111111");
	private static final UUID MANAGER = UUID.fromString("22222222-2222-2222-2222-222222222222");
	private static final UUID ALEX = UUID.fromString("33333333-3333-3333-3333-333333333333");
	private static final UUID MARCUS = UUID.fromString("55555555-5555-5555-5555-555555555555");
	private static final LocalDate ANCHOR = LocalDate.of(2026, 6, 14);

	@Autowired
	private SchedulingService scheduling;
	@Autowired
	private SickCoverageService coverage;
	@Autowired
	private StoreClosures storeClosures;
	@Autowired
	private ScheduleReadModel readModel;
	@Autowired
	private JdbcClient jdbc;
	@Autowired
	private MockMvc mvc;

	@Test
	void managerBuildsADraftByHandWithNoEngineRun() {
		LocalDate day = LocalDate.of(2033, 3, 2);
		scheduling.assignShift(STORE, MANAGER, ALEX, day);

		// A DRAFT schedule was opened by the first hand-placed shift, and the cell is now 🟩.
		assertTrue(scheduling.scheduleStatus(STORE, YearMonth.of(2033, 3)).isPresent());
		assertEquals(DayStatus.GREEN, statusOf(ALEX, day));
	}

	@Test
	void unassignReturnsTheCellToNotScheduled() {
		LocalDate day = LocalDate.of(2033, 4, 5);
		scheduling.assignShift(STORE, MANAGER, ALEX, day);
		UUID shiftId = shiftIdOf(ALEX, day);

		scheduling.unassignShift(shiftId, MANAGER, STORE);

		assertEquals(DayStatus.YELLOW, statusOf(ALEX, day));
	}

	@Test
	void cannotAssignABlockedDay() {
		LocalDate day = LocalDate.of(2033, 5, 6);
		coverage.reportSick(ALEX, STORE, day, day, ANCHOR); // 🟪 effective

		assertThrows(BusinessRuleException.class, () -> scheduling.assignShift(STORE, MANAGER, ALEX, day));
	}

	@Test
	void cannotAssignOnAStoreClosedDay() {
		LocalDate day = LocalDate.of(2033, 6, 7);
		storeClosures.addOverride(STORE, day, "One-off closure");

		assertThrows(BusinessRuleException.class, () -> scheduling.assignShift(STORE, MANAGER, MARCUS, day));
	}

	@Test
	void cannotDoubleBookTheSameDay() {
		LocalDate day = LocalDate.of(2033, 7, 4);
		scheduling.assignShift(STORE, MANAGER, ALEX, day);

		assertThrows(BusinessRuleException.class, () -> scheduling.assignShift(STORE, MANAGER, ALEX, day));
	}

	@Test
	void clearEmptiesTheDraft() {
		YearMonth month = YearMonth.of(2033, 8);
		LocalDate day = month.atDay(4);
		scheduling.assignShift(STORE, MANAGER, ALEX, day);
		assertEquals(DayStatus.GREEN, statusOf(ALEX, day));

		scheduling.clearDraft(STORE, MANAGER, month);

		assertEquals(DayStatus.YELLOW, statusOf(ALEX, day));
	}

	@Test
	void publishNotifiesActiveStaff() {
		YearMonth month = YearMonth.of(2033, 9);
		scheduling.assignShift(STORE, MANAGER, ALEX, month.atDay(5));
		scheduling.publish(STORE, MANAGER, month);

		assertTrue(jdbc.sql("SELECT count(*) FROM notification WHERE type = 'SCHEDULE_PUBLISHED' AND recipient_id = :r")
				.param("r", ALEX).query(Long.class).single() > 0, "the published rota should notify staff");
	}

	@Test
	void aPublishedMonthStaysEditable() {
		// Publishing is not a lock (post-publish edits spec): adding to a published month succeeds.
		YearMonth month = YearMonth.of(2033, 10);
		scheduling.assignShift(STORE, MANAGER, ALEX, month.atDay(3));
		scheduling.publish(STORE, MANAGER, month);

		scheduling.assignShift(STORE, MANAGER, MARCUS, month.atDay(4));
		assertEquals(DayStatus.GREEN, statusOf(MARCUS, month.atDay(4)));
	}

	@Test
	void managerAssignsFromTheGridAndGetsThatCellBack() throws Exception {
		LocalDate day = LocalDate.of(2033, 12, 2);
		mvc.perform(post("/team/schedule/assign").session(login("jordan@maple.example")).with(csrf())
				.param("employeeId", MARCUS.toString()).param("day", day.toString()))
				.andExpect(status().isOk())
				// HTMX gets back exactly the one repainted cell, now assigned (🟩).
				.andExpect(content().string(containsString("cell-" + MARCUS + "-" + day)))
				.andExpect(content().string(containsString("status-green")));
		assertEquals(DayStatus.GREEN, statusOf(MARCUS, day));
	}

	@Test
	void theWeeklyGridIsAnEditorThatAssignsAndRepaintsTheCell() throws Exception {
		// The /team/week grid renders the editable cells (＋ Assign), and the assign endpoint it
		// posts to returns the repainted cell — the exact click-to-edit path from the weekly grid.
		LocalDate day = LocalDate.of(2033, 11, 6);
		mvc.perform(get("/team/week").param("date", day.toString()).session(login("jordan@maple.example")))
				.andExpect(status().isOk())
				.andExpect(content().string(containsString("Assign"))); // the grid offers the assign control

		mvc.perform(post("/team/schedule/assign").session(login("jordan@maple.example")).with(csrf())
				.param("employeeId", MARCUS.toString()).param("day", day.toString()))
				.andExpect(status().isOk())
				.andExpect(content().string(containsString("cell-" + MARCUS + "-" + day)))
				.andExpect(content().string(containsString("status-green")));
		assertEquals(DayStatus.GREEN, statusOf(MARCUS, day));
	}

	@Test
	void employeesHaveNoAssignEndpoint() throws Exception {
		mvc.perform(post("/team/schedule/assign").session(login("alex@maple.example")).with(csrf())
				.param("employeeId", ALEX.toString()).param("day", "2033-11-02"))
				.andExpect(status().isForbidden());
	}

	// ---- helpers --------------------------------------------------------------------

	private DayStatus statusOf(UUID employeeId, LocalDate day) {
		return readModel.effectiveStatuses(STORE, day, day).stream()
				.filter(v -> v.employeeId().equals(employeeId))
				.map(DayStatusView::status).findFirst().orElse(DayStatus.YELLOW);
	}

	private UUID shiftIdOf(UUID employeeId, LocalDate day) {
		return readModel.effectiveStatuses(STORE, day, day).stream()
				.filter(v -> v.employeeId().equals(employeeId) && v.status() == DayStatus.GREEN)
				.map(DayStatusView::shiftId).findFirst().orElseThrow();
	}

	private MockHttpSession login(String email) throws Exception {
		MvcResult result = mvc.perform(formLogin().user(email).password("demo1234"))
				.andExpect(authenticated()).andReturn();
		return (MockHttpSession) result.getRequest().getSession(false);
	}
}

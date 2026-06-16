/*
 * RotaHue — post-publish editing + scoped publishing test (Parts 1 & 2).
 *
 * Against the seeded store (Testcontainers + dev profile):
 *   • Scoped publish — publishing one week releases only that week to staff (visible in their
 *     read model) while later weeks stay DRAFT (hidden); the manager sees both as 🟩.
 *   • Publishing notifies the affected staff.
 *   • A published shift stays editable: re-timing or removing it is LIVE — the affected employee
 *     is notified and the change is audited (before/after). Editing a DRAFT shift stays silent.
 *   • A published month refuses bulk regenerate, but new hand assignments are accepted as hidden
 *     drafts. Employees still cannot publish.
 * Distinct far-future months keep the shared container clean.
 */
package com.rotahue.scheduling;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestBuilders.formLogin;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.security.test.web.servlet.response.SecurityMockMvcResultMatchers.authenticated;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.LocalDate;
import java.time.LocalTime;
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
import com.rotahue.scheduling.application.SchedulingService;
import com.rotahue.shared.error.BusinessRuleException;
import com.rotahue.shared.readmodel.DayStatus;
import com.rotahue.shared.readmodel.DayStatusView;
import com.rotahue.shared.readmodel.ScheduleReadModel;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("dev")
@Import(TestcontainersConfiguration.class)
class PostPublishEditTest {

	private static final UUID STORE = UUID.fromString("11111111-1111-1111-1111-111111111111");
	private static final UUID MANAGER = UUID.fromString("22222222-2222-2222-2222-222222222222");
	private static final UUID ALEX = UUID.fromString("33333333-3333-3333-3333-333333333333");
	private static final UUID MARCUS = UUID.fromString("55555555-5555-5555-5555-555555555555");

	@Autowired
	private SchedulingService scheduling;
	@Autowired
	private ScheduleReadModel readModel;
	@Autowired
	private JdbcClient jdbc;
	@Autowired
	private MockMvc mvc;

	@Test
	void publishingOneWeekReleasesOnlyThatWeek() {
		LocalDate inWeek1 = LocalDate.of(2034, 3, 6);
		LocalDate inWeek3 = LocalDate.of(2034, 3, 20);
		scheduling.assignShift(STORE, MANAGER, ALEX, inWeek1);
		scheduling.assignShift(STORE, MANAGER, ALEX, inWeek3);

		// Publish only the first week's range.
		scheduling.publishRange(STORE, MANAGER, LocalDate.of(2034, 3, 1), LocalDate.of(2034, 3, 7));

		assertTrue(visibleToStaff(ALEX, inWeek1), "the published week is live to staff");
		assertFalse(visibleToStaff(ALEX, inWeek3), "later weeks stay hidden until published");
		// The manager still sees both (draft + published) on their grid.
		assertEquals(DayStatus.GREEN, managerSees(ALEX, inWeek1));
		assertEquals(DayStatus.GREEN, managerSees(ALEX, inWeek3));
	}

	@Test
	void publishingNotifiesAffectedStaff() {
		LocalDate day = LocalDate.of(2034, 4, 5);
		scheduling.assignShift(STORE, MANAGER, ALEX, day);
		scheduling.publishRange(STORE, MANAGER, LocalDate.of(2034, 4, 1), LocalDate.of(2034, 4, 30));

		assertTrue(notifications(ALEX, "SCHEDULE_PUBLISHED") > 0);
	}

	@Test
	void editingAPublishedShiftIsLiveNotifiesAndAuditsBeforeAfter() {
		LocalDate day = LocalDate.of(2034, 5, 7);
		scheduling.assignShift(STORE, MANAGER, ALEX, day);
		scheduling.publishRange(STORE, MANAGER, LocalDate.of(2034, 5, 1), LocalDate.of(2034, 5, 31));
		UUID shiftId = shiftIdOf(ALEX, day);
		long before = notifications(ALEX, "SHIFT_CHANGED");

		scheduling.finalizeShiftTimes(shiftId, MANAGER, STORE, LocalTime.of(10, 0), LocalTime.of(15, 0));

		assertTrue(notifications(ALEX, "SHIFT_CHANGED") > before, "a live re-time notifies the employee");
		assertTrue(audited("SHIFT_TIME_CHANGED", shiftId), "a published change is audited with before/after");
	}

	@Test
	void editingADraftShiftIsSilent() {
		LocalDate day = LocalDate.of(2034, 6, 4);
		scheduling.assignShift(STORE, MANAGER, ALEX, day); // draft, never published
		UUID shiftId = shiftIdOf(ALEX, day);
		long before = notifications(ALEX, "SHIFT_CHANGED");

		scheduling.finalizeShiftTimes(shiftId, MANAGER, STORE, LocalTime.of(10, 0), LocalTime.of(15, 0));

		assertEquals(before, notifications(ALEX, "SHIFT_CHANGED"), "a draft edit must not notify anyone");
	}

	@Test
	void removingAPublishedShiftNotifiesTheEmployee() {
		LocalDate day = LocalDate.of(2034, 7, 5);
		scheduling.assignShift(STORE, MANAGER, ALEX, day);
		scheduling.publishRange(STORE, MANAGER, LocalDate.of(2034, 7, 1), LocalDate.of(2034, 7, 31));
		UUID shiftId = shiftIdOf(ALEX, day);

		scheduling.unassignShift(shiftId, MANAGER, STORE);

		assertTrue(notifications(ALEX, "SHIFT_REMOVED") > 0, "removal from a live rota notifies the employee");
		assertEquals(DayStatus.YELLOW, managerSees(ALEX, day));
	}

	@Test
	void aPublishedMonthRefusesRegenerateButAcceptsHandAdditions() {
		YearMonth month = YearMonth.of(2034, 8);
		scheduling.assignShift(STORE, MANAGER, ALEX, month.atDay(5));
		scheduling.publishRange(STORE, MANAGER, month.atDay(1), month.atEndOfMonth());

		assertThrows(BusinessRuleException.class, () -> scheduling.generateDraft(STORE, MANAGER, month));

		// A hand-placed addition is accepted as a hidden draft (live only once its range is published).
		LocalDate newDay = month.atDay(12);
		scheduling.assignShift(STORE, MANAGER, MARCUS, newDay);
		assertEquals(DayStatus.GREEN, managerSees(MARCUS, newDay));
		assertFalse(visibleToStaff(MARCUS, newDay));
	}

	@Test
	void employeesCannotPublish() throws Exception {
		mvc.perform(post("/team/schedule/2034-10/publish").session(login("alex@maple.example")).with(csrf())
				.param("scope", "month"))
				.andExpect(status().isForbidden());
	}

	@Test
	void sendToGridStagesTheDraftWithoutReleasingOrNotifying() {
		// The commit gate (Build & Publish Flow): "Send to Weekly Grid" is a manager-internal hand-off,
		// distinct from "Publish to Employees" — it marks the draft on-grid but releases/notifies nobody.
		YearMonth month = YearMonth.of(2034, 11);
		LocalDate day = month.atDay(6);
		scheduling.assignShift(STORE, MANAGER, ALEX, day); // a hand-built draft in the build workspace
		assertFalse(scheduling.buildView(STORE, month).sentToGrid(), "a fresh draft is not yet on the grid");
		long before = notifications(ALEX, "SCHEDULE_PUBLISHED");

		scheduling.sendToGrid(STORE, MANAGER, month);

		var view = scheduling.buildView(STORE, month);
		assertTrue(view.sentToGrid(), "Send to Weekly Grid marks the draft as committed to the grid");
		assertTrue(view.staged(), "on the grid but not released = the manager-internal staged phase");
		assertFalse(view.published(), "send-to-grid is not a release to employees");
		assertFalse(visibleToStaff(ALEX, day), "the schedule stays hidden from staff after send-to-grid");
		assertEquals(before, notifications(ALEX, "SCHEDULE_PUBLISHED"), "send-to-grid must notify no one");
		assertTrue(jdbc.sql("SELECT count(*) FROM audit_log WHERE action = 'SCHEDULE_SENT_TO_GRID'")
				.query(Long.class).single() > 0, "the grid hand-off is audited");
	}

	@Test
	void publishingImpliesOnGridEvenWithoutAnExplicitSend() {
		// Releasing from the grid (e.g. a hand-built week never "sent") still means it reached the grid.
		YearMonth month = YearMonth.of(2034, 12);
		scheduling.assignShift(STORE, MANAGER, ALEX, month.atDay(7));
		scheduling.publishRange(STORE, MANAGER, month.atDay(1), month.atEndOfMonth());

		assertTrue(scheduling.buildView(STORE, month).sentToGrid(), "a published schedule is past the grid hand-off");
	}

	@Test
	void buildPageRendersTheStagedStateAfterSendToGrid() throws Exception {
		// Guards the staged-branch Thymeleaf (the badge + "Open weekly grid" link) against render errors.
		YearMonth month = YearMonth.of(2035, 1);
		scheduling.assignShift(STORE, MANAGER, ALEX, month.atDay(8));
		scheduling.sendToGrid(STORE, MANAGER, month);

		mvc.perform(get("/team/schedule/2035-01").session(login("jordan@maple.example")))
				.andExpect(status().isOk())
				.andExpect(content().string(containsString("On the grid")))      // staged badge
				.andExpect(content().string(containsString("Open weekly grid"))); // primary action switches
	}

	// ---- helpers --------------------------------------------------------------------

	private boolean visibleToStaff(UUID employeeId, LocalDate day) {
		return readModel.publishedStatusesForEmployee(employeeId, day, day).stream()
				.anyMatch(v -> v.status() == DayStatus.GREEN);
	}

	private DayStatus managerSees(UUID employeeId, LocalDate day) {
		return readModel.effectiveStatuses(STORE, day, day).stream()
				.filter(v -> v.employeeId().equals(employeeId))
				.map(DayStatusView::status).findFirst().orElse(DayStatus.YELLOW);
	}

	private UUID shiftIdOf(UUID employeeId, LocalDate day) {
		return readModel.effectiveStatuses(STORE, day, day).stream()
				.filter(v -> v.employeeId().equals(employeeId) && v.status() == DayStatus.GREEN)
				.map(DayStatusView::shiftId).findFirst().orElseThrow();
	}

	private long notifications(UUID recipient, String type) {
		return jdbc.sql("SELECT count(*) FROM notification WHERE recipient_id = :r AND type = :t")
				.param("r", recipient).param("t", type).query(Long.class).single();
	}

	private boolean audited(String action, UUID entityId) {
		return jdbc.sql("SELECT count(*) FROM audit_log WHERE action = :a AND entity_id = :e")
				.param("a", action).param("e", entityId).query(Long.class).single() > 0;
	}

	private MockHttpSession login(String email) throws Exception {
		MvcResult result = mvc.perform(formLogin().user(email).password("demo1234"))
				.andExpect(authenticated()).andReturn();
		return (MockHttpSession) result.getRequest().getSession(false);
	}
}

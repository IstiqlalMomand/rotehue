/*
 * RotaHue — Scheduling flow integration test (Phase 3 "done when": generate a
 * constraint-respecting draft, finalise times, publish — and Green appears).
 *
 * Against the seeded store (Testcontainers + dev profile): generate produces DRAFT shifts
 * that show as 🟩 Green on the read model; the engine never assigns an approved-blocked day;
 * finalising a shift's times surfaces them on the grid; publish flips the month to PUBLISHED.
 * Each test uses a distinct, otherwise-untouched month so the shared container stays clean.
 */
package com.rotahue.scheduling;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestBuilders.formLogin;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.response.SecurityMockMvcResultMatchers.authenticated;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.LocalDate;
import java.time.LocalTime;
import java.time.YearMonth;
import java.util.List;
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
import com.rotahue.availability.application.AvailabilityService;
import com.rotahue.identity.EmployeeSummary;
import com.rotahue.identity.Employees;
import com.rotahue.identity.Role;
import com.rotahue.scheduling.application.BuildScheduleView;
import com.rotahue.scheduling.application.SchedulingService;
import com.rotahue.shared.readmodel.DayStatus;
import com.rotahue.shared.readmodel.DayStatusView;
import com.rotahue.shared.readmodel.ScheduleReadModel;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("dev")
@Import(TestcontainersConfiguration.class)
class SchedulingFlowTest {

	private static final UUID STORE = UUID.fromString("11111111-1111-1111-1111-111111111111");
	private static final UUID MANAGER = UUID.fromString("22222222-2222-2222-2222-222222222222");
	private static final UUID ALEX = UUID.fromString("33333333-3333-3333-3333-333333333333");
	private static final YearMonth CURRENT = YearMonth.of(2026, 6);

	@Autowired
	private SchedulingService scheduling;
	@Autowired
	private ScheduleReadModel readModel;
	@Autowired
	private AvailabilityService availability;
	@Autowired
	private Employees employees;
	@Autowired
	private MockMvc mvc;

	@Test
	void generateProducesDraftGreenCells() {
		YearMonth month = YearMonth.of(2026, 7);
		scheduling.generateDraft(STORE, MANAGER, month);

		BuildScheduleView view = scheduling.buildView(STORE, month);
		assertTrue(view.generated());
		assertFalse(view.shifts().isEmpty());

		long green = readModel.effectiveStatuses(STORE, month.atDay(1), month.atEndOfMonth()).stream()
				.filter(v -> v.status() == DayStatus.GREEN).count();
		assertTrue(green > 0, "draft shifts should surface as Green");
	}

	@Test
	void engineNeverAssignsAnApprovedBlockedDay() {
		YearMonth month = YearMonth.of(2026, 12);
		LocalDate blocked = LocalDate.of(2026, 12, 15);
		// Approve Alex unavailable that day (window for December is open in June).
		availability.submit(ALEX, month, CURRENT, Set.of(blocked));
		UUID submissionId = availability.find(ALEX, month).orElseThrow().id();
		availability.approve(submissionId, MANAGER, Role.MANAGER, storeIds(), Set.of(blocked));

		scheduling.generateDraft(STORE, MANAGER, month);

		boolean alexAssignedThatDay = scheduling.buildView(STORE, month).shifts().stream()
				.anyMatch(s -> s.employeeName().equals("Alex Rivera") && s.day().equals(blocked));
		assertFalse(alexAssignedThatDay, "engine must not assign an approved-blocked day");
	}

	@Test
	void finalizeTimesThenPublish() {
		YearMonth month = YearMonth.of(2028, 1);
		scheduling.generateDraft(STORE, MANAGER, month);

		BuildScheduleView.ShiftRow shift = scheduling.buildView(STORE, month).shifts().get(0);
		scheduling.finalizeShiftTimes(shift.shiftId(), MANAGER, STORE, LocalTime.of(10, 0), LocalTime.of(15, 0));

		List<DayStatusView> onDay = readModel.effectiveStatuses(STORE, shift.day(), shift.day());
		assertTrue(onDay.stream().anyMatch(v -> v.status() == DayStatus.GREEN && LocalTime.of(10, 0).equals(v.startTime())),
				"finalised time should appear on the Green cell");

		scheduling.publish(STORE, MANAGER, month);
		assertTrue(scheduling.buildView(STORE, month).published());
	}

	@Test
	void buildScreenAndGenerateOverHttp() throws Exception {
		MockHttpSession manager = login("jordan@maple.example");
		mvc.perform(get("/team/schedule/2028-02").session(manager)).andExpect(status().isOk());

		mvc.perform(post("/team/schedule/2028-02/generate").session(manager).with(csrf()))
				.andExpect(status().is3xxRedirection());

		mvc.perform(get("/team/schedule/2028-02").session(manager))
				.andExpect(status().isOk())
				.andExpect(content().string(org.hamcrest.Matchers.containsString("Draft")));
	}

	private Set<UUID> storeIds() {
		return employees.activeEmployees(STORE).stream().map(EmployeeSummary::id).collect(Collectors.toSet());
	}

	private MockHttpSession login(String email) throws Exception {
		MvcResult result = mvc.perform(formLogin().user(email).password("demo1234"))
				.andExpect(authenticated()).andReturn();
		return (MockHttpSession) result.getRequest().getSession(false);
	}
}

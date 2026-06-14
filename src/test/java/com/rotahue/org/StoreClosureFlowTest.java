/*
 * RotaHue — store-closure flow integration test (Feature 2).
 *
 * Proves the four acceptance criteria against the seeded store (Testcontainers + dev profile):
 *   • closedDays resolves both a recurring weekday closure and a one-off date closure (a union);
 *   • the auto-scheduler never assigns a closed day, even when staffing demand says otherwise;
 *   • the DB assignment guard rejects a manual assignment on a closed day (defence-in-depth);
 *   • the weekly grid and the employee calendar mark a closed day distinctly ("Store closed").
 *
 * Closures are store-wide, so each test cleans them up (and its 2031 scratch data) in @AfterEach
 * to keep the shared container collision-free; everything uses far-future 2031 dates no other
 * test touches.
 */
package com.rotahue.org;

import static org.hamcrest.Matchers.containsString;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestBuilders.formLogin;
import static org.springframework.security.test.web.servlet.response.SecurityMockMvcResultMatchers.authenticated;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.Set;
import java.util.UUID;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import com.rotahue.TestcontainersConfiguration;
import com.rotahue.scheduling.application.SchedulingService;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("dev")
@Import(TestcontainersConfiguration.class)
class StoreClosureFlowTest {

	private static final UUID STORE = UUID.fromString("11111111-1111-1111-1111-111111111111");
	private static final UUID MANAGER = UUID.fromString("22222222-2222-2222-2222-222222222222");
	private static final UUID ALEX = UUID.fromString("33333333-3333-3333-3333-333333333333");

	@Autowired
	private StoreClosures closures;
	@Autowired
	private StaffingTargets staffing;
	@Autowired
	private SchedulingService scheduling;
	@Autowired
	private JdbcClient jdbc;
	@Autowired
	private MockMvc mvc;

	/** Closures are store-wide; undo this test's closures + 2031 scratch data so others stay clean. */
	@AfterEach
	void cleanup() {
		jdbc.sql("DELETE FROM store_closure WHERE store_id = :s").param("s", STORE).update();
		jdbc.sql("DELETE FROM staffing_target WHERE store_id = :s AND scope = 'DATE_OVERRIDE' AND specific_date >= DATE '2031-01-01'")
				.param("s", STORE).update();
		jdbc.sql("DELETE FROM schedule WHERE store_id = :s AND period_month >= DATE '2031-01-01'")
				.param("s", STORE).update();
	}

	@Test
	void closedDaysUnionsRecurringWeekdaysAndSpecificDates() {
		closures.setClosedWeekdays(STORE, Set.of(6)); // every Sunday (0=Mon..6=Sun)
		closures.addOverride(STORE, LocalDate.of(2031, 3, 11), "Feiertag");

		LocalDate from = LocalDate.of(2031, 3, 1);
		LocalDate to = LocalDate.of(2031, 3, 31);
		Set<LocalDate> closed = closures.closedDays(STORE, from, to);

		// Every Sunday is closed...
		from.datesUntil(to.plusDays(1))
				.filter(d -> d.getDayOfWeek() == DayOfWeek.SUNDAY)
				.forEach(sun -> assertTrue(closed.contains(sun), "Sunday " + sun + " should be closed"));
		// ...as is the one-off date...
		assertTrue(closed.contains(LocalDate.of(2031, 3, 11)));
		// ...and nothing else (union, no extras).
		long sundays = from.datesUntil(to.plusDays(1)).filter(d -> d.getDayOfWeek() == DayOfWeek.SUNDAY).count();
		boolean elevenIsSunday = LocalDate.of(2031, 3, 11).getDayOfWeek() == DayOfWeek.SUNDAY;
		assertEquals(sundays + (elevenIsSunday ? 0 : 1), closed.size());
	}

	@Test
	void schedulerNeverAssignsAClosedDay() {
		YearMonth month = YearMonth.of(2031, 3);
		LocalDate closedDate = LocalDate.of(2031, 3, 12);
		staffing.addOverride(STORE, closedDate, 3);   // demand 3 — it WOULD be staffed...
		closures.addOverride(STORE, closedDate, null); // ...but the store is closed that day.

		scheduling.generateDraft(STORE, MANAGER, month);

		assertEquals(0L, shiftCountOn(closedDate), "the scheduler must not staff a closed day");
		assertTrue(shiftCountInMonth(month) > 0, "other (open) days should still be staffed");
	}

	@Test
	void assignmentGuardRejectsManualAssignmentOnAClosedDay() {
		YearMonth month = YearMonth.of(2031, 4);
		LocalDate closedDate = LocalDate.of(2031, 4, 15);
		closures.addOverride(STORE, closedDate, "Feiertag");
		scheduling.generateDraft(STORE, MANAGER, month); // creates the schedule row

		UUID scheduleId = jdbc.sql("SELECT id FROM schedule WHERE store_id = :s AND period_month = :m")
				.param("s", STORE).param("m", month.atDay(1)).query(UUID.class).single();

		// A rogue/manual assignment straight to the table must still be rejected by the trigger.
		assertThrows(DataAccessException.class, () -> jdbc.sql("""
				INSERT INTO shift (id, schedule_id, employee_id, day, status, version)
				VALUES (:id, :sched, :emp, :day, 'DRAFT', 0)
				""")
				.param("id", UUID.randomUUID())
				.param("sched", scheduleId)
				.param("emp", ALEX)
				.param("day", closedDate)
				.update());
	}

	@Test
	void gridAndCalendarMarkAClosedDay() throws Exception {
		LocalDate closedDate = LocalDate.of(2031, 5, 14);
		closures.addOverride(STORE, closedDate, "Feiertag");

		// Manager weekly grid: the closed day's cells say so.
		mvc.perform(get("/team/week").param("date", closedDate.toString()).session(login("jordan@maple.example")))
				.andExpect(status().isOk())
				.andExpect(content().string(containsString("Store closed")));

		// Employee monthly calendar: same marking, read-only.
		mvc.perform(get("/me/schedule").param("month", "2031-05").session(login("alex@maple.example")))
				.andExpect(status().isOk())
				.andExpect(content().string(containsString("Store closed")));
	}

	@Test
	void settingsScreenExposesClosuresToManager() throws Exception {
		mvc.perform(get("/settings/staffing").session(login("jordan@maple.example")))
				.andExpect(status().isOk())
				.andExpect(content().string(containsString("Store closures")));
	}

	// ---- helpers --------------------------------------------------------------------

	private long shiftCountOn(LocalDate day) {
		return jdbc.sql("SELECT count(*) FROM shift sh JOIN schedule s ON s.id = sh.schedule_id "
				+ "WHERE s.store_id = :st AND sh.day = :d")
				.param("st", STORE).param("d", day).query(Long.class).single();
	}

	private long shiftCountInMonth(YearMonth month) {
		return jdbc.sql("SELECT count(*) FROM shift sh JOIN schedule s ON s.id = sh.schedule_id "
				+ "WHERE s.store_id = :st AND s.period_month = :m")
				.param("st", STORE).param("m", month.atDay(1)).query(Long.class).single();
	}

	private MockHttpSession login(String email) throws Exception {
		MvcResult result = mvc.perform(formLogin().user(email).password("demo1234"))
				.andExpect(authenticated()).andReturn();
		return (MockHttpSession) result.getRequest().getSession(false);
	}
}

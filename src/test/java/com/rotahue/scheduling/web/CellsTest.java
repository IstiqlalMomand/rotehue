/*
 * RotaHue — Cells rendering test (Feature 1: exact shift times in the grid + calendar).
 *
 * Verifies the one place that turns a read-model status into a render-ready CellView: a 🟩 Green
 * cell shows its finalised times as HH:mm–HH:mm with a matching aria-label, a DRAFT shift with no
 * finalised times says "Time not set" (never blank, never a fake time), and a null view is the
 * neutral 🟨 cell. Pure unit test — no Spring context, no database.
 */
package com.rotahue.scheduling.web;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.LocalDate;
import java.time.LocalTime;
import java.util.UUID;

import org.junit.jupiter.api.Test;

import com.rotahue.shared.readmodel.CellView;
import com.rotahue.shared.readmodel.DayStatus;
import com.rotahue.shared.readmodel.DayStatusView;

class CellsTest {

	private static final UUID EMP = UUID.randomUUID();
	private static final UUID SHIFT = UUID.randomUUID();
	private static final LocalDate DAY = LocalDate.of(2026, 6, 14);

	@Test
	void greenCellShowsFinalisedTimesAsHhmm() {
		DayStatusView v = new DayStatusView(EMP, DAY, DayStatus.GREEN, SHIFT,
				LocalTime.of(10, 0), LocalTime.of(18, 0));
		CellView cell = Cells.of(v);
		assertEquals(DayStatus.GREEN, cell.status());
		assertEquals("10:00–18:00", cell.label());            // HH:mm–HH:mm, not compact
		assertEquals("Assigned 10:00–18:00", cell.ariaLabel()); // colour-redundant for screen readers
	}

	@Test
	void greenCellPadsHoursAndKeepsMinutes() {
		DayStatusView v = new DayStatusView(EMP, DAY, DayStatus.GREEN, SHIFT,
				LocalTime.of(8, 30), LocalTime.of(16, 15));
		assertEquals("08:30–16:15", Cells.of(v).label());
	}

	@Test
	void draftGreenWithoutFinalisedTimesSaysTimeNotSet() {
		DayStatusView v = new DayStatusView(EMP, DAY, DayStatus.GREEN, SHIFT, null, null);
		CellView cell = Cells.of(v);
		assertEquals(DayStatus.GREEN, cell.status());
		assertEquals("Time not set", cell.label());
		assertEquals("Assigned, time not set", cell.ariaLabel());
	}

	@Test
	void nullViewIsNeutralYellow() {
		assertEquals(DayStatus.YELLOW, Cells.of(null).status());
	}

	@Test
	void storeClosedOverridesAnyStatus() {
		DayStatusView assigned = new DayStatusView(EMP, DAY, DayStatus.GREEN, SHIFT,
				LocalTime.of(10, 0), LocalTime.of(18, 0));
		CellView cell = Cells.of(assigned, true); // closed dominates even an assigned shift
		assertTrue(cell.storeClosed());
		assertEquals("Closed", cell.label());
		assertEquals("Store closed", cell.ariaLabel());
	}
}

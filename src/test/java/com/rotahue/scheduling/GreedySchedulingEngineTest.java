/*
 * RotaHue — unit test for the greedy scheduling engine (HLD §3.5.2).
 *
 * Pure logic, no Spring or database — exactly the isolation the port buys us. Verifies the
 * hard guarantees the engine makes "by construction": never assign a blocked day, never
 * double-book a day, flag (not hide) understaffed days, and spread work fairly.
 */
package com.rotahue.scheduling;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.LocalDate;
import java.time.YearMonth;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

import org.junit.jupiter.api.Test;

import com.rotahue.scheduling.domain.SchedulingEnginePort;
import com.rotahue.scheduling.domain.SchedulingInput;
import com.rotahue.scheduling.domain.SchedulingInput.EmployeeInput;
import com.rotahue.scheduling.domain.SchedulingResult;
import com.rotahue.scheduling.domain.SchedulingResult.Assignment;
import com.rotahue.scheduling.infrastructure.GreedySchedulingEngine;

class GreedySchedulingEngineTest {

	private final SchedulingEnginePort engine = new GreedySchedulingEngine();
	private static final UUID A = UUID.fromString("00000000-0000-0000-0000-00000000000a");
	private static final UUID B = UUID.fromString("00000000-0000-0000-0000-00000000000b");
	private static final LocalDate MON = LocalDate.of(2026, 7, 6);
	private static final LocalDate TUE = LocalDate.of(2026, 7, 7);

	@Test
	void neverAssignsABlockedDay() {
		SchedulingInput input = new SchedulingInput(YearMonth.of(2026, 7), Map.of(MON, 1, TUE, 1),
				List.of(new EmployeeInput(A, 4, Set.of(MON)), new EmployeeInput(B, 4, Set.of())), 10.0);

		SchedulingResult result = engine.generate(input);

		assertTrue(result.assignments().stream().noneMatch(a -> a.employeeId().equals(A) && a.day().equals(MON)));
		assertEquals(2, result.assignments().size()); // each day needs 1 and has ≥1 eligible
		assertTrue(result.understaffedDays().isEmpty());
	}

	@Test
	void flagsUnderstaffedWhenTooFewEligible() {
		SchedulingInput input = new SchedulingInput(YearMonth.of(2026, 7), Map.of(MON, 2),
				List.of(new EmployeeInput(A, 4, Set.of(MON))), 10.0); // only A, and A is blocked

		SchedulingResult result = engine.generate(input);

		assertTrue(result.assignments().isEmpty());
		assertEquals(1, result.understaffedDays().size());
		assertEquals(2, result.understaffedDays().get(0).shortBy());
	}

	@Test
	void neverDoubleBooksAndSpreadsFairly() {
		SchedulingInput input = new SchedulingInput(YearMonth.of(2026, 7), Map.of(MON, 1, TUE, 1),
				List.of(new EmployeeInput(A, 2, Set.of()), new EmployeeInput(B, 2, Set.of())), 10.0);

		SchedulingResult result = engine.generate(input);

		assertEquals(2, result.assignments().size());
		Map<UUID, Long> perEmployee = result.assignments().stream()
				.collect(Collectors.groupingBy(Assignment::employeeId, Collectors.counting()));
		// Two equally-deficient employees, one slot each day → exactly one shift apiece.
		assertEquals(1L, perEmployee.get(A));
		assertEquals(1L, perEmployee.get(B));
	}
}

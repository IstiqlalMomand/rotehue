/*
 * RotaHue — the reference scheduling engine: a deterministic fairness-greedy heuristic
 * (HLD §3.5.2).
 *
 * Chosen first because it is simple, trivially explainable ("why did it give me Tuesday?"),
 * and milliseconds-fast at 31×50 — far within the 10–30s budget. It honours all hard
 * constraints by construction (never assigns a blocked day, never double-books a day) and
 * best-efforts fairness: fill the HARDEST days first (fewest eligible people), and on each
 * day prefer whoever is furthest below their fair share. Gaps and deviations are reported,
 * never hidden. Behind SchedulingEnginePort, so a solver can replace it later (§3.5.4).
 */
package com.rotahue.scheduling.infrastructure;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import org.springframework.stereotype.Component;

import com.rotahue.scheduling.domain.SchedulingEnginePort;
import com.rotahue.scheduling.domain.SchedulingInput;
import com.rotahue.scheduling.domain.SchedulingInput.EmployeeInput;
import com.rotahue.scheduling.domain.SchedulingResult;
import com.rotahue.scheduling.domain.SchedulingResult.Assignment;
import com.rotahue.scheduling.domain.SchedulingResult.Deviation;
import com.rotahue.scheduling.domain.SchedulingResult.UnderstaffedDay;

/**
 * The greedy reference implementation of {@link SchedulingEnginePort}.
 */
@Component
public class GreedySchedulingEngine implements SchedulingEnginePort {

	@Override
	public SchedulingResult generate(SchedulingInput input) {
		Map<UUID, Integer> assignedCount = new HashMap<>();
		Map<UUID, Set<LocalDate>> assignedDays = new HashMap<>();
		for (EmployeeInput e : input.employees()) {
			assignedCount.put(e.id(), 0);
			assignedDays.put(e.id(), new HashSet<>());
		}

		List<Assignment> assignments = new ArrayList<>();
		List<UnderstaffedDay> understaffed = new ArrayList<>();

		// Fill the hardest days first (fewest eligible employees), so constrained days aren't
		// starved by spending flexible people on easy days.
		List<LocalDate> days = new ArrayList<>(input.dailyTargets().keySet());
		days.sort(Comparator.comparingInt(day -> eligibleCount(input.employees(), day)));

		for (LocalDate day : days) {
			int need = input.dailyTargets().getOrDefault(day, 0);
			if (need <= 0) {
				continue;
			}
			List<EmployeeInput> candidates = new ArrayList<>();
			for (EmployeeInput e : input.employees()) {
				if (!e.blockedDays().contains(day) && !assignedDays.get(e.id()).contains(day)) {
					candidates.add(e);
				}
			}
			// Priority: furthest below fair share, then lightest load, then stable id.
			candidates.sort(Comparator
					.comparingInt((EmployeeInput e) -> e.targetShifts() - assignedCount.get(e.id())).reversed()
					.thenComparingInt(e -> assignedCount.get(e.id()))
					.thenComparing(e -> e.id().toString()));

			int take = Math.min(need, candidates.size());
			for (int i = 0; i < take; i++) {
				EmployeeInput chosen = candidates.get(i);
				assignments.add(new Assignment(chosen.id(), day));
				assignedCount.merge(chosen.id(), 1, Integer::sum);
				assignedDays.get(chosen.id()).add(day);
			}
			if (candidates.size() < need) {
				understaffed.add(new UnderstaffedDay(day, need - candidates.size()));
			}
		}

		understaffed.sort(Comparator.comparing(UnderstaffedDay::day));
		List<Deviation> deviations = input.employees().stream()
				.map(e -> new Deviation(e.id(), e.targetShifts(), assignedCount.get(e.id())))
				.toList();
		return new SchedulingResult(assignments, understaffed, deviations);
	}

	private static int eligibleCount(List<EmployeeInput> employees, LocalDate day) {
		return (int) employees.stream().filter(e -> !e.blockedDays().contains(day)).count();
	}
}

/*
 * RotaHue — the scheduling engine port (HLD §1.2, §3.5.1): the system's "replaceable brain".
 *
 * The one seam behind which the assignment algorithm hides. The application builds a
 * SchedulingInput, calls generate(...), and persists the result as a draft — knowing nothing
 * about HOW the engine decides. Swapping the greedy heuristic for an OR-Tools CP-SAT solver
 * (§3.5.4) is re-implementing this single interface; nothing else in the app changes.
 */
package com.rotahue.scheduling.domain;

/**
 * Produces a draft assignment for one month from its constraints and objectives.
 */
public interface SchedulingEnginePort {

	/**
	 * @param input the month's demand, employees, targets and blocked days
	 * @return assignments plus the understaffed-day and deviation reports
	 */
	SchedulingResult generate(SchedulingInput input);
}

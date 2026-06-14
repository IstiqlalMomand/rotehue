/**
 * <b>Scheduling</b> — the {@code Schedule} and {@code Shift} aggregates, draft generation
 * (behind {@code SchedulingEnginePort}), shift-time finalisation, atomic publication, and the
 * read views of the schedule (HLD §3.2.5, §3.5; UC6–UC7).
 *
 * <p>The engine is the system's "replaceable brain": a deterministic greedy heuristic today,
 * swappable for a CP-SAT solver behind the same port (§3.5.4). Generation always yields a
 * DRAFT (never auto-published); publication is all-or-nothing, guarded by an optimistic-lock
 * version (§2.4.4).
 *
 * <p>Layers: {@code domain} (Schedule/Shift + the engine port and its input/output records),
 * {@code infrastructure} (the {@code GreedySchedulingEngine}), {@code application}
 * ({@code SchedulingService}), {@code web} (the weekly grid + employee calendar from Step 7,
 * and the build-&-publish screen at {@code /team/schedule/{month}}).
 */
package com.rotahue.scheduling;

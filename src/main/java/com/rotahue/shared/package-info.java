/**
 * <b>Shared kernel</b> — cross-cutting machinery used by every bounded context.
 *
 * <p>Houses the {@code employee_day_status} read model (the single source of
 * "effective colour" that powers both the weekly grid and coverage eligibility —
 * HLD §2.5), the time/clock utility, the uniform error model, and the in-process
 * domain-event publisher (§1.6, §3.1, §3.3).
 *
 * <p>Declared an <em>open</em> Spring Modulith module: other modules may depend on its
 * internals freely (it is deliberately shared infrastructure), so the boundary
 * verification in {@code ModularityTests} permits those references.
 *
 * <p>Sub-packages:
 * <ul>
 *   <li>{@code readmodel} — {@link com.rotahue.shared.readmodel.DayStatus},
 *       the read-model query, and the eligibility query (§2.5)</li>
 *   <li>{@code time} — the injectable {@link java.time.Clock} and store-local time helper (§1.6)</li>
 *   <li>{@code error} — the domain exception hierarchy and global handler (§1.6)</li>
 *   <li>{@code events} — the domain-event marker and publisher (§3.3)</li>
 * </ul>
 */
@org.springframework.modulith.ApplicationModule(type = org.springframework.modulith.ApplicationModule.Type.OPEN)
package com.rotahue.shared;
